package io.github.qimaoww.onepps;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.util.Locale;
import java.util.Map;

import io.github.qimaoww.onepps.core.DiagnosticExporter;
import io.github.qimaoww.onepps.core.OplusProtocolHelper;
import io.github.qimaoww.onepps.core.RootShell;
import io.github.qimaoww.onepps.core.UpdateChecker;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.battery.BatteryDetailsView;
import io.github.qimaoww.onepps.ui.dialog.BattUnlockDialogs;
import io.github.qimaoww.onepps.ui.dialog.MainDialogs;
import io.github.qimaoww.onepps.ui.dialog.OnePpsDialog;
import io.github.qimaoww.onepps.ui.home.DriverStatusHelper;
import io.github.qimaoww.onepps.ui.home.DtboState;
import io.github.qimaoww.onepps.ui.home.HomeBackendController;
import io.github.qimaoww.onepps.ui.home.HomeControlSection;
import io.github.qimaoww.onepps.ui.home.HomeMeterSection;
import io.github.qimaoww.onepps.ui.home.HomeNavController;
import io.github.qimaoww.onepps.ui.home.SettingsStateBuilder;
import io.github.qimaoww.onepps.ui.settings.SettingsTabView;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.TelemetryScopeView;

/**
 * Manifest entrypoint Activity: coordinates lifecycle, responsive 3-tab shell, polling,
 * and modular home/battery/settings UI sections.
 */
public class MainActivity extends Activity implements ChargeMonitorService.StateListener {
    public static final String EXTRA_TAB = "extra_tab";
    public static final int TAB_CHARGE = HomeNavController.TAB_CHARGE;
    public static final int TAB_BATTERY = HomeNavController.TAB_BATTERY;
    public static final int TAB_SETTINGS = HomeNavController.TAB_SETTINGS;

    private static final String STATE_ACTIVE_TAB = "active_tab";
    private static final long POLL_INTERVAL_MS = 2500L;

    private ThemePalette pal;
    private Handler mainHandler;
    private Toast activeToast;
    private ChargeArchiveStore scopeStore;
    private int scopeChannel = TelemetryScopeView.CH_CURRENT;
    private String appVersionName = "1.3.1";

    // Modular controllers & sections
    private HomeBackendController backend;
    private HomeNavController navController;
    private HomeMeterSection meterSection;
    private HomeControlSection controlSection;
    private View connectedWrap;
    private BatteryDetailsView batteryTabView;
    private SettingsTabView settingsTabView;

    // UI runtime state
    private BroadcastReceiver oplusBatteryReceiver = null;
    private boolean isResumed = false;
    private boolean firstResumeHandled = false;
    private int selectedWatt = 55;
    private boolean userTouchedWatt = false;
    private String currentPowerMode = "discrete";
    private boolean currentCapDtbo = false;
    private boolean currentDtboActive = false;
    private boolean activeTabDtbo = false;
    private boolean userSelectedTab = false;

    private Map<String, String> lastStatus = null;
    private boolean lastViaDaemon = false;
    private boolean lastDisconnected = false;
    private String lastDisconnectedMsg = "";
    private boolean firstStatusRendered = false;
    private boolean lastWasDisconnectedVisible = false;
    private String lastDriverLabel = "读取中";
    private int lastDriverColor = 0;
    private Runnable lastDriverAction = null;

    private final Runnable pollTask = () -> {
        if (isResumed && backend != null && !backend.busy && !backend.dtboBusy) {
            backend.fetchStatus(true);
        }
        schedulePoll();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mainHandler = new Handler(Looper.getMainLooper());
        appVersionName = resolveAppVersionName();
        scopeStore = ChargeArchiveStore.get(getApplicationContext());
        ChargeMonitorService.syncServiceState(getApplicationContext());

        backend = new HomeBackendController(this, mainHandler, scopeStore, new BackendHost(this));

        int initialTab = TAB_CHARGE;
        if (savedInstanceState != null) {
            initialTab = HomeNavController.clampTab(savedInstanceState.getInt(STATE_ACTIVE_TAB, TAB_CHARGE));
        } else if (getIntent() != null && getIntent().hasExtra(EXTRA_TAB)) {
            initialTab = HomeNavController.clampTab(getIntent().getIntExtra(EXTRA_TAB, TAB_CHARGE));
        }
        navController = new HomeNavController(this, initialTab, this::onTabActivated);
        navController.initPredictiveBack();

        rebuildUi();
        backend.fetchStatus(false);
        backend.checkForUpdates(appVersionName, false);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_ACTIVE_TAB, navController != null ? navController.getActiveTab() : TAB_CHARGE);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.hasExtra(EXTRA_TAB) && navController != null) {
            navController.selectTab(intent.getIntExtra(EXTRA_TAB, TAB_CHARGE), true);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (navController != null && navController.getActiveTab() != TAB_CHARGE) {
            navController.selectTab(TAB_CHARGE, true);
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
                if (isResumed && isAlive() && lastStatus != null && !backend.busy && !backend.dtboBusy) {
                    renderStatus(lastStatus, lastViaDaemon);
                }
            });
        }
        int curTab = navController != null ? navController.getActiveTab() : TAB_CHARGE;
        if (batteryTabView != null) batteryTabView.setActiveVisible(curTab == TAB_BATTERY);
        if (meterSection != null) {
            meterSection.setScopeAnimating(curTab == TAB_CHARGE);
            meterSection.resumePulseIfActive(true);
        }
        renderSettingsState();
        if (firstResumeHandled) {
            if (meterSection != null) meterSection.refreshScopeFromStore();
            backend.fetchStatus(false);
        } else {
            firstResumeHandled = true;
        }
        schedulePoll();
    }

    @Override
    protected void onPause() {
        super.onPause();
        isResumed = false;
        if (batteryTabView != null) batteryTabView.setActiveVisible(false);
        if (meterSection != null) {
            meterSection.setScopeAnimating(false);
            meterSection.stopChargingPulse();
        }
        OplusProtocolHelper.unregisterReceiverQuietly(this, oplusBatteryReceiver);
        oplusBatteryReceiver = null;
        ChargeMonitorService.removeStateListener(this);
        mainHandler.removeCallbacks(pollTask);
    }

    @Override
    public void onKeepAliveStateChanged(boolean enabled, boolean running) {
        if (isAlive()) renderSettingsState();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildAndRebindUi();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        OnePpsDialog.dismissActive(this);
        if (navController != null) navController.cleanupPredictiveBack();
        if (meterSection != null) {
            meterSection.stopChargingPulse();
            meterSection.setScopeAnimating(false);
        }
        mainHandler.removeCallbacks(pollTask);
        if (batteryTabView != null) batteryTabView.onHostDestroy();
        if (activeToast != null) {
            activeToast.cancel();
            activeToast = null;
        }
        if (backend != null) backend.shutdown();
        if (!ChargeMonitorService.isRunning()) RootShell.closePersistentSession();
    }

    private boolean isAlive() {
        return !isFinishing() && !isDestroyed();
    }

    private boolean isWideLayout() {
        return getResources().getConfiguration().screenWidthDp >= 700;
    }

    private void schedulePoll() {
        mainHandler.removeCallbacks(pollTask);
        if (isResumed) mainHandler.postDelayed(pollTask, POLL_INTERVAL_MS);
    }

    private void showFloatingToast(String type, String msg) {
        if (msg == null || msg.isEmpty()) return;
        if (activeToast != null) activeToast.cancel();
        activeToast = Toast.makeText(this, msg, "err".equals(type) ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
        activeToast.show();
    }

    private void rebuildAndRebindUi() {
        OnePpsDialog.dismissActive(this);
        firstStatusRendered = false;
        if (meterSection != null) {
            meterSection.stopChargingPulse();
            meterSection.setScopeAnimating(false);
            scopeChannel = meterSection.getScopeChannel(scopeChannel);
        }
        if (controlSection != null) {
            selectedWatt = controlSection.getSelectedWatt();
            userTouchedWatt = controlSection.isUserTouchedWatt();
        }
        if (batteryTabView != null) batteryTabView.onHostDestroy();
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
        int curTab = navController != null ? navController.getActiveTab() : TAB_CHARGE;
        if (meterSection != null) meterSection.setScopeAnimating(isResumed && curTab == TAB_CHARGE);
        if (batteryTabView != null) {
            batteryTabView.updateLiveStatus(lastStatus, lastDisconnected);
            batteryTabView.setActiveVisible(isResumed && curTab == TAB_BATTERY);
        }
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
        pal = ThemePalette.of(ThemePalette.resolveDark(this));
        final boolean wide = isWideLayout();

        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(pal.page);
        getWindow().setBackgroundDrawable(new ColorDrawable(pal.page));

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        rootFrame.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ScrollView outerScroll = new ScrollView(this);
        outerScroll.setFillViewport(true);
        outerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        outerScroll.setVerticalScrollBarEnabled(false);

        FrameLayout centerHolder = new FrameLayout(this);
        LinearLayout contentWrap = new LinearLayout(this);
        contentWrap.setOrientation(LinearLayout.VERTICAL);
        contentWrap.setPadding(UiKit.dp(this, wide ? 28 : 16), UiKit.dp(this, wide ? 22 : 14),
                UiKit.dp(this, wide ? 28 : 16), UiKit.dp(this, wide ? 28 : 22));

        int availW = getResources().getDisplayMetrics().widthPixels - (wide ? UiKit.dp(this, 88) : 0);
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(
                Math.min(Math.max(UiKit.dp(this, 320), availW), UiKit.dp(this, 1040)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        centerHolder.addView(contentWrap, wrapLp);
        outerScroll.addView(centerHolder, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        meterSection = new HomeMeterSection(this, pal, new MeterHost(this));
        controlSection = new HomeControlSection(this, pal, selectedWatt, userTouchedWatt, new ControlHost(this));

        LinearLayout disconnectedCard = meterSection.buildDisconnectedCard();
        disconnectedCard.setVisibility(View.GONE);
        contentWrap.addView(disconnectedCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (wide) {
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(meterSection.buildMeterCard(scopeStore, scopeChannel));

            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.addView(controlSection.buildControlCard());
            LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            uLp.topMargin = UiKit.dp(this, 16);
            rightCol.addView(controlSection.buildUfcsCard(), uLp);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.topMargin = UiKit.dp(this, 16);
            rightCol.addView(controlSection.buildBattUnlockCard(), bLp);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 49f);
            leftLp.rightMargin = UiKit.dp(this, 9);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 51f);
            rightLp.leftMargin = UiKit.dp(this, 9);
            grid.addView(leftCol, leftLp);
            grid.addView(rightCol, rightLp);
            connectedWrap = grid;
            contentWrap.addView(grid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            LinearLayout stack = new LinearLayout(this);
            stack.setOrientation(LinearLayout.VERTICAL);
            UiKit.addCardSpacing(this, stack, meterSection.buildMeterCard(scopeStore, scopeChannel), 14);
            UiKit.addCardSpacing(this, stack, controlSection.buildControlCard(), 14);
            UiKit.addCardSpacing(this, stack, controlSection.buildUfcsCard(), 14);
            UiKit.addCardSpacing(this, stack, controlSection.buildBattUnlockCard(), 0);
            connectedWrap = stack;
            contentWrap.addView(stack, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        batteryTabView = new BatteryDetailsView(this, pal, wide, new BatteryTabHost(this));
        settingsTabView = new SettingsTabView(this, pal, wide, new SettingsTabHost(this));

        FrameLayout tabHost = new FrameLayout(this);
        tabHost.setClipChildren(true);
        tabHost.setClipToPadding(true);
        tabHost.addView(outerScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabHost.addView(batteryTabView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabHost.addView(settingsTabView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        navController.bindPanes(pal, wide, outerScroll, batteryTabView, settingsTabView);

        if (wide) {
            LinearLayout navRail = navController.buildTabletNavRail();
            navRail.setElevation(UiKit.dp(this, 2));
            shell.addView(navRail, new LinearLayout.LayoutParams(
                    UiKit.dp(this, 88), ViewGroup.LayoutParams.MATCH_PARENT));
            shell.addView(tabHost, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            shell.addView(tabHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            LinearLayout bottomNav = navController.buildBottomNavBar();
            bottomNav.setElevation(UiKit.dp(this, 4));
            shell.addView(bottomNav, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = sys.left; top = sys.top; right = sys.right; bottom = sys.bottom;
            } else {
                @SuppressWarnings("deprecation") int l = insets.getSystemWindowInsetLeft();
                @SuppressWarnings("deprecation") int t = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation") int r = insets.getSystemWindowInsetRight();
                @SuppressWarnings("deprecation") int b = insets.getSystemWindowInsetBottom();
                left = l; top = t; right = r; bottom = b;
            }
            LinearLayout navBar = navController.getBottomNavBar();
            if (wide || navBar == null) {
                v.setPadding(left, top, right, bottom);
            } else {
                v.setPadding(left, top, right, 0);
                navBar.setPadding(0, 0, 0, bottom);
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
        controlSection.syncSliderUi(selectedWatt);
        navController.selectTab(navController.getActiveTab(), false);
        renderSettingsState();
    }

    private void onTabActivated(int tab) {
        if (meterSection != null) meterSection.setScopeAnimating(isResumed && tab == TAB_CHARGE);
        if (batteryTabView != null) {
            batteryTabView.setActiveVisible(isResumed && tab == TAB_BATTERY);
            if (tab == TAB_BATTERY) batteryTabView.updateLiveStatus(lastStatus, lastDisconnected);
        }
        if (settingsTabView != null && tab == TAB_SETTINGS) {
            if (currentCapDtbo && backend.lastDtbo == null && !backend.dtboBusy) {
                backend.fetchDtboStatus(currentCapDtbo, true);
            }
            renderSettingsState();
        }
    }

    private void switchEngineTab(boolean toDtbo) {
        if (!currentCapDtbo) toDtbo = false;
        boolean changed = (activeTabDtbo != toDtbo);
        userSelectedTab = true;
        activeTabDtbo = toDtbo;
        if (changed && controlSection != null) controlSection.prepareEngineTabTransition();
        if (toDtbo && backend.lastDtbo == null && !backend.dtboBusy) {
            backend.fetchDtboStatus(currentCapDtbo, false);
        }
        if (lastStatus != null) {
            renderStatus(lastStatus, lastViaDaemon);
        } else if (controlSection != null) {
            controlSection.renderEngineTabs(currentCapDtbo, activeTabDtbo, false,
                    currentDtboActive, backend.lastDtboState, firstStatusRendered);
        }
        if (changed && controlSection != null) controlSection.runEngineTabEnterAnim(toDtbo);
    }

    private void renderDtboPane() {
        if (controlSection != null) {
            controlSection.renderDtboPane(currentCapDtbo, activeTabDtbo, backend.busy || backend.dtboBusy,
                    backend.dtboBusy, backend.dtboPhase, backend.dtboReadError, backend.lastDtboState,
                    backend.lastDtbo, backend.dtboNeedsReboot, backend.dtboPendingTargetLabel, firstStatusRendered);
        }
    }

    private void renderDisconnected(boolean silent, String customMsg) {
        boolean stateChanged = !lastWasDisconnectedVisible;
        lastDisconnected = true;
        lastWasDisconnectedVisible = true;
        lastDisconnectedMsg = customMsg == null ? "" : customMsg.trim();
        if (connectedWrap != null) connectedWrap.setVisibility(View.GONE);
        String displayMsg = meterSection != null
                ? meterSection.renderDisconnected(RootShell.getChannelMode(this), lastDisconnectedMsg, stateChanged)
                : lastDisconnectedMsg;
        if (batteryTabView != null) batteryTabView.updateLiveStatus(null, true);
        renderSettingsState();
        if (!silent) showFloatingToast("err", displayMsg);
    }

    private void renderStatus(Map<String, String> d, boolean viaDaemon) {
        boolean enteringFromDisconnected = lastWasDisconnectedVisible;
        lastDisconnected = false;
        lastWasDisconnectedVisible = false;
        if (meterSection != null && meterSection.getDisconnectedCard() != null) {
            meterSection.getDisconnectedCard().setVisibility(View.GONE);
        }
        if (connectedWrap != null) {
            connectedWrap.setVisibility(View.VISIBLE);
            if (enteringFromDisconnected && MotionFx.animatorsEnabled()) {
                MotionFx.animateEnterSlide(connectedWrap, 10f, 0L, 240L);
            }
        }
        ChargeMonitorService.updateColorOsBgAllowed(d.get("coloros_bg_allow"));

        String adapter = d.get("adapter");
        if (adapter == null || adapter.isEmpty()) adapter = "generic";
        String powerMode = d.get("cap_power_mode");
        currentPowerMode = powerMode == null ? "none" : powerMode;

        boolean capPps = "1".equals(d.get("cap_pps"));
        boolean capDtbo = "1".equals(d.get("cap_dtbo"));
        boolean loaded = "1".equals(d.get("loaded"));
        boolean koOk = "1".equals(d.get("ko_supported"));
        boolean dtboActive = "1".equals(d.get("dtbo_active"));
        boolean fuseTripped = "1".equals(d.get("fuse_tripped"));
        boolean bootDeferred = "1".equals(d.get("boot_deferred")) && !loaded && !fuseTripped;
        int configW = UiKit.parseIntOr(d.get("config_w"), 0);

        currentCapDtbo = capDtbo;
        currentDtboActive = dtboActive;
        if (!capDtbo) {
            activeTabDtbo = false;
        } else if (!userSelectedTab && dtboActive) {
            activeTabDtbo = true;
            if (backend.lastDtbo == null && !backend.dtboBusy) backend.fetchDtboStatus(currentCapDtbo, true);
        }

        String model = d.get("model");
        if (model == null || model.isEmpty()) model = adapter.toUpperCase(Locale.US);
        boolean isKsuActive = viaDaemon || "ksu_linked".equals(d.get("run_mode"));

        if (meterSection != null) {
            meterSection.renderTelemetry(d, viaDaemon, adapter, model, capPps, isResumed, firstStatusRendered);
        }
        if (controlSection != null) {
            controlSection.renderControlAndUfcs(d, isKsuActive, capPps, capDtbo, activeTabDtbo, dtboActive,
                    backend.lastDtboState, backend.lastDtbo, backend.dtboNeedsReboot,
                    backend.dtboPendingTargetLabel, backend.dtboPhase, backend.dtboReadError, firstStatusRendered);
            selectedWatt = controlSection.getSelectedWatt();
        }

        DriverStatusHelper.EvalResult eval = DriverStatusHelper.evaluate(
                pal, d, adapter, d.get("ko_name"), loaded, isKsuActive, dtboActive, koOk,
                bootDeferred, configW, selectedWatt, new DriverActionsHost(this));
        lastDriverLabel = eval.driverLabel;
        lastDriverColor = eval.driverColor;
        lastDriverAction = eval.driverAction;
        if (controlSection != null) controlSection.applyKoBanner(eval, firstStatusRendered);

        firstStatusRendered = true;
        if (capDtbo && backend.lastDtbo == null && !backend.dtboBusy && UiKit.isEmpty(backend.dtboReadError)) {
            backend.fetchDtboStatus(currentCapDtbo, true);
        }
        if (batteryTabView != null) batteryTabView.updateLiveStatus(d, false);
        renderSettingsState();
    }

    private void renderSettingsState() {
        if (settingsTabView == null || pal == null || backend == null) return;
        settingsTabView.render(SettingsStateBuilder.build(
                this, pal, isWideLayout(), appVersionName,
                lastDisconnected, lastStatus, lastViaDaemon,
                backend.lastDtbo, backend.lastDtboState, backend.dtboBusy,
                lastDriverLabel, lastDriverColor, lastDriverAction,
                scopeStore, backend.diagExporting, backend.updateChecking, backend.availableUpdate,
                ChargeMonitorService.isEnabled(this),
                ChargeMonitorService.isColorOsDevice(this),
                ChargeMonitorService.isBatteryOptimizationIgnored(this),
                ChargeMonitorService.getColorOsBgAllowed() == 1));
    }

    private void renderUpdateState() {
        if (navController != null && backend != null) {
            navController.setHasUpdate(backend.availableUpdate != null && backend.availableUpdate.hasUpdate);
        }
        renderSettingsState();
    }

    private void showChannelDialog() {
        if (backend.busy || backend.dtboBusy) {
            showFloatingToast("warn", "请等待当前操作完成");
            return;
        }
        MainDialogs.showChannelDialog(this, pal, RootShell.getChannelMode(this),
                mode -> backend.onChannelSelected(mode, lastDisconnected));
    }

    private void showArchiveLimitDialog() {
        if (scopeStore == null) return;
        MainDialogs.showArchiveLimitDialog(this, pal, scopeStore.getMaxArchives(), clamped -> {
            scopeStore.setMaxArchives(clamped);
            if (batteryTabView != null) batteryTabView.refreshLimitDisplay();
            renderSettingsState();
            showFloatingToast("ok", "存档上限已设为 " + clamped + " 次");
        });
    }

    private void showLogsDialog() {
        final MainDialogs.LogsHolder[] box = new MainDialogs.LogsHolder[1];
        box[0] = MainDialogs.showLogsDialog(this, pal, backend.lastLogs, backend::copyLogs, backend::fetchLogs, () -> {
            if (backend.dialogLogsHolder == box[0]) backend.dialogLogsHolder = null;
        });
        backend.dialogLogsHolder = box[0];
        backend.fetchLogs();
    }

    private void showDiagConfirmDialog() {
        if (backend.diagExporting) {
            showFloatingToast("warn", "正在采集中，请稍候");
            return;
        }
        MainDialogs.showDiagConfirmDialog(this, pal, backend::startDiagnosticExport);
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
                MainDialogs.showColorOsUnfreezeDialog(this, pal, () -> ChargeMonitorService.openAppPowerSettings(this));
            } else {
                showFloatingToast("ok", "已开启后台保活记录");
            }
        } else {
            showFloatingToast("ok", "已关闭后台保活");
        }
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

    public static String formatProtocolLabelPublic(Map<String, String> d, boolean charging) {
        boolean plugged = charging || "1".equals(d.get("usb_online")) || "1".equals(d.get("wireless_online"));
        boolean wireless = "1".equals(d.get("wireless_online"));
        int fast = UiKit.parseIntOr(d.get("usb_fast_chg_type"), -1);
        if (fast < 0) {
            int fc = UiKit.parseIntOr(d.get("fast_charge"), -1);
            if (fc >= 2) fast = fc;
        }
        return OplusProtocolHelper.resolveProtocol(
                Build.VERSION.SDK_INT, charging, plugged, wireless,
                -1, fast, UiKit.parseIntOr(d.get("ppschg_ing"), -1),
                UiKit.parseIntOr(d.get("vooc_active"), 0), d.get("usb_proto"));
    }

    // ---- Host Bridges ----

    private static final class DriverActionsHost implements DriverStatusHelper.Actions {
        private final MainActivity act;
        DriverActionsHost(MainActivity act) { this.act = act; }
        @Override public void onOpenChannelDialog() { act.showChannelDialog(); }
        @Override public void onApplyWatts(int w, String okMsg) {
            if (!act.backend.busy) act.backend.runMutation("apply", String.valueOf(w), "", okMsg);
        }
        @Override public void onConfirmKoReboot(String reason) {
            if (!act.backend.busy && !act.backend.dtboBusy) {
                MainDialogs.confirmKoReboot(act, act.pal, reason, act.backend::triggerReboot);
            }
        }
    }

    private static final class BackendHost implements HomeBackendController.Host {
        private final MainActivity act;
        BackendHost(MainActivity act) { this.act = act; }
        @Override public boolean isAlive() { return act.isAlive(); }
        @Override public void onBusyChanged(boolean busy) {
            if (act.controlSection != null) act.controlSection.setBusy(busy || act.backend.dtboBusy);
            if (act.currentCapDtbo && act.activeTabDtbo) act.renderDtboPane();
        }
        @Override public void onShowToast(String type, String msg) { act.showFloatingToast(type, msg); }
        @Override public void onDisconnected(boolean silent, String errMsg) { act.renderDisconnected(silent, errMsg); }
        @Override public void onStatusLoaded(Map<String, String> data, boolean viaDaemon) {
            act.lastStatus = data;
            act.lastViaDaemon = viaDaemon;
            act.renderStatus(data, viaDaemon);
        }
        @Override public void onMutationSucceeded() {
            act.userTouchedWatt = false;
            if (act.controlSection != null) act.controlSection.setUserTouchedWatt(false);
        }
        @Override public void onChannelResetForSwitch() {
            act.userTouchedWatt = false;
            if (act.controlSection != null) act.controlSection.setUserTouchedWatt(false);
            act.activeTabDtbo = false;
            act.userSelectedTab = false;
            act.currentCapDtbo = false;
            act.currentDtboActive = false;
            act.lastStatus = null;
            act.renderSettingsState();
        }
        @Override public void onDtboUpdated() {
            if (act.lastStatus != null) act.renderStatus(act.lastStatus, act.lastViaDaemon);
            else act.renderDtboPane();
        }
        @Override public void onDiagStateChanged() { act.renderSettingsState(); }
        @Override public void onDiagReady(DiagnosticExporter.BundleResult res) {
            MainDialogs.showDiagResultDialog(act, act.pal, res,
                    () -> act.backend.saveDiagBundleToDownloads(res),
                    () -> act.backend.shareDiagBundle(res),
                    act::showFloatingToast);
        }
        @Override public void onUpdateStateChanged() { act.renderUpdateState(); }
        @Override public void onShowUpdateDialog(UpdateChecker.CheckResult info, boolean allowIgnore) {
            MainDialogs.showUpdateDialog(act, act.pal, info, allowIgnore,
                    () -> act.backend.openReleaseUrl(info.htmlUrl),
                    () -> act.backend.ignoreUpdateTag(info.latestTag));
        }
        @Override public void onStopPoll() { act.mainHandler.removeCallbacks(act.pollTask); }
        @Override public void onSchedulePoll() { act.schedulePoll(); }
    }

    private static final class MeterHost implements HomeMeterSection.Host {
        private final MainActivity act;
        MeterHost(MainActivity act) { this.act = act; }
        @Override public void onOpenChannelDialog() { act.showChannelDialog(); }
        @Override public void onRefreshClicked() {
            act.backend.fetchStatus(false);
            if (act.currentCapDtbo && act.activeTabDtbo) act.backend.fetchDtboStatus(act.currentCapDtbo, false);
        }
        @Override public void onOpenDiagDialog() { act.showDiagConfirmDialog(); }
        @Override public void onOpenBatteryTab() {
            if (act.navController != null) act.navController.selectTab(TAB_BATTERY, true);
        }
    }

    private static final class ControlHost implements HomeControlSection.Host {
        private final MainActivity act;
        ControlHost(MainActivity act) { this.act = act; }
        @Override public boolean isBusy() { return act.backend.busy; }
        @Override public boolean isDtboBusy() { return act.backend.dtboBusy; }
        @Override public void onShowPpsHelp() { MainDialogs.showPpsHelp(act, act.pal, act.currentPowerMode, act.currentCapDtbo); }
        @Override public void onShowUfcsHelp() { MainDialogs.showUfcsHelp(act, act.pal); }
        @Override public void onShowBattUnlockHelp() { BattUnlockDialogs.showHelp(act, act.pal); }
        @Override public void onConfirmBattUnlockStock() {
            BattUnlockDialogs.showStockConfirm(act, act.pal,
                    () -> act.backend.runMutation("batt_unlock_preset", "stock", "", "已恢复全部解容参数为原厂策略"));
        }
        @Override public void onConfirmBattUnlockStandard(Map<String, String> st) {
            BattUnlockDialogs.showStandardConfirm(act, act.pal, st,
                    () -> act.backend.runMutation("batt_unlock_preset", "standard", "", "已启用标准解容"));
        }
        @Override public void onConfirmToggleReserveSoc(boolean disableReserve) {
            BattUnlockDialogs.confirmToggleReserveSoc(act, act.pal, disableReserve,
                    () -> act.backend.runMutation("batt_unlock_param", "reserve_soc", disableReserve ? "1" : "0",
                            disableReserve ? "已解除 3% 预留电量" : "已恢复原厂 3% 预留电量"));
        }
        @Override public void onOpenBattUnlockSingleParam(String key, Map<String, String> st) {
            BattUnlockDialogs.showSingleParamDialog(act, act.pal, key, st,
                    (k, v) -> act.backend.runMutation("batt_unlock_param", k, String.valueOf(v), "参数已更新"),
                    act::showFloatingToast);
        }
        @Override public void onOpenBattUnlockBatchCustom(Map<String, String> st) {
            BattUnlockDialogs.showBatchCustomDialog(act, act.pal, st,
                    (t, s, fx, fn, dd) -> act.backend.runMutation(
                            "batt_unlock_batch", t + "," + s + "," + fx + "," + fn + "," + dd, "", "已应用自定义解容参数"),
                    act::showFloatingToast);
        }
        @Override public void onConfirmClearDeepCounts(int count) {
            BattUnlockDialogs.confirmClearDeepCounts(act, act.pal, count,
                    () -> act.backend.runMutation("batt_unlock_param", "clear_deep", "0", "已归零深放计数"));
        }
        @Override public void onSwitchEngineTab(boolean toDtbo) { act.switchEngineTab(toDtbo); }
        @Override public void onRunMutation(String action, String arg1, String arg2, String okMsg) {
            act.backend.runMutation(action, arg1, arg2, okMsg);
        }
        @Override public void onDtboFullClicked() {
            if (!act.backend.busy && !act.backend.dtboBusy) {
                MainDialogs.showDtboFullDialog(act, act.pal, act.backend.lastDtboState, act.backend::runDtboAction);
            }
        }
        @Override public void onDtboPatchClicked() {
            if (!act.backend.busy && !act.backend.dtboBusy) {
                MainDialogs.showDtboPatchDialog(act, act.pal, act.backend.lastDtboState, act.backend::runDtboAction);
            }
        }
        @Override public void onDtboProfileClicked(String target) {
            if (act.backend.busy || act.backend.dtboBusy || act.backend.lastDtboState == null
                    || !act.backend.lastDtboState.canProfile(target)) return;
            String slot = (act.backend.lastDtbo != null && !UiKit.isEmpty(act.backend.lastDtbo.get("slot")))
                    ? act.backend.lastDtbo.get("slot") : "当前";
            String pLabel = DtboState.profileLabel(target);
            MainDialogs.confirmDtboProfile(act, act.pal, act.backend.lastDtboState, act.backend.lastDtbo, target,
                    () -> act.backend.runDtboFlash(target, slot, pLabel));
        }
        @Override public void onDtboVerifyClicked() { act.backend.fetchDtboStatus(act.currentCapDtbo, false); }
        @Override public void onDtboRescueClicked() {
            MainDialogs.showRescueDialog(act, act.pal, act::showFloatingToast);
        }
        @Override public void onDtboRebootClicked() {
            if (!act.backend.busy && !act.backend.dtboBusy) {
                MainDialogs.confirmReboot(act, act.pal, act.backend::triggerReboot);
            }
        }
    }

    private static final class BatteryTabHost implements BatteryDetailsView.Host {
        private final MainActivity act;
        BatteryTabHost(MainActivity act) { this.act = act; }
        @Override public void onEditArchiveLimit() { act.showArchiveLimitDialog(); }
        @Override public void onShowToast(String type, String msg) { act.showFloatingToast(type, msg); }
    }

    private static final class SettingsTabHost implements SettingsTabView.Host {
        private final MainActivity act;
        SettingsTabHost(MainActivity act) { this.act = act; }
        @Override public void onSelectChannel() { act.showChannelDialog(); }
        @Override public void onDriverRowClicked() { if (act.lastDriverAction != null) act.lastDriverAction.run(); }
        @Override public void onOpenDtboInfo() {
            if (!act.currentCapDtbo) return;
            MainDialogs.showDtboInfoDialog(act, act.pal, act.backend.lastDtbo, act.backend.lastDtboState, act.backend.dtboBusy,
                    () -> act.backend.fetchDtboStatus(act.currentCapDtbo, true),
                    () -> MainDialogs.showRescueDialog(act, act.pal, act::showFloatingToast),
                    () -> {
                        if (act.navController != null) act.navController.selectTab(TAB_CHARGE, true);
                        act.switchEngineTab(true);
                    });
        }
        @Override public void onClearFuse() {
            if (!act.backend.busy && !act.backend.dtboBusy) act.backend.runMutation("clear_fuse", "", "", "已清除开机熔断标记");
        }
        @Override public void onToggleKeepAlive(boolean next) { act.handleKeepAliveToggle(next); }
        @Override public void onOpenUnfreezeSettings() {
            if (!ChargeMonitorService.isBatteryOptimizationIgnored(act)) {
                ChargeMonitorService.requestIgnoreBatteryOptimization(act);
            } else if (ChargeMonitorService.isColorOsDevice(act)) {
                MainDialogs.showColorOsUnfreezeDialog(act, act.pal,
                        () -> ChargeMonitorService.openAppPowerSettings(act));
            } else {
                ChargeMonitorService.openAppPowerSettings(act);
            }
        }
        @Override public void onEditArchiveLimit() { act.showArchiveLimitDialog(); }
        @Override public void onSelectThemeMode(int mode) {
            if (ThemePalette.getThemeMode(act) == mode) return;
            ThemePalette.setThemeMode(act, mode);
            if (act.settingsTabView != null && MotionFx.animatorsEnabled()) {
                act.settingsTabView.animateThemeSelection(mode);
                act.mainHandler.postDelayed(() -> {
                    if (act.isAlive()) act.rebuildAndRebindUi();
                }, 145L);
            } else {
                act.rebuildAndRebindUi();
            }
        }
        @Override public void onExportDiag() { act.showDiagConfirmDialog(); }
        @Override public void onViewLogs() { act.showLogsDialog(); }
        @Override public void onCheckUpdate() {
            if (act.backend.availableUpdate != null && act.backend.availableUpdate.hasUpdate) {
                MainDialogs.showUpdateDialog(act, act.pal, act.backend.availableUpdate, false,
                        () -> act.backend.openReleaseUrl(act.backend.availableUpdate.htmlUrl), null);
            } else {
                act.backend.checkForUpdates(act.appVersionName, true);
            }
        }
        @Override public void onOpenQqGroup() { act.backend.openQqGroup(); }
        @Override public void onCopyQqGroup() {
            act.backend.copyQqGroupNumber("已复制 QQ 群号 " + HomeBackendController.QQ_GROUP_NUMBER);
        }
        @Override public void onOpenProjectRepo() { act.backend.openReleaseUrl(HomeBackendController.PROJECT_REPO_URL); }
    }
}
