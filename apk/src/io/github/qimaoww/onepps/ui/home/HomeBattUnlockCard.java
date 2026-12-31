package io.github.qimaoww.onepps.ui.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Map;

import io.github.qimaoww.onepps.ui.dialog.BattUnlockDialogs;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.NativeSwitch;
import io.github.qimaoww.onepps.ui.widget.OnePpsIcons;

/**
 * Home Battery Capacity Unlock card (visible strictly when cap_batt_unlock == 1).
 * Provides 3 tiers (原厂 / 标准 / 自定义) + 5 independent tappable parameter pills
 * (GAUGE_TERM_VOLTAGE, GAUGE_SHUTDOWN_VOLTAGE, FV_MAX, FV_MIN, dec_delta),
 * plus boot-keep, 3% reserve_soc toggle, and deep-discharge counter reset.
 */
public final class HomeBattUnlockCard {
    public interface Host {
        boolean isBusy();
        boolean isDtboBusy();
        void onShowBattUnlockHelp();
        void onConfirmBattUnlockStock();
        void onConfirmBattUnlockStandard(Map<String, String> lastStatus);
        void onConfirmToggleReserveSoc(boolean disableReserve);
        void onOpenBattUnlockSingleParam(String paramKey, Map<String, String> lastStatus);
        void onOpenBattUnlockBatchCustom(Map<String, String> lastStatus);
        void onConfirmClearDeepCounts(int count);
        void onRunMutation(String action, String arg1, String arg2, String okMsg);
    }

    private final Context ctx;
    private final ThemePalette pal;
    private final Host host;

    private LinearLayout card;
    private OnePpsIcons.CardIconView titleIcon;
    private TextView statusText;
    private LinearLayout fuseBanner;
    private MotionFx.SlidingSegmentTray modeTray;
    private TextView segStock;
    private TextView segStandard;
    private TextView segCustom;

    private ParamRow rowTerm;
    private ParamRow rowShut;
    private ParamRow rowFvMax;
    private ParamRow rowFvMin;
    private ParamRow rowDecDelta;

    private NativeSwitch.ToggleRow bootRow;
    private NativeSwitch.ToggleRow reserveRow;
    private View deepDiv;
    private LinearLayout deepRow;
    private TextView deepClearBtn;

    private Map<String, String> latestStatus;
    private int currentTier = 0; // 0=原厂, 1=标准, 2=自定义
    private int currentDeepCnt = 0;

    public HomeBattUnlockCard(Context ctx, ThemePalette pal, Host host) {
        this.ctx = ctx;
        this.pal = pal;
        this.host = host;
    }

    private boolean isLocked() {
        return host.isBusy() || host.isDtboBusy();
    }

    public LinearLayout build() {
        card = UiKit.buildCard(ctx, pal);
        card.setVisibility(View.GONE);

        // Header row
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = UiKit.dp(ctx, 10);
        head.setLayoutParams(hLp);

        LinearLayout titleLeft = new LinearLayout(ctx);
        titleLeft.setOrientation(LinearLayout.HORIZONTAL);
        titleLeft.setGravity(Gravity.CENTER_VERTICAL);

        titleIcon = new OnePpsIcons.CardIconView(ctx, OnePpsIcons.CardIconView.BATT_UNLOCK, pal.accent);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20));
        icLp.rightMargin = UiKit.dp(ctx, 8);
        titleLeft.addView(titleIcon, icLp);

        TextView title = new TextView(ctx);
        title.setText("电池解容");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleLeft.addView(title);

        TextView helpBtn = UiKit.buildHelpBtn(ctx, pal, host::onShowBattUnlockHelp);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 19), UiKit.dp(ctx, 19));
        hbLp.leftMargin = UiKit.dp(ctx, 8);
        titleLeft.addView(helpBtn, hbLp);

        head.addView(titleLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusText = new TextView(ctx);
        statusText.setText("原厂");
        statusText.setTextColor(pal.muted);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        statusText.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(statusText);
        card.addView(head);
        MotionFx.expandTouchTarget(card, helpBtn, 48);

        // Optional anti-brick fuse banner
        fuseBanner = new LinearLayout(ctx);
        fuseBanner.setOrientation(LinearLayout.HORIZONTAL);
        fuseBanner.setGravity(Gravity.CENTER_VERTICAL);
        fuseBanner.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 9), UiKit.dp(ctx, 12), UiKit.dp(ctx, 9));
        fuseBanner.setBackground(UiKit.roundedBox(ctx, pal.dangerBg, 12));
        fuseBanner.setVisibility(View.GONE);
        TextView fuseTv = new TextView(ctx);
        fuseTv.setText("上次开机解容未完成，已熔断保护");
        fuseTv.setTextColor(pal.danger);
        fuseTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        fuseTv.setTypeface(Typeface.DEFAULT_BOLD);
        fuseBanner.addView(fuseTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView fuseBtn = new TextView(ctx);
        fuseBtn.setText("清除");
        fuseBtn.setTextColor(Color.WHITE);
        fuseBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        fuseBtn.setTypeface(Typeface.DEFAULT_BOLD);
        fuseBtn.setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 4), UiKit.dp(ctx, 10), UiKit.dp(ctx, 4));
        fuseBtn.setBackground(UiKit.roundedBox(ctx, pal.danger, 9));
        fuseBtn.setOnClickListener(v -> {
            if (isLocked()) return;
            MotionFx.hapticTick(v);
            host.onRunMutation("batt_unlock_param", "clear_fuse", "0", "已清除熔断标记");
        });
        fuseBanner.addView(fuseBtn);
        LinearLayout.LayoutParams fbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fbLp.bottomMargin = UiKit.dp(ctx, 10);
        card.addView(fuseBanner, fbLp);

        // 3-segment mode tray: 原厂 | 标准 | 自定义
        modeTray = new MotionFx.SlidingSegmentTray(ctx, 11f, false);
        modeTray.setPadding(UiKit.dp(ctx, 3), UiKit.dp(ctx, 3), UiKit.dp(ctx, 3), UiKit.dp(ctx, 3));
        modeTray.setBackground(UiKit.roundedBox(ctx, pal.inset, 14));
        LinearLayout.LayoutParams mtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 42));
        mtLp.bottomMargin = UiKit.dp(ctx, 4);
        card.addView(modeTray, mtLp);

        segStock = buildSegment("原厂", 0);
        segStandard = buildSegment("标准", 1);
        segCustom = buildSegment("自定义", 2);
        modeTray.addView(segStock, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        modeTray.addView(segStandard, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        modeTray.addView(segCustom, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // 5 independent parameter rows
        rowTerm = ParamRow.addTo(ctx, pal, card, "电量计截止电压", "GAUGE_TERM_VOLTAGE",
                () -> { if (!isLocked()) host.onOpenBattUnlockSingleParam(BattUnlockDialogs.KEY_TERM, latestStatus); });
        rowShut = ParamRow.addTo(ctx, pal, card, "软件关机电压", "GAUGE_SHUTDOWN_VOLTAGE",
                () -> { if (!isLocked()) host.onOpenBattUnlockSingleParam(BattUnlockDialogs.KEY_SHUT, latestStatus); });
        rowFvMax = ParamRow.addTo(ctx, pal, card, "浮充电压上限", "FV_MAX",
                () -> { if (!isLocked()) host.onOpenBattUnlockSingleParam(BattUnlockDialogs.KEY_FV_MAX, latestStatus); });
        rowFvMin = ParamRow.addTo(ctx, pal, card, "浮充电压下限", "FV_MIN",
                () -> { if (!isLocked()) host.onOpenBattUnlockSingleParam(BattUnlockDialogs.KEY_FV_MIN, latestStatus); });
        rowDecDelta = ParamRow.addTo(ctx, pal, card, "浮充降压修正", "dec_delta",
                () -> { if (!isLocked()) host.onOpenBattUnlockSingleParam(BattUnlockDialogs.KEY_DEC_DELTA, latestStatus); });

        // Boot auto-keep toggle (shown when any parameter or reserve_soc is active)
        bootRow = NativeSwitch.ToggleRow.addTo(ctx, pal, card, "开机自动保持", this::isLocked, checked ->
                host.onRunMutation("batt_unlock_param", "boot", checked ? "1" : "0",
                        checked ? "已开启开机自动保持" : "已关闭开机自动保持"));
        bootRow.row.setVisibility(View.GONE);

        // 3% reserve_soc toggle (requires confirmation before flipping switch)
        reserveRow = NativeSwitch.ToggleRow.addTo(ctx, pal, card, "解除 3% 预留电量", this::isLocked, false,
                host::onConfirmToggleReserveSoc);
        reserveRow.row.setVisibility(View.GONE);

        // Deep-discharge counter reset row (visible strictly when deep_cnt > 0)
        deepDiv = UiKit.buildHairline(ctx, pal, 0, 0);
        deepDiv.setVisibility(View.GONE);
        card.addView(deepDiv);

        deepRow = new LinearLayout(ctx);
        deepRow.setOrientation(LinearLayout.HORIZONTAL);
        deepRow.setGravity(Gravity.CENTER_VERTICAL);
        deepRow.setPadding(0, UiKit.dp(ctx, 11), 0, UiKit.dp(ctx, 10));
        deepRow.setVisibility(View.GONE);

        TextView dLbl = new TextView(ctx);
        dLbl.setText("重置深放计数");
        dLbl.setTextColor(pal.ink);
        dLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        dLbl.setTypeface(Typeface.DEFAULT_BOLD);
        deepRow.addView(dLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        deepClearBtn = new TextView(ctx);
        deepClearBtn.setText("清零");
        deepClearBtn.setTextColor(pal.accent);
        deepClearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        deepClearBtn.setTypeface(Typeface.DEFAULT_BOLD);
        deepClearBtn.setFontFeatureSettings("tnum");
        deepClearBtn.setGravity(Gravity.CENTER);
        deepClearBtn.setMinWidth(UiKit.dp(ctx, 94));
        deepClearBtn.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 6), UiKit.dp(ctx, 12), UiKit.dp(ctx, 6));
        deepClearBtn.setBackground(UiKit.roundedBox(ctx, pal.tint, 10));
        deepClearBtn.setOnClickListener(v -> {
            if (isLocked() || currentDeepCnt <= 0) return;
            MotionFx.hapticTick(v);
            host.onConfirmClearDeepCounts(currentDeepCnt);
        });
        MotionFx.attachPressFeedback(deepClearBtn, 0.95f);
        deepRow.addView(deepClearBtn);
        card.addView(deepRow);

        return card;
    }

    private TextView buildSegment(String label, int tier) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.2f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setTextColor(pal.muted);
        tv.setOnClickListener(v -> {
            if (isLocked()) return;
            MotionFx.hapticTick(v);
            if (tier == 0) {
                if (currentTier != 0) {
                    host.onConfirmBattUnlockStock();
                }
            } else if (tier == 1) {
                if (currentTier != 1) {
                    host.onConfirmBattUnlockStandard(latestStatus);
                }
            } else {
                host.onOpenBattUnlockBatchCustom(latestStatus);
            }
        });
        MotionFx.attachPressFeedback(tv, 0.96f);
        return tv;
    }

    public void setBusy(boolean locked) {
        if (card == null) return;
        float a = locked ? 0.55f : 1f;
        modeTray.setAlpha(a);
        if (bootRow != null) bootRow.setEnabled(!locked);
        if (reserveRow != null) reserveRow.setEnabled(!locked);
        if (deepClearBtn != null) deepClearBtn.setAlpha(a);
    }

    public void render(Map<String, String> d, boolean locked, boolean firstStatusRendered) {
        if (card == null) return;
        latestStatus = d;
        boolean cap = d != null && "1".equals(d.get("cap_batt_unlock"));
        card.setVisibility(cap ? View.VISIBLE : View.GONE);
        if (!cap) return;

        boolean hasTerm = "1".equals(d.get("bu_has_term"));
        boolean hasShut = "1".equals(d.get("bu_has_shut"));
        boolean hasFvMax = "1".equals(d.get("bu_has_fv_max"));
        boolean hasFvMin = "1".equals(d.get("bu_has_fv_min"));
        boolean hasDd = "1".equals(d.get("bu_has_dec_delta"));
        boolean hasRes = "1".equals(d.get("bu_has_reserve_soc"));
        boolean hasDeep = "1".equals(d.get("bu_has_deep_cnt"));

        int ovrTerm = UiKit.parseIntOr(d.get("bu_ovr_term"), 0);
        int ovrShut = UiKit.parseIntOr(d.get("bu_ovr_shut"), 0);
        int ovrFvMax = UiKit.parseIntOr(d.get("bu_ovr_fv_max"), 0);
        int ovrFvMin = UiKit.parseIntOr(d.get("bu_ovr_fv_min"), 0);
        int effTerm = UiKit.parseIntOr(d.get("bu_eff_term"), 0);
        int effShut = UiKit.parseIntOr(d.get("bu_eff_shut"), 0);
        int effFvMax = UiKit.parseIntOr(d.get("bu_eff_fv_max"), 0);
        int effFvMin = UiKit.parseIntOr(d.get("bu_eff_fv_min"), 0);
        int tgtTerm = UiKit.parseIntOr(d.get("bu_target_term"), 0);
        int tgtShut = UiKit.parseIntOr(d.get("bu_target_shut"), 0);
        int decDelta = UiKit.parseIntOr(d.get("bu_dec_delta"), 0);
        int fvDec = UiKit.parseIntOr(d.get("bu_fv_dec"), 0);
        int resChg = UiKit.parseIntOr(d.get("bu_reserve_chg"), 3);
        int resDis = UiKit.parseIntOr(d.get("bu_reserve_dis"), 3);
        int deepCnt = UiKit.parseIntOr(d.get("bu_deep_cnt"), 0);
        boolean bootOn = "1".equals(d.get("bu_boot_apply"));
        boolean fused = "1".equals(d.get("bu_fuse_tripped"));
        boolean reserveOff = hasRes && resChg == 0 && resDis == 0;
        currentDeepCnt = deepCnt;

        int recTerm = UiKit.parseIntOr(d.get("bu_rec_term"), 2850);
        int recShut = UiKit.parseIntOr(d.get("bu_rec_shut"), 2800);
        int recFvMax = UiKit.parseIntOr(d.get("bu_rec_fv_max"), 4520);
        int recFvMin = UiKit.parseIntOr(d.get("bu_rec_fv_min"), 0);

        boolean anyOverride = (ovrTerm > 0 || ovrShut > 0 || ovrFvMax > 0 || ovrFvMin > 0 || decDelta > 0);
        boolean isStandard = (ovrTerm == recTerm && ovrShut == recShut
                && ovrFvMax == recFvMax && ovrFvMin == recFvMin && decDelta == 0);
        currentTier = !anyOverride ? 0 : (isStandard ? 1 : 2);

        // Header icon & status badge
        boolean lockImminent = !anyOverride && ((tgtTerm > effTerm && effTerm > 0) || (tgtShut > effShut && effShut > 0));
        boolean alreadyLocked = !anyOverride && effTerm >= 3150;
        if (fused) {
            titleIcon.setColor(pal.danger);
            statusText.setText("已熔断");
            MotionFx.animateTextColor(statusText, pal.danger, 200L);
        } else if (currentTier == 1) {
            titleIcon.setColor(pal.green);
            statusText.setText("已解容 · 标准");
            MotionFx.animateTextColor(statusText, pal.green, 200L);
        } else if (currentTier == 2) {
            titleIcon.setColor(pal.accent);
            statusText.setText("已解容 · 自定义");
            MotionFx.animateTextColor(statusText, pal.accent, 200L);
        } else if (alreadyLocked) {
            titleIcon.setColor(pal.danger);
            statusText.setText("已锁容");
            MotionFx.animateTextColor(statusText, pal.danger, 200L);
        } else if (lockImminent) {
            titleIcon.setColor(pal.amber);
            statusText.setText("即将锁容");
            MotionFx.animateTextColor(statusText, pal.amber, 200L);
        } else {
            titleIcon.setColor(pal.accent);
            statusText.setText("原厂");
            MotionFx.animateTextColor(statusText, pal.muted, 200L);
        }

        fuseBanner.setVisibility(fused ? View.VISIBLE : View.GONE);

        // 3-segment indicator
        modeTray.select(currentTier, pal.blue, firstStatusRendered);
        MotionFx.animateTextColor(segStock, currentTier == 0 ? Color.WHITE : pal.muted, 180L);
        MotionFx.animateTextColor(segStandard, currentTier == 1 ? Color.WHITE : pal.muted, 180L);
        MotionFx.animateTextColor(segCustom, currentTier == 2 ? Color.WHITE : pal.muted, 180L);

        // Render 5 parameter rows
        String termSub = "GAUGE_TERM_VOLTAGE";
        boolean termWarn = false;
        if (ovrTerm > 0 && tgtTerm > ovrTerm) {
            termSub = "GAUGE_TERM · 拦 " + tgtTerm + " mV";
        } else if (ovrTerm == 0 && tgtTerm > effTerm && effTerm > 0) {
            termSub = "GAUGE_TERM · 目标 " + tgtTerm + " mV";
            termWarn = true;
        }
        rowTerm.render(hasTerm, termSub, termWarn,
                ovrTerm > 0 ? (ovrTerm + " mV") : (effTerm > 0 ? ("原厂 " + effTerm) : "厂商策略"),
                ovrTerm > 0);

        String shutSub = "GAUGE_SHUTDOWN_VOLTAGE";
        boolean shutWarn = false;
        if (ovrShut > 0 && tgtShut > ovrShut) {
            shutSub = "GAUGE_SHUTDOWN · 拦 " + tgtShut;
        } else if (ovrShut == 0 && tgtShut > effShut && effShut > 0) {
            shutSub = "GAUGE_SHUTDOWN · 目标 " + tgtShut;
            shutWarn = true;
        }
        rowShut.render(hasShut, shutSub, shutWarn,
                ovrShut > 0 ? (ovrShut + " mV") : (effShut > 0 ? ("原厂 " + effShut) : "厂商策略"),
                ovrShut > 0);

        rowFvMax.render(hasFvMax, "FV_MAX", false,
                ovrFvMax > 0 ? (ovrFvMax + " mV") : (effFvMax > 0 ? ("原厂 " + effFvMax) : "厂商策略"),
                ovrFvMax > 0);

        boolean fvMinFollowing = (ovrFvMin == 0 && ovrFvMax > 0 && effFvMin == ovrFvMax);
        rowFvMin.render(hasFvMin, fvMinFollowing ? "FV_MIN · 随上限保留过压保护" : "FV_MIN", false,
                ovrFvMin > 0 ? (ovrFvMin + " mV")
                        : (fvMinFollowing ? ("跟随 " + effFvMin)
                                : (effFvMin > 0 ? ("原厂 " + effFvMin) : "厂商策略")),
                ovrFvMin > 0);

        String ddSub = fvDec > 0 ? ("dec_delta · FV_DEC " + fvDec + " mV") : "dec_delta";
        rowDecDelta.render(hasDd, ddSub, false,
                decDelta > 0 ? ("+" + decDelta + " mV") : "厂商策略",
                decDelta > 0);

        // Auxiliary toggles
        boolean showBoot = anyOverride || reserveOff || bootOn;
        MotionFx.setVisibleAnimated(card, bootRow.row, showBoot, firstStatusRendered);
        bootRow.toggle.setChecked(bootOn);
        bootRow.setEnabled(!locked && showBoot);

        reserveRow.row.setVisibility(hasRes ? View.VISIBLE : View.GONE);
        if (hasRes) {
            reserveRow.toggle.setChecked(reserveOff);
            reserveRow.setEnabled(!locked);
        }

        boolean showDeep = hasDeep && deepCnt > 0;
        deepDiv.setVisibility(showDeep ? View.VISIBLE : View.GONE);
        deepRow.setVisibility(showDeep ? View.VISIBLE : View.GONE);
        if (showDeep) {
            deepClearBtn.setText("清零 " + deepCnt + " 次");
        }
        setBusy(locked);
    }

    private static final class ParamRow {
        final View divider;
        final LinearLayout row;
        final TextView subTv;
        final TextView pillTv;
        final ThemePalette pal;
        final Context ctx;

        private ParamRow(Context ctx, ThemePalette pal, View divider, LinearLayout row, TextView subTv, TextView pillTv) {
            this.ctx = ctx;
            this.pal = pal;
            this.divider = divider;
            this.row = row;
            this.subTv = subTv;
            this.pillTv = pillTv;
        }

        static ParamRow addTo(Context ctx, ThemePalette pal, LinearLayout parent,
                              String title, String keySub, Runnable onClick) {
            View div = UiKit.buildHairline(ctx, pal, 0, 0);
            parent.addView(div);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, UiKit.dp(ctx, 10), 0, UiKit.dp(ctx, 10));

            LinearLayout left = new LinearLayout(ctx);
            left.setOrientation(LinearLayout.VERTICAL);

            TextView tTv = new TextView(ctx);
            tTv.setText(title);
            tTv.setTextColor(pal.ink);
            tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            tTv.setTypeface(Typeface.DEFAULT_BOLD);
            tTv.setSingleLine(true);
            tTv.setEllipsize(TextUtils.TruncateAt.END);
            left.addView(tTv);

            TextView sTv = new TextView(ctx);
            sTv.setText(keySub);
            sTv.setTextColor(pal.muted);
            sTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.6f);
            sTv.setFontFeatureSettings("tnum");
            sTv.setSingleLine(true);
            sTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = UiKit.dp(ctx, 2);
            left.addView(sTv, sLp);

            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lLp.rightMargin = UiKit.dp(ctx, 10);
            row.addView(left, lLp);

            TextView pill = new TextView(ctx);
            pill.setText("厂商策略");
            pill.setTextColor(pal.muted);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            pill.setTypeface(Typeface.DEFAULT_BOLD);
            pill.setFontFeatureSettings("tnum");
            pill.setGravity(Gravity.CENTER);
            pill.setSingleLine(true);
            pill.setMinWidth(UiKit.dp(ctx, 94));
            pill.setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 6.5f), UiKit.dp(ctx, 10), UiKit.dp(ctx, 6.5f));
            pill.setBackground(UiKit.roundedBox(ctx, pal.inset, 10));
            row.addView(pill);

            View.OnClickListener click = v -> {
                MotionFx.hapticTick(v);
                if (onClick != null) onClick.run();
            };
            row.setOnClickListener(click);
            pill.setOnClickListener(click);
            MotionFx.attachPressFeedback(pill, 0.95f);

            parent.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new ParamRow(ctx, pal, div, row, sTv, pill);
        }

        void render(boolean visible, String sub, boolean warnSub, String pillLabel, boolean overridden) {
            int vis = visible ? View.VISIBLE : View.GONE;
            divider.setVisibility(vis);
            row.setVisibility(vis);
            if (!visible) return;
            subTv.setText(sub);
            subTv.setTextColor(warnSub ? pal.danger : pal.muted);
            pillTv.setText(pillLabel);
            pillTv.setTextColor(overridden ? pal.accent : pal.muted);
            pillTv.setBackground(UiKit.roundedBox(ctx, overridden ? pal.tint : pal.inset, 10));
        }
    }
}
