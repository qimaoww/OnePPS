package io.github.qimaoww.onepps;

import android.app.Activity;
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
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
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

    private static final String PREF_NAME = "onepps_archive_cfg";
    private static final String KEY_KEEP_ALIVE = "keep_alive_enabled";
    private static final String CHANNEL_ID = "onepps_charge_monitor";
    private static final int NOTIF_ID = 1101;
    private static final long POLL_CHARGING_MS = 3000L;
    private static final long POLL_IDLE_SCREEN_ON_MS = 15_000L;
    private static final long POLL_IDLE_SCREEN_OFF_MS = 30_000L;

    public interface StateListener {
        void onKeepAliveStateChanged(boolean enabled, boolean running);
    }

    private static volatile boolean running = false;
    private static final List<StateListener> stateListeners = new ArrayList<>();

    private Handler mainHandler;
    private ExecutorService exec;
    private ChargeArchiveStore store;
    private PowerReceiver powerReceiver;
    private BroadcastReceiver oplusBatteryReceiver;
    private volatile boolean lastCharging = false;
    private volatile boolean polling = false;
    private long lastNotifUpdateMs = 0L;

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

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        exec = Executors.newSingleThreadExecutor();
        store = ChargeArchiveStore.get(this);
        ensureNotificationChannel();

        powerReceiver = new PowerReceiver(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(powerReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(powerReceiver, f);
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
            notifyStateListeners(this);
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!isEnabled(this)) {
            running = false;
            notifyStateListeners(this);
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notif = buildNotification("正在读取电池数据…", "实时监测功率、电流与电压", null, null);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Exception e) {
            running = false;
            notifyStateListeners(this);
            stopSelf();
            return START_NOT_STICKY;
        }

        running = true;
        notifyStateListeners(this);
        triggerPollNow(true);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (mainHandler != null) mainHandler.removeCallbacks(pollRunnable);
        if (powerReceiver != null) {
            try { unregisterReceiver(powerReceiver); } catch (Exception ignored) {}
            powerReceiver = null;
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

    void onPowerConnectionChanged(boolean connected) {
        lastCharging = connected;
        if (mainHandler != null) mainHandler.removeCallbacks(pollRunnable);
        triggerPollNow(true);
    }

    private void scheduleNextPoll(boolean charging) {
        if (!running || mainHandler == null) return;
        mainHandler.removeCallbacks(pollRunnable);
        long delay;
        if (charging) {
            delay = POLL_CHARGING_MS;
        } else {
            boolean screenOn = true;
            try {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) screenOn = pm.isInteractive();
            } catch (Exception ignored) {}
            delay = screenOn ? POLL_IDLE_SCREEN_ON_MS : POLL_IDLE_SCREEN_OFF_MS;
        }
        mainHandler.postDelayed(pollRunnable, delay);
    }

    private void triggerPollNow(boolean forceNotif) {
        if (!running || exec == null || exec.isShutdown()) return;
        if (polling) return;
        polling = true;
        final Context appCtx = getApplicationContext();
        exec.execute(() -> {
            boolean chg = lastCharging;
            try {
                RootShell.Result res = RootShell.callCtl(appCtx, "status", "");
                if (res != null && res.code == 0) {
                    Map<String, String> d = RootShell.parseKv(res.stdout);
                    if (d != null && !d.isEmpty()) {
                        chg = recordTelemetry(d, forceNotif);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                polling = false;
                lastCharging = chg;
                scheduleNextPoll(chg);
            }
        });
    }

    private boolean recordTelemetry(Map<String, String> d, boolean forceNotif) {
        OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(this, d);

        store.recordSample(System.currentTimeMillis(), t.signedCurrentA, t.powerW, t.displayBattV, t.usbVSample,
                t.tempC, t.soc, t.charging, t.protocolLabel, t.activeProfileTag, t.usbPSample, t.cellVSample);

        long now = System.currentTimeMillis();
        if (forceNotif || now - lastNotifUpdateMs >= (t.charging ? 2500L : 10_000L)) {
            lastNotifUpdateMs = now;
            updateNotification(t.charging, t.powerW, t.signedCurrentA, t.displayBattV, t.c1, t.c2,
                    t.usbVSample, t.usbPSample, t.tempC, t.soc, t.protocolLabel, t.negotiatedWattage);
        }
        return t.charging;
    }

    private void updateNotification(boolean charging, double pW, double curA,
                                    double battV, double c1, double c2,
                                    double usbV, double usbP,
                                    double tempC, int soc, String proto, int negotiatedW) {
        String protoDisplay = OplusProtocolHelper.shortenProtocol(proto);
        StringBuilder titleSb = new StringBuilder();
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
        if (charging && !Double.isNaN(usbV) && usbV > 3.5) {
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
        if (charging) {
            line2.append("协议 ").append(protoDisplay.isEmpty() ? "普通" : protoDisplay);
            if (negotiatedW > 0) {
                line2.append(' ').append(negotiatedW).append('W');
            }
            if (!Double.isNaN(usbV) && usbV > 3.5) {
                line2.append(" · USB ").append(String.format(Locale.US, "%.2fV", usbV));
                if (!Double.isNaN(usbP) && usbP > 0.1) {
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
        Intent openIntent = new Intent(this, ChargeHistoryActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent openPi = PendingIntent.getActivity(this, 100, openIntent, piFlags);

        Intent stopIntent = new Intent(this, ChargeMonitorService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 101, stopIntent, piFlags);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(R.mipmap.ic_launcher)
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

    private static final class PowerReceiver extends BroadcastReceiver {
        private final ChargeMonitorService owner;

        PowerReceiver(ChargeMonitorService owner) {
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
            }
        }
    }
}
