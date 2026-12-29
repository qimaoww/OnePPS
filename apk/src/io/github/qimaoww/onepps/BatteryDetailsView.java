package io.github.qimaoww.onepps;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class BatteryDetailsView extends FrameLayout implements ChargeArchiveStore.Listener {

    public interface Host {
        void onEditArchiveLimit();
        void onShowToast(String type, String msg);
    }

    private static final int MODE_POWER = 0;
    private static final int MODE_CURRENT = 1;
    private static final int MODE_DUAL = 2;
    private static final int MODE_VOLTAGE = 3;
    private static final long SEL_LIVE_AUTO = -1L;
    private static final long SEL_LIVE_CHARGE = -2L;
    private static final long SEL_LIVE_DISCHARGE = -3L;

    private final Activity ctx;
    private final ThemePalette pal;
    private final boolean wide;
    private final Host host;
    private final ChargeArchiveStore store;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ValueAnimator streamAnim;

    private boolean activeVisible = false;
    private int mode = MODE_POWER;
    private long selectedArchiveId = SEL_LIVE_AUTO;
    private boolean archiveTabCharging = true;
    private boolean archiveTabUserPinned = false;
    private boolean showOverlayCap = false;
    private boolean showOverlayVolt = false;
    private boolean showOverlayTemp = false;

    private Map<String, String> lastStatus;
    private boolean lastDisconnected = false;
    private double liveShellTempC = Double.NaN;
    private int liveDualCellDeltaMv = -1;

    // Archive limit button (now integrated in Archive card header)
    private TextView topLimitBtn;

    // Fused Battery Health Footer inside Blue Hero Card
    private TextView hwTitleText;
    private TextView hwHealthPill;
    private TextView kpiSohVal;
    private TextView kpiCycleVal;
    private TextView kpiFccVal;
    private LinearLayout hwCapRow;
    private TextView hwCapLabel;
    private TextView hwCapVal;
    private TextView hwCellAlertText;

    // Card 2: Blue Gradient Curve Hero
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
    private FlatScopeCanvas scopeCanvas;
    private TextView legPrimary;
    private TextView legCap;
    private TextView legVolt;
    private TextView legTemp;

    // Card 3: Temperature Curve Card
    private TextView tempStatsMeta;
    private TempScopeCanvas tempCanvas;

    // Card 4: Independent Charging / Discharging Archive Card
    private LinearLayout archiveCard;
    private TextView archiveHeaderTitle;
    private TextView archiveNowBtn;
    private TextView clearArchivesBtn;
    private MotionFx.SlidingSegmentTray archiveSegWrap;
    private TextView archiveTabChargeBtn;
    private TextView archiveTabDischargeBtn;
    private LinearLayout archiveRowsWrap;
    private int lastScrubIndex = -1;

    public BatteryDetailsView(Activity ctx, ThemePalette pal, boolean wide, Host host) {
        super(ctx);
        this.ctx = ctx;
        this.pal = pal;
        this.wide = wide;
        this.host = host;
        this.store = ChargeArchiveStore.get(ctx);
        buildLayout();
        refreshArchiveAndCurves();
        renderHardwareCard(null);
    }

    public void setActiveVisible(boolean visible) {
        if (this.activeVisible == visible) return;
        this.activeVisible = visible;
        if (visible) {
            store.addListener(this);
            refreshArchiveAndCurves();
            renderHardwareCard(lastStatus);
            startStreamAnimation();
        } else {
            store.removeListener(this);
            stopStreamAnimation();
        }
    }

    public void onHostDestroy() {
        activeVisible = false;
        store.removeListener(this);
        stopStreamAnimation();
    }

    public void updateLiveStatus(Map<String, String> status, boolean disconnected) {
        this.lastStatus = status;
        this.lastDisconnected = disconnected;
        renderHardwareCard(status);
        if (activeVisible) {
            refreshArchiveAndCurves();
        }
    }

    public void refreshLimitDisplay() {
        if (topLimitBtn != null) {
            topLimitBtn.setText("上限 " + store.getMaxArchives());
        }
        refreshArchiveAndCurves();
    }

    @Override
    public void onArchiveStoreChanged() {
        mainHandler.post(() -> {
            if (activeVisible) {
                refreshArchiveAndCurves();
            }
        });
    }

    private void startStreamAnimation() {
        stopStreamAnimation();
        if (!MotionFx.animatorsEnabled()) {
            if (scopeStatusDot != null) scopeStatusDot.setAlpha(1f);
            return;
        }
        streamAnim = ValueAnimator.ofFloat(0f, 1f);
        streamAnim.setDuration(2400L);
        streamAnim.setRepeatCount(ValueAnimator.INFINITE);
        streamAnim.setInterpolator(new LinearInterpolator());
        streamAnim.addUpdateListener(anim -> {
            float p = (Float) anim.getAnimatedValue();
            if (scopeCanvas != null) scopeCanvas.setStreamPhase(p);
            if (scopeStatusDot != null && selectedArchiveId < 0) {
                float pulse = 0.55f + 0.45f * (float) Math.sin(p * Math.PI * 2.0);
                scopeStatusDot.setAlpha(pulse);
            } else if (scopeStatusDot != null) {
                scopeStatusDot.setAlpha(1f);
            }
        });
        streamAnim.start();
    }

    private void stopStreamAnimation() {
        if (streamAnim != null) {
            streamAnim.cancel();
            streamAnim = null;
        }
    }

    private void buildLayout() {
        ScrollView scroll = new ScrollView(ctx);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);

        FrameLayout centerHolder = new FrameLayout(ctx);
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(wide ? 28 : 16);
        int topPad = dp(wide ? 22 : 14);
        int botPad = dp(wide ? 28 : 24);
        content.setPadding(hPad, topPad, hPad, botPad);

        int maxW = dp(1040);
        int availW = ctx.getResources().getDisplayMetrics().widthPixels - (wide ? dp(88) : 0);
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(
                Math.min(Math.max(dp(320), availW), maxW), ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        centerHolder.addView(content, wrapLp);

        scroll.addView(centerHolder, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Option E: 3-card unified layout (Battery health fused directly into bottom of Blue Hero Card)
        LinearLayout mainCard = buildMainCurveCard();
        LinearLayout tempCard = buildTempCard();
        LinearLayout archCard = buildArchiveCard();

        if (wide) {
            LinearLayout grid = new LinearLayout(ctx);
            grid.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout leftCol = new LinearLayout(ctx);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(mainCard);

            LinearLayout rightCol = new LinearLayout(ctx);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.addView(tempCard);
            LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            arLp.topMargin = dp(14);
            rightCol.addView(archCard, arLp);

            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 52f);
            lLp.rightMargin = dp(9);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 48f);
            rLp.leftMargin = dp(9);
            grid.addView(leftCol, lLp);
            grid.addView(rightCol, rLp);
            content.addView(grid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            content.addView(mainCard, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            addWithTopMargin(content, tempCard, 12);
            addWithTopMargin(content, archCard, 12);
        }
    }

    private void addWithTopMargin(LinearLayout parent, View child, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        parent.addView(child, lp);
    }

    private void appendFusedHealthFooter(LinearLayout blueCard, int divCol) {
        View topDiv = new View(ctx);
        topDiv.setBackgroundColor(divCol);
        LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        tdLp.topMargin = dp(10);
        tdLp.bottomMargin = dp(11);
        blueCard.addView(topDiv, tdLp);

        // Identity row: battery type + translucent health pill
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        hwTitleText = new TextView(ctx);
        hwTitleText.setText("电池健康与硬件");
        hwTitleText.setTextColor(Color.WHITE);
        hwTitleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.8f);
        hwTitleText.setTypeface(Typeface.DEFAULT_BOLD);
        hwTitleText.setSingleLine(true);
        hwTitleText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        htLp.rightMargin = dp(8);
        hdr.addView(hwTitleText, htLp);

        hwHealthPill = new TextView(ctx);
        hwHealthPill.setText("状态良好");
        hwHealthPill.setTextColor(Color.parseColor("#A4FFDA"));
        hwHealthPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        hwHealthPill.setTypeface(Typeface.DEFAULT_BOLD);
        hwHealthPill.setSingleLine(true);
        hwHealthPill.setPadding(dp(8), dp(2.5f), dp(8), dp(2.5f));
        hwHealthPill.setBackground(roundedBox(Color.parseColor("#28A4FFDA"), 8));
        hdr.addView(hwHealthPill);
        blueCard.addView(hdr);

        // 3 KPI Columns: SOH | 循环次数 | 满充容量
        LinearLayout kpiRow = new LinearLayout(ctx);
        kpiRow.setOrientation(LinearLayout.HORIZONTAL);
        kpiRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krLp.topMargin = dp(10);
        krLp.bottomMargin = dp(9);

        kpiSohVal = addBlueKpiCol(kpiRow, "健康度 SOH", Color.parseColor("#A4FFDA"), 16f);
        addBlueKpiDivider(kpiRow, divCol);
        kpiCycleVal = addBlueKpiCol(kpiRow, "循环次数", Color.WHITE, 16f);
        addBlueKpiDivider(kpiRow, divCol);
        kpiFccVal = addBlueKpiCol(kpiRow, "满充容量", Color.parseColor("#8AF0FF"), 15f);
        blueCard.addView(kpiRow, krLp);

        // Compact bottom capacity detail line (Design / Qmax / Remaining)
        hwCapRow = new LinearLayout(ctx);
        hwCapRow.setOrientation(LinearLayout.HORIZONTAL);
        hwCapRow.setGravity(Gravity.CENTER_VERTICAL);
        hwCapRow.setVisibility(View.GONE);

        hwCapLabel = new TextView(ctx);
        hwCapLabel.setText("设计 / Qmax / 剩余");
        hwCapLabel.setTextColor(Color.parseColor("#BFE0FF"));
        hwCapLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        hwCapLabel.setSingleLine(true);
        hwCapRow.addView(hwCapLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        hwCapVal = new TextView(ctx);
        hwCapVal.setText("—");
        hwCapVal.setTextColor(Color.WHITE);
        hwCapVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        hwCapVal.setTypeface(Typeface.DEFAULT_BOLD);
        hwCapVal.setFontFeatureSettings("tnum");
        hwCapVal.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        hwCapVal.setSingleLine(true);
        hwCapVal.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hvLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hvLp.leftMargin = dp(8);
        hwCapRow.addView(hwCapVal, hvLp);
        blueCard.addView(hwCapRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Optional dual-cell abnormal alert line (STRICTLY GONE when healthy)
        hwCellAlertText = new TextView(ctx);
        hwCellAlertText.setTextColor(Color.parseColor("#FFB4B4"));
        hwCellAlertText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        hwCellAlertText.setTypeface(Typeface.DEFAULT_BOLD);
        hwCellAlertText.setFontFeatureSettings("tnum");
        hwCellAlertText.setLineSpacing(dp(2), 1.0f);
        hwCellAlertText.setVisibility(View.GONE);
        LinearLayout.LayoutParams haLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        haLp.topMargin = dp(6);
        blueCard.addView(hwCellAlertText, haLp);
    }

    private TextView addBlueKpiCol(LinearLayout parent, String label, int valColor, float valSp) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(2), 0, dp(2), 0);

        TextView k = new TextView(ctx);
        k.setText(label);
        k.setTextColor(Color.parseColor("#BFE0FF"));
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        k.setSingleLine(true);
        k.setGravity(Gravity.CENTER);
        col.addView(k);

        TextView v = new TextView(ctx);
        v.setText("—");
        v.setTextColor(valColor);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, valSp);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setFontFeatureSettings("tnum");
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = dp(3);
        col.addView(v, vLp);

        parent.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return v;
    }

    private void addBlueKpiDivider(LinearLayout parent, int color) {
        View d = new View(ctx);
        d.setBackgroundColor(color);
        parent.addView(d, new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(26)));
    }

    private void renderHardwareCard(Map<String, String> d) {
        if (hwTitleText == null) return;
        OplusProtocolHelper.BroadcastSnapshot snap = OplusProtocolHelper.readBroadcastSnapshot(ctx);

        if (d == null || d.isEmpty()) {
            liveShellTempC = Double.NaN;
            liveDualCellDeltaMv = -1;
            String tech = snap.androidTech;
            hwTitleText.setText(tech.isEmpty() ? "电池健康与硬件" : ("电池硬件 · " + tech));
            applyHealthPill(mapAndroidHealth(snap.androidHealth));

            int dimCol = Color.parseColor("#9EC5FF");
            kpiSohVal.setText("—");
            kpiSohVal.setTextColor(dimCol);
            kpiCycleVal.setText("—");
            kpiCycleVal.setTextColor(dimCol);
            kpiFccVal.setText("—");
            kpiFccVal.setTextColor(dimCol);
            hwCapRow.setVisibility(View.GONE);
            hwCellAlertText.setVisibility(View.GONE);
            return;
        }

        OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(ctx, d);
        boolean capDualCell = "1".equals(d.get("cap_dual_cell")) || t.hasDualCell;
        String battType = safeTrim(d.get("batt_type"));
        if (!battType.isEmpty() && battType.toLowerCase(Locale.US).contains("silicon")) {
            hwTitleText.setText((capDualCell ? "冰川硅碳双电芯" : "硅碳电池") + " · " + battType);
        } else if (!battType.isEmpty()) {
            hwTitleText.setText((capDualCell ? "双电芯电池" : "锂离子电池") + " · " + battType);
        } else if (capDualCell) {
            hwTitleText.setText("双电芯串联电池");
        } else if (!snap.androidTech.isEmpty()) {
            hwTitleText.setText("电池硬件 · " + snap.androidTech);
        } else {
            hwTitleText.setText("电池健康与硬件");
        }

        String rawHealth = safeTrim(d.get("batt_health"));
        applyHealthPill(rawHealth.isEmpty() ? mapAndroidHealth(snap.androidHealth) : rawHealth);

        int dimCol = Color.parseColor("#9EC5FF");
        int soh = parseIntOr(d.get("soh"), -1);
        if (soh > 0 && soh <= 120) {
            kpiSohVal.setText(soh + "%");
            kpiSohVal.setTextColor(soh >= 85 ? Color.parseColor("#A4FFDA")
                    : (soh >= 75 ? Color.parseColor("#FFD479") : Color.parseColor("#FFB4B4")));
        } else {
            kpiSohVal.setText("—");
            kpiSohVal.setTextColor(dimCol);
        }

        int cycle = parseIntOr(d.get("batt_cycle"), -1);
        if (cycle >= 0) {
            kpiCycleVal.setText(cycle + " 次");
            kpiCycleVal.setTextColor(Color.WHITE);
        } else {
            kpiCycleVal.setText("—");
            kpiCycleVal.setTextColor(dimCol);
        }

        int fcc = parseIntOr(d.get("batt_fcc_mah"), -1);
        if (fcc > 500) {
            kpiFccVal.setText(fcc + " mAh");
            kpiFccVal.setTextColor(Color.parseColor("#8AF0FF"));
        } else {
            kpiFccVal.setText("—");
            kpiFccVal.setTextColor(dimCol);
        }

        int design = parseIntOr(d.get("batt_design_mah"), -1);
        int qmax = parseIntOr(d.get("batt_qmax_mah"), -1);
        int rm = parseIntOr(d.get("batt_rm_mah"), -1);
        if (design > 500 || qmax > 500 || rm > 0) {
            StringBuilder lbl = new StringBuilder();
            StringBuilder val = new StringBuilder();
            if (design > 500) {
                lbl.append("设计");
                val.append(design);
            }
            if (qmax > 500) {
                if (lbl.length() > 0) { lbl.append(" / "); val.append(" / "); }
                lbl.append("Qmax");
                val.append(qmax);
            }
            if (rm > 0) {
                if (lbl.length() > 0) { lbl.append(" / "); val.append(" / "); }
                lbl.append("剩余");
                val.append(rm);
            }
            val.append(" mAh");
            hwCapLabel.setText(lbl.toString());
            hwCapVal.setText(val.toString());
            hwCapRow.setVisibility(View.VISIBLE);
        } else {
            hwCapRow.setVisibility(View.GONE);
        }

        double shellX10 = parseDoubleOrNaN(d.get("shell_temp_x10"));
        liveShellTempC = (!Double.isNaN(shellX10) && shellX10 > 0 && shellX10 < 1000)
                ? (shellX10 / 10.0) : Double.NaN;

        if (t.hasDualCell) {
            int deltaMv = (int) Math.round(Math.abs(t.c1 - t.c2) * 1000.0);
            liveDualCellDeltaMv = deltaMv;
            boolean abnormal = deltaMv >= 120 || t.c1 >= 4.585 || t.c2 >= 4.585
                    || t.c1 <= 3.150 || t.c2 <= 3.150;
            if (abnormal) {
                hwCellAlertText.setText(String.format(Locale.US,
                        "! 双电芯 %.3fV / %.3fV · 压差 Δ%dmV 异常，建议检测电池", t.c1, t.c2, deltaMv));
                hwCellAlertText.setVisibility(View.VISIBLE);
            } else {
                hwCellAlertText.setVisibility(View.GONE);
            }
        } else {
            liveDualCellDeltaMv = -1;
            hwCellAlertText.setVisibility(View.GONE);
        }
    }

    private void applyHealthPill(String rawHealth) {
        String h = rawHealth == null ? "" : rawHealth.trim().toLowerCase(Locale.US);
        if (h.contains("overheat") || h.contains("hot")) {
            hwHealthPill.setText("温度过高");
            hwHealthPill.setTextColor(Color.parseColor("#FFB4B4"));
            hwHealthPill.setBackground(roundedBox(Color.parseColor("#38EF4444"), 8));
        } else if (h.contains("over voltage") || h.contains("overvoltage")) {
            hwHealthPill.setText("电压过高");
            hwHealthPill.setTextColor(Color.parseColor("#FFB4B4"));
            hwHealthPill.setBackground(roundedBox(Color.parseColor("#38EF4444"), 8));
        } else if (h.contains("dead") || h.contains("fail")) {
            hwHealthPill.setText("健康异常");
            hwHealthPill.setTextColor(Color.parseColor("#FFB4B4"));
            hwHealthPill.setBackground(roundedBox(Color.parseColor("#38EF4444"), 8));
        } else if (h.contains("cold")) {
            hwHealthPill.setText("温度偏低");
            hwHealthPill.setTextColor(Color.parseColor("#FFD479"));
            hwHealthPill.setBackground(roundedBox(Color.parseColor("#34F59E0B"), 8));
        } else {
            hwHealthPill.setText("状态良好");
            hwHealthPill.setTextColor(Color.parseColor("#A4FFDA"));
            hwHealthPill.setBackground(roundedBox(Color.parseColor("#28A4FFDA"), 8));
        }
    }

    private static String mapAndroidHealth(int h) {
        if (h == BatteryManager.BATTERY_HEALTH_OVERHEAT) return "Overheat";
        if (h == BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE) return "Over voltage";
        if (h == BatteryManager.BATTERY_HEALTH_DEAD || h == BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE) return "Dead";
        if (h == BatteryManager.BATTERY_HEALTH_COLD) return "Cold";
        return "Good";
    }

    private LinearLayout buildMainCurveCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(15), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                new int[]{pal.meter0, pal.meter1, pal.meter2});
        bg.setCornerRadius(dp(24));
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
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        sdLp.rightMargin = dp(6);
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
        scopeProtoPill.setPadding(dp(6), dp(2), dp(6), dp(2));
        scopeProtoPill.setBackground(roundedBox(Color.parseColor("#28FFFFFF"), 6));
        scopeProtoPill.setSingleLine(true);
        scopeProtoPill.setEllipsize(TextUtils.TruncateAt.END);
        scopeProtoPill.setVisibility(View.GONE);
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ppLp.leftMargin = dp(5);
        head.addView(scopeProtoPill, ppLp);

        View spacer = new View(ctx);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        scopeMeta = new TextView(ctx);
        scopeMeta.setText("—");
        scopeMeta.setTextColor(subtleCol);
        scopeMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        scopeMeta.setTypeface(Typeface.DEFAULT_BOLD);
        scopeMeta.setFontFeatureSettings("tnum");
        scopeMeta.setSingleLine(true);
        LinearLayout.LayoutParams smLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        smLp.leftMargin = dp(6);
        head.addView(scopeMeta, smLp);
        card.addView(head);

        LinearLayout heroLine = new LinearLayout(ctx);
        heroLine.setOrientation(LinearLayout.HORIZONTAL);
        heroLine.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlLp.topMargin = dp(8);
        hlLp.bottomMargin = dp(9);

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
        puLp.leftMargin = dp(3);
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
        hcLp.leftMargin = dp(9);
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
        hsLp.leftMargin = dp(8);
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
        hwLp.leftMargin = dp(6);
        heroLine.addView(heroWhVal, hwLp);
        card.addView(heroLine, hlLp);

        View divTop = new View(ctx);
        divTop.setBackgroundColor(divCol);
        card.addView(divTop, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        // Option E canonical order: Curve & mode tabs directly beneath Hero Wattage (above 6 metrics & health footer)
        FrameLayout ctrlSlot = new FrameLayout(ctx);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(28));
        trLp.topMargin = dp(8);
        trLp.bottomMargin = dp(6);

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
            tv.setPadding(dp(11), 0, dp(11), 0);
            tv.setOnClickListener(v -> {
                if (mode == m) return;
                MotionFx.hapticTick(v);
                mode = m;
                renderModeTabs();
                scopeCanvas.setMode(mode);
                if (MotionFx.animatorsEnabled()) {
                    scopeCanvas.animate().cancel();
                    scopeCanvas.setAlpha(0.35f);
                    scopeCanvas.animate().alpha(1f).setDuration(190L).setInterpolator(MotionFx.EASE_OUT).start();
                }
                syncScrub(-1);
            });
            MotionFx.attachPressFeedback(tv, 0.94f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
            if (i > 0) lp.leftMargin = dp(4);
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

        scopeCanvas = new FlatScopeCanvas(ctx, this);
        card.addView(scopeCanvas, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(176)));

        LinearLayout legRow = new LinearLayout(ctx);
        legRow.setOrientation(LinearLayout.HORIZONTAL);
        legRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = dp(7);
        lrLp.bottomMargin = dp(8);

        legPrimary = buildFlatLegend("● 功率W", Color.parseColor("#78F0FF"), null);
        legCap = buildFlatLegend("● 电量%", Color.parseColor("#F9A8D4"), v -> {
            MotionFx.hapticTick(v);
            showOverlayCap = !showOverlayCap;
            renderOverlayLegends();
            MotionFx.microPopInward(v);
            scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        });
        legVolt = buildFlatLegend("● 电压V", Color.parseColor("#D8B4FE"), v -> {
            MotionFx.hapticTick(v);
            showOverlayVolt = !showOverlayVolt;
            renderOverlayLegends();
            MotionFx.microPopInward(v);
            scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        });
        legTemp = buildFlatLegend("● 温度°C", Color.parseColor("#FFD27D"), v -> {
            MotionFx.hapticTick(v);
            showOverlayTemp = !showOverlayTemp;
            renderOverlayLegends();
            MotionFx.microPopInward(v);
            scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        });

        legRow.addView(legPrimary, new LinearLayout.LayoutParams(0, dp(24), 1f));
        legRow.addView(legCap, new LinearLayout.LayoutParams(0, dp(24), 1f));
        legRow.addView(legVolt, new LinearLayout.LayoutParams(0, dp(24), 1f));
        legRow.addView(legTemp, new LinearLayout.LayoutParams(0, dp(24), 1f));
        card.addView(legRow, lrLp);

        View div = new View(ctx);
        div.setBackgroundColor(divCol);
        card.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        LinearLayout r1 = new LinearLayout(ctx);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1Lp.topMargin = dp(8);
        statPeakP = addPairStat(r1, "峰值功率", Color.parseColor("#8AF0FF"))[1];
        addVerticalHairline(r1, divCol);
        statAvgP = addPairStat(r1, "平均功率", Color.parseColor("#E8F4FF"))[1];
        card.addView(r1, r1Lp);

        LinearLayout r2 = new LinearLayout(ctx);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(6);
        statPeakI = addPairStat(r2, "峰值电流", Color.parseColor("#7CFFB8"))[1];
        addVerticalHairline(r2, divCol);
        statAvgI = addPairStat(r2, "平均电流", Color.parseColor("#E8F4FF"))[1];
        card.addView(r2, r2Lp);

        LinearLayout r3 = new LinearLayout(ctx);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        r3.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3Lp.topMargin = dp(6);
        r3Lp.bottomMargin = dp(2);
        statCellVal = addPairStat(r3, "单电芯", Color.WHITE)[1];
        addVerticalHairline(r3, divCol);
        TextView[] inPair = addPairStat(r3, "输入", Color.parseColor("#E8F4FF"));
        statInputLabel = inPair[0];
        statInputVal = inPair[1];
        card.addView(r3, r3Lp);

        // Option E: Fuse battery health & hardware KPI footer cleanly into bottom of Blue Hero Card
        appendFusedHealthFooter(card, divCol);

        renderModeTabs();
        renderOverlayLegends();
        return card;
    }

    private void addVerticalHairline(LinearLayout row, int color) {
        View v = new View(ctx);
        v.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(13));
        lp.leftMargin = dp(7);
        lp.rightMargin = dp(7);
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
        vLp.leftMargin = dp(4);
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
            if (mode == MODE_POWER) {
                legPrimary.setText("● 功率W");
                legPrimary.setTextColor(Color.parseColor("#78F0FF"));
            } else if (mode == MODE_CURRENT) {
                legPrimary.setText("● 电流A");
                legPrimary.setTextColor(Color.parseColor("#7CFFB8"));
            } else if (mode == MODE_DUAL) {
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

    private LinearLayout buildTempCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(roundedBox(pal.card, 22));
        card.setClipChildren(true);
        card.setClipToPadding(true);
        card.setClipToOutline(true);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("温度变化曲线");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ttLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ttLp.rightMargin = dp(8);
        hdr.addView(title, ttLp);

        tempStatsMeta = new TextView(ctx);
        tempStatsMeta.setText("—");
        tempStatsMeta.setTextColor(pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#B45309"));
        tempStatsMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tempStatsMeta.setTypeface(Typeface.DEFAULT_BOLD);
        tempStatsMeta.setFontFeatureSettings("tnum");
        tempStatsMeta.setSingleLine(true);
        hdr.addView(tempStatsMeta);
        card.addView(hdr);

        tempCanvas = new TempScopeCanvas(ctx, this, pal);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(124));
        tcLp.topMargin = dp(10);
        card.addView(tempCanvas, tcLp);
        return card;
    }

    private LinearLayout buildArchiveCard() {
        archiveCard = new LinearLayout(ctx);
        LinearLayout card = archiveCard;
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(15), dp(16), dp(12));
        card.setBackground(roundedBox(pal.card, 22));
        card.setClipChildren(true);
        card.setClipToPadding(true);
        card.setClipToOutline(true);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        archiveHeaderTitle = new TextView(ctx);
        archiveHeaderTitle.setText("历史存档");
        archiveHeaderTitle.setTextColor(pal.ink);
        archiveHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        archiveHeaderTitle.setTypeface(Typeface.DEFAULT_BOLD);
        archiveHeaderTitle.setSingleLine(true);
        archiveHeaderTitle.setEllipsize(TextUtils.TruncateAt.END);
        hdr.addView(archiveHeaderTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        topLimitBtn = new TextView(ctx);
        topLimitBtn.setText("上限 " + store.getMaxArchives());
        topLimitBtn.setTextColor(pal.accent);
        topLimitBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        topLimitBtn.setTypeface(Typeface.DEFAULT_BOLD);
        topLimitBtn.setFontFeatureSettings("tnum");
        topLimitBtn.setGravity(Gravity.CENTER);
        topLimitBtn.setSingleLine(true);
        topLimitBtn.setPadding(dp(7), 0, dp(7), 0);
        topLimitBtn.setBackground(roundedBox(pal.tint, 9));
        topLimitBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            if (host != null) host.onEditArchiveLimit();
        });
        MotionFx.attachPressFeedback(topLimitBtn, 0.94f);
        hdr.addView(topLimitBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));

        archiveNowBtn = new TextView(ctx);
        archiveNowBtn.setText("存档当前");
        archiveNowBtn.setTextColor(pal.accent);
        archiveNowBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        archiveNowBtn.setTypeface(Typeface.DEFAULT_BOLD);
        archiveNowBtn.setGravity(Gravity.CENTER);
        archiveNowBtn.setSingleLine(true);
        archiveNowBtn.setPadding(dp(7), 0, dp(7), 0);
        archiveNowBtn.setBackground(roundedBox(pal.tint, 9));
        archiveNowBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            ChargeArchiveStore.SessionMeta saved = archiveTabCharging
                    ? store.archiveLiveChargeNow()
                    : store.archiveLiveDischargeNow();
            if (saved != null) {
                int cnt = store.getArchives(archiveTabCharging).size();
                notifyToast("ok", (archiveTabCharging ? "已存档充电" : "已存档耗电") + "（" + cnt + "/" + store.getMaxArchives() + "）");
            } else {
                notifyToast("warn", "采样点不足");
            }
        });
        MotionFx.attachPressFeedback(archiveNowBtn, 0.94f);
        LinearLayout.LayoutParams anLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
        anLp.leftMargin = dp(4);
        hdr.addView(archiveNowBtn, anLp);

        clearArchivesBtn = new TextView(ctx);
        clearArchivesBtn.setText("清空");
        clearArchivesBtn.setTextColor(pal.danger);
        clearArchivesBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        clearArchivesBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearArchivesBtn.setGravity(Gravity.CENTER);
        clearArchivesBtn.setSingleLine(true);
        clearArchivesBtn.setPadding(dp(7), 0, dp(7), 0);
        clearArchivesBtn.setBackground(roundedBox(pal.dangerBg, 9));
        clearArchivesBtn.setVisibility(View.GONE);
        clearArchivesBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            confirmClearAllArchives();
        });
        MotionFx.attachPressFeedback(clearArchivesBtn, 0.94f);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
        clLp.leftMargin = dp(4);
        hdr.addView(clearArchivesBtn, clLp);
        card.addView(hdr);
        MotionFx.expandTouchTarget(card, topLimitBtn, 48);
        MotionFx.expandTouchTarget(card, archiveNowBtn, 48);
        MotionFx.expandTouchTarget(card, clearArchivesBtn, 48);

        archiveSegWrap = new MotionFx.SlidingSegmentTray(ctx, 9f, false);
        archiveSegWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
        archiveSegWrap.setBackground(roundedBox(pal.inset, 12));
        LinearLayout.LayoutParams swWrapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        swWrapLp.topMargin = dp(10);

        archiveTabChargeBtn = new TextView(ctx);
        archiveTabChargeBtn.setText("充电 (0)");
        archiveTabChargeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        archiveTabChargeBtn.setTypeface(Typeface.DEFAULT_BOLD);
        archiveTabChargeBtn.setGravity(Gravity.CENTER);
        archiveTabChargeBtn.setSingleLine(true);
        archiveTabChargeBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            boolean switched = !archiveTabCharging;
            archiveTabUserPinned = true;
            archiveTabCharging = true;
            if (store.getLiveChargeSummary() != null) {
                selectedArchiveId = SEL_LIVE_CHARGE;
            } else {
                List<ChargeArchiveStore.SessionMeta> chgs = store.getArchives(true);
                selectedArchiveId = chgs.isEmpty() ? SEL_LIVE_CHARGE : chgs.get(0).id;
            }
            refreshArchiveAndCurves();
            if (switched) animateArchiveSwap();
        });
        MotionFx.attachPressFeedback(archiveTabChargeBtn, 0.96f);
        archiveSegWrap.addView(archiveTabChargeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        archiveTabDischargeBtn = new TextView(ctx);
        archiveTabDischargeBtn.setText("耗电 (0)");
        archiveTabDischargeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        archiveTabDischargeBtn.setTypeface(Typeface.DEFAULT_BOLD);
        archiveTabDischargeBtn.setGravity(Gravity.CENTER);
        archiveTabDischargeBtn.setSingleLine(true);
        archiveTabDischargeBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            boolean switched = archiveTabCharging;
            archiveTabUserPinned = true;
            archiveTabCharging = false;
            selectedArchiveId = SEL_LIVE_DISCHARGE;
            refreshArchiveAndCurves();
            if (switched) animateArchiveSwap();
        });
        MotionFx.attachPressFeedback(archiveTabDischargeBtn, 0.96f);
        LinearLayout.LayoutParams dTabLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        dTabLp.leftMargin = dp(3);
        archiveSegWrap.addView(archiveTabDischargeBtn, dTabLp);
        card.addView(archiveSegWrap, swWrapLp);

        archiveRowsWrap = new LinearLayout(ctx);
        archiveRowsWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rwLp.topMargin = dp(8);
        card.addView(archiveRowsWrap, rwLp);

        return card;
    }

    private void refreshArchiveAndCurves() {
        if (topLimitBtn == null || scopeCanvas == null) return;
        int maxLim = store.getMaxArchives();
        if (!archiveTabUserPinned) {
            archiveTabCharging = store.isLastSampleCharging() || store.isFullPluggedStandby();
        }
        List<ChargeArchiveStore.SessionMeta> chgArchives = store.getArchives(true);
        List<ChargeArchiveStore.SessionMeta> disArchives = store.getArchives(false);
        List<ChargeArchiveStore.SessionMeta> tabArchives = archiveTabCharging ? chgArchives : disArchives;

        topLimitBtn.setText("上限 " + maxLim);
        archiveHeaderTitle.setText("历史存档");
        MotionFx.setVisibleAnimated(archiveCard, clearArchivesBtn, !tabArchives.isEmpty());

        archiveTabChargeBtn.setText("充电 (" + chgArchives.size() + ")");
        archiveTabDischargeBtn.setText("耗电 (" + disArchives.size() + ")");
        if (archiveSegWrap != null) {
            archiveSegWrap.select(archiveTabCharging ? 0 : 1, pal.blue, true);
        }
        styleArchiveTab(archiveTabChargeBtn, archiveTabCharging);
        styleArchiveTab(archiveTabDischargeBtn, !archiveTabCharging);

        ChargeArchiveStore.SessionMeta activeMeta = null;
        if (selectedArchiveId >= 0) {
            for (ChargeArchiveStore.SessionMeta m : tabArchives) {
                if (m.id == selectedArchiveId) {
                    activeMeta = m;
                    break;
                }
            }
            if (activeMeta == null) {
                if (archiveTabCharging && store.getLiveChargeSummary() == null && !chgArchives.isEmpty()) {
                    selectedArchiveId = chgArchives.get(0).id;
                    activeMeta = chgArchives.get(0);
                } else {
                    selectedArchiveId = archiveTabCharging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
                }
            }
        } else if (archiveTabCharging && store.getLiveChargeSummary() == null && !chgArchives.isEmpty()) {
            selectedArchiveId = chgArchives.get(0).id;
            activeMeta = chgArchives.get(0);
        }

        boolean isLive = (selectedArchiveId < 0);
        boolean viewingChargeLive;
        List<ChargeArchiveStore.Sample> pts;
        if (selectedArchiveId == SEL_LIVE_CHARGE || (isLive && archiveTabCharging)) {
            viewingChargeLive = true;
            pts = store.getLiveChargeSamples();
            activeMeta = store.getLiveChargeSummary();
        } else if (selectedArchiveId == SEL_LIVE_DISCHARGE || isLive) {
            viewingChargeLive = false;
            pts = store.getLiveDischargeSamples();
            activeMeta = store.getLiveDischargeSummary();
        } else {
            viewingChargeLive = activeMeta.chargingSession;
            pts = store.loadArchiveSamples(selectedArchiveId);
        }

        int archiveBtnCount = archiveTabCharging
                ? store.getLiveChargeSamples().size()
                : store.getLiveDischargeSamples().size();
        archiveNowBtn.setAlpha(archiveBtnCount >= 2 ? 1.0f : 0.45f);

        boolean chargingCycle = activeMeta != null ? activeMeta.chargingSession : viewingChargeLive;
        boolean liveActivelySampling = isLive && (chargingCycle ? store.isLastSampleCharging() : !store.isDischargeCyclePaused());
        renderHeaderAndMetrics(activeMeta, pts, isLive, chargingCycle);
        scopeCanvas.setLiveMode(liveActivelySampling);
        scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        scopeCanvas.setData(pts, mode, chargingCycle);
        if (tempCanvas != null) tempCanvas.setData(pts, chargingCycle);
        syncScrub(-1);
        renderArchiveList(tabArchives);
    }

    private void styleArchiveTab(TextView btn, boolean active) {
        btn.setSelected(active);
        btn.setBackground(null);
        MotionFx.animateTextColor(btn, active ? Color.WHITE : pal.muted, 200L);
    }

    private void animateArchiveSwap() {
        if (!MotionFx.animatorsEnabled()) return;
        if (archiveRowsWrap != null) {
            archiveRowsWrap.animate().cancel();
            archiveRowsWrap.setAlpha(0f);
            archiveRowsWrap.setTranslationY(dp(6f));
            archiveRowsWrap.animate().alpha(1f).translationY(0f).setDuration(200L).setInterpolator(MotionFx.EASE_OUT).start();
        }
        if (scopeCanvas != null) {
            scopeCanvas.animate().cancel();
            scopeCanvas.setAlpha(0.35f);
            scopeCanvas.animate().alpha(1f).setDuration(200L).setInterpolator(MotionFx.EASE_OUT).start();
        }
    }

    private void renderHeaderAndMetrics(ChargeArchiveStore.SessionMeta m,
                                        List<ChargeArchiveStore.Sample> pts,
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
            tempStatsMeta.setText("—");
            return;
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

        String badge = buildShortBadge(m);
        if (!badge.isEmpty()) {
            scopeProtoPill.setText(badge);
            scopeProtoPill.setVisibility(View.VISIBLE);
        } else {
            scopeProtoPill.setVisibility(View.GONE);
        }

        String durStr = formatElapsedCompact(m.effectiveDurationMs());
        scopeMeta.setText(formatTimeRange(m.startTs, m.endTs) + " · " + durStr);

        double showP;
        double showI;
        if (fullStandbyLatest) {
            // While plugged at 100% standby, show live 0W standby readout in hero (peaks remain in summary stats below)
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
            heroCurVal.setText(fmtACompact(showI));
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

        String whStr = formatWh(m.whAdded, m.chargingSession);
        heroWhVal.setText("—".equals(whStr) ? "" : whStr);
        heroWhVal.setTextColor(m.chargingSession ? Color.parseColor("#7CFFB8") : Color.parseColor("#CBE3FF"));

        statPeakP.setText(fmtWSpaced(m.peakPower));
        statAvgP.setText(fmtWSpaced(m.avgPower));
        statPeakI.setText(fmtASpaced(m.peakCurrent));
        statAvgI.setText(fmtASpaced(m.avgCurrent));

        double cellV = (!Double.isNaN(last.cellV) && last.cellV > 2.0) ? last.cellV : m.latestCellV;
        if (!Double.isNaN(cellV) && cellV > 2.0) {
            if ((isLive || fullStandbyLatest) && liveDualCellDeltaMv >= 0) {
                statCellVal.setText(String.format(Locale.US, "%.2fV Δ%dmV", cellV, liveDualCellDeltaMv));
            } else {
                statCellVal.setText(String.format(Locale.US, "%.3f V", cellV));
            }
        } else {
            statCellVal.setText("—");
        }

        // Compare live usbPower against live battery power (never against historical session peakPower!),
        // and archived peakUsbPower against session peakPower so CV taper never falsely hides valid USB power.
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
            statInputVal.setText(fmtWSpaced(rawUsbP));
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
            tempStatsMeta.setText(tb.toString());
        } else if (!Double.isNaN(liveShellTempC)) {
            tempStatsMeta.setText(String.format(Locale.US, "壳温 %.1f°C", liveShellTempC));
        } else {
            tempStatsMeta.setText("—");
        }
    }

    private void setStatusDot(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        scopeStatusDot.setBackground(d);
    }

    void syncScrub(int scrubIndex) {
        if (scrubIndex >= 0 && scrubIndex != lastScrubIndex) {
            MotionFx.hapticTick(scopeCanvas);
        }
        lastScrubIndex = scrubIndex;
        if (scopeCanvas != null) scopeCanvas.setExternalScrub(scrubIndex);
        if (tempCanvas != null) tempCanvas.setExternalScrub(scrubIndex);
        updateScrubReadout(scrubIndex);
    }

    private void updateScrubReadout(int scrubIndex) {
        List<ChargeArchiveStore.Sample> pts = scopeCanvas.viewSamples;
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
        long activeMs = computeActiveElapsedMs(pts, scrubIndex);
        long totalSpan = pts.get(pts.size() - 1).ts - pts.get(0).ts;
        StringBuilder sb = new StringBuilder();
        if (!scopeCanvas.chargingCycle && totalSpan >= 30L * 60_000L) {
            sb.append(new SimpleDateFormat("HH:mm", Locale.US).format(new Date(s.ts)));
        } else {
            sb.append(formatElapsedCompact(activeMs));
        }
        if (!Double.isNaN(s.power)) sb.append(" · ").append(fmtWCompact(s.power));
        if (!Double.isNaN(s.current)) sb.append(" · ").append(fmtACompact(s.current));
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

    private void renderArchiveList(List<ChargeArchiveStore.SessionMeta> archives) {
        archiveRowsWrap.removeAllViews();

        boolean selLive = (selectedArchiveId < 0);
        if (archiveTabCharging) {
            ChargeArchiveStore.SessionMeta liveChg = store.getLiveChargeSummary();
            if (liveChg != null) {
                addArchiveRow(
                        "当前充电",
                        buildArchiveSubline(liveChg),
                        selLive ? "查看中" : "实时",
                        selLive,
                        () -> {
                            archiveTabUserPinned = true;
                            selectedArchiveId = SEL_LIVE_CHARGE;
                            refreshArchiveAndCurves();
                        },
                        null
                );
            } else if (archives.isEmpty()) {
                addArchiveRow(
                        "当前充电",
                        "未接入充电器",
                        "等待",
                        selLive,
                        () -> {
                            archiveTabUserPinned = true;
                            selectedArchiveId = SEL_LIVE_CHARGE;
                            refreshArchiveAndCurves();
                        },
                        null
                );
            }
        } else {
            ChargeArchiveStore.SessionMeta liveDis = store.getLiveDischargeSummary();
            addArchiveRow(
                    "当前耗电",
                    liveDis == null ? "暂无耗电采样" : buildArchiveSubline(liveDis),
                    selLive ? "查看中" : "实时",
                    selLive,
                    () -> {
                        archiveTabUserPinned = true;
                        selectedArchiveId = SEL_LIVE_DISCHARGE;
                        refreshArchiveAndCurves();
                    },
                    null
            );
        }

        for (final ChargeArchiveStore.SessionMeta m : archives) {
            String tag = buildShortBadge(m);
            String title = formatDateTime(m.startTs) + (tag.isEmpty() ? "" : (" · " + tag));
            String sub = buildArchiveSubline(m);
            boolean sel = (selectedArchiveId == m.id);
            addArchiveRow(
                    title, sub, sel ? "查看中" : "查看",
                    sel,
                    () -> {
                        archiveTabUserPinned = true;
                        selectedArchiveId = m.id;
                        refreshArchiveAndCurves();
                    },
                    () -> {
                        store.deleteArchive(m.id);
                        if (selectedArchiveId == m.id) {
                            selectedArchiveId = archiveTabCharging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
                        }
                        refreshArchiveAndCurves();
                    }
            );
        }
    }

    private void addArchiveRow(String title, String sub, String rightTag, boolean selected,
                               Runnable onSelect, Runnable onDelete) {
        if (archiveRowsWrap.getChildCount() > 0) {
            View div = new View(ctx);
            div.setBackgroundColor(pal.line);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
            dLp.topMargin = dp(2);
            dLp.bottomMargin = dp(2);
            archiveRowsWrap.addView(div, dLp);
        }

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(selected ? 10 : 4), dp(9), dp(selected ? 8 : 2), dp(9));
        row.setSelected(selected);
        if (selected) {
            row.setBackground(roundedBox(pal.tint, 12));
        }
        row.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            onSelect.run();
            if (MotionFx.animatorsEnabled() && scopeCanvas != null) {
                scopeCanvas.animate().cancel();
                scopeCanvas.setAlpha(0.35f);
                scopeCanvas.animate().alpha(1f).setDuration(190L).setInterpolator(MotionFx.EASE_OUT).start();
            }
        });
        MotionFx.attachRowFeedback(row);

        if (selected) {
            View bar = new View(ctx);
            bar.setBackground(roundedBox(pal.blue, 2));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(3), dp(30));
            bLp.rightMargin = dp(9);
            row.addView(bar, bLp);
        }

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(ctx);
        tvT.setText(title);
        tvT.setTextColor(selected ? pal.accent : pal.ink);
        tvT.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        tvT.setSingleLine(true);
        tvT.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(tvT);

        TextView tvS = new TextView(ctx);
        tvS.setText(sub);
        tvS.setTextColor(pal.muted);
        tvS.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        tvS.setFontFeatureSettings("tnum");
        tvS.setSingleLine(true);
        tvS.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        left.addView(tvS, sLp);

        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tag = new TextView(ctx);
        tag.setText(rightTag);
        tag.setTextColor(selected ? pal.accent : pal.muted);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tgLp.leftMargin = dp(8);
        row.addView(tag, tgLp);

        if (onDelete != null) {
            TextView del = new TextView(ctx);
            del.setText("×");
            del.setContentDescription("删除该存档");
            del.setTextColor(pal.muted);
            del.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            del.setTypeface(Typeface.DEFAULT_BOLD);
            del.setGravity(Gravity.CENTER);
            del.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                onDelete.run();
            });
            MotionFx.attachPressFeedback(del, 0.86f);
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(dp(28), dp(28));
            dlLp.leftMargin = dp(4);
            row.addView(del, dlLp);
            MotionFx.expandTouchTarget(del, 48);
        }

        archiveRowsWrap.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void confirmClearAllArchives() {
        final boolean targetCharging = archiveTabCharging;
        int cnt = store.getArchives(targetCharging).size();
        String kind = targetCharging ? "充电" : "耗电";
        OnePpsDialog.of(ctx, pal)
                .title("清空" + kind + "存档")
                .message("删除全部 " + cnt + " 条历史" + kind + "记录，不影响当前周期。")
                .negative("取消", null)
                .positive("清空", OnePpsDialog.TONE_DANGER, () -> {
                    selectedArchiveId = targetCharging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
                    store.clearArchivesByType(targetCharging);
                    notifyToast("ok", "已清空" + kind + "存档");
                })
                .show();
    }

    private void notifyToast(String type, String msg) {
        if (host != null) host.onShowToast(type, msg);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    private GradientDrawable roundedBox(int fill, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String buildShortBadge(ChargeArchiveStore.SessionMeta m) {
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

    private static String buildArchiveSubline(ChargeArchiveStore.SessionMeta m) {
        String dur = formatElapsedCompact(m.effectiveDurationMs());
        StringBuilder sb = new StringBuilder();
        sb.append(dur);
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

    private static String formatDateTime(long ts) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(ts));
    }

    private static String formatTimeRange(long startTs, long endTs) {
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
        String a = hm.format(new Date(startTs));
        String b = hm.format(new Date(endTs));
        return a.equals(b) ? a : (a + "~" + b);
    }

    private static long computeActiveElapsedMs(List<ChargeArchiveStore.Sample> pts, int upToIndex) {
        if (pts == null || pts.size() < 2 || upToIndex <= 0) return 0L;
        int end = Math.min(upToIndex, pts.size() - 1);
        return Math.max(0L, pts.get(end).ts - pts.get(0).ts);
    }

    private static String formatElapsedCompact(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        if (sec < 60) return sec + "s";
        long min = sec / 60;
        long rem = sec % 60;
        if (min < 60) return (min < 5 && rem > 0) ? (min + "m" + rem + "s") : (min + "m");
        long hr = min / 60;
        long rmin = min % 60;
        return hr + "h" + rmin + "m";
    }

    private static String formatWh(double wh, boolean charging) {
        if (Double.isNaN(wh) || wh < 0.005) return "—";
        String sign = charging ? "+" : "-";
        return sign + String.format(Locale.US, wh >= 10.0 ? "%.1fWh" : "%.2fWh", wh);
    }

    private static String fmtWSpaced(double v) {
        if (Double.isNaN(v)) return "—";
        return String.format(Locale.US, Math.abs(v) >= 10.0 ? "%.1f W" : "%.2f W", v);
    }

    private static String fmtASpaced(double v) {
        if (Double.isNaN(v)) return "—";
        String p = v > 0.004 ? "+" : "";
        return p + String.format(Locale.US, "%.2f A", v);
    }

    private static String fmtWCompact(double v) {
        if (Double.isNaN(v)) return "—";
        return String.format(Locale.US, Math.abs(v) >= 10.0 ? "%.1fW" : "%.2fW", v);
    }

    private static String fmtACompact(double v) {
        if (Double.isNaN(v)) return "—";
        String p = v > 0.004 ? "+" : "";
        return p + String.format(Locale.US, "%.2fA", v);
    }

    private static double parseDoubleOrNaN(String s) {
        if (s == null || s.isEmpty()) return Double.NaN;
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return Double.NaN; }
    }

    private static int parseIntOr(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    private static void buildMonotonePath(Path out, List<Pt> pts) {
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

    private static List<ChargeArchiveStore.Sample> downsample(List<ChargeArchiveStore.Sample> src, int maxN) {
        if (src == null) return new ArrayList<>();
        if (src.size() <= maxN) return new ArrayList<>(src);
        List<ChargeArchiveStore.Sample> out = new ArrayList<>(maxN);
        double step = (double) (src.size() - 1) / (maxN - 1);
        for (int i = 0; i < maxN; i++) {
            int idx = Math.min(src.size() - 1, (int) Math.round(i * step));
            out.add(src.get(idx));
        }
        return out;
    }

    private static int withAlpha(int c, int a) {
        return Color.argb(a, Color.red(c), Color.green(c), Color.blue(c));
    }

    private static final class Pt {
        float x;
        float y;
        Pt(float x, float y) { this.x = x; this.y = y; }
    }

    private static final class FlatScopeCanvas extends View {
        private final BatteryDetailsView owner;
        private final float d;
        private final float touchSlop;

        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint vGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint zeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint peakLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint peakTagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint curGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint curLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint secLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ovPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint leftAxis = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rightAxis = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint beaconHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint beaconCore = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint beaconRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrubLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrubFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrubRing = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Path mainPath = new Path();
        private final Path areaPath = new Path();
        private final Path subPath = new Path();
        private final Path ovPath = new Path();

        List<ChargeArchiveStore.Sample> viewSamples = new ArrayList<>();
        int drawMode = MODE_POWER;
        int scrubIdx = -1;
        boolean usbMode = false;
        boolean liveMode = true;
        boolean chargingCycle = true;
        boolean ovCap = false;
        boolean ovVolt = false;
        boolean ovTemp = false;
        float streamPhase = 0f;

        private double pMin = 0, pMax = 55, pPeak = Double.NaN;
        private double cMin = 0, cMax = 6, cPeak = Double.NaN;
        private double vMin = 5, vMax = 12, vPeak = Double.NaN;
        private double ovVMin = 3.5, ovVMax = 4.6;
        private double ovTMin = 20, ovTMax = 50;

        private float downX, downY;
        private boolean scrubbing = false;
        private float lastPlotL, lastPlotR;

        FlatScopeCanvas(Context ctx, BatteryDetailsView owner) {
            super(ctx);
            this.owner = owner;
            this.d = ctx.getResources().getDisplayMetrics().density;
            this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(Math.max(1f, d * 0.75f));
            gridPaint.setColor(Color.parseColor("#22FFFFFF"));
            gridPaint.setPathEffect(new DashPathEffect(new float[]{d * 2.5f, d * 3f}, 0));

            vGridPaint.setStyle(Paint.Style.STROKE);
            vGridPaint.setStrokeWidth(Math.max(1f, d * 0.75f));
            vGridPaint.setColor(Color.parseColor("#14FFFFFF"));
            vGridPaint.setPathEffect(new DashPathEffect(new float[]{d * 2.5f, d * 3f}, 0));

            zeroPaint.setStyle(Paint.Style.STROKE);
            zeroPaint.setStrokeWidth(Math.max(1f, d * 0.9f));
            zeroPaint.setColor(Color.parseColor("#55FFFFFF"));
            zeroPaint.setPathEffect(new DashPathEffect(new float[]{d * 3f, d * 3f}, 0));

            peakLinePaint.setStyle(Paint.Style.STROKE);
            peakLinePaint.setStrokeWidth(Math.max(1f, d * 0.85f));
            peakLinePaint.setPathEffect(new DashPathEffect(new float[]{d * 4f, d * 3f}, 0));

            peakTagPaint.setTextSize(d * 9.2f);
            peakTagPaint.setTypeface(Typeface.DEFAULT_BOLD);
            peakTagPaint.setTextAlign(Paint.Align.RIGHT);

            areaPaint.setStyle(Paint.Style.FILL);

            glowPaint.setStyle(Paint.Style.STROKE);
            glowPaint.setStrokeCap(Paint.Cap.ROUND);
            glowPaint.setStrokeJoin(Paint.Join.ROUND);
            glowPaint.setStrokeWidth(d * 6.0f);

            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            linePaint.setStrokeJoin(Paint.Join.ROUND);
            linePaint.setStrokeWidth(d * 2.3f);

            sheenPaint.setStyle(Paint.Style.STROKE);
            sheenPaint.setStrokeCap(Paint.Cap.ROUND);
            sheenPaint.setStrokeJoin(Paint.Join.ROUND);
            sheenPaint.setStrokeWidth(d * 2.7f);

            curGlowPaint.setStyle(Paint.Style.STROKE);
            curGlowPaint.setStrokeCap(Paint.Cap.ROUND);
            curGlowPaint.setStrokeJoin(Paint.Join.ROUND);
            curGlowPaint.setStrokeWidth(d * 5.0f);

            curLinePaint.setStyle(Paint.Style.STROKE);
            curLinePaint.setStrokeCap(Paint.Cap.ROUND);
            curLinePaint.setStrokeJoin(Paint.Join.ROUND);
            curLinePaint.setStrokeWidth(d * 1.9f);

            secLinePaint.setStyle(Paint.Style.STROKE);
            secLinePaint.setStrokeWidth(d * 1.4f);
            secLinePaint.setColor(Color.parseColor("#99FFFFFF"));
            secLinePaint.setPathEffect(new DashPathEffect(new float[]{d * 3f, d * 3f}, 0));

            ovPaint.setStyle(Paint.Style.STROKE);
            ovPaint.setStrokeCap(Paint.Cap.ROUND);
            ovPaint.setStrokeJoin(Paint.Join.ROUND);
            ovPaint.setStrokeWidth(d * 1.5f);

            leftAxis.setTextSize(d * 9.5f);
            leftAxis.setColor(Color.parseColor("#D4E8FF"));
            leftAxis.setTextAlign(Paint.Align.RIGHT);

            rightAxis.setTextSize(d * 9.5f);
            rightAxis.setColor(Color.parseColor("#8CFFE0"));
            rightAxis.setTextAlign(Paint.Align.RIGHT);

            timePaint.setTextSize(d * 9.5f);
            timePaint.setColor(Color.parseColor("#CBE3FF"));

            beaconHalo.setStyle(Paint.Style.FILL);
            beaconCore.setStyle(Paint.Style.FILL);
            beaconCore.setColor(Color.WHITE);
            beaconRing.setStyle(Paint.Style.STROKE);
            beaconRing.setStrokeWidth(d * 1.8f);

            scrubLine.setStyle(Paint.Style.STROKE);
            scrubLine.setStrokeWidth(Math.max(1f, d));
            scrubLine.setColor(Color.parseColor("#88FFFFFF"));

            scrubFill.setStyle(Paint.Style.FILL);
            scrubFill.setColor(Color.parseColor("#13328B"));

            scrubRing.setStyle(Paint.Style.STROKE);
            scrubRing.setStrokeWidth(d * 2.1f);
        }

        void setLiveMode(boolean live) { liveMode = live; }

        void setStreamPhase(float p) {
            streamPhase = p;
            if (liveMode && !viewSamples.isEmpty()) invalidate();
        }

        void setMode(int m) {
            drawMode = m;
            scrubIdx = -1;
            invalidate();
        }

        void setOverlays(boolean cap, boolean volt, boolean temp) {
            ovCap = cap;
            ovVolt = volt;
            ovTemp = temp;
            invalidate();
        }

        void setExternalScrub(int idx) {
            if (scrubIdx != idx) {
                scrubIdx = idx;
                invalidate();
            }
        }

        void setData(List<ChargeArchiveStore.Sample> raw, int m, boolean chargingCycle) {
            drawMode = m;
            this.chargingCycle = chargingCycle;
            viewSamples = downsample(raw, 360);
            if (scrubIdx >= viewSamples.size()) scrubIdx = -1;
            computeBounds();
            invalidate();
        }

        private void computeBounds() {
            usbMode = false;
            double pHi = -1; int pN = 0;
            double cLo = Double.POSITIVE_INFINITY, cHi = Double.NEGATIVE_INFINITY; int cN = 0;
            double cAbsMax = -1, cSignedPeak = Double.NaN;
            double vLo = Double.POSITIVE_INFINITY, vHi = Double.NEGATIVE_INFINITY; int vN = 0;
            double cellLo = Double.POSITIVE_INFINITY, cellHi = Double.NEGATIVE_INFINITY;
            double tLo = Double.POSITIVE_INFINITY, tHi = Double.NEGATIVE_INFINITY;

            for (ChargeArchiveStore.Sample s : viewSamples) {
                if (!Double.isNaN(s.usbV) && s.usbV > 3.5) usbMode = true;
            }
            for (ChargeArchiveStore.Sample s : viewSamples) {
                if (!Double.isNaN(s.power)) { if (s.power > pHi) pHi = s.power; pN++; }
                if (!Double.isNaN(s.current)) {
                    if (s.current < cLo) cLo = s.current;
                    if (s.current > cHi) cHi = s.current;
                    if (Math.abs(s.current) >= cAbsMax) { cAbsMax = Math.abs(s.current); cSignedPeak = s.current; }
                    cN++;
                }
                double v = usbMode ? ((!Double.isNaN(s.usbV) && s.usbV > 3.5) ? s.usbV : s.vbat) : s.vbat;
                if (!Double.isNaN(v)) { if (v < vLo) vLo = v; if (v > vHi) vHi = v; vN++; }
                if (usbMode && !Double.isNaN(s.vbat)) {
                    if (s.vbat < vLo) vLo = s.vbat;
                    if (s.vbat > vHi) vHi = s.vbat;
                }
                double cv = (!Double.isNaN(s.cellV) && s.cellV > 2.0) ? s.cellV : s.vbat;
                if (!Double.isNaN(cv)) { if (cv < cellLo) cellLo = cv; if (cv > cellHi) cellHi = cv; }
                if (!Double.isNaN(s.temp)) { if (s.temp < tLo) tLo = s.temp; if (s.temp > tHi) tHi = s.temp; }
            }
            pPeak = pN > 0 ? pHi : Double.NaN;
            pMin = 0;
            pMax = pN > 0 ? Math.max(5.0, pHi * 1.18) : 55.0;

            cPeak = cN > 0 ? (cHi > 0 ? cHi : cSignedPeak) : Double.NaN;
            if (cN == 0) { cMin = 0; cMax = 5; }
            else if (cLo >= 0) { cMin = 0; cMax = Math.max(1.0, cHi * 1.18); }
            else if (cHi <= 0) { cMin = Math.min(-1.0, cLo * 1.18); cMax = 0; }
            else { double sp = Math.max(0.5, cHi - cLo); cMin = cLo - sp * 0.16; cMax = cHi + sp * 0.16; }

            vPeak = vN > 0 ? vHi : Double.NaN;
            if (vN == 0) { vMin = 5; vMax = 12; }
            else { double sp = Math.max(0.6, vHi - vLo); vMin = Math.max(0.0, vLo - sp * 0.18); vMax = vHi + sp * 0.18; }

            if (cellLo <= cellHi) {
                double sp = Math.max(0.4, cellHi - cellLo);
                ovVMin = Math.max(0.0, cellLo - sp * 0.15);
                ovVMax = cellHi + sp * 0.15;
            } else { ovVMin = 3.5; ovVMax = 4.6; }

            if (tLo <= tHi) {
                ovTMin = Math.floor((tLo - 2.0) / 5.0) * 5.0;
                ovTMax = Math.ceil((tHi + 2.0) / 5.0) * 5.0;
                if (ovTMax - ovTMin < 10.0) ovTMax = ovTMin + 10.0;
            } else { ovTMin = 20; ovTMax = 50; }
        }

        private float mapY(double v, double lo, double hi, float top, float height) {
            double frac = Math.max(0.0, Math.min(1.0, (v - lo) / Math.max(1e-6, hi - lo)));
            return (float) (top + height - frac * height);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            boolean dual = (drawMode == MODE_DUAL);
            float plotL = d * 38f;
            float plotR = dual ? (w - d * 38f) : (w - d * 8f);
            float plotT = d * 10f;
            float plotB = h - d * 18f;
            float plotW = Math.max(d * 30f, plotR - plotL);
            float plotH = Math.max(d * 24f, plotB - plotT);
            lastPlotL = plotL;
            lastPlotR = plotR;

            int rows = 4;
            for (int i = 0; i <= rows; i++) {
                float y = plotT + (plotH * i) / rows;
                canvas.drawLine(plotL, y, plotR, y, gridPaint);
            }
            for (int i = 1; i <= 3; i++) {
                float x = plotL + (plotW * i) / 4f;
                canvas.drawLine(x, plotT, x, plotB, vGridPaint);
            }

            int n = viewSamples.size();
            if (n == 0) return;
            int denom = Math.max(1, n - 1);

            if (ovCap) {
                List<Pt> pts = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    ChargeArchiveStore.Sample s = viewSamples.get(i);
                    if (s.soc >= 0) {
                        float x = n == 1 ? plotR : (plotL + (i / (float) denom) * plotW);
                        pts.add(new Pt(x, mapY(s.soc, 0.0, 100.0, plotT, plotH)));
                    }
                }
                drawOverlay(canvas, pts, Color.parseColor("#F9A8D4"));
            }
            if (ovVolt && drawMode != MODE_VOLTAGE) {
                List<Pt> pts = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    ChargeArchiveStore.Sample s = viewSamples.get(i);
                    double cv = (!Double.isNaN(s.cellV) && s.cellV > 2.0) ? s.cellV : s.vbat;
                    if (!Double.isNaN(cv)) {
                        float x = n == 1 ? plotR : (plotL + (i / (float) denom) * plotW);
                        pts.add(new Pt(x, mapY(cv, ovVMin, ovVMax, plotT, plotH)));
                    }
                }
                drawOverlay(canvas, pts, Color.parseColor("#D8B4FE"));
            }
            if (ovTemp) {
                List<Pt> pts = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    ChargeArchiveStore.Sample s = viewSamples.get(i);
                    if (!Double.isNaN(s.temp)) {
                        float x = n == 1 ? plotR : (plotL + (i / (float) denom) * plotW);
                        pts.add(new Pt(x, mapY(s.temp, ovTMin, ovTMax, plotT, plotH)));
                    }
                }
                drawOverlay(canvas, pts, Color.parseColor("#FFD27D"));
            }

            int pCol = Color.parseColor("#78F0FF");
            int cCol = Color.parseColor("#7CFFB8");
            int vCol = Color.parseColor("#FFD479");

            if (dual) {
                List<Pt> pPts = new ArrayList<>();
                List<Pt> cPts = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    ChargeArchiveStore.Sample s = viewSamples.get(i);
                    float x = n == 1 ? plotR : (plotL + (i / (float) denom) * plotW);
                    if (!Double.isNaN(s.power)) pPts.add(new Pt(x, mapY(s.power, pMin, pMax, plotT, plotH)));
                    if (!Double.isNaN(s.current)) cPts.add(new Pt(x, mapY(s.current, cMin, cMax, plotT, plotH)));
                }
                drawPeakLine(canvas, pPeak, pMin, pMax, "峰 " + fmtWCompact(pPeak), pCol, plotL, plotR, plotT, plotH);
                drawLuminousStream(canvas, pPts, pCol, plotL, plotR, plotT, plotB);
                if (!cPts.isEmpty()) {
                    curLinePaint.setColor(cCol);
                    curGlowPaint.setColor(withAlpha(cCol, 60));
                    if (cPts.size() == 1) {
                        subPath.reset(); subPath.moveTo(plotL, cPts.get(0).y); subPath.lineTo(plotR, cPts.get(0).y);
                    } else {
                        buildMonotonePath(subPath, cPts);
                    }
                    canvas.drawPath(subPath, curGlowPaint);
                    canvas.drawPath(subPath, curLinePaint);
                    if (liveMode && scrubIdx < 0) {
                        Pt tip = cPts.get(cPts.size() - 1);
                        drawLiveBeacon(canvas, tip.x, tip.y, cCol, 0.72f);
                    }
                }

                int pd = pMax >= 10 ? 0 : 1;
                leftAxis.setColor(Color.parseColor("#D4E8FF"));
                for (int i = 0; i <= rows; i++) {
                    float y = plotT + (plotH * i) / rows;
                    double pv = pMax * (rows - i) / (double) rows;
                    canvas.drawText(String.format(Locale.US, "%." + pd + "fW", pv), plotL - d * 5f, y + d * 3f, leftAxis);
                }
                rightAxis.setColor(cCol);
                canvas.drawText(String.format(Locale.US, "%.1fA", cMax), w - d * 1f, plotT + d * 3f, rightAxis);
                canvas.drawText(String.format(Locale.US, "%.1fA", (cMax + cMin) * 0.5), w - d * 1f, plotT + plotH * 0.5f + d * 3f, rightAxis);
                canvas.drawText(String.format(Locale.US, "%.1fA", cMin), w - d * 1f, plotB + d * 3f, rightAxis);

                if (scrubIdx >= 0 && scrubIdx < n) {
                    ChargeArchiveStore.Sample s = viewSamples.get(scrubIdx);
                    float sx = n == 1 ? plotR : (plotL + (scrubIdx / (float) denom) * plotW);
                    canvas.drawLine(sx, plotT, sx, plotB, scrubLine);
                    if (!Double.isNaN(s.power)) drawScrubDot(canvas, sx, mapY(s.power, pMin, pMax, plotT, plotH), pCol);
                    if (!Double.isNaN(s.current)) drawScrubDot(canvas, sx, mapY(s.current, cMin, cMax, plotT, plotH), cCol);
                }
            } else {
                int col = drawMode == MODE_POWER ? pCol : (drawMode == MODE_CURRENT ? cCol : vCol);
                double lo = drawMode == MODE_POWER ? pMin : (drawMode == MODE_CURRENT ? cMin : vMin);
                double hi = drawMode == MODE_POWER ? pMax : (drawMode == MODE_CURRENT ? cMax : vMax);
                double pk = drawMode == MODE_POWER ? pPeak : (drawMode == MODE_CURRENT ? cPeak : vPeak);
                String pkTag = drawMode == MODE_POWER ? ("峰 " + fmtWCompact(pk))
                        : (drawMode == MODE_CURRENT ? ("峰 " + fmtACompact(pk))
                        : ("峰 " + String.format(Locale.US, "%.2fV", pk)));

                if (drawMode == MODE_CURRENT && lo < -0.05 && hi > 0.05) {
                    float zy = mapY(0.0, lo, hi, plotT, plotH);
                    canvas.drawLine(plotL, zy, plotR, zy, zeroPaint);
                }

                List<Pt> pts = new ArrayList<>();
                List<Pt> sec = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    ChargeArchiveStore.Sample s = viewSamples.get(i);
                    float x = n == 1 ? plotR : (plotL + (i / (float) denom) * plotW);
                    double v = drawMode == MODE_POWER ? s.power
                            : (drawMode == MODE_CURRENT ? s.current
                            : (usbMode ? ((!Double.isNaN(s.usbV) && s.usbV > 3.5) ? s.usbV : s.vbat) : s.vbat));
                    if (!Double.isNaN(v)) pts.add(new Pt(x, mapY(v, lo, hi, plotT, plotH)));
                    if (drawMode == MODE_VOLTAGE && usbMode && !Double.isNaN(s.vbat)) {
                        sec.add(new Pt(x, mapY(s.vbat, lo, hi, plotT, plotH)));
                    }
                }
                if (pts.size() >= 2) {
                    drawPeakLine(canvas, pk, lo, hi, pkTag, col, plotL, plotR, plotT, plotH);
                }
                drawLuminousStream(canvas, pts, col, plotL, plotR, plotT, plotB);
                if (sec.size() >= 2) {
                    buildMonotonePath(subPath, sec);
                    canvas.drawPath(subPath, secLinePaint);
                }

                leftAxis.setColor(Color.parseColor("#D4E8FF"));
                int td = drawMode == MODE_POWER ? (hi >= 10 ? 0 : 1) : 1;
                int ch = drawMode == MODE_POWER ? TelemetryScopeView.CH_POWER
                        : (drawMode == MODE_CURRENT ? TelemetryScopeView.CH_CURRENT : TelemetryScopeView.CH_VOLTAGE);
                boolean signed = (drawMode == MODE_CURRENT);
                for (int i = 0; i <= rows; i++) {
                    float y = plotT + (plotH * i) / rows;
                    double val = hi - ((hi - lo) * i) / rows;
                    canvas.drawText(TelemetryScopeView.fmtVal(val, ch, signed, td), plotL - d * 5f, y + d * 3f, leftAxis);
                }

                if (scrubIdx >= 0 && scrubIdx < n) {
                    ChargeArchiveStore.Sample s = viewSamples.get(scrubIdx);
                    double v = drawMode == MODE_POWER ? s.power
                            : (drawMode == MODE_CURRENT ? s.current
                            : (usbMode ? ((!Double.isNaN(s.usbV) && s.usbV > 3.5) ? s.usbV : s.vbat) : s.vbat));
                    float sx = n == 1 ? plotR : (plotL + (scrubIdx / (float) denom) * plotW);
                    canvas.drawLine(sx, plotT, sx, plotB, scrubLine);
                    if (!Double.isNaN(v)) drawScrubDot(canvas, sx, mapY(v, lo, hi, plotT, plotH), col);
                }
            }

            float ty = h - d * 3f;
            long totalMs = computeActiveElapsedMs(viewSamples, n - 1);
            int tickCount = (n >= 4 && totalMs >= 4000L) ? 5 : 2;
            for (int ti = 0; ti < tickCount; ti++) {
                float frac = ti / (float) Math.max(1, tickCount - 1);
                float tx = plotL + plotW * frac;
                if (ti == 0) timePaint.setTextAlign(Paint.Align.LEFT);
                else if (ti == tickCount - 1) timePaint.setTextAlign(Paint.Align.RIGHT);
                else timePaint.setTextAlign(Paint.Align.CENTER);
                String lbl = ti == 0 ? "0" : (n < 2 ? "实时" : formatElapsedCompact(Math.round(totalMs * frac)));
                canvas.drawText(lbl, tx, ty, timePaint);
            }
        }

        private void drawPeakLine(Canvas canvas, double peakVal, double lo, double hi, String tag,
                                  int col, float plotL, float plotR, float plotT, float plotH) {
            if (Double.isNaN(peakVal)) return;
            float py = mapY(peakVal, lo, hi, plotT, plotH);
            peakLinePaint.setColor(withAlpha(col, 92));
            canvas.drawLine(plotL, py, plotR, py, peakLinePaint);
            peakTagPaint.setColor(withAlpha(col, 230));
            float labelY = (py - d * 4f < plotT + d * 8f) ? (py + d * 11f) : (py - d * 4f);
            canvas.drawText(tag, plotR - d * 2f, labelY, peakTagPaint);
        }

        private void drawLuminousStream(Canvas canvas, List<Pt> pts, int col,
                                        float plotL, float plotR, float plotT, float plotB) {
            if (pts.isEmpty()) return;
            if (pts.size() == 1) {
                mainPath.reset();
                mainPath.moveTo(plotL, pts.get(0).y);
                mainPath.lineTo(plotR, pts.get(0).y);
                areaPath.set(mainPath);
                areaPath.lineTo(plotR, plotB);
                areaPath.lineTo(plotL, plotB);
                areaPath.close();
            } else {
                buildMonotonePath(mainPath, pts);
                areaPath.set(mainPath);
                areaPath.lineTo(pts.get(pts.size() - 1).x, plotB);
                areaPath.lineTo(pts.get(0).x, plotB);
                areaPath.close();
            }
            areaPaint.setShader(new LinearGradient(
                    0f, plotT, 0f, plotB,
                    withAlpha(col, 86), withAlpha(col, 4),
                    Shader.TileMode.CLAMP));
            canvas.drawPath(areaPath, areaPaint);

            glowPaint.setColor(withAlpha(col, 76));
            linePaint.setColor(col);
            canvas.drawPath(mainPath, glowPaint);
            canvas.drawPath(mainPath, linePaint);

            if (liveMode && pts.size() >= 2 && scrubIdx < 0) {
                float span = Math.max(1f, plotR - plotL);
                float bandW = span * 0.24f;
                float cx = plotL - bandW + (span + bandW * 2f) * streamPhase;
                sheenPaint.setShader(new LinearGradient(
                        cx - bandW, 0f, cx + bandW, 0f,
                        new int[]{0x00FFFFFF, 0xCCFFFFFF, 0x00FFFFFF},
                        new float[]{0f, 0.5f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawPath(mainPath, sheenPaint);
            }

            if (liveMode && scrubIdx < 0) {
                Pt tip = pts.get(pts.size() - 1);
                drawLiveBeacon(canvas, tip.x, tip.y, col, 1.0f);
            }
        }

        private void drawLiveBeacon(Canvas canvas, float x, float y, int col, float scale) {
            float wave = (streamPhase * 2f) % 1f;
            float haloR = (d * 4.5f + d * 7.5f * wave) * scale;
            int haloA = Math.round((1f - wave) * 115f);
            beaconHalo.setColor(withAlpha(col, Math.max(0, haloA)));
            canvas.drawCircle(x, y, haloR, beaconHalo);

            float dotR = d * 3.4f * scale;
            beaconRing.setColor(col);
            canvas.drawCircle(x, y, dotR, beaconCore);
            canvas.drawCircle(x, y, dotR, beaconRing);
        }

        private void drawOverlay(Canvas canvas, List<Pt> pts, int color) {
            if (pts.size() < 2) return;
            ovPaint.setColor(withAlpha(color, 195));
            buildMonotonePath(ovPath, pts);
            canvas.drawPath(ovPath, ovPaint);
        }

        private void drawScrubDot(Canvas canvas, float x, float y, int color) {
            scrubRing.setColor(color);
            canvas.drawCircle(x, y, d * 4.2f, scrubFill);
            canvas.drawCircle(x, y, d * 4.2f, scrubRing);
        }

        private void scrubToX(float x) {
            int n = viewSamples.size();
            if (n == 0) return;
            float span = Math.max(1f, lastPlotR - lastPlotL);
            float frac = Math.max(0f, Math.min(1f, (x - lastPlotL) / span));
            int idx = Math.min(n - 1, Math.round(frac * (n - 1)));
            if (idx != scrubIdx) owner.syncScrub(idx);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (viewSamples.isEmpty()) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    scrubbing = false;
                    scrubToX(downX);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = Math.abs(event.getX() - downX);
                    float dy = Math.abs(event.getY() - downY);
                    if (!scrubbing && (dx > touchSlop || dy > touchSlop)) {
                        if (dx >= dy) {
                            scrubbing = true;
                            ViewParent p = getParent();
                            if (p != null) p.requestDisallowInterceptTouchEvent(true);
                        } else {
                            owner.syncScrub(-1);
                            return false;
                        }
                    }
                    scrubToX(event.getX());
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    scrubbing = false;
                    owner.syncScrub(-1);
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }
    }

    private static final class TempScopeCanvas extends View {
        private final BatteryDetailsView owner;
        private final ThemePalette pal;
        private final float d;
        private final float touchSlop;

        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrubLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrubFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrubRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path linePath = new Path();
        private final Path areaPath = new Path();

        private List<ChargeArchiveStore.Sample> samples = new ArrayList<>();
        private double tMin = 20, tMax = 50;
        private int scrubIdx = -1;
        private float lastPlotL, lastPlotR;
        private float downX, downY;
        private boolean scrubbing = false;

        TempScopeCanvas(Context ctx, BatteryDetailsView owner, ThemePalette pal) {
            super(ctx);
            this.owner = owner;
            this.pal = pal;
            this.d = ctx.getResources().getDisplayMetrics().density;
            this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(Math.max(1f, d * 0.75f));
            gridPaint.setColor(pal.dark ? Color.parseColor("#20AFBCD3") : Color.parseColor("#1E606D83"));

            areaPaint.setStyle(Paint.Style.FILL);
            int traceCol = pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#F59E0B");

            glowPaint.setStyle(Paint.Style.STROKE);
            glowPaint.setStrokeCap(Paint.Cap.ROUND);
            glowPaint.setStrokeJoin(Paint.Join.ROUND);
            glowPaint.setStrokeWidth(d * 5.0f);
            glowPaint.setColor(withAlpha(traceCol, pal.dark ? 56 : 40));

            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            linePaint.setStrokeJoin(Paint.Join.ROUND);
            linePaint.setStrokeWidth(d * 2.2f);
            linePaint.setColor(traceCol);

            axisPaint.setTextSize(d * 9.5f);
            axisPaint.setColor(pal.muted);
            axisPaint.setTextAlign(Paint.Align.RIGHT);

            timePaint.setTextSize(d * 9.5f);
            timePaint.setColor(pal.muted);

            scrubLine.setStyle(Paint.Style.STROKE);
            scrubLine.setStrokeWidth(Math.max(1f, d));
            scrubLine.setColor(pal.dark ? Color.parseColor("#70FFFFFF") : Color.parseColor("#55161E30"));

            scrubFill.setStyle(Paint.Style.FILL);
            scrubFill.setColor(pal.card);

            scrubRing.setStyle(Paint.Style.STROKE);
            scrubRing.setStrokeWidth(d * 2.1f);
            scrubRing.setColor(traceCol);
        }

        void setData(List<ChargeArchiveStore.Sample> raw, boolean chargingCycle) {
            samples = downsample(raw, 360);
            if (scrubIdx >= samples.size()) scrubIdx = -1;
            double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
            for (ChargeArchiveStore.Sample s : samples) {
                if (!Double.isNaN(s.temp)) {
                    if (s.temp < lo) lo = s.temp;
                    if (s.temp > hi) hi = s.temp;
                }
            }
            if (lo <= hi) {
                tMin = Math.max(0.0, Math.floor((lo - 2.0) / 5.0) * 5.0);
                tMax = Math.ceil((hi + 2.0) / 5.0) * 5.0;
                if (tMax - tMin < 15.0) tMax = tMin + 15.0;
            } else {
                tMin = 20;
                tMax = 50;
            }
            invalidate();
        }

        void setExternalScrub(int idx) {
            if (scrubIdx != idx) {
                scrubIdx = idx;
                invalidate();
            }
        }

        private float mapY(double v, float top, float height) {
            double frac = Math.max(0.0, Math.min(1.0, (v - tMin) / Math.max(1e-6, tMax - tMin)));
            return (float) (top + height - frac * height);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float plotL = d * 38f;
            float plotR = w - d * 8f;
            float plotT = d * 8f;
            float plotB = h - d * 18f;
            float plotW = Math.max(d * 30f, plotR - plotL);
            float plotH = Math.max(d * 24f, plotB - plotT);
            lastPlotL = plotL;
            lastPlotR = plotR;

            int rows = 3;
            for (int i = 0; i <= rows; i++) {
                float y = plotT + (plotH * i) / rows;
                canvas.drawLine(plotL, y, plotR, y, gridPaint);
                double tv = tMax - ((tMax - tMin) * i) / rows;
                canvas.drawText(String.format(Locale.US, "%.0f°C", tv), plotL - d * 5f, y + d * 3f, axisPaint);
            }

            int n = samples.size();
            if (n == 0) return;
            int denom = Math.max(1, n - 1);

            List<Pt> pts = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ChargeArchiveStore.Sample s = samples.get(i);
                if (!Double.isNaN(s.temp)) {
                    float x = n == 1 ? plotR : (plotL + (i / (float) denom) * plotW);
                    pts.add(new Pt(x, mapY(s.temp, plotT, plotH)));
                }
            }
            if (!pts.isEmpty()) {
                if (pts.size() == 1) {
                    linePath.reset();
                    linePath.moveTo(plotL, pts.get(0).y);
                    linePath.lineTo(plotR, pts.get(0).y);
                    areaPath.set(linePath);
                    areaPath.lineTo(plotR, plotB);
                    areaPath.lineTo(plotL, plotB);
                    areaPath.close();
                } else {
                    buildMonotonePath(linePath, pts);
                    areaPath.set(linePath);
                    areaPath.lineTo(pts.get(pts.size() - 1).x, plotB);
                    areaPath.lineTo(pts.get(0).x, plotB);
                    areaPath.close();
                }
                int col = linePaint.getColor();
                areaPaint.setShader(new LinearGradient(
                        0f, plotT, 0f, plotB,
                        withAlpha(col, pal.dark ? 54 : 38), withAlpha(col, 3),
                        Shader.TileMode.CLAMP));
                canvas.drawPath(areaPath, areaPaint);
                canvas.drawPath(linePath, glowPaint);
                canvas.drawPath(linePath, linePaint);
            }

            if (scrubIdx >= 0 && scrubIdx < n) {
                ChargeArchiveStore.Sample s = samples.get(scrubIdx);
                float sx = n == 1 ? plotR : (plotL + (scrubIdx / (float) denom) * plotW);
                canvas.drawLine(sx, plotT, sx, plotB, scrubLine);
                if (!Double.isNaN(s.temp)) {
                    float sy = mapY(s.temp, plotT, plotH);
                    canvas.drawCircle(sx, sy, d * 4.2f, scrubFill);
                    canvas.drawCircle(sx, sy, d * 4.2f, scrubRing);
                }
            }

            float ty = h - d * 3f;
            long totalMs = computeActiveElapsedMs(samples, n - 1);
            int tickCount = (n >= 4 && totalMs >= 4000L) ? 5 : 2;
            for (int ti = 0; ti < tickCount; ti++) {
                float frac = ti / (float) Math.max(1, tickCount - 1);
                float tx = plotL + plotW * frac;
                if (ti == 0) timePaint.setTextAlign(Paint.Align.LEFT);
                else if (ti == tickCount - 1) timePaint.setTextAlign(Paint.Align.RIGHT);
                else timePaint.setTextAlign(Paint.Align.CENTER);
                String lbl = ti == 0 ? "0" : (n < 2 ? "实时" : formatElapsedCompact(Math.round(totalMs * frac)));
                canvas.drawText(lbl, tx, ty, timePaint);
            }
        }

        private void scrubToX(float x) {
            int n = samples.size();
            if (n == 0) return;
            float span = Math.max(1f, lastPlotR - lastPlotL);
            float frac = Math.max(0f, Math.min(1f, (x - lastPlotL) / span));
            int idx = Math.min(n - 1, Math.round(frac * (n - 1)));
            if (idx != scrubIdx) owner.syncScrub(idx);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (samples.isEmpty()) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    scrubbing = false;
                    scrubToX(downX);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = Math.abs(event.getX() - downX);
                    float dy = Math.abs(event.getY() - downY);
                    if (!scrubbing && (dx > touchSlop || dy > touchSlop)) {
                        if (dx >= dy) {
                            scrubbing = true;
                            ViewParent p = getParent();
                            if (p != null) p.requestDisallowInterceptTouchEvent(true);
                        } else {
                            owner.syncScrub(-1);
                            return false;
                        }
                    }
                    scrubToX(event.getX());
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    scrubbing = false;
                    owner.syncScrub(-1);
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }
    }
}
