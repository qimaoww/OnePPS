package io.github.qimaoww.onepps.ui.home;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Map;

import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.OnePpsIcons;

/**
 * Unified PPS Mode Card shell + engine switcher (Dynamic / KSU-linked DTBO),
 * delegating pane rendering to HomeDynamicPane, HomeDtboSection, and HomeUfcsCard.
 */
public final class HomeControlSection {
    public interface Host extends HomeDtboSection.Host, HomeBattUnlockCard.Host {
        boolean isBusy();
        boolean isDtboBusy();
        void onShowPpsHelp();
        void onShowUfcsHelp();
        void onSwitchEngineTab(boolean toDtbo);
        void onRunMutation(String action, String arg1, String arg2, String okMsg);
    }

    private final Context ctx;
    private final ThemePalette pal;
    private final Host host;
    private final HomeDynamicPane dynamicPane;
    private final HomeDtboSection dtboSection;
    private final HomeUfcsCard ufcsCard;
    private final HomeBattUnlockCard battUnlockCard;

    private LinearLayout controlCard;
    private OnePpsIcons.CardIconView ctlTitleIcon;
    private TextView ctlTitleText;
    private TextView ctlStatusText;
    private MotionFx.SlidingSegmentTray engineTabBar;
    private LinearLayout tabDynBtn;
    private View tabDynDot;
    private TextView tabDynLabel;
    private LinearLayout tabDtboBtn;
    private View tabDtboDot;
    private TextView tabDtboLabel;

    public HomeControlSection(Context ctx, ThemePalette pal, int initialWatt, boolean initialUserTouched, Host host) {
        this.ctx = ctx;
        this.pal = pal;
        this.host = host;
        this.dynamicPane = new HomeDynamicPane(ctx, pal, initialWatt, initialUserTouched, host);
        this.dtboSection = new HomeDtboSection(ctx, pal, host);
        this.ufcsCard = new HomeUfcsCard(ctx, pal, host);
        this.battUnlockCard = new HomeBattUnlockCard(ctx, pal, host);
    }

    public int getSelectedWatt() {
        return dynamicPane.getSelectedWatt();
    }

    public boolean isUserTouchedWatt() {
        return dynamicPane.isUserTouchedWatt();
    }

    public void setUserTouchedWatt(boolean touched) {
        dynamicPane.setUserTouchedWatt(touched);
    }

    public void syncSliderUi(int w) {
        dynamicPane.syncSliderUi(w);
    }

    public LinearLayout buildControlCard() {
        controlCard = UiKit.buildCard(ctx, pal);

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleLeft = new LinearLayout(ctx);
        titleLeft.setOrientation(LinearLayout.HORIZONTAL);
        titleLeft.setGravity(Gravity.CENTER_VERTICAL);

        ctlTitleIcon = new OnePpsIcons.CardIconView(ctx, OnePpsIcons.CardIconView.SPARKLE, pal.accent);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20));
        icLp.rightMargin = UiKit.dp(ctx, 8);
        titleLeft.addView(ctlTitleIcon, icLp);

        ctlTitleText = new TextView(ctx);
        ctlTitleText.setText("动态模式");
        ctlTitleText.setTextColor(pal.ink);
        ctlTitleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        ctlTitleText.setTypeface(Typeface.DEFAULT_BOLD);
        titleLeft.addView(ctlTitleText);

        TextView helpBtn = UiKit.buildHelpBtn(ctx, pal, host::onShowPpsHelp);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 19), UiKit.dp(ctx, 19));
        hLp.leftMargin = UiKit.dp(ctx, 8);
        titleLeft.addView(helpBtn, hLp);

        head.addView(titleLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ctlStatusText = new TextView(ctx);
        ctlStatusText.setText("读取中");
        ctlStatusText.setTextColor(pal.muted);
        ctlStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ctlStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(ctlStatusText);
        controlCard.addView(head);
        MotionFx.expandTouchTarget(controlCard, helpBtn, 48);

        // Unified Engine Switcher (STRICTLY GONE when cap_dtbo == 0)
        engineTabBar = new MotionFx.SlidingSegmentTray(ctx, 11f, true);
        engineTabBar.setPadding(UiKit.dp(ctx, 4), UiKit.dp(ctx, 4), UiKit.dp(ctx, 4), UiKit.dp(ctx, 4));
        engineTabBar.setBackground(UiKit.roundedBox(ctx, pal.inset, 15));
        engineTabBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams tabBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 44));
        tabBarLp.topMargin = UiKit.dp(ctx, 14);
        controlCard.addView(engineTabBar, tabBarLp);

        tabDynBtn = buildEngineTabItem("动态模式");
        tabDynDot = tabDynBtn.getChildAt(0);
        tabDynLabel = (TextView) tabDynBtn.getChildAt(1);
        LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tdLp.rightMargin = UiKit.dp(ctx, 2);
        tabDynBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onSwitchEngineTab(false);
        });
        MotionFx.attachPressFeedback(tabDynBtn, 0.96f);
        engineTabBar.addView(tabDynBtn, tdLp);

        tabDtboBtn = buildEngineTabItem("DTBO 模式");
        tabDtboDot = tabDtboBtn.getChildAt(0);
        tabDtboLabel = (TextView) tabDtboBtn.getChildAt(1);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tbLp.leftMargin = UiKit.dp(ctx, 2);
        tabDtboBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onSwitchEngineTab(true);
        });
        MotionFx.attachPressFeedback(tabDtboBtn, 0.96f);
        engineTabBar.addView(tabDtboBtn, tbLp);

        controlCard.addView(dynamicPane.build(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        controlCard.addView(dtboSection.build(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return controlCard;
    }

    public LinearLayout buildUfcsCard() {
        return ufcsCard.build();
    }

    public LinearLayout buildBattUnlockCard() {
        return battUnlockCard.build();
    }

    private LinearLayout buildEngineTabItem(String label) {
        LinearLayout tab = new LinearLayout(ctx);
        tab.setOrientation(LinearLayout.HORIZONTAL);
        tab.setGravity(Gravity.CENTER);

        View dot = new View(ctx);
        GradientDrawable dBg = new GradientDrawable();
        dBg.setShape(GradientDrawable.OVAL);
        dBg.setColor(pal.green);
        dot.setBackground(dBg);
        dot.setVisibility(View.GONE);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 6), UiKit.dp(ctx, 6));
        dLp.rightMargin = UiKit.dp(ctx, 6);
        tab.addView(dot, dLp);

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(pal.muted);
        tab.addView(tv);
        return tab;
    }

    public void setBusy(boolean locked) {
        dynamicPane.setBusy(locked);
        ufcsCard.setBusy(locked);
        battUnlockCard.setBusy(locked);
    }

    public void prepareEngineTabTransition() {
        View dyn = dynamicPane.getPane();
        View dtbo = dtboSection.getPane();
        if (dyn != null) {
            dyn.animate().cancel();
            dyn.setAlpha(1f);
            dyn.setTranslationX(0f);
        }
        if (dtbo != null) {
            dtbo.animate().cancel();
            dtbo.setAlpha(1f);
            dtbo.setTranslationX(0f);
        }
        MotionFx.beginCardTransition(controlCard, 230L);
    }

    public void runEngineTabEnterAnim(boolean toDtbo) {
        if (!MotionFx.animatorsEnabled()) return;
        View pane = toDtbo ? dtboSection.getPane() : dynamicPane.getPane();
        if (pane != null) {
            float shift = toDtbo ? UiKit.dp(ctx, 10f) : -UiKit.dp(ctx, 10f);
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

    public void renderEngineTabs(boolean capDtbo, boolean activeTabDtbo, boolean dynLive,
                                 boolean currentDtboActive, DtboState lastDtboState, boolean firstStatusRendered) {
        View dyn = dynamicPane.getPane();
        View dtbo = dtboSection.getPane();
        if (!capDtbo) {
            MotionFx.setVisibleAnimated(controlCard, engineTabBar, false, firstStatusRendered);
            ctlTitleText.setText("动态模式");
            dyn.setVisibility(View.VISIBLE);
            dtbo.setVisibility(View.GONE);
            return;
        }
        MotionFx.setVisibleAnimated(controlCard, engineTabBar, true, firstStatusRendered);
        ctlTitleText.setText("PPS 模式");
        dyn.setVisibility(activeTabDtbo ? View.GONE : View.VISIBLE);
        dtbo.setVisibility(activeTabDtbo ? View.VISIBLE : View.GONE);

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

    public void renderDtboPane(boolean capDtbo, boolean activeTabDtbo, boolean locked, boolean dtboBusy,
                               String dtboPhase, String dtboReadError, DtboState lastDtboState,
                               Map<String, String> lastDtbo, boolean dtboNeedsReboot,
                               String dtboPendingTargetLabel, boolean firstStatusRendered) {
        if (!capDtbo || !activeTabDtbo) return;
        dtboSection.render(controlCard, ctlTitleIcon, ctlStatusText, locked, dtboBusy, dtboPhase,
                dtboReadError, lastDtboState, lastDtbo, dtboNeedsReboot, dtboPendingTargetLabel, firstStatusRendered);
    }

    public void renderControlAndUfcs(Map<String, String> d, boolean isKsuActive, boolean capPps, boolean capDtbo,
                                     boolean activeTabDtbo, boolean dtboActive, DtboState lastDtboState,
                                     Map<String, String> lastDtbo, boolean dtboNeedsReboot,
                                     String dtboPendingTargetLabel, String dtboPhase, String dtboReadError,
                                     boolean firstStatusRendered) {
        String powerMode = d.get("cap_power_mode");
        if (powerMode == null) powerMode = "none";
        int capBoostMax = UiKit.parseIntOr(d.get("cap_boost_max"), 0);
        boolean capPpsFirst = "1".equals(d.get("cap_pps_first"));
        boolean capUfcs = "1".equals(d.get("cap_ufcs"));

        boolean loaded = "1".equals(d.get("loaded"));
        boolean koOk = "1".equals(d.get("ko_supported"));
        boolean fuseTripped = "1".equals(d.get("fuse_tripped"));
        boolean bootDeferred = "1".equals(d.get("boot_deferred")) && !loaded && !fuseTripped;
        boolean autoStartOn = "1".equals(d.get("auto_start"));
        boolean ppsFirstOn = "1".equals(d.get("pps_first"));
        boolean ufcsDisabled = "1".equals(d.get("ufcs_disabled"));
        boolean ufcsBoot = "1".equals(d.get("ufcs_boot"));
        int activeW = UiKit.parseIntOr(d.get("active_w"), 0);
        int configW = UiKit.parseIntOr(d.get("config_w"), 0);
        int cfgBoost = UiKit.parseIntOr(d.get("boost"), 0);
        int activeBoost = UiKit.parseIntOr(d.get("active_boost"), 0);
        String incompatReason = d.get("incompat_reason");

        boolean hotReloadable = "1".equals(d.get("ko_hot_reloadable"));
        boolean koChanMatch = !"0".equals(d.get("ko_channel_match"));
        String koLoadedSrc = d.get("ko_loaded_source");
        boolean crossChannelLocked = loaded && !hotReloadable && !koChanMatch
                && (isKsuActive ? "apk".equals(koLoadedSrc)
                        : ("ksu".equals(koLoadedSrc) || "legacy".equals(koLoadedSrc)));
        boolean busy = host.isBusy();
        boolean locked = busy || host.isDtboBusy();

        if (!capPps && !capDtbo) {
            controlCard.setVisibility(View.GONE);
        } else {
            controlCard.setVisibility(View.VISIBLE);
            boolean dynLive = loaded && activeW > 0 && !crossChannelLocked;
            renderEngineTabs(capDtbo, activeTabDtbo, dynLive, dtboActive, lastDtboState, firstStatusRendered);

            if (activeTabDtbo && capDtbo) {
                renderDtboPane(capDtbo, activeTabDtbo, locked, host.isDtboBusy(), dtboPhase, dtboReadError,
                        lastDtboState, lastDtbo, dtboNeedsReboot, dtboPendingTargetLabel, firstStatusRendered);
            } else {
                dynamicPane.render(controlCard, ctlTitleIcon, ctlStatusText, d, powerMode, capDtbo, capBoostMax,
                        capPpsFirst, loaded, koOk, dtboActive, fuseTripped, bootDeferred, autoStartOn, ppsFirstOn,
                        activeW, configW, cfgBoost, activeBoost, incompatReason, crossChannelLocked, busy,
                        firstStatusRendered);
            }
        }

        ufcsCard.render(capUfcs, ufcsDisabled, ufcsBoot, locked, firstStatusRendered);
        battUnlockCard.render(d, locked, firstStatusRendered);
    }

    public void applyKoBanner(DriverStatusHelper.EvalResult eval, boolean firstStatusRendered) {
        dynamicPane.applyKoBanner(controlCard, eval, firstStatusRendered);
    }
}
