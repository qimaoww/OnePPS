package io.github.qimaoww.onepps.ui.home;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.NativeSwitch;
import io.github.qimaoww.onepps.ui.widget.OnePpsIcons;

/**
 * Dedicated UFCS Protocol Card (visible when cap_ufcs == 1).
 */
public final class HomeUfcsCard {
    private final Context ctx;
    private final ThemePalette pal;
    private final HomeControlSection.Host host;

    private LinearLayout ufcsCard;
    private OnePpsIcons.CardIconView ufcsTitleIcon;
    private TextView ufcsStatusText;
    private NativeSwitch.ToggleRow ufcsRow;
    private NativeSwitch.ToggleRow ufcsBootRow;

    public HomeUfcsCard(Context ctx, ThemePalette pal, HomeControlSection.Host host) {
        this.ctx = ctx;
        this.pal = pal;
        this.host = host;
    }

    private boolean isLocked() {
        return host.isBusy() || host.isDtboBusy();
    }

    public LinearLayout build() {
        ufcsCard = UiKit.buildCard(ctx, pal);

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = UiKit.dp(ctx, 6);
        head.setLayoutParams(hLp);

        LinearLayout titleLeft = new LinearLayout(ctx);
        titleLeft.setOrientation(LinearLayout.HORIZONTAL);
        titleLeft.setGravity(Gravity.CENTER_VERTICAL);

        ufcsTitleIcon = new OnePpsIcons.CardIconView(ctx, OnePpsIcons.CardIconView.PLUG, pal.accent);
        LinearLayout.LayoutParams uiLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20));
        uiLp.rightMargin = UiKit.dp(ctx, 8);
        titleLeft.addView(ufcsTitleIcon, uiLp);

        TextView title = new TextView(ctx);
        title.setText("UFCS 协议");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleLeft.addView(title);

        TextView helpBtn = UiKit.buildHelpBtn(ctx, pal, host::onShowUfcsHelp);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 19), UiKit.dp(ctx, 19));
        hbLp.leftMargin = UiKit.dp(ctx, 8);
        titleLeft.addView(helpBtn, hbLp);

        head.addView(titleLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ufcsStatusText = new TextView(ctx);
        ufcsStatusText.setText("默认");
        ufcsStatusText.setTextColor(pal.muted);
        ufcsStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ufcsStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(ufcsStatusText);
        ufcsCard.addView(head);
        MotionFx.expandTouchTarget(ufcsCard, helpBtn, 48);

        ufcsRow = NativeSwitch.ToggleRow.addTo(ctx, pal, ufcsCard, "关闭 UFCS", this::isLocked, checked -> {
            boolean keepBoot = checked && ufcsBootRow.toggle.isChecked();
            host.onRunMutation("set_ufcs", checked ? "1" : "0", keepBoot ? "1" : "0",
                    checked ? "已关闭 UFCS" : "已恢复默认 UFCS");
        });

        ufcsBootRow = NativeSwitch.ToggleRow.addTo(ctx, pal, ufcsCard, "重启后保持关闭", this::isLocked, checked ->
                host.onRunMutation("set_ufcs", "1", checked ? "1" : "0",
                        checked ? "重启后将保持关闭 UFCS" : "已取消重启保持"));
        ufcsBootRow.row.setVisibility(View.GONE);

        return ufcsCard;
    }

    public void setBusy(boolean locked) {
        if (ufcsRow != null) ufcsRow.setEnabled(!locked);
        if (ufcsBootRow != null) ufcsBootRow.setEnabled(!locked);
    }

    public void render(boolean capUfcs, boolean ufcsDisabled, boolean ufcsBoot,
                       boolean locked, boolean firstStatusRendered) {
        ufcsCard.setVisibility(capUfcs ? View.VISIBLE : View.GONE);
        if (!capUfcs) return;
        ufcsTitleIcon.setColor(pal.accent);
        ufcsStatusText.setText(ufcsDisabled ? "已关闭" : "默认");
        MotionFx.animateTextColor(ufcsStatusText, ufcsDisabled ? pal.green : pal.muted, 200L);
        ufcsRow.toggle.setChecked(ufcsDisabled);
        ufcsRow.setEnabled(!locked);
        MotionFx.setVisibleAnimated(ufcsCard, ufcsBootRow.row, ufcsDisabled, firstStatusRendered);
        ufcsBootRow.toggle.setChecked(ufcsBoot);
        ufcsBootRow.setEnabled(ufcsDisabled && !locked);
    }
}
