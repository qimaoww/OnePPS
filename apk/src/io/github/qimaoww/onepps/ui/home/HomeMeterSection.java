package io.github.qimaoww.onepps.ui.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.Map;

import io.github.qimaoww.onepps.core.OplusProtocolHelper;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.MeterCardView;
import io.github.qimaoww.onepps.ui.widget.OnePpsIcons;
import io.github.qimaoww.onepps.ui.widget.TelemetryScopeView;

/**
 * Hero Cobalt Precision Power Instrument card, dual-cell voltage & alert section,
 * and embedded live waveform scope. Delegates top bar & disconnected hero card to HomeTopBar.
 */
public final class HomeMeterSection {
    public interface Host {
        void onOpenChannelDialog();
        void onRefreshClicked();
        void onOpenDiagDialog();
        void onOpenBatteryTab();
    }

    private final Context ctx;
    private final ThemePalette pal;
    private final Host host;
    private final HomeTopBar topBar;
    private final HomeTopBar.BarRefs barRefs = new HomeTopBar.BarRefs();

    private MeterCardView meterCard;
    private View meterStatusBar;
    private TextView meterStatusText;
    private TextView meterWattsVal;
    private TextView meterUsbLine;
    private OnePpsIcons.BoltIconView meterSocBolt;
    private TextView meterSocVal;
    private OnePpsIcons.LedSocMatrixView meterSocMatrix;
    private TextView meterTempVal;
    private TextView meterVoltVal;
    private TextView meterCurrVal;

    private LinearLayout cellVoltSection;
    private TextView cell1ValText;
    private TextView cell2ValText;
    private TextView cellDeltaText;
    private TextView cellWarnBadge;
    private TextView cellAlertText;

    private TelemetryScopeView telemetryScope;
    private ValueAnimator chargingPulseAnim = null;
    private boolean chargingPulseActive = false;
    private String lastChannelCapsuleText = "";

    public HomeMeterSection(Context ctx, ThemePalette pal, Host host) {
        this.ctx = ctx;
        this.pal = pal;
        this.host = host;
        this.topBar = new HomeTopBar(ctx, pal, host);
    }

    public LinearLayout buildDisconnectedCard() {
        return topBar.buildDisconnectedCard();
    }

    public LinearLayout getDisconnectedCard() {
        return topBar.getDisconnectedCard();
    }

    public int getScopeChannel(int fallback) {
        return telemetryScope != null ? telemetryScope.getChannel() : fallback;
    }

    public void setScopeAnimating(boolean animating) {
        if (telemetryScope != null) telemetryScope.setAnimating(animating);
    }

    public void refreshScopeFromStore() {
        if (telemetryScope != null) telemetryScope.refreshFromStore();
    }

    public void resumePulseIfActive(boolean isResumed) {
        if (chargingPulseActive && isResumed) startChargingPulse(true);
    }

    public void startChargingPulse(boolean isResumed) {
        if (meterStatusBar == null || !isResumed) return;
        if (chargingPulseAnim != null && chargingPulseAnim.isRunning()) return;
        stopChargingPulse();
        chargingPulseAnim = ValueAnimator.ofFloat(1f, 0.42f);
        chargingPulseAnim.setDuration(1250L);
        chargingPulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        chargingPulseAnim.setRepeatMode(ValueAnimator.REVERSE);
        chargingPulseAnim.setInterpolator(MotionFx.EASE_IN_OUT);
        chargingPulseAnim.addUpdateListener(a -> {
            if (meterStatusBar != null) meterStatusBar.setAlpha((Float) a.getAnimatedValue());
        });
        chargingPulseAnim.start();
    }

    public void stopChargingPulse() {
        if (chargingPulseAnim != null) {
            chargingPulseAnim.cancel();
            chargingPulseAnim = null;
        }
        if (meterStatusBar != null) meterStatusBar.setAlpha(1f);
    }

    public String renderDisconnected(String prefChannelMode, String customMsg, boolean stateChanged) {
        stopChargingPulse();
        chargingPulseActive = false;
        return topBar.renderDisconnected(prefChannelMode, customMsg, stateChanged);
    }

    public MeterCardView buildMeterCard(ChargeArchiveStore scopeStore, int initialScopeChannel) {
        meterCard = new MeterCardView(ctx, pal, UiKit.dp(ctx, 24));
        meterCard.setOrientation(LinearLayout.VERTICAL);
        meterCard.setPadding(UiKit.dp(ctx, 18), UiKit.dp(ctx, 16), UiKit.dp(ctx, 18), UiKit.dp(ctx, 16));

        // 1. Integrated Brand + Device + Machined Frosted Channel Capsule
        meterCard.addView(topBar.buildIntegratedTopBar(true, meterCard, barRefs));

        // 2. Hero Power + Right Segmented LED SOC Matrix
        LinearLayout mid = new LinearLayout(ctx);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        midLp.topMargin = UiKit.dp(ctx, 14);
        midLp.bottomMargin = UiKit.dp(ctx, 14);
        mid.setLayoutParams(midLp);

        LinearLayout pLeft = new LinearLayout(ctx);
        pLeft.setOrientation(LinearLayout.VERTICAL);

        LinearLayout stRow = new LinearLayout(ctx);
        stRow.setOrientation(LinearLayout.HORIZONTAL);
        stRow.setGravity(Gravity.CENTER_VERTICAL);

        meterStatusBar = new View(ctx);
        GradientDrawable sbDot = new GradientDrawable();
        sbDot.setShape(GradientDrawable.OVAL);
        sbDot.setColor(Color.parseColor("#D5E0FF"));
        meterStatusBar.setBackground(sbDot);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 8), UiKit.dp(ctx, 8));
        sbLp.rightMargin = UiKit.dp(ctx, 7);
        stRow.addView(meterStatusBar, sbLp);

        meterStatusText = new TextView(ctx);
        meterStatusText.setText("读取中");
        meterStatusText.setTextColor(pal.meterSubtle);
        meterStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        meterStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        stRow.addView(meterStatusText);
        pLeft.addView(stRow);

        LinearLayout wRow = new LinearLayout(ctx);
        wRow.setOrientation(LinearLayout.HORIZONTAL);
        wRow.setBaselineAligned(true);
        LinearLayout.LayoutParams wRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wRowLp.topMargin = UiKit.dp(ctx, 4);
        wRow.setLayoutParams(wRowLp);

        meterWattsVal = new TextView(ctx);
        meterWattsVal.setText("0.00");
        meterWattsVal.setTextColor(Color.WHITE);
        meterWattsVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 42);
        meterWattsVal.setTypeface(Typeface.DEFAULT_BOLD);
        meterWattsVal.setFontFeatureSettings("tnum");
        meterWattsVal.setIncludeFontPadding(false);
        wRow.addView(meterWattsVal);

        TextView wUnit = new TextView(ctx);
        wUnit.setText(" W");
        wUnit.setTextColor(pal.meterSubtle);
        wUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        wUnit.setTypeface(Typeface.DEFAULT_BOLD);
        wRow.addView(wUnit);
        pLeft.addView(wRow);

        meterUsbLine = new TextView(ctx);
        meterUsbLine.setText("USB 输入 —");
        meterUsbLine.setTextColor(pal.meterSubtle);
        meterUsbLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        meterUsbLine.setSingleLine(true);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.topMargin = UiKit.dp(ctx, 4);
        pLeft.addView(meterUsbLine, uLp);

        mid.addView(pLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Right SOC block: bolt + percentage + 12-cell LED matrix
        LinearLayout socCol = new LinearLayout(ctx);
        socCol.setOrientation(LinearLayout.VERTICAL);
        socCol.setGravity(Gravity.END);
        socCol.setPadding(0, 0, 0, UiKit.dp(ctx, 2));

        LinearLayout socRow = new LinearLayout(ctx);
        socRow.setOrientation(LinearLayout.HORIZONTAL);
        socRow.setGravity(Gravity.CENTER_VERTICAL);

        meterSocBolt = new OnePpsIcons.BoltIconView(ctx, pal.meterMint);
        meterSocBolt.setVisibility(View.GONE);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 13), UiKit.dp(ctx, 15));
        bLp.rightMargin = UiKit.dp(ctx, 4);
        socRow.addView(meterSocBolt, bLp);

        meterSocVal = new TextView(ctx);
        meterSocVal.setText("--%");
        meterSocVal.setTextColor(Color.WHITE);
        meterSocVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        meterSocVal.setTypeface(Typeface.DEFAULT_BOLD);
        meterSocVal.setFontFeatureSettings("tnum");
        meterSocVal.setIncludeFontPadding(false);
        socRow.addView(meterSocVal);
        socCol.addView(socRow);

        meterSocMatrix = new OnePpsIcons.LedSocMatrixView(ctx);
        LinearLayout.LayoutParams mxLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 93), UiKit.dp(ctx, 9));
        mxLp.topMargin = UiKit.dp(ctx, 7);
        socCol.addView(meterSocMatrix, mxLp);

        mid.addView(socCol, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        meterCard.addView(mid);

        // 3. Precision hairline + 3 cockpit telemetry columns
        View div = new View(ctx);
        div.setBackgroundColor(pal.meterHairline);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(ctx, 1)));
        divLp.bottomMargin = UiKit.dp(ctx, 12);
        meterCard.addView(div, divLp);

        LinearLayout mets = new LinearLayout(ctx);
        mets.setOrientation(LinearLayout.HORIZONTAL);
        mets.setGravity(Gravity.CENTER_VERTICAL);
        meterTempVal = addMeterMetric(mets, "电池温度");
        addVerticalMeterDivider(mets);
        meterVoltVal = addMeterMetric(mets, "电池电压");
        addVerticalMeterDivider(mets);
        meterCurrVal = addMeterMetric(mets, "电池电流");
        meterCard.addView(mets, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 3b. Dual-Cell Individual Voltages + Red Anomaly Alert
        cellVoltSection = buildDualCellSection();
        LinearLayout.LayoutParams cvSecLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cvSecLp.topMargin = UiKit.dp(ctx, 10);
        meterCard.addView(cellVoltSection, cvSecLp);

        // 4. Sci-Fi Live Charging Telemetry Waveform Scope
        telemetryScope = new TelemetryScopeView(ctx, scopeStore, initialScopeChannel, host::onOpenBatteryTab);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = UiKit.dp(ctx, 13);
        meterCard.addView(telemetryScope, scLp);

        return meterCard;
    }

    private LinearLayout buildDualCellSection() {
        LinearLayout sec = new LinearLayout(ctx);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setVisibility(View.GONE);

        View cellDiv = new View(ctx);
        cellDiv.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        LinearLayout.LayoutParams cdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(ctx, 1)));
        cdLp.bottomMargin = UiKit.dp(ctx, 9);
        sec.addView(cellDiv, cdLp);

        LinearLayout cellRow = new LinearLayout(ctx);
        cellRow.setOrientation(LinearLayout.HORIZONTAL);
        cellRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView c1Lbl = new TextView(ctx);
        c1Lbl.setText("电芯1");
        c1Lbl.setTextColor(Color.parseColor("#BFE0FF"));
        c1Lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        c1Lbl.setSingleLine(true);
        cellRow.addView(c1Lbl);

        cell1ValText = new TextView(ctx);
        cell1ValText.setText("—");
        cell1ValText.setTextColor(Color.WHITE);
        cell1ValText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        cell1ValText.setTypeface(Typeface.DEFAULT_BOLD);
        cell1ValText.setFontFeatureSettings("tnum");
        cell1ValText.setSingleLine(true);
        LinearLayout.LayoutParams c1vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1vLp.leftMargin = UiKit.dp(ctx, 5);
        cellRow.addView(cell1ValText, c1vLp);

        View cMidDiv = new View(ctx);
        cMidDiv.setBackgroundColor(Color.parseColor("#2EFFFFFF"));
        LinearLayout.LayoutParams cmLp = new LinearLayout.LayoutParams(
                Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 12));
        cmLp.leftMargin = UiKit.dp(ctx, 10);
        cmLp.rightMargin = UiKit.dp(ctx, 10);
        cellRow.addView(cMidDiv, cmLp);

        TextView c2Lbl = new TextView(ctx);
        c2Lbl.setText("电芯2");
        c2Lbl.setTextColor(Color.parseColor("#BFE0FF"));
        c2Lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        c2Lbl.setSingleLine(true);
        cellRow.addView(c2Lbl);

        cell2ValText = new TextView(ctx);
        cell2ValText.setText("—");
        cell2ValText.setTextColor(Color.WHITE);
        cell2ValText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        cell2ValText.setTypeface(Typeface.DEFAULT_BOLD);
        cell2ValText.setFontFeatureSettings("tnum");
        cell2ValText.setSingleLine(true);
        LinearLayout.LayoutParams c2vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2vLp.leftMargin = UiKit.dp(ctx, 5);
        cellRow.addView(cell2ValText, c2vLp);

        cellRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        cellDeltaText = new TextView(ctx);
        cellDeltaText.setText("");
        cellDeltaText.setTextColor(Color.parseColor("#CBE3FF"));
        cellDeltaText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        cellDeltaText.setTypeface(Typeface.DEFAULT_BOLD);
        cellDeltaText.setFontFeatureSettings("tnum");
        cellDeltaText.setSingleLine(true);
        cellRow.addView(cellDeltaText);

        cellWarnBadge = new TextView(ctx);
        cellWarnBadge.setText("!");
        cellWarnBadge.setTextColor(Color.WHITE);
        cellWarnBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        cellWarnBadge.setTypeface(Typeface.DEFAULT_BOLD);
        cellWarnBadge.setGravity(Gravity.CENTER);
        cellWarnBadge.setIncludeFontPadding(false);
        GradientDrawable wbBg = new GradientDrawable();
        wbBg.setShape(GradientDrawable.OVAL);
        wbBg.setColor(Color.parseColor("#EF4444"));
        cellWarnBadge.setBackground(wbBg);
        cellWarnBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams wbLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 17), UiKit.dp(ctx, 17));
        wbLp.leftMargin = UiKit.dp(ctx, 6);
        cellRow.addView(cellWarnBadge, wbLp);

        sec.addView(cellRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        cellAlertText = new TextView(ctx);
        cellAlertText.setText("");
        cellAlertText.setTextColor(Color.parseColor("#FFE4E4"));
        cellAlertText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        cellAlertText.setTypeface(Typeface.DEFAULT_BOLD);
        cellAlertText.setLineSpacing(UiKit.dp(ctx, 2), 1.0f);
        cellAlertText.setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 7), UiKit.dp(ctx, 10), UiKit.dp(ctx, 7));
        cellAlertText.setBackground(UiKit.roundedBox(ctx, Color.parseColor("#66DC2626"), 10));
        cellAlertText.setVisibility(View.GONE);
        LinearLayout.LayoutParams caLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        caLp.topMargin = UiKit.dp(ctx, 8);
        sec.addView(cellAlertText, caLp);
        return sec;
    }

    private void addVerticalMeterDivider(LinearLayout parent) {
        View v = new View(ctx);
        v.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        parent.addView(v, new LinearLayout.LayoutParams(Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 26)));
    }

    private TextView addMeterMetric(LinearLayout parent, String label) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView k = new TextView(ctx);
        k.setText(label);
        k.setTextColor(Color.parseColor("#C7C4DEFF"));
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        k.setGravity(Gravity.CENTER);
        col.addView(k, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView v = new TextView(ctx);
        v.setText("—");
        v.setTextColor(Color.WHITE);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setFontFeatureSettings("tnum");
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = UiKit.dp(ctx, 3);
        col.addView(v, vLp);

        parent.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return v;
    }

    public void renderTelemetry(Map<String, String> d, boolean viaDaemon, String adapter, String model,
                                boolean capPps, boolean isResumed, boolean firstStatusRendered) {
        String runMode = d.get("run_mode");
        String devFriendly = friendlyDeviceName(adapter, model);
        barRefs.deviceSep.setVisibility(View.VISIBLE);
        barRefs.deviceName.setVisibility(View.VISIBLE);
        barRefs.deviceName.setText(capPps ? devFriendly : (devFriendly + " · 监测"));

        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        String nextChanLabel;
        if (viaDaemon || "ksu_linked".equals(runMode)) {
            nextChanLabel = "KSU 联动";
            dotBg.setColor(Color.parseColor("#5CF2C8"));
        } else {
            nextChanLabel = "独立 Root";
            dotBg.setColor(Color.parseColor("#FFD275"));
        }
        barRefs.channelTag.setText(nextChanLabel);
        barRefs.channelDot.setBackground(dotBg);
        if (!lastChannelCapsuleText.isEmpty() && !lastChannelCapsuleText.equals(nextChanLabel)) {
            MotionFx.microPop((View) barRefs.channelTag.getParent(), 1.06f);
        }
        lastChannelCapsuleText = nextChanLabel;

        OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(ctx, d);
        double usbV = t.usbV;
        double usbA = t.usbA;
        double battV = t.battV;
        double c1 = t.c1;
        double c2 = t.c2;
        boolean hasDualCell = t.hasDualCell;
        double displayBattV = t.displayBattV;
        boolean charging = t.charging;
        double pW = t.powerW;

        GradientDrawable stDot = new GradientDrawable();
        stDot.setShape(GradientDrawable.OVAL);
        stDot.setColor(charging ? pal.meterMint : Color.parseColor("#D5E0FF"));
        meterStatusBar.setBackground(stDot);
        chargingPulseActive = charging;
        if (charging && isResumed && MotionFx.animatorsEnabled()) {
            startChargingPulse(true);
        } else {
            stopChargingPulse();
        }
        meterStatusText.setText(t.stateWord + " / " + t.protocolLabel);
        meterStatusText.setTextColor(Color.WHITE);

        meterWattsVal.setText(!Double.isNaN(pW) ? String.format(Locale.US, "%.2f", pW) : "—");

        String usbSummary = t.wireless ? "无线输入" : "USB 输入 —";
        if ((charging || (t.statusFull && t.pluggedOnline)) && !t.wireless && !Double.isNaN(usbV) && usbV > 3.5) {
            if (charging && !Double.isNaN(usbA) && usbA > 0.05) {
                usbSummary = String.format(Locale.US, "USB 输入 %.2f V · %.2f A", usbV, usbA);
            } else if (charging && !Double.isNaN(pW) && pW > 0.5) {
                usbSummary = String.format(Locale.US, "USB 输入 %.2f V · %.2f A", usbV, pW / usbV);
            } else {
                usbSummary = String.format(Locale.US, "USB 输入 %.2f V", usbV);
            }
        }
        meterUsbLine.setText(usbSummary);

        int socInt = t.soc;
        meterSocBolt.setVisibility(charging ? View.VISIBLE : View.GONE);
        meterSocVal.setText(socInt >= 0 ? (socInt + "%") : "--%");
        meterSocMatrix.update(socInt, charging);

        meterTempVal.setText(!Double.isNaN(t.tempC) ? String.format(Locale.US, "%.1f °C", t.tempC) : "—");
        meterVoltVal.setText(!Double.isNaN(displayBattV) ? String.format(Locale.US, "%.3f V", displayBattV) : "—");
        renderDualCellStatus(hasDualCell, c1, c2, battV, firstStatusRendered);
        if (!Double.isNaN(t.signedCurrentA)) {
            String sign = t.signedCurrentA >= 0 ? "+" : "-";
            meterCurrVal.setText(String.format(Locale.US, "%s%.3f A", sign, Math.abs(t.signedCurrentA)));
        } else {
            meterCurrVal.setText("—");
        }

        if (telemetryScope != null) telemetryScope.refreshFromStore();
    }

    private void renderDualCellStatus(boolean hasDualCell, double c1, double c2,
                                      double singleBattV, boolean firstStatusRendered) {
        if (cellVoltSection == null) return;
        if (!hasDualCell) {
            boolean overV = !Double.isNaN(singleBattV) && singleBattV >= 4.585 && singleBattV < 5.2;
            boolean underV = !Double.isNaN(singleBattV) && singleBattV > 1.5 && singleBattV <= 3.150;
            if (!overV && !underV) {
                MotionFx.setVisibleAnimated(meterCard, cellVoltSection, false, firstStatusRendered);
                return;
            }
            MotionFx.setVisibleAnimated(meterCard, cellVoltSection, true, firstStatusRendered);
            cell1ValText.setText(String.format(Locale.US, "%.3f V", singleBattV));
            cell1ValText.setTextColor(Color.parseColor("#FFB4B4"));
            cell2ValText.setText("—");
            cell2ValText.setTextColor(Color.parseColor("#CBE3FF"));
            cellDeltaText.setText("");
            cellWarnBadge.setVisibility(View.VISIBLE);
            cellAlertText.setText(overV
                    ? String.format(Locale.US, "! 电芯电压过高（%.3fV），超安全上限会触发快充保护降档", singleBattV)
                    : String.format(Locale.US, "! 电芯电压偏低（%.3fV），建议尽快充电避免过放", singleBattV));
            MotionFx.setVisibleAnimated(meterCard, cellAlertText, true, firstStatusRendered);
            return;
        }

        MotionFx.setVisibleAnimated(meterCard, cellVoltSection, true, firstStatusRendered);
        int deltaMv = (int) Math.round(Math.abs(c1 - c2) * 1000.0);
        boolean c1Over = c1 >= 4.585;
        boolean c2Over = c2 >= 4.585;
        boolean c1Low = c1 <= 3.150;
        boolean c2Low = c2 <= 3.150;
        boolean imbalance = deltaMv >= 120;
        boolean abnormal = c1Over || c2Over || c1Low || c2Low || imbalance;

        int errCol = Color.parseColor("#FFB4B4");
        cell1ValText.setText(String.format(Locale.US, "%.3f V", c1));
        cell1ValText.setTextColor((c1Over || c1Low || imbalance) ? errCol : Color.WHITE);
        cell2ValText.setText(String.format(Locale.US, "%.3f V", c2));
        cell2ValText.setTextColor((c2Over || c2Low || imbalance) ? errCol : Color.WHITE);

        cellDeltaText.setText("Δ" + deltaMv + "mV");
        cellDeltaText.setTextColor(imbalance ? errCol : Color.parseColor("#CBE3FF"));
        cellWarnBadge.setVisibility(abnormal ? View.VISIBLE : View.GONE);

        if (abnormal) {
            double maxC = Math.max(c1, c2);
            double minC = Math.min(c1, c2);
            StringBuilder msg = new StringBuilder("! ");
            if (c1Over || c2Over) {
                msg.append(String.format(Locale.US, "单电芯电压过高（%.3fV，超安全截止阈值，将触发内核降档保护）", maxC));
            }
            if (imbalance) {
                if (msg.length() > 2) msg.append("；");
                msg.append(String.format(Locale.US, "双电芯压差过大（Δ%dmV，存在老化/失衡风险，建议检测电池）", deltaMv));
            }
            if (c1Low || c2Low) {
                if (msg.length() > 2) msg.append("；");
                msg.append(String.format(Locale.US, "单电芯电压偏低（%.3fV，请尽快充电避免过放）", minC));
            }
            cellAlertText.setText(msg.toString());
            MotionFx.setVisibleAnimated(meterCard, cellAlertText, true, firstStatusRendered);
        } else {
            MotionFx.setVisibleAnimated(meterCard, cellAlertText, false, firstStatusRendered);
        }
    }

    public static String friendlyDeviceName(String adapter, String model) {
        if ("pjx110".equals(adapter)) return "Ace 3 Pro";
        if ("opd2407".equals(adapter)) return "一加平板";
        if (model != null && !model.isEmpty()) return model;
        return "Android";
    }

    public static String cleanFirmwareLabel(String adapter, String matchedFw, String shortKver) {
        if (matchedFw != null && !matchedFw.isEmpty()) {
            String s = matchedFw.trim();
            if ("pjx110".equals(adapter) && s.startsWith("PJX110_")) {
                return s.substring(7);
            }
            return s;
        }
        return shortKver;
    }
}
