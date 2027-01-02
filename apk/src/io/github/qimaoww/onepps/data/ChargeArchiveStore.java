package io.github.qimaoww.onepps.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ChargeArchiveStore {
    public static final int DEFAULT_MAX_ARCHIVES = 20;
    public static final int MIN_MAX_ARCHIVES = 1;
    public static final int MAX_MAX_ARCHIVES = 200;
    public static final int CYCLE_COMPLETE_SOC = 90;

    private static final String PREF_NAME = "onepps_archive_cfg";
    private static final String KEY_MAX_ARCHIVES = "max_archives";
    private static final int MAX_SESSION_POINTS = 2400;
    private static final long COMPLETE_REOPEN_GAP_MS = 2L * 60L * 1000L;
    private static final int AUTO_ARCHIVE_MIN_SAMPLES = 3;
    private static final long AUTO_ARCHIVE_MIN_SPAN_MS = 6_000L;
    private static final long MIN_VALID_CHARGE_DURATION_MS = 60_000L;
    private static final int MIN_VALID_CHARGE_SOC_GAIN = 2;
    private static final int UNPLUG_DEBOUNCE_SAMPLES = 3;
    private static final int OFFLINE_RECHARGE_JUMP_SOC = 15;
    private static final long DEDUP_MERGE_MS = 1_500L;
    private static final long GLITCH_WINDOW_MS = 30_000L;
    private static final long MAX_BACKWARD_CLOCK_CLAMP_MS = 5L * 60L * 1000L;

    public static final class Sample {
        public final long ts;
        public final double current;  // signed A (+ charging, - discharging)
        public final double power;    // W (>= 0)
        public final double vbat;     // pack V
        public final double usbV;     // V (NaN when offline)
        public final double temp;     // °C (NaN if unknown)
        public final int soc;         // 0..100 or -1
        public final boolean charging;
        public final double usbPower; // W (NaN when offline)
        public final double cellV;    // single-cell V (NaN if unknown)
        public final int screenOn;    // 1=screen on, 0=screen off, -1=unknown

        public Sample(long ts, double current, double power, double vbat, double usbV,
                      double temp, int soc, boolean charging) {
            this(ts, current, power, vbat, usbV, temp, soc, charging, Double.NaN, Double.NaN, -1);
        }

        public Sample(long ts, double current, double power, double vbat, double usbV,
                      double temp, int soc, boolean charging, double usbPower, double cellV) {
            this(ts, current, power, vbat, usbV, temp, soc, charging, usbPower, cellV, -1);
        }

        public Sample(long ts, double current, double power, double vbat, double usbV,
                      double temp, int soc, boolean charging, double usbPower, double cellV,
                      int screenOn) {
            this.ts = ts;
            this.current = current;
            this.power = power;
            this.vbat = vbat;
            this.usbV = usbV;
            this.temp = temp;
            this.soc = soc;
            this.charging = charging;
            this.usbPower = usbPower;
            this.cellV = cellV;
            this.screenOn = (screenOn == 0 || screenOn == 1) ? screenOn : -1;
        }
    }

    public static final class SessionMeta {
        public final long id;
        public final long startTs;
        public final long endTs;
        public final int startSoc;
        public final int endSoc;
        public final double peakPower;
        public final double avgPower;
        public final double peakCurrent;
        public final double avgCurrent;
        public final double peakTemp;
        public final double avgTemp;
        public final double startTemp;
        public final double maxUsbV;
        public final double peakUsbPower;
        public final double whAdded;
        public final double latestCellV;
        public final long activeDurationMs;
        public final int sampleCount;
        public final String protocol;
        public final String profile;
        public final boolean chargingSession;
        public final double minTemp;
        public final double avgChargeEfficiency;
        public final long highPowerChargeMs;
        public final long screenOnMs;
        public final long screenOffMs;
        public final long deepSleepMs;
        public final int screenOnCount;
        public final double screenOnWh;
        public final double screenOffWh;
        public final int screenOnSocDrop;
        public final int screenOffSocDrop;

        public SessionMeta(long id, long startTs, long endTs, int startSoc, int endSoc,
                           double peakPower, double avgPower, double peakCurrent, double avgCurrent,
                           double peakTemp, double avgTemp, double startTemp,
                           double maxUsbV, double peakUsbPower, double whAdded, double latestCellV,
                           long activeDurationMs, int sampleCount,
                           String protocol, String profile, boolean chargingSession) {
            this(id, startTs, endTs, startSoc, endSoc,
                    peakPower, avgPower, peakCurrent, avgCurrent,
                    peakTemp, avgTemp, startTemp, Double.NaN, Double.NaN, 0L,
                    maxUsbV, peakUsbPower, whAdded, latestCellV,
                    activeDurationMs, sampleCount, protocol, profile, chargingSession,
                    0L, 0L, 0L, 0, 0.0, 0.0, 0, 0);
        }

        public SessionMeta(long id, long startTs, long endTs, int startSoc, int endSoc,
                           double peakPower, double avgPower, double peakCurrent, double avgCurrent,
                           double peakTemp, double avgTemp, double startTemp,
                           double minTemp, double avgChargeEfficiency, long highPowerChargeMs,
                           double maxUsbV, double peakUsbPower, double whAdded, double latestCellV,
                           long activeDurationMs, int sampleCount,
                           String protocol, String profile, boolean chargingSession,
                           long screenOnMs, long screenOffMs, long deepSleepMs, int screenOnCount,
                           double screenOnWh, double screenOffWh, int screenOnSocDrop, int screenOffSocDrop) {
            this.id = id;
            this.startTs = startTs;
            this.endTs = endTs;
            this.startSoc = startSoc;
            this.endSoc = endSoc;
            this.peakPower = peakPower;
            this.avgPower = avgPower;
            this.peakCurrent = peakCurrent;
            this.avgCurrent = avgCurrent;
            this.peakTemp = peakTemp;
            this.avgTemp = avgTemp;
            this.startTemp = startTemp;
            this.minTemp = minTemp;
            this.avgChargeEfficiency = avgChargeEfficiency;
            this.highPowerChargeMs = Math.max(0L, highPowerChargeMs);
            this.maxUsbV = maxUsbV;
            this.peakUsbPower = peakUsbPower;
            this.whAdded = whAdded;
            this.latestCellV = latestCellV;
            this.activeDurationMs = activeDurationMs;
            this.sampleCount = sampleCount;
            this.protocol = protocol != null ? protocol : "";
            this.profile = profile != null ? profile : "";
            this.chargingSession = chargingSession;
            this.screenOnMs = Math.max(0L, screenOnMs);
            this.screenOffMs = Math.max(0L, screenOffMs);
            this.deepSleepMs = Math.min(this.screenOffMs, Math.max(0L, deepSleepMs));
            this.screenOnCount = Math.max(0, screenOnCount);
            this.screenOnWh = Math.max(0.0, Double.isNaN(screenOnWh) ? 0.0 : screenOnWh);
            this.screenOffWh = Math.max(0.0, Double.isNaN(screenOffWh) ? 0.0 : screenOffWh);
            this.screenOnSocDrop = Math.max(0, screenOnSocDrop);
            this.screenOffSocDrop = Math.max(0, screenOffSocDrop);
        }

        public long effectiveDurationMs() {
            long wall = Math.max(0L, endTs - startTs);
            long scrTot = screenOnMs + screenOffMs;
            return Math.max(Math.max(activeDurationMs, wall), scrTot);
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("startTs", startTs);
            o.put("endTs", endTs);
            o.put("startSoc", startSoc);
            o.put("endSoc", endSoc);
            o.put("peakPower", safeNum(peakPower));
            o.put("avgPower", safeNum(avgPower));
            o.put("peakCurrent", safeNum(peakCurrent));
            o.put("avgCurrent", safeNum(avgCurrent));
            o.put("peakTemp", safeNum(peakTemp));
            o.put("avgTemp", safeNum(avgTemp));
            o.put("startTemp", safeNum(startTemp));
            if (!Double.isNaN(minTemp)) o.put("minTemp", safeNum(minTemp));
            if (!Double.isNaN(avgChargeEfficiency)) o.put("avgChgEff", safeNum(avgChargeEfficiency));
            o.put("highPowerChgMs", highPowerChargeMs);
            o.put("maxUsbV", safeNum(maxUsbV));
            o.put("peakUsbPower", safeNum(peakUsbPower));
            o.put("whAdded", safeNum(whAdded));
            o.put("latestCellV", safeNum(latestCellV));
            o.put("activeDurationMs", activeDurationMs);
            o.put("sampleCount", sampleCount);
            o.put("protocol", protocol);
            o.put("profile", profile);
            o.put("chargingSession", chargingSession);
            o.put("screenOnMs", screenOnMs);
            o.put("screenOffMs", screenOffMs);
            o.put("deepSleepMs", deepSleepMs);
            o.put("screenOnCount", screenOnCount);
            o.put("screenOnWh", safeNum(screenOnWh));
            o.put("screenOffWh", safeNum(screenOffWh));
            o.put("screenOnSocDrop", screenOnSocDrop);
            o.put("screenOffSocDrop", screenOffSocDrop);
            return o;
        }

        private static double safeNum(double v) {
            return (Double.isNaN(v) || Double.isInfinite(v)) ? 0.0 : v;
        }

        static SessionMeta fromJson(JSONObject o) {
            long startTs = o.optLong("startTs", 0L);
            long endTs = o.optLong("endTs", 0L);
            double avgT = o.has("avgTemp") ? o.optDouble("avgTemp", Double.NaN) : Double.NaN;
            double stT = o.has("startTemp") ? o.optDouble("startTemp", Double.NaN) : Double.NaN;
            double minT = o.has("minTemp") ? o.optDouble("minTemp", Double.NaN) : Double.NaN;
            double chgEff = o.has("avgChgEff") ? o.optDouble("avgChgEff", Double.NaN) : Double.NaN;
            long hiPwrMs = o.optLong("highPowerChgMs", 0L);
            double pUsb = o.has("peakUsbPower") ? o.optDouble("peakUsbPower", Double.NaN) : Double.NaN;
            double wh = o.optDouble("whAdded", 0.0);
            double cellV = o.has("latestCellV") ? o.optDouble("latestCellV", Double.NaN) : Double.NaN;
            long actDur = o.has("activeDurationMs") ? o.optLong("activeDurationMs", 0L) : Math.max(0L, endTs - startTs);
            return new SessionMeta(
                    o.optLong("id", 0L),
                    startTs, endTs,
                    o.optInt("startSoc", -1),
                    o.optInt("endSoc", -1),
                    o.optDouble("peakPower", 0.0),
                    o.optDouble("avgPower", 0.0),
                    o.optDouble("peakCurrent", 0.0),
                    o.optDouble("avgCurrent", 0.0),
                    o.optDouble("peakTemp", 0.0),
                    avgT, stT, minT, chgEff, hiPwrMs,
                    o.optDouble("maxUsbV", 0.0),
                    pUsb, wh, cellV,
                    actDur,
                    o.optInt("sampleCount", 0),
                    o.optString("protocol", ""),
                    o.optString("profile", ""),
                    o.optBoolean("chargingSession", true),
                    o.optLong("screenOnMs", 0L),
                    o.optLong("screenOffMs", 0L),
                    o.optLong("deepSleepMs", 0L),
                    o.optInt("screenOnCount", 0),
                    o.optDouble("screenOnWh", 0.0),
                    o.optDouble("screenOffWh", 0.0),
                    o.optInt("screenOnSocDrop", 0),
                    o.optInt("screenOffSocDrop", 0)
            );
        }
    }

    public interface Listener {
        void onArchiveStoreChanged();
    }

    private static ChargeArchiveStore instance;

    public static synchronized ChargeArchiveStore get(Context ctx) {
        if (instance == null) {
            instance = new ChargeArchiveStore(ctx.getApplicationContext());
        }
        return instance;
    }

    private final Context appCtx;
    private int memMaxArchives = DEFAULT_MAX_ARCHIVES;
    private final File dir;
    private final File indexFile;
    private final File liveChargeFile;
    private final File liveChargeMetaFile;
    private final File liveDischargeFile;
    private final File liveDischargeMetaFile;
    private final File legacyLiveFile;
    private final File legacyLiveMetaFile;

    private final List<Sample> liveChargePoints = new ArrayList<>();
    private final List<Sample> liveDischargePoints = new ArrayList<>();
    private final List<SessionMeta> archives = new ArrayList<>();
    private final List<Listener> listeners = new ArrayList<>();

    private String liveChargeProtocol = "";
    private String liveChargeProfile = "";
    private int liveChargeMaxSoc = -1;
    private String savedChargeMetaSig = "";
    private boolean lastSampleCharging = false;
    private boolean fullPluggedStandby = false;
    private int unplugDebounceCount = 0;
    private final ScreenUsageTracker chargeTracker = new ScreenUsageTracker();
    private final ScreenUsageTracker dischargeTracker = new ScreenUsageTracker();
    private long lastDischargeMetaSaveMs = 0L;

    private ChargeArchiveStore(Context ctx) {
        this(ctx, new File(ctx.getFilesDir(), "charge_archives"), DEFAULT_MAX_ARCHIVES);
    }

    // Package-private constructor for isolated unit testing without Android Context
    ChargeArchiveStore(Context ctx, File storageDir, int initialMaxArchives) {
        this.appCtx = ctx;
        this.memMaxArchives = Math.max(MIN_MAX_ARCHIVES, Math.min(MAX_MAX_ARCHIVES, initialMaxArchives));
        this.dir = storageDir;
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        this.indexFile = new File(dir, "index.json");
        this.liveChargeFile = new File(dir, "live_charge.tsv");
        this.liveChargeMetaFile = new File(dir, "live_charge_meta.json");
        this.liveDischargeFile = new File(dir, "live_discharge.tsv");
        this.liveDischargeMetaFile = new File(dir, "live_discharge_meta.json");
        this.legacyLiveFile = new File(dir, "live_session.tsv");
        this.legacyLiveMetaFile = new File(dir, "live_meta.json");
        loadIndex();
        loadLive();
    }

    public synchronized void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public synchronized void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        List<Listener> copy;
        synchronized (this) {
            copy = new ArrayList<>(listeners);
        }
        for (Listener l : copy) {
            l.onArchiveStoreChanged();
        }
    }

    public int getMaxArchives() {
        if (appCtx == null) return memMaxArchives;
        SharedPreferences sp = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        int v = sp.getInt(KEY_MAX_ARCHIVES, DEFAULT_MAX_ARCHIVES);
        return Math.max(MIN_MAX_ARCHIVES, Math.min(MAX_MAX_ARCHIVES, v));
    }

    public synchronized void setMaxArchives(int limit) {
        int clamped = Math.max(MIN_MAX_ARCHIVES, Math.min(MAX_MAX_ARCHIVES, limit));
        memMaxArchives = clamped;
        if (appCtx != null) {
            appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(KEY_MAX_ARCHIVES, clamped)
                    .apply();
        }
        pruneArchivesLocked(clamped);
        saveIndexLocked();
        notifyListeners();
    }

    public void recordSample(long ts, double current, double power, double vbat, double usbV,
                             double temp, int soc, boolean charging, String protocol, String profile) {
        recordSample(ts, current, power, vbat, usbV, temp, soc, charging, protocol, profile,
                Double.NaN, Double.NaN, charging, false);
    }

    public void recordSample(long ts, double current, double power, double vbat, double usbV,
                             double temp, int soc, boolean charging, String protocol, String profile,
                             double usbPower, double cellV) {
        recordSample(ts, current, power, vbat, usbV, temp, soc, charging, protocol, profile,
                usbPower, cellV, charging, false);
    }

    public void recordSample(long ts, double current, double power, double vbat, double usbV,
                             double temp, int soc, boolean charging, String protocol, String profile,
                             double usbPower, double cellV, boolean pluggedOnline, boolean statusFull) {
        recordSample(ts, current, power, vbat, usbV, temp, soc, charging, protocol, profile,
                usbPower, cellV, pluggedOnline, statusFull, resolveScreenInteractive());
    }

    public void onScreenStateChanged(boolean screenOn) {
        long now = System.currentTimeMillis();
        boolean changed = false;
        synchronized (this) {
            if (lastSampleCharging && !fullPluggedStandby && !liveChargePoints.isEmpty()) {
                chargeTracker.onScreenTransition(now, screenOn, false);
                saveLiveChargeMetaIfDirtyLocked();
                changed = true;
            } else if (!lastSampleCharging && !liveDischargePoints.isEmpty()) {
                dischargeTracker.onScreenTransition(now, screenOn, true);
                saveLiveDischargeMetaLocked(true);
                changed = true;
            }
        }
        if (changed) notifyListeners();
    }

    private int resolveScreenInteractive() {
        if (appCtx == null) return -1;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            return pm != null ? (pm.isInteractive() ? 1 : 0) : -1;
        } catch (Exception ignored) {
            return -1;
        }
    }

    public void recordSample(long ts, double current, double power, double vbat, double usbV,
                             double temp, int soc, boolean charging, String protocol, String profile,
                             double usbPower, double cellV, boolean pluggedOnline, boolean statusFull,
                             int screenOn) {
        if (Double.isNaN(current) && Double.isNaN(power) && Double.isNaN(vbat) && Double.isNaN(usbV)) {
            return;
        }
        if (screenOn < 0) {
            screenOn = resolveScreenInteractive();
        }
        boolean changed = false;
        synchronized (this) {
            if (charging) {
                lastSampleCharging = true;
                fullPluggedStandby = false;
                unplugDebounceCount = 0;

                Sample lastChg = liveChargePoints.isEmpty() ? null : liveChargePoints.get(liveChargePoints.size() - 1);
                if (lastChg != null) {
                    if (ts < lastChg.ts && (lastChg.ts - ts) <= MAX_BACKWARD_CLOCK_CLAMP_MS) {
                        // Minor NTP clock step backwards: clamp monotonically instead of splitting active session
                        ts = lastChg.ts;
                    } else if (ts - lastChg.ts > COMPLETE_REOPEN_GAP_MS || ts < lastChg.ts) {
                        // Returning after >2m break or major clock reset: finalize previous session first
                        finalizeLiveChargeLocked(true);
                        lastChg = null;
                    }
                }

                Sample next = new Sample(ts, current, power, vbat, usbV, temp, soc, true, usbPower, cellV, screenOn);
                // Reject physically impossible single-sample glitch (e.g. stale cached broadcast jump)
                if (isImpossibleGlitch(lastChg, next)) {
                    return;
                }

                chargeTracker.onSample(ts, screenOn, power, soc, false);

                if (soc >= 0 && soc > liveChargeMaxSoc) {
                    liveChargeMaxSoc = soc;
                }
                if (protocol != null && !protocol.isEmpty() && !"未连接".equals(protocol)) {
                    liveChargeProtocol = protocol;
                }
                if (profile != null && !profile.isEmpty()) {
                    liveChargeProfile = profile;
                }
                if (lastChg != null && ts >= lastChg.ts && ts - lastChg.ts < DEDUP_MERGE_MS) {
                    // Coalesce dual-source (<1.5s) sample in memory; O(1) append only when SoC advances
                    liveChargePoints.set(liveChargePoints.size() - 1, next);
                    if (soc >= 0 && soc != lastChg.soc) {
                        appendLiveChargeLocked(next);
                    } else {
                        saveLiveChargeMetaIfDirtyLocked();
                    }
                } else {
                    liveChargePoints.add(next);
                    if (liveChargePoints.size() > MAX_SESSION_POINTS) {
                        compressOldestHalfLocked(liveChargePoints);
                        saveLiveChargeLocked();
                    } else {
                        appendLiveChargeLocked(next);
                    }
                }
                changed = true;
            } else if (statusFull && pluggedOnline) {
                // Plugged in and battery reports Full (100% bypass standby):
                // Finalize the completed charging session cleanly with true 100% endSoC, and
                // DO NOT pollute live_discharge.tsv until the charger is actually unplugged.
                boolean wasStandby = fullPluggedStandby;
                lastSampleCharging = true;
                fullPluggedStandby = true;
                unplugDebounceCount = 0;

                if (!liveChargePoints.isEmpty()) {
                    if (soc >= 99 && soc > liveChargeMaxSoc) {
                        liveChargeMaxSoc = soc;
                    }
                    Sample tail = liveChargePoints.get(liveChargePoints.size() - 1);
                    int finalSoc = Math.max(soc, liveChargeMaxSoc);
                    if (finalSoc >= 99 && tail.soc < finalSoc) {
                        long endTs = Math.max(ts, tail.ts);
                        liveChargePoints.add(new Sample(
                                endTs, 0.0, 0.0, vbat, usbV, temp, finalSoc, true, usbPower, cellV, screenOn));
                    }
                    finalizeLiveChargeLocked(false);
                    changed = true;
                } else if (!liveDischargePoints.isEmpty() && soc >= CYCLE_COMPLETE_SOC) {
                    int lastDisSoc = findLastValidSoc(liveDischargePoints);
                    if (lastDisSoc >= 0 && soc >= lastDisSoc + OFFLINE_RECHARGE_JUMP_SOC) {
                        autoArchiveLiveDischargeIfQualifiedLocked();
                        resetLiveDischargeLocked();
                        saveLiveDischargeLocked();
                        changed = true;
                    }
                }
                if (!wasStandby) {
                    changed = true;
                }
            } else {
                // Discharging / unplugged
                lastSampleCharging = false;
                fullPluggedStandby = false;

                // 1) If we just unplugged from a charging session, debounce briefly (absorbs PD/PPS re-handshake),
                //    then discard brief accidental plug-ins or immediately archive valid charging sessions.
                if (!liveChargePoints.isEmpty()) {
                    unplugDebounceCount++;
                    Sample lastChg = liveChargePoints.get(liveChargePoints.size() - 1);
                    boolean longBreak = (ts - lastChg.ts > COMPLETE_REOPEN_GAP_MS
                            || (lastChg.ts - ts) > MAX_BACKWARD_CLOCK_CLAMP_MS);
                    if (unplugDebounceCount < UNPLUG_DEBOUNCE_SAMPLES && !longBreak) {
                        return;
                    }
                    unplugDebounceCount = 0;
                    finalizeLiveChargeLocked(false);
                } else {
                    unplugDebounceCount = 0;
                }

                // 2) Offline 90%+ recharge detection: if App was killed while phone charged to 90%+,
                //    detect the SoC jump to >= 90% and roll over to a new discharge cycle!
                if (!liveDischargePoints.isEmpty() && soc >= CYCLE_COMPLETE_SOC) {
                    int lastDisSoc = findLastValidSoc(liveDischargePoints);
                    if (lastDisSoc >= 0 && soc >= lastDisSoc + OFFLINE_RECHARGE_JUMP_SOC) {
                        autoArchiveLiveDischargeIfQualifiedLocked();
                        resetLiveDischargeLocked();
                    }
                }

                // 3) Append to continuous 100-0% discharge cycle (NEVER wiped by 15-min idle gap or <90% top-up!)
                Sample lastDis = liveDischargePoints.isEmpty() ? null : liveDischargePoints.get(liveDischargePoints.size() - 1);
                if (lastDis != null && ts < lastDis.ts) {
                    if ((lastDis.ts - ts) <= MAX_BACKWARD_CLOCK_CLAMP_MS) {
                        ts = lastDis.ts;
                    } else {
                        return;
                    }
                }
                Sample next = new Sample(ts, current, power, vbat, usbV, temp, soc, false, usbPower, cellV, screenOn);
                if (isImpossibleGlitch(lastDis, next)) {
                    return;
                }
                dischargeTracker.onSample(ts, screenOn, power, soc, true);
                if (lastDis != null && ts >= lastDis.ts && ts - lastDis.ts < DEDUP_MERGE_MS) {
                    liveDischargePoints.set(liveDischargePoints.size() - 1, next);
                    if (soc >= 0 && soc != lastDis.soc) {
                        appendLiveDischargeLocked(next);
                    } else {
                        saveLiveDischargeMetaLocked(false);
                    }
                } else {
                    liveDischargePoints.add(next);
                    if (liveDischargePoints.size() > MAX_SESSION_POINTS) {
                        compressOldestHalfLocked(liveDischargePoints);
                        saveLiveDischargeLocked();
                    } else {
                        appendLiveDischargeLocked(next);
                    }
                }
                changed = true;
            }
        }
        if (changed) notifyListeners();
    }

    private static boolean isImpossibleGlitch(Sample prev, Sample next) {
        if (prev == null || next == null) return false;
        long dt = next.ts - prev.ts;
        if (dt < 0 || dt > GLITCH_WINDOW_MS) return false;
        boolean hugeSocJump = prev.soc >= 0 && next.soc >= 0 && Math.abs(next.soc - prev.soc) >= 15;
        boolean hugeTempJump = !Double.isNaN(prev.temp) && !Double.isNaN(next.temp)
                && Math.abs(next.temp - prev.temp) >= 3.0;
        return hugeSocJump && hugeTempJump;
    }

    public synchronized boolean isFullPluggedStandby() {
        return fullPluggedStandby;
    }

    public synchronized boolean isLastSampleCharging() {
        if (fullPluggedStandby) return true;
        if (!liveChargePoints.isEmpty() && liveDischargePoints.isEmpty()) return true;
        if (liveChargePoints.isEmpty() && !liveDischargePoints.isEmpty()) return false;
        return lastSampleCharging;
    }

    public synchronized boolean isChargeCyclePaused() {
        return false;
    }

    public synchronized boolean isDischargeCyclePaused() {
        return !liveDischargePoints.isEmpty() && lastSampleCharging;
    }

    // Legacy compatibility alias
    public synchronized boolean isCyclePaused() {
        return false;
    }

    public synchronized int getLiveChargeMaxSoc() {
        return liveChargeMaxSoc;
    }

    public synchronized int getLiveMaxChgSoc() {
        return liveChargeMaxSoc;
    }

    public synchronized List<Sample> getLiveChargeSamples() {
        return new ArrayList<>(liveChargePoints);
    }

    public synchronized SessionMeta getLiveChargeSummary() {
        if (liveChargePoints.isEmpty()) return null;
        return buildMeta(liveChargePoints, liveChargeProtocol, liveChargeProfile, true, chargeTracker);
    }

    public synchronized List<Sample> getLiveDischargeSamples() {
        return new ArrayList<>(liveDischargePoints);
    }

    public synchronized SessionMeta getLiveDischargeSummary() {
        if (liveDischargePoints.isEmpty()) return null;
        return buildMeta(liveDischargePoints, "", "", false, dischargeTracker);
    }

    // Active live cycle (follows current physical state: charging -> charge cycle, discharging -> discharge cycle)
    public synchronized List<Sample> getLiveSamples() {
        if (lastSampleCharging) {
            return !liveChargePoints.isEmpty() ? new ArrayList<>(liveChargePoints) : new ArrayList<>(liveDischargePoints);
        }
        return !liveDischargePoints.isEmpty() ? new ArrayList<>(liveDischargePoints) : new ArrayList<>(liveChargePoints);
    }

    public synchronized SessionMeta getLiveSummary() {
        if (lastSampleCharging) {
            if (!liveChargePoints.isEmpty()) return buildMeta(liveChargePoints, liveChargeProtocol, liveChargeProfile, true, chargeTracker);
            if (!liveDischargePoints.isEmpty()) return buildMeta(liveDischargePoints, "", "", false, dischargeTracker);
            return null;
        }
        if (!liveDischargePoints.isEmpty()) return buildMeta(liveDischargePoints, "", "", false, dischargeTracker);
        if (!liveChargePoints.isEmpty()) return buildMeta(liveChargePoints, liveChargeProtocol, liveChargeProfile, true, chargeTracker);
        return null;
    }

    public synchronized SessionMeta archiveLiveChargeNow() {
        if (liveChargePoints.size() < 2) return null;
        SessionMeta meta = buildMeta(liveChargePoints, liveChargeProtocol, liveChargeProfile, true, chargeTracker);
        writeArchiveLocked(meta, new ArrayList<>(liveChargePoints));
        notifyListeners();
        return meta;
    }

    public synchronized SessionMeta archiveLiveDischargeNow() {
        if (liveDischargePoints.size() < 2) return null;
        SessionMeta meta = buildMeta(liveDischargePoints, "", "", false, dischargeTracker);
        writeArchiveLocked(meta, new ArrayList<>(liveDischargePoints));
        notifyListeners();
        return meta;
    }

    public synchronized SessionMeta archiveCurrentNow() {
        return isLastSampleCharging() ? archiveLiveChargeNow() : archiveLiveDischargeNow();
    }

    public synchronized void clearLive() {
        resetLiveChargeLocked();
        resetLiveDischargeLocked();
        saveLiveChargeLocked();
        saveLiveDischargeLocked();
        notifyListeners();
    }

    public synchronized boolean deleteArchive(long id) {
        int idx = -1;
        for (int i = 0; i < archives.size(); i++) {
            if (archives.get(i).id == id) {
                idx = i;
                break;
            }
        }
        if (idx < 0) return false;
        archives.remove(idx);
        File f = sessionFile(id);
        if (f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        saveIndexLocked();
        notifyListeners();
        return true;
    }

    public synchronized void clearAllArchives() {
        for (SessionMeta m : archives) {
            File f = sessionFile(m.id);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        archives.clear();
        saveIndexLocked();
        notifyListeners();
    }

    public synchronized void clearArchivesByType(boolean chargingSession) {
        List<SessionMeta> kept = new ArrayList<>();
        for (SessionMeta m : archives) {
            if (m.chargingSession == chargingSession) {
                File f = sessionFile(m.id);
                if (f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            } else {
                kept.add(m);
            }
        }
        archives.clear();
        archives.addAll(kept);
        saveIndexLocked();
        notifyListeners();
    }

    public synchronized List<SessionMeta> getArchives() {
        return new ArrayList<>(archives);
    }

    public synchronized List<SessionMeta> getArchives(boolean chargingSession) {
        List<SessionMeta> out = new ArrayList<>();
        for (SessionMeta m : archives) {
            if (m.chargingSession == chargingSession) {
                out.add(m);
            }
        }
        return out;
    }

    public synchronized List<Sample> loadArchiveSamples(long id) {
        return readSamplesFile(sessionFile(id));
    }

    /**
     * Finalize the current plug-in charging session:
     * - Brief accidental plug-ins (< 60s AND < +2% SoC gain, or < 2 samples) are discarded cleanly.
     * - Valid charging sessions are immediately archived as one complete charging record.
     * - If a valid charging session reached >= 90%, it also rolls over the 100->0% discharge cycle.
     */
    private void finalizeLiveChargeLocked(boolean checkDischargeTimestamp) {
        if (liveChargePoints.isEmpty()) return;
        Sample tail = liveChargePoints.get(liveChargePoints.size() - 1);
        long completedEndTs = tail.ts;
        boolean brief = isBriefChargeSession(liveChargePoints);
        boolean reached90 = !brief && liveChargeMaxSoc >= CYCLE_COMPLETE_SOC;
        if (!brief) {
            int trimEnd = trimChargingCutoffEnd(liveChargePoints);
            List<Sample> slice = new ArrayList<>(liveChargePoints.subList(0, trimEnd));
            SessionMeta meta = buildMeta(slice, liveChargeProtocol, liveChargeProfile, true, chargeTracker);
            writeArchiveLocked(meta, slice);
        }
        resetLiveChargeLocked();
        saveLiveChargeLocked();

        if (reached90 && !liveDischargePoints.isEmpty()) {
            boolean shouldRollDischarge = !checkDischargeTimestamp
                    || liveDischargePoints.get(liveDischargePoints.size() - 1).ts <= completedEndTs + 5_000L;
            if (shouldRollDischarge) {
                autoArchiveLiveDischargeIfQualifiedLocked();
                resetLiveDischargeLocked();
                saveLiveDischargeLocked();
            }
        }
    }

    private void autoArchiveLiveDischargeIfQualifiedLocked() {
        if (liveDischargePoints.size() < AUTO_ARCHIVE_MIN_SAMPLES) return;
        List<Sample> slice = new ArrayList<>(liveDischargePoints);
        SessionMeta meta = buildMeta(slice, "", "", false, dischargeTracker);
        if (meta.effectiveDurationMs() < AUTO_ARCHIVE_MIN_SPAN_MS && slice.size() < 5) return;
        writeArchiveLocked(meta, slice);
    }

    private void writeArchiveLocked(SessionMeta meta, List<Sample> pts) {
        long id = meta.id;
        boolean exists = true;
        while (exists) {
            exists = false;
            for (SessionMeta m : archives) {
                if (m.id == id) {
                    id++;
                    exists = true;
                    break;
                }
            }
        }
        SessionMeta finalMeta = (id == meta.id) ? meta : new SessionMeta(
                id, meta.startTs, meta.endTs, meta.startSoc, meta.endSoc,
                meta.peakPower, meta.avgPower, meta.peakCurrent, meta.avgCurrent,
                meta.peakTemp, meta.avgTemp, meta.startTemp, meta.minTemp,
                meta.avgChargeEfficiency, meta.highPowerChargeMs,
                meta.maxUsbV, meta.peakUsbPower, meta.whAdded, meta.latestCellV,
                meta.activeDurationMs, meta.sampleCount, meta.protocol, meta.profile, meta.chargingSession,
                meta.screenOnMs, meta.screenOffMs, meta.deepSleepMs, meta.screenOnCount,
                meta.screenOnWh, meta.screenOffWh, meta.screenOnSocDrop, meta.screenOffSocDrop);
        writeSamplesFile(sessionFile(finalMeta.id), pts);
        archives.add(0, finalMeta);
        pruneArchivesLocked(getMaxArchives());
        saveIndexLocked();
    }

    // Prune charging and discharging archives independently (up to maxKeep each) so they never crowd each other out
    private void pruneArchivesLocked(int maxKeep) {
        int chgSeen = 0;
        int disSeen = 0;
        List<SessionMeta> kept = new ArrayList<>(archives.size());
        for (SessionMeta m : archives) {
            boolean keep;
            if (m.chargingSession) {
                chgSeen++;
                keep = chgSeen <= maxKeep;
            } else {
                disSeen++;
                keep = disSeen <= maxKeep;
            }
            if (keep) {
                kept.add(m);
            } else {
                File f = sessionFile(m.id);
                if (f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
        archives.clear();
        archives.addAll(kept);
    }

    private void resetLiveChargeLocked() {
        liveChargePoints.clear();
        liveChargeProtocol = "";
        liveChargeProfile = "";
        liveChargeMaxSoc = -1;
        unplugDebounceCount = 0;
        chargeTracker.reset();
    }

    /**
     * Brief plug-in detector: < 2 samples, OR (< 60s total/active charging AND < +2% SoC gain).
     * Brief plug-ins are completely ignored and never create charge records or reset discharge cycles.
     */
    private static boolean isBriefChargeSession(List<Sample> pts) {
        if (pts == null || pts.size() < 2) return true;
        long activeMs = 0L;
        long wallMs = Math.max(0L, pts.get(pts.size() - 1).ts - pts.get(0).ts);
        int firstSoc = -1;
        int maxSoc = -1;
        Sample prev = null;
        for (Sample s : pts) {
            if (s.soc >= 0) {
                if (firstSoc < 0) firstSoc = s.soc;
                if (s.soc > maxSoc) maxSoc = s.soc;
            }
            if (prev != null) {
                long dt = s.ts - prev.ts;
                if (dt > 0 && dt <= 60_000L) activeMs += dt;
            }
            prev = s;
        }
        long spanMs = Math.max(activeMs, wallMs);
        int socGain = (firstSoc >= 0 && maxSoc >= 0) ? (maxSoc - firstSoc) : 0;
        return spanMs < MIN_VALID_CHARGE_DURATION_MS && socGain < MIN_VALID_CHARGE_SOC_GAIN;
    }

    private void resetLiveDischargeLocked() {
        liveDischargePoints.clear();
        dischargeTracker.reset();
    }

    private static int findLastValidSoc(List<Sample> pts) {
        for (int i = pts.size() - 1; i >= 0; i--) {
            if (pts.get(i).soc >= 0) return pts.get(i).soc;
        }
        return -1;
    }

    // Preserve entire cycle timeline even on multi-hour/multi-day sessions by thinning oldest half 2:1 (peak-preserving)
    private static void compressOldestHalfLocked(List<Sample> target) {
        int half = target.size() / 2;
        List<Sample> compacted = new ArrayList<>(target.size() - half / 2);
        for (int i = 0; i < half; i += 2) {
            if (i + 1 < half) {
                Sample a = target.get(i);
                Sample b = target.get(i + 1);
                double pa = Double.isNaN(a.power) ? -1 : a.power;
                double pb = Double.isNaN(b.power) ? -1 : b.power;
                compacted.add(pb > pa ? b : a);
            } else {
                compacted.add(target.get(i));
            }
        }
        compacted.addAll(target.subList(half, target.size()));
        target.clear();
        target.addAll(compacted);
    }

    public static SessionMeta buildMeta(List<Sample> pts, String protocol, String profile, boolean chargingSession) {
        return buildMeta(pts, protocol, profile, chargingSession, null);
    }

    private static int trimChargingCutoffEnd(List<Sample> pts) {
        int endExclusive = pts.size();
        if (endExclusive > 2) {
            while (endExclusive > 2) {
                Sample tail = pts.get(endExclusive - 1);
                boolean isZeroCutoff = tail.soc >= 99
                        && (Double.isNaN(tail.power) || tail.power < 0.05)
                        && (Double.isNaN(tail.current) || Math.abs(tail.current) < 0.02);
                if (!isZeroCutoff) break;
                endExclusive--;
            }
        }
        return endExclusive;
    }

    static SessionMeta buildMeta(List<Sample> pts, String protocol, String profile,
                                 boolean chargingSession, ScreenUsageTracker tracker) {
        // Trim trailing pure-cutoff 0W samples (e.g. after 100% full termination right before Full status)
        int endExclusive = chargingSession ? trimChargingCutoffEnd(pts) : pts.size();
        long startTs = pts.get(0).ts;
        long endTs = pts.get(endExclusive - 1).ts;
        int startSoc = -1;
        int endSoc = -1;
        double peakPower = Double.NaN, sumPower = 0; int cntPower = 0;
        double peakCurPos = Double.NaN, peakCurAbs = -1, peakCurSigned = Double.NaN;
        double sumCur = 0; int cntCur = 0;
        double peakTemp = Double.NaN, minTemp = Double.NaN, sumTemp = 0, startTemp = Double.NaN; int cntTemp = 0;
        double sumEff = 0.0; int cntEff = 0;
        double maxUsbV = Double.NaN;
        double peakUsbPower = Double.NaN;
        double latestCellV = Double.NaN;
        double whAdded = 0.0;
        long activeDurationMs = 0L;
        long highPowerChargeMs = 0L;
        double wPowerArea = 0.0; long wPowerMs = 0L;
        double wCurArea = 0.0; long wCurMs = 0L;
        double wTempArea = 0.0; long wTempMs = 0L;

        Sample prev = null;
        for (int i = 0; i < endExclusive; i++) {
            Sample s = pts.get(i);
            if (s.soc >= 0) {
                if (startSoc < 0) startSoc = s.soc;
                endSoc = s.soc;
            }
            if (!Double.isNaN(s.power)) {
                if (Double.isNaN(peakPower) || s.power > peakPower) peakPower = s.power;
                sumPower += s.power;
                cntPower++;
            }
            if (!Double.isNaN(s.current)) {
                if (chargingSession && s.current > 0 && (Double.isNaN(peakCurPos) || s.current > peakCurPos)) {
                    peakCurPos = s.current;
                }
                if (Math.abs(s.current) >= peakCurAbs) {
                    peakCurAbs = Math.abs(s.current);
                    peakCurSigned = s.current;
                }
                sumCur += s.current;
                cntCur++;
            }
            if (!Double.isNaN(s.temp)) {
                if (Double.isNaN(startTemp)) startTemp = s.temp;
                if (Double.isNaN(peakTemp) || s.temp > peakTemp) peakTemp = s.temp;
                if (Double.isNaN(minTemp) || s.temp < minTemp) minTemp = s.temp;
                sumTemp += s.temp;
                cntTemp++;
            }
            if (!Double.isNaN(s.usbV) && s.usbV > 3.5 && (Double.isNaN(maxUsbV) || s.usbV > maxUsbV)) {
                maxUsbV = s.usbV;
            }
            // Only record peakUsbPower / charge efficiency when physically plausible (skip 5V buck-idle trickle)
            if (!Double.isNaN(s.usbPower) && s.usbPower > 0.1) {
                boolean plausible = !chargingSession
                        || Double.isNaN(s.power)
                        || (s.power >= 2.0 && s.usbPower >= s.power * 0.75);
                if (plausible && (Double.isNaN(peakUsbPower) || s.usbPower > peakUsbPower)) {
                    peakUsbPower = s.usbPower;
                }
                if (chargingSession && !Double.isNaN(s.power) && s.power >= 3.0
                        && s.usbPower >= s.power * 1.005 && s.usbPower <= s.power * 1.45) {
                    sumEff += (s.power / s.usbPower) * 100.0;
                    cntEff++;
                }
            }
            if (!Double.isNaN(s.cellV) && s.cellV > 2.0) {
                latestCellV = s.cellV;
            } else if (!Double.isNaN(s.vbat) && s.vbat > 2.0) {
                latestCellV = s.vbat > 5.5 ? (s.vbat / 2.0) : s.vbat;
            }
            if (prev != null) {
                long dtMs = s.ts - prev.ts;
                // Screen-off Doze alarms can stretch up to ~45-60 min under deep overnight sleep,
                // so discharge idle/transition intervals allow up to 60 min with bidirectional
                // spike protection and SoC-consistent long-Doze capping.
                boolean bothScreenOn = (prev.screenOn == 1 && s.screenOn == 1);
                long maxGapMs = chargingSession ? 60_000L
                        : (bothScreenOn ? 180_000L : 3_600_000L);
                if (dtMs > 0 && dtMs <= maxGapMs) {
                    activeDurationMs += dtMs;
                    boolean screenTransition = !chargingSession && (
                            (prev.screenOn == 0 && s.screenOn == 1)
                            || (prev.screenOn == 1 && s.screenOn == 0 && dtMs > 30_000L));
                    boolean spikeRatio = !chargingSession && !bothScreenOn && dtMs > 30_000L
                            && !Double.isNaN(prev.power) && !Double.isNaN(s.power)
                            && ((s.power > prev.power * 2.5 && s.power > 1.2)
                                || (prev.power > s.power * 2.5 && prev.power > 1.2));
                    boolean longDoze = !chargingSession && prev.screenOn != 1 && dtMs > 900_000L;
                    boolean pickSmaller = screenTransition || spikeRatio || longDoze;
                    double scaleRatio = 1.0;
                    if (!Double.isNaN(prev.power) && !Double.isNaN(s.power)) {
                        if (!chargingSession || prev.charging || s.charging) {
                            double rawMidP = pickSmaller
                                    ? Math.min(prev.power, s.power)
                                    : (prev.power + s.power) * 0.5;
                            double midP = rawMidP;
                            if (longDoze && prev.soc >= 0 && s.soc >= 0 && s.soc <= prev.soc) {
                                int socDrop = prev.soc - s.soc;
                                if (socDrop <= 1 && midP > 0.8) {
                                    double socCapW = ((socDrop + 0.5) * 0.22) / (dtMs / 3_600_000.0);
                                    if (midP > socCapW) {
                                        scaleRatio = socCapW / Math.max(1e-6, rawMidP);
                                        midP = socCapW;
                                    }
                                }
                            }
                            whAdded += midP * (dtMs / 3_600_000.0);
                            wPowerArea += midP * dtMs;
                            wPowerMs += dtMs;
                            if (chargingSession && midP >= 20.0) {
                                highPowerChargeMs += dtMs;
                            }
                        }
                    }
                    if (!Double.isNaN(prev.current) && !Double.isNaN(s.current)) {
                        double midI;
                        if (pickSmaller && !Double.isNaN(prev.power) && !Double.isNaN(s.power)) {
                            midI = (prev.power <= s.power ? prev.current : s.current) * scaleRatio;
                        } else {
                            midI = ((prev.current + s.current) * 0.5) * scaleRatio;
                        }
                        wCurArea += midI * dtMs;
                        wCurMs += dtMs;
                    }
                    if (!Double.isNaN(prev.temp) && !Double.isNaN(s.temp)) {
                        wTempArea += ((prev.temp + s.temp) * 0.5) * dtMs;
                        wTempMs += dtMs;
                    }
                }
            }
            prev = s;
        }
        // If full session reached 100% in trimmed tail, preserve endSoc=100
        for (int i = endExclusive; i < pts.size(); i++) {
            if (pts.get(i).soc > endSoc) endSoc = pts.get(i).soc;
        }
        // Discard bogus peakUsbPower if overall session peakPower was much higher (5V-only residual)
        if (chargingSession && !Double.isNaN(peakUsbPower) && !Double.isNaN(peakPower)
                && peakPower >= 8.0 && peakUsbPower < peakPower * 0.70) {
            peakUsbPower = Double.NaN;
        }
        double peakCur = (chargingSession && !Double.isNaN(peakCurPos)) ? peakCurPos : peakCurSigned;
        double avgPower = wPowerMs > 0 ? (wPowerArea / wPowerMs) : (cntPower > 0 ? sumPower / cntPower : Double.NaN);
        double avgCur = wCurMs > 0 ? (wCurArea / wCurMs) : (cntCur > 0 ? sumCur / cntCur : Double.NaN);
        double avgTemp = wTempMs > 0 ? (wTempArea / wTempMs) : (cntTemp > 0 ? sumTemp / cntTemp : Double.NaN);
        double avgEff = cntEff >= 2 ? (sumEff / cntEff) : Double.NaN;
        List<Sample> effPts = (endExclusive == pts.size()) ? pts : pts.subList(0, endExclusive);
        ScreenUsageTracker.Totals scrTot = tracker != null
                ? tracker.mergedWithSamples(effPts, !chargingSession)
                : ScreenUsageTracker.aggregateFromSamples(effPts, !chargingSession);
        long scrOnMs = scrTot.screenOnMs;
        long scrOffMs = scrTot.screenOffMs;
        long deepMs = scrTot.deepSleepMs;
        long wallMs = Math.max(0L, endTs - startTs);
        if (chargingSession && wallMs > 0L && scrOnMs + scrOffMs > wallMs) {
            long excess = (scrOnMs + scrOffMs) - wallMs;
            long cutOff = Math.min(scrOffMs, excess);
            scrOffMs -= cutOff;
            excess -= cutOff;
            if (excess > 0L) scrOnMs = Math.max(0L, scrOnMs - excess);
            deepMs = Math.min(deepMs, scrOffMs);
        }
        return new SessionMeta(
                endTs > 0 ? endTs : System.currentTimeMillis(),
                startTs, endTs, startSoc, endSoc,
                peakPower, avgPower, peakCur, avgCur,
                peakTemp, avgTemp, startTemp, minTemp, avgEff, highPowerChargeMs,
                maxUsbV, peakUsbPower, whAdded, latestCellV,
                activeDurationMs, endExclusive, protocol, profile, chargingSession,
                scrOnMs, scrOffMs, deepMs, scrTot.screenOnCount,
                scrTot.screenOnWh, scrTot.screenOffWh, scrTot.screenOnSocDrop, scrTot.screenOffSocDrop
        );
    }

    private File sessionFile(long id) {
        return new File(dir, "session_" + id + ".tsv");
    }

    private void loadIndex() {
        archives.clear();
        if (!indexFile.exists()) return;
        try {
            String text = readText(indexFile);
            JSONArray arr = new JSONArray(text);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    SessionMeta m = SessionMeta.fromJson(o);
                    if (m.id > 0 && sessionFile(m.id).exists()) {
                        archives.add(m);
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private void saveIndexLocked() {
        try {
            JSONArray arr = new JSONArray();
            for (SessionMeta m : archives) {
                arr.put(m.toJson());
            }
            writeTextAtomic(indexFile, arr.toString());
        } catch (Exception ignored) {}
    }

    private void loadLive() {
        // One-time migration from legacy single-file live_session.tsv -> dual live_charge.tsv + live_discharge.tsv
        if (!liveChargeFile.exists() && !liveDischargeFile.exists() && legacyLiveFile.exists()) {
            migrateLegacyLiveLocked();
        }

        // 1) Load live charging session: if it already ended (>2m ago or non-charging tail),
        //    finalize it immediately (discard if brief, archive if valid). Never keep a dangling "paused" charge!
        long completedChargeTailTs = -1L;
        List<Sample> chgLoaded = readSamplesFile(liveChargeFile);
        loadLiveChargeMeta();
        if (!chgLoaded.isEmpty()) {
            liveChargePoints.addAll(chgLoaded);
            int maxSoc = -1;
            for (Sample s : liveChargePoints) {
                if (s.soc >= 0 && s.soc > maxSoc) maxSoc = s.soc;
            }
            liveChargeMaxSoc = maxSoc;
            long now = System.currentTimeMillis();
            Sample tail = liveChargePoints.get(liveChargePoints.size() - 1);
            boolean stale = (now - tail.ts > COMPLETE_REOPEN_GAP_MS || !tail.charging);
            if (stale) {
                boolean brief = isBriefChargeSession(liveChargePoints);
                if (!brief) {
                    List<Sample> slice = new ArrayList<>(liveChargePoints);
                    SessionMeta meta = buildMeta(slice, liveChargeProtocol, liveChargeProfile, true, chargeTracker);
                    writeArchiveLocked(meta, slice);
                    if (liveChargeMaxSoc >= CYCLE_COMPLETE_SOC) {
                        completedChargeTailTs = tail.ts;
                    }
                }
                resetLiveChargeLocked();
                saveLiveChargeLocked();
            }
        }

        // 2) Load live discharging cycle (NEVER wiped by time gap — 100->0% full cycle!)
        List<Sample> disLoaded = readSamplesFile(liveDischargeFile);
        loadLiveDischargeMeta();
        if (!disLoaded.isEmpty()) {
            Sample disTail = disLoaded.get(disLoaded.size() - 1);
            if (completedChargeTailTs > 0 && disTail.ts <= completedChargeTailTs + 5_000L) {
                // Preceded a completed 90%+ charge that finalized on reopen -> archive & roll over cleanly!
                liveDischargePoints.addAll(disLoaded);
                autoArchiveLiveDischargeIfQualifiedLocked();
                resetLiveDischargeLocked();
                saveLiveDischargeLocked();
            } else {
                liveDischargePoints.addAll(disLoaded);
            }
        }

        // Determine which cycle was most recently updated
        long chgTailTs = liveChargePoints.isEmpty() ? -1L : liveChargePoints.get(liveChargePoints.size() - 1).ts;
        long disTailTs = liveDischargePoints.isEmpty() ? -1L : liveDischargePoints.get(liveDischargePoints.size() - 1).ts;
        lastSampleCharging = chgTailTs > disTailTs;
    }

    private void migrateLegacyLiveLocked() {
        List<Sample> legacy = readSamplesFile(legacyLiveFile);
        String legProto = "";
        String legProf = "";
        int legMaxSoc = -1;
        if (legacyLiveMetaFile.exists()) {
            try {
                JSONObject o = new JSONObject(readText(legacyLiveMetaFile));
                legProto = o.optString("protocol", "");
                legProf = o.optString("profile", "");
                legMaxSoc = o.optInt("maxChgSoc", -1);
            } catch (Exception ignored) {}
        }
        List<Sample> chg = new ArrayList<>();
        List<Sample> dis = new ArrayList<>();
        for (Sample s : legacy) {
            if (s.charging) {
                chg.add(s);
                if (s.soc >= 0 && s.soc > legMaxSoc) legMaxSoc = s.soc;
            } else {
                dis.add(s);
            }
        }
        if (!chg.isEmpty()) {
            liveChargePoints.addAll(chg);
            liveChargeProtocol = legProto;
            liveChargeProfile = legProf;
            liveChargeMaxSoc = legMaxSoc;
            saveLiveChargeLocked();
            liveChargePoints.clear();
        }
        if (!dis.isEmpty()) {
            liveDischargePoints.addAll(dis);
            saveLiveDischargeLocked();
            liveDischargePoints.clear();
        }
        //noinspection ResultOfMethodCallIgnored
        legacyLiveFile.delete();
        //noinspection ResultOfMethodCallIgnored
        legacyLiveMetaFile.delete();
    }

    private void loadLiveChargeMeta() {
        if (!liveChargeMetaFile.exists()) return;
        try {
            JSONObject o = new JSONObject(readText(liveChargeMetaFile));
            liveChargeProtocol = o.optString("protocol", "");
            liveChargeProfile = o.optString("profile", "");
            liveChargeMaxSoc = o.optInt("maxChgSoc", -1);
            chargeTracker.readFromJson(o);
        } catch (Exception ignored) {}
    }

    private void loadLiveDischargeMeta() {
        if (!liveDischargeMetaFile.exists()) return;
        try {
            JSONObject o = new JSONObject(readText(liveDischargeMetaFile));
            dischargeTracker.readFromJson(o);
        } catch (Exception ignored) {}
    }

    private void saveLiveChargeMetaIfDirtyLocked() {
        boolean trackerDirty = chargeTracker.consumeDirty();
        String sig = liveChargeProtocol + "|" + liveChargeProfile + "|" + liveChargeMaxSoc;
        if (!trackerDirty && sig.equals(savedChargeMetaSig)) return;
        savedChargeMetaSig = sig;
        try {
            JSONObject o = new JSONObject();
            o.put("protocol", liveChargeProtocol);
            o.put("profile", liveChargeProfile);
            o.put("maxChgSoc", liveChargeMaxSoc);
            chargeTracker.writeToJson(o);
            writeTextFast(liveChargeMetaFile, o.toString());
        } catch (Exception ignored) {}
    }

    private void saveLiveDischargeMetaLocked(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && !dischargeTracker.consumeDirty()) return;
        if (!force && (now - lastDischargeMetaSaveMs) < 15_000L) return;
        dischargeTracker.markClean();
        lastDischargeMetaSaveMs = now;
        try {
            JSONObject o = new JSONObject();
            dischargeTracker.writeToJson(o);
            writeTextFast(liveDischargeMetaFile, o.toString());
        } catch (Exception ignored) {}
    }

    private void appendLiveChargeLocked(Sample s) {
        appendSampleLine(liveChargeFile, s);
        saveLiveChargeMetaIfDirtyLocked();
    }

    private void appendLiveDischargeLocked(Sample s) {
        appendSampleLine(liveDischargeFile, s);
        saveLiveDischargeMetaLocked(false);
    }

    private void saveLiveChargeLocked() {
        writeSamplesFile(liveChargeFile, liveChargePoints, true);
        savedChargeMetaSig = "";
        saveLiveChargeMetaIfDirtyLocked();
    }

    private void saveLiveDischargeLocked() {
        writeSamplesFile(liveDischargeFile, liveDischargePoints, true);
        saveLiveDischargeMetaLocked(true);
    }

    private static List<Sample> readSamplesFile(File f) {
        List<Sample> out = new ArrayList<>();
        if (f == null || !f.exists()) return out;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                long ts = Long.parseLong(p[0]);
                double cur = parseOpt(p[1]);
                double pwr = parseOpt(p[2]);
                double vb = parseOpt(p[3]);
                double uv = parseOpt(p[4]);
                double tmp = p.length > 5 ? parseOpt(p[5]) : Double.NaN;
                int soc = p.length > 6 ? parseIntOpt(p[6], -1) : -1;
                boolean chg = p.length > 7 ? "1".equals(p[7]) : (!Double.isNaN(cur) && cur > 0.05);
                double usbP = p.length > 8 ? parseOpt(p[8]) : Double.NaN;
                double cellV = p.length > 9 ? parseOpt(p[9]) : Double.NaN;
                int scrOn = -1;
                if (p.length > 10 && !p[10].isEmpty()) {
                    if ("1".equals(p[10])) scrOn = 1;
                    else if ("0".equals(p[10])) scrOn = 0;
                }
                out.add(new Sample(ts, cur, pwr, vb, uv, tmp, soc, chg, usbP, cellV, scrOn));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void formatSampleLine(StringBuilder sb, Sample s) {
        sb.append(s.ts).append('\t')
                .append(fmtOpt(s.current)).append('\t')
                .append(fmtOpt(s.power)).append('\t')
                .append(fmtOpt(s.vbat)).append('\t')
                .append(fmtOpt(s.usbV)).append('\t')
                .append(fmtOpt(s.temp)).append('\t')
                .append(s.soc >= 0 ? s.soc : "").append('\t')
                .append(s.charging ? '1' : '0').append('\t')
                .append(fmtOpt(s.usbPower)).append('\t')
                .append(fmtOpt(s.cellV)).append('\t')
                .append(s.screenOn == 1 ? "1" : (s.screenOn == 0 ? "0" : "")).append('\n');
    }

    private static void appendSampleLine(File f, Sample s) {
        StringBuilder sb = new StringBuilder(64);
        formatSampleLine(sb, s);
        try (FileOutputStream fos = new FileOutputStream(f, true)) {
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private static void writeSamplesFile(File f, List<Sample> pts) {
        writeSamplesFile(f, pts, true);
    }

    private static void writeSamplesFile(File f, List<Sample> pts, boolean fsync) {
        StringBuilder sb = new StringBuilder(pts.size() * 48);
        for (Sample s : pts) {
            formatSampleLine(sb, s);
        }
        if (fsync) {
            writeTextAtomic(f, sb.toString());
        } else {
            writeTextFast(f, sb.toString());
        }
    }

    private static void writeTextFast(File f, String content) {
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(f);
    }

    private static String readText(File f) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            char[] buf = new char[2048];
            int n;
            while ((n = br.read(buf)) >= 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    private static void writeTextAtomic(File f, String content) {
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.getFD().sync();
        } catch (Exception ignored) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(f);
    }

    private static double parseOpt(String s) {
        if (s == null || s.isEmpty()) return Double.NaN;
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return Double.NaN; }
    }

    private static int parseIntOpt(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    private static String fmtOpt(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? "" : String.format(Locale.US, "%.3f", v);
    }
}
