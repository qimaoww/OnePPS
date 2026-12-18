package io.github.qimaoww.onepps;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public class MainActivity extends Activity {
    private static final int SLIDER_MIN_W = 18;
    private static final int SLIDER_MAX_W = 55;
    private static final long POLL_INTERVAL_MS = 2500L;

    private ThemePalette pal;
    private ExecutorService executor;
    private Handler mainHandler;

    // Header
    private LinearLayout linkModePill;
    private View linkModeDot;
    private TextView linkModeText;
    private TextView refreshBtn;

    // Floating overlay toast pill (zero layout shift)
    private TextView floatingToast;
    private final Runnable hideToastTask = () -> {
        if (floatingToast != null) {
            floatingToast.animate().alpha(0f).setDuration(180).withEndAction(() -> {
                if (floatingToast != null) floatingToast.setVisibility(View.GONE);
            }).start();
        }
    };

    // Hero status banner
    private LinearLayout heroBadgeBox;
    private View heroBadgeDot;
    private TextView heroMainStatus;
    private TextView heroSubStatus;
    private TextView heroPillCooldown;
    private TextView heroPillLed;
    private TextView heroPillExtra;

    // Power card
    private LinearLayout protoChip;
    private View protoDot;
    private TextView protoText;
    private TextView powerVal;
    private TextView powerVi;
    private ProgressBar powerBar;
    private TextView battSoc;
    private TextView battTemp;
    private TextView battVoltLabel;
    private TextView battVolt;
    private TextView battCurr;

    // Module & Driver card
    private TextView modCardTitle;
    private TextView modKoState;
    private TextView modLblChannel;
    private TextView modValChannel;
    private TextView modLblFw;
    private TextView modValFw;
    private TextView modValStrategy;
    private TextView modValFuse;

    // Adaptive Control Card
    private TextView ctlCardTitle;
    private TextView ctlHelpBtn;
    private TextView ctlRightBadge;
    private TextView ctlIncompatNote;
    private String currentPowerMode = "discrete";

    // Dedicated UFCS Card
    private LinearLayout ufcsCard;
    private TextView ufcsStatusBadge;

    // Discrete PPS profile controls (PJX110: 0 / 33W / 55W)
    private LinearLayout discreteGroup;
    private LinearLayout discBtn0;
    private TextView discBtn0Title;
    private TextView discBtn0Sub;
    private LinearLayout discBtn33;
    private TextView discBtn33Title;
    private TextView discBtn33Sub;
    private LinearLayout discBtn55;
    private TextView discBtn55Title;
    private TextView discBtn55Sub;

    // 3-tier Boost controls (PJX110: 0 / 1 / 2)
    private LinearLayout boost3Group;
    private TextView boost3Hint;
    private TextView boost3Btn0;
    private TextView boost3Btn1;
    private TextView boost3Btn2;

    // Slider PPS controls (OPD2407: 18..55W)
    private LinearLayout sliderGroup;
    private TextView seg33;
    private TextView seg45;
    private TextView seg55;
    private SeekBar wattSeek;
    private TextView applyBtn;
    private TextView disableBtn;

    // Common toggle rows
    private View ctlDivider;
    private ToggleRow boost2Row;
    private ToggleRow ppsFirstRow;
    private ToggleRow ufcsRow;
    private ToggleRow ufcsBootRow;
    private ToggleRow autoBootRow;
    private TextView clearFuseBtn;

    // Log card
    private TextView copyBtn;
    private TextView logOutput;
    private ScrollView logScroll;

    private boolean busy = false;
    private boolean userTouchedWatt = false;
    private boolean isResumed = false;
    private boolean firstResumeHandled = false;
    private int selectedWatt = 55;
    private final AtomicLong stateSeq = new AtomicLong(0);

    private Map<String, String> lastStatus = null;
    private boolean lastViaDaemon = false;
    private String lastLogs = "--";

    private final Runnable pollTask = () -> {
        if (isResumed && !busy) {
            fetchStatus(true);
        }
        schedulePoll();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        executor = Executors.newSingleThreadExecutor();
        mainHandler = new Handler(Looper.getMainLooper());
        rebuildUi();
        fetchStatus(false);
        fetchLogs();
    }

    @Override
    protected void onResume() {
        super.onResume();
        isResumed = true;
        if (firstResumeHandled) {
            fetchStatus(false);
            fetchLogs();
        } else {
            firstResumeHandled = true;
        }
        schedulePoll();
    }

    @Override
    protected void onPause() {
        super.onPause();
        isResumed = false;
        mainHandler.removeCallbacks(pollTask);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildUi();
        if (lastStatus != null) {
            renderStatus(lastStatus, lastViaDaemon);
        }
        if (logOutput != null) {
            logOutput.setText(lastLogs);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacks(pollTask);
        mainHandler.removeCallbacks(hideToastTask);
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private void schedulePoll() {
        mainHandler.removeCallbacks(pollTask);
        if (isResumed) {
            mainHandler.postDelayed(pollTask, POLL_INTERVAL_MS);
        }
    }

    private boolean isNightMode() {
        int flags = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return flags == Configuration.UI_MODE_NIGHT_YES;
    }

    private boolean isWideLayout() {
        return getResources().getConfiguration().screenWidthDp >= 700;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private GradientDrawable roundedBox(int fill, int stroke, float radiusDp, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            d.setStroke(Math.max(1, dp(strokeDp)), stroke);
        }
        return d;
    }

    private GradientDrawable circleDot(int color, int sizeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        d.setSize(dp(sizeDp), dp(sizeDp));
        return d;
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarTheme() {
        Window w = getWindow();
        w.setStatusBarColor(pal.bg);
        w.setNavigationBarColor(pal.bg);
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
        boolean wide = isWideLayout();

        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(pal.bg);
        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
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

        ScrollView outerScroll = new ScrollView(this);
        outerScroll.setFillViewport(true);
        outerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        outerScroll.setVerticalScrollBarEnabled(false);

        FrameLayout centerHolder = new FrameLayout(this);

        LinearLayout contentWrap = new LinearLayout(this);
        contentWrap.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(wide ? 30 : 16);
        int vPadTop = dp(wide ? 18 : 12);
        int vPadBot = dp(wide ? 28 : 24);
        contentWrap.setPadding(hPad, vPadTop, hPad, vPadBot);

        int maxW = dp(1120);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(
                Math.min(screenW, maxW), ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        centerHolder.addView(contentWrap, wrapLp);

        outerScroll.addView(centerHolder, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootFrame.addView(outerScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Header
        contentWrap.addView(buildHeader(wide));

        // 2. Hero Status Banner
        LinearLayout heroBanner = buildHeroBanner(wide);
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroLp.bottomMargin = dp(14);
        contentWrap.addView(heroBanner, heroLp);

        // 3. Adaptive Content Layout
        // Wide (Tablet): Left = Power + Module, Right = Control + Logs
        // Phone: Power -> Control -> Module -> Logs (matches OpenPencil design)
        if (wide) {
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(buildPowerCard());
            LinearLayout modCard = buildModuleCard();
            LinearLayout.LayoutParams modLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            modLp.topMargin = dp(16);
            leftCol.addView(modCard, modLp);

            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.addView(buildControlCard());
            LinearLayout uCard = buildUfcsCard();
            LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            uLp.topMargin = dp(16);
            rightCol.addView(uCard, uLp);
            LinearLayout logCard = buildLogCard(true);
            LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            logLp.topMargin = dp(16);
            rightCol.addView(logCard, logLp);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 49f);
            leftLp.rightMargin = dp(9);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 51f);
            rightLp.leftMargin = dp(9);
            grid.addView(leftCol, leftLp);
            grid.addView(rightCol, rightLp);

            contentWrap.addView(grid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            addPhoneCard(contentWrap, buildPowerCard(), 14);
            addPhoneCard(contentWrap, buildControlCard(), 14);
            addPhoneCard(contentWrap, buildUfcsCard(), 14);
            addPhoneCard(contentWrap, buildModuleCard(), 14);
            addPhoneCard(contentWrap, buildLogCard(false), 0);
        }

        // Floating overlay toast pill
        floatingToast = new TextView(this);
        floatingToast.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        floatingToast.setTypeface(Typeface.DEFAULT_BOLD);
        floatingToast.setPadding(dp(20), dp(11), dp(20), dp(11));
        floatingToast.setElevation(dp(8));
        floatingToast.setVisibility(View.GONE);
        floatingToast.setAlpha(0f);
        FrameLayout.LayoutParams toastLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        toastLp.bottomMargin = dp(26);
        toastLp.leftMargin = dp(24);
        toastLp.rightMargin = dp(24);
        rootFrame.addView(floatingToast, toastLp);

        setContentView(rootFrame);
        applySystemBarTheme();
        syncSliderUi(selectedWatt);
    }

    private void addPhoneCard(LinearLayout parent, View card, int bottomMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottomMarginDp);
        parent.addView(card, lp);
    }

    private View buildHeader(boolean wide) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        lp.bottomMargin = dp(14);
        row.setLayoutParams(lp);

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);

        LogoMarkView mark = new LogoMarkView(this, pal.accent);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(dp(31), dp(31));
        mLp.rightMargin = dp(10);
        brand.addView(mark, mLp);

        TextView title = new TextView(this);
        title.setText("OnePPS");
        title.setTextColor(pal.text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        brand.addView(title);

        row.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        linkModePill = buildPill("--", wide ? 13.5f : 12.5f);
        linkModeDot = linkModePill.getChildAt(0);
        linkModeText = (TextView) linkModePill.getChildAt(1);
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        pillLp.rightMargin = dp(8);
        row.addView(linkModePill, pillLp);

        refreshBtn = new TextView(this);
        refreshBtn.setText("刷新");
        refreshBtn.setTextColor(pal.textSec);
        refreshBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        refreshBtn.setTypeface(Typeface.DEFAULT_BOLD);
        refreshBtn.setGravity(Gravity.CENTER);
        refreshBtn.setPadding(dp(14), 0, dp(14), 0);
        refreshBtn.setBackground(roundedBox(pal.surface, pal.border, 10, 1));
        refreshBtn.setOnClickListener(v -> {
            fetchStatus(false);
            fetchLogs();
        });
        row.addView(refreshBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

        return row;
    }

    private LinearLayout buildHeroBanner(boolean wide) {
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        banner.setGravity(wide ? Gravity.CENTER_VERTICAL : Gravity.START);
        banner.setPadding(dp(18), dp(16), dp(18), dp(16));
        banner.setBackground(roundedBox(pal.surface, pal.border, 20, 1));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);

        heroBadgeBox = new LinearLayout(this);
        heroBadgeBox.setGravity(Gravity.CENTER);
        heroBadgeBox.setBackground(roundedBox(pal.well, pal.borderWell, 14, 1));
        heroBadgeDot = new View(this);
        heroBadgeDot.setBackground(circleDot(pal.textMuted, 13));
        heroBadgeBox.addView(heroBadgeDot, new LinearLayout.LayoutParams(dp(13), dp(13)));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        bLp.rightMargin = dp(13);
        left.addView(heroBadgeBox, bLp);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);

        heroMainStatus = new TextView(this);
        heroMainStatus.setText("正在读取状态...");
        heroMainStatus.setTextColor(pal.text);
        heroMainStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 20 : 18.5f);
        heroMainStatus.setTypeface(Typeface.DEFAULT_BOLD);
        titles.addView(heroMainStatus);

        heroSubStatus = new TextView(this);
        heroSubStatus.setText("OnePPS · 动态模式");
        heroSubStatus.setTextColor(pal.textMuted);
        heroSubStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(3);
        titles.addView(heroSubStatus, subLp);

        left.addView(titles, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (wide) {
            banner.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            banner.addView(left, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setGravity(Gravity.CENTER_VERTICAL);

        heroPillCooldown = buildHeroTag("原厂温控", true);
        LinearLayout.LayoutParams p1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        p1Lp.rightMargin = dp(8);
        pills.addView(heroPillCooldown, p1Lp);

        heroPillLed = buildHeroTag("亮屏策略", false);
        LinearLayout.LayoutParams p2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        p2Lp.rightMargin = dp(8);
        pills.addView(heroPillLed, p2Lp);

        heroPillExtra = buildHeroTag("--", true);
        heroPillExtra.setVisibility(View.GONE);
        pills.addView(heroPillExtra, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));

        LinearLayout.LayoutParams pillsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!wide) pillsLp.topMargin = dp(12);
        banner.addView(pills, pillsLp);

        return banner;
    }

    private TextView buildHeroTag(String text, boolean mono) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(pal.textSec);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(mono ? Typeface.MONOSPACE : Typeface.DEFAULT, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(11), 0, dp(11), 0);
        tv.setBackground(roundedBox(pal.well, pal.borderWell, 999, 1));
        return tv;
    }

    private LinearLayout buildPill(String initialText, float spSize) {
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(11), 0, dp(11), 0);
        pill.setBackground(roundedBox(pal.well, pal.border, 999, 1));

        View dot = new View(this);
        dot.setBackground(circleDot(pal.textMuted, 7));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.rightMargin = dp(6);
        pill.addView(dot, dotLp);

        TextView tv = new TextView(this);
        tv.setText(initialText);
        tv.setTextColor(pal.textSec);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        pill.addView(tv);
        return pill;
    }

    private void stylePill(LinearLayout pill, View dot, TextView tv, int textColor, int bg, int border) {
        pill.setBackground(roundedBox(bg, border, 999, 1));
        dot.setBackground(circleDot(textColor, 7));
        tv.setTextColor(textColor);
    }

    private LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(roundedBox(pal.surface, pal.border, 20, 1));
        return card;
    }

    private TextView buildCardTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(pal.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private LinearLayout buildPowerCard() {
        LinearLayout card = buildCard();

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(buildCardTitle("实时功率"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        protoChip = buildPill("未接入充电器", 12.5f);
        protoDot = protoChip.getChildAt(0);
        protoText = (TextView) protoChip.getChildAt(1);
        top.addView(protoChip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));
        card.addView(top);

        LinearLayout pLine = new LinearLayout(this);
        pLine.setOrientation(LinearLayout.HORIZONTAL);
        pLine.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams pLineLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLineLp.topMargin = dp(12);
        pLine.setLayoutParams(pLineLp);

        LinearLayout pBig = new LinearLayout(this);
        pBig.setOrientation(LinearLayout.HORIZONTAL);
        pBig.setGravity(Gravity.BOTTOM);

        powerVal = new TextView(this);
        powerVal.setText("--");
        powerVal.setTextColor(pal.text);
        powerVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        powerVal.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        powerVal.setIncludeFontPadding(false);
        pBig.addView(powerVal);

        TextView unit = new TextView(this);
        unit.setText(" W");
        unit.setTextColor(pal.textMuted);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        unit.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        unit.setPadding(0, 0, 0, dp(4));
        pBig.addView(unit);

        pLine.addView(pBig, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        powerVi = new TextView(this);
        powerVi.setText("-- V · -- A");
        powerVi.setTextColor(pal.ok);
        powerVi.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        powerVi.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        powerVi.setPadding(0, 0, 0, dp(5));
        pLine.addView(powerVi);
        card.addView(pLine);

        powerBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        powerBar.setMax(550);
        powerBar.setProgress(0);
        GradientDrawable barTrack = roundedBox(pal.barBg, 0, 999, 0);
        GradientDrawable barFill = roundedBox(pal.accent, 0, 999, 0);
        ClipDrawable clip = new ClipDrawable(barFill, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{barTrack, clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        powerBar.setProgressDrawable(layers);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        barLp.topMargin = dp(12);
        barLp.bottomMargin = dp(14);
        card.addView(powerBar, barLp);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        battSoc = addWellPair(row1, "电池电量", pal.text, 17.5f, true, true).value;
        battTemp = addWellPair(row1, "电池温度", pal.turbo, 17.5f, true, false).value;
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1Lp.bottomMargin = dp(10);
        card.addView(row1, r1Lp);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        WellPair vPair = addWellPair(row2, "电池电压", pal.text, 15.5f, true, true);
        battVoltLabel = vPair.label;
        battVolt = vPair.value;
        battVolt.setSingleLine(true);
        battCurr = addWellPair(row2, "实时电流", pal.ok, 17.5f, true, false).value;
        battCurr.setSingleLine(true);
        card.addView(row2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return card;
    }

    private TextView buildHelpBtn(Runnable onClick) {
        TextView btn = new TextView(this);
        btn.setText("?");
        btn.setTextColor(pal.textMuted);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(roundedBox(pal.well, pal.border, 999, 1));
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }

    private void showHelpDialog(String title, String message) {
        int themeRes = pal.dark
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
        new AlertDialog.Builder(this, themeRes)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void showDynamicHelp() {
        if ("slider".equals(currentPowerMode)) {
            showHelpDialog("动态模式",
                    "动态模式在内存中动态调节 PPS 功率上限（18–55W），不写任何分区，重启即还原原厂状态。\n\n"
                    + "「充电加速」开启 COOL_DOWN = 0 与亮屏不降流，完整保留原厂电压上限与高温保护。\n\n"
                    + "开启「开机自动应用」自带开机熔断保护：若上次加载异常未完成，下次开机自动熔断跳过。");
        } else {
            showHelpDialog("动态模式与充电加速",
                    "动态模式在内存中启用 PPS，不写任何分区，支持 原厂 / 33W / 55W 免重启热切（需拔线空闲切换），重启即还原原厂状态。\n\n"
                    + "「充电加速」提供三档热切（均保留 44°C+ 高温、接口过温、过流与 4.585V 硬件满充兜底）：\n"
                    + "• 关闭：原厂第三方曲线（4.46V/4.47V）与原厂温控；\n"
                    + "• 均衡加速：解除亮屏 COOL_DOWN 与 LED_ON 降流，启用冰川电池 12 阶平滑曲线（4.565V/4.560V），保留 FCL 保护与 41°C 原厂温控；\n"
                    + "• 极速：进一步拦截 FCL 提前限流，采用 4.570V/4.565V 满血退出曲线并将 41–43°C 档位调至 4.5A/4A/3A。\n\n"
                    + "开启「开机自动应用」自带开机熔断保护：若上次加载异常未完成，下次开机自动熔断跳过。");
        }
    }

    private void showUfcsHelp() {
        showHelpDialog("UFCS 协议",
                "关闭 UFCS 立即生效，不写分区。关闭后不一定切换到 PPS，充电速度可能降低。\n\n"
                + "开启「重启后保持关闭」，下次开机自动关闭 UFCS。关掉主开关可恢复系统默认。");
    }

    private LinearLayout buildControlCard() {
        LinearLayout card = buildCard();

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setOrientation(LinearLayout.HORIZONTAL);
        titleWrap.setGravity(Gravity.CENTER_VERTICAL);
        ctlCardTitle = buildCardTitle("动态模式");
        titleWrap.addView(ctlCardTitle);

        ctlHelpBtn = buildHelpBtn(this::showDynamicHelp);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        hLp.leftMargin = dp(7);
        titleWrap.addView(ctlHelpBtn, hLp);

        top.addView(titleWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ctlRightBadge = new TextView(this);
        ctlRightBadge.setText("就绪");
        ctlRightBadge.setTextColor(pal.textSec);
        ctlRightBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        ctlRightBadge.setTypeface(Typeface.DEFAULT_BOLD);
        ctlRightBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        ctlRightBadge.setBackground(roundedBox(pal.well, pal.borderWell, 999, 1));
        top.addView(ctlRightBadge);
        card.addView(top);

        // Incompatibility / Generic Monitor info note
        ctlIncompatNote = new TextView(this);
        ctlIncompatNote.setTextColor(pal.warn);
        ctlIncompatNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        ctlIncompatNote.setPadding(dp(12), dp(10), dp(12), dp(10));
        ctlIncompatNote.setBackground(roundedBox(pal.warnSoft, pal.warnBorder, 12, 1));
        ctlIncompatNote.setVisibility(View.GONE);
        LinearLayout.LayoutParams incLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        incLp.topMargin = dp(12);
        card.addView(ctlIncompatNote, incLp);

        // ---- Mode A: Discrete PPS Profiles (PJX110: 0 / 33W / 55W) ----
        discreteGroup = new LinearLayout(this);
        discreteGroup.setOrientation(LinearLayout.VERTICAL);
        discreteGroup.setVisibility(View.GONE);
        LinearLayout.LayoutParams dgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dgLp.topMargin = dp(14);
        card.addView(discreteGroup, dgLp);

        LinearLayout profRow = new LinearLayout(this);
        profRow.setOrientation(LinearLayout.HORIZONTAL);
        DiscreteBtn b0 = buildDiscreteBtn("原厂", "", 0, 0, dp(4));
        discBtn0 = b0.box; discBtn0Title = b0.title; discBtn0Sub = b0.sub;
        DiscreteBtn b33 = buildDiscreteBtn("33W", "11V / 3A", 33, dp(4), dp(4));
        discBtn33 = b33.box; discBtn33Title = b33.title; discBtn33Sub = b33.sub;
        DiscreteBtn b55 = buildDiscreteBtn("55W", "11V / 5A", 55, dp(4), 0);
        discBtn55 = b55.box; discBtn55Title = b55.title; discBtn55Sub = b55.sub;
        profRow.addView(discBtn0);
        profRow.addView(discBtn33);
        profRow.addView(discBtn55);
        discreteGroup.addView(profRow);

        // 3-tier Charging Boost (PJX110: 关闭 / 均衡加速 / 极速)
        boost3Group = new LinearLayout(this);
        boost3Group.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b3Lp.topMargin = dp(14);
        discreteGroup.addView(boost3Group, b3Lp);

        LinearLayout b3Hdr = new LinearLayout(this);
        b3Hdr.setOrientation(LinearLayout.HORIZONTAL);
        b3Hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView b3Title = new TextView(this);
        b3Title.setText("充电加速");
        b3Title.setTextColor(pal.text);
        b3Title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b3Title.setTypeface(Typeface.DEFAULT_BOLD);
        b3Hdr.addView(b3Title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boost3Hint = new TextView(this);
        boost3Hint.setText("关闭");
        boost3Hint.setTextColor(pal.textMuted);
        boost3Hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        boost3Hint.setTypeface(Typeface.DEFAULT_BOLD);
        b3Hdr.addView(boost3Hint);
        boost3Group.addView(b3Hdr);

        LinearLayout b3Row = new LinearLayout(this);
        b3Row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams b3RowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b3RowLp.topMargin = dp(8);
        boost3Btn0 = buildBoost3Btn("关闭", 0, 0, dp(4));
        boost3Btn1 = buildBoost3Btn("均衡加速", 1, dp(4), dp(4));
        boost3Btn2 = buildBoost3Btn("极速", 2, dp(4), 0);
        b3Row.addView(boost3Btn0);
        b3Row.addView(boost3Btn1);
        b3Row.addView(boost3Btn2);
        boost3Group.addView(b3Row, b3RowLp);

        // ---- Mode B: Slider PPS Cap (OPD2407: 18..55W) ----
        sliderGroup = new LinearLayout(this);
        sliderGroup.setOrientation(LinearLayout.VERTICAL);
        sliderGroup.setVisibility(View.GONE);
        LinearLayout.LayoutParams sgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sgLp.topMargin = dp(14);
        card.addView(sliderGroup, sgLp);

        LinearLayout segRow = new LinearLayout(this);
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        seg33 = buildSegBtn(33, 0, dp(4));
        seg45 = buildSegBtn(45, dp(4), dp(4));
        seg55 = buildSegBtn(55, dp(4), 0);
        segRow.addView(seg33);
        segRow.addView(seg45);
        segRow.addView(seg55);
        sliderGroup.addView(segRow);

        wattSeek = new SeekBar(this);
        wattSeek.setMax(SLIDER_MAX_W - SLIDER_MIN_W);
        wattSeek.setProgress(selectedWatt - SLIDER_MIN_W);
        wattSeek.setProgressTintList(ColorStateList.valueOf(pal.accent));
        wattSeek.setThumbTintList(ColorStateList.valueOf(pal.accent));
        wattSeek.setProgressBackgroundTintList(ColorStateList.valueOf(pal.barBg));
        wattSeek.setOnSeekBarChangeListener(new WattSeekListener(this));
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        seekLp.topMargin = dp(12);
        seekLp.bottomMargin = dp(12);
        sliderGroup.addView(wattSeek, seekLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        applyBtn = new TextView(this);
        applyBtn.setText("应用设置");
        applyBtn.setTextColor(Color.WHITE);
        applyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        applyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setBackground(roundedBox(pal.accent, pal.accent, 12, 1));
        applyBtn.setOnClickListener(v -> runMutation("apply", String.valueOf(selectedWatt), "", "已生效 " + selectedWatt + "W"));
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        applyLp.rightMargin = dp(10);
        btnRow.addView(applyBtn, applyLp);

        disableBtn = new TextView(this);
        disableBtn.setText("还原原厂");
        disableBtn.setTextColor(pal.textSec);
        disableBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        disableBtn.setTypeface(Typeface.DEFAULT_BOLD);
        disableBtn.setGravity(Gravity.CENTER);
        disableBtn.setPadding(dp(18), 0, dp(18), 0);
        disableBtn.setBackground(roundedBox(pal.btnBg, pal.border, 12, 1));
        disableBtn.setOnClickListener(v -> runMutation("disable", "", "", "已还原原厂"));
        btnRow.addView(disableBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        sliderGroup.addView(btnRow);

        // Divider
        ctlDivider = new View(this);
        ctlDivider.setBackgroundColor(pal.border);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(14);
        divLp.bottomMargin = dp(4);
        card.addView(ctlDivider, divLp);

        // Toggle rows (clean single-line switches; details live in ? help dialogs)
        boost2Row = addToggleRow(card, "充电加速", checked ->
                runMutation("set_boost", checked ? "1" : "0", "", checked ? "已开启充电加速" : "已关闭充电加速"));
        boost2Row.row.setVisibility(View.GONE);

        autoBootRow = addToggleRow(card, "开机自动应用", checked ->
                runMutation("set_autoboot", checked ? "1" : "0", "", checked ? "已开启开机自动应用" : "已关闭开机自动应用"));
        autoBootRow.row.setVisibility(View.GONE);

        ppsFirstRow = addToggleRow(card, "PPS 优先于 UFCS", checked ->
                runMutation("set_pps_first", checked ? "1" : "0", "", checked ? "已开启 PPS 优先" : "已恢复默认协议顺序"));
        ppsFirstRow.row.setVisibility(View.GONE);

        clearFuseBtn = new TextView(this);
        clearFuseBtn.setText("清除熔断标记");
        clearFuseBtn.setTextColor(pal.err);
        clearFuseBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        clearFuseBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearFuseBtn.setGravity(Gravity.CENTER);
        clearFuseBtn.setBackground(roundedBox(pal.errSoft, pal.errBorder, 12, 1));
        clearFuseBtn.setVisibility(View.GONE);
        clearFuseBtn.setOnClickListener(v -> runMutation("clear_fuse", "", "", "已清除开机熔断标记"));
        LinearLayout.LayoutParams cfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        cfLp.topMargin = dp(12);
        card.addView(clearFuseBtn, cfLp);

        return card;
    }

    private LinearLayout buildUfcsCard() {
        ufcsCard = buildCard();
        ufcsCard.setVisibility(View.GONE);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setOrientation(LinearLayout.HORIZONTAL);
        titleWrap.setGravity(Gravity.CENTER_VERTICAL);
        titleWrap.addView(buildCardTitle("UFCS 协议"));

        TextView helpBtn = buildHelpBtn(this::showUfcsHelp);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        hLp.leftMargin = dp(7);
        titleWrap.addView(helpBtn, hLp);

        top.addView(titleWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ufcsStatusBadge = new TextView(this);
        ufcsStatusBadge.setText("默认");
        ufcsStatusBadge.setTextColor(pal.textSec);
        ufcsStatusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        ufcsStatusBadge.setTypeface(Typeface.DEFAULT_BOLD);
        ufcsStatusBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        ufcsStatusBadge.setBackground(roundedBox(pal.well, pal.borderWell, 999, 1));
        top.addView(ufcsStatusBadge);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(4);
        ufcsCard.addView(top, topLp);

        ufcsRow = addToggleRow(ufcsCard, "关闭 UFCS", checked -> {
            boolean keepBoot = checked && ufcsBootRow != null && ufcsBootRow.toggle.isChecked();
            runMutation("set_ufcs", checked ? "1" : "0", keepBoot ? "1" : "0",
                    checked ? "已关闭 UFCS" : "已恢复系统默认 UFCS");
        });

        ufcsBootRow = addToggleRow(ufcsCard, "重启后保持关闭", checked ->
                runMutation("set_ufcs", "1", checked ? "1" : "0",
                        checked ? "已开启重启后保持关闭" : "已关闭重启保持"));
        ufcsBootRow.row.setVisibility(View.GONE);

        return ufcsCard;
    }

    private DiscreteBtn buildDiscreteBtn(String title, String sub, int watt, int leftM, int rightM) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        box.setBackground(roundedBox(pal.well, pal.border, 12, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        lp.leftMargin = leftM;
        lp.rightMargin = rightM;
        box.setLayoutParams(lp);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(pal.text);
        tvT.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvT.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvT.setGravity(Gravity.CENTER);
        box.addView(tvT, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvS = null;
        if (sub != null && !sub.isEmpty()) {
            tvS = new TextView(this);
            tvS.setText(sub);
            tvS.setTextColor(pal.textMuted);
            tvS.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tvS.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(2);
            box.addView(tvS, sLp);
        }

        box.setOnClickListener(v -> {
            if (busy) return;
            if (watt == 0) {
                runMutation("disable", "", "", "已切换原厂");
            } else {
                runMutation("apply", String.valueOf(watt), "", "已切换 " + watt + "W");
            }
        });
        return new DiscreteBtn(box, tvT, tvS);
    }

    private TextView buildBoost3Btn(String label, int level, int leftM, int rightM) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(pal.textSec);
        b.setBackground(roundedBox(pal.well, pal.border, 10, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        lp.leftMargin = leftM;
        lp.rightMargin = rightM;
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            if (busy) return;
            String msg = level == 2 ? "已切换极速加速" : (level == 1 ? "已切换均衡加速" : "已关闭充电加速");
            runMutation("set_boost", String.valueOf(level), "", msg);
        });
        return b;
    }

    private TextView buildSegBtn(int watt, int leftM, int rightM) {
        TextView b = new TextView(this);
        b.setText(watt + "W");
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.leftMargin = leftM;
        lp.rightMargin = rightM;
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            if (busy) return;
            userTouchedWatt = true;
            syncSliderUi(watt);
        });
        return b;
    }

    private ToggleRow addToggleRow(LinearLayout parent, String title, ToggleCallback cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(44));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        row.setLayoutParams(lp);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(pal.text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        NativeSwitch sw = new NativeSwitch(this, pal, dp(48), dp(28), dp(22), dp(3));
        View.OnClickListener toggleAction = v -> {
            if (busy || !sw.isEnabled()) return;
            boolean next = !sw.isChecked();
            sw.setChecked(next);
            cb.onToggle(next);
        };
        sw.setOnClickListener(toggleAction);
        row.setOnClickListener(toggleAction);
        row.addView(sw);

        parent.addView(row);
        return new ToggleRow(row, label, sw);
    }

    private LinearLayout buildModuleCard() {
        LinearLayout card = buildCard();

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        modCardTitle = buildCardTitle("模块与驱动状态");
        top.addView(modCardTitle,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        modKoState = new TextView(this);
        modKoState.setText("读取中...");
        modKoState.setTextColor(pal.textMuted);
        modKoState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        modKoState.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        top.addView(modKoState);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(12);
        card.addView(top, topLp);

        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        WellPair chPair = addWellPair(r1, "联动通道", pal.ok, 15.5f, false, true);
        modLblChannel = chPair.label;
        modValChannel = chPair.value;
        WellPair fwPair = addWellPair(r1, "适配固件", pal.text, 15.5f, true, false);
        modLblFw = fwPair.label;
        modValFw = fwPair.value;
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1Lp.bottomMargin = dp(10);
        card.addView(r1, r1Lp);

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        modValStrategy = addWellPair(r2, "当前策略", pal.ok, 15.5f, false, true).value;
        modValFuse = addWellPair(r2, "防砖熔断", pal.ok, 15.5f, false, false).value;
        card.addView(r2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return card;
    }

    private WellPair addWellPair(LinearLayout parent, String label, int valColor,
                                 float valSp, boolean mono, boolean isLeft) {
        LinearLayout well = new LinearLayout(this);
        well.setOrientation(LinearLayout.VERTICAL);
        well.setPadding(dp(13), dp(11), dp(13), dp(11));
        well.setBackground(roundedBox(pal.well, pal.borderWell, 12, 1));

        TextView k = new TextView(this);
        k.setText(label);
        k.setTextColor(pal.textMuted);
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        well.addView(k);

        TextView v = new TextView(this);
        v.setText("--");
        v.setTextColor(valColor);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, valSp);
        v.setTypeface(mono ? Typeface.MONOSPACE : Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = dp(3);
        well.addView(v, vLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (isLeft) lp.rightMargin = dp(5);
        else lp.leftMargin = dp(5);
        parent.addView(well, lp);
        return new WellPair(k, v);
    }

    private LinearLayout buildLogCard(boolean wide) {
        LinearLayout card = buildCard();
        card.setPadding(dp(18), dp(16), dp(18), dp(16));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(buildCardTitle("运行日志"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        copyBtn = new TextView(this);
        copyBtn.setText("复制");
        copyBtn.setTextColor(pal.accent);
        copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        copyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        copyBtn.setPadding(dp(8), dp(2), dp(2), dp(2));
        copyBtn.setOnClickListener(v -> copyLogs());
        top.addView(copyBtn);
        card.addView(top);

        logScroll = new ScrollView(this);
        logScroll.setBackground(roundedBox(pal.termBg, pal.borderWell, 12, 1));
        logScroll.setPadding(dp(12), dp(10), dp(12), dp(10));
        logScroll.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN || ev.getAction() == MotionEvent.ACTION_MOVE) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });

        logOutput = new TextView(this);
        logOutput.setText(lastLogs);
        logOutput.setTextColor(pal.termText);
        logOutput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        logOutput.setTypeface(Typeface.MONOSPACE);
        logOutput.setLineSpacing(dp(3), 1.0f);
        logOutput.setTextIsSelectable(true);
        logScroll.addView(logOutput, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, wide ? dp(164) : dp(156));
        scrollLp.topMargin = dp(10);
        card.addView(logScroll, scrollLp);
        return card;
    }

    private void syncSliderUi(int w) {
        selectedWatt = Math.max(SLIDER_MIN_W, Math.min(SLIDER_MAX_W, w));
        if (sliderGroup != null && sliderGroup.getVisibility() == View.VISIBLE && ctlRightBadge != null) {
            ctlRightBadge.setText(selectedWatt + " W");
            ctlRightBadge.setTextColor(pal.accent);
            ctlRightBadge.setBackground(roundedBox(pal.accentSoft, pal.accentBorder, 999, 1));
        }
        if (wattSeek != null && wattSeek.getProgress() != selectedWatt - SLIDER_MIN_W) {
            wattSeek.setProgress(selectedWatt - SLIDER_MIN_W);
        }
        styleSeg(seg33, selectedWatt == 33);
        styleSeg(seg45, selectedWatt == 45);
        styleSeg(seg55, selectedWatt == 55);
    }

    private void styleSeg(TextView seg, boolean active) {
        if (seg == null) return;
        if (active) {
            seg.setBackground(roundedBox(pal.accent, pal.accent, 12, 1));
            seg.setTextColor(Color.WHITE);
        } else {
            seg.setBackground(roundedBox(pal.well, pal.border, 12, 1));
            seg.setTextColor(pal.textSec);
        }
    }

    private void styleDiscrete(LinearLayout box, TextView title, TextView sub, boolean active, boolean clickable) {
        if (box == null) return;
        box.setEnabled(clickable);
        // Active selection always stays crisp full-opacity; only disabled unselected controls dim.
        box.setAlpha((active || clickable) ? 1.0f : 0.45f);
        if (active) {
            box.setBackground(roundedBox(pal.accent, pal.accent, 12, 1));
            title.setTextColor(Color.WHITE);
            if (sub != null) sub.setTextColor(Color.parseColor("#FFE4E6"));
        } else {
            box.setBackground(roundedBox(pal.well, pal.border, 12, 1));
            title.setTextColor(pal.text);
            if (sub != null) sub.setTextColor(pal.textMuted);
        }
    }

    private void styleBoost3(TextView btn, boolean active, boolean isTurbo, boolean clickable) {
        if (btn == null) return;
        btn.setEnabled(clickable);
        btn.setAlpha((active || clickable) ? 1.0f : 0.45f);
        if (active) {
            int col = isTurbo ? pal.turbo : pal.accent;
            btn.setBackground(roundedBox(col, col, 10, 1));
            btn.setTextColor(Color.WHITE);
        } else {
            btn.setBackground(roundedBox(pal.well, pal.border, 10, 1));
            btn.setTextColor(pal.textSec);
        }
    }

    private void showFloatingToast(String type, String msg) {
        if (floatingToast == null || msg == null || msg.isEmpty()) return;
        mainHandler.removeCallbacks(hideToastTask);
        int tc = pal.text, bg = pal.surface, bd = pal.border;
        if ("ok".equals(type)) { tc = pal.ok; bg = pal.okSoft; bd = pal.okBorder; }
        else if ("warn".equals(type)) { tc = pal.warn; bg = pal.warnSoft; bd = pal.warnBorder; }
        else if ("err".equals(type)) { tc = pal.err; bg = pal.errSoft; bd = pal.errBorder; }
        floatingToast.animate().cancel();
        floatingToast.setText(msg);
        floatingToast.setTextColor(tc);
        floatingToast.setBackground(roundedBox(bg, bd, 999, 1));
        floatingToast.setVisibility(View.VISIBLE);
        floatingToast.setAlpha(0f);
        floatingToast.animate().alpha(1f).setDuration(140).start();
        mainHandler.postDelayed(hideToastTask, 2300L);
    }

    private void setBusy(boolean v) {
        busy = v;
        float alpha = v ? 0.55f : 1.0f;
        if (applyBtn != null) { applyBtn.setEnabled(!v); applyBtn.setAlpha(alpha); }
        if (disableBtn != null) { disableBtn.setEnabled(!v); disableBtn.setAlpha(alpha); }
        if (wattSeek != null) wattSeek.setEnabled(!v);
        if (boost2Row != null) boost2Row.setEnabled(!v);
        if (ppsFirstRow != null) ppsFirstRow.setEnabled(!v);
        if (ufcsRow != null) ufcsRow.setEnabled(!v);
        if (ufcsBootRow != null) ufcsBootRow.setEnabled(!v);
        if (autoBootRow != null) autoBootRow.setEnabled(!v);
        if (clearFuseBtn != null) { clearFuseBtn.setEnabled(!v); clearFuseBtn.setAlpha(alpha); }
    }

    private void copyLogs() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("OnePPS", lastLogs));
            showFloatingToast("ok", "运行日志已复制");
        }
    }

    private static double parseDoubleOrNaN(String s) {
        if (s == null || s.isEmpty()) return Double.NaN;
        try { return Double.parseDouble(s); }
        catch (NumberFormatException e) { return Double.NaN; }
    }

    private static int parseIntOr(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }

    private static String formatProtocolLabel(Map<String, String> d, boolean charging) {
        int pps = parseIntOr(d.get("ppschg_ing"), 0);
        if (pps == 1 || pps == 2) return "PPS 快充";
        if (pps == 3 || pps == 4) return "UFCS 快充";
        int vooc = parseIntOr(d.get("vooc_active"), 0);
        int fast = parseIntOr(d.get("fast_charge"), 0);
        if (vooc == 1) return fast == 2 ? "SUPERVOOC" : "VOOC";
        if (fast == 2) return "SUPERVOOC";
        if (fast == 1) return "VOOC";
        if (fast == 3) return "PD 快充";
        if (fast == 4) return "QC 快充";
        String raw = d.get("usb_proto");
        if (raw == null || raw.isEmpty() || "Unknown".equalsIgnoreCase(raw)) {
            return charging ? "标准充电" : "未接入充电器";
        }
        String u = raw.toUpperCase(Locale.US);
        if ("PD_PPS".equals(u) || "PPS".equals(u)) return "PPS 快充";
        if ("UFCS".equals(u)) return "UFCS 快充";
        if (u.contains("SUPERVOOC") || "SVOOC".equals(u)) return "SUPERVOOC";
        if ("VOOC".equals(u)) return "VOOC";
        if ("PD".equals(u) || "PD_DRP".equals(u) || "USB_PD".equals(u)) return "PD 快充";
        if (u.startsWith("QC") || u.startsWith("HVDCP")) return "QC 快充";
        if ("DCP".equals(u)) return "DCP 充电";
        if ("SDP".equals(u) || "CDP".equals(u)) return "USB 充电";
        return raw;
    }

    private void renderStatus(Map<String, String> d, boolean viaDaemon) {
        String adapter = d.get("adapter");
        if (adapter == null || adapter.isEmpty()) adapter = "generic";
        String powerMode = d.get("cap_power_mode");
        if (powerMode == null) powerMode = "none";
        boolean capPps = "1".equals(d.get("cap_pps"));
        int capBoostMax = parseIntOr(d.get("cap_boost_max"), 0);
        boolean capPpsFirst = "1".equals(d.get("cap_pps_first"));
        boolean capUfcs = "1".equals(d.get("cap_ufcs"));
        boolean capDualCell = "1".equals(d.get("cap_dual_cell"));

        boolean loaded = "1".equals(d.get("loaded"));
        boolean koOk = "1".equals(d.get("ko_supported"));
        boolean dtboActive = "1".equals(d.get("dtbo_active"));
        boolean fuseTripped = "1".equals(d.get("fuse_tripped"));
        boolean autoStartOn = "1".equals(d.get("auto_start"));
        boolean ppsFirstOn = "1".equals(d.get("pps_first"));
        boolean ufcsDisabled = "1".equals(d.get("ufcs_disabled"));
        boolean ufcsBoot = "1".equals(d.get("ufcs_boot"));
        boolean ledFilterOk = "1".equals(d.get("led_filter_ok"));

        int activeW = parseIntOr(d.get("active_w"), 0);
        int configW = parseIntOr(d.get("config_w"), 0);
        int cfgBoost = parseIntOr(d.get("boost"), 0);
        int activeBoost = parseIntOr(d.get("active_boost"), 0);

        String runMode = d.get("run_mode");
        String modVer = d.get("mod_version");
        String verTag = (modVer != null && !modVer.isEmpty()) ? (" · " + modVer) : "";
        String model = d.get("model");
        if (model == null || model.isEmpty()) model = adapter.toUpperCase(Locale.US);
        String kver = d.get("kver");
        String shortKver = (kver != null && !kver.isEmpty()) ? kver.split("-")[0] : "--";
        String matchedFw = d.get("matched_firmware");
        String koName = d.get("ko_name");
        String incompatReason = d.get("incompat_reason");

        // 1. Header Link Mode Pill
        boolean isKsu = viaDaemon || "ksu_linked".equals(runMode);
        if (viaDaemon) {
            linkModeText.setText("KSU 免 Root" + verTag);
            stylePill(linkModePill, linkModeDot, linkModeText, pal.ok, pal.okSoft, pal.okBorder);
        } else if ("ksu_linked".equals(runMode)) {
            linkModeText.setText("KSU 联动" + verTag);
            stylePill(linkModePill, linkModeDot, linkModeText, pal.ok, pal.okSoft, pal.okBorder);
        } else {
            linkModeText.setText("独立 Root");
            stylePill(linkModePill, linkModeDot, linkModeText, pal.warn, pal.warnSoft, pal.warnBorder);
        }

        // 2. Hero Status Banner
        String fwPart = (matchedFw != null && !matchedFw.isEmpty()) ? matchedFw : shortKver;
        heroSubStatus.setText(model + " · " + fwPart);

        if (!capPps) {
            heroMainStatus.setText("通用充电监测模式");
            heroBadgeBox.setBackground(roundedBox(pal.well, pal.borderWell, 14, 1));
            heroBadgeDot.setBackground(circleDot(pal.ok, 13));
        } else if (dtboActive) {
            heroMainStatus.setText("DTBO 模式占用中");
            heroBadgeBox.setBackground(roundedBox(pal.warnSoft, pal.warnBorder, 14, 1));
            heroBadgeDot.setBackground(circleDot(pal.warn, 13));
        } else if (!koOk) {
            heroMainStatus.setText("当前固件/内核未匹配模块");
            heroBadgeBox.setBackground(roundedBox(pal.errSoft, pal.errBorder, 14, 1));
            heroBadgeDot.setBackground(circleDot(pal.err, 13));
        } else if (loaded && activeW > 0) {
            String boostTag = activeBoost == 2 ? " · 极速运行中"
                    : (activeBoost == 1 ? (capBoostMax >= 2 ? " · 均衡加速中" : " · 加速运行中") : " 运行中");
            heroMainStatus.setText("PPS " + activeW + "W" + boostTag);
            heroBadgeBox.setBackground(roundedBox(pal.okSoft, pal.okBorder, 14, 1));
            heroBadgeDot.setBackground(circleDot(pal.ok, 13));
        } else {
            heroMainStatus.setText(loaded ? "原厂模式（已热停用）" : "原厂模式（就绪）");
            heroBadgeBox.setBackground(roundedBox(pal.warnSoft, pal.warnBorder, 14, 1));
            heroBadgeDot.setBackground(circleDot(pal.warn, 13));
        }

        // Hero Pills: COOL_DOWN / LED / Full Vbat
        String cdVal = d.get("cooldown_val");
        String cdVoter = d.get("cooldown_voter");
        boolean cdValid = cdVal != null && !cdVal.isEmpty() && !cdVal.startsWith("-") && !"none".equalsIgnoreCase(cdVoter);
        boolean cdZero = "PPS_BOOST_VOTER".equals(cdVoter) || (activeBoost > 0 && cdValid && "0".equals(cdVal));
        if (cdZero) {
            heroPillCooldown.setText("COOL_DOWN = 0");
            heroPillCooldown.setTextColor(pal.ok);
            heroPillCooldown.setBackground(roundedBox(pal.okSoft, pal.okBorder, 999, 1));
        } else if (cdValid) {
            heroPillCooldown.setText("温控 " + cdVal);
            heroPillCooldown.setTextColor(pal.textSec);
            heroPillCooldown.setBackground(roundedBox(pal.well, pal.borderWell, 999, 1));
        } else {
            heroPillCooldown.setText("原厂温控");
            heroPillCooldown.setTextColor(pal.textMuted);
            heroPillCooldown.setBackground(roundedBox(pal.well, pal.borderWell, 999, 1));
        }

        if (loaded && activeBoost > 0 && ledFilterOk) {
            heroPillLed.setText("亮屏不降流");
            heroPillLed.setTextColor(pal.accent);
            heroPillLed.setBackground(roundedBox(pal.accentSoft, pal.accentBorder, 999, 1));
        } else {
            heroPillLed.setText("原厂亮屏");
            heroPillLed.setTextColor(pal.textMuted);
            heroPillLed.setBackground(roundedBox(pal.well, pal.borderWell, 999, 1));
        }

        String fullVbat = d.get("pps_full_vbat");
        int vbatMv = parseIntOr(fullVbat, 0);
        if (loaded && activeW > 0 && vbatMv > 3000) {
            heroPillExtra.setVisibility(View.VISIBLE);
            heroPillExtra.setText(String.format(Locale.US, "%.2fV", vbatMv / 1000.0));
            boolean isTurbo = activeBoost == 2;
            heroPillExtra.setTextColor(isTurbo ? pal.turbo : pal.ok);
            heroPillExtra.setBackground(roundedBox(isTurbo ? pal.turboSoft : pal.okSoft,
                    isTurbo ? pal.turboBorder : pal.okBorder, 999, 1));
        } else {
            heroPillExtra.setVisibility(View.GONE);
        }

        // 3. Adaptive Control Card
        currentPowerMode = powerMode;
        boolean canControlPps = capPps && koOk && !dtboActive;
        if ("discrete".equals(powerMode)) {
            ctlCardTitle.setText("动态模式");
            ctlHelpBtn.setVisibility(View.VISIBLE);
            int curP = loaded ? activeW : 0;
            int curB = curP > 0 ? activeBoost : 0;
            if (fuseTripped) {
                ctlRightBadge.setText("已熔断");
                ctlRightBadge.setTextColor(pal.err);
                ctlRightBadge.setBackground(roundedBox(pal.errSoft, pal.errBorder, 999, 1));
            } else if (curP > 0) {
                String stBadge = curP + "W" + (curB == 2 ? " · 极速" : (curB == 1 ? " · 均衡" : " 运行中"));
                ctlRightBadge.setText(stBadge);
                ctlRightBadge.setTextColor(curB == 2 ? pal.turbo : pal.ok);
                ctlRightBadge.setBackground(roundedBox(curB == 2 ? pal.turboSoft : pal.okSoft,
                        curB == 2 ? pal.turboBorder : pal.okBorder, 999, 1));
            } else {
                ctlRightBadge.setText(loaded ? "已热停用" : "就绪");
                ctlRightBadge.setTextColor(pal.textSec);
                ctlRightBadge.setBackground(roundedBox(pal.well, pal.borderWell, 999, 1));
            }
            discreteGroup.setVisibility(View.VISIBLE);
            sliderGroup.setVisibility(View.GONE);
            boost2Row.row.setVisibility(View.GONE);
            boost3Group.setVisibility(capBoostMax >= 2 ? View.VISIBLE : View.GONE);

            styleDiscrete(discBtn0, discBtn0Title, discBtn0Sub, curP == 0, canControlPps && !busy && curP != 0);
            styleDiscrete(discBtn33, discBtn33Title, discBtn33Sub, curP == 33, canControlPps && !busy && curP != 33);
            styleDiscrete(discBtn55, discBtn55Title, discBtn55Sub, curP == 55, canControlPps && !busy && curP != 55);

            boolean boostInteract = canControlPps && !busy && curP > 0;
            styleBoost3(boost3Btn0, curP > 0 && curB == 0, false, boostInteract && curB != 0);
            styleBoost3(boost3Btn1, curP > 0 && curB == 1, false, boostInteract && curB != 1);
            styleBoost3(boost3Btn2, curP > 0 && curB == 2, true, boostInteract && curB != 2);
            if (curB == 2) {
                boost3Hint.setText("极速");
                boost3Hint.setTextColor(pal.turbo);
            } else if (curB == 1) {
                boost3Hint.setText("均衡加速");
                boost3Hint.setTextColor(pal.accent);
            } else {
                boost3Hint.setText("关闭");
                boost3Hint.setTextColor(pal.textMuted);
            }
        } else if ("slider".equals(powerMode)) {
            ctlCardTitle.setText("动态模式");
            ctlHelpBtn.setVisibility(View.VISIBLE);
            discreteGroup.setVisibility(View.GONE);
            sliderGroup.setVisibility(View.VISIBLE);
            boost2Row.row.setVisibility(capBoostMax >= 1 ? View.VISIBLE : View.GONE);

            if (!userTouchedWatt && configW >= SLIDER_MIN_W && configW <= SLIDER_MAX_W) {
                syncSliderUi(configW);
            } else {
                syncSliderUi(selectedWatt);
            }
            if (!busy) {
                applyBtn.setEnabled(canControlPps);
                applyBtn.setAlpha(canControlPps ? 1.0f : 0.45f);
            }
            boost2Row.toggle.setChecked(cfgBoost >= 1);
            boost2Row.setEnabled(canControlPps && !busy);
        } else {
            ctlCardTitle.setText("动态模式");
            ctlHelpBtn.setVisibility(View.GONE);
            ctlRightBadge.setText("监测模式");
            ctlRightBadge.setTextColor(pal.textSec);
            ctlRightBadge.setBackground(roundedBox(pal.well, pal.borderWell, 999, 1));
            discreteGroup.setVisibility(View.GONE);
            sliderGroup.setVisibility(View.GONE);
            boost2Row.row.setVisibility(View.GONE);
        }

        if (incompatReason != null && !incompatReason.isEmpty() && (!capPps || !koOk || dtboActive)) {
            ctlIncompatNote.setText(incompatReason);
            ctlIncompatNote.setVisibility(View.VISIBLE);
        } else {
            ctlIncompatNote.setVisibility(View.GONE);
        }

        // Divider visibility
        ctlDivider.setVisibility((capPps || capPpsFirst) ? View.VISIBLE : View.GONE);

        // Auto-boot toggle & PPS First toggle
        autoBootRow.row.setVisibility(capPps ? View.VISIBLE : View.GONE);
        if (capPps) {
            autoBootRow.toggle.setChecked(autoStartOn);
            boolean bootAllow = canControlPps && !busy && (!"discrete".equals(powerMode) || (loaded && activeW > 0) || autoStartOn);
            autoBootRow.setEnabled(bootAllow);
        }

        ppsFirstRow.row.setVisibility(capPpsFirst ? View.VISIBLE : View.GONE);
        if (capPpsFirst) {
            ppsFirstRow.toggle.setChecked(ppsFirstOn);
            ppsFirstRow.setEnabled(canControlPps && !busy);
        }

        clearFuseBtn.setVisibility(fuseTripped ? View.VISIBLE : View.GONE);

        // Dedicated UFCS Card
        if (ufcsCard != null) {
            ufcsCard.setVisibility(capUfcs ? View.VISIBLE : View.GONE);
            if (capUfcs) {
                ufcsStatusBadge.setText(ufcsDisabled ? "已关闭" : "默认");
                ufcsStatusBadge.setTextColor(ufcsDisabled ? pal.accent : pal.textSec);
                ufcsStatusBadge.setBackground(roundedBox(
                        ufcsDisabled ? pal.accentSoft : pal.well,
                        ufcsDisabled ? pal.accentBorder : pal.borderWell, 999, 1));
                ufcsRow.toggle.setChecked(ufcsDisabled);
                ufcsRow.setEnabled(!busy);
                ufcsBootRow.row.setVisibility(ufcsDisabled ? View.VISIBLE : View.GONE);
                ufcsBootRow.toggle.setChecked(ufcsBoot);
                ufcsBootRow.setEnabled(ufcsDisabled && !busy);
            }
        }

        // 4. Module & Driver Card
        modCardTitle.setText(isKsu ? "KSU 模块与驱动状态" : "模块与驱动状态");
        modLblChannel.setText(isKsu ? "联动通道" : "运行模式");
        if (koName != null && !koName.isEmpty()) {
            modKoState.setText(koName + (loaded ? " · 已加载" : " · 未加载"));
            modKoState.setTextColor(loaded ? pal.ok : pal.warn);
        } else {
            modKoState.setText("无内置模块");
            modKoState.setTextColor(pal.textMuted);
        }
        if (viaDaemon) {
            modValChannel.setText("KSU 免 Root" + verTag);
            modValChannel.setTextColor(pal.ok);
        } else if ("ksu_linked".equals(runMode)) {
            modValChannel.setText("KSU 联动" + verTag);
            modValChannel.setTextColor(pal.ok);
        } else {
            modValChannel.setText("独立 Root");
            modValChannel.setTextColor(pal.warn);
        }

        modLblFw.setText("pjx110".equals(adapter) ? "适配固件" : "内核版本");
        modValFw.setText((matchedFw != null && !matchedFw.isEmpty()) ? matchedFw : shortKver);
        modValFw.setTextColor(koOk ? pal.text : pal.err);

        if (!capPps) {
            modValStrategy.setText("通用监测");
            modValStrategy.setTextColor(pal.textMuted);
        } else if (loaded && activeW > 0) {
            String st = activeW + "W" + (activeBoost == 2 ? " · 极速" : (activeBoost == 1 ? " · 加速" : ""));
            modValStrategy.setText(st);
            modValStrategy.setTextColor(activeBoost == 2 ? pal.turbo : pal.ok);
        } else {
            modValStrategy.setText("原厂策略");
            modValStrategy.setTextColor(pal.textMuted);
        }

        if (fuseTripped) {
            modValFuse.setText("已熔断停用");
            modValFuse.setTextColor(pal.err);
        } else {
            modValFuse.setText("正常待命");
            modValFuse.setTextColor(pal.ok);
        }

        // 5. Real-time Power & Dual-Cell / Single-Cell Telemetry
        double rUsbV = parseDoubleOrNaN(d.get("usb_v"));
        double rUsbI = parseDoubleOrNaN(d.get("usb_i"));
        double usbV = !Double.isNaN(rUsbV) ? (rUsbV > 100000 ? rUsbV / 1e6 : rUsbV / 1e3) : Double.NaN;
        double usbA = !Double.isNaN(rUsbI) ? (Math.abs(rUsbI) > 20000 ? Math.abs(rUsbI) / 1e6 : Math.abs(rUsbI) / 1e3) : Double.NaN;

        double rBattV = parseDoubleOrNaN(d.get("batt_v"));
        double battV = !Double.isNaN(rBattV) ? (rBattV > 20000 ? rBattV / 1e6 : rBattV / 1e3) : Double.NaN;
        double c1 = parseCellVolt(d.get("cell1_v"));
        double c2 = parseCellVolt(d.get("cell2_v"));
        boolean hasDualCell = capDualCell && !Double.isNaN(c1) && !Double.isNaN(c2);

        double rBattI = parseDoubleOrNaN(d.get("batt_i"));
        String battIUnit = d.get("batt_i_unit");
        double battMa;
        if (Double.isNaN(rBattI)) {
            battMa = Double.NaN;
        } else if ("mA".equalsIgnoreCase(battIUnit)) {
            battMa = rBattI;
        } else if ("uA".equalsIgnoreCase(battIUnit)) {
            battMa = rBattI / 1000.0;
        } else {
            battMa = Math.abs(rBattI) > 50000 ? rBattI / 1000.0 : rBattI;
        }

        String chgStatus = d.get("chg_status");
        boolean statusCharging = "Charging".equalsIgnoreCase(chgStatus);
        boolean charging = statusCharging || (!Double.isNaN(battMa) && battMa < -50) || (!Double.isNaN(usbV) && usbV > 4.0);

        double pW = Double.NaN;
        String viStr = "0.00 V · 0.00 A";
        if (hasDualCell && !Double.isNaN(battMa) && (charging || Math.abs(battMa) > 50)) {
            double packV = c1 + c2;
            double battA = Math.abs(battMa) / 1000.0;
            pW = packV * battA;
            if (!Double.isNaN(usbV) && !Double.isNaN(usbA) && usbA > 0.05) {
                viStr = String.format(Locale.US, "%.2f V · %.2f A", usbV, usbA);
            } else if (!Double.isNaN(usbV) && usbV > 4.0) {
                viStr = String.format(Locale.US, "%.2f V · %.2f A", usbV, pW / usbV);
            } else {
                viStr = String.format(Locale.US, "%.2f V · %.2f A", packV, battA);
            }
        } else if (!Double.isNaN(usbV) && !Double.isNaN(usbA) && usbA > 0.05) {
            pW = Math.abs(usbV * usbA);
            viStr = String.format(Locale.US, "%.2f V · %.2f A", usbV, usbA);
        } else if (!Double.isNaN(battV) && !Double.isNaN(battMa) && (statusCharging || battMa < -50)) {
            double battA = Math.abs(battMa) / 1000.0;
            pW = battV * battA;
            if (!Double.isNaN(usbV) && usbV > 4.0) {
                viStr = String.format(Locale.US, "%.2f V · %.2f A", usbV, pW / usbV);
            } else {
                viStr = String.format(Locale.US, "%.2f V · %.2f A", battV, battA);
            }
        } else if (!Double.isNaN(usbV) && usbV > 0.1) {
            pW = 0.0;
            viStr = String.format(Locale.US, "%.2f V · 0.00 A", usbV);
        }

        if (!Double.isNaN(pW)) {
            powerVal.setText(String.format(Locale.US, "%.1f", pW));
            powerVi.setText(viStr);
            int prog = (int) Math.max(0, Math.min(550, Math.round(pW * 10.0)));
            powerBar.setProgress(prog);
        } else {
            powerVal.setText("0.0");
            powerVi.setText("未充电");
            powerBar.setProgress(0);
        }

        int ppsIng = parseIntOr(d.get("ppschg_ing"), 0);
        boolean isPpsActive = ppsIng == 1 || ppsIng == 2;
        String protoLabel = formatProtocolLabel(d, charging);
        protoText.setText(protoLabel);
        if (isPpsActive) {
            stylePill(protoChip, protoDot, protoText, pal.accent, pal.accentSoft, pal.accentBorder);
        } else if (charging) {
            stylePill(protoChip, protoDot, protoText, pal.ok, pal.okSoft, pal.okBorder);
        } else {
            stylePill(protoChip, protoDot, protoText, pal.textMuted, pal.well, pal.borderWell);
        }

        String soc = d.get("soc");
        int socInt = parseIntOr(soc, -1);
        battSoc.setText((soc != null && !soc.isEmpty()) ? (soc + "%") : "--");
        double t10 = parseDoubleOrNaN(d.get("temp_x10"));
        double tempC = !Double.isNaN(t10) ? (t10 / 10.0) : Double.NaN;
        if (!Double.isNaN(tempC)) {
            String tempSuffix = "";
            if (charging) {
                if (tempC >= 43.0) {
                    tempSuffix = " · 高温限流";
                    battTemp.setTextColor(pal.err);
                } else if (capDualCell && socInt >= 70 && tempC < 36.0) {
                    tempSuffix = " · 后段偏冷";
                    battTemp.setTextColor(pal.warn);
                } else {
                    battTemp.setTextColor(pal.turbo);
                }
            } else {
                battTemp.setTextColor(pal.turbo);
            }
            battTemp.setText(String.format(Locale.US, "%.1f °C%s", tempC, tempSuffix));
        } else {
            battTemp.setText("--");
        }

        if (hasDualCell) {
            int deltaMv = (int) Math.round(Math.abs(c1 - c2) * 1000.0);
            battVoltLabel.setText("双电芯电压 · Δ" + deltaMv + "mV");
            battVolt.setText(String.format(Locale.US, "%.2f / %.2fV", c1, c2));
        } else {
            battVoltLabel.setText("电池电压");
            battVolt.setText(!Double.isNaN(battV) ? String.format(Locale.US, "%.3f V", battV) : "--");
        }

        if (!Double.isNaN(battMa)) {
            boolean isIn = statusCharging || battMa < 0;
            String sign = isIn ? "+" : "-";
            battCurr.setText(String.format(Locale.US, "%s%.2f A", sign, Math.abs(battMa) / 1000.0));
            battCurr.setTextColor(isIn ? pal.ok : pal.text);
        } else {
            battCurr.setText("--");
        }
    }

    private static double parseCellVolt(String raw) {
        double v = parseDoubleOrNaN(raw);
        if (Double.isNaN(v)) return Double.NaN;
        double volts = v >= 1e6 ? v / 1e6 : (v >= 1000 ? v / 1e3 : v);
        return (volts >= 2.0 && volts <= 5.0) ? volts : Double.NaN;
    }

    private void fetchStatus(boolean silent) {
        final Context appCtx = getApplicationContext();
        final long mySeq = stateSeq.get();
        executor.execute(() -> {
            if (mySeq != stateSeq.get()) return;
            RootShell.Result res = RootShell.callCtl(appCtx, "status", "");
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (mySeq != stateSeq.get()) return;
                if (res.code == RootShell.ERR_ROOT_DENIED) {
                    linkModeText.setText("未连接");
                    stylePill(linkModePill, linkModeDot, linkModeText, pal.err, pal.errSoft, pal.errBorder);
                    heroMainStatus.setText("未连接模块或 Root");
                    heroSubStatus.setText("刷入 KSU 模块即可免 Root 使用，或授予 Root 权限");
                    heroBadgeBox.setBackground(roundedBox(pal.errSoft, pal.errBorder, 14, 1));
                    heroBadgeDot.setBackground(circleDot(pal.err, 13));
                    if (!silent) {
                        showFloatingToast("err", "请刷入 KSU 模块免 Root 联动，或授予 Root 权限");
                    }
                    return;
                }
                if (res.code != 0) {
                    if (!silent) {
                        showFloatingToast("err", res.stderr.isEmpty() ? ("读取失败 (rc=" + res.code + ")") : res.stderr.trim());
                    }
                    return;
                }
                Map<String, String> data = RootShell.parseKv(res.stdout);
                lastStatus = data;
                lastViaDaemon = res.viaDaemon;
                renderStatus(data, res.viaDaemon);
            });
        });
    }

    private void fetchLogs() {
        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, "logs", "");
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                applyLogResult(res);
            });
        });
    }

    private void applyLogResult(RootShell.Result res) {
        if (res == null) return;
        if (res.code == RootShell.ERR_ROOT_DENIED) {
            lastLogs = res.stderr.isEmpty() ? "未检测到 Root 权限" : res.stderr.trim();
        } else {
            String txt = !res.stdout.trim().isEmpty() ? res.stdout.trim() : res.stderr.trim();
            lastLogs = txt.isEmpty() ? "--" : txt;
        }
        if (logOutput != null) {
            logOutput.setText(lastLogs);
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    private void runMutation(String action, String arg1, String arg2, String fallbackOk) {
        if (busy) return;
        setBusy(true);
        mainHandler.removeCallbacks(pollTask);
        final long mySeq = stateSeq.incrementAndGet();
        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, action, arg1, arg2);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "status", "");
            RootShell.Result logRes = RootShell.callCtl(appCtx, "logs", "");
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                setBusy(false);
                String out = res.stdout.trim();
                String err = res.stderr.trim();
                if (res.code == 0) {
                    userTouchedWatt = false;
                    showFloatingToast("ok", !out.isEmpty() ? out : fallbackOk);
                } else {
                    String msg = !err.isEmpty() ? err : (!out.isEmpty() ? out : ("失败 (rc=" + res.code + ")"));
                    showFloatingToast("err", msg);
                }
                if (mySeq == stateSeq.get() && stRes != null && stRes.code == 0) {
                    Map<String, String> data = RootShell.parseKv(stRes.stdout);
                    lastStatus = data;
                    lastViaDaemon = stRes.viaDaemon;
                    renderStatus(data, stRes.viaDaemon);
                }
                applyLogResult(logRes);
                schedulePoll();
            });
        });
    }

    private interface ToggleCallback {
        void onToggle(boolean checked);
    }

    private static final class WellPair {
        final TextView label;
        final TextView value;
        WellPair(TextView label, TextView value) { this.label = label; this.value = value; }
    }

    private static final class DiscreteBtn {
        final LinearLayout box;
        final TextView title;
        final TextView sub;
        DiscreteBtn(LinearLayout box, TextView title, TextView sub) {
            this.box = box; this.title = title; this.sub = sub;
        }
    }

    private static final class ToggleRow {
        final LinearLayout row;
        final TextView title;
        final NativeSwitch toggle;
        ToggleRow(LinearLayout row, TextView title, NativeSwitch toggle) {
            this.row = row; this.title = title; this.toggle = toggle;
        }
        void setEnabled(boolean en) {
            row.setEnabled(en);
            toggle.setEnabled(en);
            row.setAlpha(en ? 1.0f : 0.48f);
        }
    }

    private static final class LogoMarkView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bolt = new Path();

        LogoMarkView(Context ctx, int accentColor) {
            super(ctx);
            bgPaint.setColor(accentColor);
            boltPaint.setColor(Color.WHITE);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = w * 0.29f;
            canvas.drawRoundRect(0, 0, w, h, r, r, bgPaint);

            bolt.reset();
            bolt.moveTo(w * 0.56f, h * 0.19f);
            bolt.lineTo(w * 0.31f, h * 0.54f);
            bolt.lineTo(w * 0.49f, h * 0.54f);
            bolt.lineTo(w * 0.44f, h * 0.81f);
            bolt.lineTo(w * 0.69f, h * 0.46f);
            bolt.lineTo(w * 0.51f, h * 0.46f);
            bolt.close();
            canvas.drawPath(bolt, boltPaint);
        }
    }

    private static final class NativeSwitch extends FrameLayout {
        private final ThemePalette pal;
        private final View thumb;
        private final int trackH;
        private boolean checked = false;

        NativeSwitch(Context ctx, ThemePalette pal, int trackW, int trackH, int thumbSize, int pad) {
            super(ctx);
            this.pal = pal;
            this.trackH = trackH;
            setLayoutParams(new LinearLayout.LayoutParams(trackW, trackH));
            setPadding(pad, pad, pad, pad);

            thumb = new View(ctx);
            GradientDrawable thumbBg = new GradientDrawable();
            thumbBg.setShape(GradientDrawable.OVAL);
            thumbBg.setColor(Color.WHITE);
            thumb.setBackground(thumbBg);
            thumb.setElevation(4f);
            addView(thumb, new FrameLayout.LayoutParams(thumbSize, thumbSize, Gravity.START | Gravity.CENTER_VERTICAL));
            render();
        }

        boolean isChecked() { return checked; }

        void setChecked(boolean v) {
            checked = v;
            render();
        }

        private void render() {
            GradientDrawable track = new GradientDrawable();
            track.setColor(checked ? pal.okSolid : pal.barBg);
            track.setCornerRadius(trackH / 2f);
            setBackground(track);

            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) thumb.getLayoutParams();
            lp.gravity = (checked ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL;
            thumb.setLayoutParams(lp);
            thumb.requestLayout();
            invalidate();
        }
    }

    private static final class WattSeekListener implements SeekBar.OnSeekBarChangeListener {
        private final MainActivity activity;
        WattSeekListener(MainActivity activity) { this.activity = activity; }

        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
            if (fromUser) {
                activity.userTouchedWatt = true;
                activity.syncSliderUi(SLIDER_MIN_W + progress);
            }
        }
        @Override public void onStartTrackingTouch(SeekBar seekBar) {}
        @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    }
}
