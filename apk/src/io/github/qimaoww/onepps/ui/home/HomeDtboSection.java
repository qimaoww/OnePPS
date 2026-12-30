package io.github.qimaoww.onepps.ui.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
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
import io.github.qimaoww.onepps.ui.widget.NativeSwitch;
import io.github.qimaoww.onepps.ui.widget.OnePpsIcons;

/**
 * DTBO Mode Pane embedded inside the unified PPS Mode card (strictly visible only when cap_dtbo == 1).
 */
public final class HomeDtboSection {
    public interface Host {
        void onDtboFullClicked();
        void onDtboPatchClicked();
        void onDtboProfileClicked(String target);
        void onDtboVerifyClicked();
        void onDtboRescueClicked();
        void onDtboRebootClicked();
    }

    private final Context ctx;
    private final ThemePalette pal;
    private final Host host;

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
    private NativeSwitch.TileBtn dtboBtn0;
    private NativeSwitch.TileBtn dtboBtn33;
    private NativeSwitch.TileBtn dtboBtn55;
    private TextView dtboVerifyBtn;
    private TextView dtboRescueBtn;

    public HomeDtboSection(Context ctx, ThemePalette pal, Host host) {
        this.ctx = ctx;
        this.pal = pal;
        this.host = host;
    }

    public LinearLayout getPane() {
        return dtboPane;
    }

    public LinearLayout build() {
        dtboPane = new LinearLayout(ctx);
        dtboPane.setOrientation(LinearLayout.VERTICAL);
        dtboPane.setVisibility(View.GONE);

        // Sub-row: [ 全分区 | 补丁模式 ]  <--->  槽位 B
        LinearLayout dtSubRow = new LinearLayout(ctx);
        dtSubRow.setOrientation(LinearLayout.HORIZONTAL);
        dtSubRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams dsrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dsrLp.topMargin = UiKit.dp(ctx, 12);
        dtSubRow.setLayoutParams(dsrLp);

        dtboModeChips = new MotionFx.SlidingSegmentTray(ctx, 9f, true);
        dtboModeChips.setPadding(UiKit.dp(ctx, 3), UiKit.dp(ctx, 3), UiKit.dp(ctx, 3), UiKit.dp(ctx, 3));
        dtboModeChips.setBackground(UiKit.roundedBox(ctx, pal.inset, 12));

        dtboFullBtn = new TextView(ctx);
        dtboFullBtn.setText("全分区");
        dtboFullBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboFullBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboFullBtn.setGravity(Gravity.CENTER);
        dtboFullBtn.setPadding(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), 0);
        dtboFullBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onDtboFullClicked();
        });
        MotionFx.attachPressFeedback(dtboFullBtn, 0.95f);
        LinearLayout.LayoutParams dfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32));
        dfLp.rightMargin = UiKit.dp(ctx, 3);
        dtboModeChips.addView(dtboFullBtn, dfLp);

        dtboPatchBtn = new TextView(ctx);
        dtboPatchBtn.setText("补丁模式");
        dtboPatchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboPatchBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboPatchBtn.setGravity(Gravity.CENTER);
        dtboPatchBtn.setPadding(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), 0);
        dtboPatchBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onDtboPatchClicked();
        });
        MotionFx.attachPressFeedback(dtboPatchBtn, 0.95f);
        dtboModeChips.addView(dtboPatchBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32)));

        dtSubRow.addView(dtboModeChips, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dtSubRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        dtboSlotBadge = new TextView(ctx);
        dtboSlotBadge.setText("槽位 —");
        dtboSlotBadge.setTextColor(pal.muted);
        dtboSlotBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        dtboSlotBadge.setTypeface(Typeface.DEFAULT_BOLD);
        dtboSlotBadge.setGravity(Gravity.CENTER);
        dtSubRow.addView(dtboSlotBadge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dtboPane.addView(dtSubRow);

        // Amber pending reboot banner
        dtboRebootBanner = new LinearLayout(ctx);
        dtboRebootBanner.setOrientation(LinearLayout.HORIZONTAL);
        dtboRebootBanner.setGravity(Gravity.CENTER_VERTICAL);
        dtboRebootBanner.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 10));
        dtboRebootBanner.setBackground(UiKit.roundedStrokeBox(ctx, pal.boostBg, pal.boostStroke, 14, 1));
        dtboRebootBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = UiKit.dp(ctx, 12);
        dtboPane.addView(dtboRebootBanner, rbLp);

        dtboRebootText = new TextView(ctx);
        dtboRebootText.setText("已写入，重启后生效");
        dtboRebootText.setTextColor(pal.boostInk);
        dtboRebootText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dtboRebootText.setTypeface(Typeface.DEFAULT_BOLD);
        dtboRebootBanner.addView(dtboRebootText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        dtboRebootBtn = new TextView(ctx);
        dtboRebootBtn.setText("立即重启");
        dtboRebootBtn.setTextColor(Color.WHITE);
        dtboRebootBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        dtboRebootBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dtboRebootBtn.setGravity(Gravity.CENTER);
        dtboRebootBtn.setPadding(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), 0);
        dtboRebootBtn.setBackground(UiKit.roundedBox(ctx, pal.boostSwitch, 9));
        dtboRebootBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onDtboRebootClicked();
        });
        MotionFx.attachPressFeedback(dtboRebootBtn, 0.94f);
        dtboRebootBanner.addView(dtboRebootBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 30)));

        // DTBO status/error hint text
        dtboHintText = new TextView(ctx);
        dtboHintText.setTextColor(pal.muted);
        dtboHintText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dtboHintText.setLineSpacing(UiKit.dp(ctx, 4), 1.0f);
        dtboHintText.setVisibility(View.GONE);
        LinearLayout.LayoutParams dhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dhLp.topMargin = UiKit.dp(ctx, 10);
        dtboPane.addView(dtboHintText, dhLp);

        // Verify error recovery row
        dtboErrTools = new LinearLayout(ctx);
        dtboErrTools.setOrientation(LinearLayout.HORIZONTAL);
        dtboErrTools.setVisibility(View.GONE);
        LinearLayout.LayoutParams detLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        detLp.topMargin = UiKit.dp(ctx, 12);
        dtboPane.addView(dtboErrTools, detLp);

        dtboErrVerifyBtn = buildSecondaryBtn("重新校验 DTBO", host::onDtboVerifyClicked);
        LinearLayout.LayoutParams evLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 42), 1f);
        evLp.rightMargin = UiKit.dp(ctx, 4);
        dtboErrTools.addView(dtboErrVerifyBtn, evLp);

        dtboErrRescueBtn = buildSecondaryBtn("启动失败恢复", host::onDtboRescueClicked);
        LinearLayout.LayoutParams erLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 42), 1f);
        erLp.leftMargin = UiKit.dp(ctx, 4);
        dtboErrTools.addView(dtboErrRescueBtn, erLp);

        // Normal DTBO tiles + bottom utility row
        dtboNormalWrap = new LinearLayout(ctx);
        dtboNormalWrap.setOrientation(LinearLayout.VERTICAL);
        dtboPane.addView(dtboNormalWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout dtTiles = new LinearLayout(ctx);
        dtTiles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dttLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dttLp.topMargin = UiKit.dp(ctx, 14);
        dtTiles.setLayoutParams(dttLp);

        dtboBtn0 = NativeSwitch.TileBtn.build(ctx, pal, "原厂", "", 0, UiKit.dp(ctx, 4), 74,
                () -> host.onDtboProfileClicked("stock"));
        dtboBtn33 = NativeSwitch.TileBtn.build(ctx, pal, "33W", "11 V / 3 A", UiKit.dp(ctx, 4), UiKit.dp(ctx, 4), 74,
                () -> host.onDtboProfileClicked("pps33"));
        dtboBtn55 = NativeSwitch.TileBtn.build(ctx, pal, "55W", "11 V / 5 A", UiKit.dp(ctx, 4), 0, 74,
                () -> host.onDtboProfileClicked("pps55"));
        dtTiles.addView(dtboBtn0.box);
        dtTiles.addView(dtboBtn33.box);
        dtTiles.addView(dtboBtn55.box);
        dtboNormalWrap.addView(dtTiles);

        LinearLayout dtFoot = new LinearLayout(ctx);
        dtFoot.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dtfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dtfLp.topMargin = UiKit.dp(ctx, 12);
        dtFoot.setLayoutParams(dtfLp);

        dtboVerifyBtn = buildSecondaryBtn("校验 DTBO", host::onDtboVerifyClicked);
        LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 42), 1f);
        dvLp.rightMargin = UiKit.dp(ctx, 4);
        dtFoot.addView(dtboVerifyBtn, dvLp);

        dtboRescueBtn = buildSecondaryBtn("启动失败恢复", host::onDtboRescueClicked);
        LinearLayout.LayoutParams drsLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 42), 1f);
        drsLp.leftMargin = UiKit.dp(ctx, 4);
        dtFoot.addView(dtboRescueBtn, drsLp);

        dtboNormalWrap.addView(dtFoot);
        return dtboPane;
    }

    private TextView buildSecondaryBtn(String text, Runnable onClick) {
        TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setTextColor(pal.accent);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(UiKit.roundedBox(ctx, pal.tint, 12));
        btn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            onClick.run();
        });
        MotionFx.attachPressFeedback(btn, 0.96f);
        return btn;
    }

    public void render(ViewGroup transitionRoot, OnePpsIcons.CardIconView ctlTitleIcon, TextView ctlStatusText,
                       boolean locked, boolean dtboBusy, String dtboPhase, String dtboReadError,
                       DtboState lastDtboState, Map<String, String> lastDtbo,
                       boolean dtboNeedsReboot, String dtboPendingTargetLabel, boolean firstStatusRendered) {
        if (dtboBusy) {
            ctlTitleIcon.setColor(pal.accent);
            ctlStatusText.setText("校验中…");
            ctlStatusText.setTextColor(pal.accent);
            dtboHintText.setText(UiKit.isEmpty(dtboPhase) ? "正在校验 DTBO…" : dtboPhase);
            dtboHintText.setTextColor(pal.muted);
            MotionFx.setVisibleAnimated(transitionRoot, dtboHintText, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, dtboErrTools, false, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, dtboNormalWrap, false, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, dtboRebootBanner, false, firstStatusRendered);
            dtboFullBtn.setEnabled(false);
            dtboPatchBtn.setEnabled(false);
            if (dtboModeChips != null) dtboModeChips.select(-1, pal.card, true);
            return;
        }

        if (!UiKit.isEmpty(dtboReadError) || lastDtboState == null) {
            ctlTitleIcon.setColor(pal.amber);
            ctlStatusText.setText("校验失败");
            ctlStatusText.setTextColor(pal.amber);
            dtboSlotBadge.setText("不可写入");
            dtboHintText.setText(!UiKit.isEmpty(dtboReadError) ? dtboReadError : "DTBO 状态未读取，请重新校验。");
            dtboHintText.setTextColor(pal.amber);
            MotionFx.setVisibleAnimated(transitionRoot, dtboHintText, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, dtboErrTools, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, dtboNormalWrap, false, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, dtboRebootBanner, false, firstStatusRendered);
            if (dtboModeChips != null) dtboModeChips.select(-1, pal.card, true);
            styleDtboModeChip(dtboFullBtn, false, false);
            styleDtboModeChip(dtboPatchBtn, false, false);
            return;
        }

        DtboState st = lastDtboState;
        String slot = (lastDtbo != null && !UiKit.isEmpty(lastDtbo.get("slot"))) ? lastDtbo.get("slot") : "—";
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
            dtboRebootText.setText(UiKit.isEmpty(dtboPendingTargetLabel) ? "已写入，重启后生效" : dtboPendingTargetLabel);
            MotionFx.setVisibleAnimated(transitionRoot, dtboRebootBanner, true, firstStatusRendered);
        } else {
            MotionFx.setVisibleAnimated(transitionRoot, dtboRebootBanner, false, firstStatusRendered);
            if (!st.valid || "error".equals(st.mode)) {
                ctlTitleIcon.setColor(pal.amber);
                ctlStatusText.setText("校验异常");
                ctlStatusText.setTextColor(pal.amber);
            } else if ("pps55".equals(st.profile) || "pps33".equals(st.profile)) {
                ctlTitleIcon.setColor(pal.accent);
                ctlStatusText.setText("DTBO " + DtboState.profileLabel(st.profile));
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
            MotionFx.setVisibleAnimated(transitionRoot, dtboHintText, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, dtboErrTools, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, dtboNormalWrap, false, firstStatusRendered);
            return;
        }

        MotionFx.setVisibleAnimated(transitionRoot, dtboErrTools, false, firstStatusRendered);
        MotionFx.setVisibleAnimated(transitionRoot, dtboNormalWrap, true, firstStatusRendered);
        if (!UiKit.isEmpty(hint)) {
            dtboHintText.setText(hint);
            dtboHintText.setTextColor(pal.muted);
            MotionFx.setVisibleAnimated(transitionRoot, dtboHintText, true, firstStatusRendered);
        } else {
            MotionFx.setVisibleAnimated(transitionRoot, dtboHintText, false, firstStatusRendered);
        }

        dtboBtn0.style(pal, "stock".equals(st.profile), !locked && st.canProfile("stock"));
        dtboBtn33.style(pal, "pps33".equals(st.profile), !locked && st.canProfile("pps33"));
        dtboBtn55.style(pal, "pps55".equals(st.profile), !locked && st.canProfile("pps55"));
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
}
