package io.github.qimaoww.onepps;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.LinearInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ChargeHistoryActivity extends Activity
        implements ChargeArchiveStore.Listener, ChargeMonitorService.StateListener {
    private static final int MODE_POWER = 0;
    private static final int MODE_CURRENT = 1;
    private static final int MODE_DUAL = 2;
    private static final int MODE_VOLTAGE = 3;
    private static final long POLL_MS = 2500L;
    private static final long SEL_LIVE_AUTO = -1L;
    private static final long SEL_LIVE_CHARGE = -2L;
    private static final long SEL_LIVE_DISCHARGE = -3L;

    private ThemePalette pal;
    private ChargeArchiveStore store;
    private Handler mainHandler;
    private ExecutorService pollExec;
    private Toast activeToast;
    private ValueAnimator streamAnim;

    private int mode = MODE_POWER;
    private long selectedArchiveId = SEL_LIVE_AUTO; // <0 = live (auto / charge / discharge)
    private boolean archiveTabCharging = true;
    private boolean archiveTabUserPinned = false;
    private boolean isResumed = false;
    private boolean showOverlayCap = false;
    private boolean showOverlayVolt = false;
    private boolean showOverlayTemp = false;

    // UI refs (Blue Hero + Temp Card + Archive Card, ZERO nested boxes, ZERO vertical stacking)
    private TextView topLimitBtn;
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

    private LinearLayout tabBarWrap;
    private final TextView[] modeTabs = new TextView[4];
    private TextView scrubReadout;
    private FlatScopeCanvas scopeCanvas;
    private TextView legPrimary;
    private TextView legCap;
    private TextView legVolt;
    private TextView legTemp;

    private TextView tempStatsMeta;
    private TempScopeCanvas tempCanvas;

    private TextView archiveHeaderTitle;
    private TextView archiveNowBtn;
    private TextView clearArchivesBtn;
    private TextView archiveTabChargeBtn;
    private TextView archiveTabDischargeBtn;
    private TextView keepAliveStatusTag;
    private TextView batteryWhitelistBtn;
    private KeepAliveSwitchView keepAliveSwitch;
    private LinearLayout archiveRowsWrap;

    private final Runnable pollTask = () -> {
        if (isResumed) {
            pollLiveSample();
            mainHandler.postDelayed(this.pollTask, POLL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = ChargeArchiveStore.get(this);
        mainHandler = new Handler(Looper.getMainLooper());
        pollExec = Executors.newSingleThreadExecutor();
        rebuildUi();
        refreshView();
    }

    @Override
    protected void onResume() {
        super.onResume();
        isResumed = true;
        store.addListener(this);
        ChargeMonitorService.addStateListener(this);
        refreshView();
        startStreamAnimation();
        mainHandler.removeCallbacks(pollTask);
        mainHandler.postDelayed(pollTask, 400L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        isResumed = false;
        store.removeListener(this);
        ChargeMonitorService.removeStateListener(this);
        stopStreamAnimation();
        mainHandler.removeCallbacks(pollTask);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildUi();
        refreshView();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopStreamAnimation();
        mainHandler.removeCallbacks(pollTask);
        store.removeListener(this);
        if (activeToast != null) {
            activeToast.cancel();
            activeToast = null;
        }
        if (pollExec != null) {
            pollExec.shutdownNow();
        }
    }

    private void startStreamAnimation() {
        stopStreamAnimation();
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

    @Override
    public void onArchiveStoreChanged() {
        mainHandler.post(() -> {
            if (!isFinishing() && !isDestroyed()) {
                refreshView();
            }
        });
    }

    @Override
    public void onKeepAliveStateChanged(boolean enabled, boolean running) {
        if (!isFinishing() && !isDestroyed()) {
            renderKeepAliveRow();
        }
    }

    private void pollLiveSample() {
        final Context appCtx = getApplicationContext();
        pollExec.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, "status", "");
            if (res == null || res.code != 0) return;
            Map<String, String> d = RootShell.parseKv(res.stdout);
            if (d == null || d.isEmpty()) return;

            boolean capDualCell = "1".equals(d.get("cap_dual_cell"));
            double rUsbV = parseDoubleOrNaN(d.get("usb_v"));
            double rUsbI = parseDoubleOrNaN(d.get("usb_i"));
            double usbV = !Double.isNaN(rUsbV) ? (rUsbV > 100000 ? rUsbV / 1e6 : rUsbV / 1e3) : Double.NaN;
            double usbA = !Double.isNaN(rUsbI) ? (Math.abs(rUsbI) > 20000 ? Math.abs(rUsbI) / 1e6 : Math.abs(rUsbI) / 1e3) : Double.NaN;

            double rBattV = parseDoubleOrNaN(d.get("batt_v"));
            double battV = !Double.isNaN(rBattV) ? (rBattV > 20000 ? rBattV / 1e6 : rBattV / 1e3) : Double.NaN;
            double c1 = parseCellVolt(d.get("cell1_v"));
            double c2 = parseCellVolt(d.get("cell2_v"));
            double displayBattV = (capDualCell && !Double.isNaN(c1) && !Double.isNaN(c2)) ? (c1 + c2) : battV;

            double rBattI = parseDoubleOrNaN(d.get("batt_i"));
            String battIUnit = d.get("batt_i_unit");
            double battMa;
            if (Double.isNaN(rBattI)) battMa = Double.NaN;
            else if ("mA".equalsIgnoreCase(battIUnit)) battMa = rBattI;
            else if ("uA".equalsIgnoreCase(battIUnit)) battMa = rBattI / 1000.0;
            else battMa = Math.abs(rBattI) > 50000 ? rBattI / 1000.0 : rBattI;

            String chgStatus = d.get("chg_status");
            boolean statusCharging = "Charging".equalsIgnoreCase(chgStatus);
            boolean charging = statusCharging || (!Double.isNaN(battMa) && battMa < -50) || (!Double.isNaN(usbV) && usbV > 4.0);

            double pW = Double.NaN;
            if (!Double.isNaN(displayBattV) && !Double.isNaN(battMa)) {
                pW = displayBattV * Math.abs(battMa) / 1000.0;
            } else if (!Double.isNaN(usbV) && !Double.isNaN(usbA) && usbA > 0.05) {
                pW = Math.abs(usbV * usbA);
            }
            double signedCurA = Double.NaN;
            if (!Double.isNaN(battMa)) {
                boolean isIn = statusCharging || battMa < 0;
                signedCurA = (isIn ? 1.0 : -1.0) * (Math.abs(battMa) / 1000.0);
            }
            double t10 = parseDoubleOrNaN(d.get("temp_x10"));
            double tempC = !Double.isNaN(t10) ? t10 / 10.0 : Double.NaN;
            int soc = parseIntOr(d.get("soc"), -1);
            double usbVSample = (!Double.isNaN(usbV) && usbV > 3.5) ? usbV : Double.NaN;
            double usbPSample = (!Double.isNaN(usbVSample) && !Double.isNaN(usbA) && usbA > 0.01)
                    ? (usbVSample * usbA) : Double.NaN;
            double cellVSample = (!Double.isNaN(c1) && !Double.isNaN(c2))
                    ? ((c1 + c2) * 0.5)
                    : ((!Double.isNaN(displayBattV) && capDualCell && displayBattV > 5.5) ? (displayBattV * 0.5) : displayBattV);

            String proto = MainActivity.formatProtocolLabelPublic(d, charging);
            boolean loaded = "1".equals(d.get("loaded"));
            int activeW = parseIntOr(d.get("active_w"), 0);
            int activeBoost = parseIntOr(d.get("active_boost"), 0);
            String profile = (loaded && activeW > 0)
                    ? (activeW + "W" + (activeBoost == 2 ? " 极速" : (activeBoost == 1 ? " 均衡" : "")))
                    : "";

            store.recordSample(System.currentTimeMillis(), signedCurA, pW, displayBattV, usbVSample,
                    tempC, soc, charging, proto, profile, usbPSample, cellVSample);
        });
    }

    private boolean isNightMode() {
        int flags = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return flags == Configuration.UI_MODE_NIGHT_YES;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private GradientDrawable roundedBox(int fill, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarTheme() {
        Window w = getWindow();
        w.setStatusBarColor(pal.page);
        w.setNavigationBarColor(pal.page);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(pal.dark ? 0 : mask, mask);
            }
        } else {
            View decor = w.getDecorView();
            int f = decor.getSystemUiVisibility();
            if (pal.dark) {
                f &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                f &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(f);
        }
    }

    private void rebuildUi() {
        pal = ThemePalette.of(isNightMode());
        boolean wide = getResources().getConfiguration().screenWidthDp >= 700;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(pal.page);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
                return WindowInsets.CONSUMED;
            } else {
                @SuppressWarnings("deprecation")
                int top = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation")
                int bottom = insets.getSystemWindowInsetBottom();
                @SuppressWarnings("deprecation")
                int left = insets.getSystemWindowInsetLeft();
                @SuppressWarnings("deprecation")
                int right = insets.getSystemWindowInsetRight();
                v.setPadding(left, top, right, bottom);
                return insets.consumeSystemWindowInsets();
            }
        });

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);

        FrameLayout center = new FrameLayout(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(wide ? 28 : 16);
        content.setPadding(hPad, dp(12), hPad, dp(24));

        int maxW = dp(920);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                Math.min(screenW, maxW), ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        center.addView(content, cLp);
        scroll.addView(center, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Top Navigation Bar
        content.addView(buildTopBar());

        // 2. Card 1: Signature OnePPS Blue Gradient Hero + Live Telemetry + Glowing Data Stream
        LinearLayout mainCard = buildMainCurveCard();
        LinearLayout.LayoutParams mcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mcLp.topMargin = dp(12);
        content.addView(mainCard, mcLp);

        // 3. Card 2: Flat Dedicated Temperature / Time Curve
        LinearLayout tempCard = buildTempCard();
        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tpLp.topMargin = dp(12);
        content.addView(tempCard, tpLp);

        // 4. Card 3: Flat Charging Archives (default 20, configurable 1-200)
        LinearLayout archCard = buildArchiveCard();
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = dp(12);
        content.addView(archCard, arLp);

        setContentView(root);
        applySystemBarTheme();
    }

    private LinearLayout buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextColor(pal.ink);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setGravity(Gravity.CENTER);
        back.setIncludeFontPadding(false);
        back.setBackground(roundedBox(pal.card, 18));
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        bLp.rightMargin = dp(10);
        bar.addView(back, bLp);

        TextView title = new TextView(this);
        title.setText("充放电曲线");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        topLimitBtn = new TextView(this);
        topLimitBtn.setText("上限 " + store.getMaxArchives());
        topLimitBtn.setTextColor(pal.accent);
        topLimitBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        topLimitBtn.setTypeface(Typeface.DEFAULT_BOLD);
        topLimitBtn.setGravity(Gravity.CENTER);
        topLimitBtn.setPadding(dp(12), 0, dp(12), 0);
        topLimitBtn.setBackground(roundedBox(pal.tint, 12));
        topLimitBtn.setOnClickListener(v -> showArchiveLimitDialog());
        bar.addView(topLimitBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

        return bar;
    }

    private LinearLayout buildMainCurveCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(15), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                new int[]{pal.meter0, pal.meter1, pal.meter2});
        bg.setCornerRadius(dp(24));
        card.setBackground(bg);

        final int divCol = Color.parseColor("#2EFFFFFF");
        final int subtleCol = Color.parseColor("#CBE3FF");

        // 1. Clean Live Status Bar: [● 充电中] [PPS · 55W 极速] <---> [00:28 · 42s]
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        scopeStatusDot = new View(this);
        GradientDrawable dBg = new GradientDrawable();
        dBg.setShape(GradientDrawable.OVAL);
        dBg.setColor(pal.meterMint);
        scopeStatusDot.setBackground(dBg);
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        sdLp.rightMargin = dp(6);
        head.addView(scopeStatusDot, sdLp);

        scopeStateText = new TextView(this);
        scopeStateText.setText("等待采样");
        scopeStateText.setTextColor(Color.WHITE);
        scopeStateText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        scopeStateText.setTypeface(Typeface.DEFAULT_BOLD);
        scopeStateText.setSingleLine(true);
        head.addView(scopeStateText);

        scopeProtoPill = new TextView(this);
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

        View spacer = new View(this);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        scopeMeta = new TextView(this);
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

        // 2. Hero Live Telemetry Baseline: [34.1 W   +4.08A   41%]  <--->  [+0.12Wh] (fits 297dp with 70dp+ margin!)
        LinearLayout heroLine = new LinearLayout(this);
        heroLine.setOrientation(LinearLayout.HORIZONTAL);
        heroLine.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlLp.topMargin = dp(8);
        hlLp.bottomMargin = dp(9);

        heroPowerVal = new TextView(this);
        heroPowerVal.setText("—");
        heroPowerVal.setTextColor(Color.WHITE);
        heroPowerVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        heroPowerVal.setTypeface(Typeface.DEFAULT_BOLD);
        heroPowerVal.setFontFeatureSettings("tnum");
        heroPowerVal.setIncludeFontPadding(false);
        heroPowerVal.setSingleLine(true);
        heroLine.addView(heroPowerVal);

        heroPowerUnit = new TextView(this);
        heroPowerUnit.setText("W");
        heroPowerUnit.setTextColor(Color.parseColor("#BFE0FF"));
        heroPowerUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        heroPowerUnit.setTypeface(Typeface.DEFAULT_BOLD);
        heroPowerUnit.setSingleLine(true);
        LinearLayout.LayoutParams puLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        puLp.leftMargin = dp(3);
        heroLine.addView(heroPowerUnit, puLp);

        heroCurVal = new TextView(this);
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

        heroSocVal = new TextView(this);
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

        heroWhVal = new TextView(this);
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

        // Hairline divider
        View divTop = new View(this);
        divTop.setBackgroundColor(divCol);
        card.addView(divTop, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        // 3. Three Clean Single-Value Metric Pairs (1 label + 1 value per half = 50dp+ margin, ZERO clipping on 360dp!)
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1Lp.topMargin = dp(8);
        statPeakP = addPairStat(r1, "峰值功率", Color.parseColor("#8AF0FF"))[1];
        addVerticalHairline(r1, divCol);
        statAvgP = addPairStat(r1, "平均功率", Color.parseColor("#E8F4FF"))[1];
        card.addView(r1, r1Lp);

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(6);
        statPeakI = addPairStat(r2, "峰值电流", Color.parseColor("#7CFFB8"))[1];
        addVerticalHairline(r2, divCol);
        statAvgI = addPairStat(r2, "平均电流", Color.parseColor("#E8F4FF"))[1];
        card.addView(r2, r2Lp);

        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        r3.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3Lp.topMargin = dp(6);
        r3Lp.bottomMargin = dp(8);
        statCellVal = addPairStat(r3, "单电芯", Color.WHITE)[1];
        addVerticalHairline(r3, divCol);
        TextView[] inPair = addPairStat(r3, "输入", Color.parseColor("#E8F4FF"));
        statInputLabel = inPair[0];
        statInputVal = inPair[1];
        card.addView(r3, r3Lp);

        // Hairline divider
        View div = new View(this);
        div.setBackgroundColor(divCol);
        card.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        // 4. Channel selector / Full-width scrub readout slot (same height = zero jump, full 297dp width when scrubbing!)
        FrameLayout ctrlSlot = new FrameLayout(this);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(28));
        trLp.topMargin = dp(9);
        trLp.bottomMargin = dp(6);

        tabBarWrap = new LinearLayout(this);
        tabBarWrap.setOrientation(LinearLayout.HORIZONTAL);
        tabBarWrap.setGravity(Gravity.CENTER_VERTICAL);
        String[] labels = {"功率", "电流", "双轴", "电压"};
        for (int i = 0; i < 4; i++) {
            final int m = i;
            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(11), 0, dp(11), 0);
            tv.setOnClickListener(v -> {
                mode = m;
                renderModeTabs();
                scopeCanvas.setMode(mode);
                syncScrub(-1);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
            if (i > 0) lp.leftMargin = dp(4);
            tabBarWrap.addView(tv, lp);
            modeTabs[i] = tv;
        }
        ctrlSlot.addView(tabBarWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scrubReadout = new TextView(this);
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

        // 5. Direct full-bleed luminous data stream canvas
        scopeCanvas = new FlatScopeCanvas(this, this, pal);
        card.addView(scopeCanvas, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(180)));

        // 6. Compact flat dot+text legend row (fits 297dp with generous margin)
        LinearLayout legRow = new LinearLayout(this);
        legRow.setOrientation(LinearLayout.HORIZONTAL);
        legRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = dp(7);

        legPrimary = buildFlatLegend("● 功率W", Color.parseColor("#78F0FF"), null);
        legCap = buildFlatLegend("● 电量%", Color.parseColor("#F9A8D4"), v -> {
            showOverlayCap = !showOverlayCap;
            renderOverlayLegends();
            scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        });
        legVolt = buildFlatLegend("● 电压V", Color.parseColor("#D8B4FE"), v -> {
            showOverlayVolt = !showOverlayVolt;
            renderOverlayLegends();
            scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        });
        legTemp = buildFlatLegend("● 温度°C", Color.parseColor("#FFD27D"), v -> {
            showOverlayTemp = !showOverlayTemp;
            renderOverlayLegends();
            scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        });

        legRow.addView(legPrimary, new LinearLayout.LayoutParams(0, dp(24), 1f));
        legRow.addView(legCap, new LinearLayout.LayoutParams(0, dp(24), 1f));
        legRow.addView(legVolt, new LinearLayout.LayoutParams(0, dp(24), 1f));
        legRow.addView(legTemp, new LinearLayout.LayoutParams(0, dp(24), 1f));
        card.addView(legRow, lrLp);

        renderModeTabs();
        renderOverlayLegends();
        return card;
    }

    private void addVerticalHairline(LinearLayout row, int color) {
        View v = new View(this);
        v.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(13));
        lp.leftMargin = dp(10);
        lp.rightMargin = dp(10);
        row.addView(v, lp);
    }

    private TextView[] addPairStat(LinearLayout row, String label, int valColor) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);

        TextView k = new TextView(this);
        k.setText(label);
        k.setTextColor(Color.parseColor("#BFE0FF"));
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        k.setSingleLine(true);
        item.addView(k);

        TextView v = new TextView(this);
        v.setText("—");
        v.setTextColor(valColor);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setFontFeatureSettings("tnum");
        v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vLp.leftMargin = dp(6);
        item.addView(v, vLp);

        row.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return new TextView[]{k, v};
    }

    private TextView buildFlatLegend(String label, int color, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setTag(color);
        if (l != null) tv.setOnClickListener(l);
        return tv;
    }

    private void renderModeTabs() {
        for (int i = 0; i < 4; i++) {
            boolean active = (i == mode);
            if (active) {
                modeTabs[i].setBackground(roundedBox(Color.parseColor("#38FFFFFF"), 8));
                modeTabs[i].setTextColor(Color.WHITE);
            } else {
                modeTabs[i].setBackground(null);
                modeTabs[i].setTextColor(Color.parseColor("#C2DEFF"));
            }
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
        tv.setTextColor(active ? col : Color.parseColor("#CBE3FF"));
        tv.setAlpha(active ? 1.0f : 0.52f);
    }

    private LinearLayout buildTempCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(roundedBox(pal.card, 22));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("温度曲线");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tempStatsMeta = new TextView(this);
        tempStatsMeta.setText("—");
        tempStatsMeta.setTextColor(pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#B45309"));
        tempStatsMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tempStatsMeta.setTypeface(Typeface.DEFAULT_BOLD);
        tempStatsMeta.setFontFeatureSettings("tnum");
        tempStatsMeta.setSingleLine(true);
        hdr.addView(tempStatsMeta);
        card.addView(hdr);

        tempCanvas = new TempScopeCanvas(this, this, pal);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(126));
        tcLp.topMargin = dp(10);
        card.addView(tempCanvas, tcLp);
        return card;
    }

    private LinearLayout buildArchiveCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(15), dp(16), dp(12));
        card.setBackground(roundedBox(pal.card, 22));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        archiveHeaderTitle = new TextView(this);
        archiveHeaderTitle.setText("充放电存档 · 0 / " + store.getMaxArchives());
        archiveHeaderTitle.setTextColor(pal.ink);
        archiveHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        archiveHeaderTitle.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(archiveHeaderTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        archiveNowBtn = new TextView(this);
        archiveNowBtn.setText("存档当前");
        archiveNowBtn.setTextColor(pal.accent);
        archiveNowBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        archiveNowBtn.setTypeface(Typeface.DEFAULT_BOLD);
        archiveNowBtn.setGravity(Gravity.CENTER);
        archiveNowBtn.setPadding(dp(10), 0, dp(10), 0);
        archiveNowBtn.setBackground(roundedBox(pal.tint, 9));
        archiveNowBtn.setOnClickListener(v -> {
            ChargeArchiveStore.SessionMeta saved = archiveTabCharging
                    ? store.archiveLiveChargeNow()
                    : store.archiveLiveDischargeNow();
            if (saved != null) {
                int cnt = store.getArchives(archiveTabCharging).size();
                showToast((archiveTabCharging ? "已存档充电" : "已存档耗电") + "（" + cnt + "/" + store.getMaxArchives() + "）");
            } else {
                showToast("采样点不足");
            }
        });
        hdr.addView(archiveNowBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));

        clearArchivesBtn = new TextView(this);
        clearArchivesBtn.setText("清空");
        clearArchivesBtn.setTextColor(pal.danger);
        clearArchivesBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        clearArchivesBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearArchivesBtn.setGravity(Gravity.CENTER);
        clearArchivesBtn.setPadding(dp(10), 0, dp(10), 0);
        clearArchivesBtn.setBackground(roundedBox(pal.dangerBg, 9));
        clearArchivesBtn.setVisibility(View.GONE);
        clearArchivesBtn.setOnClickListener(v -> confirmClearAllArchives());
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
        clLp.leftMargin = dp(6);
        hdr.addView(clearArchivesBtn, clLp);

        card.addView(hdr);

        // Clean 2-segment switch strictly separating Charging vs Discharging records
        LinearLayout segWrap = new LinearLayout(this);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
        segWrap.setBackground(roundedBox(pal.inset, 12));
        LinearLayout.LayoutParams swWrapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        swWrapLp.topMargin = dp(10);

        archiveTabChargeBtn = new TextView(this);
        archiveTabChargeBtn.setText("充电记录");
        archiveTabChargeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        archiveTabChargeBtn.setTypeface(Typeface.DEFAULT_BOLD);
        archiveTabChargeBtn.setGravity(Gravity.CENTER);
        archiveTabChargeBtn.setSingleLine(true);
        archiveTabChargeBtn.setOnClickListener(v -> {
            archiveTabUserPinned = true;
            archiveTabCharging = true;
            if (store.getLiveChargeSummary() != null) {
                selectedArchiveId = SEL_LIVE_CHARGE;
            } else {
                List<ChargeArchiveStore.SessionMeta> chgs = store.getArchives(true);
                selectedArchiveId = chgs.isEmpty() ? SEL_LIVE_CHARGE : chgs.get(0).id;
            }
            refreshView();
        });
        segWrap.addView(archiveTabChargeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        archiveTabDischargeBtn = new TextView(this);
        archiveTabDischargeBtn.setText("耗电记录");
        archiveTabDischargeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        archiveTabDischargeBtn.setTypeface(Typeface.DEFAULT_BOLD);
        archiveTabDischargeBtn.setGravity(Gravity.CENTER);
        archiveTabDischargeBtn.setSingleLine(true);
        archiveTabDischargeBtn.setOnClickListener(v -> {
            archiveTabUserPinned = true;
            archiveTabCharging = false;
            selectedArchiveId = SEL_LIVE_DISCHARGE;
            refreshView();
        });
        LinearLayout.LayoutParams dTabLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        dTabLp.leftMargin = dp(3);
        segWrap.addView(archiveTabDischargeBtn, dTabLp);
        card.addView(segWrap, swWrapLp);

        // Clean single-line Keep-Alive toggle row (zero nested card, zero redundant copy!)
        LinearLayout kaRow = new LinearLayout(this);
        kaRow.setOrientation(LinearLayout.HORIZONTAL);
        kaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams kaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kaLp.topMargin = dp(10);
        kaLp.bottomMargin = dp(8);

        TextView kaLbl = new TextView(this);
        kaLbl.setText("后台保活记录");
        kaLbl.setTextColor(pal.ink);
        kaLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        kaLbl.setTypeface(Typeface.DEFAULT_BOLD);
        kaLbl.setSingleLine(true);
        kaRow.addView(kaLbl);

        keepAliveStatusTag = new TextView(this);
        keepAliveStatusTag.setText("已关闭");
        keepAliveStatusTag.setTextColor(pal.muted);
        keepAliveStatusTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        keepAliveStatusTag.setTypeface(Typeface.DEFAULT_BOLD);
        keepAliveStatusTag.setSingleLine(true);
        LinearLayout.LayoutParams ksLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ksLp.leftMargin = dp(6);
        kaRow.addView(keepAliveStatusTag, ksLp);

        View kaSpacer = new View(this);
        kaRow.addView(kaSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        batteryWhitelistBtn = new TextView(this);
        batteryWhitelistBtn.setText("电池白名单");
        batteryWhitelistBtn.setTextColor(pal.amber);
        batteryWhitelistBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        batteryWhitelistBtn.setTypeface(Typeface.DEFAULT_BOLD);
        batteryWhitelistBtn.setGravity(Gravity.CENTER);
        batteryWhitelistBtn.setPadding(dp(8), 0, dp(8), 0);
        batteryWhitelistBtn.setBackground(roundedBox(pal.inset, 8));
        batteryWhitelistBtn.setVisibility(View.GONE);
        batteryWhitelistBtn.setOnClickListener(v -> ChargeMonitorService.requestIgnoreBatteryOptimization(this));
        LinearLayout.LayoutParams bwLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(25));
        bwLp.rightMargin = dp(8);
        kaRow.addView(batteryWhitelistBtn, bwLp);

        keepAliveSwitch = new KeepAliveSwitchView(this, pal);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(44), dp(26));
        kaRow.addView(keepAliveSwitch, swLp);

        kaRow.setOnClickListener(v -> toggleKeepAlive());
        card.addView(kaRow, kaLp);

        View kaDiv = new View(this);
        kaDiv.setBackgroundColor(pal.line);
        card.addView(kaDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        archiveRowsWrap = new LinearLayout(this);
        archiveRowsWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rwLp.topMargin = dp(6);
        card.addView(archiveRowsWrap, rwLp);

        renderKeepAliveRow();
        return card;
    }

    private void toggleKeepAlive() {
        boolean next = !ChargeMonitorService.isEnabled(this);
        if (next && Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 201);
            }
        }
        ChargeMonitorService.setEnabled(this, next);
        renderKeepAliveRow();
        if (next) {
            if (!ChargeMonitorService.isBatteryOptimizationIgnored(this)) {
                showToast("已开启后台保活，点「电池白名单」可防息屏杀后台");
            } else {
                showToast("已开启后台保活记录");
            }
        } else {
            showToast("已关闭后台保活");
        }
    }

    private void renderKeepAliveRow() {
        if (keepAliveSwitch == null) return;
        boolean enabled = ChargeMonitorService.isEnabled(this);
        keepAliveSwitch.setChecked(enabled);
        if (enabled) {
            keepAliveStatusTag.setText(ChargeMonitorService.isRunning() ? "运行中" : "已开启");
            keepAliveStatusTag.setTextColor(pal.green);
            boolean ignored = ChargeMonitorService.isBatteryOptimizationIgnored(this);
            batteryWhitelistBtn.setVisibility(ignored ? View.GONE : View.VISIBLE);
        } else {
            keepAliveStatusTag.setText("已关闭");
            keepAliveStatusTag.setTextColor(pal.muted);
            batteryWhitelistBtn.setVisibility(View.GONE);
        }
    }

    private void refreshView() {
        int maxLim = store.getMaxArchives();
        if (!archiveTabUserPinned) {
            archiveTabCharging = store.isLastSampleCharging();
        }
        List<ChargeArchiveStore.SessionMeta> chgArchives = store.getArchives(true);
        List<ChargeArchiveStore.SessionMeta> disArchives = store.getArchives(false);
        List<ChargeArchiveStore.SessionMeta> tabArchives = archiveTabCharging ? chgArchives : disArchives;

        topLimitBtn.setText("上限 " + maxLim);
        archiveHeaderTitle.setText((archiveTabCharging ? "充电存档 · " : "耗电存档 · ") + tabArchives.size() + " / " + maxLim);
        clearArchivesBtn.setVisibility(tabArchives.isEmpty() ? View.GONE : View.VISIBLE);

        if (archiveTabChargeBtn != null && archiveTabDischargeBtn != null) {
            archiveTabChargeBtn.setText("充电 (" + chgArchives.size() + ")");
            archiveTabDischargeBtn.setText("耗电 (" + disArchives.size() + ")");
            styleArchiveTab(archiveTabChargeBtn, archiveTabCharging);
            styleArchiveTab(archiveTabDischargeBtn, !archiveTabCharging);
        }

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
            // Charging session just ended and was archived (or unplugged on Charging tab): show latest archive cleanly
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
        renderKeepAliveRow();
        scopeCanvas.setLiveMode(liveActivelySampling);
        scopeCanvas.setOverlays(showOverlayCap, showOverlayVolt, showOverlayTemp);
        scopeCanvas.setData(pts, mode, chargingCycle);
        if (tempCanvas != null) tempCanvas.setData(pts, chargingCycle);
        syncScrub(-1);
        renderArchiveList(tabArchives);
    }

    private void styleArchiveTab(TextView btn, boolean active) {
        if (active) {
            btn.setBackground(roundedBox(pal.blue, 9));
            btn.setTextColor(Color.WHITE);
        } else {
            btn.setBackground(null);
            btn.setTextColor(pal.muted);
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

        // 1. Status bar (State + short crisp protocol/profile badge + active duration)
        if (!isLive) {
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

        // 2. Hero Live Baseline (shows LIVE real-time values when live; PEAK summary when archive)
        double showP = isLive ? last.power : m.peakPower;
        double showI = isLive ? last.current : m.peakCurrent;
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

        // 3. Three Clean Single-Value Metric Pairs (ZERO clipping on 360dp!)
        statPeakP.setText(fmtWSpaced(m.peakPower));
        statAvgP.setText(fmtWSpaced(m.avgPower));
        statPeakI.setText(fmtASpaced(m.peakCurrent));
        statAvgI.setText(fmtASpaced(m.avgCurrent));

        double cellV = (!Double.isNaN(last.cellV) && last.cellV > 2.0) ? last.cellV : m.latestCellV;
        statCellVal.setText(!Double.isNaN(cellV) && cellV > 2.0 ? String.format(Locale.US, "%.3f V", cellV) : "—");

        double usbP = (!Double.isNaN(last.usbPower) && last.usbPower > 0.1) ? last.usbPower : m.peakUsbPower;
        double usbV = (!Double.isNaN(last.usbV) && last.usbV > 3.5) ? last.usbV : m.maxUsbV;
        if (!Double.isNaN(usbP) && usbP > 0.1) {
            statInputLabel.setText("USB 输入");
            statInputVal.setText(fmtWSpaced(usbP));
        } else if (!Double.isNaN(usbV) && usbV > 3.5) {
            statInputLabel.setText("VBUS");
            statInputVal.setText(String.format(Locale.US, "%.2f V", usbV));
        } else if (!Double.isNaN(last.vbat) && last.vbat > 5.0) {
            statInputLabel.setText("整包电压");
            statInputVal.setText(String.format(Locale.US, "%.2f V", last.vbat));
        } else {
            statInputLabel.setText("输入");
            statInputVal.setText("未接入");
        }

        // 4. Temp curve header
        if (!Double.isNaN(m.peakTemp) && m.peakTemp > 0) {
            StringBuilder tb = new StringBuilder();
            if (isLive && !Double.isNaN(last.temp)) {
                tb.append(String.format(Locale.US, "%.1f°C · ", last.temp));
            }
            tb.append("峰 ").append(String.format(Locale.US, "%.1f°C", m.peakTemp));
            if (!Double.isNaN(m.startTemp) && m.startTemp > 0) {
                tb.append(String.format(Locale.US, " · %+.1f°C", m.peakTemp - m.startTemp));
            }
            tempStatsMeta.setText(tb.toString());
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
        if (scopeCanvas != null) scopeCanvas.setExternalScrub(scrubIndex);
        if (tempCanvas != null) tempCanvas.setExternalScrub(scrubIndex);
        updateScrubReadout(scrubIndex);
    }

    private void updateScrubReadout(int scrubIndex) {
        List<ChargeArchiveStore.Sample> pts = scopeCanvas.viewSamples;
        if (pts.isEmpty() || scrubIndex < 0 || scrubIndex >= pts.size()) {
            scrubReadout.setText("");
            scrubReadout.setVisibility(View.GONE);
            if (tabBarWrap != null) tabBarWrap.setVisibility(View.VISIBLE);
            return;
        }
        ChargeArchiveStore.Sample s = pts.get(scrubIndex);
        long activeMs = computeActiveElapsedMs(pts, scrubIndex, scopeCanvas.chargingCycle);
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
        scrubReadout.setText(sb.toString());
        scrubReadout.setVisibility(View.VISIBLE);
        if (tabBarWrap != null) tabBarWrap.setVisibility(View.INVISIBLE);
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
                            refreshView();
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
                            refreshView();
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
                        refreshView();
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
                        refreshView();
                    },
                    () -> {
                        store.deleteArchive(m.id);
                        if (selectedArchiveId == m.id) {
                            selectedArchiveId = archiveTabCharging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
                        }
                        refreshView();
                    }
            );
        }
    }

    private void addArchiveRow(String title, String sub, String rightTag, boolean selected,
                               Runnable onSelect, Runnable onDelete) {
        if (archiveRowsWrap.getChildCount() > 0) {
            View div = new View(this);
            div.setBackgroundColor(pal.line);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
            dLp.topMargin = dp(2);
            dLp.bottomMargin = dp(2);
            archiveRowsWrap.addView(div, dLp);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(selected ? 10 : 4), dp(9), dp(selected ? 8 : 2), dp(9));
        if (selected) {
            row.setBackground(roundedBox(pal.tint, 12));
        }
        row.setOnClickListener(v -> onSelect.run());

        if (selected) {
            View bar = new View(this);
            bar.setBackground(roundedBox(pal.blue, 2));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(3), dp(30));
            bLp.rightMargin = dp(9);
            row.addView(bar, bLp);
        }

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(selected ? pal.accent : pal.ink);
        tvT.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        tvT.setSingleLine(true);
        tvT.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(tvT);

        TextView tvS = new TextView(this);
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

        TextView tag = new TextView(this);
        tag.setText(rightTag);
        tag.setTextColor(selected ? pal.accent : pal.muted);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tgLp.leftMargin = dp(8);
        row.addView(tag, tgLp);

        if (onDelete != null) {
            TextView del = new TextView(this);
            del.setText("×");
            del.setTextColor(pal.muted);
            del.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            del.setTypeface(Typeface.DEFAULT_BOLD);
            del.setGravity(Gravity.CENTER);
            del.setOnClickListener(v -> onDelete.run());
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(dp(28), dp(28));
            dlLp.leftMargin = dp(4);
            row.addView(del, dlLp);
        }

        archiveRowsWrap.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void showArchiveLimitDialog() {
        final int current = store.getMaxArchives();
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(dp(14), dp(2), dp(14), dp(2));
        inputRow.setBackground(roundedBox(pal.inset, 12));

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(current));
        input.setSelection(input.getText().length());
        input.setTextColor(pal.ink);
        input.setHintTextColor(pal.muted);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        input.setTypeface(Typeface.DEFAULT_BOLD);
        input.setFontFeatureSettings("tnum");
        input.setBackground(null);
        input.setPadding(0, dp(10), dp(8), dp(10));
        inputRow.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView unit = new TextView(this);
        unit.setText("次");
        unit.setTextColor(pal.muted);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        unit.setTypeface(Typeface.DEFAULT_BOLD);
        inputRow.addView(unit);

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = dp(10);
        int[] vals = {10, 20, 30, 50, 100};
        final TextView[] chips = new TextView[vals.length];
        for (int i = 0; i < vals.length; i++) {
            final int val = vals[i];
            TextView c = new TextView(this);
            c.setText(String.valueOf(val));
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            c.setTypeface(Typeface.DEFAULT_BOLD);
            c.setFontFeatureSettings("tnum");
            c.setGravity(Gravity.CENTER);
            boolean sel = (val == current);
            c.setTextColor(sel ? Color.WHITE : pal.accent);
            c.setBackground(roundedBox(sel ? pal.blue : pal.tint, 10));
            c.setOnClickListener(v -> {
                input.setText(String.valueOf(val));
                input.setSelection(input.getText().length());
                for (int j = 0; j < chips.length; j++) {
                    boolean active = (vals[j] == val);
                    chips[j].setTextColor(active ? Color.WHITE : pal.accent);
                    chips[j].setBackground(roundedBox(active ? pal.blue : pal.tint, 10));
                }
            });
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            if (i > 0) cLp.leftMargin = dp(6);
            presets.addView(c, cLp);
            chips[i] = c;
        }
        wrap.addView(presets, prLp);
        wrap.addView(inputRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        OnePpsDialog.of(this, pal)
                .title("存档上限")
                .subtitle("1–200 次，超出自动淘汰最早记录")
                .customView(wrap)
                .negative("取消", null)
                .positive("保存", () -> {
                    int parsed = parseIntOr(input.getText().toString().trim(), current);
                    int clamped = Math.max(ChargeArchiveStore.MIN_MAX_ARCHIVES,
                            Math.min(ChargeArchiveStore.MAX_MAX_ARCHIVES, parsed));
                    store.setMaxArchives(clamped);
                    showToast("上限已设为 " + clamped + " 次");
                })
                .show();
    }

    private void confirmClearAllArchives() {
        final boolean targetCharging = archiveTabCharging;
        int cnt = store.getArchives(targetCharging).size();
        String kind = targetCharging ? "充电" : "耗电";
        OnePpsDialog.of(this, pal)
                .title("清空" + kind + "存档")
                .message("删除全部 " + cnt + " 条历史" + kind + "记录，不影响当前周期。")
                .negative("取消", null)
                .positive("清空", OnePpsDialog.TONE_DANGER, () -> {
                    selectedArchiveId = targetCharging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
                    store.clearArchivesByType(targetCharging);
                    showToast("已清空" + kind + "存档");
                })
                .show();
    }

    private void showToast(String msg) {
        if (activeToast != null) activeToast.cancel();
        activeToast = Toast.makeText(this, msg, Toast.LENGTH_SHORT);
        activeToast.show();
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

    private static long computeActiveElapsedMs(List<ChargeArchiveStore.Sample> pts, int upToIndex, boolean chargingCycle) {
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
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return Double.NaN; }
    }

    private static int parseIntOr(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    private static double parseCellVolt(String raw) {
        double v = parseDoubleOrNaN(raw);
        if (Double.isNaN(v)) return Double.NaN;
        double volts = v >= 1e6 ? v / 1e6 : (v >= 1000 ? v / 1e3 : v);
        return (volts >= 2.0 && volts <= 5.0) ? volts : Double.NaN;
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

    // ---- Luminous Live Data Stream Canvas (static nested class for D8 compatibility) ----

    private static final class FlatScopeCanvas extends View {
        private final ChargeHistoryActivity owner;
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

        FlatScopeCanvas(Context ctx, ChargeHistoryActivity owner, ThemePalette pal) {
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

        void setLiveMode(boolean live) {
            liveMode = live;
        }

        void setStreamPhase(float p) {
            streamPhase = p;
            if (liveMode && !viewSamples.isEmpty()) {
                invalidate();
            }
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

            // Bottom elapsed timeline ticks (active charge time for charging; full cycle span for discharging)
            float ty = h - d * 3f;
            long totalMs = computeActiveElapsedMs(viewSamples, n - 1, chargingCycle);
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

            // Soft outer neon glow + crisp core trace
            glowPaint.setColor(withAlpha(col, 76));
            linePaint.setColor(col);
            canvas.drawPath(mainPath, glowPaint);
            canvas.drawPath(mainPath, linePaint);

            // Subtle flowing energy sheen gliding smoothly across the live waveform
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

            // Animated breathing live head beacon at the rightmost sample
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

    // ---- Flat Borderless Temperature / Time Curve Canvas (static nested class for D8 compatibility) ----

    private static final class TempScopeCanvas extends View {
        private final ChargeHistoryActivity owner;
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
        private boolean chargingCycle = true;
        private double tMin = 20, tMax = 50;
        private int scrubIdx = -1;
        private float lastPlotL, lastPlotR;
        private float downX, downY;
        private boolean scrubbing = false;

        TempScopeCanvas(Context ctx, ChargeHistoryActivity owner, ThemePalette pal) {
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
            this.chargingCycle = chargingCycle;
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
            long totalMs = computeActiveElapsedMs(samples, n - 1, chargingCycle);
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

    // ---- Crisp OnePPS Pill Switch (static nested class for D8 compatibility) ----

    private static final class KeepAliveSwitchView extends View {
        private final ThemePalette pal;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean checked = false;

        KeepAliveSwitchView(Context ctx, ThemePalette pal) {
            super(ctx);
            this.pal = pal;
            trackPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setColor(Color.WHITE);
        }

        void setChecked(boolean c) {
            if (checked != c) {
                checked = c;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            trackPaint.setColor(checked ? pal.blue : pal.swOff);
            canvas.drawRoundRect(0f, 0f, w, h, r, r, trackPaint);
            float pad = h * 0.12f;
            float thumbR = (h - pad * 2f) / 2f;
            float cx = checked ? (w - pad - thumbR) : (pad + thumbR);
            canvas.drawCircle(cx, r, thumbR, thumbPaint);
        }
    }
}
