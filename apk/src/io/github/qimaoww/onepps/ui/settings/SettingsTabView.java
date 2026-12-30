package io.github.qimaoww.onepps.ui.settings;

import io.github.qimaoww.onepps.core.UpdateChecker;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class SettingsTabView extends FrameLayout {

    public interface Host {
        void onSelectChannel();
        void onDriverRowClicked();
        void onOpenDtboInfo();
        void onClearFuse();
        void onToggleKeepAlive(boolean next);
        void onOpenUnfreezeSettings();
        void onEditArchiveLimit();
        void onSelectThemeMode(int mode);
        void onExportDiag();
        void onViewLogs();
        void onCheckUpdate();
        void onOpenQqGroup();
        void onCopyQqGroup();
        void onOpenProjectRepo();
    }

    public static final class State {
        public String appVersion = "1.2.9";
        public String headerPill = "v1.2.9";
        public String channelLabel = "读取中";
        public int channelColor = 0;
        public String deviceFwLabel = "读取中";
        public String driverLabel = "读取中";
        public int driverColor = 0;
        public boolean driverClickable = false;
        public boolean showDtbo = false;
        public String dtboLabel = "—";
        public int dtboColor = 0;
        public boolean showFuse = true;
        public boolean fuseTripped = false;
        public boolean keepAliveEnabled = false;
        public boolean showUnfreezeRow = true;
        public String unfreezeTitle = "ColorOS 防冻结设置";
        public boolean unfreezeAllowed = false;
        public String unfreezeBadge = "去设置";
        public int maxArchives = ChargeArchiveStore.DEFAULT_MAX_ARCHIVES;
        public int themeMode = ThemePalette.THEME_SYSTEM;
        public boolean diagExporting = false;
        public boolean updateChecking = false;
        public boolean hasUpdate = false;
        public String latestUpdateTag = "";
    }

    private static final boolean SHOW_QQ_GROUP = false;

    private final Context ctx;
    private final ThemePalette pal;
    private final Host host;
    private final boolean wide;

    private TextView headerVersionPill;

    // Group 1: 运行与连接
    private SettingRow rowChannel;
    private SettingRow rowDeviceFw;
    private SettingRow rowDriver;
    private View divDtbo;
    private SettingRow rowDtbo;
    private View divFuse;
    private SettingRow rowFuse;

    // Group 2: 记录与保活
    private ToggleRow keepAliveRow;
    private View divUnfreeze;
    private PillSettingRow rowUnfreeze;
    private SettingRow rowArchiveLimit;

    // Group 3: 外观显示
    private MotionFx.SlidingSegmentTray themeTray;
    private final TextView[] themeSegs = new TextView[3];

    // Group 4: 诊断与关于
    private PillSettingRow rowDiag;
    private SettingRow rowLogs;
    private SettingRow rowUpdate;
    private SettingRow rowQqGroup;
    private SettingRow rowRepo;

    public SettingsTabView(Context ctx, ThemePalette pal, boolean wide, Host host) {
        super(ctx);
        this.ctx = ctx;
        this.pal = pal;
        this.wide = wide;
        this.host = host;
        buildLayout();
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

        // Header: 设置 + right version/device pill
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdLp.bottomMargin = dp(14);
        content.addView(header, hdLp);

        TextView title = new TextView(ctx);
        title.setText("设置");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 23f : 21.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setIncludeFontPadding(false);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        headerVersionPill = new TextView(ctx);
        headerVersionPill.setText("v1.2.9");
        headerVersionPill.setTextColor(pal.accent);
        headerVersionPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        headerVersionPill.setTypeface(Typeface.DEFAULT_BOLD);
        headerVersionPill.setFontFeatureSettings("tnum");
        headerVersionPill.setGravity(Gravity.CENTER);
        headerVersionPill.setSingleLine(true);
        headerVersionPill.setEllipsize(TextUtils.TruncateAt.END);
        headerVersionPill.setPadding(dp(12), dp(5), dp(12), dp(5));
        headerVersionPill.setBackground(roundedBox(pal.tint, 13));
        headerVersionPill.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            if (host != null) host.onCheckUpdate();
        });
        MotionFx.attachPressFeedback(headerVersionPill, 0.94f);
        header.addView(headerVersionPill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout grpRun = buildRunGroup();
        LinearLayout grpRecord = buildRecordGroup();
        LinearLayout grpAppear = buildAppearanceGroup();
        LinearLayout grpDiag = buildDiagAboutGroup();

        if (wide) {
            LinearLayout grid = new LinearLayout(ctx);
            grid.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout leftCol = new LinearLayout(ctx);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(grpRun);
            LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            apLp.topMargin = dp(18);
            leftCol.addView(grpAppear, apLp);

            LinearLayout rightCol = new LinearLayout(ctx);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.addView(grpRecord);
            LinearLayout.LayoutParams dgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dgLp.topMargin = dp(18);
            rightCol.addView(grpDiag, dgLp);

            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lLp.rightMargin = dp(9);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            rLp.leftMargin = dp(9);
            grid.addView(leftCol, lLp);
            grid.addView(rightCol, rLp);

            content.addView(grid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            content.addView(grpRun);
            addWithTopMargin(content, grpRecord, 16);
            addWithTopMargin(content, grpAppear, 16);
            addWithTopMargin(content, grpDiag, 16);
        }
    }

    private LinearLayout buildRunGroup() {
        LinearLayout wrap = buildSectionWrap("运行与连接");
        LinearLayout card = buildCard();

        rowChannel = addSettingRow(card, "运行通道", true, () -> {
            if (host != null) host.onSelectChannel();
        });
        card.addView(buildHairline());
        rowDeviceFw = addSettingRow(card, "设备与固件", false, null);
        card.addView(buildHairline());
        rowDriver = addSettingRow(card, "内核驱动", false, () -> {
            if (host != null) host.onDriverRowClicked();
        });

        divDtbo = buildHairline();
        divDtbo.setVisibility(View.GONE);
        card.addView(divDtbo);
        rowDtbo = addSettingRow(card, "DTBO 管理", true, () -> {
            if (host != null) host.onOpenDtboInfo();
        });
        rowDtbo.row.setVisibility(View.GONE);

        divFuse = buildHairline();
        card.addView(divFuse);
        rowFuse = addSettingRow(card, "开机熔断保护", false, () -> {
            if (host != null) host.onClearFuse();
        });

        wrap.addView(card);
        return wrap;
    }

    private LinearLayout buildRecordGroup() {
        LinearLayout wrap = buildSectionWrap("记录与保活");
        LinearLayout card = buildCard();

        keepAliveRow = addToggleRow(card, "后台保活记录", next -> {
            if (host != null) host.onToggleKeepAlive(next);
        });

        divUnfreeze = buildHairline();
        card.addView(divUnfreeze);
        rowUnfreeze = addPillRow(card, "ColorOS 防冻结设置", true, () -> {
            if (host != null) host.onOpenUnfreezeSettings();
        });

        card.addView(buildHairline());
        rowArchiveLimit = addSettingRow(card, "历史存档上限", true, () -> {
            if (host != null) host.onEditArchiveLimit();
        });

        wrap.addView(card);
        return wrap;
    }

    private LinearLayout buildAppearanceGroup() {
        LinearLayout wrap = buildSectionWrap("外观显示");
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(roundedBox(pal.card, 20));

        TextView lbl = new TextView(ctx);
        lbl.setText("深色模式");
        lbl.setTextColor(pal.ink);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(lbl);

        themeTray = new MotionFx.SlidingSegmentTray(ctx, 10f, false);
        themeTray.setPadding(dp(3), dp(3), dp(3), dp(3));
        themeTray.setBackground(roundedBox(pal.inset, 13));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        tLp.topMargin = dp(11);
        card.addView(themeTray, tLp);

        final String[] labels = {"跟随系统", "浅色", "深色"};
        final int[] modes = {ThemePalette.THEME_SYSTEM, ThemePalette.THEME_LIGHT, ThemePalette.THEME_DARK};
        for (int i = 0; i < 3; i++) {
            final int mode = modes[i];
            TextView seg = new TextView(ctx);
            seg.setText(labels[i]);
            seg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            seg.setTypeface(Typeface.DEFAULT_BOLD);
            seg.setGravity(Gravity.CENTER);
            seg.setSingleLine(true);
            seg.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                if (host != null) host.onSelectThemeMode(mode);
            });
            MotionFx.attachPressFeedback(seg, 0.95f);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) sLp.leftMargin = dp(3);
            themeTray.addView(seg, sLp);
            themeSegs[i] = seg;
        }

        wrap.addView(card);
        return wrap;
    }

    private LinearLayout buildDiagAboutGroup() {
        LinearLayout wrap = buildSectionWrap("诊断与关于");
        LinearLayout card = buildCard();

        rowDiag = addPillRow(card, "导出诊断包", true, () -> {
            if (host != null) host.onExportDiag();
        });
        card.addView(buildHairline());
        rowLogs = addSettingRow(card, "运行日志", true, () -> {
            if (host != null) host.onViewLogs();
        });
        rowLogs.value.setText("查看 / 复制");
        rowLogs.value.setTextColor(pal.muted);

        card.addView(buildHairline());
        rowUpdate = addSettingRow(card, "检查更新", true, () -> {
            if (host != null) host.onCheckUpdate();
        });

        if (SHOW_QQ_GROUP) {
            card.addView(buildHairline());
            rowQqGroup = addSettingRow(card, "QQ 交流群", true, () -> {
                if (host != null) host.onOpenQqGroup();
            });
            rowQqGroup.value.setText("462913534");
            rowQqGroup.value.setTextColor(pal.muted);
            rowQqGroup.row.setOnLongClickListener(v -> {
                if (host != null) host.onCopyQqGroup();
                return true;
            });
        }

        card.addView(buildHairline());
        rowRepo = addSettingRow(card, "开源项目", true, () -> {
            if (host != null) host.onOpenProjectRepo();
        });
        rowRepo.value.setText("qimaoww/OnePPS");
        rowRepo.value.setTextColor(pal.muted);

        wrap.addView(card);
        return wrap;
    }

    public void animateThemeSelection(int mode) {
        if (themeTray != null) {
            themeTray.select(mode, pal.blue, true);
        }
        for (int i = 0; i < 3; i++) {
            boolean active = (i == mode);
            themeSegs[i].setSelected(active);
            MotionFx.animateTextColor(themeSegs[i], active ? Color.WHITE : pal.muted, 150L);
        }
    }

    public void render(State s) {
        if (s == null) return;
        headerVersionPill.setText(s.headerPill != null && !s.headerPill.isEmpty() ? s.headerPill : ("v" + s.appVersion));

        rowChannel.value.setText(s.channelLabel);
        rowChannel.value.setTextColor(s.channelColor != 0 ? s.channelColor : pal.accent);

        rowDeviceFw.value.setText(s.deviceFwLabel);
        rowDeviceFw.value.setTextColor(pal.ink);

        rowDriver.value.setText(s.driverLabel);
        rowDriver.value.setTextColor(s.driverColor != 0 ? s.driverColor : pal.ink);
        rowDriver.setChevronVisible(s.driverClickable);
        rowDriver.row.setClickable(s.driverClickable);

        int dtboVis = s.showDtbo ? View.VISIBLE : View.GONE;
        divDtbo.setVisibility(dtboVis);
        rowDtbo.row.setVisibility(dtboVis);
        if (s.showDtbo) {
            rowDtbo.value.setText(s.dtboLabel);
            rowDtbo.value.setTextColor(s.dtboColor != 0 ? s.dtboColor : pal.muted);
        }

        int fuseVis = s.showFuse ? View.VISIBLE : View.GONE;
        divFuse.setVisibility(fuseVis);
        rowFuse.row.setVisibility(fuseVis);
        if (s.showFuse) {
            if (s.fuseTripped) {
                rowFuse.value.setText("已熔断 · 点击清除");
                rowFuse.value.setTextColor(pal.danger);
                rowFuse.setChevronVisible(true);
                rowFuse.row.setClickable(true);
            } else {
                rowFuse.value.setText("正常");
                rowFuse.value.setTextColor(pal.green);
                rowFuse.setChevronVisible(false);
                rowFuse.row.setClickable(false);
            }
        }

        keepAliveRow.sw.setChecked(s.keepAliveEnabled);

        int unfVis = s.showUnfreezeRow ? View.VISIBLE : View.GONE;
        divUnfreeze.setVisibility(unfVis);
        rowUnfreeze.row.setVisibility(unfVis);
        if (s.showUnfreezeRow) {
            rowUnfreeze.title.setText(s.unfreezeTitle);
            rowUnfreeze.pill.setText(s.unfreezeBadge);
            if (s.unfreezeAllowed) {
                rowUnfreeze.pill.setTextColor(pal.green);
                rowUnfreeze.pill.setBackground(roundedBox(pal.greenBg, 9));
            } else {
                rowUnfreeze.pill.setTextColor(pal.boostInk);
                rowUnfreeze.pill.setBackground(roundedBox(pal.boostBg, 9));
            }
        }

        rowArchiveLimit.value.setText(s.maxArchives + " 次");
        rowArchiveLimit.value.setTextColor(pal.ink);

        if (themeTray != null) {
            themeTray.select(s.themeMode, pal.blue, true);
        }
        for (int i = 0; i < 3; i++) {
            boolean active = (i == s.themeMode);
            themeSegs[i].setSelected(active);
            themeSegs[i].setBackground(null);
            MotionFx.animateTextColor(themeSegs[i], active ? Color.WHITE : pal.muted, 200L);
        }

        rowDiag.row.setEnabled(!s.diagExporting);
        rowDiag.row.setAlpha(s.diagExporting ? 0.55f : 1.0f);
        rowDiag.pill.setText(s.diagExporting ? "采集中…" : "ZIP");
        rowDiag.pill.setTextColor(pal.accent);
        rowDiag.pill.setBackground(roundedBox(pal.tint, 8));

        String curTag = UpdateChecker.normalizeDisplayTag(s.appVersion);
        rowUpdate.row.setEnabled(!s.updateChecking);
        rowUpdate.row.setAlpha(s.updateChecking ? 0.55f : 1.0f);
        if (s.updateChecking) {
            rowUpdate.value.setText("检查中…");
            rowUpdate.value.setTextColor(pal.accent);
        } else if (s.hasUpdate && s.latestUpdateTag != null && !s.latestUpdateTag.isEmpty()) {
            rowUpdate.value.setText("有新版 " + s.latestUpdateTag);
            rowUpdate.value.setTextColor(pal.accent);
        } else {
            rowUpdate.value.setText(curTag + " · 已最新");
            rowUpdate.value.setTextColor(pal.green);
        }
    }

    private LinearLayout buildSectionWrap(String title) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextColor(pal.muted);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        lp.bottomMargin = dp(7);
        wrap.addView(tv, lp);
        return wrap;
    }

    private LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(2), dp(16), dp(2));
        card.setBackground(roundedBox(pal.card, 20));
        return card;
    }

    private View buildHairline() {
        View v = new View(ctx);
        v.setBackgroundColor(pal.line);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return v;
    }

    private void addWithTopMargin(LinearLayout parent, View child, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        parent.addView(child, lp);
    }

    private SettingRow addSettingRow(LinearLayout parent, String label, boolean chevron, Runnable onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(50));
        row.setPadding(0, dp(11), 0, dp(11));

        TextView tvLabel = new TextView(ctx);
        tvLabel.setText(label);
        tvLabel.setTextColor(pal.ink);
        tvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvLabel.setSingleLine(true);
        row.addView(tvLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvVal = new TextView(ctx);
        tvVal.setText("—");
        tvVal.setTextColor(pal.muted);
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvVal.setTypeface(Typeface.DEFAULT_BOLD);
        tvVal.setFontFeatureSettings("tnum");
        tvVal.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        tvVal.setSingleLine(true);
        tvVal.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vLp.leftMargin = dp(10);
        row.addView(tvVal, vLp);

        RightChevronView chev = new RightChevronView(ctx, pal.muted);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        cLp.leftMargin = dp(6);
        chev.setVisibility(chevron ? View.VISIBLE : View.GONE);
        row.addView(chev, cLp);

        if (onClick != null) {
            row.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                onClick.run();
            });
            MotionFx.attachRowFeedback(row);
        }

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return new SettingRow(row, tvLabel, tvVal, chev);
    }

    private PillSettingRow addPillRow(LinearLayout parent, String label, boolean chevron, Runnable onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(50));
        row.setPadding(0, dp(10), 0, dp(10));

        TextView tvLabel = new TextView(ctx);
        tvLabel.setText(label);
        tvLabel.setTextColor(pal.ink);
        tvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvLabel.setSingleLine(true);
        tvLabel.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(tvLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pill = new TextView(ctx);
        pill.setText("—");
        pill.setTextColor(pal.accent);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setGravity(Gravity.CENTER);
        pill.setSingleLine(true);
        pill.setPadding(dp(10), dp(4), dp(10), dp(4));
        pill.setBackground(roundedBox(pal.tint, 8));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.leftMargin = dp(8);
        row.addView(pill, pLp);

        RightChevronView chev = new RightChevronView(ctx, pal.muted);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        cLp.leftMargin = dp(6);
        chev.setVisibility(chevron ? View.VISIBLE : View.GONE);
        row.addView(chev, cLp);

        if (onClick != null) {
            row.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                onClick.run();
            });
            MotionFx.attachRowFeedback(row);
        }

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return new PillSettingRow(row, tvLabel, pill, chev);
    }

    private ToggleRow addToggleRow(LinearLayout parent, String label, ToggleCallback cb) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(50));
        row.setPadding(0, dp(10), 0, dp(10));

        TextView tvLabel = new TextView(ctx);
        tvLabel.setText(label);
        tvLabel.setTextColor(pal.ink);
        tvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvLabel.setSingleLine(true);
        row.addView(tvLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        PillSwitchView sw = new PillSwitchView(ctx, pal, label);
        row.addView(sw, new LinearLayout.LayoutParams(dp(46), dp(27)));

        View.OnClickListener click = v -> {
            MotionFx.hapticTick(v);
            boolean next = !sw.isChecked();
            sw.setChecked(next);
            if (cb != null) cb.onToggle(next);
        };
        row.setOnClickListener(click);
        sw.setOnClickListener(click);
        MotionFx.attachRowFeedback(row);

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return new ToggleRow(row, tvLabel, sw);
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

    private interface ToggleCallback {
        void onToggle(boolean next);
    }

    private static final class SettingRow {
        final LinearLayout row;
        final TextView title;
        final TextView value;
        final RightChevronView chev;

        SettingRow(LinearLayout row, TextView title, TextView value, RightChevronView chev) {
            this.row = row;
            this.title = title;
            this.value = value;
            this.chev = chev;
        }

        void setChevronVisible(boolean vis) {
            chev.setVisibility(vis ? View.VISIBLE : View.GONE);
        }
    }

    private static final class PillSettingRow {
        final LinearLayout row;
        final TextView title;
        final TextView pill;
        final RightChevronView chev;

        PillSettingRow(LinearLayout row, TextView title, TextView pill, RightChevronView chev) {
            this.row = row;
            this.title = title;
            this.pill = pill;
            this.chev = chev;
        }
    }

    private static final class ToggleRow {
        final LinearLayout row;
        final TextView title;
        final PillSwitchView sw;

        ToggleRow(LinearLayout row, TextView title, PillSwitchView sw) {
            this.row = row;
            this.title = title;
            this.sw = sw;
        }
    }

    private static final class RightChevronView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        RightChevronView(Context ctx, int color) {
            super(ctx);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * 1.6f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            path.reset();
            path.moveTo(w * 0.34f, h * 0.22f);
            path.lineTo(w * 0.66f, h * 0.50f);
            path.lineTo(w * 0.34f, h * 0.78f);
            canvas.drawPath(path, paint);
        }
    }

    private static final class PillSwitchView extends View {
        private final ThemePalette pal;
        private final String a11yLabel;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF thumbRect = new RectF();
        private boolean checked = false;
        private boolean initialized = false;
        private float progress = 0f;
        private ValueAnimator anim;

        PillSwitchView(Context ctx, ThemePalette pal, String label) {
            super(ctx);
            this.pal = pal;
            this.a11yLabel = label != null ? label : "开关";
            trackPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setColor(Color.argb(34, 15, 23, 42));
            thumbPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setColor(Color.WHITE);
            MotionFx.bindSwitchAccessibility(this, a11yLabel, false);
        }

        boolean isChecked() {
            return checked;
        }

        void setChecked(boolean c) {
            if (initialized && checked == c) return;
            boolean firstBind = !initialized;
            initialized = true;
            checked = c;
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

            float pad = h * 0.11f;
            float thumbD = h - pad * 2f;
            float thumbR = thumbD / 2f;
            float travel = Math.max(0f, w - pad * 2f - thumbD);
            float pos = Math.max(-0.04f, Math.min(1.04f, progress));
            float stretch = (float) Math.sin(clamped * Math.PI) * (thumbD * 0.14f);
            float cx = pad + thumbR + travel * pos;
            float halfW = thumbR + stretch * 0.5f;
            float left = Math.max(pad * 0.5f, cx - halfW);
            float right = Math.min(w - pad * 0.5f, cx + halfW);

            thumbRect.set(left, pad + 1.5f, right, h - pad + 1.5f);
            canvas.drawRoundRect(thumbRect, thumbR, thumbR, shadowPaint);
            thumbRect.set(left, pad, right, h - pad);
            canvas.drawRoundRect(thumbRect, thumbR, thumbR, thumbPaint);
        }
    }
}
