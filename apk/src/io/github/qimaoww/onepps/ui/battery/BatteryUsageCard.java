package io.github.qimaoww.onepps.ui.battery;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.qimaoww.onepps.core.OplusProtocolHelper;
import io.github.qimaoww.onepps.core.SystemBatteryStats;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.dialog.OnePpsDialog;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.SegmentedBarView;

/**
 * Adaptive Battery Usage & Efficiency card placed right below the Blue Hero Card:
 * - Discharging mode: "续航与亮屏" (standby, SOT, screen-off, deep-sleep vs awake bar,
 *   drain rates, consumption, wakeup count, deep-sleep ratio, endurance estimates).
 * - Charging mode: "充电效率与时长" (duration, ETA to full / avg speed, SoC gain,
 *   screen-off vs screen-on charge bar, charge speed, time per 10%, mAh added, efficiency).
 */
final class BatteryUsageCard {

    private final Activity ctx;
    private final ThemePalette pal;

    private TextView titleView;
    private TextView sourceBadge;
    private final TextView[] kpiLabels = new TextView[3];
    private final TextView[] kpiValues = new TextView[3];
    private LinearLayout barSection;
    private SegmentedBarView segBar;
    private final View[] legDots = new View[3];
    private final TextView[] legTexts = new TextView[3];
    private final LinearLayout[] legItems = new LinearLayout[3];
    private final LinearLayout[] statRows = new LinearLayout[4];
    private final TextView[] statKeys = new TextView[8];
    private final TextView[] statVals = new TextView[8];

    private boolean lastChargingMode = false;
    private long lastScreenDozeMs = 0L;

    BatteryUsageCard(Activity ctx, ThemePalette pal) {
        this.ctx = ctx;
        this.pal = pal;
    }

    LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 15), UiKit.dp(ctx, 16), UiKit.dp(ctx, 15));
        card.setBackground(UiKit.roundedBox(ctx, pal.card, 22));
        card.setClipChildren(true);
        card.setClipToPadding(true);
        card.setClipToOutline(true);

        // Header: title + circular ? help button + right source badge
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        titleView = new TextView(ctx);
        titleView.setText("续航与亮屏");
        titleView.setTextColor(pal.ink);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        hdr.addView(titleView);

        TextView helpBtn = UiKit.buildHelpBtn(ctx, pal, this::showHelpDialog);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 18), UiKit.dp(ctx, 18));
        hbLp.leftMargin = UiKit.dp(ctx, 6);
        hdr.addView(helpBtn, hbLp);

        hdr.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        sourceBadge = new TextView(ctx);
        sourceBadge.setText("本周期");
        sourceBadge.setTextColor(pal.accent);
        sourceBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        sourceBadge.setTypeface(Typeface.DEFAULT_BOLD);
        sourceBadge.setSingleLine(true);
        sourceBadge.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 2.5f), UiKit.dp(ctx, 8), UiKit.dp(ctx, 2.5f));
        sourceBadge.setBackground(UiKit.roundedBox(ctx, pal.tint, 8));
        hdr.addView(sourceBadge);
        card.addView(hdr);
        MotionFx.expandTouchTarget(card, helpBtn, 48);

        // Top 3-column Hero KPI row
        LinearLayout kpiRow = new LinearLayout(ctx);
        kpiRow.setOrientation(LinearLayout.HORIZONTAL);
        kpiRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krLp.topMargin = UiKit.dp(ctx, 12);
        for (int i = 0; i < 3; i++) {
            if (i > 0) {
                View d = new View(ctx);
                d.setBackgroundColor(pal.line);
                kpiRow.addView(d, new LinearLayout.LayoutParams(Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 28)));
            }
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(UiKit.dp(ctx, 2), 0, UiKit.dp(ctx, 2), 0);

            TextView k = new TextView(ctx);
            k.setTextColor(pal.muted);
            k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            k.setSingleLine(true);
            k.setGravity(Gravity.CENTER);
            col.addView(k);

            TextView v = new TextView(ctx);
            v.setText("—");
            v.setTextColor(i == 1 ? pal.accent : pal.ink);
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            v.setTypeface(Typeface.DEFAULT_BOLD);
            v.setFontFeatureSettings("tnum");
            v.setSingleLine(true);
            v.setEllipsize(TextUtils.TruncateAt.END);
            v.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vLp.topMargin = UiKit.dp(ctx, 3);
            col.addView(v, vLp);

            kpiLabels[i] = k;
            kpiValues[i] = v;
            kpiRow.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(kpiRow, krLp);

        // Segmented distribution bar + compact legend
        barSection = new LinearLayout(ctx);
        barSection.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bsLp.topMargin = UiKit.dp(ctx, 11);

        segBar = new SegmentedBarView(ctx, pal.inset);
        barSection.addView(segBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 8)));

        LinearLayout legRow = new LinearLayout(ctx);
        legRow.setOrientation(LinearLayout.HORIZONTAL);
        legRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lgLp.topMargin = UiKit.dp(ctx, 6);
        for (int i = 0; i < 3; i++) {
            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(i == 0 ? (Gravity.START | Gravity.CENTER_VERTICAL)
                    : (i == 2 ? (Gravity.END | Gravity.CENTER_VERTICAL) : Gravity.CENTER));

            View dot = new View(ctx);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 6.5f), UiKit.dp(ctx, 6.5f));
            dLp.rightMargin = UiKit.dp(ctx, 4);
            item.addView(dot, dLp);

            TextView tv = new TextView(ctx);
            tv.setTextColor(pal.muted);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.6f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setFontFeatureSettings("tnum");
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            item.addView(tv);

            legDots[i] = dot;
            legTexts[i] = tv;
            legItems[i] = item;
            legRow.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        barSection.addView(legRow, lgLp);
        card.addView(barSection, bsLp);

        // Divider + 4 compact 2-column metric rows
        card.addView(UiKit.buildHairline(ctx, pal, 11, 8));
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r > 0) rLp.topMargin = UiKit.dp(ctx, 7);

            int base = r * 2;
            addPairCell(row, base);
            View sep = new View(ctx);
            sep.setBackgroundColor(pal.line);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 13));
            sLp.leftMargin = UiKit.dp(ctx, 8);
            sLp.rightMargin = UiKit.dp(ctx, 8);
            row.addView(sep, sLp);
            addPairCell(row, base + 1);

            statRows[r] = row;
            card.addView(row, rLp);
        }

        return card;
    }

    private void addPairCell(LinearLayout row, int idx) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);

        TextView k = new TextView(ctx);
        k.setTextColor(pal.muted);
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        k.setSingleLine(true);
        cell.addView(k);

        TextView v = new TextView(ctx);
        v.setText("—");
        v.setTextColor(pal.ink);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setFontFeatureSettings("tnum");
        v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vLp.leftMargin = UiKit.dp(ctx, 4);
        cell.addView(v, vLp);

        statKeys[idx] = k;
        statVals[idx] = v;
        row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    void render(ChargeArchiveStore.SessionMeta meta, List<ChargeArchiveStore.Sample> pts,
                Map<String, String> lastStatus, SystemBatteryStats.Snapshot sysStats,
                boolean isLive, boolean chargingCycle, boolean fullPluggedStandby) {
        if (titleView == null) return;
        lastChargingMode = chargingCycle;
        if (chargingCycle) {
            renderCharging(meta, pts, lastStatus, isLive, fullPluggedStandby);
        } else {
            renderDischarging(meta, pts, lastStatus, sysStats, isLive);
        }
    }

    private void renderDischarging(ChargeArchiveStore.SessionMeta m, List<ChargeArchiveStore.Sample> pts,
                                   Map<String, String> lastStatus, SystemBatteryStats.Snapshot sys,
                                   boolean isLive) {
        titleView.setText("续航与亮屏");
        int barBlue = pal.blue;
        int barGreen = pal.dark ? Color.parseColor("#34D399") : Color.parseColor("#16A34A");
        int barAmber = pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#F59E0B");
        int amberText = pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#B45309");

        long appTrackedMs = m != null ? (m.screenOnMs + m.screenOffMs) : 0L;
        long sysTotalMs = (sys != null && sys.isValid()) ? sys.timeOnBatteryMs : 0L;
        // Prefer OnePPS's unbroken native cycle tracker whenever it covers equal or more time
        // than Android batterystats (which auto-rotates at 24h on long-endurance devices).
        boolean useSys = isLive && sysTotalMs > 0L
                && (appTrackedMs < 60_000L || sysTotalMs > appTrackedMs * 1.15);
        long cycleWallMs = m != null ? m.effectiveDurationMs() : 0L;
        if (useSys) {
            setBadge("自上次充满", pal.tint, pal.accent);
        } else if (isLive) {
            if (appTrackedMs >= 60_000L && cycleWallMs > appTrackedMs + 10L * 60_000L
                    && appTrackedMs < cycleWallMs * 0.85) {
                setBadge("已追踪 " + BatteryFormatters.formatElapsedCompact(appTrackedMs), pal.tint, pal.accent);
            } else {
                setBadge("本周期追踪", pal.tint, pal.accent);
            }
        } else {
            setBadge("存档周期", pal.inset, pal.muted);
        }

        long totalMs = 0L;
        long screenOnMs = 0L;
        long screenOffMs = 0L;
        long deepSleepMs = 0L;
        long awakeOffMs = 0L;
        int screenOnCount = -1;
        int onSocPct = -1;
        int offSocPct = -1;
        int onMah = -1;
        int offMah = -1;
        double onWh = 0.0;
        double offWh = 0.0;
        long estRemMs = -1L;
        long estFullSotMs = -1L;
        lastScreenDozeMs = 0L;

        if (useSys) {
            totalMs = sys.timeOnBatteryMs;
            screenOnMs = sys.screenOnMs;
            screenOffMs = sys.screenOffMs;
            deepSleepMs = sys.deepSleepMs;
            awakeOffMs = sys.screenOffAwakeMs;
            screenOnCount = sys.screenOnCount;
            onSocPct = sys.screenOnSocPct;
            offSocPct = sys.screenOffSocPct;
            onMah = sys.screenOnDischargeMah;
            offMah = sys.screenOffDischargeMah;
            estRemMs = sys.estRemainingMs;
            estFullSotMs = sys.estFullScreenOnMs;
            lastScreenDozeMs = sys.screenDozeMs;
            if (m != null) {
                onWh = m.screenOnWh;
                offWh = m.screenOffWh;
            }
        } else if (m != null) {
            screenOnMs = m.screenOnMs;
            screenOffMs = m.screenOffMs;
            deepSleepMs = m.deepSleepMs;
            awakeOffMs = Math.max(0L, screenOffMs - deepSleepMs);
            totalMs = Math.max(m.effectiveDurationMs(), screenOnMs + screenOffMs);
            if (screenOnMs + screenOffMs == 0L && totalMs > 0L) {
                // Legacy session before screen tracking existed
                screenOnMs = -1L;
                screenOffMs = -1L;
            }
            screenOnCount = m.screenOnCount > 0 ? m.screenOnCount : -1;
            onSocPct = m.screenOnSocDrop > 0 ? m.screenOnSocDrop : -1;
            offSocPct = m.screenOffSocDrop > 0 ? m.screenOffSocDrop : -1;
            onWh = m.screenOnWh;
            offWh = m.screenOffWh;
        }

        // Top 3 hero KPIs
        kpiLabels[0].setText("离电待机");
        kpiValues[0].setText(totalMs > 0L ? BatteryFormatters.formatDurationSpaced(totalMs) : "—");
        kpiValues[0].setTextColor(pal.ink);

        kpiLabels[1].setText("亮屏时间");
        kpiValues[1].setText(screenOnMs >= 0L && totalMs > 0L ? BatteryFormatters.formatDurationSpaced(screenOnMs) : "—");
        kpiValues[1].setTextColor(pal.accent);

        kpiLabels[2].setText("息屏时间");
        kpiValues[2].setText(screenOffMs >= 0L && totalMs > 0L ? BatteryFormatters.formatDurationSpaced(screenOffMs) : "—");
        kpiValues[2].setTextColor(pal.ink);

        // 3-segment distribution bar
        long knownSum = Math.max(0L, screenOnMs) + Math.max(0L, screenOffMs);
        if (knownSum > 0L && screenOnMs >= 0L && screenOffMs >= 0L) {
            barSection.setVisibility(View.VISIBLE);
            float fOn = (float) screenOnMs / knownSum;
            float fDeep = (float) deepSleepMs / knownSum;
            float fWake = (float) awakeOffMs / knownSum;
            segBar.setSegments(new float[]{fOn, fDeep, fWake}, new int[]{barBlue, barGreen, barAmber});

            int onPct = Math.round(fOn * 100f);
            setLegendItem(0, true, barBlue, "亮屏 " + onPct + "%");
            setLegendItem(1, true, barGreen, "深睡 " + BatteryFormatters.formatElapsedCompact(deepSleepMs));
            setLegendItem(2, true, barAmber, "唤醒 " + BatteryFormatters.formatElapsedCompact(awakeOffMs));
            legItems[0].setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            legItems[1].setGravity(Gravity.CENTER);
            legItems[2].setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        } else {
            barSection.setVisibility(View.GONE);
        }

        // Compute drain rates (%/h)
        double onRate = Double.NaN;
        double offRate = Double.NaN;
        int fccMah = parsePositiveInt(lastStatus != null ? lastStatus.get("batt_fcc_mah") : null, 5500);
        if (screenOnMs >= 180_000L) {
            double hrs = screenOnMs / 3_600_000.0;
            if (onSocPct > 0) {
                onRate = onSocPct / hrs;
            } else if (onMah > 0 && fccMah > 500) {
                onRate = (onMah * 100.0 / fccMah) / hrs;
            } else if (onWh > 0.05 && fccMah > 500) {
                double fullWh = fccMah * 3.88 / 1000.0;
                onRate = (onWh * 100.0 / fullWh) / hrs;
            }
        }
        if (screenOffMs >= 300_000L) {
            double hrs = screenOffMs / 3_600_000.0;
            if (offSocPct > 0) {
                offRate = offSocPct / hrs;
            } else if (offMah > 0 && fccMah > 500) {
                offRate = (offMah * 100.0 / fccMah) / hrs;
            } else if (offWh > 0.02 && fccMah > 500) {
                double fullWh = fccMah * 3.88 / 1000.0;
                offRate = (offWh * 100.0 / fullWh) / hrs;
            }
        }

        // Fallback endurance calculations (borrow system ML estimates when local rate not yet ready)
        if (estFullSotMs <= 0L && !Double.isNaN(onRate) && onRate >= 2.0 && onRate <= 80.0) {
            estFullSotMs = Math.round((100.0 / onRate) * 3_600_000.0);
        }
        if (isLive && estFullSotMs <= 0L && sys != null && sys.estFullScreenOnMs > 0L) {
            estFullSotMs = sys.estFullScreenOnMs;
        }
        if (isLive && estRemMs <= 0L && m != null && totalMs >= 600_000L) {
            int curSoc = resolveLiveSoc(pts, lastStatus, m);
            int dropped = (m.startSoc >= 0 && curSoc >= 0) ? (m.startSoc - curSoc) : -1;
            if (curSoc > 0 && dropped >= 2) {
                double overallRate = dropped / (totalMs / 3_600_000.0);
                if (overallRate >= 0.3 && overallRate <= 80.0) {
                    estRemMs = Math.round((curSoc / overallRate) * 3_600_000.0);
                }
            }
        }
        if (isLive && estRemMs <= 0L && sys != null && sys.estRemainingMs > 0L) {
            estRemMs = sys.estRemainingMs;
        }

        // Row 1: Drain rates
        setPair(0, "亮屏掉电", formatRatePctPerHr(onRate), pal.accent);
        setPair(1, "息屏掉电", formatRatePctPerHr(offRate),
                (!Double.isNaN(offRate) && offRate >= 2.0) ? amberText : pal.green);

        // Row 2: Consumption (mAh unified across system & native modes, fallback Wh)
        if (onMah <= 0 && onSocPct > 0 && fccMah > 500) {
            onMah = (int) Math.round(fccMah * (onSocPct / 100.0));
        }
        if (offMah <= 0 && offSocPct > 0 && fccMah > 500) {
            offMah = (int) Math.round(fccMah * (offSocPct / 100.0));
        }
        String onCons = onMah > 0 ? (onMah + " mAh")
                : (onWh >= 0.02 ? String.format(Locale.US, "%.2f Wh", onWh) : "—");
        String offCons = offMah > 0 ? (offMah + " mAh")
                : (offWh >= 0.02 ? String.format(Locale.US, "%.2f Wh", offWh) : "—");
        setPair(2, "亮屏消耗", onCons, pal.ink);
        setPair(3, "息屏消耗", offCons, pal.ink);

        // Row 3: Wakeup count + Deep Sleep ratio (of screen-off time)
        setPair(4, "亮屏次数", screenOnCount > 0 ? (screenOnCount + " 次") : "—", pal.ink);
        double deepRatio = (screenOffMs >= 60_000L && (deepSleepMs > 0L || useSys))
                ? (deepSleepMs * 100.0 / screenOffMs) : Double.NaN;
        int deepCol = (!Double.isNaN(deepRatio) && deepRatio < 45.0) ? amberText : pal.green;
        setPair(5, "深睡占比", !Double.isNaN(deepRatio) ? String.format(Locale.US, "%.1f%%", deepRatio) : "—", deepCol);

        // Row 4: Estimates (live shows 预计续航 | 折算亮屏; archive shows only when 折算亮屏 available)
        statRows[0].setVisibility(View.VISIBLE);
        statRows[1].setVisibility(View.VISIBLE);
        statRows[2].setVisibility(View.VISIBLE);
        if (isLive) {
            statRows[3].setVisibility(View.VISIBLE);
            setPair(6, "预计续航", estRemMs > 0L ? BatteryFormatters.formatDurationSpaced(estRemMs) : "—", pal.ink);
            setPair(7, "折算亮屏", estFullSotMs > 0L ? BatteryFormatters.formatDurationSpaced(estFullSotMs) : "—", pal.accent);
        } else if (estFullSotMs > 0L) {
            statRows[3].setVisibility(View.VISIBLE);
            setPair(6, "折算亮屏", BatteryFormatters.formatDurationSpaced(estFullSotMs), pal.accent);
            String whStr = m != null ? BatteryFormatters.formatWh(m.whAdded, false) : "—";
            setPair(7, "周期能耗", whStr, pal.ink);
        } else {
            statRows[3].setVisibility(View.GONE);
        }
    }

    private void renderCharging(ChargeArchiveStore.SessionMeta m, List<ChargeArchiveStore.Sample> pts,
                                Map<String, String> lastStatus, boolean isLive, boolean fullPluggedStandby) {
        titleView.setText("充电效率与时长");
        int barBlue = pal.blue;
        int barGreen = pal.dark ? Color.parseColor("#34D399") : Color.parseColor("#16A34A");
        int amberText = pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#B45309");

        if (isLive && !fullPluggedStandby) {
            setBadge("实时估算", pal.greenBg, pal.green);
        } else if (fullPluggedStandby) {
            setBadge("已充满", pal.greenBg, pal.green);
        } else {
            setBadge("充电存档", pal.inset, pal.muted);
        }

        long durMs = m != null ? m.effectiveDurationMs() : 0L;
        int socGain = (m != null && m.startSoc >= 0 && m.endSoc >= m.startSoc) ? (m.endSoc - m.startSoc) : -1;
        double pctPerHr = (durMs >= 45_000L && socGain >= 1) ? (socGain / (durMs / 3_600_000.0)) : Double.NaN;
        long etaMs = (isLive && !fullPluggedStandby) ? estimateTimeToFullMs(m, pts, lastStatus, pctPerHr) : -1L;

        kpiLabels[0].setText("充电时长");
        kpiValues[0].setText(durMs > 0L ? BatteryFormatters.formatDurationSpaced(durMs) : "—");
        kpiValues[0].setTextColor(pal.ink);

        if (isLive && !fullPluggedStandby) {
            kpiLabels[1].setText("预计充满");
            kpiValues[1].setText(etaMs > 0L ? ("约 " + BatteryFormatters.formatElapsedCompact(etaMs)) : "—");
            kpiValues[1].setTextColor(pal.accent);
        } else {
            kpiLabels[1].setText("平均速度");
            kpiValues[1].setText(!Double.isNaN(pctPerHr)
                    ? String.format(Locale.US, "+%.0f%%/h", pctPerHr) : "—");
            kpiValues[1].setTextColor(pal.accent);
        }

        kpiLabels[2].setText("充入电量");
        kpiValues[2].setText(socGain >= 0 ? ("+" + socGain + "%") : "—");
        kpiValues[2].setTextColor(pal.green);

        // 2-segment bar: Screen-Off charge vs Screen-On charge
        long onMs = m != null ? m.screenOnMs : 0L;
        long offMs = m != null ? m.screenOffMs : 0L;
        long scrTot = onMs + offMs;
        if (scrTot >= 5_000L) {
            barSection.setVisibility(View.VISIBLE);
            float fOff = (float) offMs / scrTot;
            float fOn = (float) onMs / scrTot;
            segBar.setSegments(new float[]{fOff, fOn}, new int[]{barGreen, barBlue});

            int offPct = Math.round(fOff * 100f);
            int onPct = 100 - offPct;
            setLegendItem(0, true, barGreen, "息屏充电 " + BatteryFormatters.formatElapsedCompact(offMs) + " (" + offPct + "%)");
            setLegendItem(1, false, 0, "");
            setLegendItem(2, true, barBlue, "亮屏充电 " + BatteryFormatters.formatElapsedCompact(onMs) + " (" + onPct + "%)");
            legItems[0].setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            legItems[2].setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        } else {
            barSection.setVisibility(View.GONE);
        }

        // Row 1: Charge speed + Time per 10%
        String spdStr = !Double.isNaN(pctPerHr) ? String.format(Locale.US, "+%.0f%%/h", pctPerHr) : "—";
        String per10Str = (!Double.isNaN(pctPerHr) && pctPerHr >= 2.0)
                ? BatteryFormatters.formatDurationSpaced(Math.round((10.0 / pctPerHr) * 3_600_000.0)) : "—";
        setPair(0, "充电速度", spdStr, pal.green);
        setPair(1, "每10%耗时", per10Str, pal.ink);

        // Row 2: Capacity added (+mAh) + Conversion efficiency (or Avg temp fallback when USB current unavailable)
        int fccMah = parsePositiveInt(lastStatus != null ? lastStatus.get("batt_fcc_mah") : null, 5500);
        String mahStr = "—";
        if (socGain >= 1 && fccMah > 500) {
            int addedMah = (int) Math.round(fccMah * (socGain / 100.0));
            mahStr = "+" + addedMah + " mAh";
        } else if (m != null && m.whAdded >= 0.05) {
            int addedMah = (int) Math.round((m.whAdded / 3.88) * 1000.0);
            mahStr = "+" + addedMah + " mAh";
        }
        setPair(2, "充入容量", mahStr, pal.ink);

        if (m != null && !Double.isNaN(m.avgChargeEfficiency) && m.avgChargeEfficiency >= 60.0 && m.avgChargeEfficiency <= 99.8) {
            setPair(3, "充电效率", String.format(Locale.US, "%.1f%%", m.avgChargeEfficiency), pal.accent);
        } else if (isLive && !fullPluggedStandby && etaMs > 0L) {
            setPair(3, "预计完成", BatteryFormatters.formatClockHm(System.currentTimeMillis() + etaMs), pal.accent);
        } else if (m != null && m.highPowerChargeMs >= 60_000L && durMs > 0L) {
            int hpPct = Math.min(100, (int) Math.round(m.highPowerChargeMs * 100.0 / durMs));
            setPair(3, "快充维持", BatteryFormatters.formatElapsedCompact(m.highPowerChargeMs) + " (" + hpPct + "%)", pal.accent);
        } else if (m != null && !Double.isNaN(m.peakTemp) && !Double.isNaN(m.startTemp) && m.peakTemp > m.startTemp) {
            setPair(3, "峰值温升", String.format(Locale.US, "+%.1f°C", m.peakTemp - m.startTemp), amberText);
        } else {
            setPair(3, "预计完成", "—", pal.muted);
        }

        statRows[0].setVisibility(View.VISIBLE);
        statRows[1].setVisibility(View.VISIBLE);
        statRows[2].setVisibility(View.GONE);
        statRows[3].setVisibility(View.GONE);
    }

    private long estimateTimeToFullMs(ChargeArchiveStore.SessionMeta m, List<ChargeArchiveStore.Sample> pts,
                                      Map<String, String> lastStatus, double pctPerHr) {
        int soc = resolveLiveSoc(pts, lastStatus, m);
        if (soc < 0 || soc >= 100) return -1L;
        int remPct = 100 - soc;
        double taper = soc < 75 ? 1.18 : (soc < 90 ? 1.32 : 1.48);

        int fccMah = parsePositiveInt(lastStatus != null ? lastStatus.get("batt_fcc_mah") : null, 5500);
        int rmMah = parsePositiveInt(lastStatus != null ? lastStatus.get("batt_rm_mah") : null, -1);

        // Compute recent 60s sliding-window power (avoids initial handshake ramp & works identically for 1S/2S packs)
        double recentW = computeRecentChargePowerW(pts, lastStatus, m);
        long byPowerMs = -1L;
        if (!Double.isNaN(recentW) && recentW >= 1.5 && fccMah > 500) {
            double remMah = (rmMah > 0 && rmMah < fccMah) ? (fccMah - rmMah) : (fccMah * remPct / 100.0);
            double remWh = remMah * 3.89 / 1000.0;
            double hrs = (remWh / recentW) * taper;
            if (hrs > 0.01 && hrs <= 12.0) byPowerMs = Math.round(hrs * 3_600_000.0);
        }

        // Only blend %/h rate once >= +5% gained & >= 3 min elapsed (avoids integer SoC quantization noise)
        long byRateMs = -1L;
        int socGain = (m != null && m.startSoc >= 0 && m.endSoc >= m.startSoc) ? (m.endSoc - m.startSoc) : 0;
        long durMs = m != null ? m.effectiveDurationMs() : 0L;
        if (socGain >= 5 && durMs >= 180_000L && !Double.isNaN(pctPerHr) && pctPerHr >= 5.0 && pctPerHr <= 600.0) {
            double hrs = (remPct / pctPerHr) * (soc < 80 ? 1.12 : 1.25);
            if (hrs > 0.01 && hrs <= 12.0) byRateMs = Math.round(hrs * 3_600_000.0);
        }

        if (byPowerMs > 0L && byRateMs > 0L) return (byPowerMs + byRateMs) / 2L;
        return byPowerMs > 0L ? byPowerMs : byRateMs;
    }

    private double computeRecentChargePowerW(List<ChargeArchiveStore.Sample> pts,
                                             Map<String, String> lastStatus,
                                             ChargeArchiveStore.SessionMeta m) {
        if (pts != null && !pts.isEmpty()) {
            long endTs = pts.get(pts.size() - 1).ts;
            double sum = 0.0;
            int cnt = 0;
            for (int i = pts.size() - 1; i >= 0; i--) {
                ChargeArchiveStore.Sample s = pts.get(i);
                if (endTs - s.ts > 60_000L && cnt >= 3) break;
                if (!Double.isNaN(s.power) && s.power >= 1.0) {
                    sum += s.power;
                    cnt++;
                }
            }
            if (cnt >= 2) return sum / cnt;
        }
        if (lastStatus != null && !lastStatus.isEmpty()) {
            OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(ctx, lastStatus);
            if (!Double.isNaN(t.powerW) && t.powerW >= 1.0) return t.powerW;
        }
        return (m != null && !Double.isNaN(m.avgPower) && m.avgPower >= 1.0) ? m.avgPower : Double.NaN;
    }

    private static int resolveLiveSoc(List<ChargeArchiveStore.Sample> pts, Map<String, String> lastStatus,
                                      ChargeArchiveStore.SessionMeta m) {
        if (lastStatus != null) {
            int s = BatteryFormatters.parseIntOr(lastStatus.get("soc"), -1);
            if (s >= 0 && s <= 100) return s;
        }
        if (pts != null && !pts.isEmpty()) {
            int s = pts.get(pts.size() - 1).soc;
            if (s >= 0 && s <= 100) return s;
        }
        return (m != null && m.endSoc >= 0 && m.endSoc <= 100) ? m.endSoc : -1;
    }

    private static int parsePositiveInt(String s, int def) {
        int v = BatteryFormatters.parseIntOr(s, def);
        return v > 0 ? v : def;
    }

    private static String formatRatePctPerHr(double rate) {
        if (Double.isNaN(rate) || rate < 0.01 || rate > 150.0) return "—";
        return String.format(Locale.US, rate >= 10.0 ? "%.1f%%/h" : "%.2f%%/h", rate);
    }

    private void setBadge(String text, int bg, int fg) {
        sourceBadge.setText(text);
        sourceBadge.setTextColor(fg);
        sourceBadge.setBackground(UiKit.roundedBox(ctx, bg, 8));
    }

    private void setLegendItem(int idx, boolean visible, int dotColor, String text) {
        legItems[idx].setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(dotColor);
        legDots[idx].setBackground(d);
        legTexts[idx].setText(text);
    }

    private void setPair(int idx, String key, String val, int valColor) {
        statKeys[idx].setText(key);
        statVals[idx].setText(val);
        statVals[idx].setTextColor(valColor);
    }

    private void showHelpDialog() {
        if (lastChargingMode) {
            OnePpsDialog.of(ctx, pal)
                    .title("充电效率与时长")
                    .tagRow("预计充满", OnePpsDialog.TONE_ACCENT, "按近 60 秒滑窗功率、剩余能量与末段恒压系数动态估算")
                    .tagRow("亮/息屏充电", OnePpsDialog.TONE_GREEN, "拆分本次充电的息屏与亮屏时长，便于排查边玩边充温控降流")
                    .tagRow("快充维持", OnePpsDialog.TONE_DEFAULT, "直充旁路无 USB 电流读数时，实时展示预计完成时刻、存档展示 ≥20W 维持时长")
                    .positive("知道了", null)
                    .show();
            return;
        }
        OnePpsDialog dlg = OnePpsDialog.of(ctx, pal)
                .title("续航与亮屏说明")
                .tagRow("数据来源", OnePpsDialog.TONE_ACCENT, "实时页优先融合系统自上次充满统计；开启后台保活后每条历史存档独立留存")
                .tagRow("深度休眠", OnePpsDialog.TONE_GREEN, "息屏期间 CPU 彻底休眠时长；深睡占比越高待机越省电")
                .tagRow("息屏唤醒", OnePpsDialog.TONE_AMBER, "息屏但被后台唤醒的时长；过高说明存在后台偷跑")
                .tagRow("折算亮屏", OnePpsDialog.TONE_DEFAULT, "按当前亮屏掉电速率折算 100%→0% 满电总亮屏参考");
        if (lastScreenDozeMs >= 60_000L) {
            dlg.divider().bullet("本周期息屏显示（AOD）累计 " + BatteryFormatters.formatDurationSpaced(lastScreenDozeMs),
                    OnePpsDialog.TONE_ACCENT);
        }
        dlg.positive("知道了", null).show();
    }
}
