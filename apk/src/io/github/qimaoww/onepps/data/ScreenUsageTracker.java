package io.github.qimaoww.onepps.data;

import android.os.SystemClock;

import org.json.JSONObject;

import java.util.List;

/**
 * Exact screen-on, screen-off, deep-sleep (elapsedRealtime - uptimeMillis), wakeup count,
 * and split energy/SoC drop accumulator for a single charging or discharging cycle.
 *
 * Works 100% natively without Root or extra permissions and persists across process restarts.
 */
public final class ScreenUsageTracker {
    private static final long MAX_SINGLE_INTERVAL_MS = 12L * 3_600_000L;
    private static final long MAX_POWER_INTEGRATE_SCREEN_ON_MS = 180_000L;
    private static final long MAX_POWER_INTEGRATE_SCREEN_OFF_MS = 3_600_000L;
    private static final long LONG_DOZE_CAP_THRESHOLD_MS = 900_000L;

    public static final class Totals {
        public final long screenOnMs;
        public final long screenOffMs;
        public final long deepSleepMs;
        public final int screenOnCount;
        public final double screenOnWh;
        public final double screenOffWh;
        public final int screenOnSocDrop;
        public final int screenOffSocDrop;

        public Totals(long screenOnMs, long screenOffMs, long deepSleepMs, int screenOnCount,
                      double screenOnWh, double screenOffWh, int screenOnSocDrop, int screenOffSocDrop) {
            this.screenOnMs = screenOnMs;
            this.screenOffMs = screenOffMs;
            this.deepSleepMs = deepSleepMs;
            this.screenOnCount = screenOnCount;
            this.screenOnWh = screenOnWh;
            this.screenOffWh = screenOffWh;
            this.screenOnSocDrop = screenOnSocDrop;
            this.screenOffSocDrop = screenOffSocDrop;
        }
    }

    private long screenOnMs = 0L;
    private long screenOffMs = 0L;
    private long deepSleepMs = 0L;
    private int screenOnCount = 0;
    private double screenOnWh = 0.0;
    private double screenOffWh = 0.0;
    private int screenOnSocDrop = 0;
    private int screenOffSocDrop = 0;

    private boolean anchored = false;
    private boolean lastScreenOn = false;
    private long lastWallMs = 0L;
    private long lastElapsedMs = -1L;
    private long lastUptimeMs = -1L;
    private double lastPowerW = Double.NaN;
    private int lastSoc = -1;
    private boolean dirty = false;

    public void reset() {
        screenOnMs = 0L;
        screenOffMs = 0L;
        deepSleepMs = 0L;
        screenOnCount = 0;
        screenOnWh = 0.0;
        screenOffWh = 0.0;
        screenOnSocDrop = 0;
        screenOffSocDrop = 0;
        anchored = false;
        lastScreenOn = false;
        lastWallMs = 0L;
        lastElapsedMs = -1L;
        lastUptimeMs = -1L;
        lastPowerW = Double.NaN;
        lastSoc = -1;
        dirty = true;
    }

    public boolean consumeDirty() {
        boolean d = dirty;
        dirty = false;
        return d;
    }

    public void markClean() {
        dirty = false;
    }

    public void onSample(long wallMs, int screenOnState, double powerW, int soc, boolean isDischarging) {
        if (screenOnState < 0) return;
        onSampleWithClocks(wallMs, safeElapsedRealtime(), safeUptimeMillis(),
                screenOnState == 1, powerW, soc, isDischarging);
    }

    public void onScreenTransition(long wallMs, boolean nowScreenOn, boolean isDischarging) {
        onSampleWithClocks(wallMs, safeElapsedRealtime(), safeUptimeMillis(),
                nowScreenOn, Double.NaN, -1, isDischarging);
    }

    // Package-private clock-injected entry point for deterministic unit testing
    void onSampleWithClocks(long wallMs, long elapsedMs, long uptimeMs,
                            boolean nowScreenOn, double powerW, int soc, boolean isDischarging) {
        if (!anchored) {
            anchored = true;
            lastScreenOn = nowScreenOn;
            lastWallMs = wallMs;
            lastElapsedMs = elapsedMs;
            lastUptimeMs = uptimeMs;
            lastPowerW = powerW;
            lastSoc = soc;
            if (nowScreenOn && screenOnCount == 0) {
                screenOnCount = 1;
            }
            dirty = true;
            return;
        }

        long dtWall = wallMs - lastWallMs;
        boolean sameBoot = (elapsedMs >= 0L && lastElapsedMs >= 0L && elapsedMs >= lastElapsedMs
                && uptimeMs >= 0L && lastUptimeMs >= 0L && uptimeMs >= lastUptimeMs);
        long dtMs = sameBoot ? (elapsedMs - lastElapsedMs) : dtWall;

        if (dtMs > 0L && dtMs <= MAX_SINGLE_INTERVAL_MS) {
            if (lastScreenOn) {
                screenOnMs += dtMs;
            } else {
                screenOffMs += dtMs;
                if (sameBoot) {
                    long dtUp = uptimeMs - lastUptimeMs;
                    long ds = dtMs - dtUp;
                    if (ds > 0L) {
                        deepSleepMs += Math.min(ds, dtMs);
                    }
                }
            }

            long maxPwrGap = (lastScreenOn && nowScreenOn)
                    ? MAX_POWER_INTEGRATE_SCREEN_ON_MS : MAX_POWER_INTEGRATE_SCREEN_OFF_MS;
            if (dtMs <= maxPwrGap) {
                int socDrop = (isDischarging && lastSoc >= 0 && soc >= 0 && soc <= lastSoc)
                        ? (lastSoc - soc) : -1;
                double p = pickIntervalPower(lastScreenOn, nowScreenOn, dtMs, lastPowerW, powerW, socDrop);
                if (!Double.isNaN(p) && p >= 0.0 && p <= 200.0) {
                    double wh = p * (dtMs / 3_600_000.0);
                    if (lastScreenOn) screenOnWh += wh;
                    else screenOffWh += wh;
                }
            }

            if (isDischarging && lastSoc >= 0 && soc >= 0 && soc < lastSoc) {
                int drop = lastSoc - soc;
                if (drop <= 30) {
                    if (lastScreenOn) screenOnSocDrop += drop;
                    else screenOffSocDrop += drop;
                }
            }
            dirty = true;
        }

        if (!lastScreenOn && nowScreenOn) {
            screenOnCount++;
            dirty = true;
        }

        lastScreenOn = nowScreenOn;
        lastWallMs = wallMs;
        if (elapsedMs >= 0L) lastElapsedMs = elapsedMs;
        if (uptimeMs >= 0L) lastUptimeMs = uptimeMs;
        if (!Double.isNaN(powerW)) lastPowerW = powerW;
        if (soc >= 0) lastSoc = soc;
    }

    public Totals snapshot() {
        long clampedDeep = Math.min(deepSleepMs, screenOffMs);
        return new Totals(screenOnMs, screenOffMs, clampedDeep, screenOnCount,
                screenOnWh, screenOffWh, screenOnSocDrop, screenOffSocDrop);
    }

    public Totals mergedWithSamples(List<ChargeArchiveStore.Sample> pts, boolean isDischarging) {
        Totals sTot = aggregateFromSamples(pts, isDischarging);
        long trackerTotMs = screenOnMs + screenOffMs;
        long sampleTotMs = sTot.screenOnMs + sTot.screenOffMs;
        // Choose event-accurate broadcast tracker wholesale whenever it covers >= 90% of the
        // sample timeline (prevents per-field Math.max() from double-counting lock transitions).
        if (trackerTotMs >= 5_000L && (sampleTotMs <= 0L || trackerTotMs >= (long) (sampleTotMs * 0.90))) {
            long clampedDeep = Math.min(deepSleepMs, screenOffMs);
            int cnt = screenOnCount > 0 ? screenOnCount : sTot.screenOnCount;
            return new Totals(screenOnMs, screenOffMs, clampedDeep, cnt,
                    screenOnWh, screenOffWh, screenOnSocDrop, screenOffSocDrop);
        }
        long dsMs = Math.min(deepSleepMs, sTot.screenOffMs);
        int cnt = Math.max(screenOnCount, sTot.screenOnCount);
        return new Totals(sTot.screenOnMs, sTot.screenOffMs, dsMs, cnt,
                sTot.screenOnWh, sTot.screenOffWh, sTot.screenOnSocDrop, sTot.screenOffSocDrop);
    }

    public static Totals aggregateFromSamples(List<ChargeArchiveStore.Sample> pts, boolean isDischarging) {
        if (pts == null || pts.size() < 2) {
            return new Totals(0L, 0L, 0L, 0, 0.0, 0.0, 0, 0);
        }
        long onMs = 0L;
        long offMs = 0L;
        int onCnt = 0;
        double onWh = 0.0;
        double offWh = 0.0;
        int onSoc = 0;
        int offSoc = 0;

        ChargeArchiveStore.Sample prev = null;
        for (ChargeArchiveStore.Sample s : pts) {
            if (prev == null) {
                if (s.screenOn == 1) onCnt = 1;
                prev = s;
                continue;
            }
            if (prev.screenOn == 0 && s.screenOn == 1) {
                onCnt++;
            }
            long dt = s.ts - prev.ts;
            if (dt > 0L && dt <= MAX_SINGLE_INTERVAL_MS && prev.screenOn >= 0) {
                boolean wasOn = (prev.screenOn == 1);
                if (wasOn) onMs += dt;
                else offMs += dt;

                boolean nowOn = (s.screenOn == 1);
                long maxGap = (wasOn && nowOn)
                        ? MAX_POWER_INTEGRATE_SCREEN_ON_MS : MAX_POWER_INTEGRATE_SCREEN_OFF_MS;
                if (dt <= maxGap) {
                    int drop = (isDischarging && prev.soc >= 0 && s.soc >= 0 && s.soc <= prev.soc)
                            ? (prev.soc - s.soc) : -1;
                    double effP = pickIntervalPower(wasOn, nowOn, dt, prev.power, s.power, drop);
                    if (!Double.isNaN(effP) && effP >= 0.0 && effP <= 200.0) {
                        double wh = effP * (dt / 3_600_000.0);
                        if (wasOn) onWh += wh;
                        else offWh += wh;
                    }
                }
                if (isDischarging && prev.soc >= 0 && s.soc >= 0 && s.soc < prev.soc) {
                    int drop = prev.soc - s.soc;
                    if (drop <= 30) {
                        if (wasOn) onSoc += drop;
                        else offSoc += drop;
                    }
                }
            }
            prev = s;
        }
        return new Totals(onMs, offMs, 0L, onCnt, onWh, offWh, onSoc, offSoc);
    }

    public void writeToJson(JSONObject o) throws Exception {
        o.put("scrOnMs", screenOnMs);
        o.put("scrOffMs", screenOffMs);
        o.put("deepSleepMs", Math.min(deepSleepMs, screenOffMs));
        o.put("scrOnCnt", screenOnCount);
        o.put("scrOnWh", safeNum(screenOnWh));
        o.put("scrOffWh", safeNum(screenOffWh));
        o.put("scrOnSoc", screenOnSocDrop);
        o.put("scrOffSoc", screenOffSocDrop);
        o.put("scrAnchored", anchored);
        o.put("scrLastOn", lastScreenOn);
        o.put("scrLastWall", lastWallMs);
        o.put("scrLastElapsed", lastElapsedMs);
        o.put("scrLastUptime", lastUptimeMs);
        o.put("scrLastSoc", lastSoc);
    }

    public void readFromJson(JSONObject o) {
        if (o == null) return;
        screenOnMs = Math.max(0L, o.optLong("scrOnMs", 0L));
        screenOffMs = Math.max(0L, o.optLong("scrOffMs", 0L));
        deepSleepMs = Math.min(screenOffMs, Math.max(0L, o.optLong("deepSleepMs", 0L)));
        screenOnCount = Math.max(0, o.optInt("scrOnCnt", 0));
        screenOnWh = Math.max(0.0, o.optDouble("scrOnWh", 0.0));
        screenOffWh = Math.max(0.0, o.optDouble("scrOffWh", 0.0));
        screenOnSocDrop = Math.max(0, o.optInt("scrOnSoc", 0));
        screenOffSocDrop = Math.max(0, o.optInt("scrOffSoc", 0));
        anchored = o.optBoolean("scrAnchored", false);
        lastScreenOn = o.optBoolean("scrLastOn", false);
        lastWallMs = o.optLong("scrLastWall", 0L);
        lastElapsedMs = o.optLong("scrLastElapsed", -1L);
        lastUptimeMs = o.optLong("scrLastUptime", -1L);
        lastSoc = o.optInt("scrLastSoc", -1);
        dirty = false;
    }

    /**
     * Bidirectional spike guard for screen-off and transition intervals:
     * prevents both wakeup spikes (0.1W -> 10W) and post-lock residual spikes (7.5W -> 1.5W)
     * from inflating multi-minute sleep intervals, and caps dual-wakeup deep-Doze gaps (>15m)
     * against physically possible SoC energy loss.
     */
    static double pickIntervalPower(boolean wasScreenOn, boolean nowScreenOn, long dtMs,
                                    double prevPower, double curPower) {
        return pickIntervalPower(wasScreenOn, nowScreenOn, dtMs, prevPower, curPower, -1);
    }

    static double pickIntervalPower(boolean wasScreenOn, boolean nowScreenOn, long dtMs,
                                    double prevPower, double curPower, int socDrop) {
        double p;
        if (!Double.isNaN(prevPower) && !Double.isNaN(curPower)) {
            if (!wasScreenOn || (!nowScreenOn && dtMs > 30_000L)) {
                boolean transition = (wasScreenOn != nowScreenOn);
                boolean spikeRatio = dtMs > 30_000L && (
                        (curPower > prevPower * 2.5 && curPower > 1.2)
                        || (prevPower > curPower * 2.5 && prevPower > 1.2));
                if (transition || spikeRatio || dtMs > LONG_DOZE_CAP_THRESHOLD_MS) {
                    p = Math.min(prevPower, curPower);
                } else {
                    p = (prevPower + curPower) * 0.5;
                }
            } else {
                p = (prevPower + curPower) * 0.5;
            }
        } else {
            p = !Double.isNaN(prevPower) ? prevPower : curPower;
        }
        if (!Double.isNaN(p) && !wasScreenOn && dtMs > LONG_DOZE_CAP_THRESHOLD_MS
                && socDrop >= 0 && socDrop <= 1 && p > 0.8) {
            double socCapW = ((socDrop + 0.5) * 0.22) / (dtMs / 3_600_000.0);
            if (p > socCapW) p = socCapW;
        }
        return p;
    }

    private static double safeNum(double v) {
        return (Double.isNaN(v) || Double.isInfinite(v)) ? 0.0 : v;
    }

    private static long safeElapsedRealtime() {
        try { return SystemClock.elapsedRealtime(); }
        catch (Throwable ignored) { return -1L; }
    }

    private static long safeUptimeMillis() {
        try { return SystemClock.uptimeMillis(); }
        catch (Throwable ignored) { return -1L; }
    }
}
