package io.github.qimaoww.onepps.ui.battery;

import android.graphics.Color;
import android.graphics.Path;
import android.os.BatteryManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.github.qimaoww.onepps.core.SystemBatteryStats;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;

/**
 * Pure formatting, monotone spline interpolation, and downsampling utilities
 * shared by battery detail curves and archive rows.
 */
public final class BatteryFormatters {
    private BatteryFormatters() {}

    public static final class Pt {
        public final float x;
        public final float y;

        public Pt(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }

    public static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    public static String mapAndroidHealth(int h) {
        if (h == BatteryManager.BATTERY_HEALTH_OVERHEAT) return "Overheat";
        if (h == BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE) return "Over voltage";
        if (h == BatteryManager.BATTERY_HEALTH_DEAD || h == BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE) return "Dead";
        if (h == BatteryManager.BATTERY_HEALTH_COLD) return "Cold";
        return "Good";
    }

    public static String buildShortBadge(ChargeArchiveStore.SessionMeta m) {
        if (m == null) return "";
        String p = m.protocol;
        if ("PPS 快充".equals(p)) p = "PPS";
        else if ("PD 快充".equals(p)) p = "PD";
        else if ("UFCS 快充".equals(p)) p = "UFCS";
        else if ("SuperVOOC".equalsIgnoreCase(p)) p = "SVOOC";
        else if ("未连接".equals(p)) p = "";

        StringBuilder sb = new StringBuilder();
        if (!p.isEmpty()) sb.append(p);
        if (!m.profile.isEmpty()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(m.profile.replace(" ", ""));
        }
        return sb.toString();
    }

    public static String buildArchiveSubline(ChargeArchiveStore.SessionMeta m) {
        String dur = formatElapsedCompact(m.effectiveDurationMs());
        StringBuilder sb = new StringBuilder();
        sb.append(dur);
        if (!m.chargingSession && m.screenOnMs >= 60_000L) {
            sb.append(" · 亮屏 ").append(formatElapsedCompact(m.screenOnMs));
            if (m.startSoc >= 0 && m.endSoc >= 0) {
                sb.append(" · ").append(m.startSoc).append("→").append(m.endSoc).append("%");
            }
            return sb.toString();
        }
        if (m.startSoc >= 0 && m.endSoc >= 0) {
            sb.append(" · ").append(m.startSoc).append("→").append(m.endSoc).append("%");
        }
        String wh = formatWh(m.whAdded, m.chargingSession);
        if (!"—".equals(wh)) sb.append(" · ").append(wh);
        sb.append(" · 峰").append(fmtWCompact(m.peakPower));
        if (!Double.isNaN(m.peakTemp) && m.peakTemp > 0) {
            sb.append(" · ").append(String.format(Locale.US, "%.0f°C", m.peakTemp));
        }
        return sb.toString();
    }

    public static String formatDateTime(long ts) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(ts));
    }

    public static String formatClockHm(long ts) {
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ts));
    }

    public static float mapTimeX(long ts, long startTs, long spanMs, float plotL, float plotW) {
        if (spanMs <= 0L) return plotL + plotW;
        double frac = (double) (ts - startTs) / (double) spanMs;
        if (frac < 0.0) frac = 0.0;
        else if (frac > 1.0) frac = 1.0;
        return plotL + (float) (frac * plotW);
    }

    public static int findNearestByTime(List<ChargeArchiveStore.Sample> pts, long targetTs) {
        int n = pts == null ? 0 : pts.size();
        if (n <= 1) return 0;
        int lo = 0, hi = n - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (pts.get(mid).ts < targetTs) lo = mid + 1;
            else hi = mid;
        }
        if (lo > 0) {
            long dCur = Math.abs(pts.get(lo).ts - targetTs);
            long dPrev = Math.abs(pts.get(lo - 1).ts - targetTs);
            if (dPrev <= dCur) return lo - 1;
        }
        return lo;
    }

    public static String formatTimeRange(long startTs, long endTs) {
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
        String a = hm.format(new Date(startTs));
        String b = hm.format(new Date(endTs));
        return a.equals(b) ? a : (a + "~" + b);
    }

    public static boolean shouldUseSystemStats(ChargeArchiveStore.SessionMeta m,
                                               SystemBatteryStats.Snapshot sys,
                                               boolean isLive) {
        if (m == null) return isLive && sys != null && sys.isValid();
        long appTrackedMs = m.screenOnMs + m.screenOffMs;
        return SystemBatteryStats.shouldUseForLive(
                isLive, sys, appTrackedMs, m.effectiveDurationMs(),
                m.startTs, m.startSoc, m.endSoc);
    }

    public static boolean isSystemStatsConsistent(ChargeArchiveStore.SessionMeta m,
                                                  SystemBatteryStats.Snapshot sys) {
        if (sys == null || !sys.isValid()) return false;
        if (m == null) return true;
        return SystemBatteryStats.isConsistentWithCycle(sys, m.startTs, m.startSoc, m.endSoc);
    }

    /**
     * For charging sessions that lingered at 99-100% trickle saturation (>=60s), returns the
     * duration up to the first sample reaching endSoc so %/h and per-10% speed are not diluted.
     */
    public static long computeChargeSpeedDurationMs(ChargeArchiveStore.SessionMeta m,
                                                    List<ChargeArchiveStore.Sample> pts) {
        if (m == null) return 0L;
        long fullDurMs = m.effectiveDurationMs();
        if (pts == null || pts.size() < 2 || m.endSoc < 99 || m.startSoc < 0 || (m.endSoc - m.startSoc) < 5) {
            return fullDurMs;
        }
        long startTs = pts.get(0).ts;
        for (int i = 0; i < pts.size(); i++) {
            ChargeArchiveStore.Sample s = pts.get(i);
            if (s.soc >= m.endSoc) {
                long reachDur = s.ts - startTs;
                if (reachDur >= 45_000L && fullDurMs - reachDur >= 60_000L) {
                    return reachDur;
                }
                break;
            }
        }
        return fullDurMs;
    }

    public static long computeActiveElapsedMs(List<ChargeArchiveStore.Sample> pts, int upToIndex) {
        if (pts == null || pts.size() < 2 || upToIndex <= 0) return 0L;
        int end = Math.min(upToIndex, pts.size() - 1);
        return Math.max(0L, pts.get(end).ts - pts.get(0).ts);
    }

    public static String formatElapsedCompact(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        if (sec < 60) return sec + "s";
        long min = sec / 60;
        long rem = sec % 60;
        if (min < 60) return (min < 5 && rem > 0) ? (min + "m" + rem + "s") : (min + "m");
        long hr = min / 60;
        long rmin = min % 60;
        return hr + "h" + (rmin < 10 ? "0" : "") + rmin + "m";
    }

    public static String formatDurationSpaced(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        if (sec < 60) return sec + "s";
        long min = sec / 60;
        long rem = sec % 60;
        if (min < 60) return rem > 0 && min < 20 ? (min + "m " + rem + "s") : (min + "m");
        long hr = min / 60;
        long rmin = min % 60;
        return hr + "h " + (rmin < 10 ? "0" : "") + rmin + "m";
    }

    public static String formatWh(double wh, boolean charging) {
        if (Double.isNaN(wh) || wh < 0.005) return "—";
        String sign = charging ? "+" : "-";
        return sign + String.format(Locale.US, wh >= 10.0 ? "%.1fWh" : "%.2fWh", wh);
    }

    public static String fmtWSpaced(double v) {
        if (Double.isNaN(v)) return "—";
        return String.format(Locale.US, Math.abs(v) >= 10.0 ? "%.1f W" : "%.2f W", v);
    }

    public static String fmtASpaced(double v) {
        if (Double.isNaN(v)) return "—";
        String p = v > 0.004 ? "+" : "";
        return p + String.format(Locale.US, "%.2f A", v);
    }

    public static String fmtWCompact(double v) {
        if (Double.isNaN(v)) return "—";
        return String.format(Locale.US, Math.abs(v) >= 10.0 ? "%.1fW" : "%.2fW", v);
    }

    public static String fmtACompact(double v) {
        if (Double.isNaN(v)) return "—";
        String p = v > 0.004 ? "+" : "";
        return p + String.format(Locale.US, "%.2fA", v);
    }

    public static double parseDoubleOrNaN(String s) {
        if (s == null || s.isEmpty()) return Double.NaN;
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return Double.NaN; }
    }

    public static int parseIntOr(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    public static void buildMonotonePath(Path out, List<Pt> pts) {
        out.reset();
        int n = pts.size();
        if (n == 0) return;
        out.moveTo(pts.get(0).x, pts.get(0).y);
        if (n == 1) return;
        if (n == 2) { out.lineTo(pts.get(1).x, pts.get(1).y); return; }
        float[] dx = new float[n - 1];
        float[] m = new float[n - 1];
        for (int i = 0; i < n - 1; i++) {
            dx[i] = Math.max(0.001f, pts.get(i + 1).x - pts.get(i).x);
            m[i] = (pts.get(i + 1).y - pts.get(i).y) / dx[i];
        }
        float[] t = new float[n];
        t[0] = m[0];
        t[n - 1] = m[n - 2];
        for (int i = 1; i < n - 1; i++) t[i] = (m[i - 1] * m[i] <= 0f) ? 0f : (m[i - 1] + m[i]) * 0.5f;
        for (int i = 0; i < n - 1; i++) {
            if (Math.abs(m[i]) < 1e-6f) { t[i] = 0f; t[i + 1] = 0f; }
            else {
                float a = t[i] / m[i], b = t[i + 1] / m[i];
                float h = (float) Math.hypot(a, b);
                if (h > 3f) { float s = 3f / h; t[i] = s * a * m[i]; t[i + 1] = s * b * m[i]; }
            }
        }
        for (int i = 0; i < n - 1; i++) {
            float step = dx[i] / 3f;
            out.cubicTo(
                    pts.get(i).x + step, pts.get(i).y + t[i] * step,
                    pts.get(i + 1).x - step, pts.get(i + 1).y - t[i + 1] * step,
                    pts.get(i + 1).x, pts.get(i + 1).y);
        }
    }

    /**
     * Time-aware peak- & transition-preserving downsampler:
     * keeps sparse screen-off samples evenly represented across real wall time while
     * preserving screen-on transitions and peak power bursts within each time bucket.
     */
    public static List<ChargeArchiveStore.Sample> downsample(List<ChargeArchiveStore.Sample> src, int maxN) {
        if (src == null) return new ArrayList<>();
        int n = src.size();
        if (n <= maxN || maxN < 4) return new ArrayList<>(src);

        long startTs = src.get(0).ts;
        long endTs = src.get(n - 1).ts;
        long span = endTs - startTs;
        if (span <= 0L) {
            List<ChargeArchiveStore.Sample> out = new ArrayList<>(maxN);
            double step = (double) (n - 1) / (maxN - 1);
            for (int i = 0; i < maxN; i++) {
                out.add(src.get(Math.min(n - 1, (int) Math.round(i * step))));
            }
            return out;
        }

        // Partition interior points into equal time buckets; emit up to 2 key points per bucket
        // (screen-state transition + power peak) so real-time geometry stays faithful <= maxN.
        int bucketCount = Math.max(1, (maxN - 2) / 2);
        List<ChargeArchiveStore.Sample> out = new ArrayList<>(maxN);
        out.add(src.get(0));

        int idx = 1;
        for (int b = 0; b < bucketCount && idx < n - 1; b++) {
            long bEnd = startTs + (long) (((double) (b + 1) / bucketCount) * span);
            int firstIdx = -1;
            int peakIdx = -1;
            double peakP = -1.0;
            int transIdx = -1;
            while (idx < n - 1 && src.get(idx).ts <= bEnd) {
                ChargeArchiveStore.Sample s = src.get(idx);
                if (firstIdx < 0) firstIdx = idx;
                double p = Double.isNaN(s.power) ? -1.0 : s.power;
                if (p > peakP) {
                    peakP = p;
                    peakIdx = idx;
                }
                if (transIdx < 0 && s.screenOn >= 0 && src.get(idx - 1).screenOn >= 0
                        && s.screenOn != src.get(idx - 1).screenOn) {
                    transIdx = idx;
                }
                idx++;
            }
            if (firstIdx < 0) continue;
            int chosenA = transIdx >= 0 ? transIdx : firstIdx;
            int chosenB = peakIdx >= 0 ? peakIdx : firstIdx;
            if (chosenA == chosenB) {
                out.add(src.get(chosenA));
            } else if (chosenA < chosenB) {
                out.add(src.get(chosenA));
                out.add(src.get(chosenB));
            } else {
                out.add(src.get(chosenB));
                out.add(src.get(chosenA));
            }
        }
        out.add(src.get(n - 1));
        return out;
    }

    public static int withAlpha(int c, int a) {
        return Color.argb(a, Color.red(c), Color.green(c), Color.blue(c));
    }
}
