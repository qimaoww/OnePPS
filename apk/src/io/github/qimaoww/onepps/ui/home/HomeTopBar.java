package io.github.qimaoww.onepps.ui.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.qimaoww.onepps.core.RootShell;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.OnePpsIcons;

/**
 * Integrated brand + device + frosted channel capsule bar, and Disconnected Hero card.
 */
public final class HomeTopBar {
    public static final class BarRefs {
        public View deviceSep;
        public TextView deviceName;
        public View channelDot;
        public TextView channelTag;
        public OnePpsIcons.RefreshIconView refreshBtn;
    }

    private final Context ctx;
    private final ThemePalette pal;
    private final HomeMeterSection.Host host;

    private LinearLayout disconnectedCard;
    private TextView disconnectedTitle;
    private TextView disconnectedMsg;

    public HomeTopBar(Context ctx, ThemePalette pal, HomeMeterSection.Host host) {
        this.ctx = ctx;
        this.pal = pal;
        this.host = host;
    }

    public LinearLayout getDisconnectedCard() {
        return disconnectedCard;
    }

    public View buildIntegratedTopBar(boolean connectedMode, ViewGroup touchHost, BarRefs outRefs) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout brand = new LinearLayout(ctx);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);

        OnePpsIcons.BoltIconView mark = new OnePpsIcons.BoltIconView(ctx, pal.meterCyan);
        LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 13), UiKit.dp(ctx, 15));
        markLp.rightMargin = UiKit.dp(ctx, 6);
        brand.addView(mark, markLp);

        TextView title = new TextView(ctx);
        title.setText("OnePPS");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setIncludeFontPadding(false);
        brand.addView(title);

        if (connectedMode) {
            View sep = new View(ctx);
            sep.setBackgroundColor(Color.parseColor("#5796D2FF"));
            LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                    Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 11));
            sepLp.leftMargin = UiKit.dp(ctx, 7);
            sepLp.rightMargin = UiKit.dp(ctx, 7);
            brand.addView(sep, sepLp);

            TextView devName = new TextView(ctx);
            devName.setText("读取中");
            devName.setTextColor(Color.parseColor("#D6D7EBFF"));
            devName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            devName.setSingleLine(true);
            devName.setEllipsize(TextUtils.TruncateAt.END);
            brand.addView(devName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (outRefs != null) {
                outRefs.deviceSep = sep;
                outRefs.deviceName = devName;
            }
        }

        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        brandLp.rightMargin = UiKit.dp(ctx, 8);
        bar.addView(brand, brandLp);

        // Machined frosted dark glass capsule with crisp luminous 1dp rim: [ ● 通道 ▾ | ↻ ]
        LinearLayout cap = new LinearLayout(ctx);
        cap.setOrientation(LinearLayout.HORIZONTAL);
        cap.setGravity(Gravity.CENTER_VERTICAL);
        cap.setPadding(0, 0, UiKit.dp(ctx, 3), 0);
        cap.setBackground(UiKit.roundedStrokeBox(ctx,
                Color.parseColor("#5C08122C"), Color.parseColor("#4D8CD2FF"), 14, 1));

        LinearLayout chanBtn = new LinearLayout(ctx);
        chanBtn.setOrientation(LinearLayout.HORIZONTAL);
        chanBtn.setGravity(Gravity.CENTER_VERTICAL);
        chanBtn.setPadding(UiKit.dp(ctx, 9), 0, UiKit.dp(ctx, 6), 0);
        chanBtn.setContentDescription("切换运行通道");
        chanBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onOpenChannelDialog();
        });
        MotionFx.attachPressFeedback(chanBtn, 0.94f);

        View dot = new View(ctx);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(connectedMode ? Color.parseColor("#5CF2C8") : Color.parseColor("#FF8D85"));
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 6), UiKit.dp(ctx, 6));
        dotLp.rightMargin = UiKit.dp(ctx, 5);
        chanBtn.addView(dot, dotLp);

        TextView tag = new TextView(ctx);
        tag.setText(connectedMode ? "读取中" : "未连接");
        tag.setTextColor(Color.parseColor("#F0F7FF"));
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        tag.setSingleLine(true);
        chanBtn.addView(tag);

        OnePpsIcons.ChevronIconView caret = new OnePpsIcons.ChevronIconView(ctx, Color.parseColor("#CFE6FF"), 1.3f);
        LinearLayout.LayoutParams caretLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 9), UiKit.dp(ctx, 9));
        caretLp.leftMargin = UiKit.dp(ctx, 3);
        chanBtn.addView(caret, caretLp);

        cap.addView(chanBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View vDiv = new View(ctx);
        vDiv.setBackgroundColor(Color.parseColor("#4796D2FF"));
        LinearLayout.LayoutParams vDivLp = new LinearLayout.LayoutParams(
                Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 11));
        vDivLp.rightMargin = UiKit.dp(ctx, 1);
        cap.addView(vDiv, vDivLp);

        OnePpsIcons.RefreshIconView ref = new OnePpsIcons.RefreshIconView(ctx, Color.parseColor("#E4F2FF"));
        ref.setPadding(UiKit.dp(ctx, 6), UiKit.dp(ctx, 6), UiKit.dp(ctx, 6), UiKit.dp(ctx, 6));
        ref.setContentDescription("刷新状态");
        ref.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            if (MotionFx.animatorsEnabled()) {
                ref.animate().rotationBy(360f).setDuration(460L).setInterpolator(MotionFx.EASE_OUT).start();
            }
            host.onRefreshClicked();
        });
        MotionFx.attachPressFeedback(ref, 0.88f);
        cap.addView(ref, new LinearLayout.LayoutParams(UiKit.dp(ctx, 26), UiKit.dp(ctx, 26)));

        if (connectedMode && outRefs != null) {
            outRefs.channelDot = dot;
            outRefs.channelTag = tag;
            outRefs.refreshBtn = ref;
        }

        bar.addView(cap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 28)));
        if (touchHost != null) {
            MotionFx.expandTouchTarget(touchHost, chanBtn, 48);
            MotionFx.expandTouchTarget(touchHost, ref, 48);
        }
        return bar;
    }

    public LinearLayout buildDisconnectedCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiKit.dp(ctx, 18), UiKit.dp(ctx, 16), UiKit.dp(ctx, 18), UiKit.dp(ctx, 18));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                new int[]{Color.parseColor("#101726"), Color.parseColor("#1C2944")});
        bg.setCornerRadius(UiKit.dp(ctx, 22));
        bg.setStroke(Math.max(1, UiKit.dp(ctx, 1)), Color.parseColor("#2E4066"));
        card.setBackground(bg);

        card.addView(buildIntegratedTopBar(false, card, null));

        View div = new View(ctx);
        div.setBackgroundColor(Color.parseColor("#2496D2FF"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(ctx, 1)));
        divLp.topMargin = UiKit.dp(ctx, 14);
        divLp.bottomMargin = UiKit.dp(ctx, 14);
        card.addView(div, divLp);

        disconnectedTitle = new TextView(ctx);
        disconnectedTitle.setText("未连接模块或 Root");
        disconnectedTitle.setTextColor(Color.WHITE);
        disconnectedTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        disconnectedTitle.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(disconnectedTitle);

        disconnectedMsg = new TextView(ctx);
        disconnectedMsg.setText("刷入 KSU 模块即可启用 KSU 联动，或授予 Root 权限后重试。");
        disconnectedMsg.setTextColor(Color.parseColor("#C7D2E4FF"));
        disconnectedMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        disconnectedMsg.setLineSpacing(UiKit.dp(ctx, 4), 1.0f);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = UiKit.dp(ctx, 8);
        card.addView(disconnectedMsg, mLp);

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = UiKit.dp(ctx, 16);

        TextView switchBtn = new TextView(ctx);
        switchBtn.setText("切换运行通道");
        switchBtn.setTextColor(Color.parseColor("#E6F1FF"));
        switchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        switchBtn.setTypeface(Typeface.DEFAULT_BOLD);
        switchBtn.setGravity(Gravity.CENTER);
        switchBtn.setBackground(UiKit.roundedStrokeBox(ctx,
                Color.parseColor("#243558"), Color.parseColor("#478CD2FF"), 12, 1));
        switchBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onOpenChannelDialog();
        });
        MotionFx.attachPressFeedback(switchBtn, 0.96f);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f);
        swLp.rightMargin = UiKit.dp(ctx, 5);
        btnRow.addView(switchBtn, swLp);

        TextView retry = new TextView(ctx);
        retry.setText("重新检测");
        retry.setTextColor(Color.WHITE);
        retry.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        retry.setTypeface(Typeface.DEFAULT_BOLD);
        retry.setGravity(Gravity.CENTER);
        retry.setBackground(UiKit.roundedBox(ctx, pal.blue, 12));
        retry.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            host.onRefreshClicked();
        });
        MotionFx.attachPressFeedback(retry, 0.96f);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f);
        rLp.leftMargin = UiKit.dp(ctx, 5);
        btnRow.addView(retry, rLp);

        card.addView(btnRow, rowLp);

        TextView diagLink = new TextView(ctx);
        diagLink.setText("导出诊断包");
        diagLink.setTextColor(Color.parseColor("#9EC5FF"));
        diagLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        diagLink.setTypeface(Typeface.DEFAULT_BOLD);
        diagLink.setGravity(Gravity.CENTER);
        diagLink.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 2));
        diagLink.setOnClickListener(v -> host.onOpenDiagDialog());
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.topMargin = UiKit.dp(ctx, 4);
        card.addView(diagLink, dlLp);

        disconnectedCard = card;
        return card;
    }

    public String renderDisconnected(String prefChannelMode, String customMsg, boolean stateChanged) {
        if (disconnectedCard != null) {
            disconnectedCard.setVisibility(View.VISIBLE);
            if (stateChanged && MotionFx.animatorsEnabled()) {
                disconnectedCard.animate().cancel();
                disconnectedCard.setAlpha(0f);
                disconnectedCard.setScaleX(0.97f);
                disconnectedCard.setScaleY(0.97f);
                disconnectedCard.setTranslationY(UiKit.dp(ctx, 12f));
                disconnectedCard.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .setDuration(250L)
                        .setInterpolator(MotionFx.EASE_OUT)
                        .start();
            }
        }

        String title;
        String fallbackMsg;
        if (RootShell.CHANNEL_KSU.equals(prefChannelMode)) {
            title = "KSU 联动未就绪";
            fallbackMsg = "未检测到已启用的 KSU 模块，请先启用模块或切换为「独立 Root」。";
        } else if (RootShell.CHANNEL_ROOT.equals(prefChannelMode)) {
            title = "独立 Root 未授权";
            fallbackMsg = "当前已锁定「独立 Root」，请授予 Root 权限或切换运行通道。";
        } else {
            title = "未连接模块或 Root";
            fallbackMsg = "刷入 KSU 模块即可启用 KSU 联动，或授予 Root 权限后重试。";
        }
        String displayMsg = (customMsg != null && !customMsg.trim().isEmpty()) ? customMsg.trim() : fallbackMsg;
        if (disconnectedTitle != null) disconnectedTitle.setText(title);
        if (disconnectedMsg != null) disconnectedMsg.setText(displayMsg);
        return displayMsg;
    }
}
