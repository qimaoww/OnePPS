package io.github.qimaoww.onepps.ui.battery;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.qimaoww.onepps.core.OplusProtocolHelper;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.BatteryCurveCanvas;

/**
 * Blue Hero Charging/Discharging Curve Card + interactive channel switcher,
 * overlay legends, live scrub readout, summary metric rows, and fused hardware health section.
 */
public final class BatteryCurvePanel {
    private final Context ctx;
    private final ThemePalette pal;
    private final ChargeArchiveStore store;
    private final BatteryHardwareSection hardwareSection;
    private final BatteryCurveCanvas.OnScrubListener scrubListener;

    private int mode = BatteryCurveCanvas.MODE_POWER;
    private boolean showOverlayCap = false;
    private boolean userTouchedOverlayCap = false;
    private Boolean lastRenderedChargingCycle = null;
    private boolean showOverlayVolt = false;
    private boolean showOverlayTemp = false;

    private View scopeStatusDot;
    private TextView scopeStateText;
    private TextView scopeProtoPill;
    private TextView scopeMeta;
    private TextView heroPowerVal;
    private TextView heroPowerUnit;
    private TextView heroCurVal;
    private TextView heroSocVal;
    private TextView heroWhVal;
    private TextView statPeakP;
    private TextView statAvgP;
    private TextView statPeakI;
    private TextView statAvgI;
    private TextView statCellVal;
    private TextView statInputLabel;
    private TextView statInputVal;
    private MotionFx.SlidingSegmentTray tabBarWrap;
    private final TextView[] modeTabs = new TextView[4];
    private TextView scrubReadout;
    private BatteryCurveCanvas scopeCanvas;
    private TextView legPrimary;
    private TextView legCap;
    private TextView legVolt;
    private TextView legTemp;

    public BatteryCurvePanel(Context ctx, ThemePalette pal, ChargeArchiveStore store,
                             BatteryHardwareSection hardwareSection,
                             BatteryCurveCanvas.OnScrubListener scrubListener) {
        this.ctx = ctx;
        this.pal = pal;
        this.store = store;
        this.hardwareSection = hardwareSection;
        this.scrubListener = scrubListener;
    }

    public boolean isReady() {
        return scopeCanvas != null;
    }

    public View getHapticAnchor() {
        return scopeCanvas;
    }

    public void setStreamPhase(float p, boolean isLive) {
        if (scopeCanvas != null) scopeCanvas.setStreamPhase(p);
        if (scopeStatusDot != null && isLive) {
            float pulse = 0.55f + 0.45f * (float) Math.sin(p * Math.PI * 2.0);
            scopeStatusDot.setAlpha(pulse);
        } else if (scopeStatusDot != null) {
            scopeStatusDot.setAlpha(1f);
        }
    }

    public void resetStatusDotAlpha() {
        if (scopeStatusDot != null) scopeStatusDot.setAlpha(1f);
    }

    public void fadeCanvas() {
        if (!MotionFx.animatorsEnabled() || scopeCanvas == null) return;
        scopeCanvas.animate().cancel();
        scopeCanvas.setAlpha(0.35f);
        scopeCanvas.animate().alpha(1f).setDuration(190L).setInterpolator(MotionFx.EASE_OUT).start();
    }

    public void setExternalScrub(int scrubIndex) {
        if (scopeCanvas != null) scopeCanvas.setExternalScrub(scrubIndex);
    }

    public LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 15), UiKit.dp(ctx, 16), UiKit.dp(ctx, 14));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                new int[]{pal.meter0, pal.meter1, pal.meter2});
        bg.setCornerRadius(UiKit.dp(ctx, 24));
        card.setBackground(bg);
        card.setClipChildren(true);
        card.setClipToPadding(true);
        card.setClipToOutline(true);

        final int divCol = Color.parseColor("#2EFFFFFF");
        final int subtleCol = Color.parseColor("#CBE3FF");

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        scopeStatusDot = new View(ctx);
        GradientDrawable dBg = new GradientDrawable();
        dBg.setShape(GradientDrawable.OVAL);
        dBg.setColor(pal.meterMint);
        scopeStatusDot.setBackground(dBg);
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 8), UiKit.dp(ctx, 8));
        sdLp.rightMargin = UiKit.dp(ctx, 6);
        head.addView(scopeStatusDot, sdLp);

        scopeStateText = new TextView(ctx);
        scopeStateText.setText("等待采样");
        scopeStateText.setTextColor(Color.WHITE);
        scopeStateText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        scopeStateText.setTypeface(Typeface.DEFAULT_BOLD);
        scopeStateText.setSingleLine(true);
        head.addView(scopeStateText);

        scopeProtoPill = new TextView(ctx);
        scopeProtoPill.setText("");
        scopeProtoPill.setTextColor(Color.parseColor("#E8F4FF"));
        scopeProtoPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        scopeProtoPill.setTypeface(Typeface.DEFAULT_BOLD);
        scopeProtoPill.setPadding(UiKit.dp(ctx, 6), UiKit.dp(ctx, 2), UiKit.dp(ctx, 6), UiKit.dp(ctx, 2));
        scopeProtoPill.setBackground(UiKit.roundedBox(ctx, Color.parseColor("#28FFFFFF"), 6));
        scopeProtoPill.setSingleLine(true);
        scopeProtoPill.setEllipsize(TextUtils.TruncateAt.END);
        scopeProtoPill.setVisibility(View.GONE);
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ppLp.leftMargin = UiKit.dp(ctx, 5);
        head.addView(scopeProtoPill, ppLp);

        head.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        scopeMeta = new TextView(ctx);
        scopeMeta.setText("—");
        scopeMeta.setTextColor(subtleCol);
        scopeMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        scopeMeta.setTypeface(Typeface.DEFAULT_BOLD);
        scopeMeta.setFontFeatureSettings("tnum");
        scopeMeta.setSingleLine(true);
        LinearLayout.LayoutParams smLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        smLp.leftMargin = UiKit.dp(ctx, 6);
        head.addView(scopeMeta, smLp);
        card.addView(head);

        LinearLayout heroLine = new LinearLayout(ctx);
        heroLine.setOrientation(LinearLayout.HORIZONTAL);
        heroLine.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlLp.topMargin = UiKit.dp(ctx, 8);
        hlLp.bottomMargin = UiKit.dp(ctx, 9);

        heroPowerVal = new TextView(ctx);
        heroPowerVal.setText("—");
        heroPowerVal.setTextColor(Color.WHITE);
        heroPowerVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        heroPowerVal.setTypeface(Typeface.DEFAULT_BOLD);
        heroPowerVal.setFontFeatureSettings("tnum");
        heroPowerVal.setIncludeFontPadding(false);
        heroPowerVal.setSingleLine(true);
        heroLine.addView(heroPowerVal);

        heroPowerUnit = new TextView(ctx);
        heroPowerUnit.setText("W");
        heroPowerUnit.setTextColor(Color.parseColor("#BFE0FF"));
        heroPowerUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        heroPowerUnit.setTypeface(Typeface.DEFAULT_BOLD);
        heroPowerUnit.setSingleLine(true);
        LinearLayout.LayoutParams puLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        puLp.leftMargin = UiKit.dp(ctx, 3);
        heroLine.addView(heroPowerUnit, puLp);

        heroCurVal = new TextView(ctx);
        heroCurVal.setText("");
        heroCurVal.setTextColor(Color.parseColor("#7CFFB8"));
        heroCurVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        heroCurVal.setTypeface(Typeface.DEFAULT_BOLD);
        heroCurVal.setFontFeatureSettings("tnum");
        heroCurVal.setSingleLine(true);
        LinearLayout.LayoutParams hcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hcLp.leftMargin = UiKit.dp(ctx, 9);
        heroLine.addView(heroCurVal, hcLp);

        heroSocVal = new TextView(ctx);
        heroSocVal.setText("");
        heroSocVal.setTextColor(Color.parseColor("#E6F2FF"));
        heroSocVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        heroSocVal.setTypeface(Typeface.DEFAULT_BOLD);
        heroSocVal.setFontFeatureSettings("tnum");
        heroSocVal.setSingleLine(true);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsLp.leftMargin = UiKit.dp(ctx, 8);
        heroLine.addView(heroSocVal, hsLp);

        heroWhVal = new TextView(ctx);
        heroWhVal.setText("");
        heroWhVal.setTextColor(Color.parseColor("#7CFFB8"));
        heroWhVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        heroWhVal.setTypeface(Typeface.DEFAULT_BOLD);
        heroWhVal.setFontFeatureSettings("tnum");
        heroWhVal.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        heroWhVal.setSingleLine(true);
        LinearLayout.LayoutParams hwLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hwLp.leftMargin = UiKit.dp(ctx, 6);
        heroLine.addView(heroWhVal, hwLp);
        card.addView(heroLine, hlLp);

        View divTop = new View(ctx);
        divTop.setBackgroundColor(divCol);
        card.addView(divTop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(ctx, 1))));

        FrameLayout ctrlSlot = new FrameLayout(ctx);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 28));
        trLp.topMargin = UiKit.dp(ctx, 8);
        trLp.bottomMargin = UiKit.dp(ctx, 6);

        tabBarWrap = new MotionFx.SlidingSegmentTray(ctx, 8f, false);
        tabBarWrap.setGravity(Gravity.CENTER_VERTICAL);
        String[] labels = {"功率", "电流", "双轴", "电压"};
        for (int i = 0; i < 4; i++) {
            final int m = i;
            TextView tv = new TextView(ctx);
            tv.setText(labels[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(UiKit.dp(ctx, 11), 0, UiKit.dp(ctx, 11), 0);
            tv.setOnClickListener(v -> {
                if (mode == m) return;
                MotionFx.hapticTick(v);
                mode = m;
                renderModeTabs();
                scopeCanvas.setMode(mode);
                fadeCanvas();
                if (scrubListener != null) scrubListener.onScrubChanged(-1);
            });
            MotionFx.attachPressFeedback(tv, 0.94f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 26));
            if (i > 0) lp.leftMargin = UiKit.dp(ctx, 4);
            tabBarWrap.addView(tv, lp);
            modeTabs[i] = tv;
        }
        ctrlSlot.addView(tabBarWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scrubReadout = new TextView(ctx);
        scrubReadout.setText("");
        scrubReadout.setTextColor(Color.WHITE);
        scrubReadout.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        scrubReadout.setTypeface(Typeface.DEFAULT_BOLD);
        scrubReadout.setFontFeatureSettings("tnum");
        scrubReadout.setGravity(Gravity.CENTER);
        scrubReadout.setSingleLine(true);
        scrubReadout.setEllipsize(TextUtils.TruncateAt.END);
        scrubReadout.setVisibility(View.GONE);
        ctrlSlot.addView(scrubReadout, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(ctrlSlot, trLp);

        scopeCanvas = new BatteryCurveCanvas(ctx, scrubListener);
        card.addView(scopeCanvas, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 176)));

        LinearLayout legRow = new LinearLayout(ctx);
        legRow.setOrientation(LinearLayout.HORIZONTAL);
        legRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = UiKit.dp(ctx, 7);
        lrLp.bottomMargin = UiKit.dp(ctx, 8);

        legPrimary = buildFlatLegend("● 功率W", Color.parseColor("#78F0FF"), null);
        legCap = buildFlatLegend("● 电量%", Color.parseColor("#F9A8D4"), v -> toggleOverlay(v, 0));
        legVolt = buildFlatLegend("● 电压V", Color.parseColor("#D8B4FE"), v -> toggleOverlay(v, 1));
        legTemp = buildFlatLegend("● 温度°C", Color.parseColor("#FFD27D"), v -> toggleOverlay(v, 2));
        legRow.addView(legPrimary, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 24), 1f));
        legRow.addView(legCap, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 24), 1f));
        legRow.addView(legVolt, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 24), 1f));
        legRow.addView(legTemp, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 24), 1f));
        card.addView(legRow, lrLp);

        View div = new View(ctx);
        div.setBackgroundColor(divCol);
        card.addView(div, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(ctx, 1))));

        LinearLayout r1 = new LinearLayout(ctx);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1Lp.topMargin = UiKit.dp(ctx, 8);
        statPeakP = addPairStat(r1, "峰值功率", Color.parseColor("#8AF0FF"))[1];
        addVerticalHairline(r1, divCol);
        statAvgP = addPairStat(r1, "平均功率", Color.parseColor("#E8F4FF"))[1];
        card.addView(r1, r1Lp);

        LinearLayout r2 = new LinearLayout(ctx);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = UiKit.dp(ctx, 6);
        statPeakI = addPairStat(r2, "峰值电流", Color.parseColor("#7CFFB8"))[1];
        addVerticalHairline(r2, divCol);
        statAvgI = addPairStat(r2, "平均电流", Color.parseColor("#E8F4FF"))[1];
        card.addView(r2, r2Lp);

        LinearLayout r3 = new LinearLayout(ctx);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        r3.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3Lp.topMargin = UiKit.dp(ctx, 6);
        r3Lp.bottomMargin = UiKit.dp(ctx, 2);
        statCellVal = addPairStat(r3, "单电芯", Color.WHITE)[1];
        addVerticalHairline(r3, divCol);
        TextView[] inPair = addPairStat(r3, "输入", Color.parseColor("#E8F4FF"));
        statInputLabel = inPair[0];
        statInputVal = inPair[1];
        card.addView(r3, r3Lp);

        hardwareSection.appendTo(card, divCol);
        renderModeTabs();
        renderOverlayLegends();
        return card;
    }

    private void toggleOverlay(View v, int which) {
        MotionFx.hapticTick(v);
        if (which == 0) {
            userTouchedOverlayCap = true;
            showOverlayCap = !showOverlayCap;
        } else if (which == 1) showOverlayVolt = !showOverlayVolt;
        else showOverlayTemp = !showOverlayTemp;
        renderOverlayLegends();
        MotionFx.microPopInward(v);
        scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
    }

    private void addVerticalHairline(LinearLayout row, int color) {
        View v = new View(ctx);
        v.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 13));
        lp.leftMargin = UiKit.dp(ctx, 7);
        lp.rightMargin = UiKit.dp(ctx, 7);
        row.addView(v, lp);
    }

    private TextView[] addPairStat(LinearLayout row, String label, int valColor) {
        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);

        TextView k = new TextView(ctx);
        k.setText(label);
        k.setTextColor(Color.parseColor("#BFE0FF"));
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        k.setSingleLine(true);
        item.addView(k);

        TextView v = new TextView(ctx);
        v.setText("—");
        v.setTextColor(valColor);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setFontFeatureSettings("tnum");
        v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vLp.leftMargin = UiKit.dp(ctx, 4);
        item.addView(v, vLp);

        row.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return new TextView[]{k, v};
    }

    private TextView buildFlatLegend(String label, int color, View.OnClickListener l) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setTag(color);
        if (l != null) tv.setOnClickListener(l);
        return tv;
    }

    private void renderModeTabs() {
        if (tabBarWrap != null) {
            tabBarWrap.select(mode, Color.parseColor("#38FFFFFF"), true);
        }
        for (int i = 0; i < 4; i++) {
            boolean active = (i == mode);
            modeTabs[i].setSelected(active);
            modeTabs[i].setBackground(null);
            MotionFx.animateTextColor(modeTabs[i], active ? Color.WHITE : Color.parseColor("#C2DEFF"), 180L);
        }
        if (legPrimary != null) {
            if (mode == BatteryCurveCanvas.MODE_POWER) {
                legPrimary.setText("● 功率W");
                legPrimary.setTextColor(Color.parseColor("#78F0FF"));
            } else if (mode == BatteryCurveCanvas.MODE_CURRENT) {
                legPrimary.setText("● 电流A");
                legPrimary.setTextColor(Color.parseColor("#7CFFB8"));
            } else if (mode == BatteryCurveCanvas.MODE_DUAL) {
                legPrimary.setText("● 功率/流");
                legPrimary.setTextColor(Color.parseColor("#78F0FF"));
            } else {
                legPrimary.setText("● 电压V");
                legPrimary.setTextColor(Color.parseColor("#FFD479"));
            }
        }
    }

    private void renderOverlayLegends() {
        applyLegendStyle(legCap, showOverlayCap);
        applyLegendStyle(legVolt, showOverlayVolt);
        applyLegendStyle(legTemp, showOverlayTemp);
    }

    private void applyLegendStyle(TextView tv, boolean active) {
        if (tv == null) return;
        int col = (Integer) tv.getTag();
        MotionFx.animateTextColor(tv, active ? col : Color.parseColor("#CBE3FF"), 180L);
        MotionFx.animateAlpha(tv, active ? 1.0f : 0.52f, 180L);
    }

    public String render(ChargeArchiveStore.SessionMeta m, List<ChargeArchiveStore.Sample> pts,
                         Map<String, String> lastStatus, boolean isLive,
                         boolean chargingCycle, boolean liveActivelySampling) {
        if (!userTouchedOverlayCap && (lastRenderedChargingCycle == null || lastRenderedChargingCycle != chargingCycle)) {
            showOverlayCap = !chargingCycle;
            renderOverlayLegends();
        }
        lastRenderedChargingCycle = chargingCycle;
        String tempMeta = renderHeaderAndMetrics(m, pts, lastStatus, isLive, chargingCycle);
        scopeCanvas.setLiveMode(liveActivelySampling);
        scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        scopeCanvas.setData(pts, mode, chargingCycle);
        return tempMeta;
    }

    private String renderHeaderAndMetrics(ChargeArchiveStore.SessionMeta m,
                                          List<ChargeArchiveStore.Sample> pts,
                                          Map<String, String> lastStatus,
                                          boolean isLive, boolean chargingCycle) {
        if (m == null || pts == null || pts.isEmpty()) {
            setStatusDot(Color.parseColor("#93C5FD"));
            scopeStateText.setText("等待采样");
            scopeProtoPill.setVisibility(View.GONE);
            scopeMeta.setText("—");
            heroPowerVal.setText("—");
            heroPowerUnit.setVisibility(View.GONE);
            heroCurVal.setText("");
            heroSocVal.setText("");
            heroWhVal.setText("");
            statPeakP.setText("—");
            statAvgP.setText("—");
            statPeakI.setText("—");
            statAvgI.setText("—");
            statCellVal.setText("—");
            statInputLabel.setText("输入");
            statInputVal.setText("—");
            return "—";
        }

        ChargeArchiveStore.Sample last = pts.get(pts.size() - 1);
        boolean dischargePaused = isLive && !chargingCycle && store.isDischargeCyclePaused();
        boolean fullStandbyLatest = !isLive && chargingCycle && store.isFullPluggedStandby()
                && !store.getArchives(true).isEmpty() && store.getArchives(true).get(0).id == m.id;

        if (fullStandbyLatest) {
            setStatusDot(pal.meterMint);
            scopeStateText.setText("已充满 · 待拔线");
        } else if (!isLive) {
            setStatusDot(chargingCycle ? Color.parseColor("#FFD479") : Color.parseColor("#93C5FD"));
            scopeStateText.setText(chargingCycle ? "充电存档" : "耗电存档");
        } else if (dischargePaused) {
            setStatusDot(Color.parseColor("#93C5FD"));
            scopeStateText.setText("当前耗电");
        } else if (chargingCycle) {
            setStatusDot(pal.meterMint);
            scopeStateText.setText("充电中");
        } else {
            setStatusDot(Color.parseColor("#93C5FD"));
            scopeStateText.setText("放电中");
        }

        String badge = BatteryFormatters.buildShortBadge(m);
        if (!badge.isEmpty()) {
            scopeProtoPill.setText(badge);
            scopeProtoPill.setVisibility(View.VISIBLE);
        } else {
            scopeProtoPill.setVisibility(View.GONE);
        }

        String durStr = BatteryFormatters.formatElapsedCompact(m.effectiveDurationMs());
        scopeMeta.setText(BatteryFormatters.formatTimeRange(m.startTs, m.endTs) + " · " + durStr);

        double showP;
        double showI;
        if (fullStandbyLatest) {
            showP = 0.0;
            showI = 0.0;
            if (lastStatus != null && !lastStatus.isEmpty()) {
                OplusProtocolHelper.Telemetry liveT = OplusProtocolHelper.parse(ctx, lastStatus);
                if (!Double.isNaN(liveT.powerW)) showP = liveT.powerW;
                if (!Double.isNaN(liveT.signedCurrentA)) showI = liveT.signedCurrentA;
            }
        } else {
            showP = isLive ? last.power : m.peakPower;
            showI = isLive ? last.current : m.peakCurrent;
        }
        if (!Double.isNaN(showP)) {
            heroPowerVal.setText(String.format(Locale.US, showP >= 10.0 ? "%.1f" : "%.2f", showP));
            heroPowerUnit.setVisibility(View.VISIBLE);
        } else {
            heroPowerVal.setText("—");
            heroPowerUnit.setVisibility(View.GONE);
        }
        if (!Double.isNaN(showI)) {
            heroCurVal.setText(BatteryFormatters.fmtACompact(showI));
            heroCurVal.setTextColor(showI >= 0 ? Color.parseColor("#7CFFB8") : Color.parseColor("#93C5FD"));
        } else {
            heroCurVal.setText("");
        }

        if (m.startSoc >= 0 && m.endSoc >= 0 && m.startSoc != m.endSoc) {
            heroSocVal.setText(m.startSoc + "→" + m.endSoc + "%");
        } else if (isLive && last.soc >= 0) {
            heroSocVal.setText(last.soc + "%");
        } else if (m.endSoc >= 0) {
            heroSocVal.setText(m.endSoc + "%");
        } else {
            heroSocVal.setText("");
        }

        String whStr = BatteryFormatters.formatWh(m.whAdded, m.chargingSession);
        heroWhVal.setText("—".equals(whStr) ? "" : whStr);
        heroWhVal.setTextColor(m.chargingSession ? Color.parseColor("#7CFFB8") : Color.parseColor("#CBE3FF"));

        statPeakP.setText(BatteryFormatters.fmtWSpaced(m.peakPower));
        statAvgP.setText(BatteryFormatters.fmtWSpaced(m.avgPower));
        statPeakI.setText(BatteryFormatters.fmtASpaced(m.peakCurrent));
        statAvgI.setText(BatteryFormatters.fmtASpaced(m.avgCurrent));

        double cellV = (!Double.isNaN(last.cellV) && last.cellV > 2.0) ? last.cellV : m.latestCellV;
        int liveDeltaMv = hardwareSection.getLiveDualCellDeltaMv();
        if (!Double.isNaN(cellV) && cellV > 2.0) {
            if ((isLive || fullStandbyLatest) && liveDeltaMv >= 0) {
                statCellVal.setText(String.format(Locale.US, "%.2fV Δ%dmV", cellV, liveDeltaMv));
            } else {
                statCellVal.setText(String.format(Locale.US, "%.3f V", cellV));
            }
        } else {
            statCellVal.setText("—");
        }

        double rawUsbP;
        boolean usbPPlausible;
        if (isLive) {
            rawUsbP = (!Double.isNaN(last.usbPower) && last.usbPower > 0.1) ? last.usbPower : Double.NaN;
            usbPPlausible = !Double.isNaN(rawUsbP) && rawUsbP > 0.5
                    && (!chargingCycle || Double.isNaN(last.power) || last.power < 2.0 || rawUsbP >= last.power * 0.75);
        } else {
            rawUsbP = m.peakUsbPower;
            usbPPlausible = !Double.isNaN(rawUsbP) && rawUsbP > 0.5
                    && (!chargingCycle || Double.isNaN(m.peakPower) || m.peakPower < 8.0 || rawUsbP >= m.peakPower * 0.70);
        }
        double usbV = (!Double.isNaN(last.usbV) && last.usbV > 3.5) ? last.usbV : m.maxUsbV;
        if (!isLive && chargingCycle && !Double.isNaN(m.maxUsbV) && m.maxUsbV > usbV) {
            usbV = m.maxUsbV;
        }
        if (usbPPlausible && (chargingCycle || isLive)) {
            statInputLabel.setText(isLive ? "USB 输入" : "USB 峰值");
            statInputVal.setText(BatteryFormatters.fmtWSpaced(rawUsbP));
        } else if (chargingCycle && !Double.isNaN(usbV) && usbV > 3.5) {
            statInputLabel.setText(isLive ? "VBUS" : "VBUS 峰值");
            statInputVal.setText(String.format(Locale.US, "%.2f V", usbV));
        } else if (!Double.isNaN(last.vbat) && last.vbat > 5.0) {
            statInputLabel.setText("整包电压");
            statInputVal.setText(String.format(Locale.US, "%.2f V", last.vbat));
        } else {
            statInputLabel.setText("输入");
            statInputVal.setText("未接入");
        }

        double liveShellTempC = hardwareSection.getLiveShellTempC();
        if (!Double.isNaN(m.peakTemp) && m.peakTemp > 0) {
            StringBuilder tb = new StringBuilder();
            if (!Double.isNaN(m.startTemp) && m.startTemp > 0 && !Double.isNaN(last.temp) && last.temp > 0) {
                tb.append(String.format(Locale.US, "%.1f→%.1f°C", m.startTemp, last.temp));
                if ((isLive || fullStandbyLatest) && !Double.isNaN(liveShellTempC)) {
                    tb.append(String.format(Locale.US, " · 壳温 %.1f°C", liveShellTempC));
                } else {
                    tb.append(String.format(Locale.US, " (%+.1f°C)", last.temp - m.startTemp));
                }
            } else {
                tb.append("峰 ").append(String.format(Locale.US, "%.1f°C", m.peakTemp));
                if ((isLive || fullStandbyLatest) && !Double.isNaN(liveShellTempC)) {
                    tb.append(String.format(Locale.US, " · 壳温 %.1f°C", liveShellTempC));
                }
            }
            return tb.toString();
        }
        return !Double.isNaN(liveShellTempC)
                ? String.format(Locale.US, "壳温 %.1f°C", liveShellTempC)
                : "—";
    }

    private void setStatusDot(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        scopeStatusDot.setBackground(d);
    }

    public void updateScrubReadout(int scrubIndex) {
        List<ChargeArchiveStore.Sample> pts = scopeCanvas.getViewSamples();
        if (pts.isEmpty() || scrubIndex < 0 || scrubIndex >= pts.size()) {
            boolean wasVisible = scrubReadout.getVisibility() == View.VISIBLE;
            scrubReadout.animate().cancel();
            scrubReadout.setAlpha(1f);
            scrubReadout.setText("");
            scrubReadout.setVisibility(View.GONE);
            if (tabBarWrap != null) {
                tabBarWrap.animate().cancel();
                tabBarWrap.setVisibility(View.VISIBLE);
                if (wasVisible && MotionFx.animatorsEnabled()) {
                    tabBarWrap.setAlpha(0f);
                    tabBarWrap.animate().alpha(1f).setDuration(150L).setInterpolator(MotionFx.EASE_OUT).start();
                } else {
                    tabBarWrap.setAlpha(1f);
                }
            }
            return;
        }
        ChargeArchiveStore.Sample s = pts.get(scrubIndex);
        long activeMs = BatteryFormatters.computeActiveElapsedMs(pts, scrubIndex);
        long totalSpan = pts.get(pts.size() - 1).ts - pts.get(0).ts;
        StringBuilder sb = new StringBuilder();
        if (!scopeCanvas.isChargingCycle() && totalSpan >= 30L * 60_000L) {
            sb.append(new SimpleDateFormat("HH:mm", Locale.US).format(new Date(s.ts)));
        } else {
            sb.append(BatteryFormatters.formatElapsedCompact(activeMs));
        }
        if (s.screenOn == 1) sb.append(" · 亮屏");
        else if (s.screenOn == 0) sb.append(" · 息屏");
        if (!Double.isNaN(s.power)) sb.append(" · ").append(BatteryFormatters.fmtWCompact(s.power));
        if (!Double.isNaN(s.current)) sb.append(" · ").append(BatteryFormatters.fmtACompact(s.current));
        if (!Double.isNaN(s.temp)) sb.append(" · ").append(String.format(Locale.US, "%.1f°C", s.temp));
        if (s.soc >= 0) sb.append(" · ").append(s.soc).append('%');
        if (tabBarWrap != null) {
            tabBarWrap.animate().cancel();
            tabBarWrap.setAlpha(1f);
            tabBarWrap.setVisibility(View.INVISIBLE);
        }
        boolean entering = scrubReadout.getVisibility() != View.VISIBLE;
        scrubReadout.setText(sb.toString());
        scrubReadout.setVisibility(View.VISIBLE);
        if (entering && MotionFx.animatorsEnabled()) {
            scrubReadout.animate().cancel();
            scrubReadout.setAlpha(0f);
            scrubReadout.animate().alpha(1f).setDuration(140L).setInterpolator(MotionFx.EASE_OUT).start();
        } else {
            scrubReadout.setAlpha(1f);
        }
    }
}
