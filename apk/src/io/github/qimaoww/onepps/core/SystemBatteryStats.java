package io.github.qimaoww.onepps.core;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * On-demand throttled reader for Android system batterystats (--checkin + --charged header).
 *
 * Used strictly on the Battery Details tab (never inside the 2.5s hot status poll) to backfill
 * complete since-last-charge standby, screen-on, screen-off, deep-sleep, mAh discharge, and
 * system endurance estimates when keep-alive was off or the app was newly launched.
 */
public final class SystemBatteryStats {
    private static final long MIN_FETCH_INTERVAL_MS = 30_000L;
    private static final long SU_TIMEOUT_MS = 4_500L;

    private static ExecutorService exec = null;
    private static Handler mainHandler = null;

    private static volatile Snapshot cached = null;
    private static volatile long lastAttemptMs = 0L;
    private static volatile boolean fetching = false;
    private static volatile boolean suDenied = false;

    private static final Pattern PAT_SCREEN_ON_LINE = Pattern.compile(
            "Screen on:\\s*([^(\\n]+?)(?:\\([^)]*\\))?\\s*(\\d+)x");
    private static final Pattern PAT_REM_LINE = Pattern.compile(
            "(?:Battery time remaining|Estimated discharge time remaining):\\s*\\+?([^\\n]+)");
    private static final Pattern PAT_EST_SOT_LINE = Pattern.compile(
            "Estimated screen on time:\\s*\\+?([^\\n]+)");
    private static final Pattern PAT_DUR_TOKEN = Pattern.compile(
            "(\\d+)\\s*(ms|d|h|m|s)");

    public interface Callback {
        void onStatsUpdated(Snapshot snapshot);
    }

    public static final class Snapshot {
        public final long fetchedAtMs;
        public final long startClockTimeMs;
        public final long timeOnBatteryMs;
        public final long timeOnBatteryUptimeMs;
        public final long screenOnMs;
        public final long screenOffMs;
        public final long deepSleepMs;
        public final long screenOffAwakeMs;
        public final long screenDozeMs;
        public final int screenOnCount;
        public final int screenOnSocPct;
        public final int screenOffSocPct;
        public final int totalDischargeMah;
        public final int screenOnDischargeMah;
        public final int screenOffDischargeMah;
        public final long estRemainingMs;
        public final long estFullScreenOnMs;

        public Snapshot(long fetchedAtMs, long startClockTimeMs, long timeOnBatteryMs, long timeOnBatteryUptimeMs,
                        long screenOnMs, long screenOffMs, long deepSleepMs, long screenOffAwakeMs,
                        long screenDozeMs, int screenOnCount, int screenOnSocPct, int screenOffSocPct,
                        int totalDischargeMah, int screenOnDischargeMah, int screenOffDischargeMah,
                        long estRemainingMs, long estFullScreenOnMs) {
            this.fetchedAtMs = fetchedAtMs;
            this.startClockTimeMs = startClockTimeMs;
            this.timeOnBatteryMs = timeOnBatteryMs;
            this.timeOnBatteryUptimeMs = timeOnBatteryUptimeMs;
            this.screenOnMs = screenOnMs;
            this.screenOffMs = screenOffMs;
            this.deepSleepMs = deepSleepMs;
            this.screenOffAwakeMs = screenOffAwakeMs;
            this.screenDozeMs = screenDozeMs;
            this.screenOnCount = screenOnCount;
            this.screenOnSocPct = screenOnSocPct;
            this.screenOffSocPct = screenOffSocPct;
            this.totalDischargeMah = totalDischargeMah;
            this.screenOnDischargeMah = screenOnDischargeMah;
            this.screenOffDischargeMah = screenOffDischargeMah;
            this.estRemainingMs = estRemainingMs;
            this.estFullScreenOnMs = estFullScreenOnMs;
        }

        public boolean isValid() {
            return timeOnBatteryMs > 0L && (screenOnMs > 0L || screenOffMs > 0L);
        }

        public int totalSocPct() {
            int sum = 0;
            if (screenOnSocPct > 0) sum += screenOnSocPct;
            if (screenOffSocPct > 0) sum += screenOffSocPct;
            return sum;
        }
    }

    /**
     * Checks whether a system batterystats snapshot is physically consistent with the current
     * unplugged cycle (rejects un-reset cross-charge batterystats where reported discharge %
     * exceeds what is possible since 100%, or clock start predates a full-charge unplug).
     */
    public static boolean isConsistentWithCycle(Snapshot sys, long cycleStartTs, int startSoc, int endSoc) {
        if (sys == null || !sys.isValid()) return false;
        int sysDrop = sys.totalSocPct();
        if (endSoc >= 0 && endSoc <= 100 && sysDrop > 0) {
            int maxPossibleSinceFull = 100 - endSoc;
            if (sysDrop > maxPossibleSinceFull + 3) {
                return false;
            }
            if (startSoc >= 90 && startSoc >= endSoc && sysDrop > (startSoc - endSoc) + 4) {
                return false;
            }
        }
        if (startSoc >= 90 && sys.startClockTimeMs > 1_000_000_000_000L
                && cycleStartTs > 1_000_000_000_000L
                && sys.startClockTimeMs < cycleStartTs - 600_000L) {
            return false;
        }
        return true;
    }

    /**
     * Arbitrates between Android batterystats and OnePPS's unbroken native cycle tracker.
     * Prefer native tracking whenever it already captured a full-charge cycle (>=90% start,
     * >=85% wall coverage) or whenever batterystats failed to reset across the last charge.
     */
    public static boolean shouldUseForLive(boolean isLive, Snapshot sys,
                                           long appTrackedMs, long cycleWallMs,
                                           long cycleStartTs, int startSoc, int endSoc) {
        if (!isLive || sys == null || !sys.isValid()) return false;
        if (!isConsistentWithCycle(sys, cycleStartTs, startSoc, endSoc)) return false;
        boolean nativeCompleteCycle = startSoc >= 90
                && appTrackedMs >= 300_000L
                && cycleWallMs > 0L
                && appTrackedMs >= (long) (cycleWallMs * 0.85);
        if (nativeCompleteCycle) {
            return false;
        }
        return appTrackedMs < 60_000L || sys.timeOnBatteryMs > (long) (appTrackedMs * 1.15);
    }

    private SystemBatteryStats() {}

    public static Snapshot getCached() {
        return cached;
    }

    public static void resetSuDenied() {
        suDenied = false;
    }

    public static void fetchAsync(Context ctx, boolean force, Callback cb) {
        if (ctx == null) return;
        // Respect explicit KSU-linkage-only mode: do not invoke su when locked to KSU channel
        if (RootShell.CHANNEL_KSU.equals(RootShell.getChannelMode(ctx))) {
            return;
        }
        if (suDenied && !force) {
            return;
        }
        long now = System.currentTimeMillis();
        if (fetching) return;
        if (!force && cached != null && (now - lastAttemptMs) < MIN_FETCH_INTERVAL_MS) {
            return;
        }
        if (!force && lastAttemptMs > 0L && (now - lastAttemptMs) < MIN_FETCH_INTERVAL_MS) {
            return;
        }
        fetching = true;
        lastAttemptMs = now;

        getExecutor().execute(() -> {
            Snapshot parsed = null;
            try {
                String cmd =
                        "dumpsys batterystats --checkin 2>/dev/null | grep -E '^9,0,l,(bt|m|dc),'; " +
                        "dumpsys batterystats --charged 2>/dev/null | grep -E " +
                        "'Battery time remaining:|Estimated discharge time remaining:|Estimated screen on time:|Screen on:' | head -n 8";
                RootShell.Result res = RootShell.execSu(cmd, SU_TIMEOUT_MS);
                if (res != null && res.code == RootShell.ERR_ROOT_DENIED) {
                    suDenied = true;
                } else if (res != null && res.stdout != null && !res.stdout.isEmpty()) {
                    suDenied = false;
                    Snapshot s = parseOutput(res.stdout, System.currentTimeMillis());
                    if (s != null && s.isValid()) {
                        cached = s;
                        parsed = s;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                fetching = false;
            }
            if (parsed != null && cb != null) {
                final Snapshot deliver = parsed;
                getMainHandler().post(() -> cb.onStatsUpdated(deliver));
            }
        });
    }

    private static synchronized ExecutorService getExecutor() {
        if (exec == null) exec = Executors.newSingleThreadExecutor();
        return exec;
    }

    private static synchronized Handler getMainHandler() {
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        return mainHandler;
    }

    public static Snapshot parseOutput(String text, long nowMs) {
        if (text == null || text.isEmpty()) return null;

        long startClockTimeMs = 0L;
        long onBattRt = -1L;
        long onBattUp = -1L;
        long screenOffRt = -1L;
        long screenOffUp = -1L;
        long screenDozeMs = 0L;
        long screenOnMs = -1L;

        int screenOnCount = -1;
        long chargedScreenOnMs = -1L;
        int chargedScreenOnCount = -1;
        int screenOnSoc = -1;
        int screenOffSoc = -1;
        int totalMah = -1;
        int screenOffMah = -1;
        long estRemMs = -1L;
        long estSotMs = -1L;

        String[] lines = text.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("9,0,l,bt,")) {
                String[] p = line.split(",");
                // 9,0,l,bt,<starts>,<battRt>,<battUp>,<totRt>,<totUp>,<clock>,<scrOffRt>,<scrOffUp>,...[,<dozeMs>]
                if (p.length >= 12) {
                    onBattRt = parseLongOr(p[5], onBattRt);
                    onBattUp = parseLongOr(p[6], onBattUp);
                    long clk = parseLongOr(p[9], 0L);
                    if (clk > 1_000_000_000_000L) startClockTimeMs = clk;
                    screenOffRt = parseLongOr(p[10], screenOffRt);
                    screenOffUp = parseLongOr(p[11], screenOffUp);
                    if (p.length >= 16) {
                        long dz = parseLongOr(p[15], 0L);
                        if (dz >= 0L) screenDozeMs = dz;
                    }
                }
            } else if (line.startsWith("9,0,l,m,")) {
                String[] p = line.split(",");
                // 9,0,l,m,<screenOnMs>,...
                if (p.length >= 5) {
                    screenOnMs = parseLongOr(p[4], screenOnMs);
                }
            } else if (line.startsWith("9,0,l,dc,")) {
                String[] p = line.split(",");
                // 9,0,l,dc,<lowPct>,<highPct>,<scrOnPct>,<scrOffPct>,<totalMah>,<scrOffMah>,...
                if (p.length >= 10) {
                    screenOnSoc = parseIntOr(p[6], screenOnSoc);
                    screenOffSoc = parseIntOr(p[7], screenOffSoc);
                    totalMah = parseIntOr(p[8], totalMah);
                    screenOffMah = parseIntOr(p[9], screenOffMah);
                }
            } else {
                Matcher ms = PAT_SCREEN_ON_LINE.matcher(line);
                if (ms.find()) {
                    long d = parseAndroidDurationMs(ms.group(1));
                    if (d >= 0L) chargedScreenOnMs = d;
                    int cnt = parseIntOr(ms.group(2), -1);
                    if (cnt >= 0) chargedScreenOnCount = cnt;
                    continue;
                }
                Matcher mr = PAT_REM_LINE.matcher(line);
                if (mr.find()) {
                    long d = parseAndroidDurationMs(mr.group(1));
                    if (d > 0L) estRemMs = d;
                    continue;
                }
                Matcher me = PAT_EST_SOT_LINE.matcher(line);
                if (me.find()) {
                    long d = parseAndroidDurationMs(me.group(1));
                    if (d > 0L) estSotMs = d;
                }
            }
        }

        if (onBattRt <= 0L) return null;
        if (screenOnMs < 0L && chargedScreenOnMs >= 0L) {
            screenOnMs = chargedScreenOnMs;
        }
        // Only accept screenOnCount from --charged when its Screen-On duration matches --checkin
        // within +/-5 minutes, avoiding cross-bucket mismatches across Android's 24h stats rotation.
        if (chargedScreenOnCount >= 0) {
            if (screenOnMs < 0L || chargedScreenOnMs < 0L
                    || Math.abs(chargedScreenOnMs - screenOnMs) <= 300_000L) {
                screenOnCount = chargedScreenOnCount;
            }
        }
        if (screenOnMs < 0L && screenOffRt >= 0L) {
            screenOnMs = Math.max(0L, onBattRt - screenOffRt);
        }
        if (screenOffRt < 0L && screenOnMs >= 0L) {
            screenOffRt = Math.max(0L, onBattRt - screenOnMs);
        }
        if (screenOnMs < 0L) screenOnMs = 0L;
        if (screenOffRt < 0L) screenOffRt = 0L;

        long deepSleepMs = 0L;
        if (onBattUp >= 0L && onBattRt >= onBattUp) {
            deepSleepMs = onBattRt - onBattUp;
        } else if (screenOffUp >= 0L && screenOffRt >= screenOffUp) {
            deepSleepMs = screenOffRt - screenOffUp;
        }
        if (deepSleepMs > screenOffRt) deepSleepMs = screenOffRt;

        long screenOffAwakeMs = (screenOffUp >= 0L && screenOffUp <= screenOffRt)
                ? screenOffUp
                : Math.max(0L, screenOffRt - deepSleepMs);

        int screenOnMah = (totalMah >= 0 && screenOffMah >= 0)
                ? Math.max(0, totalMah - screenOffMah) : -1;

        return new Snapshot(
                nowMs, startClockTimeMs, onBattRt, Math.max(0L, onBattUp),
                screenOnMs, screenOffRt, deepSleepMs, screenOffAwakeMs, screenDozeMs,
                screenOnCount, screenOnSoc, screenOffSoc,
                totalMah, screenOnMah, screenOffMah,
                estRemMs, estSotMs
        );
    }

    public static long parseAndroidDurationMs(String s) {
        if (s == null || s.trim().isEmpty()) return -1L;
        Matcher m = PAT_DUR_TOKEN.matcher(s);
        long total = 0L;
        boolean matched = false;
        while (m.find()) {
            matched = true;
            long val = parseLongOr(m.group(1), 0L);
            String unit = m.group(2);
            if ("d".equals(unit)) total += val * 86_400_000L;
            else if ("h".equals(unit)) total += val * 3_600_000L;
            else if ("m".equals(unit)) total += val * 60_000L;
            else if ("s".equals(unit)) total += val * 1_000L;
            else if ("ms".equals(unit)) total += val;
        }
        return matched ? total : -1L;
    }

    private static long parseLongOr(String s, long def) {
        if (s == null || s.isEmpty()) return def;
        try { return Long.parseLong(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }

    private static int parseIntOr(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }
}
