package io.github.qimaoww.onepps;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ClipDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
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

public class MainActivity extends Activity {
    private static final int SLIDER_MIN_W = 18;
    private static final int SLIDER_MAX_W = 55;
    private static final long POLL_INTERVAL_MS = 2500L;

    private ThemePalette pal;
    private ExecutorService executor;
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
    private View connectedWrap;

    // Hero Deep Obsidian-Cobalt Precision Power Instrument
    private MeterCardView meterCard;
    private View meterStatusBar;
    private TextView meterStatusText;
    private TextView meterWattsVal;
    private TextView meterUsbLine;
    private BoltIconView meterSocBolt;
    private TextView meterSocVal;
    private LedSocMatrixView meterSocMatrix;
    private PowerTelemetryRailView meterPowerRail;
    private TextView meterTempVal;
    private TextView meterVoltVal;
    private TextView meterCurrVal;

    // Unified PPS Mode Card (Dynamic + optional KSU-linked DTBO switcher)
    private LinearLayout controlCard;
    private View ctlAccentBar;
    private TextView ctlTitleText;
    private TextView ctlStatusText;
    private LinearLayout engineTabBar;
    private LinearLayout tabDynBtn;
    private View tabDynDot;
    private TextView tabDynLabel;
    private LinearLayout tabDtboBtn;
    private View tabDtboDot;
    private TextView tabDtboLabel;

    // Tab A: Dynamic Mode Pane
    private LinearLayout dynamicPane;
    private TextView ctlNotice;
    private TextView ctlActionBtn;
    private LinearLayout ctlBody;

    // Mode A1: PJX110 Discrete (0 / 33W / 55W + flat 3-tier boost)
    private LinearLayout discreteGroup;
    private TileBtn discBtn0;
    private TileBtn discBtn33;
    private TileBtn discBtn55;
    private View boostDivider;
    private LinearLayout boost3Section;
    private TextView boost3Vbat;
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
    private View ufcsAccentBar;
    private TextView ufcsStatusText;
    private ToggleRow ufcsRow;
    private ToggleRow ufcsBootRow;

    // Collapsible Status Details Card
    private LinearLayout detailsCard;
    private ChevronIconView detailsChevron;
    private LinearLayout detailsBody;
    private KvRow kvDeviceKernel;
    private KvRow kvModule;
    private KvRow kvDtboFamily;
    private KvRow kvDtboMode;
    private KvRow kvDtboSha;
    private KvRow kvDtboRescue;
    private KvRow kvThermal;
    private KvRow kvCells;
    private KvRow kvUsbVi;
    private KvRow kvHealthProto;
    private KvRow kvFuse;
    private TextView toggleLogBtn;
    private TextView copyLogBtn;
    private ScrollView logScroll;
    private TextView logOutput;

    // Runtime state
    private boolean busy = false;
    private boolean dtboBusy = false;
    private boolean userTouchedWatt = false;
    private boolean isResumed = false;
    private boolean firstResumeHandled = false;
    private boolean detailsExpanded = false;
    private boolean detailsUserToggled = false;
    private boolean logsVisible = false;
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
    private String lastLogs = "";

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
        mainHandler = new Handler(Looper.getMainLooper());
        detailsExpanded = isWideLayout();
        rebuildUi();
        fetchStatus(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        isResumed = true;
        if (firstResumeHandled) {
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
        mainHandler.removeCallbacks(pollTask);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (!detailsUserToggled) {
            detailsExpanded = isWideLayout();
        }
        rebuildUi();
        if (lastDisconnected) {
            renderDisconnected(true);
        } else if (lastStatus != null) {
            renderStatus(lastStatus, lastViaDaemon);
        }
        if (logOutput != null && !lastLogs.isEmpty()) {
            logOutput.setText(lastLogs);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacks(pollTask);
        if (activeToast != null) {
            activeToast.cancel();
            activeToast = null;
        }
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

    private GradientDrawable gradientStrokeBox(int start, int end, int stroke, float radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(Math.max(1, dp(1)), stroke);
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
        boolean wide = isWideLayout();

        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(pal.page);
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
        int hPad = dp(wide ? 28 : 16);
        int vPadTop = dp(wide ? 24 : 16);
        int vPadBot = dp(wide ? 28 : 26);
        contentWrap.setPadding(hPad, vPadTop, hPad, vPadBot);

        int maxW = dp(1060);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(
                Math.min(screenW, maxW), ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        centerHolder.addView(contentWrap, wrapLp);

        outerScroll.addView(centerHolder, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootFrame.addView(outerScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Disconnected Hero Card (same integrated top bar silhouette)
        disconnectedCard = buildDisconnectedCard();
        disconnectedCard.setVisibility(View.GONE);
        contentWrap.addView(disconnectedCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Connected Content Area (flush 2-column on wide tablet, 1-column on phone)
        if (wide) {
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(buildMeterCard());
            LinearLayout dCard = buildDetailsCard();
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.topMargin = dp(16);
            leftCol.addView(dCard, dLp);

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
            addCardSpacing(stack, buildUfcsCard(), 14);
            addCardSpacing(stack, buildDetailsCard(), 0);
            connectedWrap = stack;
            contentWrap.addView(stack, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        setContentView(rootFrame);
        applySystemBarTheme();
        syncSliderUi(selectedWatt);
        applyDetailsVisibility();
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
        card.setBackground(roundedStrokeBox(pal.card, pal.cardStroke, 20, 1));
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

    private View buildHudAccentBar(int color) {
        View bar = new View(this);
        bar.setBackground(roundedBox(color, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(3), dp(14));
        lp.rightMargin = dp(8);
        bar.setLayoutParams(lp);
        return bar;
    }

    private TextView buildHelpBtn(Runnable onClick) {
        TextView btn = new TextView(this);
        btn.setText("?");
        btn.setTextColor(pal.muted);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 6, 1));
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }

    private int dialogTheme() {
        return pal.dark
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
    }

    private void showHelpDialog(String title, String message) {
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void showPpsHelp() {
        if ("slider".equals(currentPowerMode)) {
            showHelpDialog("动态模式",
                    "动态模式在内存中动态调节 PPS 功率上限（18–55W），不写任何分区，重启即还原原厂状态。\n\n"
                    + "「充电加速」开启 COOL_DOWN = 0 与亮屏不降流，完整保留原厂电压上限与高温保护。\n\n"
                    + "开启「开机自动应用」自带开机熔断保护：若上次加载异常未完成，下次开机自动熔断跳过。");
        } else if (currentCapDtbo) {
            showHelpDialog("PPS 模式说明",
                    "【动态模式（推荐）】\n"
                    + "在内存中启用 PPS，不刷任何分区，支持 原厂 / 33W / 55W 免重启热切（需拔线空闲切换）与三档充电加速：\n"
                    + "• 关闭：原厂第三方曲线（4.46V）与原厂温控；\n"
                    + "• 均衡加速：亮屏不降流 + 12 阶冰川曲线（4.565V），保留 FCL 与 41°C 原厂温控；\n"
                    + "• 极速：拦截 FCL 提前限流，4.570V 满血曲线，保留 4.585V 硬件兜底与高温保护。\n"
                    + "「开机自动应用」内置开机熔断保护，异常时下次开机自动跳过。\n\n"
                    + "【DTBO 模式（KSU 模块联动）】\n"
                    + "支持「全分区」与「补丁模式」，仅写入当前活动槽位并保留 AVB 校验，完成后需重启生效；更换模式前请先恢复原厂。与动态模式互斥，切回动态前请先恢复原厂 DTBO 并重启。");
        } else {
            showHelpDialog("动态模式与充电加速",
                    "动态模式在内存中启用 PPS，不写任何分区，支持 原厂 / 33W / 55W 免重启热切（需拔线空闲切换），重启即还原原厂状态。\n\n"
                    + "「充电加速」提供三档热切（均保留高温、接口过温、过流与 4.585V 硬件满充兜底）：\n"
                    + "• 关闭：原厂第三方曲线（4.46V）与原厂温控；\n"
                    + "• 均衡加速：解除亮屏 COOL_DOWN 与 LED_ON 降流，启用 12 阶冰川平滑曲线（4.565V），保留 FCL 保护与 41°C 原厂温控；\n"
                    + "• 极速：进一步拦截 FCL 提前限流，采用 4.570V 满血曲线并将 41–43°C 档位调至 4.5A/4A/3A。\n\n"
                    + "开启「开机自动应用」自带开机熔断保护：若上次加载异常未完成，下次开机自动熔断跳过。");
        }
    }

    private void showUfcsHelp() {
        showHelpDialog("UFCS 协议",
                "关闭 UFCS 立即生效，不写分区。关闭后不一定切换到 PPS，充电速度可能降低。\n\n"
                + "开启「重启后保持关闭」，下次开机自动关闭 UFCS。关掉主开关可恢复系统默认。");
    }

    private void showRescueDialog() {
        final String cmds = "sh /data/adb/PJX110_PPS_KSU/rescue/restore_stock.sh check last\n"
                + "sh /data/adb/PJX110_PPS_KSU/rescue/restore_stock.sh restore last";
        String msg = "若刷写 DTBO 后无法开机，请在 Recovery 挂载 /data 后先检查备份，确认无误再恢复（卸载模块不会撤销已写入的 DTBO）：\n\n"
                + cmds;
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("启动失败恢复")
                .setMessage(msg)
                .setNeutralButton("复制命令", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("OnePPS Rescue", cmds));
                        showFloatingToast("ok", "救援命令已复制");
                    }
                })
                .setPositiveButton("知道了", null)
                .show();
    }

    private View buildIntegratedTopBar(boolean connectedMode) {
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

        // Machined frosted dark glass capsule with crisp luminous 1dp rim: [ ● 通道 | ↻ ]
        LinearLayout cap = new LinearLayout(this);
        cap.setOrientation(LinearLayout.HORIZONTAL);
        cap.setGravity(Gravity.CENTER_VERTICAL);
        cap.setPadding(dp(10), 0, dp(4), 0);
        cap.setBackground(roundedStrokeBox(
                Color.parseColor("#5C08122C"), Color.parseColor("#4D8CD2FF"), 14, 1));

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(connectedMode ? Color.parseColor("#5CF2C8") : Color.parseColor("#FF8D85"));
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dotLp.rightMargin = dp(6);
        cap.addView(dot, dotLp);

        TextView tag = new TextView(this);
        tag.setText(connectedMode ? "读取中" : "未连接");
        tag.setTextColor(Color.parseColor("#F0F7FF"));
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        tag.setSingleLine(true);
        cap.addView(tag);

        View vDiv = new View(this);
        vDiv.setBackgroundColor(Color.parseColor("#4796D2FF"));
        LinearLayout.LayoutParams vDivLp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(11));
        vDivLp.leftMargin = dp(8);
        vDivLp.rightMargin = dp(2);
        cap.addView(vDiv, vDivLp);

        RefreshIconView ref = new RefreshIconView(this, Color.parseColor("#E4F2FF"));
        ref.setPadding(dp(6), dp(6), dp(6), dp(6));
        View.OnClickListener refreshClick = v -> {
            ref.animate().rotationBy(360f).setDuration(420).start();
            fetchStatus(false);
            if (currentCapDtbo && activeTabDtbo) {
                fetchDtboStatus(false);
            }
            if (logsVisible) fetchLogs();
        };
        ref.setOnClickListener(refreshClick);
        cap.setOnClickListener(refreshClick);
        cap.addView(ref, new LinearLayout.LayoutParams(dp(26), dp(26)));

        if (connectedMode) {
            channelDot = dot;
            channelTag = tag;
            refreshBtn = ref;
        }

        bar.addView(cap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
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

        card.addView(buildIntegratedTopBar(false));

        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#2496D2FF"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        divLp.topMargin = dp(14);
        divLp.bottomMargin = dp(14);
        card.addView(div, divLp);

        TextView title = new TextView(this);
        title.setText("未连接模块或 Root");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        TextView msg = new TextView(this);
        msg.setText("刷入 KSU 模块即可免 Root 联动，或授予 Root 权限后重试。");
        msg.setTextColor(Color.parseColor("#C7D2E4FF"));
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        msg.setLineSpacing(dp(4), 1.0f);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(8);
        card.addView(msg, mLp);

        TextView retry = new TextView(this);
        retry.setText("重新检测");
        retry.setTextColor(Color.WHITE);
        retry.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        retry.setTypeface(Typeface.DEFAULT_BOLD);
        retry.setGravity(Gravity.CENTER);
        retry.setBackground(gradientStrokeBox(pal.blueStart, pal.blueEnd, pal.blueRim, 12));
        retry.setOnClickListener(v -> fetchStatus(false));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        rLp.topMargin = dp(16);
        card.addView(retry, rLp);

        return card;
    }

    private MeterCardView buildMeterCard() {
        meterCard = new MeterCardView(this, pal, dp(22));
        meterCard.setOrientation(LinearLayout.VERTICAL);
        meterCard.setPadding(dp(18), dp(16), dp(18), dp(16));

        // 1. Integrated Brand + Device + Machined Frosted Channel Capsule
        meterCard.addView(buildIntegratedTopBar(true));

        // 2. Hero Power + Right Segmented LED SOC Matrix
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        midLp.topMargin = dp(14);
        midLp.bottomMargin = dp(12);
        mid.setLayoutParams(midLp);

        LinearLayout pLeft = new LinearLayout(this);
        pLeft.setOrientation(LinearLayout.VERTICAL);

        LinearLayout stRow = new LinearLayout(this);
        stRow.setOrientation(LinearLayout.HORIZONTAL);
        stRow.setGravity(Gravity.CENTER_VERTICAL);

        meterStatusBar = new View(this);
        meterStatusBar.setBackground(roundedBox(Color.parseColor("#80BEDCFF"), 2));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(dp(10), dp(3));
        sbLp.rightMargin = dp(6);
        stRow.addView(meterStatusBar, sbLp);

        meterStatusText = new TextView(this);
        meterStatusText.setText("读取中");
        meterStatusText.setTextColor(pal.meterSubtle);
        meterStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        meterStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        stRow.addView(meterStatusText);
        pLeft.addView(stRow);

        LinearLayout wRow = new LinearLayout(this);
        wRow.setOrientation(LinearLayout.HORIZONTAL);
        wRow.setBaselineAligned(true);
        LinearLayout.LayoutParams wRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wRowLp.topMargin = dp(3);
        wRow.setLayoutParams(wRowLp);

        meterWattsVal = new TextView(this);
        meterWattsVal.setText("0.00");
        meterWattsVal.setTextColor(Color.WHITE);
        meterWattsVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 42);
        meterWattsVal.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        meterWattsVal.setIncludeFontPadding(false);
        wRow.addView(meterWattsVal);

        TextView wUnit = new TextView(this);
        wUnit.setText(" W");
        wUnit.setTextColor(Color.parseColor("#7CC4FF"));
        wUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        wUnit.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        wRow.addView(wUnit);
        pLeft.addView(wRow);

        meterUsbLine = new TextView(this);
        meterUsbLine.setText("USB 输入 —");
        meterUsbLine.setTextColor(Color.parseColor("#D1D2E8FF"));
        meterUsbLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        meterUsbLine.setSingleLine(true);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.topMargin = dp(3);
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
        meterSocVal.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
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

        // 3. Real-time Wattage Telemetry Beam (0W — mid — PEAK)
        meterPowerRail = new PowerTelemetryRailView(this);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(22));
        prLp.bottomMargin = dp(12);
        meterCard.addView(meterPowerRail, prLp);

        // 4. Precision hairline + 3 cockpit telemetry columns with vertical dividers
        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#3396D2FF"));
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

        return meterCard;
    }

    private void addVerticalMeterDivider(LinearLayout parent) {
        View v = new View(this);
        v.setBackgroundColor(Color.parseColor("#2E96D2FF"));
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
        col.addView(k);

        TextView v = new TextView(this);
        v.setText("—");
        v.setTextColor(Color.WHITE);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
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

        // Card header: HUD accent bar + title + ? + live status
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleLeft = new LinearLayout(this);
        titleLeft.setOrientation(LinearLayout.HORIZONTAL);
        titleLeft.setGravity(Gravity.CENTER_VERTICAL);

        ctlAccentBar = buildHudAccentBar(pal.cyan);
        titleLeft.addView(ctlAccentBar);

        ctlTitleText = new TextView(this);
        ctlTitleText.setText("动态模式");
        ctlTitleText.setTextColor(pal.ink);
        ctlTitleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        ctlTitleText.setTypeface(Typeface.DEFAULT_BOLD);
        titleLeft.addView(ctlTitleText);

        TextView helpBtn = buildHelpBtn(this::showPpsHelp);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        hLp.leftMargin = dp(8);
        titleLeft.addView(helpBtn, hLp);

        head.addView(titleLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ctlStatusText = new TextView(this);
        ctlStatusText.setText("读取中");
        ctlStatusText.setTextColor(pal.muted);
        ctlStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        ctlStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(ctlStatusText);
        controlCard.addView(head);

        // Unified Engine Switcher: [ 动态模式 | DTBO 模式 ] (STRICTLY GONE when cap_dtbo == 0!)
        engineTabBar = new LinearLayout(this);
        engineTabBar.setOrientation(LinearLayout.HORIZONTAL);
        engineTabBar.setPadding(dp(3), dp(3), dp(3), dp(3));
        engineTabBar.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 12, 1));
        engineTabBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams tabBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        tabBarLp.topMargin = dp(14);
        controlCard.addView(engineTabBar, tabBarLp);

        tabDynBtn = buildEngineTabItem("动态模式", false);
        tabDynDot = tabDynBtn.getChildAt(0);
        tabDynLabel = (TextView) tabDynBtn.getChildAt(1);
        LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tdLp.rightMargin = dp(3);
        tabDynBtn.setOnClickListener(v -> switchEngineTab(false));
        engineTabBar.addView(tabDynBtn, tdLp);

        tabDtboBtn = buildEngineTabItem("DTBO 模式", true);
        tabDtboDot = tabDtboBtn.getChildAt(0);
        tabDtboLabel = (TextView) tabDtboBtn.getChildAt(1);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tbLp.leftMargin = dp(3);
        tabDtboBtn.setOnClickListener(v -> switchEngineTab(true));
        engineTabBar.addView(tabDtboBtn, tbLp);

        // ===== TAB A: DYNAMIC MODE PANE =====
        dynamicPane = new LinearLayout(this);
        dynamicPane.setOrientation(LinearLayout.VERTICAL);
        controlCard.addView(dynamicPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ctlNotice = new TextView(this);
        ctlNotice.setTextColor(pal.muted);
        ctlNotice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        ctlNotice.setLineSpacing(dp(4), 1.0f);
        ctlNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = dp(12);
        dynamicPane.addView(ctlNotice, nLp);

        ctlActionBtn = new TextView(this);
        ctlActionBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        ctlActionBtn.setTypeface(Typeface.DEFAULT_BOLD);
        ctlActionBtn.setGravity(Gravity.CENTER);
        ctlActionBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams actBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        actBtnLp.topMargin = dp(12);
        dynamicPane.addView(ctlActionBtn, actBtnLp);

        ctlBody = new LinearLayout(this);
        ctlBody.setOrientation(LinearLayout.VERTICAL);
        dynamicPane.addView(ctlBody, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Mode A1: PJX110 Discrete (原厂 / 33W / 55W + flat 3-tier boost)
        discreteGroup = new LinearLayout(this);
        discreteGroup.setOrientation(LinearLayout.VERTICAL);

        LinearLayout discRow = new LinearLayout(this);
        discRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = dp(14);
        discRow.setLayoutParams(drLp);

        discBtn0 = buildTileBtn("原厂", "", 0, dp(4), 70, () -> {
            if (!busy) runMutation("disable", "", "", "已切换原厂");
        });
        discBtn33 = buildTileBtn("33W", "11V / 3A", dp(4), dp(4), 70, () -> {
            if (!busy) runMutation("apply", "33", "", "已切换 33W");
        });
        discBtn55 = buildTileBtn("55W", "11V / 5A", dp(4), 0, 70, () -> {
            if (!busy) runMutation("apply", "55", "", "已切换 55W");
        });
        discRow.addView(discBtn0.box);
        discRow.addView(discBtn33.box);
        discRow.addView(discBtn55.box);
        discreteGroup.addView(discRow);

        boostDivider = buildHairline(14, 12);
        discreteGroup.addView(boostDivider);

        boost3Section = new LinearLayout(this);
        boost3Section.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bHead = new LinearLayout(this);
        bHead.setOrientation(LinearLayout.HORIZONTAL);
        bHead.setGravity(Gravity.CENTER_VERTICAL);

        TextView bLabel = new TextView(this);
        bLabel.setText("充电加速");
        bLabel.setTextColor(pal.ink);
        bLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        bLabel.setTypeface(Typeface.DEFAULT_BOLD);
        bHead.addView(bLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boost3Vbat = new TextView(this);
        boost3Vbat.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        boost3Vbat.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        boost3Vbat.setVisibility(View.GONE);
        bHead.addView(boost3Vbat);
        boost3Section.addView(bHead);

        LinearLayout bRow = new LinearLayout(this);
        bRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(10);
        bRow.setLayoutParams(brLp);

        boost3Btn0 = buildBoost3Btn("关闭", 0, 0, dp(4));
        boost3Btn1 = buildBoost3Btn("均衡加速", 1, dp(4), dp(4));
        boost3Btn2 = buildBoost3Btn("极速", 2, dp(4), 0);
        bRow.addView(boost3Btn0);
        bRow.addView(boost3Btn1);
        bRow.addView(boost3Btn2);
        boost3Section.addView(bRow);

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
        seg33 = buildTileBtn("33W", "", 0, dp(4), 50, () -> { if (!busy) { userTouchedWatt = true; syncSliderUi(33); } });
        seg45 = buildTileBtn("45W", "", dp(4), dp(4), 50, () -> { if (!busy) { userTouchedWatt = true; syncSliderUi(45); } });
        seg55 = buildTileBtn("55W", "", dp(4), 0, 50, () -> { if (!busy) { userTouchedWatt = true; syncSliderUi(55); } });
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
        sliderReadout.setTextColor(pal.cyan);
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
        applyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        applyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setBackground(gradientStrokeBox(pal.blueStart, pal.blueEnd, pal.blueRim, 12));
        applyBtn.setOnClickListener(v -> runMutation("apply", String.valueOf(selectedWatt), "", "已应用 " + selectedWatt + "W"));
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        aLp.rightMargin = dp(5);
        actRow.addView(applyBtn, aLp);

        disableBtn = new TextView(this);
        disableBtn.setText("还原原厂");
        disableBtn.setTextColor(pal.ink);
        disableBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        disableBtn.setTypeface(Typeface.DEFAULT_BOLD);
        disableBtn.setGravity(Gravity.CENTER);
        disableBtn.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 12, 1));
        disableBtn.setOnClickListener(v -> runMutation("disable", "", "", "已还原原厂"));
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(dp(112), dp(44));
        dsLp.leftMargin = dp(5);
        actRow.addView(disableBtn, dsLp);

        sliderGroup.addView(actRow);
        ctlBody.addView(sliderGroup);

        // Switches section
        switchDivider = buildHairline(14, 6);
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

        // Sub-row: [ 全分区 ] [ 补丁模式 ]  <--->  [ 槽位 B ]
        LinearLayout dtSubRow = new LinearLayout(this);
        dtSubRow.setOrientation(LinearLayout.HORIZONTAL);
        dtSubRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams dsrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dsrLp.topMargin = dp(14);
        dtSubRow.setLayoutParams(dsrLp);

        LinearLayout modeChips = new LinearLayout(this);
        modeChips.setOrientation(LinearLayout.HORIZONTAL);

        dtboFullBtn = new TextView(this);
        dtboFullBtn.setText("全分区");
        dtboFullBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboFullBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboFullBtn.setGravity(Gravity.CENTER);
        dtboFullBtn.setPadding(dp(12), 0, dp(12), 0);
        dtboFullBtn.setOnClickListener(v -> onDtboFullClicked());
        LinearLayout.LayoutParams dfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        dfLp.rightMargin = dp(6);
        modeChips.addView(dtboFullBtn, dfLp);

        dtboPatchBtn = new TextView(this);
        dtboPatchBtn.setText("补丁模式");
        dtboPatchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboPatchBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboPatchBtn.setGravity(Gravity.CENTER);
        dtboPatchBtn.setPadding(dp(12), 0, dp(12), 0);
        dtboPatchBtn.setOnClickListener(v -> onDtboPatchClicked());
        modeChips.addView(dtboPatchBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        dtSubRow.addView(modeChips, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        dtboSlotBadge = new TextView(this);
        dtboSlotBadge.setText("槽位 —");
        dtboSlotBadge.setTextColor(pal.muted);
        dtboSlotBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        dtboSlotBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        dtboSlotBadge.setGravity(Gravity.CENTER);
        dtboSlotBadge.setPadding(dp(10), 0, dp(10), 0);
        dtboSlotBadge.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 8, 1));
        dtSubRow.addView(dtboSlotBadge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(26)));
        dtboPane.addView(dtSubRow);

        // Amber pending reboot banner
        dtboRebootBanner = new LinearLayout(this);
        dtboRebootBanner.setOrientation(LinearLayout.HORIZONTAL);
        dtboRebootBanner.setGravity(Gravity.CENTER_VERTICAL);
        dtboRebootBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
        dtboRebootBanner.setBackground(roundedStrokeBox(pal.amberBg, pal.amberRimSoft, 12, 1));
        dtboRebootBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = dp(12);
        dtboPane.addView(dtboRebootBanner, rbLp);

        dtboRebootText = new TextView(this);
        dtboRebootText.setText("已写入，重启后生效");
        dtboRebootText.setTextColor(pal.amber);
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
        dtboRebootBtn.setPadding(dp(10), 0, dp(10), 0);
        dtboRebootBtn.setBackground(gradientStrokeBox(pal.amberStart, pal.amberEnd, pal.amberRim, 8));
        dtboRebootBtn.setOnClickListener(v -> confirmReboot());
        dtboRebootBanner.addView(dtboRebootBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));

        // DTBO status/error hint text
        dtboHintText = new TextView(this);
        dtboHintText.setTextColor(pal.muted);
        dtboHintText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        dtboHintText.setLineSpacing(dp(4), 1.0f);
        dtboHintText.setVisibility(View.GONE);
        LinearLayout.LayoutParams dhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dhLp.topMargin = dp(12);
        dtboPane.addView(dtboHintText, dhLp);

        // Verify error recovery row (replaces tiles cleanly — zero duplicate buttons!)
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
        dtboErrVerifyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        dtboErrVerifyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboErrVerifyBtn.setGravity(Gravity.CENTER);
        dtboErrVerifyBtn.setBackground(roundedStrokeBox(pal.tint, pal.tintStroke, 12, 1));
        dtboErrVerifyBtn.setOnClickListener(v -> fetchDtboStatus(false));
        LinearLayout.LayoutParams evLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        evLp.rightMargin = dp(4);
        dtboErrTools.addView(dtboErrVerifyBtn, evLp);

        dtboErrRescueBtn = new TextView(this);
        dtboErrRescueBtn.setText("启动失败恢复");
        dtboErrRescueBtn.setTextColor(pal.muted);
        dtboErrRescueBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        dtboErrRescueBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboErrRescueBtn.setGravity(Gravity.CENTER);
        dtboErrRescueBtn.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 12, 1));
        dtboErrRescueBtn.setOnClickListener(v -> showRescueDialog());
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

        dtboBtn0 = buildTileBtn("原厂", "", 0, dp(4), 70, () -> confirmDtboProfile("stock"));
        dtboBtn33 = buildTileBtn("33W", "11V / 3A", dp(4), dp(4), 70, () -> confirmDtboProfile("pps33"));
        dtboBtn55 = buildTileBtn("55W", "11V / 5A", dp(4), 0, 70, () -> confirmDtboProfile("pps55"));
        dtTiles.addView(dtboBtn0.box);
        dtTiles.addView(dtboBtn33.box);
        dtTiles.addView(dtboBtn55.box);
        dtboNormalWrap.addView(dtTiles);

        dtboNormalWrap.addView(buildHairline(14, 12));

        LinearLayout dtFoot = new LinearLayout(this);
        dtFoot.setOrientation(LinearLayout.HORIZONTAL);

        dtboVerifyBtn = new TextView(this);
        dtboVerifyBtn.setText("校验 DTBO");
        dtboVerifyBtn.setTextColor(pal.muted);
        dtboVerifyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboVerifyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboVerifyBtn.setGravity(Gravity.CENTER);
        dtboVerifyBtn.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 10, 1));
        dtboVerifyBtn.setOnClickListener(v -> fetchDtboStatus(false));
        LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        dvLp.rightMargin = dp(4);
        dtFoot.addView(dtboVerifyBtn, dvLp);

        dtboRescueBtn = new TextView(this);
        dtboRescueBtn.setText("启动失败恢复");
        dtboRescueBtn.setTextColor(pal.muted);
        dtboRescueBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboRescueBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboRescueBtn.setGravity(Gravity.CENTER);
        dtboRescueBtn.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 10, 1));
        dtboRescueBtn.setOnClickListener(v -> showRescueDialog());
        LinearLayout.LayoutParams drsLp = new LinearLayout.LayoutParams(0, dp(38), 1f);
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
        userSelectedTab = true;
        activeTabDtbo = toDtbo;
        if (toDtbo && lastDtbo == null && !dtboBusy) {
            fetchDtboStatus(false);
        }
        if (lastStatus != null) {
            renderStatus(lastStatus, lastViaDaemon);
        } else {
            renderEngineTabs(false);
        }
    }

    private void stylePrecisionSlider(SeekBar sb) {
        GradientDrawable trackBg = roundedStrokeBox(pal.inset, pal.insetStroke, 3, 1);
        GradientDrawable trackFg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, new int[]{pal.blueStart, pal.cyan});
        trackFg.setCornerRadius(dp(3));
        ClipDrawable clip = new ClipDrawable(trackFg, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[]{trackBg, clip});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        sb.setProgressDrawable(ld);

        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.RECTANGLE);
        thumb.setSize(dp(12), dp(18));
        thumb.setColor(Color.WHITE);
        thumb.setStroke(dp(2), pal.blue);
        thumb.setCornerRadius(dp(4));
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
        hLp.bottomMargin = dp(4);
        head.setLayoutParams(hLp);

        LinearLayout titleLeft = new LinearLayout(this);
        titleLeft.setOrientation(LinearLayout.HORIZONTAL);
        titleLeft.setGravity(Gravity.CENTER_VERTICAL);

        ufcsAccentBar = buildHudAccentBar(pal.muted);
        titleLeft.addView(ufcsAccentBar);

        TextView title = new TextView(this);
        title.setText("UFCS 协议");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleLeft.addView(title);

        TextView helpBtn = buildHelpBtn(this::showUfcsHelp);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        hbLp.leftMargin = dp(8);
        titleLeft.addView(helpBtn, hbLp);

        head.addView(titleLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ufcsStatusText = new TextView(this);
        ufcsStatusText.setText("默认");
        ufcsStatusText.setTextColor(pal.muted);
        ufcsStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        ufcsStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(ufcsStatusText);
        ufcsCard.addView(head);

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

    private LinearLayout buildDetailsCard() {
        detailsCard = buildCard();
        detailsCard.setPadding(dp(18), dp(14), dp(18), dp(14));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setMinimumHeight(dp(28));
        hdr.setOnClickListener(v -> {
            detailsUserToggled = true;
            detailsExpanded = !detailsExpanded;
            applyDetailsVisibility();
        });

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        left.addView(buildHudAccentBar(pal.accent));

        TextView title = new TextView(this);
        title.setText("状态详情");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        left.addView(title);
        hdr.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        detailsChevron = new ChevronIconView(this, pal.muted);
        hdr.addView(detailsChevron, new LinearLayout.LayoutParams(dp(18), dp(18)));
        detailsCard.addView(hdr);

        detailsBody = new LinearLayout(this);
        detailsBody.setOrientation(LinearLayout.VERTICAL);
        detailsBody.addView(buildHairline(10, 8));

        kvDeviceKernel = addKvRow(detailsBody, "设备 / 固件");
        kvModule = addKvRow(detailsBody, "内核模块");
        kvDtboFamily = addKvRow(detailsBody, "DTBO 固件 / 槽位");
        kvDtboMode = addKvRow(detailsBody, "DTBO 管理模式");
        kvDtboSha = addKvRow(detailsBody, "DTBO SHA256");
        kvDtboRescue = addKvRow(detailsBody, "原厂救援快照");
        kvThermal = addKvRow(detailsBody, "温控 / 亮屏");
        kvCells = addKvRow(detailsBody, "Cell 1 / Cell 2");
        kvUsbVi = addKvRow(detailsBody, "USB 电压 / 电流");
        kvHealthProto = addKvRow(detailsBody, "电池健康 / 协议");
        kvFuse = addKvRow(detailsBody, "开机熔断");

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(10);
        tools.setLayoutParams(tLp);

        toggleLogBtn = new TextView(this);
        toggleLogBtn.setText(logsVisible ? "收起日志" : "运行日志");
        toggleLogBtn.setTextColor(pal.accent);
        toggleLogBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        toggleLogBtn.setTypeface(Typeface.DEFAULT_BOLD);
        toggleLogBtn.setGravity(Gravity.CENTER);
        toggleLogBtn.setBackground(roundedStrokeBox(pal.tint, pal.tintStroke, 11, 1));
        toggleLogBtn.setOnClickListener(v -> {
            logsVisible = !logsVisible;
            toggleLogBtn.setText(logsVisible ? "收起日志" : "运行日志");
            logScroll.setVisibility(logsVisible ? View.VISIBLE : View.GONE);
            if (logsVisible) fetchLogs();
        });
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        lbLp.rightMargin = dp(4);
        tools.addView(toggleLogBtn, lbLp);

        copyLogBtn = new TextView(this);
        copyLogBtn.setText("复制日志");
        copyLogBtn.setTextColor(pal.accent);
        copyLogBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        copyLogBtn.setTypeface(Typeface.DEFAULT_BOLD);
        copyLogBtn.setGravity(Gravity.CENTER);
        copyLogBtn.setBackground(roundedStrokeBox(pal.tint, pal.tintStroke, 11, 1));
        copyLogBtn.setOnClickListener(v -> copyLogs());
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        cbLp.leftMargin = dp(4);
        tools.addView(copyLogBtn, cbLp);

        detailsBody.addView(tools);

        logScroll = new ScrollView(this);
        logScroll.setBackground(roundedStrokeBox(pal.logBg, pal.line, 12, 1));
        logScroll.setPadding(dp(12), dp(10), dp(12), dp(10));
        logScroll.setVisibility(logsVisible ? View.VISIBLE : View.GONE);
        logScroll.setOnTouchListener((v, ev) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });

        logOutput = new TextView(this);
        logOutput.setText(lastLogs.isEmpty() ? "点击「运行日志」读取内核与控制记录…" : lastLogs);
        logOutput.setTextColor(pal.muted);
        logOutput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        logOutput.setTypeface(Typeface.MONOSPACE);
        logOutput.setLineSpacing(dp(3), 1.0f);
        logOutput.setTextIsSelectable(true);
        logScroll.addView(logOutput);

        LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(156));
        lsLp.topMargin = dp(10);
        detailsBody.addView(logScroll, lsLp);

        detailsCard.addView(detailsBody);
        return detailsCard;
    }

    private void applyDetailsVisibility() {
        if (detailsBody != null) {
            detailsBody.setVisibility(detailsExpanded ? View.VISIBLE : View.GONE);
        }
        if (detailsChevron != null) {
            detailsChevron.setExpanded(detailsExpanded);
        }
    }

    private KvRow addKvRow(LinearLayout parent, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        TextView k = new TextView(this);
        k.setText(label);
        k.setTextColor(pal.muted);
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        row.addView(k, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView v = new TextView(this);
        v.setText("—");
        v.setTextColor(pal.ink);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        v.setGravity(Gravity.END);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vLp.leftMargin = dp(12);
        row.addView(v, vLp);

        parent.addView(row);
        return new KvRow(row, v);
    }

    private TileBtn buildTileBtn(String title, String sub, int leftM, int rightM, int heightDp, Runnable onClick) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, heightDp >= 60 ? 14 : 12, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(heightDp), 1f);
        lp.leftMargin = leftM;
        lp.rightMargin = rightM;
        box.setLayoutParams(lp);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(pal.ink);
        tvT.setTextSize(TypedValue.COMPLEX_UNIT_SP, heightDp >= 60 ? 18.5f : 16.5f);
        tvT.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvT.setGravity(Gravity.CENTER);
        box.addView(tvT);

        TextView tvS = null;
        if (sub != null && !sub.isEmpty()) {
            tvS = new TextView(this);
            tvS.setText(sub);
            tvS.setTextColor(pal.muted);
            tvS.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tvS.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(2);
            box.addView(tvS, sLp);
        }

        View bar = new View(this);
        bar.setBackground(roundedBox(pal.meterMint, 2));
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(22), dp(2.5f));
        bLp.topMargin = dp(4);
        box.addView(bar, bLp);

        box.setOnClickListener(v -> onClick.run());
        return new TileBtn(box, tvT, tvS, bar, heightDp >= 60 ? 14 : 12);
    }

    private TextView buildBoost3Btn(String label, int level, int leftM, int rightM) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(pal.muted);
        b.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 11, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        lp.leftMargin = leftM;
        lp.rightMargin = rightM;
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            if (busy || dtboBusy) return;
            String msg = level == 2 ? "已切换极速" : (level == 1 ? "已切换均衡加速" : "已关闭充电加速");
            runMutation("set_boost", String.valueOf(level), "", msg);
        });
        return b;
    }

    private ToggleRow addToggleRow(LinearLayout parent, String title, ToggleCallback cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(42));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        row.setLayoutParams(lp);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(pal.ink);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        NativeSwitch sw = new NativeSwitch(this, pal, dp(44), dp(25), dp(17), dp(3));
        View.OnClickListener toggleAction = v -> {
            if (busy || dtboBusy || !sw.isEnabled()) return;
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
        btn.box.setEnabled(clickable);
        btn.box.setAlpha((active || clickable) ? 1.0f : 0.42f);
        if (active) {
            btn.box.setBackground(gradientStrokeBox(pal.blueStart, pal.blueEnd, pal.blueRim, btn.radiusDp));
            btn.title.setTextColor(Color.WHITE);
            if (btn.sub != null) btn.sub.setTextColor(Color.parseColor("#CBE2FF"));
            btn.indicator.setVisibility(View.VISIBLE);
        } else {
            btn.box.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, btn.radiusDp, 1));
            btn.title.setTextColor(pal.ink);
            if (btn.sub != null) btn.sub.setTextColor(pal.muted);
            btn.indicator.setVisibility(View.GONE);
        }
    }

    private void styleBoost3(TextView btn, boolean active, int level, boolean clickable) {
        if (btn == null) return;
        btn.setEnabled(clickable);
        btn.setAlpha((active || clickable) ? 1.0f : 0.42f);
        if (active) {
            if (level == 2) {
                btn.setBackground(gradientStrokeBox(pal.turboStart, pal.turboEnd, pal.turboRim, 11));
            } else if (level == 1) {
                btn.setBackground(gradientStrokeBox(pal.amberStart, pal.amberEnd, pal.amberRim, 11));
            } else {
                btn.setBackground(gradientStrokeBox(pal.blueStart, pal.blueEnd, pal.blueRim, 11));
            }
            btn.setTextColor(Color.WHITE);
        } else {
            btn.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 11, 1));
            btn.setTextColor(pal.muted);
        }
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
            new AlertDialog.Builder(this, dialogTheme())
                    .setTitle("使用内置全分区模式")
                    .setMessage("校验当前槽的原厂、33W 和 55W 内置镜像。仅记录选择，不写入分区。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("选择全分区", (d, w) -> runDtboAction("dtbo_mode", "select_static", "正在校验内置镜像…", "已切换全分区模式"))
                    .show();
        } else if (lastDtboState.canPromote) {
            new AlertDialog.Builder(this, dialogTheme())
                    .setTitle("切换全分区模式")
                    .setMessage("重新生成并校验三个完整镜像。仅切换管理模式，不写入分区。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认切换", (d, w) -> runDtboAction("dtbo_mode", "promote", "正在生成并校验全分区镜像…", "已切换全分区模式"))
                    .show();
        }
    }

    private void onDtboPatchClicked() {
        if (busy || dtboBusy || lastDtboState == null) return;
        if (lastDtboState.canEnable) {
            String msg = (lastDtboState.otaPatch ? "仅为 OTA 换入的新原厂 DTBO 启用补丁。" : "")
                    + "检测驱动、DTBO 与 AVB，并保存精确原厂备份和救援快照。本操作不写入分区。";
            new AlertDialog.Builder(this, dialogTheme())
                    .setTitle("启用补丁模式")
                    .setMessage(msg)
                    .setNegativeButton("取消", null)
                    .setPositiveButton("检测并启用", (d, w) -> runDtboAction("dtbo_mode", "enable", "正在检测补丁并备份原厂 DTBO…", "已启用补丁模式"))
                    .show();
        } else if (lastDtboState.canRecheck) {
            new AlertDialog.Builder(this, dialogTheme())
                    .setTitle("重新检测补丁")
                    .setMessage("重新检测驱动、DTBO 与 AVB 资源。本操作不写入分区。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("重新检测", (d, w) -> runDtboAction("dtbo_mode", "recheck", "正在重新检测补丁…", "补丁检测完成"))
                    .show();
        }
    }

    private void confirmDtboProfile(String target) {
        if (busy || dtboBusy || lastDtboState == null || !lastDtboState.canProfile(target)) return;
        boolean stock = "stock".equals(target);
        String pLabel = dtboProfileLabel(target);
        String slot = (lastDtbo != null && !isEmpty(lastDtbo.get("slot"))) ? lastDtbo.get("slot") : "当前";
        String modeStr = "patch".equals(lastDtboState.mode) ? "补丁模式" : "全分区模式";
        String msg = "即将使用「" + modeStr + "」向当前活动槽位 " + slot + " 写入 " + pLabel + " DTBO 分区。\n\n"
                + "• 仅写入当前活动槽位，保留原始 AVB 校验并回读验证\n"
                + "• 写入前自动校验并保留原厂救援快照\n"
                + ("pps55".equals(target) ? "• 55W 需支持 5A PPS 的充电器与线材\n" : "")
                + "• 完成后需重启生效";

        new AlertDialog.Builder(this, dialogTheme())
                .setTitle(stock ? "确认恢复原厂 DTBO" : ("确认写入 " + pLabel + " DTBO"))
                .setMessage(msg)
                .setNegativeButton("取消", null)
                .setPositiveButton(stock ? "恢复原厂" : "确认写入", (d, w) ->
                        runDtboFlash(target, slot, pLabel))
                .show();
    }

    private void confirmReboot() {
        if (busy || dtboBusy) return;
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("立即重启设备")
                .setMessage("重启后新写入的 DTBO 配置将立即生效，确认现在重启？")
                .setNegativeButton("稍后手动重启", null)
                .setPositiveButton("立即重启", (d, w) -> {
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
            return charging ? "标准充电" : "未连接";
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

    // ---- Rendering ----

    private void renderDisconnected(boolean silent) {
        lastDisconnected = true;
        connectedWrap.setVisibility(View.GONE);
        disconnectedCard.setVisibility(View.VISIBLE);
        if (!silent) {
            showFloatingToast("err", "请刷入 KSU 模块免 Root 联动，或授予 Root 权限");
        }
    }

    private void renderEngineTabs(boolean dynLive) {
        if (!currentCapDtbo) {
            engineTabBar.setVisibility(View.GONE);
            ctlTitleText.setText("动态模式");
            dynamicPane.setVisibility(View.VISIBLE);
            dtboPane.setVisibility(View.GONE);
            return;
        }
        engineTabBar.setVisibility(View.VISIBLE);
        ctlTitleText.setText("PPS 模式");
        dynamicPane.setVisibility(activeTabDtbo ? View.GONE : View.VISIBLE);
        dtboPane.setVisibility(activeTabDtbo ? View.VISIBLE : View.GONE);

        boolean dtboLive = currentDtboActive
                || (lastDtboState != null && ("pps33".equals(lastDtboState.profile) || "pps55".equals(lastDtboState.profile)));

        styleEngineTab(tabDynBtn, tabDynDot, tabDynLabel, !activeTabDtbo, dynLive);
        styleEngineTab(tabDtboBtn, tabDtboDot, tabDtboLabel, activeTabDtbo, dtboLive);
    }

    private void styleEngineTab(LinearLayout btn, View dot, TextView label, boolean selected, boolean live) {
        if (selected) {
            btn.setBackground(gradientStrokeBox(pal.blueStart, pal.blueEnd, pal.blueRim, 9));
            label.setTextColor(Color.WHITE);
        } else {
            btn.setBackground(null);
            label.setTextColor(pal.muted);
        }
        dot.setVisibility(live ? View.VISIBLE : View.GONE);
        if (live) {
            GradientDrawable dBg = new GradientDrawable();
            dBg.setShape(GradientDrawable.OVAL);
            dBg.setColor(selected ? pal.meterMint : pal.green);
            dot.setBackground(dBg);
        }
    }

    private void renderDtboPane() {
        if (!currentCapDtbo || !activeTabDtbo) return;
        boolean locked = busy || dtboBusy;

        if (dtboBusy) {
            ctlAccentBar.setBackground(roundedBox(pal.cyan, 2));
            ctlStatusText.setText("校验中…");
            ctlStatusText.setTextColor(pal.cyan);
            dtboHintText.setText(isEmpty(dtboPhase) ? "正在校验 DTBO…" : dtboPhase);
            dtboHintText.setTextColor(pal.muted);
            dtboHintText.setVisibility(View.VISIBLE);
            dtboErrTools.setVisibility(View.GONE);
            dtboNormalWrap.setVisibility(View.GONE);
            dtboRebootBanner.setVisibility(View.GONE);
            dtboFullBtn.setEnabled(false);
            dtboPatchBtn.setEnabled(false);
            return;
        }

        if (!isEmpty(dtboReadError) || lastDtboState == null) {
            ctlAccentBar.setBackground(roundedBox(pal.amber, 2));
            ctlStatusText.setText("校验失败");
            ctlStatusText.setTextColor(pal.amber);
            dtboSlotBadge.setText("不可写入");
            dtboHintText.setText(!isEmpty(dtboReadError) ? dtboReadError : "DTBO 状态未读取，请重新校验。");
            dtboHintText.setTextColor(pal.amber);
            dtboHintText.setVisibility(View.VISIBLE);
            dtboErrTools.setVisibility(View.VISIBLE);
            dtboNormalWrap.setVisibility(View.GONE);
            dtboRebootBanner.setVisibility(View.GONE);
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
        styleDtboModeChip(dtboFullBtn, fullSelected, !locked && (st.canSelectStatic || st.canPromote));
        styleDtboModeChip(dtboPatchBtn, patchSelected, !locked && (st.canEnable || st.canRecheck));

        if (dtboNeedsReboot) {
            ctlAccentBar.setBackground(roundedBox(pal.amber, 2));
            ctlStatusText.setText("待重启生效");
            ctlStatusText.setTextColor(pal.amber);
            dtboRebootText.setText(isEmpty(dtboPendingTargetLabel) ? "已写入，重启后生效" : dtboPendingTargetLabel);
            dtboRebootBanner.setVisibility(View.VISIBLE);
        } else {
            dtboRebootBanner.setVisibility(View.GONE);
            if (!st.valid || "error".equals(st.mode)) {
                ctlAccentBar.setBackground(roundedBox(pal.amber, 2));
                ctlStatusText.setText("校验异常");
                ctlStatusText.setTextColor(pal.amber);
            } else if ("pps55".equals(st.profile) || "pps33".equals(st.profile)) {
                ctlAccentBar.setBackground(roundedBox(pal.cyan, 2));
                ctlStatusText.setText("DTBO " + dtboProfileLabel(st.profile));
                ctlStatusText.setTextColor(pal.green);
            } else {
                ctlAccentBar.setBackground(roundedBox(pal.cyan, 2));
                ctlStatusText.setText("原厂 DTBO");
                ctlStatusText.setTextColor(pal.muted);
            }
        }

        String hint = st.hint();
        if (!st.valid || "error".equals(st.mode)) {
            dtboHintText.setText(hint);
            dtboHintText.setTextColor(pal.amber);
            dtboHintText.setVisibility(View.VISIBLE);
            dtboErrTools.setVisibility(View.VISIBLE);
            dtboNormalWrap.setVisibility(View.GONE);
            return;
        }

        dtboErrTools.setVisibility(View.GONE);
        dtboNormalWrap.setVisibility(View.VISIBLE);
        if (!isEmpty(hint)) {
            dtboHintText.setText(hint);
            dtboHintText.setTextColor(pal.muted);
            dtboHintText.setVisibility(View.VISIBLE);
        } else {
            dtboHintText.setVisibility(View.GONE);
        }

        styleTile(dtboBtn0, "stock".equals(st.profile), !locked && st.canProfile("stock"));
        styleTile(dtboBtn33, "pps33".equals(st.profile), !locked && st.canProfile("pps33"));
        styleTile(dtboBtn55, "pps55".equals(st.profile), !locked && st.canProfile("pps55"));
        dtboVerifyBtn.setEnabled(!locked);
        dtboVerifyBtn.setAlpha(locked ? 0.5f : 1.0f);
    }

    private void styleDtboModeChip(TextView chip, boolean selected, boolean clickable) {
        chip.setEnabled(clickable);
        chip.setAlpha((selected || clickable) ? 1.0f : 0.45f);
        if (selected) {
            chip.setBackground(roundedStrokeBox(pal.tint, pal.blueRim, 9, 1));
            chip.setTextColor(pal.accent);
        } else {
            chip.setBackground(roundedStrokeBox(pal.inset, pal.insetStroke, 9, 1));
            chip.setTextColor(pal.muted);
        }
    }

    private void renderStatus(Map<String, String> d, boolean viaDaemon) {
        lastDisconnected = false;
        disconnectedCard.setVisibility(View.GONE);
        connectedWrap.setVisibility(View.VISIBLE);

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
        if (viaDaemon) {
            channelTag.setText("KSU 免 Root");
            dotBg.setColor(Color.parseColor("#5CF2C8"));
        } else if ("ksu_linked".equals(runMode)) {
            channelTag.setText("KSU 联动");
            dotBg.setColor(Color.parseColor("#5CF2C8"));
        } else {
            channelTag.setText("独立 Root");
            dotBg.setColor(Color.parseColor("#FFD275"));
        }
        channelDot.setBackground(dotBg);

        // 2. Deep Obsidian-Cobalt Precision Hero Meter
        double rUsbV = parseDoubleOrNaN(d.get("usb_v"));
        double rUsbI = parseDoubleOrNaN(d.get("usb_i"));
        double usbV = !Double.isNaN(rUsbV) ? (rUsbV > 100000 ? rUsbV / 1e6 : rUsbV / 1e3) : Double.NaN;
        double usbA = !Double.isNaN(rUsbI) ? (Math.abs(rUsbI) > 20000 ? Math.abs(rUsbI) / 1e6 : Math.abs(rUsbI) / 1e3) : Double.NaN;

        double rBattV = parseDoubleOrNaN(d.get("batt_v"));
        double battV = !Double.isNaN(rBattV) ? (rBattV > 20000 ? rBattV / 1e6 : rBattV / 1e3) : Double.NaN;
        double c1 = parseCellVolt(d.get("cell1_v"));
        double c2 = parseCellVolt(d.get("cell2_v"));
        boolean hasDualCell = capDualCell && !Double.isNaN(c1) && !Double.isNaN(c2);
        double displayBattV = hasDualCell ? (c1 + c2) : battV;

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
        boolean statusFull = "Full".equalsIgnoreCase(chgStatus);
        boolean charging = statusCharging || (!Double.isNaN(battMa) && battMa < -50) || (!Double.isNaN(usbV) && usbV > 4.0);
        String protoLabel = formatProtocolLabel(d, charging);
        String stateWord = statusFull ? "已充满" : (charging ? "充电中" : "放电中");
        meterStatusBar.setBackground(roundedBox(charging ? Color.parseColor("#5CF2C8") : Color.parseColor("#80BEDCFF"), 2));
        meterStatusText.setText(stateWord + " · " + protoLabel);
        meterStatusText.setTextColor(charging ? pal.meterMint : pal.meterSubtle);

        double pW = Double.NaN;
        if (!Double.isNaN(displayBattV) && !Double.isNaN(battMa)) {
            pW = displayBattV * Math.abs(battMa) / 1000.0;
        } else if (!Double.isNaN(usbV) && !Double.isNaN(usbA) && usbA > 0.05) {
            pW = Math.abs(usbV * usbA);
        }
        meterWattsVal.setText(!Double.isNaN(pW) ? String.format(Locale.US, "%.2f", pW) : "—");

        String usbSummary = "USB 输入 —";
        if (charging && !Double.isNaN(usbV) && usbV > 3.5) {
            if (!Double.isNaN(usbA) && usbA > 0.05) {
                usbSummary = String.format(Locale.US, "USB 输入 %.2f V · %.2f A", usbV, usbA);
            } else if (!Double.isNaN(pW) && pW > 0.5) {
                usbSummary = String.format(Locale.US, "USB 输入 %.2f V · %.2f A", usbV, pW / usbV);
            } else {
                usbSummary = String.format(Locale.US, "USB 输入 %.2f V", usbV);
            }
        }
        meterUsbLine.setText(usbSummary);

        int socInt = parseIntOr(d.get("soc"), -1);
        meterSocBolt.setVisibility(charging ? View.VISIBLE : View.GONE);
        meterSocVal.setText(socInt >= 0 ? (socInt + "%") : "--%");
        meterSocMatrix.update(socInt, charging);

        // Compute dynamic scale cap for the power telemetry beam
        int railCap = 55;
        if (!capPps) {
            railCap = (!Double.isNaN(pW) && pW > 65.0) ? 100 : 65;
        } else if (loaded && activeW > 0) {
            railCap = activeW;
        } else if (dtboActive && lastDtboState != null && "pps33".equals(lastDtboState.profile)) {
            railCap = 33;
        }
        if (!Double.isNaN(pW) && pW > railCap) {
            railCap = Math.max(railCap, (int) Math.ceil(pW / 10.0) * 10);
        }
        meterPowerRail.update(Double.isNaN(pW) ? 0.0 : pW, railCap, charging);

        double t10 = parseDoubleOrNaN(d.get("temp_x10"));
        meterTempVal.setText(!Double.isNaN(t10) ? String.format(Locale.US, "%.1f °C", t10 / 10.0) : "—");
        meterVoltVal.setText(!Double.isNaN(displayBattV) ? String.format(Locale.US, "%.3f V", displayBattV) : "—");
        if (!Double.isNaN(battMa)) {
            boolean isIn = statusCharging || battMa < 0;
            String sign = isIn ? "+" : "-";
            meterCurrVal.setText(String.format(Locale.US, "%s%.3f A", sign, Math.abs(battMa) / 1000.0));
        } else {
            meterCurrVal.setText("—");
        }

        // 3. Unified PPS Mode Card (hidden completely on generic devices!)
        if (!capPps && !capDtbo) {
            controlCard.setVisibility(View.GONE);
            if (!detailsUserToggled && !detailsExpanded) {
                detailsExpanded = true;
                applyDetailsVisibility();
            }
        } else {
            controlCard.setVisibility(View.VISIBLE);
            boolean dynLive = loaded && activeW > 0;
            renderEngineTabs(dynLive);

            if (activeTabDtbo && capDtbo) {
                renderDtboPane();
            } else {
                boolean canControlPps = koOk && !dtboActive;
                if (dtboActive) {
                    ctlAccentBar.setBackground(roundedBox(pal.amber, 2));
                    ctlStatusText.setText("DTBO 互斥");
                    ctlStatusText.setTextColor(pal.amber);
                    ctlNotice.setText("当前已运行 DTBO 模式，请先恢复原厂 DTBO 并重启后再用动态模式。");
                    ctlNotice.setTextColor(pal.muted);
                    ctlNotice.setVisibility(View.VISIBLE);
                    ctlBody.setVisibility(View.GONE);
                    if (capDtbo) {
                        ctlActionBtn.setText("前往 DTBO 模式恢复原厂");
                        ctlActionBtn.setTextColor(pal.accent);
                        ctlActionBtn.setBackground(roundedStrokeBox(pal.tint, pal.tintStroke, 12, 1));
                        ctlActionBtn.setOnClickListener(v -> switchEngineTab(true));
                        ctlActionBtn.setVisibility(View.VISIBLE);
                    } else {
                        ctlActionBtn.setVisibility(View.GONE);
                    }
                } else if (!koOk) {
                    ctlAccentBar.setBackground(roundedBox(pal.amber, 2));
                    ctlStatusText.setText("未适配");
                    ctlStatusText.setTextColor(pal.amber);
                    String baseMsg = !isEmpty(incompatReason) ? incompatReason : "当前固件或内核暂未适配动态模式。";
                    ctlNotice.setText(capDtbo ? (baseMsg + " 可切换至 DTBO 补丁模式尝试。") : baseMsg);
                    ctlNotice.setTextColor(pal.muted);
                    ctlNotice.setVisibility(View.VISIBLE);
                    ctlBody.setVisibility(View.GONE);
                    if (capDtbo) {
                        ctlActionBtn.setText("切换到 DTBO 模式");
                        ctlActionBtn.setTextColor(pal.accent);
                        ctlActionBtn.setBackground(roundedStrokeBox(pal.tint, pal.tintStroke, 12, 1));
                        ctlActionBtn.setOnClickListener(v -> switchEngineTab(true));
                        ctlActionBtn.setVisibility(View.VISIBLE);
                    } else {
                        ctlActionBtn.setVisibility(View.GONE);
                    }
                } else {
                    ctlBody.setVisibility(View.VISIBLE);
                    if (fuseTripped) {
                        ctlAccentBar.setBackground(roundedBox(pal.danger, 2));
                        ctlStatusText.setText("已熔断");
                        ctlStatusText.setTextColor(pal.danger);
                        ctlNotice.setText("上次开机加载未完成，已自动熔断并关闭开机自启。");
                        ctlNotice.setTextColor(pal.danger);
                        ctlNotice.setVisibility(View.VISIBLE);
                        ctlActionBtn.setText("清除熔断标记");
                        ctlActionBtn.setTextColor(pal.danger);
                        ctlActionBtn.setBackground(roundedStrokeBox(pal.dangerBg, pal.dangerRim, 12, 1));
                        ctlActionBtn.setOnClickListener(v -> runMutation("clear_fuse", "", "", "已清除开机熔断标记"));
                        ctlActionBtn.setVisibility(View.VISIBLE);
                    } else {
                        ctlAccentBar.setBackground(roundedBox(pal.cyan, 2));
                        ctlNotice.setVisibility(View.GONE);
                        ctlActionBtn.setVisibility(View.GONE);
                    }

                    if ("discrete".equals(powerMode)) {
                        int curP = loaded ? activeW : 0;
                        int curB = curP > 0 ? activeBoost : 0;
                        if (!fuseTripped) {
                            if (curP > 0) {
                                String st = curP + "W" + (curB == 2 ? " · 极速" : (curB == 1 ? " · 均衡" : " 运行中"));
                                ctlStatusText.setText(st);
                                ctlStatusText.setTextColor(pal.green);
                            } else {
                                ctlStatusText.setText(loaded ? "已热停用" : "就绪");
                                ctlStatusText.setTextColor(pal.muted);
                            }
                        }

                        discreteGroup.setVisibility(View.VISIBLE);
                        sliderGroup.setVisibility(View.GONE);
                        boost2Row.row.setVisibility(View.GONE);

                        styleTile(discBtn0, curP == 0, canControlPps && !busy && curP != 0);
                        styleTile(discBtn33, curP == 33, canControlPps && !busy && curP != 33);
                        styleTile(discBtn55, curP == 55, canControlPps && !busy && curP != 55);

                        boolean showBoost3 = capBoostMax >= 2;
                        boostDivider.setVisibility(showBoost3 ? View.VISIBLE : View.GONE);
                        boost3Section.setVisibility(showBoost3 ? View.VISIBLE : View.GONE);
                        if (showBoost3) {
                            boolean boostInteract = canControlPps && !busy && curP > 0;
                            boost3Section.setAlpha(curP > 0 ? 1.0f : 0.42f);
                            styleBoost3(boost3Btn0, curP > 0 && curB == 0, 0, boostInteract && curB != 0);
                            styleBoost3(boost3Btn1, curP > 0 && curB == 1, 1, boostInteract && curB != 1);
                            styleBoost3(boost3Btn2, curP > 0 && curB == 2, 2, boostInteract && curB != 2);

                            int vbatMv = parseIntOr(d.get("pps_full_vbat"), 0);
                            if (curP > 0 && curB > 0 && vbatMv > 3000) {
                                boost3Vbat.setText(String.format(Locale.US, "CV %.2f V", vbatMv / 1000.0));
                                boost3Vbat.setTextColor(curB == 2 ? pal.turbo : pal.amber);
                                boost3Vbat.setVisibility(View.VISIBLE);
                            } else {
                                boost3Vbat.setVisibility(View.GONE);
                            }
                        }
                    } else if ("slider".equals(powerMode)) {
                        if (!fuseTripped) {
                            if (loaded && activeW > 0) {
                                ctlStatusText.setText(activeW + "W" + (activeBoost > 0 ? " · 加速" : " 运行中"));
                                ctlStatusText.setTextColor(pal.green);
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
                            applyBtn.setAlpha(canControlPps ? 1.0f : 0.45f);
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
                        ppsFirstRow.toggle.setChecked(ppsFirstOn);
                        ppsFirstRow.setEnabled(canControlPps && !busy);
                    }
                }
            }
        }

        // 4. Dedicated UFCS Card
        ufcsCard.setVisibility(capUfcs ? View.VISIBLE : View.GONE);
        if (capUfcs) {
            ufcsAccentBar.setBackground(roundedBox(ufcsDisabled ? pal.green : pal.muted, 2));
            ufcsStatusText.setText(ufcsDisabled ? "已关闭" : "默认");
            ufcsStatusText.setTextColor(ufcsDisabled ? pal.green : pal.muted);
            ufcsRow.toggle.setChecked(ufcsDisabled);
            ufcsRow.setEnabled(!busy && !dtboBusy);
            ufcsBootRow.row.setVisibility(ufcsDisabled ? View.VISIBLE : View.GONE);
            ufcsBootRow.toggle.setChecked(ufcsBoot);
            ufcsBootRow.setEnabled(ufcsDisabled && !busy && !dtboBusy);
        }

        // 5. Status Details KV (strictly non-duplicated telemetry; DTBO rows strictly hidden when cap_dtbo == 0!)
        String fwOrKver = cleanFirmwareLabel(adapter, matchedFw, shortKver);
        String modTag = (modVer != null && !modVer.isEmpty()) ? (" (" + modVer + ")") : "";
        kvDeviceKernel.set(model + " · " + fwOrKver + modTag, true);

        if (koName != null && !koName.isEmpty()) {
            kvModule.set(koName + (loaded ? " · 已加载" : " · 未加载"), true);
            kvModule.value.setTextColor(loaded ? pal.green : pal.muted);
        } else {
            kvModule.set("", false);
        }

        boolean showDtboDetails = capDtbo && lastDtbo != null && lastDtboState != null;
        if (showDtboDetails) {
            String fam = !isEmpty(lastDtbo.get("dtbo_family")) ? lastDtbo.get("dtbo_family") : "—";
            String sl = !isEmpty(lastDtbo.get("slot")) ? lastDtbo.get("slot") : "—";
            kvDtboFamily.set(fam + " · 槽位 " + sl, true);

            boolean conflict = "1".equals(lastDtbo.get("trusted_slot_conflict"));
            kvDtboMode.set(lastDtboState.modeLabel() + (conflict ? " · 槽位冲突" : " · 校验一致"), true);
            kvDtboMode.value.setTextColor(conflict ? pal.danger : pal.green);

            String sha = lastDtbo.get("sha256");
            String shortSha = (sha != null && sha.length() >= 16)
                    ? (sha.substring(0, 8) + "…" + sha.substring(sha.length() - 7)) : "—";
            kvDtboSha.set(shortSha, true);

            boolean rOk = "1".equals(lastDtbo.get("rescue_ready"));
            String lastWr = lastDtbo.get("rescue_last_written_slot");
            String rTxt = rOk ? "已验证" : "写入前生成";
            if (!isEmpty(lastWr) && !"none".equals(lastWr)) rTxt += "（槽位 " + lastWr + "）";
            kvDtboRescue.set(rTxt, true);
            kvDtboRescue.value.setTextColor(rOk ? pal.green : pal.muted);
        } else {
            kvDtboFamily.set("", false);
            kvDtboMode.set("", false);
            kvDtboSha.set("", false);
            kvDtboRescue.set("", false);
        }

        String cdVal = d.get("cooldown_val");
        String cdVoter = d.get("cooldown_voter");
        boolean cdZero = "PPS_BOOST_VOTER".equals(cdVoter) || (activeBoost > 0 && "0".equals(cdVal));
        String cdStr = cdZero ? "COOL_DOWN = 0" : ((cdVal != null && !cdVal.isEmpty() && !cdVal.startsWith("-")) ? ("温控 " + cdVal) : "原厂温控");
        String ledStr = (loaded && activeBoost > 0 && ledFilterOk) ? "亮屏不降流" : "原厂亮屏";
        kvThermal.set(cdStr + " · " + ledStr, true);

        if (hasDualCell) {
            int deltaMv = (int) Math.round(Math.abs(c1 - c2) * 1000.0);
            kvCells.set(String.format(Locale.US, "%.3f / %.3f V · Δ%d mV", c1, c2, deltaMv), true);
        } else {
            kvCells.set("", false);
        }

        if (!Double.isNaN(usbV) && usbV > 1.0) {
            if (!Double.isNaN(usbA) && usbA > 0.01) {
                kvUsbVi.set(String.format(Locale.US, "%.2f V · %.2f A", usbV, usbA), true);
            } else {
                kvUsbVi.set(String.format(Locale.US, "%.2f V", usbV), true);
            }
        } else {
            kvUsbVi.set("—", true);
        }

        String soh = d.get("soh");
        String rawProto = d.get("usb_proto");
        StringBuilder hp = new StringBuilder();
        if (soh != null && !soh.isEmpty()) hp.append(soh).append("%");
        if (rawProto != null && !rawProto.isEmpty() && !"Unknown".equalsIgnoreCase(rawProto)) {
            if (hp.length() > 0) hp.append(" · ");
            hp.append(rawProto);
        }
        kvHealthProto.set(hp.toString(), hp.length() > 0);

        if (capPps) {
            kvFuse.set(fuseTripped ? "已熔断停用" : "正常待命", true);
            kvFuse.value.setTextColor(fuseTripped ? pal.danger : pal.green);
        } else {
            kvFuse.set("", false);
        }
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
                    renderDisconnected(silent);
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
            lastLogs = res.stderr.isEmpty() ? "未连接模块或 Root" : res.stderr.trim();
        } else {
            String txt = !res.stdout.trim().isEmpty() ? res.stdout.trim() : res.stderr.trim();
            lastLogs = txt.isEmpty() ? "暂无日志" : txt;
        }
        if (logOutput != null) {
            logOutput.setText(lastLogs);
            if (logsVisible) {
                logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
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
            final RootShell.Result logRes = logsVisible ? RootShell.callCtl(appCtx, "logs", "") : null;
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
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final Path wavePath = new Path();
        private final RectF bounds = new RectF();
        private final RectF rimBounds = new RectF();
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
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, d));
            rimPaint.setColor(pal.meterRim);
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
                float halfStroke = rimPaint.getStrokeWidth() / 2f;
                rimBounds.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke);
                clipPath.reset();
                clipPath.addRoundRect(bounds, radius, radius, Path.Direction.CW);

                bgPaint.setShader(new LinearGradient(
                        0f, h, w * 0.88f, 0f,
                        new int[]{pal.meter0, pal.meter1, pal.meter2, pal.meter3},
                        new float[]{0f, 0.48f, 0.85f, 1f},
                        Shader.TileMode.CLAMP));

                wavePaint.setShader(new LinearGradient(
                        0f, 0f, w, 0f,
                        new int[]{
                                Color.argb(62, 110, 200, 255),
                                Color.argb(14, 110, 200, 255),
                                Color.argb(58, 92, 232, 255),
                                Color.argb(24, 92, 232, 255),
                                Color.argb(92, 124, 255, 224)
                        },
                        new float[]{0f, 0.22f, 0.56f, 0.78f, 1f},
                        Shader.TileMode.CLAMP));
            }

            int save = canvas.save();
            canvas.clipPath(clipPath);
            canvas.drawRect(bounds, bgPaint);

            float sx = w / 358f;
            float sy = (h * 0.70f) / 181f;
            for (int i = 0; i < 14; i++) {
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

            canvas.drawRoundRect(rimBounds, radius, radius, rimPaint);
        }
    }

    // 12-cell precision LED battery matrix (zero circle clutter!)
    private static final class LedSocMatrixView extends View {
        private static final int SEGMENTS = 12;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cell = new RectF();
        private final float corner;
        private int socPct = 0;
        private boolean charging = false;

        LedSocMatrixView(Context ctx) {
            super(ctx);
            corner = ctx.getResources().getDisplayMetrics().density * 1.5f;
        }

        void update(int soc, boolean chg) {
            int clamped = Math.max(0, Math.min(100, soc));
            if (this.socPct != clamped || this.charging != chg) {
                this.socPct = clamped;
                this.charging = chg;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float gap = getResources().getDisplayMetrics().density * 3f;
            float cellW = (w - gap * (SEGMENTS - 1)) / SEGMENTS;
            int lit = socPct > 0 ? Math.max(1, Math.round((socPct / 100f) * SEGMENTS)) : 0;

            for (int i = 0; i < SEGMENTS; i++) {
                float x = i * (cellW + gap);
                if (i < lit) {
                    if (charging) {
                        paint.setColor(i >= lit - 2 ? Color.parseColor("#7CFFE0")
                                : (i >= 6 ? Color.parseColor("#4CE6DC") : Color.parseColor("#3BC8FF")));
                    } else {
                        paint.setColor(i >= 6 ? Color.parseColor("#64E8D8") : Color.parseColor("#56B8FF"));
                    }
                } else {
                    paint.setColor(Color.argb(42, 255, 255, 255));
                }
                cell.set(x, 0f, x + cellW, h);
                canvas.drawRoundRect(cell, corner, corner, paint);
            }
        }
    }

    // Real-time wattage output telemetry rail (0W — mid — PEAK XXW)
    private static final class PowerTelemetryRailView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF fillRect = new RectF();
        private final float d;
        private double watts = 0.0;
        private int capW = 55;
        private boolean charging = false;
        private int lastW = -1;

        PowerTelemetryRailView(Context ctx) {
            super(ctx);
            d = ctx.getResources().getDisplayMetrics().density;
            bgPaint.setColor(Color.parseColor("#6B060E22"));
            textPaint.setTextSize(d * 10f);
            textPaint.setTypeface(Typeface.MONOSPACE);
        }

        void update(double wVal, int cap, boolean chg) {
            this.watts = Math.max(0.0, wVal);
            this.capW = Math.max(10, cap);
            this.charging = chg;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float barH = d * 5f;
            float r = barH / 2f;
            trackRect.set(0f, 0f, w, barH);
            canvas.drawRoundRect(trackRect, r, r, bgPaint);

            float frac = (float) Math.max(0.03, Math.min(1.0, watts / capW));
            float fillW = Math.max(d * 8f, w * frac);
            if (charging) {
                if (w != lastW || fillPaint.getShader() == null) {
                    lastW = w;
                    fillPaint.setShader(new LinearGradient(
                            0f, 0f, w, 0f,
                            new int[]{Color.parseColor("#3598FF"), Color.parseColor("#4CE0FF"), Color.parseColor("#7CFFE0")},
                            new float[]{0f, 0.65f, 1f},
                            Shader.TileMode.CLAMP));
                }
            } else {
                fillPaint.setShader(null);
                fillPaint.setColor(Color.argb(115, 148, 200, 255));
            }
            fillRect.set(0f, 0f, fillW, barH);
            canvas.drawRoundRect(fillRect, r, r, fillPaint);

            float textY = h - d * 1f;
            textPaint.setColor(Color.argb(145, 190, 220, 255));
            textPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText("0W", 0f, textY, textPaint);

            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(Math.round(capW * 0.6f) + "W", w * 0.5f, textY, textPaint);

            textPaint.setColor(charging ? Color.parseColor("#7CFFE0") : Color.argb(170, 190, 220, 255));
            textPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("PEAK " + capW + "W", w, textY, textPaint);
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
            super(ctx);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * 1.7f);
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
        final View indicator;
        final int radiusDp;
        TileBtn(LinearLayout box, TextView title, TextView sub, View indicator, int radiusDp) {
            this.box = box; this.title = title; this.sub = sub; this.indicator = indicator; this.radiusDp = radiusDp;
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
        ToggleRow(LinearLayout row, TextView title, NativeSwitch toggle) {
            this.row = row; this.title = title; this.toggle = toggle;
        }
        void setEnabled(boolean en) {
            row.setEnabled(en);
            toggle.setEnabled(en);
            row.setAlpha(en ? 1.0f : 0.42f);
        }
    }

    private static final class NativeSwitch extends FrameLayout {
        private final ThemePalette pal;
        private final View thumb;
        private final int trackH;
        private final float d;
        private boolean checked = false;

        NativeSwitch(Context ctx, ThemePalette pal, int trackW, int trackH, int thumbSize, int pad) {
            super(ctx);
            this.pal = pal;
            this.trackH = trackH;
            this.d = ctx.getResources().getDisplayMetrics().density;
            setLayoutParams(new LinearLayout.LayoutParams(trackW, trackH));
            setPadding(pad, pad, pad, pad);

            thumb = new View(ctx);
            GradientDrawable thumbBg = new GradientDrawable();
            thumbBg.setShape(GradientDrawable.OVAL);
            thumbBg.setColor(Color.WHITE);
            thumb.setBackground(thumbBg);
            thumb.setElevation(3f);
            addView(thumb, new FrameLayout.LayoutParams(thumbSize, thumbSize, Gravity.START | Gravity.CENTER_VERTICAL));
            render();
        }

        boolean isChecked() { return checked; }

        void setChecked(boolean v) {
            checked = v;
            render();
        }

        private void render() {
            GradientDrawable track;
            if (checked) {
                track = new GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT, new int[]{pal.blueStart, pal.blueEnd});
                track.setStroke(Math.max(1, Math.round(d)), pal.blueRim);
            } else {
                track = new GradientDrawable();
                track.setColor(pal.swOff);
                track.setStroke(Math.max(1, Math.round(d)), pal.swOffStroke);
            }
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
