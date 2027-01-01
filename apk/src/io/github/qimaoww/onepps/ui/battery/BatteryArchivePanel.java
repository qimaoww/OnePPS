package io.github.qimaoww.onepps.ui.battery;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import io.github.qimaoww.onepps.core.SystemBatteryStats;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.dialog.OnePpsDialog;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;

/**
 * Independent Charging / Discharging Archive Card controller for BatteryDetailsView.
 */
final class BatteryArchivePanel {

    interface Callback {
        void onEditArchiveLimit();
        void onSwitchTab(boolean charging);
        void onSelectLive(boolean charging);
        void onSelectArchive(long archiveId);
        void onArchiveDeleted(long archiveId);
        void onArchivesCleared(boolean charging);
        void onShowToast(String type, String msg);
        boolean isArchiveTabCharging();
        long getSelectedArchiveId();
    }

    private final Activity ctx;
    private final ThemePalette pal;
    private final ChargeArchiveStore store;
    private final Callback cb;

    private LinearLayout archiveCard;
    private TextView topLimitBtn;
    private TextView archiveHeaderTitle;
    private TextView archiveNowBtn;
    private TextView clearArchivesBtn;
    private MotionFx.SlidingSegmentTray archiveSegWrap;
    private TextView archiveTabChargeBtn;
    private TextView archiveTabDischargeBtn;
    private LinearLayout archiveRowsWrap;

    BatteryArchivePanel(Activity ctx, ThemePalette pal, ChargeArchiveStore store, Callback cb) {
        this.ctx = ctx;
        this.pal = pal;
        this.store = store;
        this.cb = cb;
    }

    LinearLayout buildCard() {
        archiveCard = new LinearLayout(ctx);
        LinearLayout card = archiveCard;
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 15), UiKit.dp(ctx, 16), UiKit.dp(ctx, 12));
        card.setBackground(UiKit.roundedBox(ctx, pal.card, 22));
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
        topLimitBtn.setPadding(UiKit.dp(ctx, 7), 0, UiKit.dp(ctx, 7), 0);
        topLimitBtn.setBackground(UiKit.roundedBox(ctx, pal.tint, 9));
        topLimitBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            cb.onEditArchiveLimit();
        });
        MotionFx.attachPressFeedback(topLimitBtn, 0.94f);
        hdr.addView(topLimitBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 28)));

        archiveNowBtn = new TextView(ctx);
        archiveNowBtn.setText("存档当前");
        archiveNowBtn.setTextColor(pal.accent);
        archiveNowBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        archiveNowBtn.setTypeface(Typeface.DEFAULT_BOLD);
        archiveNowBtn.setGravity(Gravity.CENTER);
        archiveNowBtn.setSingleLine(true);
        archiveNowBtn.setPadding(UiKit.dp(ctx, 7), 0, UiKit.dp(ctx, 7), 0);
        archiveNowBtn.setBackground(UiKit.roundedBox(ctx, pal.tint, 9));
        archiveNowBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            boolean charging = cb.isArchiveTabCharging();
            ChargeArchiveStore.SessionMeta saved = charging
                    ? store.archiveLiveChargeNow()
                    : store.archiveLiveDischargeNow();
            if (saved != null) {
                int cnt = store.getArchives(charging).size();
                cb.onShowToast("ok", (charging ? "已存档充电" : "已存档耗电") + "（" + cnt + "/" + store.getMaxArchives() + "）");
            } else {
                cb.onShowToast("warn", "采样点不足");
            }
        });
        MotionFx.attachPressFeedback(archiveNowBtn, 0.94f);
        LinearLayout.LayoutParams anLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 28));
        anLp.leftMargin = UiKit.dp(ctx, 4);
        hdr.addView(archiveNowBtn, anLp);

        clearArchivesBtn = new TextView(ctx);
        clearArchivesBtn.setText("清空");
        clearArchivesBtn.setTextColor(pal.danger);
        clearArchivesBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        clearArchivesBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearArchivesBtn.setGravity(Gravity.CENTER);
        clearArchivesBtn.setSingleLine(true);
        clearArchivesBtn.setPadding(UiKit.dp(ctx, 7), 0, UiKit.dp(ctx, 7), 0);
        clearArchivesBtn.setBackground(UiKit.roundedBox(ctx, pal.dangerBg, 9));
        clearArchivesBtn.setVisibility(View.GONE);
        clearArchivesBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            confirmClearAllArchives();
        });
        MotionFx.attachPressFeedback(clearArchivesBtn, 0.94f);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 28));
        clLp.leftMargin = UiKit.dp(ctx, 4);
        hdr.addView(clearArchivesBtn, clLp);
        card.addView(hdr);
        MotionFx.expandTouchTarget(card, topLimitBtn, 48);
        MotionFx.expandTouchTarget(card, archiveNowBtn, 48);
        MotionFx.expandTouchTarget(card, clearArchivesBtn, 48);

        archiveSegWrap = new MotionFx.SlidingSegmentTray(ctx, 9f, false);
        archiveSegWrap.setPadding(UiKit.dp(ctx, 3), UiKit.dp(ctx, 3), UiKit.dp(ctx, 3), UiKit.dp(ctx, 3));
        archiveSegWrap.setBackground(UiKit.roundedBox(ctx, pal.inset, 12));
        LinearLayout.LayoutParams swWrapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 36));
        swWrapLp.topMargin = UiKit.dp(ctx, 10);

        archiveTabChargeBtn = new TextView(ctx);
        archiveTabChargeBtn.setText("充电 (0)");
        archiveTabChargeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        archiveTabChargeBtn.setTypeface(Typeface.DEFAULT_BOLD);
        archiveTabChargeBtn.setGravity(Gravity.CENTER);
        archiveTabChargeBtn.setSingleLine(true);
        archiveTabChargeBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            cb.onSwitchTab(true);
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
            cb.onSwitchTab(false);
        });
        MotionFx.attachPressFeedback(archiveTabDischargeBtn, 0.96f);
        LinearLayout.LayoutParams dTabLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        dTabLp.leftMargin = UiKit.dp(ctx, 3);
        archiveSegWrap.addView(archiveTabDischargeBtn, dTabLp);
        card.addView(archiveSegWrap, swWrapLp);

        archiveRowsWrap = new LinearLayout(ctx);
        archiveRowsWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rwLp.topMargin = UiKit.dp(ctx, 8);
        card.addView(archiveRowsWrap, rwLp);

        return card;
    }

    boolean isReady() {
        return topLimitBtn != null;
    }

    void updateLimitText(int maxLim) {
        if (topLimitBtn != null) topLimitBtn.setText("上限 " + maxLim);
    }

    void renderHeaderAndTabs(int maxLim, int chgCount, int disCount, boolean archiveTabCharging, int liveSampleCount) {
        topLimitBtn.setText("上限 " + maxLim);
        archiveHeaderTitle.setText("历史存档");
        int tabCount = archiveTabCharging ? chgCount : disCount;
        MotionFx.setVisibleAnimated(archiveCard, clearArchivesBtn, tabCount > 0);
        archiveTabChargeBtn.setText("充电 (" + chgCount + ")");
        archiveTabDischargeBtn.setText("耗电 (" + disCount + ")");
        if (archiveSegWrap != null) {
            archiveSegWrap.select(archiveTabCharging ? 0 : 1, pal.blue, true);
        }
        styleArchiveTab(archiveTabChargeBtn, archiveTabCharging);
        styleArchiveTab(archiveTabDischargeBtn, !archiveTabCharging);
        archiveNowBtn.setAlpha(liveSampleCount >= 2 ? 1.0f : 0.45f);
    }

    void animateSwap() {
        if (!MotionFx.animatorsEnabled() || archiveRowsWrap == null) return;
        archiveRowsWrap.animate().cancel();
        archiveRowsWrap.setAlpha(0f);
        archiveRowsWrap.setTranslationY(UiKit.dp(ctx, 6f));
        archiveRowsWrap.animate().alpha(1f).translationY(0f).setDuration(200L).setInterpolator(MotionFx.EASE_OUT).start();
    }

    void renderList(List<ChargeArchiveStore.SessionMeta> archives, boolean archiveTabCharging,
                    long selectedArchiveId, SystemBatteryStats.Snapshot sysStats) {
        archiveRowsWrap.removeAllViews();

        boolean selLive = (selectedArchiveId < 0);
        if (archiveTabCharging) {
            ChargeArchiveStore.SessionMeta liveChg = store.getLiveChargeSummary();
            if (liveChg != null) {
                addArchiveRow(
                        "当前充电",
                        BatteryFormatters.buildArchiveSubline(liveChg),
                        selLive ? "查看中" : "实时",
                        selLive,
                        () -> cb.onSelectLive(true),
                        null
                );
            } else if (archives.isEmpty()) {
                addArchiveRow(
                        "当前充电",
                        "未接入充电器",
                        "等待",
                        selLive,
                        () -> cb.onSelectLive(true),
                        null
                );
            }
        } else {
            ChargeArchiveStore.SessionMeta liveDis = store.getLiveDischargeSummary();
            long appTrackedMs = liveDis != null ? (liveDis.screenOnMs + liveDis.screenOffMs) : 0L;
            boolean useSysForRow = sysStats != null && sysStats.isValid()
                    && (appTrackedMs < 60_000L || sysStats.timeOnBatteryMs > appTrackedMs * 1.15);
            String liveSub;
            if (useSysForRow) {
                StringBuilder sb = new StringBuilder();
                sb.append(BatteryFormatters.formatElapsedCompact(sysStats.timeOnBatteryMs))
                        .append(" · 亮屏 ")
                        .append(BatteryFormatters.formatElapsedCompact(sysStats.screenOnMs));
                if (liveDis != null && liveDis.startSoc >= 0 && liveDis.endSoc >= 0) {
                    sb.append(" · ").append(liveDis.startSoc).append("→").append(liveDis.endSoc).append("%");
                }
                liveSub = sb.toString();
            } else {
                liveSub = liveDis == null ? "暂无耗电采样" : BatteryFormatters.buildArchiveSubline(liveDis);
            }
            addArchiveRow(
                    "当前耗电",
                    liveSub,
                    selLive ? "查看中" : "实时",
                    selLive,
                    () -> cb.onSelectLive(false),
                    null
            );
        }

        for (final ChargeArchiveStore.SessionMeta m : archives) {
            String tag = BatteryFormatters.buildShortBadge(m);
            String title = BatteryFormatters.formatDateTime(m.startTs) + (tag.isEmpty() ? "" : (" · " + tag));
            String sub = BatteryFormatters.buildArchiveSubline(m);
            boolean sel = (selectedArchiveId == m.id);
            addArchiveRow(
                    title, sub, sel ? "查看中" : "查看",
                    sel,
                    () -> cb.onSelectArchive(m.id),
                    () -> {
                        store.deleteArchive(m.id);
                        cb.onArchiveDeleted(m.id);
                    }
            );
        }
    }

    private void styleArchiveTab(TextView btn, boolean active) {
        btn.setSelected(active);
        btn.setBackground(null);
        MotionFx.animateTextColor(btn, active ? Color.WHITE : pal.muted, 200L);
    }

    private void addArchiveRow(String title, String sub, String rightTag, boolean selected,
                               Runnable onSelect, Runnable onDelete) {
        if (archiveRowsWrap.getChildCount() > 0) {
            View div = new View(ctx);
            div.setBackgroundColor(pal.line);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(ctx, 1)));
            dLp.topMargin = UiKit.dp(ctx, 2);
            dLp.bottomMargin = UiKit.dp(ctx, 2);
            archiveRowsWrap.addView(div, dLp);
        }

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(UiKit.dp(ctx, 48));
        row.setPadding(UiKit.dp(ctx, selected ? 10 : 4), UiKit.dp(ctx, 9), UiKit.dp(ctx, selected ? 8 : 2), UiKit.dp(ctx, 9));
        row.setSelected(selected);
        if (selected) {
            row.setBackground(UiKit.roundedBox(ctx, pal.tint, 12));
        }
        row.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            onSelect.run();
        });
        MotionFx.attachRowFeedback(row);

        if (selected) {
            View bar = new View(ctx);
            bar.setBackground(UiKit.roundedBox(ctx, pal.blue, 2));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 3), UiKit.dp(ctx, 30));
            bLp.rightMargin = UiKit.dp(ctx, 9);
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
        sLp.topMargin = UiKit.dp(ctx, 2);
        left.addView(tvS, sLp);

        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tag = new TextView(ctx);
        tag.setText(rightTag);
        tag.setTextColor(selected ? pal.accent : pal.muted);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tgLp.leftMargin = UiKit.dp(ctx, 8);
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
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 28), UiKit.dp(ctx, 28));
            dlLp.leftMargin = UiKit.dp(ctx, 4);
            row.addView(del, dlLp);
            MotionFx.expandTouchTarget(del, 48);
        }

        archiveRowsWrap.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void confirmClearAllArchives() {
        final boolean targetCharging = cb.isArchiveTabCharging();
        int cnt = store.getArchives(targetCharging).size();
        String kind = targetCharging ? "充电" : "耗电";
        OnePpsDialog.of(ctx, pal)
                .title("清空" + kind + "存档")
                .message("删除全部 " + cnt + " 条历史" + kind + "记录，不影响当前周期。")
                .negative("取消", null)
                .positive("清空", OnePpsDialog.TONE_DANGER, () -> {
                    store.clearArchivesByType(targetCharging);
                    cb.onArchivesCleared(targetCharging);
                    cb.onShowToast("ok", "已清空" + kind + "存档");
                })
                .show();
    }
}
