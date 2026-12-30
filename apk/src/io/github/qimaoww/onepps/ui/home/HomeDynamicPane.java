package io.github.qimaoww.onepps.ui.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.Map;

import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.NativeSwitch;
import io.github.qimaoww.onepps.ui.widget.OnePpsIcons;

/**
 * Dynamic Mode Pane embedded inside the unified PPS Mode card:
 * PJX110 discrete presets + 3-tier boost box, OPD2407 18-55W slider, KO driver banner, and switches.
 */
public final class HomeDynamicPane {
    public static final int SLIDER_MIN_W = 18;
    public static final int SLIDER_MAX_W = 55;

    private final Context ctx;
    private final ThemePalette pal;
    private final HomeControlSection.Host host;

    private int selectedWatt;
    private boolean userTouchedWatt;

    private LinearLayout dynamicPane;
    private LinearLayout koRebootBanner;
    private TextView koRebootText;
    private TextView koRebootBtn;
    private TextView ctlNotice;
    private TextView ctlActionBtn;
    private LinearLayout ctlBody;

    // Mode A1: PJX110 Discrete + 3-tier boost
    private LinearLayout discreteGroup;
    private NativeSwitch.TileBtn discBtn0;
    private NativeSwitch.TileBtn discBtn33;
    private NativeSwitch.TileBtn discBtn55;
    private LinearLayout boost3Section;
    private OnePpsIcons.CardIconView boost3Icon;
    private TextView boost3Label;
    private TextView boost3Badge;
    private MotionFx.SlidingSegmentTray boost3Tray;
    private TextView boost3Btn0;
    private TextView boost3Btn1;
    private TextView boost3Btn2;

    // Mode A2: OPD2407 Slider
    private LinearLayout sliderGroup;
    private NativeSwitch.TileBtn seg33;
    private NativeSwitch.TileBtn seg45;
    private NativeSwitch.TileBtn seg55;
    private TextView sliderReadout;
    private SeekBar wattSeek;
    private TextView applyBtn;
    private TextView disableBtn;

    // Switches
    private NativeSwitch.ToggleRow boost2Row;
    private NativeSwitch.ToggleRow autoBootRow;
    private NativeSwitch.ToggleRow ppsFirstRow;

    public HomeDynamicPane(Context ctx, ThemePalette pal, int initialWatt, boolean initialUserTouched,
                           HomeControlSection.Host host) {
        this.ctx = ctx;
        this.pal = pal;
        this.selectedWatt = Math.max(SLIDER_MIN_W, Math.min(SLIDER_MAX_W, initialWatt));
        this.userTouchedWatt = initialUserTouched;
        this.host = host;
    }

    public LinearLayout getPane() {
        return dynamicPane;
    }

    public int getSelectedWatt() {
        return selectedWatt;
    }

    public boolean isUserTouchedWatt() {
        return userTouchedWatt;
    }

    public void setUserTouchedWatt(boolean touched) {
        this.userTouchedWatt = touched;
    }

    private boolean isLocked() {
        return host.isBusy() || host.isDtboBusy();
    }

    public LinearLayout build() {
        dynamicPane = new LinearLayout(ctx);
        dynamicPane.setOrientation(LinearLayout.VERTICAL);

        koRebootBanner = new LinearLayout(ctx);
        koRebootBanner.setOrientation(LinearLayout.HORIZONTAL);
        koRebootBanner.setGravity(Gravity.CENTER_VERTICAL);
        koRebootBanner.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 10));
        koRebootBanner.setBackground(UiKit.roundedStrokeBox(ctx, pal.boostBg, pal.boostStroke, 14, 1));
        koRebootBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams krbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krbLp.topMargin = UiKit.dp(ctx, 12);
        dynamicPane.addView(koRebootBanner, krbLp);

        koRebootText = new TextView(ctx);
        koRebootText.setText("内核驱动非最新，请重启手机生效");
        koRebootText.setTextColor(pal.boostInk);
        koRebootText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        koRebootText.setTypeface(Typeface.DEFAULT_BOLD);
        koRebootText.setLineSpacing(UiKit.dp(ctx, 2.5f), 1.0f);
        LinearLayout.LayoutParams krtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        krtLp.rightMargin = UiKit.dp(ctx, 10);
        koRebootBanner.addView(koRebootText, krtLp);

        koRebootBtn = new TextView(ctx);
        koRebootBtn.setText("立即重启");
        koRebootBtn.setTextColor(Color.WHITE);
        koRebootBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        koRebootBtn.setTypeface(Typeface.DEFAULT_BOLD);
        koRebootBtn.setGravity(Gravity.CENTER);
        koRebootBtn.setPadding(UiKit.dp(ctx, 11), 0, UiKit.dp(ctx, 11), 0);
        koRebootBtn.setBackground(UiKit.roundedBox(ctx, pal.boostSwitch, 9));
        MotionFx.attachPressFeedback(koRebootBtn, 0.94f);
        koRebootBanner.addView(koRebootBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 30)));

        ctlNotice = new TextView(ctx);
        ctlNotice.setTextColor(pal.muted);
        ctlNotice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        ctlNotice.setLineSpacing(UiKit.dp(ctx, 4), 1.0f);
        ctlNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = UiKit.dp(ctx, 12);
        dynamicPane.addView(ctlNotice, nLp);

        ctlActionBtn = new TextView(ctx);
        ctlActionBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        ctlActionBtn.setTypeface(Typeface.DEFAULT_BOLD);
        ctlActionBtn.setGravity(Gravity.CENTER);
        ctlActionBtn.setVisibility(View.GONE);
        MotionFx.attachPressFeedback(ctlActionBtn, 0.96f);
        LinearLayout.LayoutParams actBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 44));
        actBtnLp.topMargin = UiKit.dp(ctx, 12);
        dynamicPane.addView(ctlActionBtn, actBtnLp);

        ctlBody = new LinearLayout(ctx);
        ctlBody.setOrientation(LinearLayout.VERTICAL);
        dynamicPane.addView(ctlBody, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ctlBody.addView(buildDiscreteGroup());
        ctlBody.addView(buildSliderGroup());

        View switchDivider = new View(ctx);
        switchDivider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 8)));
        ctlBody.addView(switchDivider);

        boost2Row = NativeSwitch.ToggleRow.addTo(ctx, pal, ctlBody, "充电加速", this::isLocked, checked ->
                host.onRunMutation("set_boost", checked ? "1" : "0", "", checked ? "已开启充电加速" : "已关闭充电加速"));
        boost2Row.row.setVisibility(View.GONE);

        autoBootRow = NativeSwitch.ToggleRow.addTo(ctx, pal, ctlBody, "开机自动应用", this::isLocked, checked ->
                host.onRunMutation("set_autoboot", checked ? "1" : "0", "", checked ? "已开启开机自动应用" : "已关闭开机自动应用"));

        ppsFirstRow = NativeSwitch.ToggleRow.addTo(ctx, pal, ctlBody, "PPS 优先于 UFCS", this::isLocked, checked ->
                host.onRunMutation("set_pps_first", checked ? "1" : "0", "", checked ? "已开启 PPS 优先" : "已关闭 PPS 优先"));

        return dynamicPane;
    }

    private LinearLayout buildDiscreteGroup() {
        discreteGroup = new LinearLayout(ctx);
        discreteGroup.setOrientation(LinearLayout.VERTICAL);

        LinearLayout discRow = new LinearLayout(ctx);
        discRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = UiKit.dp(ctx, 14);
        discRow.setLayoutParams(drLp);

        discBtn0 = NativeSwitch.TileBtn.build(ctx, pal, "原厂", "", 0, UiKit.dp(ctx, 4), 74, () -> {
            if (!host.isBusy()) host.onRunMutation("disable", "", "", "已切换原厂");
        });
        discBtn33 = NativeSwitch.TileBtn.build(ctx, pal, "33W", "11 V / 3 A", UiKit.dp(ctx, 4), UiKit.dp(ctx, 4), 74, () -> {
            if (!host.isBusy()) host.onRunMutation("apply", "33", "", "已切换 33W");
        });
        discBtn55 = NativeSwitch.TileBtn.build(ctx, pal, "55W", "11 V / 5 A", UiKit.dp(ctx, 4), 0, 74, () -> {
            if (!host.isBusy()) host.onRunMutation("apply", "55", "", "已切换 55W");
        });
        discRow.addView(discBtn0.box);
        discRow.addView(discBtn33.box);
        discRow.addView(discBtn55.box);
        discreteGroup.addView(discRow);

        boost3Section = new LinearLayout(ctx);
        boost3Section.setOrientation(LinearLayout.VERTICAL);
        boost3Section.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 12));
        boost3Section.setBackground(UiKit.roundedBox(ctx, pal.inset, 15));
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b3Lp.topMargin = UiKit.dp(ctx, 12);
        boost3Section.setLayoutParams(b3Lp);

        LinearLayout bHead = new LinearLayout(ctx);
        bHead.setOrientation(LinearLayout.HORIZONTAL);
        bHead.setGravity(Gravity.CENTER_VERTICAL);

        boost3Icon = new OnePpsIcons.CardIconView(ctx, OnePpsIcons.CardIconView.FLAME, pal.muted);
        LinearLayout.LayoutParams fiLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 18), UiKit.dp(ctx, 18));
        fiLp.rightMargin = UiKit.dp(ctx, 8);
        bHead.addView(boost3Icon, fiLp);

        boost3Label = new TextView(ctx);
        boost3Label.setText("充电加速");
        boost3Label.setTextColor(pal.ink);
        boost3Label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        boost3Label.setTypeface(Typeface.DEFAULT_BOLD);
        bHead.addView(boost3Label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boost3Badge = new TextView(ctx);
        boost3Badge.setText("关闭");
        boost3Badge.setTextColor(pal.muted);
        boost3Badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        boost3Badge.setTypeface(Typeface.DEFAULT_BOLD);
        bHead.addView(boost3Badge);
        boost3Section.addView(bHead);

        boost3Tray = new MotionFx.SlidingSegmentTray(ctx, 9f, true);
        boost3Tray.setPadding(UiKit.dp(ctx, 3), UiKit.dp(ctx, 3), UiKit.dp(ctx, 3), UiKit.dp(ctx, 3));
        boost3Tray.setBackground(UiKit.roundedBox(ctx, pal.boostTrack, 12));
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = UiKit.dp(ctx, 8);
        boost3Tray.setLayoutParams(brLp);

        boost3Btn0 = buildBoost3Btn("关闭", 0, 0, UiKit.dp(ctx, 2));
        boost3Btn1 = buildBoost3Btn("均衡加速", 1, UiKit.dp(ctx, 2), UiKit.dp(ctx, 2));
        boost3Btn2 = buildBoost3Btn("极速", 2, UiKit.dp(ctx, 2), 0);
        boost3Tray.addView(boost3Btn0);
        boost3Tray.addView(boost3Btn1);
        boost3Tray.addView(boost3Btn2);
        boost3Section.addView(boost3Tray);

        discreteGroup.addView(boost3Section);
        return discreteGroup;
    }

    private LinearLayout buildSliderGroup() {
        sliderGroup = new LinearLayout(ctx);
        sliderGroup.setOrientation(LinearLayout.VERTICAL);
        sliderGroup.setVisibility(View.GONE);

        LinearLayout segRow = new LinearLayout(ctx);
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = UiKit.dp(ctx, 14);
        segRow.setLayoutParams(srLp);

        seg33 = NativeSwitch.TileBtn.build(ctx, pal, "33W", "", 0, UiKit.dp(ctx, 4), 52, () -> {
            if (!host.isBusy()) { userTouchedWatt = true; syncSliderUi(33); }
        });
        seg45 = NativeSwitch.TileBtn.build(ctx, pal, "45W", "", UiKit.dp(ctx, 4), UiKit.dp(ctx, 4), 52, () -> {
            if (!host.isBusy()) { userTouchedWatt = true; syncSliderUi(45); }
        });
        seg55 = NativeSwitch.TileBtn.build(ctx, pal, "55W", "", UiKit.dp(ctx, 4), 0, 52, () -> {
            if (!host.isBusy()) { userTouchedWatt = true; syncSliderUi(55); }
        });
        segRow.addView(seg33.box);
        segRow.addView(seg45.box);
        segRow.addView(seg55.box);
        sliderGroup.addView(segRow);

        LinearLayout sHead = new LinearLayout(ctx);
        sHead.setOrientation(LinearLayout.HORIZONTAL);
        sHead.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = UiKit.dp(ctx, 14);
        sHead.setLayoutParams(shLp);

        TextView sLbl = new TextView(ctx);
        sLbl.setText("功率上限 (18–55W)");
        sLbl.setTextColor(pal.muted);
        sLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sHead.addView(sLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sliderReadout = new TextView(ctx);
        sliderReadout.setText("55 W");
        sliderReadout.setTextColor(pal.accent);
        sliderReadout.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        sliderReadout.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        sHead.addView(sliderReadout);
        sliderGroup.addView(sHead);

        wattSeek = new SeekBar(ctx);
        wattSeek.setMax(SLIDER_MAX_W - SLIDER_MIN_W);
        wattSeek.setProgress(selectedWatt - SLIDER_MIN_W);
        stylePrecisionSlider(wattSeek);
        wattSeek.setOnSeekBarChangeListener(new WattSeekListener(this));
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        skLp.topMargin = UiKit.dp(ctx, 8);
        skLp.bottomMargin = UiKit.dp(ctx, 12);
        sliderGroup.addView(wattSeek, skLp);

        LinearLayout actRow = new LinearLayout(ctx);
        actRow.setOrientation(LinearLayout.HORIZONTAL);

        applyBtn = new TextView(ctx);
        applyBtn.setText("应用设置");
        applyBtn.setTextColor(Color.WHITE);
        applyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        applyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setBackground(UiKit.roundedBox(ctx, pal.blue, 12));
        applyBtn.setOnClickListener(v -> {
            MotionFx.hapticConfirm(v);
            host.onRunMutation("apply", String.valueOf(selectedWatt), "", "已应用 " + selectedWatt + "W");
        });
        MotionFx.attachPressFeedback(applyBtn, 0.96f);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f);
        aLp.rightMargin = UiKit.dp(ctx, 5);
        actRow.addView(applyBtn, aLp);

        disableBtn = new TextView(ctx);
        disableBtn.setText("还原原厂");
        disableBtn.setTextColor(pal.ink);
        disableBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        disableBtn.setTypeface(Typeface.DEFAULT_BOLD);
        disableBtn.setGravity(Gravity.CENTER);
        disableBtn.setBackground(UiKit.roundedBox(ctx, pal.inset, 12));
        disableBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onRunMutation("disable", "", "", "已还原原厂");
        });
        MotionFx.attachPressFeedback(disableBtn, 0.96f);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 112), UiKit.dp(ctx, 44));
        dsLp.leftMargin = UiKit.dp(ctx, 5);
        actRow.addView(disableBtn, dsLp);

        sliderGroup.addView(actRow);
        return sliderGroup;
    }

    private TextView buildBoost3Btn(String label, int level, int leftM, int rightM) {
        TextView b = new TextView(ctx);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(pal.muted);
        b.setBackground(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 36), 1f);
        lp.leftMargin = leftM;
        lp.rightMargin = rightM;
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            if (isLocked()) return;
            MotionFx.hapticTick(v);
            String msg = level == 2 ? "已切换极速" : (level == 1 ? "已切换均衡加速" : "已关闭充电加速");
            host.onRunMutation("set_boost", String.valueOf(level), "", msg);
        });
        MotionFx.attachPressFeedback(b, 0.95f);
        return b;
    }

    private void stylePrecisionSlider(SeekBar sb) {
        GradientDrawable trackBg = UiKit.roundedBox(ctx, pal.inset, 3);
        GradientDrawable trackFg = UiKit.roundedBox(ctx, pal.blue, 3);
        ClipDrawable clip = new ClipDrawable(trackFg, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{trackBg, clip});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        sb.setProgressDrawable(ld);

        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(UiKit.dp(ctx, 18), UiKit.dp(ctx, 18));
        thumb.setColor(Color.WHITE);
        thumb.setStroke(UiKit.dp(ctx, 2.5f), pal.blue);
        sb.setThumb(thumb);
        sb.setSplitTrack(false);
    }

    public void syncSliderUi(int w) {
        selectedWatt = Math.max(SLIDER_MIN_W, Math.min(SLIDER_MAX_W, w));
        if (sliderReadout != null) sliderReadout.setText(selectedWatt + " W");
        if (wattSeek != null && wattSeek.getProgress() != selectedWatt - SLIDER_MIN_W) {
            wattSeek.setProgress(selectedWatt - SLIDER_MIN_W);
        }
        if (seg33 != null) seg33.style(pal, selectedWatt == 33, true);
        if (seg45 != null) seg45.style(pal, selectedWatt == 45, true);
        if (seg55 != null) seg55.style(pal, selectedWatt == 55, true);
    }

    public void setBusy(boolean locked) {
        float alpha = locked ? 0.55f : 1.0f;
        if (applyBtn != null) { applyBtn.setEnabled(!locked); applyBtn.setAlpha(alpha); }
        if (disableBtn != null) { disableBtn.setEnabled(!locked); disableBtn.setAlpha(alpha); }
        if (wattSeek != null) wattSeek.setEnabled(!locked);
        if (boost2Row != null) boost2Row.setEnabled(!locked);
        if (ppsFirstRow != null) ppsFirstRow.setEnabled(!locked);
        if (autoBootRow != null) autoBootRow.setEnabled(!locked);
        if (ctlActionBtn != null) { ctlActionBtn.setEnabled(!locked); ctlActionBtn.setAlpha(alpha); }
        if (koRebootBtn != null) { koRebootBtn.setEnabled(!locked); koRebootBtn.setAlpha(alpha); }
    }

    public void render(ViewGroup transitionRoot, OnePpsIcons.CardIconView ctlTitleIcon, TextView ctlStatusText,
                       Map<String, String> d, String powerMode, boolean capDtbo, int capBoostMax,
                       boolean capPpsFirst, boolean loaded, boolean koOk, boolean dtboActive,
                       boolean fuseTripped, boolean bootDeferred, boolean autoStartOn, boolean ppsFirstOn,
                       int activeW, int configW, int cfgBoost, int activeBoost, String incompatReason,
                       boolean crossChannelLocked, boolean busy, boolean firstStatusRendered) {
        boolean canControlPps = koOk && !dtboActive && !crossChannelLocked;
        if (dtboActive) {
            ctlTitleIcon.setColor(pal.amber);
            ctlStatusText.setText("DTBO 互斥");
            ctlStatusText.setTextColor(pal.amber);
            ctlNotice.setText("当前已运行 DTBO 模式，请先恢复原厂 DTBO 并重启后再用动态模式。");
            ctlNotice.setTextColor(pal.muted);
            MotionFx.setVisibleAnimated(transitionRoot, ctlNotice, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, ctlBody, false, firstStatusRendered);
            if (capDtbo) {
                ctlActionBtn.setText("前往 DTBO 模式恢复原厂");
                ctlActionBtn.setTextColor(pal.accent);
                ctlActionBtn.setBackground(UiKit.roundedBox(ctx, pal.tint, 12));
                ctlActionBtn.setOnClickListener(v -> host.onSwitchEngineTab(true));
                MotionFx.setVisibleAnimated(transitionRoot, ctlActionBtn, true, firstStatusRendered);
            } else {
                MotionFx.setVisibleAnimated(transitionRoot, ctlActionBtn, false, firstStatusRendered);
            }
            return;
        }
        if (!koOk) {
            ctlTitleIcon.setColor(pal.amber);
            ctlStatusText.setText("未适配");
            ctlStatusText.setTextColor(pal.amber);
            String baseMsg = !UiKit.isEmpty(incompatReason) ? incompatReason : "当前固件或内核暂未适配动态模式。";
            ctlNotice.setText(capDtbo ? (baseMsg + " 可切换至 DTBO 补丁模式尝试。") : baseMsg);
            ctlNotice.setTextColor(pal.muted);
            MotionFx.setVisibleAnimated(transitionRoot, ctlNotice, true, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, ctlBody, false, firstStatusRendered);
            if (capDtbo) {
                ctlActionBtn.setText("切换到 DTBO 模式");
                ctlActionBtn.setTextColor(pal.accent);
                ctlActionBtn.setBackground(UiKit.roundedBox(ctx, pal.tint, 12));
                ctlActionBtn.setOnClickListener(v -> host.onSwitchEngineTab(true));
                MotionFx.setVisibleAnimated(transitionRoot, ctlActionBtn, true, firstStatusRendered);
            } else {
                MotionFx.setVisibleAnimated(transitionRoot, ctlActionBtn, false, firstStatusRendered);
            }
            return;
        }

        MotionFx.setVisibleAnimated(transitionRoot, ctlBody, true, firstStatusRendered);
        if (fuseTripped) {
            ctlTitleIcon.setColor(pal.danger);
            ctlStatusText.setText("已熔断");
            ctlStatusText.setTextColor(pal.danger);
            ctlNotice.setText("上次开机加载未完成，已自动熔断并关闭开机自启。");
            ctlNotice.setTextColor(pal.danger);
            MotionFx.setVisibleAnimated(transitionRoot, ctlNotice, true, firstStatusRendered);
            ctlActionBtn.setText("清除熔断标记");
            ctlActionBtn.setTextColor(pal.danger);
            ctlActionBtn.setBackground(UiKit.roundedBox(ctx, pal.dangerBg, 12));
            ctlActionBtn.setOnClickListener(v -> host.onRunMutation("clear_fuse", "", "", "已清除开机熔断标记"));
            MotionFx.setVisibleAnimated(transitionRoot, ctlActionBtn, true, firstStatusRendered);
        } else {
            ctlTitleIcon.setColor(crossChannelLocked ? pal.amber : pal.accent);
            MotionFx.setVisibleAnimated(transitionRoot, ctlNotice, false, firstStatusRendered);
            MotionFx.setVisibleAnimated(transitionRoot, ctlActionBtn, false, firstStatusRendered);
        }

        if ("discrete".equals(powerMode)) {
            int curP = loaded ? activeW : 0;
            int curB = curP > 0 ? activeBoost : 0;
            if (!fuseTripped) {
                if (crossChannelLocked) {
                    ctlStatusText.setText("待重启切换");
                    ctlStatusText.setTextColor(pal.amber);
                } else if (curP > 0) {
                    ctlStatusText.setText(curP + "W" + (curB == 2 ? " · 极速" : (curB == 1 ? " · 均衡" : " 运行中")));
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
            discBtn0.style(pal, uiP == 0, canControlPps && !busy && curP != 0);
            discBtn33.style(pal, uiP == 33, canControlPps && !busy && curP != 33);
            discBtn55.style(pal, uiP == 55, canControlPps && !busy && curP != 55);

            boolean showBoost3 = capBoostMax >= 2;
            boost3Section.setVisibility(showBoost3 ? View.VISIBLE : View.GONE);
            if (showBoost3) {
                boolean boostInteract = canControlPps && !busy && curP > 0;
                MotionFx.animateAlpha(boost3Section, (!crossChannelLocked && curP > 0) ? 1.0f : 0.48f, 200L);
                int vbatMv = UiKit.parseIntOr(d.get("pps_full_vbat"), 0);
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

    public void applyKoBanner(ViewGroup transitionRoot, DriverStatusHelper.EvalResult eval, boolean firstStatusRendered) {
        if (koRebootBanner == null) return;
        if (!eval.showBanner) {
            MotionFx.setVisibleAnimated(transitionRoot, koRebootBanner, false, firstStatusRendered);
            return;
        }
        if (eval.bannerDanger) {
            MotionFx.animateRoundedBg(koRebootBanner, pal.turboBg, pal.turboStroke, 14f, 1f, 220L);
            MotionFx.animateTextColor(koRebootText, pal.turboInk, 200L);
            MotionFx.animateRoundedBg(koRebootBtn, pal.turboAccent, 0, 9f, 0f, 220L);
        } else {
            MotionFx.animateRoundedBg(koRebootBanner, pal.boostBg, pal.boostStroke, 14f, 1f, 220L);
            MotionFx.animateTextColor(koRebootText, pal.boostInk, 200L);
            MotionFx.animateRoundedBg(koRebootBtn, pal.boostSwitch, 0, 9f, 0f, 220L);
        }
        koRebootText.setText(eval.bannerMsg);
        koRebootBtn.setText(eval.bannerBtnLabel);
        koRebootBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            if (eval.bannerAction != null) eval.bannerAction.run();
        });
        MotionFx.setVisibleAnimated(transitionRoot, koRebootBanner, true, firstStatusRendered);
    }

    private static final class WattSeekListener implements SeekBar.OnSeekBarChangeListener {
        private final HomeDynamicPane pane;
        WattSeekListener(HomeDynamicPane pane) { this.pane = pane; }

        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
            if (fromUser) {
                int nextW = SLIDER_MIN_W + progress;
                if (nextW != pane.selectedWatt) MotionFx.hapticTick(seekBar);
                pane.userTouchedWatt = true;
                pane.syncSliderUi(nextW);
            }
        }
        @Override public void onStartTrackingTouch(SeekBar seekBar) {}
        @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    }
}
