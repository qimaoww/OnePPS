package io.github.qimaoww.onepps;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ClipDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public class MainActivity extends Activity implements ChargeMonitorService.StateListener {
    public static final String EXTRA_TAB = "extra_tab";
    public static final int TAB_CHARGE = 0;
    public static final int TAB_BATTERY = 1;
    public static final int TAB_SETTINGS = 2;

    private static final String STATE_ACTIVE_TAB = "active_tab";
    private static final String PROJECT_REPO_URL = "https://github.com/qimaoww/OnePPS";
    private static final String QQ_GROUP_NUMBER = "462913534";
    private static final String QQ_GROUP_URL = "https://qm.qq.com/q/TD6oOJQgwg";
    private static final int SLIDER_MIN_W = 18;
    private static final int SLIDER_MAX_W = 55;
    private static final long POLL_INTERVAL_MS = 2500L;
    private static final String PREF_UPDATE = "onepps_update";
    private static final String KEY_IGNORED_TAG = "ignored_tag";

    private ThemePalette pal;
    private ExecutorService executor;
    private ExecutorService updateExecutor;
    private Handler mainHandler;

    // Integrated brand & frosted channel capsule inside Hero Meter Card
    private View meterDeviceSep;
    private TextView meterDeviceName;
    private View channelDot;
    private TextView channelTag;
    private RefreshIconView refreshBtn;

    // Android native floating Toast (no layout insertion)
    private Toast activeToast;

    // State containers (disconnected vs connected)
    private LinearLayout disconnectedCard;
    private TextView disconnectedTitle;
    private TextView disconnectedMsg;
    private View connectedWrap;

    // Hero Cobalt Precision Power Instrument (WebUI-aligned)
    private MeterCardView meterCard;
    private View meterStatusBar;
    private TextView meterStatusText;
    private TextView meterWattsVal;
    private TextView meterUsbLine;
    private BoltIconView meterSocBolt;
    private TextView meterSocVal;
    private LedSocMatrixView meterSocMatrix;
    private TextView meterTempVal;
    private TextView meterVoltVal;
    private TextView meterCurrVal;
    private LinearLayout cellVoltSection;
    private TextView cell1ValText;
    private TextView cell2ValText;
    private TextView cellDeltaText;
    private TextView cellWarnBadge;
    private TextView cellAlertText;
    private ChargeArchiveStore scopeStore;
    private TelemetryScopeView telemetryScope;
    private int scopeChannel = TelemetryScopeView.CH_CURRENT;

    // Unified PPS Mode Card (Dynamic + optional KSU-linked DTBO switcher)
    private LinearLayout controlCard;
    private CardIconView ctlTitleIcon;
    private TextView ctlTitleText;
    private TextView ctlStatusText;
    private MotionFx.SlidingSegmentTray engineTabBar;
    private LinearLayout tabDynBtn;
    private View tabDynDot;
    private TextView tabDynLabel;
    private LinearLayout tabDtboBtn;
    private View tabDtboDot;
    private TextView tabDtboLabel;

    // Tab A: Dynamic Mode Pane
    private LinearLayout dynamicPane;
    private LinearLayout koRebootBanner;
    private TextView koRebootText;
    private TextView koRebootBtn;
    private TextView ctlNotice;
    private TextView ctlActionBtn;
    private LinearLayout ctlBody;

    // Mode A1: PJX110 Discrete (0 / 33W / 55W + WebUI-aligned 3-tier boost box)
    private LinearLayout discreteGroup;
    private TileBtn discBtn0;
    private TileBtn discBtn33;
    private TileBtn discBtn55;
    private LinearLayout boost3Section;
    private CardIconView boost3Icon;
    private TextView boost3Label;
    private TextView boost3Badge;
    private MotionFx.SlidingSegmentTray boost3Tray;
    private TextView boost3Btn0;
    private TextView boost3Btn1;
    private TextView boost3Btn2;

    // Mode A2: OPD2407 Slider (18..55W)
    private LinearLayout sliderGroup;
    private TileBtn seg33;
    private TileBtn seg45;
    private TileBtn seg55;
    private TextView sliderReadout;
    private SeekBar wattSeek;
    private TextView applyBtn;
    private TextView disableBtn;

    // Dynamic Mode Switches
    private View switchDivider;
    private ToggleRow boost2Row;
    private ToggleRow autoBootRow;
    private ToggleRow ppsFirstRow;

    // Tab B: DTBO Mode Pane (ONLY visible when cap_dtbo == 1 via KSU module linkage)
    private LinearLayout dtboPane;
    private MotionFx.SlidingSegmentTray dtboModeChips;
    private TextView dtboFullBtn;
    private TextView dtboPatchBtn;
    private TextView dtboSlotBadge;
    private LinearLayout dtboRebootBanner;
    private TextView dtboRebootText;
    private TextView dtboRebootBtn;
    private TextView dtboHintText;
    private LinearLayout dtboErrTools;
    private TextView dtboErrVerifyBtn;
    private TextView dtboErrRescueBtn;
    private LinearLayout dtboNormalWrap;
    private TileBtn dtboBtn0;
    private TileBtn dtboBtn33;
    private TileBtn dtboBtn55;
    private TextView dtboVerifyBtn;
    private TextView dtboRescueBtn;

    // Dedicated UFCS Card
    private LinearLayout ufcsCard;
    private CardIconView ufcsTitleIcon;
    private TextView ufcsStatusText;
    private ToggleRow ufcsRow;
    private ToggleRow ufcsBootRow;

    // 3-Tab Shell & Responsive Navigation Chrome (BottomNavBar / TabletNavRail)
    private int activeTab = TAB_CHARGE;
    private View chargeTabPane;
    private BatteryDetailsView batteryTabView;
    private SettingsTabView settingsTabView;
    private LinearLayout bottomNavBar;
    private final LinearLayout[] navTabItems = new LinearLayout[3];
    private final TabIconView[] navTabIcons = new TabIconView[3];
    private final TextView[] navTabLabels = new TextView[3];
    private View navSettingsUpdateDot;

    // Live dialog refs & derived driver status for SettingsTabView
    private TextView dialogLogOutput = null;
    private ScrollView dialogLogScroll = null;
    private String lastDriverLabel = "读取中";
    private int lastDriverColor = 0;
    private Runnable lastDriverAction = null;

    // Runtime state
    private boolean busy = false;
    private boolean dtboBusy = false;
    private boolean diagExporting = false;
    private boolean updateChecking = false;
    private boolean startupUpdatePrompted = false;
    private UpdateChecker.CheckResult availableUpdate = null;
    private String appVersionName = "1.2.9";
    private BroadcastReceiver oplusBatteryReceiver = null;
    private boolean userTouchedWatt = false;
    private boolean isResumed = false;
    private boolean firstResumeHandled = false;
    private int selectedWatt = 55;
    private String currentPowerMode = "discrete";
    private boolean currentCapDtbo = false;
    private boolean currentDtboActive = false;
    private boolean activeTabDtbo = false;
    private boolean userSelectedTab = false;
    private boolean dtboNeedsReboot = false;
    private String dtboPendingTargetLabel = "";
    private String dtboReadError = "";
    private String dtboPhase = "";
    private final AtomicLong stateSeq = new AtomicLong(0);

    private Map<String, String> lastStatus = null;
    private Map<String, String> lastDtbo = null;
    private DtboState lastDtboState = null;
    private boolean lastViaDaemon = false;
    private boolean lastDisconnected = false;
    private String lastDisconnectedMsg = "";
    private String lastLogs = "";
    private String lastChannelCapsuleText = "";
    private boolean firstStatusRendered = false;
    private boolean lastWasDisconnectedVisible = false;
    private int tabAnimGen = 0;
    private ValueAnimator chargingPulseAnim = null;
    private boolean chargingPulseActive = false;
    private Object predictiveBackCallback = null;
    private boolean predictiveBackRegistered = false;

    private final Runnable pollTask = () -> {
        if (isResumed && !busy && !dtboBusy) {
            fetchStatus(true);
        }
        schedulePoll();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        executor = Executors.newSingleThreadExecutor();
        updateExecutor = Executors.newSingleThreadExecutor();
        mainHandler = new Handler(Looper.getMainLooper());
        appVersionName = resolveAppVersionName();
        scopeStore = ChargeArchiveStore.get(getApplicationContext());
        ChargeMonitorService.syncServiceState(getApplicationContext());
        if (savedInstanceState != null) {
            activeTab = clampTab(savedInstanceState.getInt(STATE_ACTIVE_TAB, TAB_CHARGE));
        } else if (getIntent() != null && getIntent().hasExtra(EXTRA_TAB)) {
            activeTab = clampTab(getIntent().getIntExtra(EXTRA_TAB, TAB_CHARGE));
        }
        initPredictiveBack();
        rebuildUi();
        fetchStatus(false);
        checkForUpdates(false);
    }

    private void initPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            predictiveBackCallback = PredictiveBackHelper.createCallback(() -> {
                if (activeTab != TAB_CHARGE) {
                    selectTab(TAB_CHARGE, true);
                }
            });
        }
    }

    private void syncPredictiveBackRegistration() {
        if (Build.VERSION.SDK_INT < 33 || predictiveBackCallback == null) return;
        boolean shouldRegister = (activeTab != TAB_CHARGE);
        if (shouldRegister == predictiveBackRegistered) return;
        if (shouldRegister) {
            PredictiveBackHelper.register(this, predictiveBackCallback);
            predictiveBackRegistered = true;
        } else {
            PredictiveBackHelper.unregister(this, predictiveBackCallback);
            predictiveBackRegistered = false;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_ACTIVE_TAB, activeTab);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.hasExtra(EXTRA_TAB)) {
            selectTab(intent.getIntExtra(EXTRA_TAB, TAB_CHARGE));
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (activeTab != TAB_CHARGE) {
            selectTab(TAB_CHARGE);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        isResumed = true;
        ChargeMonitorService.addStateListener(this);
        if (oplusBatteryReceiver == null) {
            oplusBatteryReceiver = OplusProtocolHelper.registerAdditionalReceiver(this, () -> {
                if (isResumed && !isFinishing() && !isDestroyed() && lastStatus != null && !busy && !dtboBusy) {
                    renderStatus(lastStatus, lastViaDaemon);
                }
            });
        }
        if (batteryTabView != null) {
            batteryTabView.setActiveVisible(activeTab == TAB_BATTERY);
        }
        if (telemetryScope != null) {
            telemetryScope.setAnimating(activeTab == TAB_CHARGE);
        }
        if (chargingPulseActive) {
            startChargingPulse();
        }
        renderSettingsState();
        if (firstResumeHandled) {
            if (telemetryScope != null) telemetryScope.refreshFromStore();
            fetchStatus(false);
        } else {
            firstResumeHandled = true;
        }
        schedulePoll();
    }

    @Override
    protected void onPause() {
        super.onPause();
        isResumed = false;
        if (batteryTabView != null) {
            batteryTabView.setActiveVisible(false);
        }
        if (telemetryScope != null) {
            telemetryScope.setAnimating(false);
        }
        OplusProtocolHelper.unregisterReceiverQuietly(this, oplusBatteryReceiver);
        oplusBatteryReceiver = null;
        ChargeMonitorService.removeStateListener(this);
        stopChargingPulse();
        mainHandler.removeCallbacks(pollTask);
    }

    @Override
    public void onKeepAliveStateChanged(boolean enabled, boolean running) {
        if (!isFinishing() && !isDestroyed()) {
            renderSettingsState();
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildAndRebindUi();
    }

    private void rebuildAndRebindUi() {
        OnePpsDialog.dismissActive(this);
        stopChargingPulse();
        firstStatusRendered = false;
        if (telemetryScope != null) {
            telemetryScope.setAnimating(false);
            scopeChannel = telemetryScope.getChannel();
        }
        if (batteryTabView != null) {
            batteryTabView.onHostDestroy();
        }
        rebuildUi();
        View rootChild = findViewById(android.R.id.content);
        if (rootChild instanceof ViewGroup && ((ViewGroup) rootChild).getChildCount() > 0 && MotionFx.animatorsEnabled()) {
            View appRoot = ((ViewGroup) rootChild).getChildAt(0);
            appRoot.animate().cancel();
            appRoot.setAlpha(0.88f);
            appRoot.animate().alpha(1f).setDuration(170L).setInterpolator(MotionFx.EASE_OUT).start();
        }
        if (lastDisconnected) {
            renderDisconnected(true, lastDisconnectedMsg);
        } else if (lastStatus != null) {
            renderStatus(lastStatus, lastViaDaemon);
        }
        renderUpdateState();
        renderSettingsState();
        if (telemetryScope != null) {
            telemetryScope.setAnimating(isResumed && activeTab == TAB_CHARGE);
        }
        if (batteryTabView != null) {
            batteryTabView.updateLiveStatus(lastStatus, lastDisconnected);
            batteryTabView.setActiveVisible(isResumed && activeTab == TAB_BATTERY);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        OnePpsDialog.dismissActive(this);
        if (Build.VERSION.SDK_INT >= 33 && predictiveBackRegistered && predictiveBackCallback != null) {
            try {
                PredictiveBackHelper.unregister(this, predictiveBackCallback);
            } catch (Exception ignored) {}
            predictiveBackRegistered = false;
        }
        stopChargingPulse();
        if (telemetryScope != null) {
            telemetryScope.setAnimating(false);
        }
        mainHandler.removeCallbacks(pollTask);
        if (batteryTabView != null) {
            batteryTabView.onHostDestroy();
        }
        if (activeToast != null) {
            activeToast.cancel();
            activeToast = null;
        }
        if (executor != null) {
            executor.shutdownNow();
        }
        if (updateExecutor != null) {
            updateExecutor.shutdownNow();
        }
        if (!ChargeMonitorService.isRunning()) {
            RootShell.closePersistentSession();
        }
    }

    private static int clampTab(int t) {
        return (t == TAB_BATTERY || t == TAB_SETTINGS) ? t : TAB_CHARGE;
    }

    private void schedulePoll() {
        mainHandler.removeCallbacks(pollTask);
        if (isResumed) {
            mainHandler.postDelayed(pollTask, POLL_INTERVAL_MS);
        }
    }

    private boolean isNightMode() {
        return ThemePalette.resolveDark(this);
    }

    private boolean isWideLayout() {
        return getResources().getConfiguration().screenWidthDp >= 700;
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

    private GradientDrawable roundedStrokeBox(int fill, int stroke, float radiusDp, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            d.setStroke(Math.max(1, dp(strokeDp)), stroke);
        }
        return d;
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarTheme() {
        Window w = getWindow();
        boolean wide = isWideLayout();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            w.setNavigationBarContrastEnforced(false);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(pal.dark ? 0 : mask, mask);
            }
        } else {
            w.setStatusBarColor(pal.page);
            w.setNavigationBarColor(wide ? pal.page : pal.card);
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
        final boolean wide = isWideLayout();
        bottomNavBar = null;

        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(pal.page);
        getWindow().setBackgroundDrawable(new ColorDrawable(pal.page));

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        rootFrame.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Tab 0: Charge Control Pane
        ScrollView outerScroll = new ScrollView(this);
        outerScroll.setFillViewport(true);
        outerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        outerScroll.setVerticalScrollBarEnabled(false);

        FrameLayout centerHolder = new FrameLayout(this);
        LinearLayout contentWrap = new LinearLayout(this);
        contentWrap.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(wide ? 28 : 16);
        int vPadTop = dp(wide ? 22 : 14);
        int vPadBot = dp(wide ? 28 : 22);
        contentWrap.setPadding(hPad, vPadTop, hPad, vPadBot);

        int maxW = dp(1040);
        int availW = getResources().getDisplayMetrics().widthPixels - (wide ? dp(88) : 0);
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(
                Math.min(Math.max(dp(320), availW), maxW), ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        centerHolder.addView(contentWrap, wrapLp);

        outerScroll.addView(centerHolder, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        chargeTabPane = outerScroll;

        // 1. Disconnected Hero Card
        disconnectedCard = buildDisconnectedCard();
        disconnectedCard.setVisibility(View.GONE);
        contentWrap.addView(disconnectedCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Connected Charge Control Content (cleanly without legacy StatusDetailsCard)
        if (wide) {
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(buildMeterCard());

            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.addView(buildControlCard());
            LinearLayout uCard = buildUfcsCard();
            LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            uLp.topMargin = dp(16);
            rightCol.addView(uCard, uLp);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 49f);
            leftLp.rightMargin = dp(9);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 51f);
            rightLp.leftMargin = dp(9);
            grid.addView(leftCol, leftLp);
            grid.addView(rightCol, rightLp);

            connectedWrap = grid;
            contentWrap.addView(grid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            LinearLayout stack = new LinearLayout(this);
            stack.setOrientation(LinearLayout.VERTICAL);
            addCardSpacing(stack, buildMeterCard(), 14);
            addCardSpacing(stack, buildControlCard(), 14);
            addCardSpacing(stack, buildUfcsCard(), 0);
            connectedWrap = stack;
            contentWrap.addView(stack, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // Tab 1: Battery Details Pane
        batteryTabView = new BatteryDetailsView(this, pal, wide, new BatteryTabHost(this));

        // Tab 2: Settings Pane
        settingsTabView = new SettingsTabView(this, pal, wide, new SettingsTabHost(this));

        FrameLayout tabHost = new FrameLayout(this);
        tabHost.setClipChildren(true);
        tabHost.setClipToPadding(true);
        tabHost.addView(chargeTabPane, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabHost.addView(batteryTabView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabHost.addView(settingsTabView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (wide) {
            LinearLayout navRail = buildTabletNavRail();
            navRail.setElevation(dp(2));
            shell.addView(navRail, new LinearLayout.LayoutParams(
                    dp(88), ViewGroup.LayoutParams.MATCH_PARENT));
            shell.addView(tabHost, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            shell.addView(tabHost, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            bottomNavBar = buildBottomNavBar();
            bottomNavBar.setElevation(dp(4));
            shell.addView(bottomNavBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = sys.left;
                top = sys.top;
                right = sys.right;
                bottom = sys.bottom;
            } else {
                @SuppressWarnings("deprecation")
                int l = insets.getSystemWindowInsetLeft();
                @SuppressWarnings("deprecation")
                int t = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation")
                int r = insets.getSystemWindowInsetRight();
                @SuppressWarnings("deprecation")
                int b = insets.getSystemWindowInsetBottom();
                left = l;
                top = t;
                right = r;
                bottom = b;
            }
            if (wide || bottomNavBar == null) {
                v.setPadding(left, top, right, bottom);
            } else {
                v.setPadding(left, top, right, 0);
                bottomNavBar.setPadding(0, 0, 0, bottom);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return WindowInsets.CONSUMED;
            } else {
                @SuppressWarnings("deprecation")
                WindowInsets consumed = insets.consumeSystemWindowInsets();
                return consumed;
            }
        });

        setContentView(rootFrame);
        applySystemBarTheme();
        syncSliderUi(selectedWatt);
        selectTab(activeTab, false);
        renderSettingsState();
    }

    private LinearLayout buildBottomNavBar() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(pal.card);

        View topLine = new View(this);
        topLine.setBackgroundColor(pal.line);
        container.addView(topLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(dp(10), dp(6), dp(10), dp(6));

        final String[] titles = {"主页", "电池详情", "设置"};
        final int[] kinds = {TabIconView.HOME, TabIconView.BATTERY, TabIconView.GEAR};
        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClipChildren(false);
            item.setClipToPadding(false);
            item.setPadding(dp(8), dp(6), dp(8), dp(6));
            item.setOnClickListener(v -> selectTab(tabIdx));
            MotionFx.attachPressFeedback(item, 0.93f);

            FrameLayout iconBox = new FrameLayout(this);
            iconBox.setClipChildren(false);
            iconBox.setClipToPadding(false);
            TabIconView icon = new TabIconView(this, kinds[i], pal.muted, pal.card);
            FrameLayout.LayoutParams iLp = new FrameLayout.LayoutParams(dp(21), dp(21));
            iLp.gravity = Gravity.CENTER;
            iconBox.addView(icon, iLp);

            if (i == TAB_SETTINGS) {
                navSettingsUpdateDot = new View(this);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(GradientDrawable.OVAL);
                dotBg.setColor(pal.blue);
                navSettingsUpdateDot.setBackground(dotBg);
                navSettingsUpdateDot.setVisibility(View.GONE);
                FrameLayout.LayoutParams dLp = new FrameLayout.LayoutParams(dp(6), dp(6));
                dLp.gravity = Gravity.TOP | Gravity.END;
                iconBox.addView(navSettingsUpdateDot, dLp);
            }

            item.addView(iconBox, new LinearLayout.LayoutParams(dp(26), dp(22)));

            TextView lbl = new TextView(this);
            lbl.setText(titles[i]);
            lbl.setTextColor(pal.muted);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            lbl.setTypeface(Typeface.DEFAULT_BOLD);
            lbl.setSingleLine(true);
            lbl.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = dp(2);
            item.addView(lbl, lLp);

            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) itemLp.leftMargin = dp(6);
            row.addView(item, itemLp);

            navTabItems[i] = item;
            navTabIcons[i] = icon;
            navTabLabels[i] = lbl;
        }

        container.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return container;
    }

    private LinearLayout buildTabletNavRail() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setBackgroundColor(pal.card);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(dp(10), dp(22), dp(10), dp(20));

        // Top electric-blue brand emblem matching OnePPS icon
        FrameLayout brandBadge = new FrameLayout(this);
        GradientDrawable badgeBg = new GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                new int[]{Color.parseColor("#1336B6"), Color.parseColor("#255EEE"), Color.parseColor("#4BA3FD")});
        badgeBg.setCornerRadius(dp(13));
        brandBadge.setBackground(badgeBg);
        BoltIconView badgeBolt = new BoltIconView(this, Color.WHITE);
        FrameLayout.LayoutParams bbLp = new FrameLayout.LayoutParams(dp(18), dp(20));
        bbLp.gravity = Gravity.CENTER;
        brandBadge.addView(badgeBolt, bbLp);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        brLp.bottomMargin = dp(24);
        col.addView(brandBadge, brLp);

        final String[] titles = {"主页", "电池详情", "设置"};
        final int[] kinds = {TabIconView.HOME, TabIconView.BATTERY, TabIconView.GEAR};
        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClipChildren(false);
            item.setClipToPadding(false);
            item.setPadding(dp(6), dp(9), dp(6), dp(9));
            item.setOnClickListener(v -> selectTab(tabIdx));
            MotionFx.attachPressFeedback(item, 0.93f);

            FrameLayout iconBox = new FrameLayout(this);
            iconBox.setClipChildren(false);
            iconBox.setClipToPadding(false);
            TabIconView icon = new TabIconView(this, kinds[i], pal.muted, pal.card);
            FrameLayout.LayoutParams iLp = new FrameLayout.LayoutParams(dp(21), dp(21));
            iLp.gravity = Gravity.CENTER;
            iconBox.addView(icon, iLp);

            if (i == TAB_SETTINGS) {
                navSettingsUpdateDot = new View(this);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(GradientDrawable.OVAL);
                dotBg.setColor(pal.blue);
                navSettingsUpdateDot.setBackground(dotBg);
                navSettingsUpdateDot.setVisibility(View.GONE);
                FrameLayout.LayoutParams dLp = new FrameLayout.LayoutParams(dp(6), dp(6));
                dLp.gravity = Gravity.TOP | Gravity.END;
                iconBox.addView(navSettingsUpdateDot, dLp);
            }

            item.addView(iconBox, new LinearLayout.LayoutParams(dp(26), dp(22)));

            TextView lbl = new TextView(this);
            lbl.setText(titles[i]);
            lbl.setTextColor(pal.muted);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            lbl.setTypeface(Typeface.DEFAULT_BOLD);
            lbl.setSingleLine(true);
            lbl.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = dp(3);
            item.addView(lbl, lLp);

            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) itemLp.topMargin = dp(12);
            col.addView(item, itemLp);

            navTabItems[i] = item;
            navTabIcons[i] = icon;
            navTabLabels[i] = lbl;
        }

        outer.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        View rightLine = new View(this);
        rightLine.setBackgroundColor(pal.line);
        outer.addView(rightLine, new LinearLayout.LayoutParams(
                Math.max(1, dp(1)), ViewGroup.LayoutParams.MATCH_PARENT));

        return outer;
    }

    private View getTabPaneView(int tab) {
        if (tab == TAB_BATTERY) return batteryTabView;
        if (tab == TAB_SETTINGS) return settingsTabView;
        return chargeTabPane;
    }

    private void selectTab(int tab) {
        selectTab(tab, true);
    }

    private void selectTab(int tab, boolean animate) {
        int nextTab = clampTab(tab);
        int prevTab = activeTab;
        boolean changed = (nextTab != prevTab);
        activeTab = nextTab;
        final int gen = ++tabAnimGen;

        View[] panes = new View[]{chargeTabPane, batteryTabView, settingsTabView};
        View incoming = getTabPaneView(nextTab);
        View outgoing = changed ? getTabPaneView(prevTab) : null;
        boolean canAnimate = animate && changed && MotionFx.animatorsEnabled()
                && incoming != null && incoming.isAttachedToWindow()
                && outgoing != null && outgoing.isLaidOut()
                && outgoing.getVisibility() == View.VISIBLE;

        if (!canAnimate) {
            for (int i = 0; i < panes.length; i++) {
                View p = panes[i];
                if (p == null) continue;
                p.animate().setListener(null).cancel();
                p.setAlpha(1f);
                p.setScaleX(1f);
                p.setScaleY(1f);
                p.setTranslationX(0f);
                p.setTranslationY(0f);
                p.setVisibility(i == nextTab ? View.VISIBLE : View.GONE);
            }
            if (incoming != null) incoming.bringToFront();
        } else {
            // Material 3 sequential Fade-Through: strictly one pane visible at any moment
            // so two dense pages NEVER overlap or fight over FrameLayout z-order.
            boolean wide = isWideLayout();
            float dir = (nextTab > prevTab) ? 1f : -1f;
            float enterShift = dp(wide ? 8f : 10f) * dir;

            for (int i = 0; i < panes.length; i++) {
                View p = panes[i];
                if (p == null || p == outgoing) continue;
                p.animate().setListener(null).cancel();
                p.setAlpha(1f);
                p.setScaleX(1f);
                p.setScaleY(1f);
                p.setTranslationX(0f);
                p.setTranslationY(0f);
                p.setVisibility(View.GONE);
            }

            outgoing.animate().setListener(null).cancel();
            outgoing.animate()
                    .alpha(0f)
                    .scaleX(0.986f)
                    .scaleY(0.986f)
                    .setDuration(80L)
                    .setInterpolator(MotionFx.EASE_EXIT)
                    .setListener(new TabFadeThroughListener(this, gen, outgoing, incoming, wide, enterShift))
                    .start();
        }

        if (telemetryScope != null) {
            telemetryScope.setAnimating(isResumed && activeTab == TAB_CHARGE);
        }
        if (batteryTabView != null) {
            batteryTabView.setActiveVisible(isResumed && activeTab == TAB_BATTERY);
            if (activeTab == TAB_BATTERY) {
                batteryTabView.updateLiveStatus(lastStatus, lastDisconnected);
            }
        }
        if (settingsTabView != null && activeTab == TAB_SETTINGS) {
            if (currentCapDtbo && lastDtbo == null && !dtboBusy) {
                fetchDtboStatus(true);
            }
            renderSettingsState();
        }
        if (changed && animate) {
            MotionFx.hapticTick(navTabItems[nextTab]);
        }
        syncPredictiveBackRegistration();
        renderNavBar(changed && animate);
    }

    void completeTabFadeThrough(int gen, View outgoing, View incoming, boolean wide, float enterShift) {
        if (outgoing != null) {
            outgoing.animate().setListener(null);
            outgoing.setAlpha(1f);
            outgoing.setScaleX(1f);
            outgoing.setScaleY(1f);
            outgoing.setTranslationX(0f);
            outgoing.setTranslationY(0f);
            if (getTabPaneView(activeTab) != outgoing) {
                outgoing.setVisibility(View.GONE);
            }
        }
        if (gen != tabAnimGen || incoming == null || isFinishing() || isDestroyed()) return;
        incoming.animate().setListener(null).cancel();
        incoming.bringToFront();
        incoming.setVisibility(View.VISIBLE);
        incoming.setAlpha(0f);
        incoming.setScaleX(0.982f);
        incoming.setScaleY(0.982f);
        incoming.setTranslationX(wide ? 0f : enterShift);
        incoming.setTranslationY(wide ? enterShift : 0f);
        incoming.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationX(0f)
                .translationY(0f)
                .setDuration(190L)
                .setInterpolator(MotionFx.EASE_OUT)
                .setListener(null)
                .start();
    }

    private void renderNavBar() {
        renderNavBar(false);
    }

    private void renderNavBar(boolean animatePop) {
        int activeCol = pal.dark ? pal.accent : pal.blue;
        for (int i = 0; i < 3; i++) {
            boolean sel = (i == activeTab);
            if (navTabItems[i] != null) {
                navTabItems[i].setSelected(sel);
                MotionFx.animateRoundedBg(navTabItems[i], sel ? pal.tint : Color.TRANSPARENT, 0, 14f, 0f, 200L);
            }
            if (navTabIcons[i] != null) {
                navTabIcons[i].setState(sel ? activeCol : pal.muted, sel ? pal.tint : pal.card, sel);
                if (sel && animatePop) {
                    MotionFx.microPop(navTabIcons[i], 1.08f);
                }
            }
            if (navTabLabels[i] != null) {
                MotionFx.animateTextColor(navTabLabels[i], sel ? activeCol : pal.muted, 180L);
            }
        }
        if (navSettingsUpdateDot != null) {
            boolean hasUpd = availableUpdate != null && availableUpdate.hasUpdate;
            navSettingsUpdateDot.setVisibility(hasUpd ? View.VISIBLE : View.GONE);
        }
    }

    private void startChargingPulse() {
        if (meterStatusBar == null || !isResumed) return;
        if (chargingPulseAnim != null && chargingPulseAnim.isRunning()) return;
        stopChargingPulse();
        chargingPulseAnim = ValueAnimator.ofFloat(1f, 0.42f);
        chargingPulseAnim.setDuration(1250L);
        chargingPulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        chargingPulseAnim.setRepeatMode(ValueAnimator.REVERSE);
        chargingPulseAnim.setInterpolator(MotionFx.EASE_IN_OUT);
        chargingPulseAnim.addUpdateListener(a -> {
            if (meterStatusBar != null) {
                meterStatusBar.setAlpha((Float) a.getAnimatedValue());
            }
        });
        chargingPulseAnim.start();
    }

    private void stopChargingPulse() {
        if (chargingPulseAnim != null) {
            chargingPulseAnim.cancel();
            chargingPulseAnim = null;
        }
        if (meterStatusBar != null) {
            meterStatusBar.setAlpha(1f);
        }
    }

    private void addCardSpacing(LinearLayout parent, View card, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottomDp);
        parent.addView(card, lp);
    }

    private LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(roundedBox(pal.card, 22));
        card.setClipChildren(true);
        card.setClipToPadding(true);
        card.setClipToOutline(true);
        return card;
    }

    private View buildHairline(int topDp, int botDp) {
        View v = new View(this);
        v.setBackgroundColor(pal.line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(botDp);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView buildHelpBtn(Runnable onClick) {
        TextView btn = new TextView(this);
        btn.setText("?");
        btn.setContentDescription("查看功能说明");
        btn.setTextColor(pal.muted);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setIncludeFontPadding(false);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(Math.max(1, dp(1.5f)), pal.muted);
        btn.setBackground(ring);
        btn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            onClick.run();
        });
        MotionFx.attachPressFeedback(btn, 0.88f);
        return btn;
    }

    private void showPpsHelp() {
        if ("slider".equals(currentPowerMode)) {
            OnePpsDialog.of(this, pal)
                    .title("动态模式")
                    .tagRow("功率调节", OnePpsDialog.TONE_ACCENT, "18–55W 内存热切，不写分区，重启还原")
                    .tagRow("充电加速", OnePpsDialog.TONE_AMBER, "COOL_DOWN=0 且亮屏不降流，保留原厂保护")
                    .divider()
                    .bullet("开机自启自带异常熔断保护", OnePpsDialog.TONE_GREEN)
                    .positive("知道了", null)
                    .show();
            return;
        }

        OnePpsDialog dlg = OnePpsDialog.of(this, pal)
                .title(currentCapDtbo ? "PPS 模式" : "动态模式")
                .tagRow("关闭", OnePpsDialog.TONE_DEFAULT, "4.46V 原厂曲线与温控")
                .tagRow("均衡加速", OnePpsDialog.TONE_AMBER, "4.565V 冰川曲线 · 亮屏不降流 · 41°C 温控")
                .tagRow("极速", OnePpsDialog.TONE_DANGER, "4.570V 满血 · 拦截 FCL · 44–47°C 温控")
                .divider()
                .bullet("内存热切不写分区，拔线切换，重启还原", OnePpsDialog.TONE_ACCENT)
                .bullet("全档位保留高温与 4.585V 硬件保护，自启自带熔断", OnePpsDialog.TONE_GREEN);

        if (currentCapDtbo) {
            dlg.divider()
                    .tagRow("DTBO", OnePpsDialog.TONE_ACCENT, "仅写活动槽位并保留 AVB，重启生效；与动态互斥");
        }
        dlg.positive("知道了", null).show();
    }

    private void showUfcsHelp() {
        OnePpsDialog.of(this, pal)
                .title("UFCS 协议")
                .tagRow("关闭 UFCS", OnePpsDialog.TONE_ACCENT, "立即生效不写分区，关掉恢复默认")
                .tagRow("重启保持", OnePpsDialog.TONE_DEFAULT, "下次开机自动维持关闭")
                .divider()
                .bullet("关闭后不保证切至 PPS，部分充电器功率可能下降", OnePpsDialog.TONE_AMBER)
                .positive("知道了", null)
                .show();
    }

    private void showRescueDialog() {
        final String cmds = "sh /data/adb/PJX110_PPS_KSU/rescue/restore_stock.sh check last\n"
                + "sh /data/adb/PJX110_PPS_KSU/rescue/restore_stock.sh restore last";
        OnePpsDialog.of(this, pal)
                .title("启动失败恢复")
                .message("Recovery 挂载 /data 后先 check 再 restore（卸载模块不撤销 DTBO）：")
                .codeBlock(cmds)
                .negative("复制命令", () -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("OnePPS Rescue", cmds));
                        showFloatingToast("ok", "救援命令已复制");
                    }
                })
                .positive("知道了", null)
                .show();
    }

    private void showChannelDialog() {
        if (busy || dtboBusy) {
            showFloatingToast("warn", "请等待当前操作完成");
            return;
        }
        final String curMode = RootShell.getChannelMode(this);
        final Dialog[] holder = new Dialog[1];

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        final String[][] items = new String[][]{
                {RootShell.CHANNEL_AUTO, "自动选择", "优先 KSU 联动，否则独立 Root"},
                {RootShell.CHANNEL_KSU, "KSU 联动", "由 KSU 模块接管，支持 DTBO"},
                {RootShell.CHANNEL_ROOT, "独立 Root", "独立配置与驱动，自动关 KSU 自启"}
        };

        for (int i = 0; i < items.length; i++) {
            final String mode = items[i][0];
            final String title = items[i][1];
            final String sub = items[i][2];
            final boolean active = mode.equals(curMode);

            LinearLayout opt = new LinearLayout(this);
            opt.setOrientation(LinearLayout.HORIZONTAL);
            opt.setGravity(Gravity.CENTER_VERTICAL);
            opt.setPadding(dp(14), dp(12), dp(14), dp(12));
            opt.setBackground(active
                    ? roundedStrokeBox(pal.tint, pal.blue, 14, 1.5f)
                    : roundedBox(pal.inset, 14));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);

            TextView tvTitle = new TextView(this);
            tvTitle.setText(title);
            tvTitle.setTextColor(active ? pal.accent : pal.ink);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            texts.addView(tvTitle);

            TextView tvSub = new TextView(this);
            tvSub.setText(sub);
            tvSub.setTextColor(pal.muted);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            tvSub.setSingleLine(true);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(3);
            texts.addView(tvSub, subLp);

            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (active) tLp.rightMargin = dp(10);
            opt.addView(texts, tLp);

            if (active) {
                TextView pill = new TextView(this);
                pill.setText("当前");
                pill.setTextColor(Color.WHITE);
                pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                pill.setTypeface(Typeface.DEFAULT_BOLD);
                pill.setGravity(Gravity.CENTER);
                pill.setPadding(dp(10), dp(4), dp(10), dp(4));
                pill.setBackground(roundedBox(pal.blue, 11));
                opt.addView(pill, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            opt.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                if (holder[0] != null) holder[0].dismiss();
                onChannelSelected(mode);
            });
            MotionFx.attachPressFeedback(opt, 0.97f);

            LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < items.length - 1) oLp.bottomMargin = dp(10);
            list.addView(opt, oLp);
        }

        holder[0] = OnePpsDialog.of(this, pal)
                .title("运行通道")
                .customView(list)
                .negative("取消", null)
                .show();
    }

    private void onChannelSelected(String nextMode) {
        if (busy || dtboBusy) {
            showFloatingToast("warn", "请等待当前操作完成");
            return;
        }
        String prevMode = RootShell.getChannelMode(this);
        String resolved = RootShell.setChannelMode(getApplicationContext(), nextMode);
        if (resolved.equals(prevMode) && !lastDisconnected) {
            return;
        }
        setBusy(true);
        mainHandler.removeCallbacks(pollTask);
        final long mySeq = stateSeq.incrementAndGet();
        userTouchedWatt = false;
        activeTabDtbo = false;
        userSelectedTab = false;
        currentCapDtbo = false;
        currentDtboActive = false;
        lastDtbo = null;
        lastDtboState = null;
        dtboReadError = "";
        dtboPhase = "";
        dtboNeedsReboot = false;
        dtboPendingTargetLabel = "";
        lastStatus = null;
        lastLogs = "";
        renderSettingsState();

        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            RootShell.Result syncRes = RootShell.syncChannelMode(appCtx, resolved);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "status", "");
            Map<String, String> freshData = (stRes != null && stRes.code == 0)
                    ? RootShell.parseKv(stRes.stdout) : null;
            if (freshData != null && !freshData.isEmpty()) {
                recordFreshSampleBg(appCtx, freshData);
            }
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                setBusy(false);
                Map<String, String> syncKv = (syncRes != null && syncRes.code == 0)
                        ? RootShell.parseKv(syncRes.stdout) : null;
                boolean ksuBootOff = syncKv != null && "1".equals(syncKv.get("ksu_boot_disabled"));
                boolean standaloneBootOff = syncKv != null && "1".equals(syncKv.get("standalone_boot_disabled"));
                boolean syncSkippedNoRoot = syncKv != null && "1".equals(syncKv.get("sync_skipped_no_root"));
                String label = RootShell.channelModeLabel(resolved);
                if (ksuBootOff) {
                    showFloatingToast("ok", "已切至" + label + "，已自动关闭 KSU 开机自启");
                } else if (standaloneBootOff) {
                    showFloatingToast("ok", "已切至" + label + "，已自动关闭独立 Root 开机自启");
                } else if (syncSkippedNoRoot && RootShell.CHANNEL_ROOT.equals(prevMode)) {
                    showFloatingToast("warn", "已切至" + label + "（无 Root 权限，若曾开独立自启请确认关闭）");
                } else {
                    showFloatingToast("ok", "已切换为" + label);
                }

                if (mySeq == stateSeq.get() && stRes != null) {
                    if (stRes.code == RootShell.ERR_ROOT_DENIED || stRes.code == RootShell.ERR_CHANNEL_UNAVAILABLE) {
                        renderDisconnected(false, stRes.stderr.trim());
                    } else if (freshData != null) {
                        lastStatus = freshData;
                        lastViaDaemon = stRes.viaDaemon;
                        renderStatus(freshData, stRes.viaDaemon);
                    } else {
                        showFloatingToast("err", stRes.stderr.isEmpty()
                                ? ("读取失败 (rc=" + stRes.code + ")") : stRes.stderr.trim());
                    }
                }
                schedulePoll();
            });
        });
    }

    private View buildIntegratedTopBar(boolean connectedMode, ViewGroup touchHost) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);

        BoltIconView mark = new BoltIconView(this, pal.meterCyan);
        LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(dp(13), dp(15));
        markLp.rightMargin = dp(6);
        brand.addView(mark, markLp);

        TextView title = new TextView(this);
        title.setText("OnePPS");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setIncludeFontPadding(false);
        brand.addView(title);

        if (connectedMode) {
            meterDeviceSep = new View(this);
            meterDeviceSep.setBackgroundColor(Color.parseColor("#5796D2FF"));
            LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(11));
            sepLp.leftMargin = dp(7);
            sepLp.rightMargin = dp(7);
            brand.addView(meterDeviceSep, sepLp);

            meterDeviceName = new TextView(this);
            meterDeviceName.setText("读取中");
            meterDeviceName.setTextColor(Color.parseColor("#D6D7EBFF"));
            meterDeviceName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            meterDeviceName.setSingleLine(true);
            meterDeviceName.setEllipsize(TextUtils.TruncateAt.END);
            brand.addView(meterDeviceName, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        brandLp.rightMargin = dp(8);
        bar.addView(brand, brandLp);

        // Machined frosted dark glass capsule with crisp luminous 1dp rim: [ ● 通道 ▾ | ↻ ]
        LinearLayout cap = new LinearLayout(this);
        cap.setOrientation(LinearLayout.HORIZONTAL);
        cap.setGravity(Gravity.CENTER_VERTICAL);
        cap.setPadding(0, 0, dp(3), 0);
        cap.setBackground(roundedStrokeBox(
                Color.parseColor("#5C08122C"), Color.parseColor("#4D8CD2FF"), 14, 1));

        LinearLayout chanBtn = new LinearLayout(this);
        chanBtn.setOrientation(LinearLayout.HORIZONTAL);
        chanBtn.setGravity(Gravity.CENTER_VERTICAL);
        chanBtn.setPadding(dp(9), 0, dp(6), 0);
        chanBtn.setContentDescription("切换运行通道");
        chanBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            showChannelDialog();
        });
        MotionFx.attachPressFeedback(chanBtn, 0.94f);

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(connectedMode ? Color.parseColor("#5CF2C8") : Color.parseColor("#FF8D85"));
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dotLp.rightMargin = dp(5);
        chanBtn.addView(dot, dotLp);

        TextView tag = new TextView(this);
        tag.setText(connectedMode ? "读取中" : "未连接");
        tag.setTextColor(Color.parseColor("#F0F7FF"));
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        tag.setSingleLine(true);
        chanBtn.addView(tag);

        ChevronIconView caret = new ChevronIconView(this, Color.parseColor("#CFE6FF"), 1.3f);
        LinearLayout.LayoutParams caretLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        caretLp.leftMargin = dp(3);
        chanBtn.addView(caret, caretLp);

        cap.addView(chanBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View vDiv = new View(this);
        vDiv.setBackgroundColor(Color.parseColor("#4796D2FF"));
        LinearLayout.LayoutParams vDivLp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(11));
        vDivLp.rightMargin = dp(1);
        cap.addView(vDiv, vDivLp);

        RefreshIconView ref = new RefreshIconView(this, Color.parseColor("#E4F2FF"));
        ref.setPadding(dp(6), dp(6), dp(6), dp(6));
        ref.setContentDescription("刷新状态");
        View.OnClickListener refreshClick = v -> {
            MotionFx.hapticTick(v);
            if (MotionFx.animatorsEnabled()) {
                ref.animate().rotationBy(360f).setDuration(460L).setInterpolator(MotionFx.EASE_OUT).start();
            }
            fetchStatus(false);
            if (currentCapDtbo && activeTabDtbo) {
                fetchDtboStatus(false);
            }
        };
        ref.setOnClickListener(refreshClick);
        MotionFx.attachPressFeedback(ref, 0.88f);
        cap.addView(ref, new LinearLayout.LayoutParams(dp(26), dp(26)));

        if (connectedMode) {
            channelDot = dot;
            channelTag = tag;
            refreshBtn = ref;
        }

        bar.addView(cap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        if (touchHost != null) {
            MotionFx.expandTouchTarget(touchHost, chanBtn, 48);
            MotionFx.expandTouchTarget(touchHost, ref, 48);
        }
        return bar;
    }

    private LinearLayout buildDisconnectedCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(18));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                new int[]{Color.parseColor("#101726"), Color.parseColor("#1C2944")});
        bg.setCornerRadius(dp(22));
        bg.setStroke(Math.max(1, dp(1)), Color.parseColor("#2E4066"));
        card.setBackground(bg);

        card.addView(buildIntegratedTopBar(false, card));

        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#2496D2FF"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        divLp.topMargin = dp(14);
        divLp.bottomMargin = dp(14);
        card.addView(div, divLp);

        disconnectedTitle = new TextView(this);
        disconnectedTitle.setText("未连接模块或 Root");
        disconnectedTitle.setTextColor(Color.WHITE);
        disconnectedTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        disconnectedTitle.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(disconnectedTitle);

        disconnectedMsg = new TextView(this);
        disconnectedMsg.setText("刷入 KSU 模块即可启用 KSU 联动，或授予 Root 权限后重试。");
        disconnectedMsg.setTextColor(Color.parseColor("#C7D2E4FF"));
        disconnectedMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        disconnectedMsg.setLineSpacing(dp(4), 1.0f);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(8);
        card.addView(disconnectedMsg, mLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(16);

        TextView switchBtn = new TextView(this);
        switchBtn.setText("切换运行通道");
        switchBtn.setTextColor(Color.parseColor("#E6F1FF"));
        switchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        switchBtn.setTypeface(Typeface.DEFAULT_BOLD);
        switchBtn.setGravity(Gravity.CENTER);
        switchBtn.setBackground(roundedStrokeBox(
                Color.parseColor("#243558"), Color.parseColor("#478CD2FF"), 12, 1));
        switchBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            showChannelDialog();
        });
        MotionFx.attachPressFeedback(switchBtn, 0.96f);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        swLp.rightMargin = dp(5);
        btnRow.addView(switchBtn, swLp);

        TextView retry = new TextView(this);
        retry.setText("重新检测");
        retry.setTextColor(Color.WHITE);
        retry.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        retry.setTypeface(Typeface.DEFAULT_BOLD);
        retry.setGravity(Gravity.CENTER);
        retry.setBackground(roundedBox(pal.blue, 12));
        retry.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            fetchStatus(false);
        });
        MotionFx.attachPressFeedback(retry, 0.96f);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        rLp.leftMargin = dp(5);
        btnRow.addView(retry, rLp);

        card.addView(btnRow, rowLp);

        TextView diagLink = new TextView(this);
        diagLink.setText("导出诊断包");
        diagLink.setTextColor(Color.parseColor("#9EC5FF"));
        diagLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        diagLink.setTypeface(Typeface.DEFAULT_BOLD);
        diagLink.setGravity(Gravity.CENTER);
        diagLink.setPadding(dp(12), dp(10), dp(12), dp(2));
        diagLink.setOnClickListener(v -> showDiagConfirmDialog());
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.topMargin = dp(4);
        card.addView(diagLink, dlLp);

        return card;
    }

    private MeterCardView buildMeterCard() {
        meterCard = new MeterCardView(this, pal, dp(24));
        meterCard.setOrientation(LinearLayout.VERTICAL);
        meterCard.setPadding(dp(18), dp(16), dp(18), dp(16));

        // 1. Integrated Brand + Device + Machined Frosted Channel Capsule
        meterCard.addView(buildIntegratedTopBar(true, meterCard));

        // 2. Hero Power + Right Segmented LED SOC Matrix
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        midLp.topMargin = dp(14);
        midLp.bottomMargin = dp(14);
        mid.setLayoutParams(midLp);

        LinearLayout pLeft = new LinearLayout(this);
        pLeft.setOrientation(LinearLayout.VERTICAL);

        LinearLayout stRow = new LinearLayout(this);
        stRow.setOrientation(LinearLayout.HORIZONTAL);
        stRow.setGravity(Gravity.CENTER_VERTICAL);

        meterStatusBar = new View(this);
        GradientDrawable sbDot = new GradientDrawable();
        sbDot.setShape(GradientDrawable.OVAL);
        sbDot.setColor(Color.parseColor("#D5E0FF"));
        meterStatusBar.setBackground(sbDot);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        sbLp.rightMargin = dp(7);
        stRow.addView(meterStatusBar, sbLp);

        meterStatusText = new TextView(this);
        meterStatusText.setText("读取中");
        meterStatusText.setTextColor(pal.meterSubtle);
        meterStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        meterStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        stRow.addView(meterStatusText);
        pLeft.addView(stRow);

        LinearLayout wRow = new LinearLayout(this);
        wRow.setOrientation(LinearLayout.HORIZONTAL);
        wRow.setBaselineAligned(true);
        LinearLayout.LayoutParams wRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wRowLp.topMargin = dp(4);
        wRow.setLayoutParams(wRowLp);

        meterWattsVal = new TextView(this);
        meterWattsVal.setText("0.00");
        meterWattsVal.setTextColor(Color.WHITE);
        meterWattsVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 42);
        meterWattsVal.setTypeface(Typeface.DEFAULT_BOLD);
        meterWattsVal.setFontFeatureSettings("tnum");
        meterWattsVal.setIncludeFontPadding(false);
        wRow.addView(meterWattsVal);

        TextView wUnit = new TextView(this);
        wUnit.setText(" W");
        wUnit.setTextColor(pal.meterSubtle);
        wUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        wUnit.setTypeface(Typeface.DEFAULT_BOLD);
        wRow.addView(wUnit);
        pLeft.addView(wRow);

        meterUsbLine = new TextView(this);
        meterUsbLine.setText("USB 输入 —");
        meterUsbLine.setTextColor(pal.meterSubtle);
        meterUsbLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        meterUsbLine.setSingleLine(true);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.topMargin = dp(4);
        pLeft.addView(meterUsbLine, uLp);

        mid.addView(pLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Right SOC block: bolt + percentage + 12-cell LED matrix
        LinearLayout socCol = new LinearLayout(this);
        socCol.setOrientation(LinearLayout.VERTICAL);
        socCol.setGravity(Gravity.END);
        socCol.setPadding(0, 0, 0, dp(2));

        LinearLayout socRow = new LinearLayout(this);
        socRow.setOrientation(LinearLayout.HORIZONTAL);
        socRow.setGravity(Gravity.CENTER_VERTICAL);

        meterSocBolt = new BoltIconView(this, pal.meterMint);
        meterSocBolt.setVisibility(View.GONE);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(13), dp(15));
        bLp.rightMargin = dp(4);
        socRow.addView(meterSocBolt, bLp);

        meterSocVal = new TextView(this);
        meterSocVal.setText("--%");
        meterSocVal.setTextColor(Color.WHITE);
        meterSocVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        meterSocVal.setTypeface(Typeface.DEFAULT_BOLD);
        meterSocVal.setFontFeatureSettings("tnum");
        meterSocVal.setIncludeFontPadding(false);
        socRow.addView(meterSocVal);
        socCol.addView(socRow);

        meterSocMatrix = new LedSocMatrixView(this);
        LinearLayout.LayoutParams mxLp = new LinearLayout.LayoutParams(dp(93), dp(9));
        mxLp.topMargin = dp(7);
        socCol.addView(meterSocMatrix, mxLp);

        mid.addView(socCol, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        meterCard.addView(mid);

        // 3. Precision hairline + 3 cockpit telemetry columns
        View div = new View(this);
        div.setBackgroundColor(pal.meterHairline);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        divLp.bottomMargin = dp(12);
        meterCard.addView(div, divLp);

        LinearLayout mets = new LinearLayout(this);
        mets.setOrientation(LinearLayout.HORIZONTAL);
        mets.setGravity(Gravity.CENTER_VERTICAL);
        meterTempVal = addMeterMetric(mets, "电池温度");
        addVerticalMeterDivider(mets);
        meterVoltVal = addMeterMetric(mets, "电池电压");
        addVerticalMeterDivider(mets);
        meterCurrVal = addMeterMetric(mets, "电池电流");
        meterCard.addView(mets, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 3b. Dual-Cell Individual Voltages + Red Anomaly Alert (visible on dual-cell devices or cell anomaly)
        cellVoltSection = new LinearLayout(this);
        cellVoltSection.setOrientation(LinearLayout.VERTICAL);
        cellVoltSection.setVisibility(View.GONE);
        LinearLayout.LayoutParams cvSecLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cvSecLp.topMargin = dp(10);

        View cellDiv = new View(this);
        cellDiv.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        LinearLayout.LayoutParams cdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        cdLp.bottomMargin = dp(9);
        cellVoltSection.addView(cellDiv, cdLp);

        LinearLayout cellRow = new LinearLayout(this);
        cellRow.setOrientation(LinearLayout.HORIZONTAL);
        cellRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView c1Lbl = new TextView(this);
        c1Lbl.setText("电芯1");
        c1Lbl.setTextColor(Color.parseColor("#BFE0FF"));
        c1Lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        c1Lbl.setSingleLine(true);
        cellRow.addView(c1Lbl);

        cell1ValText = new TextView(this);
        cell1ValText.setText("—");
        cell1ValText.setTextColor(Color.WHITE);
        cell1ValText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        cell1ValText.setTypeface(Typeface.DEFAULT_BOLD);
        cell1ValText.setFontFeatureSettings("tnum");
        cell1ValText.setSingleLine(true);
        LinearLayout.LayoutParams c1vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1vLp.leftMargin = dp(5);
        cellRow.addView(cell1ValText, c1vLp);

        View cMidDiv = new View(this);
        cMidDiv.setBackgroundColor(Color.parseColor("#2EFFFFFF"));
        LinearLayout.LayoutParams cmLp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(12));
        cmLp.leftMargin = dp(10);
        cmLp.rightMargin = dp(10);
        cellRow.addView(cMidDiv, cmLp);

        TextView c2Lbl = new TextView(this);
        c2Lbl.setText("电芯2");
        c2Lbl.setTextColor(Color.parseColor("#BFE0FF"));
        c2Lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        c2Lbl.setSingleLine(true);
        cellRow.addView(c2Lbl);

        cell2ValText = new TextView(this);
        cell2ValText.setText("—");
        cell2ValText.setTextColor(Color.WHITE);
        cell2ValText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        cell2ValText.setTypeface(Typeface.DEFAULT_BOLD);
        cell2ValText.setFontFeatureSettings("tnum");
        cell2ValText.setSingleLine(true);
        LinearLayout.LayoutParams c2vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2vLp.leftMargin = dp(5);
        cellRow.addView(cell2ValText, c2vLp);

        View cSpacer = new View(this);
        cellRow.addView(cSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        cellDeltaText = new TextView(this);
        cellDeltaText.setText("");
        cellDeltaText.setTextColor(Color.parseColor("#CBE3FF"));
        cellDeltaText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        cellDeltaText.setTypeface(Typeface.DEFAULT_BOLD);
        cellDeltaText.setFontFeatureSettings("tnum");
        cellDeltaText.setSingleLine(true);
        cellRow.addView(cellDeltaText);

        cellWarnBadge = new TextView(this);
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
        LinearLayout.LayoutParams wbLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        wbLp.leftMargin = dp(6);
        cellRow.addView(cellWarnBadge, wbLp);

        cellVoltSection.addView(cellRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        cellAlertText = new TextView(this);
        cellAlertText.setText("");
        cellAlertText.setTextColor(Color.parseColor("#FFE4E4"));
        cellAlertText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        cellAlertText.setTypeface(Typeface.DEFAULT_BOLD);
        cellAlertText.setLineSpacing(dp(2), 1.0f);
        cellAlertText.setPadding(dp(10), dp(7), dp(10), dp(7));
        cellAlertText.setBackground(roundedBox(Color.parseColor("#66DC2626"), 10));
        cellAlertText.setVisibility(View.GONE);
        LinearLayout.LayoutParams caLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        caLp.topMargin = dp(8);
        cellVoltSection.addView(cellAlertText, caLp);

        meterCard.addView(cellVoltSection, cvSecLp);

        // 4. Sci-Fi Live Charging Telemetry Waveform Scope (tap to switch directly to Battery Details tab)
        telemetryScope = new TelemetryScopeView(this, scopeStore, scopeChannel, () -> selectTab(TAB_BATTERY));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = dp(13);
        meterCard.addView(telemetryScope, scLp);

        return meterCard;
    }

    private void addVerticalMeterDivider(LinearLayout parent) {
        View v = new View(this);
        v.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        parent.addView(v, new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(26)));
    }

    private TextView addMeterMetric(LinearLayout parent, String label) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView k = new TextView(this);
        k.setText(label);
        k.setTextColor(Color.parseColor("#C7C4DEFF"));
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        k.setGravity(Gravity.CENTER);
        col.addView(k, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView v = new TextView(this);
        v.setText("—");
        v.setTextColor(Color.WHITE);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setFontFeatureSettings("tnum");
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = dp(3);
        col.addView(v, vLp);

        parent.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return v;
    }

    private LinearLayout buildControlCard() {
        controlCard = buildCard();

        // Card header: WebUI sparkle icon + title + circular ? + live status
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleLeft = new LinearLayout(this);
        titleLeft.setOrientation(LinearLayout.HORIZONTAL);
        titleLeft.setGravity(Gravity.CENTER_VERTICAL);

        ctlTitleIcon = new CardIconView(this, CardIconView.SPARKLE, pal.accent);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        icLp.rightMargin = dp(8);
        titleLeft.addView(ctlTitleIcon, icLp);

        ctlTitleText = new TextView(this);
        ctlTitleText.setText("动态模式");
        ctlTitleText.setTextColor(pal.ink);
        ctlTitleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        ctlTitleText.setTypeface(Typeface.DEFAULT_BOLD);
        titleLeft.addView(ctlTitleText);

        TextView helpBtn = buildHelpBtn(this::showPpsHelp);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(19), dp(19));
        hLp.leftMargin = dp(8);
        titleLeft.addView(helpBtn, hLp);

        head.addView(titleLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ctlStatusText = new TextView(this);
        ctlStatusText.setText("读取中");
        ctlStatusText.setTextColor(pal.muted);
        ctlStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ctlStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(ctlStatusText);
        controlCard.addView(head);
        MotionFx.expandTouchTarget(controlCard, helpBtn, 48);

        // Unified Engine Switcher with fluid sliding pill (STRICTLY GONE when cap_dtbo == 0!)
        engineTabBar = new MotionFx.SlidingSegmentTray(this, 11f, true);
        engineTabBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        engineTabBar.setBackground(roundedBox(pal.inset, 15));
        engineTabBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams tabBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        tabBarLp.topMargin = dp(14);
        controlCard.addView(engineTabBar, tabBarLp);

        tabDynBtn = buildEngineTabItem("动态模式", false);
        tabDynDot = tabDynBtn.getChildAt(0);
        tabDynLabel = (TextView) tabDynBtn.getChildAt(1);
        LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tdLp.rightMargin = dp(2);
        tabDynBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            switchEngineTab(false);
        });
        MotionFx.attachPressFeedback(tabDynBtn, 0.96f);
        engineTabBar.addView(tabDynBtn, tdLp);

        tabDtboBtn = buildEngineTabItem("DTBO 模式", true);
        tabDtboDot = tabDtboBtn.getChildAt(0);
        tabDtboLabel = (TextView) tabDtboBtn.getChildAt(1);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tbLp.leftMargin = dp(2);
        tabDtboBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            switchEngineTab(true);
        });
        MotionFx.attachPressFeedback(tabDtboBtn, 0.96f);
        engineTabBar.addView(tabDtboBtn, tbLp);

        // ===== TAB A: DYNAMIC MODE PANE =====
        dynamicPane = new LinearLayout(this);
        dynamicPane.setOrientation(LinearLayout.VERTICAL);
        controlCard.addView(dynamicPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Compact single-layer .ko version/origin reboot banner (STRICTLY GONE when latest & matching)
        koRebootBanner = new LinearLayout(this);
        koRebootBanner.setOrientation(LinearLayout.HORIZONTAL);
        koRebootBanner.setGravity(Gravity.CENTER_VERTICAL);
        koRebootBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
        koRebootBanner.setBackground(roundedStrokeBox(pal.boostBg, pal.boostStroke, 14, 1));
        koRebootBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams krbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krbLp.topMargin = dp(12);
        dynamicPane.addView(koRebootBanner, krbLp);

        koRebootText = new TextView(this);
        koRebootText.setText("内核驱动非最新，请重启手机生效");
        koRebootText.setTextColor(pal.boostInk);
        koRebootText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        koRebootText.setTypeface(Typeface.DEFAULT_BOLD);
        koRebootText.setLineSpacing(dp(2.5f), 1.0f);
        LinearLayout.LayoutParams krtLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        krtLp.rightMargin = dp(10);
        koRebootBanner.addView(koRebootText, krtLp);

        koRebootBtn = new TextView(this);
        koRebootBtn.setText("立即重启");
        koRebootBtn.setTextColor(Color.WHITE);
        koRebootBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        koRebootBtn.setTypeface(Typeface.DEFAULT_BOLD);
        koRebootBtn.setGravity(Gravity.CENTER);
        koRebootBtn.setPadding(dp(11), 0, dp(11), 0);
        koRebootBtn.setBackground(roundedBox(pal.boostSwitch, 9));
        MotionFx.attachPressFeedback(koRebootBtn, 0.94f);
        koRebootBanner.addView(koRebootBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        ctlNotice = new TextView(this);
        ctlNotice.setTextColor(pal.muted);
        ctlNotice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        ctlNotice.setLineSpacing(dp(4), 1.0f);
        ctlNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = dp(12);
        dynamicPane.addView(ctlNotice, nLp);

        ctlActionBtn = new TextView(this);
        ctlActionBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        ctlActionBtn.setTypeface(Typeface.DEFAULT_BOLD);
        ctlActionBtn.setGravity(Gravity.CENTER);
        ctlActionBtn.setVisibility(View.GONE);
        MotionFx.attachPressFeedback(ctlActionBtn, 0.96f);
        LinearLayout.LayoutParams actBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        actBtnLp.topMargin = dp(12);
        dynamicPane.addView(ctlActionBtn, actBtnLp);

        ctlBody = new LinearLayout(this);
        ctlBody.setOrientation(LinearLayout.VERTICAL);
        dynamicPane.addView(ctlBody, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Mode A1: PJX110 Discrete (原厂 / 33W / 55W + WebUI .boost-group 3-tier boost box)
        discreteGroup = new LinearLayout(this);
        discreteGroup.setOrientation(LinearLayout.VERTICAL);

        LinearLayout discRow = new LinearLayout(this);
        discRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = dp(14);
        discRow.setLayoutParams(drLp);

        discBtn0 = buildTileBtn("原厂", "", 0, dp(4), 74, () -> {
            if (!busy) runMutation("disable", "", "", "已切换原厂");
        });
        discBtn33 = buildTileBtn("33W", "11 V / 3 A", dp(4), dp(4), 74, () -> {
            if (!busy) runMutation("apply", "33", "", "已切换 33W");
        });
        discBtn55 = buildTileBtn("55W", "11 V / 5 A", dp(4), 0, 74, () -> {
            if (!busy) runMutation("apply", "55", "", "已切换 55W");
        });
        discRow.addView(discBtn0.box);
        discRow.addView(discBtn33.box);
        discRow.addView(discBtn55.box);
        discreteGroup.addView(discRow);

        boost3Section = new LinearLayout(this);
        boost3Section.setOrientation(LinearLayout.VERTICAL);
        boost3Section.setPadding(dp(12), dp(10), dp(12), dp(12));
        boost3Section.setBackground(roundedBox(pal.inset, 15));
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b3Lp.topMargin = dp(12);
        boost3Section.setLayoutParams(b3Lp);

        LinearLayout bHead = new LinearLayout(this);
        bHead.setOrientation(LinearLayout.HORIZONTAL);
        bHead.setGravity(Gravity.CENTER_VERTICAL);

        boost3Icon = new CardIconView(this, CardIconView.FLAME, pal.muted);
        LinearLayout.LayoutParams fiLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        fiLp.rightMargin = dp(8);
        bHead.addView(boost3Icon, fiLp);

        boost3Label = new TextView(this);
        boost3Label.setText("充电加速");
        boost3Label.setTextColor(pal.ink);
        boost3Label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        boost3Label.setTypeface(Typeface.DEFAULT_BOLD);
        bHead.addView(boost3Label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boost3Badge = new TextView(this);
        boost3Badge.setText("关闭");
        boost3Badge.setTextColor(pal.muted);
        boost3Badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        boost3Badge.setTypeface(Typeface.DEFAULT_BOLD);
        bHead.addView(boost3Badge);
        boost3Section.addView(bHead);

        boost3Tray = new MotionFx.SlidingSegmentTray(this, 9f, true);
        boost3Tray.setPadding(dp(3), dp(3), dp(3), dp(3));
        boost3Tray.setBackground(roundedBox(pal.boostTrack, 12));
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(8);
        boost3Tray.setLayoutParams(brLp);

        boost3Btn0 = buildBoost3Btn("关闭", 0, 0, dp(2));
        boost3Btn1 = buildBoost3Btn("均衡加速", 1, dp(2), dp(2));
        boost3Btn2 = buildBoost3Btn("极速", 2, dp(2), 0);
        boost3Tray.addView(boost3Btn0);
        boost3Tray.addView(boost3Btn1);
        boost3Tray.addView(boost3Btn2);
        boost3Section.addView(boost3Tray);

        discreteGroup.addView(boost3Section);
        ctlBody.addView(discreteGroup);

        // Mode A2: OPD2407 Slider (18..55W)
        sliderGroup = new LinearLayout(this);
        sliderGroup.setOrientation(LinearLayout.VERTICAL);
        sliderGroup.setVisibility(View.GONE);

        LinearLayout segRow = new LinearLayout(this);
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(14);
        segRow.setLayoutParams(srLp);
        seg33 = buildTileBtn("33W", "", 0, dp(4), 52, () -> { if (!busy) { userTouchedWatt = true; syncSliderUi(33); } });
        seg45 = buildTileBtn("45W", "", dp(4), dp(4), 52, () -> { if (!busy) { userTouchedWatt = true; syncSliderUi(45); } });
        seg55 = buildTileBtn("55W", "", dp(4), 0, 52, () -> { if (!busy) { userTouchedWatt = true; syncSliderUi(55); } });
        segRow.addView(seg33.box);
        segRow.addView(seg45.box);
        segRow.addView(seg55.box);
        sliderGroup.addView(segRow);

        LinearLayout sHead = new LinearLayout(this);
        sHead.setOrientation(LinearLayout.HORIZONTAL);
        sHead.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = dp(14);
        sHead.setLayoutParams(shLp);

        TextView sLbl = new TextView(this);
        sLbl.setText("功率上限 (18–55W)");
        sLbl.setTextColor(pal.muted);
        sLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sHead.addView(sLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sliderReadout = new TextView(this);
        sliderReadout.setText("55 W");
        sliderReadout.setTextColor(pal.accent);
        sliderReadout.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        sliderReadout.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        sHead.addView(sliderReadout);
        sliderGroup.addView(sHead);

        wattSeek = new SeekBar(this);
        wattSeek.setMax(SLIDER_MAX_W - SLIDER_MIN_W);
        wattSeek.setProgress(selectedWatt - SLIDER_MIN_W);
        stylePrecisionSlider(wattSeek);
        wattSeek.setOnSeekBarChangeListener(new WattSeekListener(this));
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        skLp.topMargin = dp(8);
        skLp.bottomMargin = dp(12);
        sliderGroup.addView(wattSeek, skLp);

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);

        applyBtn = new TextView(this);
        applyBtn.setText("应用设置");
        applyBtn.setTextColor(Color.WHITE);
        applyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        applyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setBackground(roundedBox(pal.blue, 12));
        applyBtn.setOnClickListener(v -> {
            MotionFx.hapticConfirm(v);
            runMutation("apply", String.valueOf(selectedWatt), "", "已应用 " + selectedWatt + "W");
        });
        MotionFx.attachPressFeedback(applyBtn, 0.96f);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        aLp.rightMargin = dp(5);
        actRow.addView(applyBtn, aLp);

        disableBtn = new TextView(this);
        disableBtn.setText("还原原厂");
        disableBtn.setTextColor(pal.ink);
        disableBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        disableBtn.setTypeface(Typeface.DEFAULT_BOLD);
        disableBtn.setGravity(Gravity.CENTER);
        disableBtn.setBackground(roundedBox(pal.inset, 12));
        disableBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            runMutation("disable", "", "", "已还原原厂");
        });
        MotionFx.attachPressFeedback(disableBtn, 0.96f);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(dp(112), dp(44));
        dsLp.leftMargin = dp(5);
        actRow.addView(disableBtn, dsLp);

        sliderGroup.addView(actRow);
        ctlBody.addView(sliderGroup);

        // Switches section (WebUI .zf-switches)
        switchDivider = new View(this);
        switchDivider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8)));
        ctlBody.addView(switchDivider);

        boost2Row = addToggleRow(ctlBody, "充电加速", checked ->
                runMutation("set_boost", checked ? "1" : "0", "", checked ? "已开启充电加速" : "已关闭充电加速"));
        boost2Row.row.setVisibility(View.GONE);

        autoBootRow = addToggleRow(ctlBody, "开机自动应用", checked ->
                runMutation("set_autoboot", checked ? "1" : "0", "", checked ? "已开启开机自动应用" : "已关闭开机自动应用"));

        ppsFirstRow = addToggleRow(ctlBody, "PPS 优先于 UFCS", checked ->
                runMutation("set_pps_first", checked ? "1" : "0", "", checked ? "已开启 PPS 优先" : "已关闭 PPS 优先"));

        // ===== TAB B: DTBO MODE PANE (KSU MODULE LINKED ONLY) =====
        dtboPane = new LinearLayout(this);
        dtboPane.setOrientation(LinearLayout.VERTICAL);
        dtboPane.setVisibility(View.GONE);
        controlCard.addView(dtboPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Sub-row: WebUI .modes segmented tray [ 全分区 | 补丁模式 ]  <--->  槽位 B
        LinearLayout dtSubRow = new LinearLayout(this);
        dtSubRow.setOrientation(LinearLayout.HORIZONTAL);
        dtSubRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams dsrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dsrLp.topMargin = dp(12);
        dtSubRow.setLayoutParams(dsrLp);

        dtboModeChips = new MotionFx.SlidingSegmentTray(this, 9f, true);
        dtboModeChips.setPadding(dp(3), dp(3), dp(3), dp(3));
        dtboModeChips.setBackground(roundedBox(pal.inset, 12));

        dtboFullBtn = new TextView(this);
        dtboFullBtn.setText("全分区");
        dtboFullBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboFullBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboFullBtn.setGravity(Gravity.CENTER);
        dtboFullBtn.setPadding(dp(12), 0, dp(12), 0);
        dtboFullBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            onDtboFullClicked();
        });
        MotionFx.attachPressFeedback(dtboFullBtn, 0.95f);
        LinearLayout.LayoutParams dfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        dfLp.rightMargin = dp(3);
        dtboModeChips.addView(dtboFullBtn, dfLp);

        dtboPatchBtn = new TextView(this);
        dtboPatchBtn.setText("补丁模式");
        dtboPatchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboPatchBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboPatchBtn.setGravity(Gravity.CENTER);
        dtboPatchBtn.setPadding(dp(12), 0, dp(12), 0);
        dtboPatchBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            onDtboPatchClicked();
        });
        MotionFx.attachPressFeedback(dtboPatchBtn, 0.95f);
        dtboModeChips.addView(dtboPatchBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));

        dtSubRow.addView(dtboModeChips, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View dtSpacer = new View(this);
        dtSubRow.addView(dtSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        dtboSlotBadge = new TextView(this);
        dtboSlotBadge.setText("槽位 —");
        dtboSlotBadge.setTextColor(pal.muted);
        dtboSlotBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        dtboSlotBadge.setTypeface(Typeface.DEFAULT_BOLD);
        dtboSlotBadge.setGravity(Gravity.CENTER);
        dtSubRow.addView(dtboSlotBadge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dtboPane.addView(dtSubRow);

        // Amber pending reboot banner (WebUI boost palette)
        dtboRebootBanner = new LinearLayout(this);
        dtboRebootBanner.setOrientation(LinearLayout.HORIZONTAL);
        dtboRebootBanner.setGravity(Gravity.CENTER_VERTICAL);
        dtboRebootBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
        dtboRebootBanner.setBackground(roundedStrokeBox(pal.boostBg, pal.boostStroke, 14, 1));
        dtboRebootBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = dp(12);
        dtboPane.addView(dtboRebootBanner, rbLp);

        dtboRebootText = new TextView(this);
        dtboRebootText.setText("已写入，重启后生效");
        dtboRebootText.setTextColor(pal.boostInk);
        dtboRebootText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboRebootText.setTypeface(Typeface.DEFAULT_BOLD);
        dtboRebootBanner.addView(dtboRebootText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        dtboRebootBtn = new TextView(this);
        dtboRebootBtn.setText("立即重启");
        dtboRebootBtn.setTextColor(Color.WHITE);
        dtboRebootBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        dtboRebootBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboRebootBtn.setGravity(Gravity.CENTER);
        dtboRebootBtn.setPadding(dp(12), 0, dp(12), 0);
        dtboRebootBtn.setBackground(roundedBox(pal.boostSwitch, 9));
        dtboRebootBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            confirmReboot();
        });
        MotionFx.attachPressFeedback(dtboRebootBtn, 0.94f);
        dtboRebootBanner.addView(dtboRebootBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        // DTBO status/error hint text
        dtboHintText = new TextView(this);
        dtboHintText.setTextColor(pal.muted);
        dtboHintText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dtboHintText.setLineSpacing(dp(4), 1.0f);
        dtboHintText.setVisibility(View.GONE);
        LinearLayout.LayoutParams dhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dhLp.topMargin = dp(10);
        dtboPane.addView(dtboHintText, dhLp);

        // Verify error recovery row (WebUI .secondary buttons)
        dtboErrTools = new LinearLayout(this);
        dtboErrTools.setOrientation(LinearLayout.HORIZONTAL);
        dtboErrTools.setVisibility(View.GONE);
        LinearLayout.LayoutParams detLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        detLp.topMargin = dp(12);
        dtboPane.addView(dtboErrTools, detLp);

        dtboErrVerifyBtn = new TextView(this);
        dtboErrVerifyBtn.setText("重新校验 DTBO");
        dtboErrVerifyBtn.setTextColor(pal.accent);
        dtboErrVerifyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dtboErrVerifyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboErrVerifyBtn.setGravity(Gravity.CENTER);
        dtboErrVerifyBtn.setBackground(roundedBox(pal.tint, 12));
        dtboErrVerifyBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            fetchDtboStatus(false);
        });
        MotionFx.attachPressFeedback(dtboErrVerifyBtn, 0.96f);
        LinearLayout.LayoutParams evLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        evLp.rightMargin = dp(4);
        dtboErrTools.addView(dtboErrVerifyBtn, evLp);

        dtboErrRescueBtn = new TextView(this);
        dtboErrRescueBtn.setText("启动失败恢复");
        dtboErrRescueBtn.setTextColor(pal.accent);
        dtboErrRescueBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dtboErrRescueBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboErrRescueBtn.setGravity(Gravity.CENTER);
        dtboErrRescueBtn.setBackground(roundedBox(pal.tint, 12));
        dtboErrRescueBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            showRescueDialog();
        });
        MotionFx.attachPressFeedback(dtboErrRescueBtn, 0.96f);
        LinearLayout.LayoutParams erLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        erLp.leftMargin = dp(4);
        dtboErrTools.addView(dtboErrRescueBtn, erLp);

        // Normal DTBO tiles + bottom utility row
        dtboNormalWrap = new LinearLayout(this);
        dtboNormalWrap.setOrientation(LinearLayout.VERTICAL);
        dtboPane.addView(dtboNormalWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout dtTiles = new LinearLayout(this);
        dtTiles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dttLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dttLp.topMargin = dp(14);
        dtTiles.setLayoutParams(dttLp);

        dtboBtn0 = buildTileBtn("原厂", "", 0, dp(4), 74, () -> confirmDtboProfile("stock"));
        dtboBtn33 = buildTileBtn("33W", "11 V / 3 A", dp(4), dp(4), 74, () -> confirmDtboProfile("pps33"));
        dtboBtn55 = buildTileBtn("55W", "11 V / 5 A", dp(4), 0, 74, () -> confirmDtboProfile("pps55"));
        dtTiles.addView(dtboBtn0.box);
        dtTiles.addView(dtboBtn33.box);
        dtTiles.addView(dtboBtn55.box);
        dtboNormalWrap.addView(dtTiles);

        LinearLayout dtFoot = new LinearLayout(this);
        dtFoot.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dtfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dtfLp.topMargin = dp(12);
        dtFoot.setLayoutParams(dtfLp);

        dtboVerifyBtn = new TextView(this);
        dtboVerifyBtn.setText("校验 DTBO");
        dtboVerifyBtn.setTextColor(pal.accent);
        dtboVerifyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dtboVerifyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboVerifyBtn.setGravity(Gravity.CENTER);
        dtboVerifyBtn.setBackground(roundedBox(pal.tint, 12));
        dtboVerifyBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            fetchDtboStatus(false);
        });
        MotionFx.attachPressFeedback(dtboVerifyBtn, 0.96f);
        LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        dvLp.rightMargin = dp(4);
        dtFoot.addView(dtboVerifyBtn, dvLp);

        dtboRescueBtn = new TextView(this);
        dtboRescueBtn.setText("启动失败恢复");
        dtboRescueBtn.setTextColor(pal.accent);
        dtboRescueBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dtboRescueBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboRescueBtn.setGravity(Gravity.CENTER);
        dtboRescueBtn.setBackground(roundedBox(pal.tint, 12));
        dtboRescueBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            showRescueDialog();
        });
        MotionFx.attachPressFeedback(dtboRescueBtn, 0.96f);
        LinearLayout.LayoutParams drsLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        drsLp.leftMargin = dp(4);
        dtFoot.addView(dtboRescueBtn, drsLp);

        dtboNormalWrap.addView(dtFoot);

        return controlCard;
    }

    private LinearLayout buildEngineTabItem(String label, boolean isDtbo) {
        LinearLayout tab = new LinearLayout(this);
        tab.setOrientation(LinearLayout.HORIZONTAL);
        tab.setGravity(Gravity.CENTER);

        View dot = new View(this);
        GradientDrawable dBg = new GradientDrawable();
        dBg.setShape(GradientDrawable.OVAL);
        dBg.setColor(pal.green);
        dot.setBackground(dBg);
        dot.setVisibility(View.GONE);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dLp.rightMargin = dp(6);
        tab.addView(dot, dLp);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(pal.muted);
        tab.addView(tv);
        return tab;
    }

    private void switchEngineTab(boolean toDtbo) {
        if (!currentCapDtbo) toDtbo = false;
        boolean changed = (activeTabDtbo != toDtbo);
        userSelectedTab = true;
        activeTabDtbo = toDtbo;
        if (changed) {
            if (dynamicPane != null) {
                dynamicPane.animate().cancel();
                dynamicPane.setAlpha(1f);
                dynamicPane.setTranslationX(0f);
            }
            if (dtboPane != null) {
                dtboPane.animate().cancel();
                dtboPane.setAlpha(1f);
                dtboPane.setTranslationX(0f);
            }
            MotionFx.beginCardTransition(controlCard, 230L);
        }
        if (toDtbo && lastDtbo == null && !dtboBusy) {
            fetchDtboStatus(false);
        }
        if (lastStatus != null) {
            renderStatus(lastStatus, lastViaDaemon);
        } else {
            renderEngineTabs(false);
        }
        if (changed && MotionFx.animatorsEnabled()) {
            View pane = toDtbo ? dtboPane : dynamicPane;
            if (pane != null) {
                float shift = toDtbo ? dp(10f) : -dp(10f);
                pane.animate().cancel();
                pane.setAlpha(0f);
                pane.setTranslationX(shift);
                pane.animate()
                        .alpha(1f)
                        .translationX(0f)
                        .setDuration(210L)
                        .setInterpolator(MotionFx.EASE_OUT)
                        .start();
            }
        }
    }

    private void stylePrecisionSlider(SeekBar sb) {
        GradientDrawable trackBg = roundedBox(pal.inset, 3);
        GradientDrawable trackFg = roundedBox(pal.blue, 3);
        ClipDrawable clip = new ClipDrawable(trackFg, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[]{trackBg, clip});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        sb.setProgressDrawable(ld);

        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(dp(18), dp(18));
        thumb.setColor(Color.WHITE);
        thumb.setStroke(dp(2.5f), pal.blue);
        sb.setThumb(thumb);
        sb.setSplitTrack(false);
    }

    private LinearLayout buildUfcsCard() {
        ufcsCard = buildCard();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = dp(6);
        head.setLayoutParams(hLp);

        LinearLayout titleLeft = new LinearLayout(this);
        titleLeft.setOrientation(LinearLayout.HORIZONTAL);
        titleLeft.setGravity(Gravity.CENTER_VERTICAL);

        ufcsTitleIcon = new CardIconView(this, CardIconView.PLUG, pal.accent);
        LinearLayout.LayoutParams uiLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        uiLp.rightMargin = dp(8);
        titleLeft.addView(ufcsTitleIcon, uiLp);

        TextView title = new TextView(this);
        title.setText("UFCS 协议");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleLeft.addView(title);

        TextView helpBtn = buildHelpBtn(this::showUfcsHelp);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(dp(19), dp(19));
        hbLp.leftMargin = dp(8);
        titleLeft.addView(helpBtn, hbLp);

        head.addView(titleLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ufcsStatusText = new TextView(this);
        ufcsStatusText.setText("默认");
        ufcsStatusText.setTextColor(pal.muted);
        ufcsStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ufcsStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(ufcsStatusText);
        ufcsCard.addView(head);
        MotionFx.expandTouchTarget(ufcsCard, helpBtn, 48);

        ufcsRow = addToggleRow(ufcsCard, "关闭 UFCS", checked -> {
            boolean keepBoot = checked && ufcsBootRow.toggle.isChecked();
            runMutation("set_ufcs", checked ? "1" : "0", keepBoot ? "1" : "0",
                    checked ? "已关闭 UFCS" : "已恢复默认 UFCS");
        });

        ufcsBootRow = addToggleRow(ufcsCard, "重启后保持关闭", checked ->
                runMutation("set_ufcs", "1", checked ? "1" : "0",
                        checked ? "重启后将保持关闭 UFCS" : "已取消重启保持"));
        ufcsBootRow.row.setVisibility(View.GONE);

        return ufcsCard;
    }

    private void handleKeepAliveToggle(boolean checked) {
        if (checked && Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 201);
            }
        }
        ChargeMonitorService.setEnabled(this, checked);
        renderSettingsState();
        if (checked) {
            if (!ChargeMonitorService.isBatteryOptimizationIgnored(this)) {
                ChargeMonitorService.requestIgnoreBatteryOptimization(this);
            } else if (ChargeMonitorService.isColorOsDevice(this) && ChargeMonitorService.getColorOsBgAllowed() != 1) {
                showColorOsUnfreezeDialog();
            } else {
                showFloatingToast("ok", "已开启后台保活记录");
            }
        } else {
            showFloatingToast("ok", "已关闭后台保活");
        }
    }

    private void showColorOsUnfreezeDialog() {
        OnePpsDialog.of(this, pal)
                .title("防止 ColorOS 息屏冻结")
                .bullet("ColorOS 墓碑会在退后台 5 秒后冻结进程，导致息屏断数据", OnePpsDialog.TONE_AMBER)
                .bullet("在应用详情进入「耗电管理 → 完全允许后台行为」即可彻底解除", OnePpsDialog.TONE_ACCENT)
                .negative("稍后", null)
                .positive("前往设置", () -> ChargeMonitorService.openAppPowerSettings(this))
                .show();
    }

    private void showArchiveLimitDialog() {
        if (scopeStore == null) return;
        final int current = scopeStore.getMaxArchives();
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = dp(10);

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

        final int[] vals = {10, 20, 30, 50, 100};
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
                .title("历史存档上限")
                .subtitle("1–200 次，超出自动淘汰最早记录")
                .customView(wrap)
                .negative("取消", null)
                .positive("保存", () -> {
                    int parsed = parseIntOr(input.getText().toString().trim(), current);
                    int clamped = Math.max(ChargeArchiveStore.MIN_MAX_ARCHIVES,
                            Math.min(ChargeArchiveStore.MAX_MAX_ARCHIVES, parsed));
                    scopeStore.setMaxArchives(clamped);
                    if (batteryTabView != null) batteryTabView.refreshLimitDisplay();
                    renderSettingsState();
                    showFloatingToast("ok", "存档上限已设为 " + clamped + " 次");
                })
                .show();
    }

    private void showDtboInfoDialog() {
        if (!currentCapDtbo) return;
        OnePpsDialog dlg = OnePpsDialog.of(this, pal).title("DTBO 管理");
        if (lastDtbo != null && lastDtboState != null) {
            String fam = !isEmpty(lastDtbo.get("dtbo_family")) ? lastDtbo.get("dtbo_family") : "—";
            String sl = !isEmpty(lastDtbo.get("slot")) ? lastDtbo.get("slot") : "—";
            boolean conflict = "1".equals(lastDtbo.get("trusted_slot_conflict"));
            String sha = lastDtbo.get("sha256");
            String shortSha = (sha != null && sha.length() >= 16)
                    ? (sha.substring(0, 8) + "…" + sha.substring(sha.length() - 7)) : "—";
            boolean rOk = "1".equals(lastDtbo.get("rescue_ready"));
            String lastWr = lastDtbo.get("rescue_last_written_slot");
            String rTxt = rOk ? "已验证" : "写入前生成";
            if (!isEmpty(lastWr) && !"none".equals(lastWr)) rTxt += "（槽位 " + lastWr + "）";

            dlg.tagRow("固件槽位", OnePpsDialog.TONE_DEFAULT, fam + " · 槽位 " + sl)
                    .tagRow("管理模式", conflict ? OnePpsDialog.TONE_DANGER : OnePpsDialog.TONE_GREEN,
                            lastDtboState.modeLabel() + (conflict ? " · 槽位冲突" : " · 校验一致"))
                    .tagRow("SHA256", OnePpsDialog.TONE_DEFAULT, shortSha)
                    .tagRow("救援快照", rOk ? OnePpsDialog.TONE_GREEN : OnePpsDialog.TONE_AMBER, rTxt);
        } else {
            dlg.message(dtboBusy ? "正在校验 DTBO 状态…" : "点击下方进入充电页 DTBO 面板进行校验与管理。");
            if (!dtboBusy) fetchDtboStatus(true);
        }
        dlg.negative("启动失败恢复", this::showRescueDialog)
                .positive("前往 DTBO 面板", () -> {
                    selectTab(TAB_CHARGE);
                    switchEngineTab(true);
                })
                .show();
    }

    private void showLogsDialog() {
        ScrollView sv = new ScrollView(this);
        sv.setBackground(roundedBox(pal.logBg, 12));
        sv.setPadding(dp(12), dp(10), dp(12), dp(10));
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240)));

        TextView tv = new TextView(this);
        tv.setText(lastLogs.isEmpty() ? "正在读取运行日志…" : lastLogs);
        tv.setTextColor(pal.muted);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setLineSpacing(dp(3), 1.0f);
        tv.setTextIsSelectable(true);
        sv.addView(tv);

        dialogLogScroll = sv;
        dialogLogOutput = tv;

        Dialog dlg = OnePpsDialog.of(this, pal)
                .title("运行日志")
                .customView(sv)
                .negative("关闭", null)
                .positive("复制日志", this::copyLogs)
                .tertiary("刷新日志", this::fetchLogs)
                .show();
        dlg.setOnDismissListener(d -> {
            if (dialogLogOutput == tv) {
                dialogLogOutput = null;
                dialogLogScroll = null;
            }
        });
        fetchLogs();
    }

    private void renderSettingsState() {
        if (settingsTabView == null || pal == null) return;
        SettingsTabView.State st = new SettingsTabView.State();
        st.appVersion = appVersionName;
        String verTag = UpdateChecker.normalizeDisplayTag(appVersionName);

        String prefChannel = RootShell.getChannelMode(this);
        String chanSuffix = RootShell.CHANNEL_AUTO.equals(prefChannel) ? "（自动）" : "（固定）";

        if (lastDisconnected || lastStatus == null) {
            st.headerPill = verTag;
            st.channelLabel = lastDisconnected
                    ? ("未连接 · " + RootShell.channelModeLabel(prefChannel))
                    : "读取中";
            st.channelColor = lastDisconnected ? pal.amber : pal.accent;
            st.deviceFwLabel = Build.MODEL != null ? Build.MODEL : "Android";
            st.driverLabel = lastDisconnected ? "未连接" : "读取中";
            st.driverColor = pal.muted;
            st.driverClickable = false;
            st.showDtbo = false;
            st.showFuse = false;
        } else {
            Map<String, String> d = lastStatus;
            String adapter = d.get("adapter");
            if (adapter == null || adapter.isEmpty()) adapter = "generic";
            String model = d.get("model");
            if (model == null || model.isEmpty()) model = adapter.toUpperCase(Locale.US);
            String kver = d.get("kver");
            String shortKver = (kver != null && !kver.isEmpty()) ? kver.split("-")[0] : "--";
            String fwOrKver = cleanFirmwareLabel(adapter, d.get("matched_firmware"), shortKver);
            boolean isKsuActive = lastViaDaemon || "ksu_linked".equals(d.get("run_mode"));
            boolean capPps = "1".equals(d.get("cap_pps"));
            boolean capDtbo = "1".equals(d.get("cap_dtbo"));
            boolean fuseTripped = "1".equals(d.get("fuse_tripped"));

            if (isWideLayout()) {
                String friendly = friendlyDeviceName(adapter, model);
                st.headerPill = friendly.equalsIgnoreCase(model)
                        ? (model + " · " + verTag)
                        : (friendly + " · " + model + " · " + verTag);
            } else {
                st.headerPill = verTag;
            }

            st.channelLabel = (isKsuActive ? "KSU 联动" : "独立 Root") + chanSuffix;
            st.channelColor = pal.accent;
            st.deviceFwLabel = model + " · " + fwOrKver;
            st.driverLabel = lastDriverLabel;
            st.driverColor = lastDriverColor != 0 ? lastDriverColor : pal.muted;
            st.driverClickable = lastDriverAction != null;

            st.showDtbo = capDtbo;
            if (capDtbo) {
                if (lastDtbo != null && lastDtboState != null) {
                    String sl = !isEmpty(lastDtbo.get("slot")) ? lastDtbo.get("slot") : "—";
                    boolean conflict = "1".equals(lastDtbo.get("trusted_slot_conflict"));
                    st.dtboLabel = lastDtboState.modeLabel() + " · 槽位 " + sl;
                    st.dtboColor = conflict ? pal.danger : pal.muted;
                } else {
                    st.dtboLabel = dtboBusy ? "校验中…" : "点击查看";
                    st.dtboColor = pal.muted;
                }
            }

            st.showFuse = capPps;
            st.fuseTripped = fuseTripped;
        }

        st.keepAliveEnabled = ChargeMonitorService.isEnabled(this);
        boolean isColorOs = ChargeMonitorService.isColorOsDevice(this);
        boolean batIgnored = ChargeMonitorService.isBatteryOptimizationIgnored(this);
        boolean colorOsAllowed = ChargeMonitorService.getColorOsBgAllowed() == 1;
        st.showUnfreezeRow = isColorOs || !batIgnored;
        if (isColorOs) {
            st.unfreezeTitle = "ColorOS 防冻结设置";
            st.unfreezeAllowed = batIgnored && colorOsAllowed;
            st.unfreezeBadge = st.unfreezeAllowed ? "已放行" : "去设置";
        } else {
            st.unfreezeTitle = "电池优化白名单";
            st.unfreezeAllowed = batIgnored;
            st.unfreezeBadge = batIgnored ? "已放行" : "去设置";
        }

        st.maxArchives = scopeStore != null ? scopeStore.getMaxArchives() : ChargeArchiveStore.DEFAULT_MAX_ARCHIVES;
        st.themeMode = ThemePalette.getThemeMode(this);
        st.diagExporting = diagExporting;
        st.updateChecking = updateChecking;
        st.hasUpdate = availableUpdate != null && availableUpdate.hasUpdate;
        st.latestUpdateTag = st.hasUpdate ? availableUpdate.latestTag : "";

        settingsTabView.render(st);
    }

    private String resolveAppVersionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (pi != null && pi.versionName != null && !pi.versionName.trim().isEmpty()) {
                return pi.versionName.trim();
            }
        } catch (Exception ignored) {}
        return "1.2.9";
    }

    private void showDiagConfirmDialog() {
        if (diagExporting) {
            showFloatingToast("warn", "正在采集中，请稍候");
            return;
        }
        final boolean[] includeCurves = new boolean[]{true};

        LinearLayout curveCard = new LinearLayout(this);
        curveCard.setOrientation(LinearLayout.HORIZONTAL);
        curveCard.setGravity(Gravity.CENTER_VERTICAL);
        curveCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        curveCard.setBackground(roundedBox(pal.inset, 14));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("附带最近充/放电曲线");
        tvTitle.setTextColor(pal.ink);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText("含实时与最近 2 条归档，便于定位掉功率");
        tvSub.setTextColor(pal.muted);
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.4f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        texts.addView(tvSub, sLp);

        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.rightMargin = dp(10);
        curveCard.addView(texts, tLp);

        NativeSwitch curveSw = new NativeSwitch(this, pal, dp(46), dp(27), dp(21), dp(3), "附带最近充/放电曲线");
        curveSw.setChecked(true);
        View.OnClickListener toggleCurve = v -> {
            MotionFx.hapticTick(v);
            includeCurves[0] = !includeCurves[0];
            curveSw.setChecked(includeCurves[0]);
        };
        curveSw.setOnClickListener(toggleCurve);
        curveCard.setOnClickListener(toggleCurve);
        curveCard.addView(curveSw);

        OnePpsDialog.of(this, pal)
                .title("导出诊断包")
                .bullet("采集内核驱动、投票器、dmesg、协议广播与运行日志", OnePpsDialog.TONE_ACCENT)
                .bullet("已自动脱敏，不含序列号、IMEI 或第三方应用信息", OnePpsDialog.TONE_GREEN)
                .customView(curveCard)
                .negative("取消", null)
                .positive("开始采集", () -> startDiagnosticExport(includeCurves[0]))
                .show();
    }

    private void startDiagnosticExport(boolean includeCurves) {
        if (diagExporting || updateExecutor == null) return;
        diagExporting = true;
        renderSettingsState();
        showFloatingToast("ok", "正在采集诊断信息…");
        final Context appCtx = getApplicationContext();
        updateExecutor.execute(() -> {
            DiagnosticExporter.BundleResult res = DiagnosticExporter.export(appCtx, includeCurves);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                diagExporting = false;
                renderSettingsState();
                if (!res.ok) {
                    showFloatingToast("err", res.error.isEmpty() ? "导出诊断包失败" : res.error);
                    return;
                }
                showDiagResultDialog(res);
            });
        });
    }

    private void showDiagResultDialog(DiagnosticExporter.BundleResult res) {
        if (res == null || isFinishing() || isDestroyed()) return;
        OnePpsDialog dlg = OnePpsDialog.of(this, pal)
                .badge(res.levelLabel + " · " + res.formattedSize(), res.levelTone)
                .title("诊断包已就绪")
                .subtitle(res.fileName);

        int shown = 0;
        for (DiagnosticExporter.Finding f : res.findings) {
            if (shown >= 4) break;
            int tone = f.severity == DiagnosticExporter.SEV_ERR
                    ? OnePpsDialog.TONE_DANGER
                    : (f.severity == DiagnosticExporter.SEV_WARN ? OnePpsDialog.TONE_AMBER : OnePpsDialog.TONE_GREEN);
            dlg.tagRow(f.severityTag(), tone, f.message);
            shown++;
        }

        dlg.negative("保存到下载", () -> saveDiagBundleToDownloads(res))
                .positive("直接分享", () -> shareDiagBundle(res))
                .tertiary("复制精简摘要", () -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("OnePPS Diag", res.compactSummaryText));
                        showFloatingToast("ok", "诊断摘要已复制");
                    }
                })
                .show();
    }

    private void saveDiagBundleToDownloads(DiagnosticExporter.BundleResult res) {
        final Context appCtx = getApplicationContext();
        updateExecutor.execute(() -> {
            try {
                DiagnosticExporter.saveToDownloads(appCtx, res.zipFile, res.fileName);
                mainHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showFloatingToast("ok", "已保存至 Download/OnePPS/" + res.fileName);
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showFloatingToast("err", "保存失败：" + e.getMessage());
                    }
                });
            }
        });
    }

    private void shareDiagBundle(DiagnosticExporter.BundleResult res) {
        try {
            Intent share = DiagnosticExporter.buildShareIntent(this, res.zipFile, res.compactSummaryText);
            startActivity(share);
        } catch (Exception e) {
            showFloatingToast("err", "无法拉起分享面板，已改为保存到下载");
            saveDiagBundleToDownloads(res);
        }
    }

    private void renderUpdateState() {
        renderNavBar();
        renderSettingsState();
    }

    private void checkForUpdates(boolean manual) {
        if (updateChecking || updateExecutor == null) return;
        updateChecking = true;
        if (manual) {
            renderUpdateState();
        }
        final String curVer = appVersionName;
        updateExecutor.execute(() -> {
            UpdateChecker.CheckResult res = UpdateChecker.checkLatest(curVer);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                updateChecking = false;
                if (!res.ok) {
                    renderUpdateState();
                    if (manual) {
                        showFloatingToast("err", "检查更新失败，请检查网络");
                    }
                    return;
                }
                if (res.hasUpdate) {
                    availableUpdate = res;
                    renderUpdateState();
                    if (manual) {
                        showUpdateDialog(res, false);
                    } else if (!startupUpdatePrompted) {
                        SharedPreferences sp = getSharedPreferences(PREF_UPDATE, MODE_PRIVATE);
                        String ignoredTag = sp.getString(KEY_IGNORED_TAG, "");
                        if (!res.latestTag.equals(ignoredTag)) {
                            startupUpdatePrompted = true;
                            showUpdateDialog(res, true);
                        }
                    }
                } else {
                    availableUpdate = null;
                    renderUpdateState();
                    if (manual) {
                        showFloatingToast("ok", "已是最新版本 (" + res.currentVersion + ")");
                    }
                }
            });
        });
    }

    private void showUpdateDialog(UpdateChecker.CheckResult info, boolean allowIgnore) {
        if (info == null || isFinishing() || isDestroyed()) return;
        OnePpsDialog dlg = OnePpsDialog.of(this, pal)
                .badge(info.currentVersion + " → " + info.latestTag, OnePpsDialog.TONE_ACCENT)
                .title("发现新版本");

        if (info.notes != null && !info.notes.isEmpty()) {
            String[] lines = info.notes.split("\n");
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("【") && line.endsWith("】") && line.length() > 2) {
                    dlg.section(line.substring(1, line.length() - 1));
                } else if (line.startsWith("• ")) {
                    dlg.bullet(line.substring(2).trim(), OnePpsDialog.TONE_ACCENT);
                } else {
                    dlg.bullet(line, OnePpsDialog.TONE_DEFAULT);
                }
            }
        } else {
            dlg.message("新版本已发布，前往下载安装包。");
        }

        dlg.negative("稍后", null)
                .positive("前往下载", () -> openReleaseUrl(info.htmlUrl));
        if (allowIgnore) {
            dlg.tertiary("忽略此版本", () -> {
                getSharedPreferences(PREF_UPDATE, MODE_PRIVATE)
                        .edit()
                        .putString(KEY_IGNORED_TAG, info.latestTag)
                        .apply();
                showFloatingToast("ok", "已忽略 " + info.latestTag + " 提醒");
            });
        }
        dlg.show();
    }

    private void openQqGroup() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(QQ_GROUP_URL));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            copyQqGroupNumber("未找到 QQ 或浏览器，已复制群号 " + QQ_GROUP_NUMBER);
        }
    }

    private void copyQqGroupNumber(String toastMsg) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("OnePPS QQ Group", QQ_GROUP_NUMBER));
            showFloatingToast("ok", toastMsg);
        } else {
            showFloatingToast("err", "无法复制到剪贴板");
        }
    }

    private void openReleaseUrl(String url) {
        String target = (url != null && !url.isEmpty()) ? url : UpdateChecker.RELEASES_PAGE;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("OnePPS Release", target));
                showFloatingToast("warn", "未找到浏览器，已复制下载链接");
            } else {
                showFloatingToast("err", "无法打开浏览器");
            }
        }
    }

    private TileBtn buildTileBtn(String title, String sub, int leftM, int rightM, int heightDp, Runnable onClick) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(roundedBox(pal.inset, 15));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(heightDp), 1f);
        lp.leftMargin = leftM;
        lp.rightMargin = rightM;
        box.setLayoutParams(lp);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(pal.ink);
        tvT.setTextSize(TypedValue.COMPLEX_UNIT_SP, heightDp >= 60 ? 20 : 17);
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        tvT.setGravity(Gravity.CENTER);
        box.addView(tvT);

        TextView tvS = null;
        if (sub != null && !sub.isEmpty()) {
            tvS = new TextView(this);
            tvS.setText(sub);
            tvS.setTextColor(pal.muted);
            tvS.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            tvS.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(3);
            box.addView(tvS, sLp);
        }

        box.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            onClick.run();
        });
        MotionFx.attachPressFeedback(box, 0.95f);
        return new TileBtn(box, tvT, tvS, 15);
    }

    private TextView buildBoost3Btn(String label, int level, int leftM, int rightM) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(pal.muted);
        b.setBackground(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        lp.leftMargin = leftM;
        lp.rightMargin = rightM;
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            if (busy || dtboBusy) return;
            MotionFx.hapticTick(v);
            String msg = level == 2 ? "已切换极速" : (level == 1 ? "已切换均衡加速" : "已关闭充电加速");
            runMutation("set_boost", String.valueOf(level), "", msg);
        });
        MotionFx.attachPressFeedback(b, 0.95f);
        return b;
    }

    private ToggleRow addToggleRow(LinearLayout parent, String title, ToggleCallback cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(2);
        row.setLayoutParams(lp);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(pal.ink);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        NativeSwitch sw = new NativeSwitch(this, pal, dp(46), dp(27), dp(21), dp(3), title);
        View.OnClickListener toggleAction = v -> {
            if (busy || dtboBusy || !sw.isEnabled()) return;
            MotionFx.hapticTick(v);
            boolean next = !sw.isChecked();
            sw.setChecked(next);
            cb.onToggle(next);
        };
        sw.setOnClickListener(toggleAction);
        row.setOnClickListener(toggleAction);
        MotionFx.attachRowFeedback(row);
        row.addView(sw);

        parent.addView(row);
        return new ToggleRow(row, label, sw, pal);
    }

    private void syncSliderUi(int w) {
        selectedWatt = Math.max(SLIDER_MIN_W, Math.min(SLIDER_MAX_W, w));
        if (sliderReadout != null) {
            sliderReadout.setText(selectedWatt + " W");
        }
        if (wattSeek != null && wattSeek.getProgress() != selectedWatt - SLIDER_MIN_W) {
            wattSeek.setProgress(selectedWatt - SLIDER_MIN_W);
        }
        styleTile(seg33, selectedWatt == 33, true);
        styleTile(seg45, selectedWatt == 45, true);
        styleTile(seg55, selectedWatt == 55, true);
    }

    private void styleTile(TileBtn btn, boolean active, boolean clickable) {
        if (btn == null) return;
        boolean newlyActivated = active && !btn.wasActive;
        btn.wasActive = active;
        btn.box.setEnabled(clickable);
        btn.box.setSelected(active);
        MotionFx.animateAlpha(btn.box, (active || clickable) ? 1.0f : 0.48f, 180L);
        MotionFx.animateRoundedBg(btn.box, active ? pal.blue : pal.inset, 0, btn.radiusDp, 0f, 220L);
        MotionFx.animateTextColor(btn.title, active ? Color.WHITE : pal.ink, 200L);
        if (btn.sub != null) {
            MotionFx.animateTextColor(btn.sub, active ? Color.parseColor("#E6EDFF") : pal.muted, 200L);
        }
        if (newlyActivated) {
            MotionFx.microPopInward(btn.box);
        }
    }

    private void styleBoost3(TextView btn, boolean active, int level, boolean clickable) {
        if (btn == null) return;
        btn.setEnabled(clickable);
        btn.setSelected(active);
        btn.setBackground(null);
        btn.setElevation(0f);
        MotionFx.animateAlpha(btn, (active || clickable) ? 1.0f : 0.48f, 180L);
        int textCol = active ? (level == 0 ? pal.ink : Color.WHITE) : pal.muted;
        MotionFx.animateTextColor(btn, textCol, 200L);
    }

    private void showFloatingToast(String type, String msg) {
        if (msg == null || msg.isEmpty()) return;
        if (activeToast != null) {
            activeToast.cancel();
        }
        int duration = "err".equals(type) ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT;
        activeToast = Toast.makeText(this, msg, duration);
        activeToast.show();
    }

    private void setBusy(boolean v) {
        busy = v;
        boolean locked = busy || dtboBusy;
        float alpha = locked ? 0.55f : 1.0f;
        if (applyBtn != null) { applyBtn.setEnabled(!locked); applyBtn.setAlpha(alpha); }
        if (disableBtn != null) { disableBtn.setEnabled(!locked); disableBtn.setAlpha(alpha); }
        if (wattSeek != null) wattSeek.setEnabled(!locked);
        if (boost2Row != null) boost2Row.setEnabled(!locked);
        if (ppsFirstRow != null) ppsFirstRow.setEnabled(!locked);
        if (ufcsRow != null) ufcsRow.setEnabled(!locked);
        if (ufcsBootRow != null) ufcsBootRow.setEnabled(!locked);
        if (autoBootRow != null) autoBootRow.setEnabled(!locked);
        if (ctlActionBtn != null) { ctlActionBtn.setEnabled(!locked); ctlActionBtn.setAlpha(alpha); }
        if (koRebootBtn != null) { koRebootBtn.setEnabled(!locked); koRebootBtn.setAlpha(alpha); }
        if (currentCapDtbo && activeTabDtbo) {
            renderDtboPane();
        }
    }

    private void copyLogs() {
        if (lastLogs == null || lastLogs.isEmpty()) {
            fetchLogsAndCopy();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("OnePPS", lastLogs));
            showFloatingToast("ok", "运行日志已复制");
        }
    }

    private void fetchLogsAndCopy() {
        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, "logs", "");
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                applyLogResult(res);
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && !lastLogs.isEmpty()) {
                    cm.setPrimaryClip(ClipData.newPlainText("OnePPS", lastLogs));
                    showFloatingToast("ok", "运行日志已复制");
                }
            });
        });
    }

    // ---- DTBO Interactive Actions (strictly KSU module linked) ----

    private void onDtboFullClicked() {
        if (busy || dtboBusy || lastDtboState == null) return;
        if (lastDtboState.canSelectStatic) {
            OnePpsDialog.of(this, pal)
                    .title("使用全分区模式")
                    .message("校验当前槽原厂/33W/55W 内置镜像，不写入分区。")
                    .negative("取消", null)
                    .positive("确认", () -> runDtboAction("dtbo_mode", "select_static", "正在校验内置镜像…", "已切换全分区模式"))
                    .show();
        } else if (lastDtboState.canPromote) {
            OnePpsDialog.of(this, pal)
                    .title("切换全分区模式")
                    .message("重新生成并校验三个完整镜像，不写入分区。")
                    .negative("取消", null)
                    .positive("确认", () -> runDtboAction("dtbo_mode", "promote", "正在生成并校验全分区镜像…", "已切换全分区模式"))
                    .show();
        }
    }

    private void onDtboPatchClicked() {
        if (busy || dtboBusy || lastDtboState == null) return;
        if (lastDtboState.canEnable) {
            String msg = (lastDtboState.otaPatch ? "为 OTA 新原厂 DTBO " : "")
                    + "检测驱动、DTBO 与 AVB 并保存原厂救援快照，不写入分区。";
            OnePpsDialog.of(this, pal)
                    .title("启用补丁模式")
                    .message(msg)
                    .negative("取消", null)
                    .positive("启用", () -> runDtboAction("dtbo_mode", "enable", "正在检测补丁并备份原厂 DTBO…", "已启用补丁模式"))
                    .show();
        } else if (lastDtboState.canRecheck) {
            OnePpsDialog.of(this, pal)
                    .title("重新检测补丁")
                    .message("重新检测驱动、DTBO 与 AVB，不写入分区。")
                    .negative("取消", null)
                    .positive("检测", () -> runDtboAction("dtbo_mode", "recheck", "正在重新检测补丁…", "补丁检测完成"))
                    .show();
        }
    }

    private void confirmDtboProfile(String target) {
        if (busy || dtboBusy || lastDtboState == null || !lastDtboState.canProfile(target)) return;
        boolean stock = "stock".equals(target);
        String pLabel = dtboProfileLabel(target);
        String slot = (lastDtbo != null && !isEmpty(lastDtbo.get("slot"))) ? lastDtbo.get("slot") : "当前";
        String modeStr = "patch".equals(lastDtboState.mode) ? "补丁模式" : "全分区模式";

        OnePpsDialog dlg = OnePpsDialog.of(this, pal)
                .badge(modeStr + " · 槽位 " + slot, stock ? OnePpsDialog.TONE_ACCENT : OnePpsDialog.TONE_DANGER)
                .title(stock ? "恢复原厂 DTBO" : ("写入 " + pLabel + " DTBO"))
                .bullet("仅写活动槽位，保留 AVB 校验与原厂救援快照", OnePpsDialog.TONE_ACCENT)
                .bullet("写入完成后需重启生效", OnePpsDialog.TONE_GREEN);
        if ("pps55".equals(target)) {
            dlg.bullet("55W 需支持 5A PPS 的充电器与线材", OnePpsDialog.TONE_AMBER);
        }
        dlg.negative("取消", null)
                .positive(stock ? "恢复原厂" : "确认写入",
                        stock ? OnePpsDialog.TONE_ACCENT : OnePpsDialog.TONE_DANGER,
                        () -> runDtboFlash(target, slot, pLabel))
                .show();
    }

    private void confirmReboot() {
        if (busy || dtboBusy) return;
        OnePpsDialog.of(this, pal)
                .title("立即重启")
                .message("重启后新写入的 DTBO 将立即生效。")
                .negative("稍后", null)
                .positive("立即重启", OnePpsDialog.TONE_DANGER, () -> {
                    showFloatingToast("warn", "正在重启…");
                    final Context appCtx = getApplicationContext();
                    executor.execute(() -> RootShell.callCtl(appCtx, "reboot", ""));
                })
                .show();
    }

    private void confirmKoReboot(String reason) {
        if (busy || dtboBusy) return;
        String msg = !isEmpty(reason)
                ? (reason + "。\n重启后将释放当前内存驻留驱动，并由所选运行通道独立接管。")
                : "重启后将释放当前内存驻留驱动，并由所选运行通道独立接管。";
        OnePpsDialog.of(this, pal)
                .title("重启以生效驱动")
                .message(msg)
                .negative("稍后", null)
                .positive("立即重启", OnePpsDialog.TONE_DANGER, () -> {
                    showFloatingToast("warn", "正在重启…");
                    final Context appCtx = getApplicationContext();
                    executor.execute(() -> RootShell.callCtl(appCtx, "reboot", ""));
                })
                .show();
    }

    private void fetchDtboStatus(boolean silent) {
        if (!currentCapDtbo || dtboBusy) return;
        dtboBusy = true;
        dtboReadError = "";
        dtboPhase = "正在校验 DTBO…";
        renderDtboPane();
        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, "dtbo_status", "");
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                dtboBusy = false;
                dtboPhase = "";
                if (res.code != 0) {
                    lastDtbo = null;
                    lastDtboState = null;
                    Map<String, String> kvErr = RootShell.parseKv(res.stdout);
                    String em = !isEmpty(res.stderr) ? res.stderr.trim() : kvErr.get("message");
                    if (isEmpty(em)) em = (res.code == 124 || res.code == -124) ? "DTBO 校验超时，请重新校验。" : "DTBO 读取失败，请重新校验。";
                    dtboReadError = em;
                    if (!silent) showFloatingToast("err", em);
                } else {
                    lastDtbo = RootShell.parseKv(res.stdout);
                    lastDtboState = DtboState.from(lastDtbo);
                    dtboReadError = "";
                }
                if (lastStatus != null) {
                    renderStatus(lastStatus, lastViaDaemon);
                } else {
                    renderDtboPane();
                }
            });
        });
    }

    private void runDtboAction(String action, String arg, String phaseMsg, String okMsg) {
        if (busy || dtboBusy) return;
        dtboBusy = true;
        dtboPhase = phaseMsg;
        dtboReadError = "";
        renderDtboPane();
        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, action, arg);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "dtbo_status", "");
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                dtboBusy = false;
                dtboPhase = "";
                if (res.code == 0) {
                    showFloatingToast("ok", okMsg);
                } else {
                    String msg = !isEmpty(res.stderr) ? res.stderr.trim() : (!isEmpty(res.stdout) ? res.stdout.trim() : ("操作失败 (rc=" + res.code + ")"));
                    showFloatingToast("err", msg);
                }
                if (stRes != null && stRes.code == 0) {
                    lastDtbo = RootShell.parseKv(stRes.stdout);
                    lastDtboState = DtboState.from(lastDtbo);
                    dtboReadError = "";
                }
                if (lastStatus != null) {
                    renderStatus(lastStatus, lastViaDaemon);
                } else {
                    renderDtboPane();
                }
            });
        });
    }

    private void runDtboFlash(String target, String slot, String pLabel) {
        if (busy || dtboBusy) return;
        dtboBusy = true;
        dtboPhase = "正在写入并回读 DTBO，请勿重启…";
        dtboReadError = "";
        renderDtboPane();
        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, "dtbo_apply", target);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "dtbo_status", "");
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                dtboBusy = false;
                dtboPhase = "";
                if (res.code == 0) {
                    dtboNeedsReboot = true;
                    dtboPendingTargetLabel = "已写入槽位 " + slot + "（" + pLabel + "）";
                    showFloatingToast("ok", dtboPendingTargetLabel + "，请重启生效");
                } else {
                    String msg = !isEmpty(res.stderr) ? res.stderr.trim() : (!isEmpty(res.stdout) ? res.stdout.trim() : ("DTBO 写入失败 (rc=" + res.code + ")"));
                    showFloatingToast("err", msg);
                }
                if (stRes != null && stRes.code == 0) {
                    lastDtbo = RootShell.parseKv(stRes.stdout);
                    lastDtboState = DtboState.from(lastDtbo);
                    dtboReadError = "";
                }
                if (lastStatus != null) {
                    renderStatus(lastStatus, lastViaDaemon);
                } else {
                    renderDtboPane();
                }
            });
        });
    }

    // ---- Parsing Helpers ----

    private static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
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

    private static double parseCellVolt(String raw) {
        double v = parseDoubleOrNaN(raw);
        if (Double.isNaN(v)) return Double.NaN;
        double volts = v >= 1e6 ? v / 1e6 : (v >= 1000 ? v / 1e3 : v);
        return (volts >= 2.0 && volts <= 5.0) ? volts : Double.NaN;
    }

    private static String friendlyDeviceName(String adapter, String model) {
        if ("pjx110".equals(adapter)) return "Ace 3 Pro";
        if ("opd2407".equals(adapter)) return "一加平板";
        if (model != null && !model.isEmpty()) return model;
        return "Android";
    }

    private static String cleanFirmwareLabel(String adapter, String matchedFw, String shortKver) {
        if (matchedFw != null && !matchedFw.isEmpty()) {
            String s = matchedFw.trim();
            if ("pjx110".equals(adapter) && s.startsWith("PJX110_")) {
                return s.substring(7);
            }
            return s;
        }
        return shortKver;
    }

    private static String dtboProfileLabel(String p) {
        if ("pps33".equals(p)) return "33W";
        if ("pps55".equals(p)) return "55W";
        if ("stock".equals(p)) return "原厂";
        return "未知";
    }

    static String formatProtocolLabelPublic(Map<String, String> d, boolean charging) {
        boolean plugged = charging || "1".equals(d.get("usb_online")) || "1".equals(d.get("wireless_online"));
        boolean wireless = "1".equals(d.get("wireless_online"));
        int fast = parseIntOr(d.get("usb_fast_chg_type"), -1);
        if (fast < 0) {
            int fc = parseIntOr(d.get("fast_charge"), -1);
            if (fc >= 2) fast = fc;
        }
        return OplusProtocolHelper.resolveProtocol(
                Build.VERSION.SDK_INT, charging, plugged, wireless,
                -1, fast, parseIntOr(d.get("ppschg_ing"), -1),
                parseIntOr(d.get("vooc_active"), 0), d.get("usb_proto"));
    }

    // ---- Rendering ----

    private void renderDisconnected(boolean silent, String customMsg) {
        boolean stateChanged = !lastWasDisconnectedVisible;
        lastDisconnected = true;
        lastWasDisconnectedVisible = true;
        lastDisconnectedMsg = customMsg == null ? "" : customMsg.trim();
        stopChargingPulse();
        chargingPulseActive = false;
        connectedWrap.setVisibility(View.GONE);
        disconnectedCard.setVisibility(View.VISIBLE);
        if (stateChanged && MotionFx.animatorsEnabled()) {
            disconnectedCard.animate().cancel();
            disconnectedCard.setAlpha(0f);
            disconnectedCard.setScaleX(0.97f);
            disconnectedCard.setScaleY(0.97f);
            disconnectedCard.setTranslationY(dp(12f));
            disconnectedCard.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(250L)
                    .setInterpolator(MotionFx.EASE_OUT)
                    .start();
        }
        String prefMode = RootShell.getChannelMode(this);
        String title;
        String fallbackMsg;
        if (RootShell.CHANNEL_KSU.equals(prefMode)) {
            title = "KSU 联动未就绪";
            fallbackMsg = "未检测到已启用的 KSU 模块，请先启用模块或切换为「独立 Root」。";
        } else if (RootShell.CHANNEL_ROOT.equals(prefMode)) {
            title = "独立 Root 未授权";
            fallbackMsg = "当前已锁定「独立 Root」，请授予 Root 权限或切换运行通道。";
        } else {
            title = "未连接模块或 Root";
            fallbackMsg = "刷入 KSU 模块即可启用 KSU 联动，或授予 Root 权限后重试。";
        }
        String displayMsg = !lastDisconnectedMsg.isEmpty() ? lastDisconnectedMsg : fallbackMsg;
        if (disconnectedTitle != null) disconnectedTitle.setText(title);
        if (disconnectedMsg != null) disconnectedMsg.setText(displayMsg);
        if (batteryTabView != null) batteryTabView.updateLiveStatus(null, true);
        renderSettingsState();
        if (!silent) {
            showFloatingToast("err", displayMsg);
        }
    }

    private void renderEngineTabs(boolean dynLive) {
        if (!currentCapDtbo) {
            MotionFx.setVisibleAnimated(controlCard, engineTabBar, false, firstStatusRendered);
            ctlTitleText.setText("动态模式");
            dynamicPane.setVisibility(View.VISIBLE);
            dtboPane.setVisibility(View.GONE);
            return;
        }
        MotionFx.setVisibleAnimated(controlCard, engineTabBar, true, firstStatusRendered);
        ctlTitleText.setText("PPS 模式");
        dynamicPane.setVisibility(activeTabDtbo ? View.GONE : View.VISIBLE);
        dtboPane.setVisibility(activeTabDtbo ? View.VISIBLE : View.GONE);

        boolean dtboLive = currentDtboActive
                || (lastDtboState != null && ("pps33".equals(lastDtboState.profile) || "pps55".equals(lastDtboState.profile)));

        engineTabBar.select(activeTabDtbo ? 1 : 0, pal.card, true);
        styleEngineTab(tabDynBtn, tabDynDot, tabDynLabel, !activeTabDtbo, dynLive);
        styleEngineTab(tabDtboBtn, tabDtboDot, tabDtboLabel, activeTabDtbo, dtboLive);
    }

    private void styleEngineTab(LinearLayout btn, View dot, TextView label, boolean selected, boolean live) {
        btn.setSelected(selected);
        btn.setBackground(null);
        btn.setElevation(0f);
        MotionFx.animateTextColor(label, selected ? pal.accent : pal.muted, 200L);
        dot.setVisibility(live ? View.VISIBLE : View.GONE);
        if (live) {
            GradientDrawable dBg = new GradientDrawable();
            dBg.setShape(GradientDrawable.OVAL);
            dBg.setColor(pal.green);
            dot.setBackground(dBg);
        }
    }

    private void renderDtboPane() {
        if (!currentCapDtbo || !activeTabDtbo) return;
        boolean locked = busy || dtboBusy;

        if (dtboBusy) {
            ctlTitleIcon.setColor(pal.accent);
            ctlStatusText.setText("校验中…");
            ctlStatusText.setTextColor(pal.accent);
            dtboHintText.setText(isEmpty(dtboPhase) ? "正在校验 DTBO…" : dtboPhase);
            dtboHintText.setTextColor(pal.muted);
            MotionFx.setVisibleAnimated(controlCard, dtboHintText, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(controlCard, dtboErrTools, false, firstStatusRendered);
            MotionFx.setVisibleAnimated(controlCard, dtboNormalWrap, false, firstStatusRendered);
            MotionFx.setVisibleAnimated(controlCard, dtboRebootBanner, false, firstStatusRendered);
            dtboFullBtn.setEnabled(false);
            dtboPatchBtn.setEnabled(false);
            if (dtboModeChips != null) dtboModeChips.select(-1, pal.card, true);
            return;
        }

        if (!isEmpty(dtboReadError) || lastDtboState == null) {
            ctlTitleIcon.setColor(pal.amber);
            ctlStatusText.setText("校验失败");
            ctlStatusText.setTextColor(pal.amber);
            dtboSlotBadge.setText("不可写入");
            dtboHintText.setText(!isEmpty(dtboReadError) ? dtboReadError : "DTBO 状态未读取，请重新校验。");
            dtboHintText.setTextColor(pal.amber);
            MotionFx.setVisibleAnimated(controlCard, dtboHintText, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(controlCard, dtboErrTools, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(controlCard, dtboNormalWrap, false, firstStatusRendered);
            MotionFx.setVisibleAnimated(controlCard, dtboRebootBanner, false, firstStatusRendered);
            if (dtboModeChips != null) dtboModeChips.select(-1, pal.card, true);
            styleDtboModeChip(dtboFullBtn, false, false);
            styleDtboModeChip(dtboPatchBtn, false, false);
            return;
        }

        DtboState st = lastDtboState;
        String slot = (lastDtbo != null && !isEmpty(lastDtbo.get("slot"))) ? lastDtbo.get("slot") : "—";
        dtboSlotBadge.setText("槽位 " + slot);

        boolean fullSelected = "full_static".equals(st.mode) || "full_dynamic".equals(st.mode);
        boolean patchSelected = "patch".equals(st.mode);
        dtboPatchBtn.setText(st.otaPatch ? "检测补丁" : "补丁模式");
        if (dtboModeChips != null) {
            dtboModeChips.select(fullSelected ? 0 : (patchSelected ? 1 : -1), pal.card, true);
        }
        styleDtboModeChip(dtboFullBtn, fullSelected, !locked && (st.canSelectStatic || st.canPromote));
        styleDtboModeChip(dtboPatchBtn, patchSelected, !locked && (st.canEnable || st.canRecheck));

        if (dtboNeedsReboot) {
            ctlTitleIcon.setColor(pal.amber);
            ctlStatusText.setText("待重启生效");
            ctlStatusText.setTextColor(pal.amber);
            dtboRebootText.setText(isEmpty(dtboPendingTargetLabel) ? "已写入，重启后生效" : dtboPendingTargetLabel);
            MotionFx.setVisibleAnimated(controlCard, dtboRebootBanner, true, firstStatusRendered);
        } else {
            MotionFx.setVisibleAnimated(controlCard, dtboRebootBanner, false, firstStatusRendered);
            if (!st.valid || "error".equals(st.mode)) {
                ctlTitleIcon.setColor(pal.amber);
                ctlStatusText.setText("校验异常");
                ctlStatusText.setTextColor(pal.amber);
            } else if ("pps55".equals(st.profile) || "pps33".equals(st.profile)) {
                ctlTitleIcon.setColor(pal.accent);
                ctlStatusText.setText("DTBO " + dtboProfileLabel(st.profile));
                ctlStatusText.setTextColor(pal.green);
            } else {
                ctlTitleIcon.setColor(pal.accent);
                ctlStatusText.setText("原厂 DTBO");
                ctlStatusText.setTextColor(pal.muted);
            }
        }

        String hint = st.hint();
        if (!st.valid || "error".equals(st.mode)) {
            dtboHintText.setText(hint);
            dtboHintText.setTextColor(pal.amber);
            MotionFx.setVisibleAnimated(controlCard, dtboHintText, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(controlCard, dtboErrTools, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(controlCard, dtboNormalWrap, false, firstStatusRendered);
            return;
        }

        MotionFx.setVisibleAnimated(controlCard, dtboErrTools, false, firstStatusRendered);
        MotionFx.setVisibleAnimated(controlCard, dtboNormalWrap, true, firstStatusRendered);
        if (!isEmpty(hint)) {
            dtboHintText.setText(hint);
            dtboHintText.setTextColor(pal.muted);
            MotionFx.setVisibleAnimated(controlCard, dtboHintText, true, firstStatusRendered);
        } else {
            MotionFx.setVisibleAnimated(controlCard, dtboHintText, false, firstStatusRendered);
        }

        styleTile(dtboBtn0, "stock".equals(st.profile), !locked && st.canProfile("stock"));
        styleTile(dtboBtn33, "pps33".equals(st.profile), !locked && st.canProfile("pps33"));
        styleTile(dtboBtn55, "pps55".equals(st.profile), !locked && st.canProfile("pps55"));
        dtboVerifyBtn.setEnabled(!locked);
        MotionFx.animateAlpha(dtboVerifyBtn, locked ? 0.48f : 1.0f, 160L);
    }

    private void styleDtboModeChip(TextView chip, boolean selected, boolean clickable) {
        chip.setEnabled(clickable);
        chip.setSelected(selected);
        chip.setBackground(null);
        chip.setElevation(0f);
        MotionFx.animateAlpha(chip, (selected || clickable) ? 1.0f : 0.48f, 180L);
        MotionFx.animateTextColor(chip, selected ? pal.accent : pal.muted, 200L);
    }

    private void renderStatus(Map<String, String> d, boolean viaDaemon) {
        boolean enteringFromDisconnected = lastWasDisconnectedVisible;
        lastDisconnected = false;
        lastWasDisconnectedVisible = false;
        disconnectedCard.setVisibility(View.GONE);
        connectedWrap.setVisibility(View.VISIBLE);
        if (enteringFromDisconnected && MotionFx.animatorsEnabled()) {
            MotionFx.animateEnterSlide(connectedWrap, 10f, 0L, 240L);
        }
        ChargeMonitorService.updateColorOsBgAllowed(d.get("coloros_bg_allow"));

        String adapter = d.get("adapter");
        if (adapter == null || adapter.isEmpty()) adapter = "generic";
        String powerMode = d.get("cap_power_mode");
        if (powerMode == null) powerMode = "none";
        currentPowerMode = powerMode;

        boolean capPps = "1".equals(d.get("cap_pps"));
        boolean capDtbo = "1".equals(d.get("cap_dtbo"));
        int capBoostMax = parseIntOr(d.get("cap_boost_max"), 0);
        boolean capPpsFirst = "1".equals(d.get("cap_pps_first"));
        boolean capUfcs = "1".equals(d.get("cap_ufcs"));
        boolean capDualCell = "1".equals(d.get("cap_dual_cell"));

        boolean loaded = "1".equals(d.get("loaded"));
        boolean koOk = "1".equals(d.get("ko_supported"));
        boolean dtboActive = "1".equals(d.get("dtbo_active"));
        boolean fuseTripped = "1".equals(d.get("fuse_tripped"));
        boolean bootDeferred = "1".equals(d.get("boot_deferred")) && !loaded && !fuseTripped;
        boolean autoStartOn = "1".equals(d.get("auto_start"));
        boolean ppsFirstOn = "1".equals(d.get("pps_first"));
        boolean ufcsDisabled = "1".equals(d.get("ufcs_disabled"));
        boolean ufcsBoot = "1".equals(d.get("ufcs_boot"));
        boolean ledFilterOk = "1".equals(d.get("led_filter_ok"));

        currentCapDtbo = capDtbo;
        currentDtboActive = dtboActive;
        if (!capDtbo) {
            activeTabDtbo = false;
        } else if (!userSelectedTab && dtboActive) {
            activeTabDtbo = true;
            if (lastDtbo == null && !dtboBusy) {
                fetchDtboStatus(true);
            }
        }

        int activeW = parseIntOr(d.get("active_w"), 0);
        int configW = parseIntOr(d.get("config_w"), 0);
        int cfgBoost = parseIntOr(d.get("boost"), 0);
        int activeBoost = parseIntOr(d.get("active_boost"), 0);

        String runMode = d.get("run_mode");
        String modVer = d.get("mod_version");
        String model = d.get("model");
        if (model == null || model.isEmpty()) model = adapter.toUpperCase(Locale.US);
        String kver = d.get("kver");
        String shortKver = (kver != null && !kver.isEmpty()) ? kver.split("-")[0] : "--";
        String matchedFw = d.get("matched_firmware");
        String koName = d.get("ko_name");
        String incompatReason = d.get("incompat_reason");

        // 1. Integrated Brand + Device + Machined Frosted Channel Capsule
        String devFriendly = friendlyDeviceName(adapter, model);
        meterDeviceSep.setVisibility(View.VISIBLE);
        meterDeviceName.setVisibility(View.VISIBLE);
        meterDeviceName.setText(capPps ? devFriendly : (devFriendly + " · 监测"));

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
        channelTag.setText(nextChanLabel);
        channelDot.setBackground(dotBg);
        if (!lastChannelCapsuleText.isEmpty() && !lastChannelCapsuleText.equals(nextChanLabel)) {
            MotionFx.microPop((View) channelTag.getParent(), 1.06f);
        }
        lastChannelCapsuleText = nextChanLabel;

        // 2. Deep Obsidian-Cobalt Precision Hero Meter (unified OPlus / LuckyTool protocol telemetry)
        OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(this, d);
        double usbV = t.usbV;
        double usbA = t.usbA;
        double battV = t.battV;
        double c1 = t.c1;
        double c2 = t.c2;
        boolean hasDualCell = t.hasDualCell;
        double displayBattV = t.displayBattV;
        boolean charging = t.charging;
        String protoLabel = t.protocolLabel;
        double pW = t.powerW;

        GradientDrawable stDot = new GradientDrawable();
        stDot.setShape(GradientDrawable.OVAL);
        stDot.setColor(charging ? pal.meterMint : Color.parseColor("#D5E0FF"));
        meterStatusBar.setBackground(stDot);
        chargingPulseActive = charging;
        if (charging && isResumed && MotionFx.animatorsEnabled()) {
            startChargingPulse();
        } else {
            stopChargingPulse();
        }
        meterStatusText.setText(t.stateWord + " / " + protoLabel);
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
        renderDualCellStatus(hasDualCell, c1, c2, battV);
        if (!Double.isNaN(t.signedCurrentA)) {
            String sign = t.signedCurrentA >= 0 ? "+" : "-";
            meterCurrVal.setText(String.format(Locale.US, "%s%.3f A", sign, Math.abs(t.signedCurrentA)));
        } else {
            meterCurrVal.setText("—");
        }

        if (telemetryScope != null) {
            telemetryScope.refreshFromStore();
        }

        // 3. Unified PPS Mode Card (hidden completely on generic devices!)
        boolean isKsuActive = viaDaemon || "ksu_linked".equals(runMode);
        boolean hotReloadable = "1".equals(d.get("ko_hot_reloadable"));
        boolean koChanMatch = !"0".equals(d.get("ko_channel_match"));
        String koLoadedSrc = d.get("ko_loaded_source");
        boolean crossChannelLocked = loaded && !hotReloadable && !koChanMatch
                && (isKsuActive ? "apk".equals(koLoadedSrc)
                        : ("ksu".equals(koLoadedSrc) || "legacy".equals(koLoadedSrc)));

        if (!capPps && !capDtbo) {
            controlCard.setVisibility(View.GONE);
        } else {
            controlCard.setVisibility(View.VISIBLE);
            boolean dynLive = loaded && activeW > 0 && !crossChannelLocked;
            renderEngineTabs(dynLive);

            if (activeTabDtbo && capDtbo) {
                renderDtboPane();
            } else {
                boolean canControlPps = koOk && !dtboActive && !crossChannelLocked;
                if (dtboActive) {
                    ctlTitleIcon.setColor(pal.amber);
                    ctlStatusText.setText("DTBO 互斥");
                    ctlStatusText.setTextColor(pal.amber);
                    ctlNotice.setText("当前已运行 DTBO 模式，请先恢复原厂 DTBO 并重启后再用动态模式。");
                    ctlNotice.setTextColor(pal.muted);
                    MotionFx.setVisibleAnimated(controlCard, ctlNotice, true, firstStatusRendered);
                    MotionFx.setVisibleAnimated(controlCard, ctlBody, false, firstStatusRendered);
                    if (capDtbo) {
                        ctlActionBtn.setText("前往 DTBO 模式恢复原厂");
                        ctlActionBtn.setTextColor(pal.accent);
                        ctlActionBtn.setBackground(roundedBox(pal.tint, 12));
                        ctlActionBtn.setOnClickListener(v -> switchEngineTab(true));
                        MotionFx.setVisibleAnimated(controlCard, ctlActionBtn, true, firstStatusRendered);
                    } else {
                        MotionFx.setVisibleAnimated(controlCard, ctlActionBtn, false, firstStatusRendered);
                    }
                } else if (!koOk) {
                    ctlTitleIcon.setColor(pal.amber);
                    ctlStatusText.setText("未适配");
                    ctlStatusText.setTextColor(pal.amber);
                    String baseMsg = !isEmpty(incompatReason) ? incompatReason : "当前固件或内核暂未适配动态模式。";
                    ctlNotice.setText(capDtbo ? (baseMsg + " 可切换至 DTBO 补丁模式尝试。") : baseMsg);
                    ctlNotice.setTextColor(pal.muted);
                    MotionFx.setVisibleAnimated(controlCard, ctlNotice, true, firstStatusRendered);
                    MotionFx.setVisibleAnimated(controlCard, ctlBody, false, firstStatusRendered);
                    if (capDtbo) {
                        ctlActionBtn.setText("切换到 DTBO 模式");
                        ctlActionBtn.setTextColor(pal.accent);
                        ctlActionBtn.setBackground(roundedBox(pal.tint, 12));
                        ctlActionBtn.setOnClickListener(v -> switchEngineTab(true));
                        MotionFx.setVisibleAnimated(controlCard, ctlActionBtn, true, firstStatusRendered);
                    } else {
                        MotionFx.setVisibleAnimated(controlCard, ctlActionBtn, false, firstStatusRendered);
                    }
                } else {
                    MotionFx.setVisibleAnimated(controlCard, ctlBody, true, firstStatusRendered);
                    if (fuseTripped) {
                        ctlTitleIcon.setColor(pal.danger);
                        ctlStatusText.setText("已熔断");
                        ctlStatusText.setTextColor(pal.danger);
                        ctlNotice.setText("上次开机加载未完成，已自动熔断并关闭开机自启。");
                        ctlNotice.setTextColor(pal.danger);
                        MotionFx.setVisibleAnimated(controlCard, ctlNotice, true, firstStatusRendered);
                        ctlActionBtn.setText("清除熔断标记");
                        ctlActionBtn.setTextColor(pal.danger);
                        ctlActionBtn.setBackground(roundedBox(pal.dangerBg, 12));
                        ctlActionBtn.setOnClickListener(v -> runMutation("clear_fuse", "", "", "已清除开机熔断标记"));
                        MotionFx.setVisibleAnimated(controlCard, ctlActionBtn, true, firstStatusRendered);
                    } else {
                        ctlTitleIcon.setColor(crossChannelLocked ? pal.amber : pal.accent);
                        MotionFx.setVisibleAnimated(controlCard, ctlNotice, false, firstStatusRendered);
                        MotionFx.setVisibleAnimated(controlCard, ctlActionBtn, false, firstStatusRendered);
                    }

                    if ("discrete".equals(powerMode)) {
                        int curP = loaded ? activeW : 0;
                        int curB = curP > 0 ? activeBoost : 0;
                        if (!fuseTripped) {
                            if (crossChannelLocked) {
                                ctlStatusText.setText("待重启切换");
                                ctlStatusText.setTextColor(pal.amber);
                            } else if (curP > 0) {
                                String st = curP + "W" + (curB == 2 ? " · 极速" : (curB == 1 ? " · 均衡" : " 运行中"));
                                ctlStatusText.setText(st);
                                ctlStatusText.setTextColor(pal.green);
                            } else if (bootDeferred) {
                                ctlStatusText.setText("待拔线自启");
                                ctlStatusText.setTextColor(pal.amber);
                            } else {
                                ctlStatusText.setText(loaded ? "已热停用" : "就绪");
                                ctlStatusText.setTextColor(pal.muted);
                            }
                        }

                        discreteGroup.setVisibility(View.VISIBLE);
                        sliderGroup.setVisibility(View.GONE);
                        boost2Row.row.setVisibility(View.GONE);

                        int uiP = crossChannelLocked ? -1 : curP;
                        int uiB = crossChannelLocked ? -1 : curB;
                        styleTile(discBtn0, uiP == 0, canControlPps && !busy && curP != 0);
                        styleTile(discBtn33, uiP == 33, canControlPps && !busy && curP != 33);
                        styleTile(discBtn55, uiP == 55, canControlPps && !busy && curP != 55);

                        boolean showBoost3 = capBoostMax >= 2;
                        boost3Section.setVisibility(showBoost3 ? View.VISIBLE : View.GONE);
                        if (showBoost3) {
                            boolean boostInteract = canControlPps && !busy && curP > 0;
                            MotionFx.animateAlpha(boost3Section, (!crossChannelLocked && curP > 0) ? 1.0f : 0.48f, 200L);
                            int vbatMv = parseIntOr(d.get("pps_full_vbat"), 0);
                            String cvSuffix = (!crossChannelLocked && curP > 0 && curB > 0 && vbatMv > 3000)
                                    ? String.format(Locale.US, " · %.2fV", vbatMv / 1000.0) : "";

                            if (!crossChannelLocked && curP > 0 && curB == 2) {
                                MotionFx.animateRoundedBg(boost3Section, pal.turboBg, pal.turboStroke, 15f, 1f, 240L);
                                boost3Icon.setColor(pal.turboAccent);
                                MotionFx.animateTextColor(boost3Label, pal.turboInk, 200L);
                                boost3Badge.setText("极速" + cvSuffix);
                                MotionFx.animateTextColor(boost3Badge, pal.turboAccent, 200L);
                                boost3Tray.select(2, pal.turboAccent, true);
                            } else if (!crossChannelLocked && curP > 0 && curB == 1) {
                                MotionFx.animateRoundedBg(boost3Section, pal.boostBg, pal.boostStroke, 15f, 1f, 240L);
                                boost3Icon.setColor(pal.boostSwitch);
                                MotionFx.animateTextColor(boost3Label, pal.boostInk, 200L);
                                boost3Badge.setText("均衡加速" + cvSuffix);
                                MotionFx.animateTextColor(boost3Badge, pal.boostSwitch, 200L);
                                boost3Tray.select(1, pal.boostSwitch, true);
                            } else {
                                MotionFx.animateRoundedBg(boost3Section, pal.inset, Color.TRANSPARENT, 15f, 0f, 240L);
                                boost3Icon.setColor(pal.muted);
                                MotionFx.animateTextColor(boost3Label, pal.ink, 200L);
                                boost3Badge.setText(crossChannelLocked ? "待重启" : "关闭");
                                MotionFx.animateTextColor(boost3Badge, pal.muted, 200L);
                                boost3Tray.select((!crossChannelLocked && curP > 0) ? 0 : -1, pal.card, true);
                            }

                            styleBoost3(boost3Btn0, !crossChannelLocked && curP > 0 && uiB == 0, 0, boostInteract && curB != 0);
                            styleBoost3(boost3Btn1, !crossChannelLocked && curP > 0 && uiB == 1, 1, boostInteract && curB != 1);
                            styleBoost3(boost3Btn2, !crossChannelLocked && curP > 0 && uiB == 2, 2, boostInteract && curB != 2);
                        }
                    } else if ("slider".equals(powerMode)) {
                        if (!fuseTripped) {
                            if (loaded && activeW > 0) {
                                ctlStatusText.setText(activeW + "W" + (activeBoost > 0 ? " · 加速" : " 运行中"));
                                ctlStatusText.setTextColor(pal.green);
                            } else if (bootDeferred) {
                                ctlStatusText.setText("待拔线自启");
                                ctlStatusText.setTextColor(pal.amber);
                            } else {
                                ctlStatusText.setText("就绪");
                                ctlStatusText.setTextColor(pal.muted);
                            }
                        }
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
                            applyBtn.setAlpha(canControlPps ? 1.0f : 0.48f);
                        }
                        boost2Row.toggle.setChecked(cfgBoost >= 1);
                        boost2Row.setEnabled(canControlPps && !busy);
                    }

                    autoBootRow.row.setVisibility(View.VISIBLE);
                    autoBootRow.toggle.setChecked(autoStartOn);
                    boolean bootAllow = canControlPps && !busy
                            && (!"discrete".equals(powerMode) || (loaded && activeW > 0) || autoStartOn);
                    autoBootRow.setEnabled(bootAllow);

                    ppsFirstRow.row.setVisibility(capPpsFirst ? View.VISIBLE : View.GONE);
                    if (capPpsFirst) {
                        ppsFirstRow.toggle.setChecked(!crossChannelLocked && ppsFirstOn);
                        ppsFirstRow.setEnabled(canControlPps && !busy);
                    }
                }
            }
        }

        // 4. Dedicated UFCS Card
        ufcsCard.setVisibility(capUfcs ? View.VISIBLE : View.GONE);
        if (capUfcs) {
            ufcsTitleIcon.setColor(pal.accent);
            ufcsStatusText.setText(ufcsDisabled ? "已关闭" : "默认");
            MotionFx.animateTextColor(ufcsStatusText, ufcsDisabled ? pal.green : pal.muted, 200L);
            ufcsRow.toggle.setChecked(ufcsDisabled);
            ufcsRow.setEnabled(!busy && !dtboBusy);
            MotionFx.setVisibleAnimated(ufcsCard, ufcsBootRow.row, ufcsDisabled, firstStatusRendered);
            ufcsBootRow.toggle.setChecked(ufcsBoot);
            ufcsBootRow.setEnabled(ufcsDisabled && !busy && !dtboBusy);
        }

        // 5. Update driver banner, Battery Details tab, and Settings tab state
        renderKoDriverStatus(d, adapter, koName, loaded, isKsuActive, dtboActive, koOk, bootDeferred, configW);
        firstStatusRendered = true;
        if (capDtbo && lastDtbo == null && !dtboBusy && isEmpty(dtboReadError)) {
            fetchDtboStatus(true);
        }
        if (batteryTabView != null) {
            batteryTabView.updateLiveStatus(d, false);
        }
        renderSettingsState();
    }

    private void setDriverStatusMeta(String label, int color, Runnable action) {
        lastDriverLabel = label;
        lastDriverColor = color;
        lastDriverAction = action;
    }

    private void renderKoDriverStatus(Map<String, String> d, String adapter, String koName,
                                      boolean loaded, boolean isKsuActive, boolean dtboActive, boolean koOk,
                                      boolean bootDeferred, int configW) {
        if (koName == null || koName.isEmpty()) {
            setDriverStatusMeta("通用监测模式", pal.muted, null);
            MotionFx.setVisibleAnimated(controlCard, koRebootBanner, false, firstStatusRendered);
            return;
        }

        String expRevStr = d.get("ko_expected_rev");
        boolean hasRevMeta = !isEmpty(expRevStr);
        boolean showBannerInDyn = !dtboActive && koOk;

        if (!hasRevMeta && "pjx110".equals(adapter) && isKsuActive) {
            if (loaded) {
                setDriverStatusMeta("KSU 模块 · 旧版（建议升级 rc9+）", pal.amber, this::showChannelDialog);
                showKoBanner(showBannerInDyn, false,
                        "当前 KSU 模块版本较旧，无法识别驱动来源，建议升级至 v1.3.0-rc9+ 或切至独立 Root",
                        "切换通道", this::showChannelDialog);
            } else {
                setDriverStatusMeta("未加载 · KSU 模块旧版", pal.muted, null);
                MotionFx.setVisibleAnimated(controlCard, koRebootBanner, false, firstStatusRendered);
            }
            return;
        }

        int loadedRev = parseIntOr(d.get("ko_loaded_rev"), 0);
        int expRev = parseIntOr(expRevStr, "pjx110".equals(adapter) ? 3 : 1);
        String src = d.get("ko_loaded_source");
        if (src == null || src.isEmpty()) src = loaded ? "legacy" : "none";
        boolean isLatest = !"0".equals(d.get("ko_is_latest"));
        boolean chanMatch = !"0".equals(d.get("ko_channel_match"));
        boolean needReboot = "1".equals(d.get("ko_need_reboot"));
        boolean hotReloadable = "1".equals(d.get("ko_hot_reloadable"));
        String reason = d.get("ko_reboot_reason");
        String revTag = expRev > 1 ? (" (r" + (loadedRev > 0 ? loadedRev : expRev) + ")") : "";
        String wantChan = isKsuActive ? "KSU" : "APK";

        if (!loaded) {
            if (bootDeferred) {
                String defReason = d.get("boot_deferred_reason");
                int targetW = configW > 0 ? configW : 55;
                String readyRev = expRev > 1 ? (" (r" + expRev + ")") : "";
                Runnable applyDeferred = () -> {
                    if (!busy) runMutation("apply", String.valueOf(targetW), "", "已启用 " + targetW + "W");
                };
                setDriverStatusMeta("待拔线自启 · " + wantChan + " 最新" + readyRev, pal.amber, applyDeferred);
                showKoBanner(showBannerInDyn, false,
                        !isEmpty(defReason) ? defReason : ("开机时正在快充，拔线后自动启用 " + targetW + "W"),
                        "立即启用", applyDeferred);
            } else if (!isLatest) {
                setDriverStatusMeta("未加载 · " + wantChan + " 驱动非最新", pal.amber, this::showChannelDialog);
                showKoBanner(showBannerInDyn, false,
                        !isEmpty(reason) ? reason : "当前 KSU 模块驱动非最新，建议升级模块或切至独立 Root",
                        "切换通道", this::showChannelDialog);
            } else {
                String readyRev = expRev > 1 ? (" (r" + expRev + ")") : "";
                setDriverStatusMeta("未加载 · " + wantChan + " 最新就绪" + readyRev, pal.muted, null);
                MotionFx.setVisibleAnimated(controlCard, koRebootBanner, false, firstStatusRendered);
            }
            return;
        }

        String srcText = "ksu".equals(src) ? "KSU 模块" : ("apk".equals(src) ? "APK 内置" : "旧版驱动");

        if (isLatest && chanMatch) {
            setDriverStatusMeta(srcText + " · 最新" + revTag, pal.green, null);
            MotionFx.setVisibleAnimated(controlCard, koRebootBanner, false, firstStatusRendered);
            return;
        }

        if (hotReloadable) {
            String detail = !isLatest ? (srcText + " · 非最新 · 需热重载") : (srcText + " · 待热切至 " + wantChan);
            Runnable reapply = () -> {
                if (!busy) runMutation("apply", String.valueOf(selectedWatt), "", "已重新加载当前通道驱动");
            };
            setDriverStatusMeta(detail, pal.amber, reapply);
            showKoBanner(showBannerInDyn, !isLatest,
                    !isEmpty(reason) ? reason : "点击「重新应用」即可热切换至当前通道最新驱动",
                    "重新应用", reapply);
            return;
        }

        if (!isLatest) {
            if (needReboot) {
                String rTxt = loadedRev > 0 ? (" (r" + loadedRev + ")") : "";
                final String finalReason = !isEmpty(reason) ? reason : "内核内存仍驻留旧版驱动，请重启手机生效最新版";
                Runnable rebootAct = () -> confirmKoReboot(finalReason);
                setDriverStatusMeta(srcText + rTxt + " · 非最新 · 需重启", pal.danger, rebootAct);
                showKoBanner(showBannerInDyn, true, finalReason, "立即重启", rebootAct);
            } else {
                String rTxt = loadedRev > 0 ? (" (r" + loadedRev + ")") : "";
                setDriverStatusMeta(srcText + rTxt + " · 非最新", pal.amber, this::showChannelDialog);
                showKoBanner(showBannerInDyn, false,
                        !isEmpty(reason) ? reason : "当前 KSU 模块驱动非最新，请升级至 v1.3.0-rc9+ 并重启或切至独立 Root",
                        "切换通道", this::showChannelDialog);
            }
            return;
        }

        final String crossReason = !isEmpty(reason)
                ? reason
                : ("内存仍运行" + srcText + "驱动，重启后生效" + (isKsuActive ? " KSU 模块" : " APK 内置") + "驱动");
        Runnable crossAct = () -> confirmKoReboot(crossReason);
        setDriverStatusMeta(srcText + revTag + " · 需重启切至 " + wantChan, pal.amber, crossAct);
        showKoBanner(showBannerInDyn, false, crossReason, "立即重启", crossAct);
    }

    private void showKoBanner(boolean allowShow, boolean danger, String msg, String btnLabel, Runnable onClick) {
        if (koRebootBanner == null) return;
        if (!allowShow) {
            MotionFx.setVisibleAnimated(controlCard, koRebootBanner, false, firstStatusRendered);
            return;
        }
        if (danger) {
            MotionFx.animateRoundedBg(koRebootBanner, pal.turboBg, pal.turboStroke, 14f, 1f, 220L);
            MotionFx.animateTextColor(koRebootText, pal.turboInk, 200L);
            MotionFx.animateRoundedBg(koRebootBtn, pal.turboAccent, 0, 9f, 0f, 220L);
        } else {
            MotionFx.animateRoundedBg(koRebootBanner, pal.boostBg, pal.boostStroke, 14f, 1f, 220L);
            MotionFx.animateTextColor(koRebootText, pal.boostInk, 200L);
            MotionFx.animateRoundedBg(koRebootBtn, pal.boostSwitch, 0, 9f, 0f, 220L);
        }
        koRebootText.setText(msg);
        koRebootBtn.setText(btnLabel);
        koRebootBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            onClick.run();
        });
        MotionFx.setVisibleAnimated(controlCard, koRebootBanner, true, firstStatusRendered);
    }

    private void renderDualCellStatus(boolean hasDualCell, double c1, double c2, double singleBattV) {
        if (cellVoltSection == null) return;
        if (!hasDualCell) {
            // Single-cell device: only show alert if voltage is abnormal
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

    private void recordFreshSampleBg(Context appCtx, Map<String, String> data) {
        if (scopeStore == null || data == null || data.isEmpty()) return;
        OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(appCtx, data);
        scopeStore.recordSample(System.currentTimeMillis(), t.signedCurrentA, t.powerW, t.displayBattV,
                t.usbVSample, t.tempC, t.soc, t.charging, t.protocolLabel, t.activeProfileTag,
                t.usbPSample, t.cellVSample, t.pluggedOnline, t.statusFull);
    }

    private void fetchStatus(boolean silent) {
        final Context appCtx = getApplicationContext();
        final long mySeq = stateSeq.get();
        executor.execute(() -> {
            if (mySeq != stateSeq.get()) return;
            RootShell.Result res = RootShell.callCtl(appCtx, "status", "");
            Map<String, String> parsed = (res.code == 0) ? RootShell.parseKv(res.stdout) : null;
            if (parsed != null && !parsed.isEmpty() && mySeq == stateSeq.get()) {
                recordFreshSampleBg(appCtx, parsed);
            }
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (mySeq != stateSeq.get()) return;
                if (res.code == RootShell.ERR_ROOT_DENIED || res.code == RootShell.ERR_CHANNEL_UNAVAILABLE) {
                    renderDisconnected(silent, res.stderr.trim());
                    return;
                }
                if (res.code != 0) {
                    if (!silent) {
                        showFloatingToast("err", res.stderr.isEmpty() ? ("读取失败 (rc=" + res.code + ")") : res.stderr.trim());
                    }
                    return;
                }
                Map<String, String> data = parsed != null ? parsed : RootShell.parseKv(res.stdout);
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
        if (res.code == RootShell.ERR_ROOT_DENIED || res.code == RootShell.ERR_CHANNEL_UNAVAILABLE) {
            lastLogs = res.stderr.isEmpty() ? "未连接模块或 Root" : res.stderr.trim();
        } else {
            String txt = !res.stdout.trim().isEmpty() ? res.stdout.trim() : res.stderr.trim();
            lastLogs = txt.isEmpty() ? "暂无日志" : txt;
        }
        if (dialogLogOutput != null) {
            dialogLogOutput.setText(lastLogs);
            if (dialogLogScroll != null) {
                dialogLogScroll.post(() -> {
                    if (dialogLogScroll != null) {
                        dialogLogScroll.fullScroll(View.FOCUS_DOWN);
                    }
                });
            }
        }
    }

    private void runMutation(String action, String arg1, String arg2, String fallbackOk) {
        if (busy || dtboBusy) return;
        setBusy(true);
        mainHandler.removeCallbacks(pollTask);
        final long mySeq = stateSeq.incrementAndGet();
        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, action, arg1, arg2);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "status", "");
            Map<String, String> stData = (stRes != null && stRes.code == 0)
                    ? RootShell.parseKv(stRes.stdout) : null;
            if (stData != null && !stData.isEmpty() && mySeq == stateSeq.get()) {
                recordFreshSampleBg(appCtx, stData);
            }
            final RootShell.Result logRes = dialogLogOutput != null ? RootShell.callCtl(appCtx, "logs", "") : null;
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
                if (mySeq == stateSeq.get() && stRes != null) {
                    if (stRes.code == RootShell.ERR_ROOT_DENIED || stRes.code == RootShell.ERR_CHANNEL_UNAVAILABLE) {
                        renderDisconnected(true, stRes.stderr.trim());
                    } else if (stData != null) {
                        lastStatus = stData;
                        lastViaDaemon = stRes.viaDaemon;
                        renderStatus(stData, stRes.viaDaemon);
                    }
                }
                if (logRes != null) {
                    applyLogResult(logRes);
                }
                schedulePoll();
            });
        });
    }

    // ---- DTBO Control State Machine (exact mirror of PJX110-PPS-KSU controls.js) ----

    private static final class DtboState {
        final String mode;
        final String profile;
        final boolean valid;
        final boolean driverOk;
        final boolean toolsOk;
        final boolean dynamicOk;
        final boolean staticComplete;
        final boolean staticStock;
        final boolean otaPatch;
        final boolean canSelectStatic;
        final boolean canEnable;
        final boolean canPromote;
        final boolean canRecheck;

        private DtboState(String mode, String profile, boolean valid, boolean driverOk, boolean toolsOk,
                          boolean dynamicOk, boolean staticComplete, boolean staticStock, boolean otaPatch,
                          boolean canSelectStatic, boolean canEnable, boolean canPromote, boolean canRecheck) {
            this.mode = mode;
            this.profile = profile;
            this.valid = valid;
            this.driverOk = driverOk;
            this.toolsOk = toolsOk;
            this.dynamicOk = dynamicOk;
            this.staticComplete = staticComplete;
            this.staticStock = staticStock;
            this.otaPatch = otaPatch;
            this.canSelectStatic = canSelectStatic;
            this.canEnable = canEnable;
            this.canPromote = canPromote;
            this.canRecheck = canRecheck;
        }

        static DtboState from(Map<String, String> d) {
            String mm = d.get("management_mode");
            if (mm == null) mm = "";
            String sha = d.get("sha256");
            String slotSuf = d.get("slot_suffix");
            boolean mmKnown = "stock_idle".equals(mm) || "restore_only".equals(mm)
                    || "full_static".equals(mm) || "full_dynamic".equals(mm)
                    || "patch".equals(mm) || "none".equals(mm) || "error".equals(mm);
            boolean shaOk = sha != null && sha.matches("^[0-9a-f]{64}$");
            boolean slotOk = "_a".equals(slotSuf) || "_b".equals(slotSuf);
            boolean valid = mmKnown && shaOk && slotOk
                    && "1".equals(d.get("trusted_slot_available"))
                    && "0".equals(d.get("trusted_slot_conflict"));

            String st = d.get("state");
            String profile = ("stock".equals(st) || "pps33".equals(st) || "pps55".equals(st)) ? st : "unknown";
            String stockSha = d.get("stock_sha");
            boolean stockIdle = "stock_idle".equals(mm);
            String mode = (valid && (!stockIdle || ("stock".equals(st) && sha != null && sha.equals(stockSha)))) ? mm : "error";

            boolean driverOk = "1".equals(d.get("patch_driver_compatible"));
            boolean toolsOk = "1".equals(d.get("patch_runtime_assets_compatible"));
            boolean runtimeOk = driverOk && toolsOk;
            boolean dynamicOk = runtimeOk && "1".equals(d.get("dynamic_assets_complete"));
            boolean staticComplete = "1".equals(d.get("static_assets_complete"));
            boolean staticStock = "1".equals(d.get("static_stock_available"));
            boolean exactStock = valid && "stock".equals(profile) && sha != null && sha.equals(stockSha);
            boolean bundled = "full_static".equals(mode) || "stock_idle".equals(mode);
            boolean otaPatch = bundled && exactStock && !staticComplete && "1".equals(d.get("ota_patch_available"));
            boolean fullStockPatch = exactStock && "1".equals(d.get("full_stock_patch_available"))
                    && ((bundled && staticStock && staticComplete) || "full_dynamic".equals(mode));

            boolean canSelectStatic = "stock_idle".equals(mode) && exactStock && staticStock && staticComplete
                    && "1".equals(d.get("static_full_selectable"));
            boolean canEnable = (("none".equals(mode) && ("unknown".equals(profile) || exactStock)) || otaPatch || fullStockPatch)
                    && "1".equals(d.get("patch_can_enable")) && dynamicOk;
            boolean canPromote = "patch".equals(mode) && exactStock && "1".equals(d.get("patch_can_promote")) && dynamicOk;
            boolean canRecheck = "patch".equals(mode) && "stock".equals(profile) && "1".equals(d.get("patch_can_recheck")) && runtimeOk;

            return new DtboState(mode, profile, valid, driverOk, toolsOk, dynamicOk, staticComplete,
                    staticStock, otaPatch, canSelectStatic, canEnable, canPromote, canRecheck);
        }

        boolean canProfile(String target) {
            if (!("stock".equals(target) || "pps33".equals(target) || "pps55".equals(target))) return false;
            if (!("stock".equals(profile) || "pps33".equals(profile) || "pps55".equals(profile))) return false;
            if (target.equals(profile)) return false;
            if ("restore_only".equals(mode)) return "stock".equals(target) && staticStock;
            if ("full_static".equals(mode)) return "stock".equals(target) ? staticStock : staticComplete;
            boolean dyn = "patch".equals(mode) || "full_dynamic".equals(mode);
            return dyn && ("stock".equals(target) || dynamicOk);
        }

        String modeLabel() {
            if ("full_static".equals(mode)) return "全分区 · 内置";
            if ("full_dynamic".equals(mode)) return "全分区 · 动态";
            if ("patch".equals(mode)) return "补丁模式";
            if ("stock_idle".equals(mode)) return "未选择";
            if ("restore_only".equals(mode)) return "仅可恢复原厂";
            if ("none".equals(mode)) return "未启用";
            return "不可写入";
        }

        String hint() {
            if (!valid || "error".equals(mode)) return "状态校验未通过，已禁止写入。";
            if ("restore_only".equals(mode)) return staticStock ? "尚未选择模式，请先恢复原厂再选择模式。" : "原厂镜像不可用，请重装模块。";
            if ("none".equals(mode)) {
                if (canEnable) return "当前版本需先点击「补丁模式」检测并启用。";
                if (!toolsOk) return "补丁工具校验失败，请重新安装模块。";
                if (!driverOk) return "未检测到受支持的 PPS 驱动，不能启用补丁。";
                return "当前 DTBO 不符合补丁启用条件。";
            }
            if (("stock_idle".equals(mode) || "full_static".equals(mode)) && !staticComplete) {
                return canEnable ? "内置镜像缺失，可重装模块或启用补丁模式。" : "当前版本镜像集缺失，请重装模块。";
            }
            if (("patch".equals(mode) || "full_dynamic".equals(mode)) && !dynamicOk) {
                return canRecheck ? "原厂已恢复，可点击「补丁模式」重检补丁。" : "动态资源异常，仅可恢复原厂。";
            }
            if (canSelectStatic || canEnable || canPromote || canProfile("stock") || canProfile("pps33")) {
                return "";
            }
            return "镜像集或槽位未通过校验，暂不能切换。";
        }
    }

    // ---- Custom Precision Native Views (Zero WebView, Zero Bitmaps) ----

    private static final class MeterCardView extends LinearLayout {
        private final ThemePalette pal;
        private final float radius;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final Path wavePath = new Path();
        private final RectF bounds = new RectF();
        private int lastW = -1;
        private int lastH = -1;

        MeterCardView(Context ctx, ThemePalette pal, float radiusPx) {
            super(ctx);
            this.pal = pal;
            this.radius = radiusPx;
            setWillNotDraw(false);
            float d = ctx.getResources().getDisplayMetrics().density;
            wavePaint.setStyle(Paint.Style.STROKE);
            wavePaint.setStrokeWidth(d * 0.7f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (w != lastW || h != lastH) {
                lastW = w;
                lastH = h;
                bounds.set(0, 0, w, h);
                clipPath.reset();
                clipPath.addRoundRect(bounds, radius, radius, Path.Direction.CW);

                bgPaint.setShader(new LinearGradient(
                        0f, h, w * 0.9f, 0f,
                        new int[]{pal.meter0, pal.meter1, pal.meter2},
                        new float[]{0f, 0.58f, 1f},
                        Shader.TileMode.CLAMP));

                wavePaint.setShader(new LinearGradient(
                        0f, 0f, w, 0f,
                        new int[]{
                                Color.argb(56, 120, 210, 255),
                                Color.argb(14, 120, 210, 255),
                                Color.argb(52, 92, 232, 255),
                                Color.argb(22, 92, 232, 255),
                                Color.argb(82, 164, 255, 218)
                        },
                        new float[]{0f, 0.22f, 0.56f, 0.78f, 1f},
                        Shader.TileMode.CLAMP));
            }

            int save = canvas.save();
            canvas.clipPath(clipPath);
            canvas.drawRect(bounds, bgPaint);

            float sx = w / 358f;
            float sy = (h * 0.44f) / 181f;
            for (int i = 0; i < 12; i++) {
                float y0 = (148f + i * 2.8f) * sy;
                float c1y = (220f - i * 2.6f) * sy;
                float c2y = (118f + i * 3.8f) * sy;
                float m1y = (146f + i * 1.3f) * sy;
                float c3y = (176f - i * 5.8f) * sy;
                float yEnd = (66f - i * 2.6f) * sy;

                wavePath.reset();
                wavePath.moveTo(0f, y0);
                wavePath.cubicTo(80f * sx, c1y, 135f * sx, c2y, 204f * sx, m1y);
                wavePath.cubicTo(273f * sx, 2f * m1y - c2y, 310f * sx, c3y, 358f * sx, yEnd);
                canvas.drawPath(wavePath, wavePaint);
            }
            canvas.restoreToCount(save);
        }
    }

    // Native vector icons matching WebUI's SVG iconography (Sparkle, Flame, Plug, Stats)
    private static final class CardIconView extends View {
        static final int SPARKLE = 0;
        static final int FLAME = 1;
        static final int PLUG = 2;
        static final int STATS = 3;

        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int targetColor;
        private ValueAnimator colorAnim;

        CardIconView(Context ctx, int kind, int color) {
            super(ctx);
            this.kind = kind;
            this.targetColor = color;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * 1.75f);
        }

        void setColor(int color) {
            if (targetColor == color) return;
            int from = paint.getColor();
            targetColor = color;
            if (colorAnim != null) {
                colorAnim.cancel();
                colorAnim = null;
            }
            if (!isLaidOut() || !MotionFx.animatorsEnabled()) {
                paint.setColor(color);
                invalidate();
                return;
            }
            colorAnim = ValueAnimator.ofFloat(0f, 1f);
            colorAnim.setDuration(220L);
            colorAnim.setInterpolator(MotionFx.EASE_OUT);
            colorAnim.addUpdateListener(a -> {
                paint.setColor(MotionFx.evalColor((Float) a.getAnimatedValue(), from, color));
                invalidate();
            });
            colorAnim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (colorAnim != null) {
                colorAnim.cancel();
                colorAnim = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight()) / 24f;
            if (s <= 0f) return;
            path.reset();
            if (kind == SPARKLE) {
                path.moveTo(12f * s, 3f * s);
                path.lineTo(13.9f * s, 8.1f * s);
                path.lineTo(19f * s, 10f * s);
                path.lineTo(13.9f * s, 11.9f * s);
                path.lineTo(12f * s, 17f * s);
                path.lineTo(10.1f * s, 11.9f * s);
                path.lineTo(5f * s, 10f * s);
                path.lineTo(10.1f * s, 8.1f * s);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(19f * s, 16f * s, 19f * s, 20f * s, paint);
                canvas.drawLine(17f * s, 18f * s, 21f * s, 18f * s, paint);
                canvas.drawLine(5f * s, 4f * s, 5f * s, 7f * s, paint);
                canvas.drawLine(3.5f * s, 5.5f * s, 6.5f * s, 5.5f * s, paint);
            } else if (kind == FLAME) {
                path.moveTo(12f * s, 3f * s);
                path.cubicTo(15.6f * s, 6.6f * s, 19f * s, 9.8f * s, 19f * s, 14f * s);
                path.cubicTo(19f * s, 17.9f * s, 15.9f * s, 21f * s, 12f * s, 21f * s);
                path.cubicTo(8.1f * s, 21f * s, 5f * s, 17.9f * s, 5f * s, 14f * s);
                path.cubicTo(5f * s, 9.8f * s, 8.4f * s, 6.6f * s, 12f * s, 3f * s);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(12f * s, 10.5f * s);
                path.cubicTo(13.8f * s, 12.2f * s, 14.8f * s, 13.6f * s, 14.8f * s, 15.2f * s);
                path.cubicTo(14.8f * s, 16.8f * s, 13.5f * s, 18f * s, 12f * s, 18f * s);
                path.cubicTo(10.5f * s, 18f * s, 9.2f * s, 16.8f * s, 9.2f * s, 15.2f * s);
                path.cubicTo(9.2f * s, 13.6f * s, 10.2f * s, 12.2f * s, 12f * s, 10.5f * s);
                canvas.drawPath(path, paint);
            } else if (kind == PLUG) {
                canvas.drawLine(8f * s, 3f * s, 8f * s, 7f * s, paint);
                canvas.drawLine(16f * s, 3f * s, 16f * s, 7f * s, paint);
                path.moveTo(6f * s, 7f * s);
                path.lineTo(18f * s, 7f * s);
                path.lineTo(18f * s, 11f * s);
                path.cubicTo(18f * s, 14.5f * s, 15.3f * s, 17f * s, 12f * s, 17f * s);
                path.cubicTo(8.7f * s, 17f * s, 6f * s, 14.5f * s, 6f * s, 11f * s);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(12f * s, 17f * s, 12f * s, 21f * s, paint);
            } else {
                canvas.drawLine(5f * s, 20f * s, 5f * s, 14f * s, paint);
                canvas.drawLine(12f * s, 20f * s, 12f * s, 4f * s, paint);
                canvas.drawLine(19f * s, 20f * s, 19f * s, 9f * s, paint);
            }
        }
    }

    // 12-cell precision LED battery matrix with smooth animated fill transitions
    private static final class LedSocMatrixView extends View {
        private static final int SEGMENTS = 12;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cell = new RectF();
        private final float corner;
        private int socPct = 0;
        private float displaySoc = 0f;
        private boolean hasBound = false;
        private boolean charging = false;
        private ValueAnimator socAnim;

        LedSocMatrixView(Context ctx) {
            super(ctx);
            corner = ctx.getResources().getDisplayMetrics().density * 1.5f;
        }

        void update(int soc, boolean chg) {
            int clamped = Math.max(0, Math.min(100, soc));
            boolean chgChanged = (this.charging != chg);
            boolean socChanged = (this.socPct != clamped);
            this.charging = chg;
            this.socPct = clamped;

            if (!hasBound || !isLaidOut() || !MotionFx.animatorsEnabled()) {
                hasBound = true;
                displaySoc = clamped;
                if (socAnim != null) { socAnim.cancel(); socAnim = null; }
                invalidate();
                return;
            }
            if (socChanged) {
                if (socAnim != null) socAnim.cancel();
                final float from = displaySoc;
                socAnim = ValueAnimator.ofFloat(from, clamped);
                socAnim.setDuration(280L);
                socAnim.setInterpolator(MotionFx.EASE_OUT);
                socAnim.addUpdateListener(a -> {
                    displaySoc = (Float) a.getAnimatedValue();
                    invalidate();
                });
                socAnim.start();
            } else if (chgChanged) {
                invalidate();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (socAnim != null) {
                socAnim.cancel();
                socAnim = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float gap = getResources().getDisplayMetrics().density * 3f;
            float cellW = (w - gap * (SEGMENTS - 1)) / SEGMENTS;
            int lit = displaySoc > 0.5f ? Math.max(1, Math.round((displaySoc / 100f) * SEGMENTS)) : 0;

            for (int i = 0; i < SEGMENTS; i++) {
                float x = i * (cellW + gap);
                if (i < lit) {
                    if (charging) {
                        paint.setColor(i >= lit - 2 ? Color.parseColor("#A4FFDA")
                                : (i >= 6 ? Color.parseColor("#5CE6D8") : Color.parseColor("#4CC6FF")));
                    } else {
                        paint.setColor(i >= 6 ? Color.parseColor("#7CE8D8") : Color.parseColor("#64BEFF"));
                    }
                } else {
                    paint.setColor(Color.argb(45, 255, 255, 255));
                }
                cell.set(x, 0f, x + cellW, h);
                canvas.drawRoundRect(cell, corner, corner, paint);
            }
        }
    }

    private static final class TabIconView extends View {
        static final int HOME = 0;
        static final int BATTERY = 1;
        static final int GEAR = 2;

        private final int kind;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cutoutPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private boolean selected = false;

        TabIconView(Context ctx, int kind, int color, int cutoutColor) {
            super(ctx);
            this.kind = kind;
            float d = ctx.getResources().getDisplayMetrics().density;
            fillPaint.setColor(color);
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setColor(color);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setStrokeWidth(d * 1.75f);
            cutoutPaint.setColor(cutoutColor);
            cutoutPaint.setStyle(Paint.Style.FILL);
        }

        void setState(int color, int cutoutColor, boolean sel) {
            if (fillPaint.getColor() != color || cutoutPaint.getColor() != cutoutColor || selected != sel) {
                fillPaint.setColor(color);
                strokePaint.setColor(color);
                cutoutPaint.setColor(cutoutColor);
                selected = sel;
                invalidate();
            }
        }

        private void buildHomePath(float ox, float oy, float s, boolean includeDoorCutout) {
            path.reset();
            if (includeDoorCutout) {
                path.moveTo(ox + 3.4f * s, oy + 10.6f * s);
                path.lineTo(ox + 12.0f * s, oy + 3.4f * s);
                path.lineTo(ox + 20.6f * s, oy + 10.6f * s);
                path.lineTo(ox + 20.6f * s, oy + 19.2f * s);
                path.quadTo(ox + 20.6f * s, oy + 20.8f * s, ox + 19.0f * s, oy + 20.8f * s);
                path.lineTo(ox + 14.6f * s, oy + 20.8f * s);
                path.lineTo(ox + 14.6f * s, oy + 15.2f * s);
                path.quadTo(ox + 14.6f * s, oy + 14.0f * s, ox + 13.4f * s, oy + 14.0f * s);
                path.lineTo(ox + 10.6f * s, oy + 14.0f * s);
                path.quadTo(ox + 9.4f * s, oy + 14.0f * s, ox + 9.4f * s, oy + 15.2f * s);
                path.lineTo(ox + 9.4f * s, oy + 20.8f * s);
                path.lineTo(ox + 5.0f * s, oy + 20.8f * s);
                path.quadTo(ox + 3.4f * s, oy + 20.8f * s, ox + 3.4f * s, oy + 19.2f * s);
                path.close();
            } else {
                path.moveTo(ox + 3.4f * s, oy + 10.6f * s);
                path.lineTo(ox + 12.0f * s, oy + 3.4f * s);
                path.lineTo(ox + 20.6f * s, oy + 10.6f * s);
                path.lineTo(ox + 20.6f * s, oy + 19.2f * s);
                path.quadTo(ox + 20.6f * s, oy + 20.8f * s, ox + 19.0f * s, oy + 20.8f * s);
                path.lineTo(ox + 5.0f * s, oy + 20.8f * s);
                path.quadTo(ox + 3.4f * s, oy + 20.8f * s, ox + 3.4f * s, oy + 19.2f * s);
                path.close();
            }
        }

        private void buildGearPath(float cx, float cy, float s) {
            // Continuous 6-tooth mechanical cogwheel silhouette (unmistakable Settings gear, NEVER a sun)
            final int teeth = 6;
            final float rOut = 9.7f * s;
            final float rIn = 7.1f * s;
            final double step = (Math.PI * 2.0) / teeth;
            path.reset();
            for (int i = 0; i < teeth; i++) {
                double base = -Math.PI / 2.0 + i * step;
                double a1 = base - step * 0.21;
                double a2 = base - step * 0.13;
                double a3 = base + step * 0.13;
                double a4 = base + step * 0.21;
                double a5 = base + step * 0.50;

                float x1 = cx + (float) Math.cos(a1) * rIn;
                float y1 = cy + (float) Math.sin(a1) * rIn;
                float x2 = cx + (float) Math.cos(a2) * rOut;
                float y2 = cy + (float) Math.sin(a2) * rOut;
                float x3 = cx + (float) Math.cos(a3) * rOut;
                float y3 = cy + (float) Math.sin(a3) * rOut;
                float x4 = cx + (float) Math.cos(a4) * rIn;
                float y4 = cy + (float) Math.sin(a4) * rIn;
                float x5 = cx + (float) Math.cos(a5) * rIn;
                float y5 = cy + (float) Math.sin(a5) * rIn;

                if (i == 0) path.moveTo(x1, y1);
                else path.lineTo(x1, y1);
                path.lineTo(x2, y2);
                path.lineTo(x3, y3);
                path.lineTo(x4, y4);
                path.lineTo(x5, y5);
            }
            path.close();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float s = Math.min(w, h) / 24f;
            if (s <= 0f) return;
            float ox = (w - 24f * s) * 0.5f;
            float oy = (h - 24f * s) * 0.5f;

            if (kind == HOME) {
                if (selected) {
                    buildHomePath(ox, oy, s, false);
                    canvas.drawPath(path, fillPaint);
                    rect.set(ox + 9.5f * s, oy + 13.8f * s, ox + 14.5f * s, oy + 20.9f * s);
                    canvas.drawRoundRect(rect, 1.5f * s, 1.5f * s, cutoutPaint);
                } else {
                    buildHomePath(ox, oy, s, true);
                    canvas.drawPath(path, strokePaint);
                }
            } else if (kind == BATTERY) {
                rect.set(ox + 2.0f * s, oy + 6.0f * s, ox + 18.6f * s, oy + 18.0f * s);
                if (selected) {
                    canvas.drawRoundRect(rect, 3.0f * s, 3.0f * s, fillPaint);
                    rect.set(ox + 19.6f * s, oy + 9.4f * s, ox + 22.0f * s, oy + 14.6f * s);
                    canvas.drawRoundRect(rect, 1.1f * s, 1.1f * s, fillPaint);
                    // Crisp dual-cell charge bars inside filled battery
                    rect.set(ox + 5.0f * s, oy + 9.0f * s, ox + 8.6f * s, oy + 15.0f * s);
                    canvas.drawRoundRect(rect, 1.0f * s, 1.0f * s, cutoutPaint);
                    rect.set(ox + 10.2f * s, oy + 9.0f * s, ox + 13.8f * s, oy + 15.0f * s);
                    canvas.drawRoundRect(rect, 1.0f * s, 1.0f * s, cutoutPaint);
                } else {
                    canvas.drawRoundRect(rect, 3.0f * s, 3.0f * s, strokePaint);
                    rect.set(ox + 19.8f * s, oy + 9.5f * s, ox + 22.0f * s, oy + 14.5f * s);
                    canvas.drawRoundRect(rect, 1.1f * s, 1.1f * s, fillPaint);
                    rect.set(ox + 5.2f * s, oy + 9.2f * s, ox + 8.4f * s, oy + 14.8f * s);
                    canvas.drawRoundRect(rect, 0.9f * s, 0.9f * s, fillPaint);
                    rect.set(ox + 10.0f * s, oy + 9.2f * s, ox + 13.2f * s, oy + 14.8f * s);
                    canvas.drawRoundRect(rect, 0.9f * s, 0.9f * s, fillPaint);
                }
            } else {
                float cx = ox + 12f * s;
                float cy = oy + 12f * s;
                buildGearPath(cx, cy, s);
                if (selected) {
                    canvas.drawPath(path, fillPaint);
                    canvas.drawCircle(cx, cy, 3.3f * s, cutoutPaint);
                } else {
                    canvas.drawPath(path, strokePaint);
                    canvas.drawCircle(cx, cy, 3.3f * s, strokePaint);
                }
            }
        }
    }

    private static final class BoltIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        BoltIconView(Context ctx, int color) {
            super(ctx);
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            path.reset();
            path.moveTo(w * 0.56f, h * 0.06f);
            path.lineTo(w * 0.16f, h * 0.56f);
            path.lineTo(w * 0.48f, h * 0.56f);
            path.lineTo(w * 0.40f, h * 0.94f);
            path.lineTo(w * 0.84f, h * 0.44f);
            path.lineTo(w * 0.52f, h * 0.44f);
            path.close();
            canvas.drawPath(path, paint);
        }
    }

    private static final class RefreshIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private final Path arrow = new Path();

        RefreshIconView(Context ctx, int color) {
            super(ctx);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * 1.8f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float pl = getPaddingLeft();
            float pt = getPaddingTop();
            float w = getWidth() - pl - getPaddingRight();
            float h = getHeight() - pt - getPaddingBottom();
            float s = Math.min(w, h);
            float cx = pl + w / 2f;
            float cy = pt + h / 2f;
            float r = s * 0.38f;
            arc.set(cx - r, cy - r, cx + r, cy + r);
            canvas.drawArc(arc, -150f, 130f, false, paint);
            canvas.drawArc(arc, 30f, 130f, false, paint);

            float ah = r * 0.42f;
            float tx = cx + r * 0.92f;
            float ty = cy - r * 0.34f;
            arrow.reset();
            arrow.moveTo(tx - ah, ty + ah * 0.1f);
            arrow.lineTo(tx, ty);
            arrow.lineTo(tx - ah * 0.12f, ty - ah);
            canvas.drawPath(arrow, paint);

            float bx = cx - r * 0.92f;
            float by = cy + r * 0.34f;
            arrow.reset();
            arrow.moveTo(bx + ah, by - ah * 0.1f);
            arrow.lineTo(bx, by);
            arrow.lineTo(bx + ah * 0.12f, by + ah);
            canvas.drawPath(arrow, paint);
        }
    }

    private static final class ChevronIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean expanded = false;

        ChevronIconView(Context ctx, int color) {
            this(ctx, color, 1.7f);
        }

        ChevronIconView(Context ctx, int color, float strokeDp) {
            super(ctx);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * strokeDp);
        }

        void setExpanded(boolean v) {
            expanded = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            path.reset();
            if (expanded) {
                path.moveTo(w * 0.22f, h * 0.62f);
                path.lineTo(w * 0.50f, h * 0.34f);
                path.lineTo(w * 0.78f, h * 0.62f);
            } else {
                path.moveTo(w * 0.22f, h * 0.38f);
                path.lineTo(w * 0.50f, h * 0.66f);
                path.lineTo(w * 0.78f, h * 0.38f);
            }
            canvas.drawPath(path, paint);
        }
    }

    private interface ToggleCallback {
        void onToggle(boolean checked);
    }

    private static final class TileBtn {
        final LinearLayout box;
        final TextView title;
        final TextView sub;
        final int radiusDp;
        boolean wasActive = false;
        TileBtn(LinearLayout box, TextView title, TextView sub, int radiusDp) {
            this.box = box; this.title = title; this.sub = sub; this.radiusDp = radiusDp;
        }
    }

    private static final class KvRow {
        final LinearLayout row;
        final TextView value;
        KvRow(LinearLayout row, TextView value) { this.row = row; this.value = value; }
        void set(String v, boolean visible) {
            row.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (visible) value.setText(v);
        }
    }

    private static final class ToggleRow {
        final LinearLayout row;
        final TextView title;
        final NativeSwitch toggle;
        final ThemePalette pal;
        ToggleRow(LinearLayout row, TextView title, NativeSwitch toggle, ThemePalette pal) {
            this.row = row; this.title = title; this.toggle = toggle; this.pal = pal;
        }
        void setEnabled(boolean en) {
            row.setEnabled(en);
            toggle.setEnabled(en);
            title.setTextColor(en ? pal.ink : pal.muted);
            toggle.setAlpha(en ? 1.0f : 0.6f);
        }
    }

    private static final class NativeSwitch extends View {
        private final ThemePalette pal;
        private final String a11yLabel;
        private final int padPx;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF thumbRect = new RectF();
        private boolean checked = false;
        private boolean initialized = false;
        private float progress = 0f;
        private ValueAnimator anim;

        NativeSwitch(Context ctx, ThemePalette pal, int trackW, int trackH, int thumbSize, int pad, String label) {
            super(ctx);
            this.pal = pal;
            this.padPx = pad;
            this.a11yLabel = label != null ? label : "开关";
            setLayoutParams(new LinearLayout.LayoutParams(trackW, trackH));
            trackPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setColor(Color.argb(34, 15, 23, 42));
            thumbPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setColor(Color.WHITE);
            MotionFx.bindSwitchAccessibility(this, a11yLabel, false);
        }

        boolean isChecked() { return checked; }

        void setChecked(boolean v) {
            if (initialized && checked == v) return;
            boolean firstBind = !initialized;
            initialized = true;
            checked = v;
            MotionFx.bindSwitchAccessibility(this, a11yLabel, checked);

            float target = checked ? 1f : 0f;
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
            if (firstBind || !isLaidOut() || !MotionFx.animatorsEnabled()) {
                progress = target;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(progress, target);
            anim.setDuration(230L);
            anim.setInterpolator(MotionFx.SPRING_POP);
            anim.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            float clamped = Math.max(0f, Math.min(1f, progress));
            trackPaint.setColor(MotionFx.evalColor(clamped, pal.swOff, pal.blue));
            canvas.drawRoundRect(0f, 0f, w, h, r, r, trackPaint);

            float thumbD = Math.max(2f, h - padPx * 2f);
            float thumbR = thumbD / 2f;
            float travel = Math.max(0f, w - padPx * 2f - thumbD);
            float pos = Math.max(-0.04f, Math.min(1.04f, progress));
            float stretch = (float) Math.sin(clamped * Math.PI) * (thumbD * 0.14f);
            float cx = padPx + thumbR + travel * pos;
            float halfW = thumbR + stretch * 0.5f;
            float left = Math.max(padPx * 0.5f, cx - halfW);
            float right = Math.min(w - padPx * 0.5f, cx + halfW);

            thumbRect.set(left, padPx + 1.5f, right, h - padPx + 1.5f);
            canvas.drawRoundRect(thumbRect, thumbR, thumbR, shadowPaint);
            thumbRect.set(left, padPx, right, h - padPx);
            canvas.drawRoundRect(thumbRect, thumbR, thumbR, thumbPaint);
        }
    }

    private static final class BatteryTabHost implements BatteryDetailsView.Host {
        private final MainActivity act;
        BatteryTabHost(MainActivity act) { this.act = act; }

        @Override
        public void onEditArchiveLimit() {
            act.showArchiveLimitDialog();
        }

        @Override
        public void onShowToast(String type, String msg) {
            act.showFloatingToast(type, msg);
        }
    }

    private static final class SettingsTabHost implements SettingsTabView.Host {
        private final MainActivity act;
        SettingsTabHost(MainActivity act) { this.act = act; }

        @Override
        public void onSelectChannel() {
            act.showChannelDialog();
        }

        @Override
        public void onDriverRowClicked() {
            if (act.lastDriverAction != null) {
                act.lastDriverAction.run();
            }
        }

        @Override
        public void onOpenDtboInfo() {
            act.showDtboInfoDialog();
        }

        @Override
        public void onClearFuse() {
            if (!act.busy && !act.dtboBusy) {
                act.runMutation("clear_fuse", "", "", "已清除开机熔断标记");
            }
        }

        @Override
        public void onToggleKeepAlive(boolean next) {
            act.handleKeepAliveToggle(next);
        }

        @Override
        public void onOpenUnfreezeSettings() {
            if (!ChargeMonitorService.isBatteryOptimizationIgnored(act)) {
                ChargeMonitorService.requestIgnoreBatteryOptimization(act);
            } else if (ChargeMonitorService.isColorOsDevice(act)) {
                act.showColorOsUnfreezeDialog();
            } else {
                ChargeMonitorService.openAppPowerSettings(act);
            }
        }

        @Override
        public void onEditArchiveLimit() {
            act.showArchiveLimitDialog();
        }

        @Override
        public void onSelectThemeMode(int mode) {
            if (ThemePalette.getThemeMode(act) == mode) return;
            ThemePalette.setThemeMode(act, mode);
            if (act.settingsTabView != null && MotionFx.animatorsEnabled()) {
                act.settingsTabView.animateThemeSelection(mode);
                act.mainHandler.postDelayed(() -> {
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        act.rebuildAndRebindUi();
                    }
                }, 145L);
            } else {
                act.rebuildAndRebindUi();
            }
        }

        @Override
        public void onExportDiag() {
            act.showDiagConfirmDialog();
        }

        @Override
        public void onViewLogs() {
            act.showLogsDialog();
        }

        @Override
        public void onCheckUpdate() {
            if (act.availableUpdate != null && act.availableUpdate.hasUpdate) {
                act.showUpdateDialog(act.availableUpdate, false);
            } else {
                act.checkForUpdates(true);
            }
        }

        @Override
        public void onOpenQqGroup() {
            act.openQqGroup();
        }

        @Override
        public void onCopyQqGroup() {
            act.copyQqGroupNumber("已复制 QQ 群号 " + QQ_GROUP_NUMBER);
        }

        @Override
        public void onOpenProjectRepo() {
            act.openReleaseUrl(PROJECT_REPO_URL);
        }
    }

    private static final class WattSeekListener implements SeekBar.OnSeekBarChangeListener {
        private final MainActivity activity;
        WattSeekListener(MainActivity activity) { this.activity = activity; }

        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
            if (fromUser) {
                int nextW = SLIDER_MIN_W + progress;
                if (nextW != activity.selectedWatt) {
                    MotionFx.hapticTick(seekBar);
                }
                activity.userTouchedWatt = true;
                activity.syncSliderUi(nextW);
            }
        }
        @Override public void onStartTrackingTouch(SeekBar seekBar) {}
        @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    }

    private static final class TabFadeThroughListener extends AnimatorListenerAdapter {
        private final MainActivity act;
        private final int gen;
        private final View outgoing;
        private final View incoming;
        private final boolean wide;
        private final float enterShift;
        private boolean canceled = false;

        TabFadeThroughListener(MainActivity act, int gen, View outgoing, View incoming,
                               boolean wide, float enterShift) {
            this.act = act;
            this.gen = gen;
            this.outgoing = outgoing;
            this.incoming = incoming;
            this.wide = wide;
            this.enterShift = enterShift;
        }

        @Override
        public void onAnimationCancel(Animator animation) {
            canceled = true;
            outgoing.animate().setListener(null);
            outgoing.setAlpha(1f);
            outgoing.setScaleX(1f);
            outgoing.setScaleY(1f);
            outgoing.setTranslationX(0f);
            outgoing.setTranslationY(0f);
        }

        @Override
        public void onAnimationEnd(Animator animation) {
            if (!canceled) {
                act.completeTabFadeThrough(gen, outgoing, incoming, wide, enterShift);
            }
        }
    }

    private static final class PredictiveBackHelper {
        static Object createCallback(Runnable onBack) {
            return (android.window.OnBackInvokedCallback) onBack::run;
        }

        static void register(Activity act, Object cb) {
            act.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    (android.window.OnBackInvokedCallback) cb);
        }

        static void unregister(Activity act, Object cb) {
            act.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) cb);
        }
    }
}
