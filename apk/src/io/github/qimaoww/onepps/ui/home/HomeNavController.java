package io.github.qimaoww.onepps.ui.home;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.OnePpsIcons;

/**
 * 3-Tab navigation chrome (Phone BottomNavBar / Tablet NavRail), Material 3 sequential
 * Fade-Through tab transitions, and Android 13+ Predictive Back management.
 */
public final class HomeNavController {
    public static final int TAB_CHARGE = 0;
    public static final int TAB_BATTERY = 1;
    public static final int TAB_SETTINGS = 2;

    public interface Host {
        void onTabActivated(int tab);
    }

    private final Activity act;
    private final Host host;

    private ThemePalette pal;
    private boolean wide;
    private int activeTab;
    private int tabAnimGen = 0;
    private boolean hasUpdate = false;

    private View chargeTabPane;
    private View batteryTabPane;
    private View settingsTabPane;
    private LinearLayout bottomNavBar;
    private final LinearLayout[] navTabItems = new LinearLayout[3];
    private final OnePpsIcons.TabIconView[] navTabIcons = new OnePpsIcons.TabIconView[3];
    private final TextView[] navTabLabels = new TextView[3];
    private View navSettingsUpdateDot;

    private Object predictiveBackCallback = null;
    private boolean predictiveBackRegistered = false;

    public HomeNavController(Activity act, int initialTab, Host host) {
        this.act = act;
        this.activeTab = clampTab(initialTab);
        this.host = host;
    }

    public static int clampTab(int t) {
        return (t == TAB_BATTERY || t == TAB_SETTINGS) ? t : TAB_CHARGE;
    }

    public int getActiveTab() {
        return activeTab;
    }

    public LinearLayout getBottomNavBar() {
        return bottomNavBar;
    }

    public void initPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            predictiveBackCallback = PredictiveBackHelper.createCallback(() -> {
                if (activeTab != TAB_CHARGE) {
                    selectTab(TAB_CHARGE, true);
                }
            });
        }
    }

    public void cleanupPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33 && predictiveBackRegistered && predictiveBackCallback != null) {
            try {
                PredictiveBackHelper.unregister(act, predictiveBackCallback);
            } catch (Exception ignored) {}
            predictiveBackRegistered = false;
        }
    }

    public void syncPredictiveBackRegistration() {
        if (Build.VERSION.SDK_INT < 33 || predictiveBackCallback == null) return;
        boolean shouldRegister = (activeTab != TAB_CHARGE);
        if (shouldRegister == predictiveBackRegistered) return;
        if (shouldRegister) {
            PredictiveBackHelper.register(act, predictiveBackCallback);
            predictiveBackRegistered = true;
        } else {
            PredictiveBackHelper.unregister(act, predictiveBackCallback);
            predictiveBackRegistered = false;
        }
    }

    public void bindPanes(ThemePalette pal, boolean wide, View chargePane, View batteryPane, View settingsPane) {
        this.pal = pal;
        this.wide = wide;
        this.chargeTabPane = chargePane;
        this.batteryTabPane = batteryPane;
        this.settingsTabPane = settingsPane;
        this.bottomNavBar = null;
        this.navSettingsUpdateDot = null;
    }

    public LinearLayout buildBottomNavBar() {
        LinearLayout container = new LinearLayout(act);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(pal.card);

        View topLine = new View(act);
        topLine.setBackgroundColor(pal.line);
        container.addView(topLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(act, 1))));

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(UiKit.dp(act, 10), UiKit.dp(act, 6), UiKit.dp(act, 10), UiKit.dp(act, 6));

        final String[] titles = {"主页", "电池详情", "设置"};
        final int[] kinds = {OnePpsIcons.TabIconView.HOME, OnePpsIcons.TabIconView.BATTERY, OnePpsIcons.TabIconView.GEAR};
        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(act);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClipChildren(false);
            item.setClipToPadding(false);
            item.setPadding(UiKit.dp(act, 8), UiKit.dp(act, 6), UiKit.dp(act, 8), UiKit.dp(act, 6));
            item.setOnClickListener(v -> selectTab(tabIdx, true));
            MotionFx.attachPressFeedback(item, 0.93f);

            FrameLayout iconBox = new FrameLayout(act);
            iconBox.setClipChildren(false);
            iconBox.setClipToPadding(false);
            OnePpsIcons.TabIconView icon = new OnePpsIcons.TabIconView(act, kinds[i], pal.muted, pal.card);
            FrameLayout.LayoutParams iLp = new FrameLayout.LayoutParams(UiKit.dp(act, 21), UiKit.dp(act, 21));
            iLp.gravity = Gravity.CENTER;
            iconBox.addView(icon, iLp);

            if (i == TAB_SETTINGS) {
                navSettingsUpdateDot = buildUpdateDot();
                FrameLayout.LayoutParams dLp = new FrameLayout.LayoutParams(UiKit.dp(act, 6), UiKit.dp(act, 6));
                dLp.gravity = Gravity.TOP | Gravity.END;
                iconBox.addView(navSettingsUpdateDot, dLp);
            }

            item.addView(iconBox, new LinearLayout.LayoutParams(UiKit.dp(act, 26), UiKit.dp(act, 22)));

            TextView lbl = new TextView(act);
            lbl.setText(titles[i]);
            lbl.setTextColor(pal.muted);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            lbl.setTypeface(Typeface.DEFAULT_BOLD);
            lbl.setSingleLine(true);
            lbl.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = UiKit.dp(act, 2);
            item.addView(lbl, lLp);

            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) itemLp.leftMargin = UiKit.dp(act, 6);
            row.addView(item, itemLp);

            navTabItems[i] = item;
            navTabIcons[i] = icon;
            navTabLabels[i] = lbl;
        }

        container.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottomNavBar = container;
        return container;
    }

    public LinearLayout buildTabletNavRail() {
        LinearLayout outer = new LinearLayout(act);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setBackgroundColor(pal.card);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(UiKit.dp(act, 10), UiKit.dp(act, 22), UiKit.dp(act, 10), UiKit.dp(act, 20));

        // Top electric-blue brand emblem matching OnePPS icon
        FrameLayout brandBadge = new FrameLayout(act);
        GradientDrawable badgeBg = new GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                new int[]{Color.parseColor("#1336B6"), Color.parseColor("#255EEE"), Color.parseColor("#4BA3FD")});
        badgeBg.setCornerRadius(UiKit.dp(act, 13));
        brandBadge.setBackground(badgeBg);
        OnePpsIcons.BoltIconView badgeBolt = new OnePpsIcons.BoltIconView(act, Color.WHITE);
        FrameLayout.LayoutParams bbLp = new FrameLayout.LayoutParams(UiKit.dp(act, 18), UiKit.dp(act, 20));
        bbLp.gravity = Gravity.CENTER;
        brandBadge.addView(badgeBolt, bbLp);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(UiKit.dp(act, 44), UiKit.dp(act, 44));
        brLp.bottomMargin = UiKit.dp(act, 24);
        col.addView(brandBadge, brLp);

        final String[] titles = {"主页", "电池详情", "设置"};
        final int[] kinds = {OnePpsIcons.TabIconView.HOME, OnePpsIcons.TabIconView.BATTERY, OnePpsIcons.TabIconView.GEAR};
        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(act);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClipChildren(false);
            item.setClipToPadding(false);
            item.setPadding(UiKit.dp(act, 6), UiKit.dp(act, 9), UiKit.dp(act, 6), UiKit.dp(act, 9));
            item.setOnClickListener(v -> selectTab(tabIdx, true));
            MotionFx.attachPressFeedback(item, 0.93f);

            FrameLayout iconBox = new FrameLayout(act);
            iconBox.setClipChildren(false);
            iconBox.setClipToPadding(false);
            OnePpsIcons.TabIconView icon = new OnePpsIcons.TabIconView(act, kinds[i], pal.muted, pal.card);
            FrameLayout.LayoutParams iLp = new FrameLayout.LayoutParams(UiKit.dp(act, 21), UiKit.dp(act, 21));
            iLp.gravity = Gravity.CENTER;
            iconBox.addView(icon, iLp);

            if (i == TAB_SETTINGS) {
                navSettingsUpdateDot = buildUpdateDot();
                FrameLayout.LayoutParams dLp = new FrameLayout.LayoutParams(UiKit.dp(act, 6), UiKit.dp(act, 6));
                dLp.gravity = Gravity.TOP | Gravity.END;
                iconBox.addView(navSettingsUpdateDot, dLp);
            }

            item.addView(iconBox, new LinearLayout.LayoutParams(UiKit.dp(act, 26), UiKit.dp(act, 22)));

            TextView lbl = new TextView(act);
            lbl.setText(titles[i]);
            lbl.setTextColor(pal.muted);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            lbl.setTypeface(Typeface.DEFAULT_BOLD);
            lbl.setSingleLine(true);
            lbl.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = UiKit.dp(act, 3);
            item.addView(lbl, lLp);

            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) itemLp.topMargin = UiKit.dp(act, 12);
            col.addView(item, itemLp);

            navTabItems[i] = item;
            navTabIcons[i] = icon;
            navTabLabels[i] = lbl;
        }

        outer.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        View rightLine = new View(act);
        rightLine.setBackgroundColor(pal.line);
        outer.addView(rightLine, new LinearLayout.LayoutParams(
                Math.max(1, UiKit.dp(act, 1)), ViewGroup.LayoutParams.MATCH_PARENT));

        return outer;
    }

    private View buildUpdateDot() {
        View dot = new View(act);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(pal.blue);
        dot.setBackground(dotBg);
        dot.setVisibility(hasUpdate ? View.VISIBLE : View.GONE);
        return dot;
    }

    private View getTabPaneView(int tab) {
        if (tab == TAB_BATTERY) return batteryTabPane;
        if (tab == TAB_SETTINGS) return settingsTabPane;
        return chargeTabPane;
    }

    public void selectTab(int tab, boolean animate) {
        int nextTab = clampTab(tab);
        int prevTab = activeTab;
        boolean changed = (nextTab != prevTab);
        activeTab = nextTab;
        final int gen = ++tabAnimGen;

        View[] panes = new View[]{chargeTabPane, batteryTabPane, settingsTabPane};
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
            float dir = (nextTab > prevTab) ? 1f : -1f;
            float enterShift = UiKit.dp(act, wide ? 8f : 10f) * dir;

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

        if (host != null) {
            host.onTabActivated(activeTab);
        }
        if (changed && animate) {
            MotionFx.hapticTick(navTabItems[nextTab]);
        }
        syncPredictiveBackRegistration();
        renderNavBar(changed && animate);
    }

    void completeTabFadeThrough(int gen, View outgoing, View incoming, boolean isWide, float enterShift) {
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
        if (gen != tabAnimGen || incoming == null || act.isFinishing() || act.isDestroyed()) return;
        incoming.animate().setListener(null).cancel();
        incoming.bringToFront();
        incoming.setVisibility(View.VISIBLE);
        incoming.setAlpha(0f);
        incoming.setScaleX(0.982f);
        incoming.setScaleY(0.982f);
        incoming.setTranslationX(isWide ? 0f : enterShift);
        incoming.setTranslationY(isWide ? enterShift : 0f);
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

    public void setHasUpdate(boolean hasUpdate) {
        this.hasUpdate = hasUpdate;
        renderNavBar(false);
    }

    public void renderNavBar(boolean animatePop) {
        if (pal == null) return;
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
            navSettingsUpdateDot.setVisibility(hasUpdate ? View.VISIBLE : View.GONE);
        }
    }

    private static final class TabFadeThroughListener extends AnimatorListenerAdapter {
        private final HomeNavController nav;
        private final int gen;
        private final View outgoing;
        private final View incoming;
        private final boolean wide;
        private final float enterShift;
        private boolean canceled = false;

        TabFadeThroughListener(HomeNavController nav, int gen, View outgoing, View incoming,
                               boolean wide, float enterShift) {
            this.nav = nav;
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
                nav.completeTabFadeThrough(gen, outgoing, incoming, wide, enterShift);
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
