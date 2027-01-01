package io.github.qimaoww.onepps;

import android.app.Activity;

import io.github.qimaoww.onepps.core.OplusProtocolHelper;
import io.github.qimaoww.onepps.core.RootShell;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ChargeMonitorService extends Service {
    public static final String ACTION_START = "io.github.qimaoww.onepps.action.START_MONITOR";
    public static final String ACTION_STOP = "io.github.qimaoww.onepps.action.STOP_MONITOR";
    public static final String ACTION_ALARM_POLL = "io.github.qimaoww.onepps.action.ALARM_POLL";

    private static final String PREF_NAME = "onepps_archive_cfg";
    private static final String KEY_KEEP_ALIVE = "keep_alive_enabled";
    private static final String CHANNEL_ID = "onepps_charge_monitor";
    private static final int NOTIF_ID = 1101;
    private static final int ALARM_REQ_CODE = 1102;

    private static final long POLL_CHARGING_SCREEN_ON_MS = 3_000L;
    private static final long POLL_CHARGING_SCREEN_OFF_MS = 5_000L;
    private static final long POLL_CHARGING_ALARM_BACKUP_MS = 60_000L;
    private static final long POLL_IDLE_SCREEN_ON_MS = 15_000L;
    private static final long POLL_IDLE_SCREEN_OFF_ALARM_MS = 180_000L;
    private static final long POLL_STUCK_GUARD_MS = 20_000L;
    private static final long CHARGING_WAKELOCK_MS = 25_000L;
    private static final long BRIEF_WAKELOCK_MS = 6_000L;

    public interface StateListener {
        void onKeepAliveStateChanged(boolean enabled, boolean running);
    }

    private static volatile boolean running = false;
    private static volatile long lastSampleWrittenMs = 0L;
    private static volatile int colorOsBgAllowed = -1; // -1=unknown/non-ColorOS, 0=blocked, 1=allowed
    private static final List<StateListener> stateListeners = new ArrayList<>();

    private Handler mainHandler;
    private ExecutorService exec;
    private ChargeArchiveStore store;
    private SystemEventReceiver eventReceiver;
    private BroadcastReceiver oplusBatteryReceiver;
    private PowerManager.WakeLock chargingWakeLock;
    private PowerManager.WakeLock briefWakeLock;

    private volatile boolean lastCharging = false;
    private volatile boolean polling = false;
    private volatile long pollStartedAtMs = 0L;
    private long lastNotifUpdateMs = 0L;

    private int lastBatLevel = -1;
    private int lastBatStatus = -1;
    private int lastBatPlugged = -1;
    private int lastBatTemp = Integer.MIN_VALUE;

    private final Runnable pollRunnable = () -> {
        if (running) {
            triggerPollNow(false);
        }
    };

    public static boolean isEnabled(Context ctx) {
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getBoolean(KEY_KEEP_ALIVE, false);
    }

    public static boolean isRunning() {
        return running;
    }

    public static long getLastSampleWrittenMs() {
        return lastSampleWrittenMs;
    }

    public static int getColorOsBgAllowed() {
        return colorOsBgAllowed;
    }

    public static void updateColorOsBgAllowed(String raw) {
        if ("1".equals(raw)) {
            colorOsBgAllowed = 1;
        } else if ("0".equals(raw)) {
            colorOsBgAllowed = 0;
        }
    }

    public static boolean isColorOsDevice(Context ctx) {
        if (ctx != null) {
            try {
                ctx.getPackageManager().getPackageInfo("com.oplus.battery", 0);
                return true;
            } catch (PackageManager.NameNotFoundException ignored) {
            } catch (Exception ignored) {}
        }
        String brand = Build.BRAND == null ? "" : Build.BRAND.toLowerCase(Locale.US);
        String mfg = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.US);
        return brand.contains("oneplus") || brand.contains("oppo") || brand.contains("realme")
                || mfg.contains("oneplus") || mfg.contains("oppo") || mfg.contains("realme");
    }

    public static synchronized void addStateListener(StateListener l) {
        if (l != null && !stateListeners.contains(l)) stateListeners.add(l);
    }

    public static synchronized void removeStateListener(StateListener l) {
        stateListeners.remove(l);
    }

    private static void notifyStateListeners(Context ctx) {
        boolean en = isEnabled(ctx);
        boolean run = running;
        List<StateListener> copy;
        synchronized (ChargeMonitorService.class) {
            copy = new ArrayList<>(stateListeners);
        }
        Handler h = new Handler(Looper.getMainLooper());
        h.post(() -> {
            for (StateListener l : copy) {
                l.onKeepAliveStateChanged(en, run);
            }
        });
    }

    public static void setEnabled(Context ctx, boolean enable) {
        Context app = ctx.getApplicationContext();
        app.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_KEEP_ALIVE, enable)
                .apply();
        syncServiceState(app);
        notifyStateListeners(app);
    }

    public static void syncServiceState(Context ctx) {
        Context app = ctx.getApplicationContext();
        if (isEnabled(app)) {
            Intent i = new Intent(app, ChargeMonitorService.class);
            i.setAction(ACTION_START);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    app.startForegroundService(i);
                } else {
                    app.startService(i);
                }
            } catch (Exception ignored) {
                // On Android 12+ background start restrictions may reject non-exempt starts
            }
        } else {
            cancelAlarmStatic(app);
            try {
                app.stopService(new Intent(app, ChargeMonitorService.class));
            } catch (Exception ignored) {}
        }
    }

    public static boolean isBatteryOptimizationIgnored(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        } catch (Exception ignored) {
            return true;
        }
    }

    public static void requestIgnoreBatteryOptimization(Activity act) {
        if (act == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + act.getPackageName()));
            act.startActivity(i);
        } catch (Exception e) {
            try {
                act.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {}
        }
    }

    public static void openAppPowerSettings(Activity act) {
        if (act == null) return;
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + act.getPackageName()));
            act.startActivity(i);
        } catch (Exception ignored) {}
    }

    private static PendingIntent buildAlarmPendingIntent(Context ctx) {
        Intent i = new Intent(ctx, AlarmReceiver.class);
        i.setAction(ACTION_ALARM_POLL);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, ALARM_REQ_CODE, i, flags);
    }

    private static void cancelAlarmStatic(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                am.cancel(buildAlarmPendingIntent(ctx));
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        exec = Executors.newSingleThreadExecutor();
        store = ChargeArchiveStore.get(this);
        ensureNotificationChannel();

        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                chargingWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OnePPS:ChargeMonitor");
                chargingWakeLock.setReferenceCounted(false);
                briefWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OnePPS:BriefSample");
                briefWakeLock.setReferenceCounted(false);
            }
        } catch (Exception ignored) {}

        eventReceiver = new SystemEventReceiver(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(eventReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(eventReceiver, f);
        }
        oplusBatteryReceiver = OplusProtocolHelper.registerAdditionalReceiver(this, () -> {
            if (running) triggerPollNow(false);
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_KEEP_ALIVE, false)
                    .apply();
            running = false;
            cancelAlarmStatic(this);
            releaseWakeLocks();
            notifyStateListeners(this);
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!isEnabled(this)) {
            running = false;
            cancelAlarmStatic(this);
            releaseWakeLocks();
            notifyStateListeners(this);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!running) {
            Notification notif = buildNotification("正在读取电池数据…", "实时监测功率、电流与电压", null, null);
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                } else {
                    startForeground(NOTIF_ID, notif);
                }
            } catch (Exception e) {
                running = false;
                releaseWakeLocks();
                notifyStateListeners(this);
                stopSelf();
                return START_NOT_STICKY;
            }
            running = true;
            notifyStateListeners(this);
        }

        boolean fromAlarm = ACTION_ALARM_POLL.equals(action);
        if (fromAlarm) {
            acquireBriefWakeLock();
        }
        triggerPollNow(!fromAlarm);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (mainHandler != null) mainHandler.removeCallbacks(pollRunnable);
        cancelAlarmStatic(this);
        releaseWakeLocks();
        if (eventReceiver != null) {
            try { unregisterReceiver(eventReceiver); } catch (Exception ignored) {}
            eventReceiver = null;
        }
        OplusProtocolHelper.unregisterReceiverQuietly(this, oplusBatteryReceiver);
        oplusBatteryReceiver = null;
        if (exec != null) exec.shutdownNow();
        notifyStateListeners(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private boolean isScreenInteractive() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Exception ignored) {
            return true;
        }
    }

    private void acquireChargingWakeLock() {
        try {
            if (chargingWakeLock != null) {
                chargingWakeLock.acquire(CHARGING_WAKELOCK_MS);
            }
        } catch (Exception ignored) {}
    }

    private void releaseChargingWakeLock() {
        try {
            if (chargingWakeLock != null && chargingWakeLock.isHeld()) {
                chargingWakeLock.release();
            }
        } catch (Exception ignored) {}
    }

    private void acquireBriefWakeLock() {
        try {
            if (briefWakeLock != null) {
                briefWakeLock.acquire(BRIEF_WAKELOCK_MS);
            }
        } catch (Exception ignored) {}
    }

    private void releaseBriefWakeLock() {
        try {
            if (briefWakeLock != null && briefWakeLock.isHeld()) {
                briefWakeLock.release();
            }
        } catch (Exception ignored) {}
    }

    private void releaseWakeLocks() {
        releaseChargingWakeLock();
        releaseBriefWakeLock();
    }

    private void scheduleWakeAlarm(long delayMs) {
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long triggerAt = SystemClock.elapsedRealtime() + delayMs;
            PendingIntent pi = buildAlarmPendingIntent(this);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            }
        } catch (Exception ignored) {}
    }

    void onPowerConnectionChanged(boolean connected) {
        lastCharging = connected;
        if (connected) {
            acquireChargingWakeLock();
        } else {
            releaseChargingWakeLock();
        }
        if (mainHandler != null) mainHandler.removeCallbacks(pollRunnable);
        triggerPollNow(true);
    }

    void onBatteryBroadcast(Intent intent) {
        if (!running || intent == null) return;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
        int temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);

        boolean stateChanged = (level != lastBatLevel)
                || (status != lastBatStatus)
                || (plugged != lastBatPlugged)
                || (temp != Integer.MIN_VALUE && lastBatTemp != Integer.MIN_VALUE && Math.abs(temp - lastBatTemp) >= 5);
        long now = System.currentTimeMillis();
        boolean stale = (lastSampleWrittenMs == 0L) || (now - lastSampleWrittenMs >= 60_000L);

        lastBatLevel = level;
        lastBatStatus = status;
        lastBatPlugged = plugged;
        if (temp != Integer.MIN_VALUE) lastBatTemp = temp;

        if (stateChanged || stale) {
            if (!isScreenInteractive()) {
                acquireBriefWakeLock();
            }
            triggerPollNow(stateChanged);
        }
    }

    void onScreenStateChanged(boolean screenOn) {
        if (!running) return;
        if (store != null) {
            store.onScreenStateChanged(screenOn);
        }
        if (screenOn) {
            triggerPollNow(false);
        } else {
            scheduleNextPoll(lastCharging);
        }
    }

    private void scheduleNextPoll(boolean charging) {
        if (!running || mainHandler == null) return;
        mainHandler.removeCallbacks(pollRunnable);
        boolean screenOn = isScreenInteractive();
        if (charging) {
            // While plugged in, hold a bounded auto-expiring wakelock (0% battery drain) so screen-off
            // charging curves stay continuous at 5s resolution, plus a 60s wakeup alarm safety net.
            acquireChargingWakeLock();
            long delay = screenOn ? POLL_CHARGING_SCREEN_ON_MS : POLL_CHARGING_SCREEN_OFF_MS;
            mainHandler.postDelayed(pollRunnable, delay);
            scheduleWakeAlarm(POLL_CHARGING_ALARM_BACKUP_MS);
        } else {
            releaseChargingWakeLock();
            if (screenOn) {
                cancelAlarmStatic(this);
                mainHandler.postDelayed(pollRunnable, POLL_IDLE_SCREEN_ON_MS);
            } else {
                // Screen-off discharging: zero wakelock drain, wake via ELAPSED_REALTIME_WAKEUP every 3m
                // combined with zero-cost ACTION_BATTERY_CHANGED triggers on every 1% / 0.5°C step.
                scheduleWakeAlarm(POLL_IDLE_SCREEN_OFF_ALARM_MS);
            }
        }
    }

    private void triggerPollNow(boolean forceNotif) {
        if (!running || exec == null || exec.isShutdown()) return;
        long now = System.currentTimeMillis();
        if (polling && (now - pollStartedAtMs) < POLL_STUCK_GUARD_MS) {
            return;
        }
        polling = true;
        pollStartedAtMs = now;
        final Context appCtx = getApplicationContext();
        exec.execute(() -> {
            boolean chg = lastCharging;
            try {
                RootShell.Result res = RootShell.callCtl(appCtx, "status", "");
                if (res != null && res.code == 0) {
                    Map<String, String> d = RootShell.parseKv(res.stdout);
                    if (d != null && !d.isEmpty()) {
                        updateColorOsBgAllowed(d.get("coloros_bg_allow"));
                        chg = recordTelemetry(d, forceNotif);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                polling = false;
                lastCharging = chg;
                scheduleNextPoll(chg);
                releaseBriefWakeLock();
            }
        });
    }

    private boolean recordTelemetry(Map<String, String> d, boolean forceNotif) {
        OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(this, d);

        long now = System.currentTimeMillis();
        int scrOn = isScreenInteractive() ? 1 : 0;
        store.recordSample(now, t.signedCurrentA, t.powerW, t.displayBattV, t.usbVSample,
                t.tempC, t.soc, t.charging, t.protocolLabel, t.activeProfileTag, t.usbPSample, t.cellVSample,
                t.pluggedOnline, t.statusFull, scrOn);
        lastSampleWrittenMs = now;

        boolean fullPlugged = t.statusFull && t.pluggedOnline;
        if (forceNotif || now - lastNotifUpdateMs >= (t.charging ? 2500L : 10_000L)) {
            lastNotifUpdateMs = now;
            updateNotification(t.charging, fullPlugged, t.powerW, t.signedCurrentA, t.displayBattV, t.c1, t.c2,
                    t.usbVSample, t.usbPSample, t.tempC, t.soc, t.protocolLabel, t.negotiatedWattage);
        }
        return t.charging;
    }

    private void updateNotification(boolean charging, boolean fullPlugged, double pW, double curA,
                                    double battV, double c1, double c2,
                                    double usbV, double usbP,
                                    double tempC, int soc, String proto, int negotiatedW) {
        String protoDisplay = OplusProtocolHelper.shortenProtocol(proto);
        StringBuilder titleSb = new StringBuilder();
        if (fullPlugged) {
            titleSb.append("已充满");
            if (soc >= 0) titleSb.append(" · ").append(soc).append('%');
            if (!protoDisplay.isEmpty()) titleSb.append(" · ").append(protoDisplay);
        } else {
            if (charging) {
                titleSb.append(protoDisplay.isEmpty() ? "充电" : protoDisplay);
            } else {
                titleSb.append("放电");
            }
            if (!Double.isNaN(pW)) {
                titleSb.append(charging ? " · " : " ").append(String.format(Locale.US, pW >= 10.0 ? "%.1fW" : "%.2fW", pW));
            } else {
                titleSb.append(" —");
            }
            if (!Double.isNaN(curA)) {
                titleSb.append(" · ").append(String.format(Locale.US, "%+.2fA", curA));
            }
            if (soc >= 0) {
                titleSb.append(" · ").append(soc).append('%');
            }
        }
        String title = titleSb.toString();

        // Compact 1-line summary (collapsed notification): battery voltage + temp + USB/cell delta
        StringBuilder compact = new StringBuilder();
        if (!Double.isNaN(battV) && battV > 2.0) {
            compact.append("电压 ").append(String.format(Locale.US, "%.2fV", battV));
        }
        if (!Double.isNaN(tempC)) {
            if (compact.length() > 0) compact.append(" · ");
            compact.append(String.format(Locale.US, "%.1f°C", tempC));
        }
        if (fullPlugged) {
            if (compact.length() > 0) compact.append(" · ");
            compact.append("已充满待拔线");
        } else if (charging && !Double.isNaN(usbV) && usbV > 3.5) {
            if (compact.length() > 0) compact.append(" · ");
            compact.append("USB ").append(String.format(Locale.US, "%.2fV", usbV));
        } else if (!Double.isNaN(c1) && !Double.isNaN(c2)) {
            if (compact.length() > 0) compact.append(" · ");
            compact.append(String.format(Locale.US, "Δ%.0fmV", Math.abs(c1 - c2) * 1000.0));
        }
        String content = compact.length() > 0 ? compact.toString() : "实时监测电池状态";

        // Expanded live telemetry (BigTextStyle): pack & dual-cell voltages + temp (+ protocol & USB input while charging)
        StringBuilder line1 = new StringBuilder();
        if (!Double.isNaN(battV) && battV > 2.0) {
            line1.append("电池 ").append(String.format(Locale.US, "%.3fV", battV));
        }
        if (!Double.isNaN(c1) && !Double.isNaN(c2)) {
            line1.append(String.format(Locale.US, "（电芯 %.3f / %.3fV）", c1, c2));
        }
        if (!Double.isNaN(tempC)) {
            if (line1.length() > 0) line1.append(" · ");
            line1.append(String.format(Locale.US, "%.1f°C", tempC));
        }

        StringBuilder line2 = new StringBuilder();
        if (charging || fullPlugged) {
            line2.append("协议 ").append(protoDisplay.isEmpty() ? "普通" : protoDisplay);
            if (negotiatedW > 0) {
                line2.append(' ').append(negotiatedW).append('W');
            }
            if (!Double.isNaN(usbV) && usbV > 3.5) {
                line2.append(" · USB ").append(String.format(Locale.US, "%.2fV", usbV));
                if (!Double.isNaN(usbP) && usbP > 0.1
                        && (fullPlugged || Double.isNaN(pW) || usbP >= pW * 0.75)) {
                    line2.append(" / ").append(String.format(Locale.US, usbP >= 10.0 ? "%.1fW" : "%.2fW", usbP));
                }
            }
        }
        if (!Double.isNaN(c1) && !Double.isNaN(c2)) {
            double diffMv = Math.abs(c1 - c2) * 1000.0;
            double maxCell = Math.max(c1, c2);
            if (maxCell >= 4.585) {
                if (line2.length() > 0) line2.append(" · ");
                line2.append(String.format(Locale.US, "⚠ 电芯过压 %.3fV", maxCell));
            } else if (diffMv >= 120.0) {
                if (line2.length() > 0) line2.append(" · ");
                line2.append(String.format(Locale.US, "⚠ 压差 %.0fmV", diffMv));
            }
        }

        String bigText;
        if (line1.length() > 0 && line2.length() > 0) {
            bigText = line1 + "\n" + line2;
        } else if (line1.length() > 0) {
            bigText = line1.toString();
        } else {
            bigText = content;
        }

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(title, content, bigText, null));
        }
    }

    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "实时电池与充放电监测", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.enableLights(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String title, String content, String bigText, String subText) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_BATTERY);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent openPi = PendingIntent.getActivity(this, 100, openIntent, piFlags);

        Intent stopIntent = new Intent(this, ChargeMonitorService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 101, stopIntent, piFlags);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_onepps)
                .setColor(0xFF245CF3)
                .setContentTitle(title)
                .setContentText(content)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(null, "关闭保活", stopPi).build());
        if (subText != null && !subText.isEmpty()) {
            b.setSubText(subText);
        }
        if (bigText != null && !bigText.isEmpty()) {
            b.setStyle(new Notification.BigTextStyle().bigText(bigText));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }

    public static final class AlarmReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (context == null || !isEnabled(context)) return;
            try {
                Intent svc = new Intent(context, ChargeMonitorService.class);
                svc.setAction(ACTION_ALARM_POLL);
                if (running) {
                    context.startService(svc);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(svc);
                } else {
                    context.startService(svc);
                }
            } catch (Exception ignored) {}
        }
    }

    private static final class SystemEventReceiver extends BroadcastReceiver {
        private final ChargeMonitorService owner;

        SystemEventReceiver(ChargeMonitorService owner) {
            this.owner = owner;
        }

        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String act = intent.getAction();
            if (Intent.ACTION_POWER_CONNECTED.equals(act)) {
                owner.onPowerConnectionChanged(true);
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(act)) {
                owner.onPowerConnectionChanged(false);
            } else if (Intent.ACTION_BATTERY_CHANGED.equals(act)) {
                owner.onBatteryBroadcast(intent);
            } else if (Intent.ACTION_SCREEN_ON.equals(act)) {
                owner.onScreenStateChanged(true);
            } else if (Intent.ACTION_SCREEN_OFF.equals(act)) {
                owner.onScreenStateChanged(false);
            }
        }
    }
}
