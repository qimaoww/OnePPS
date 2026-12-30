package io.github.qimaoww.onepps.ui.theme;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Shared pure-native UI building primitives reused across home, battery, settings & dialog modules.
 */
public final class UiKit {
    private UiKit() {}

    public static int dp(Context ctx, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable roundedBox(Context ctx, int fill, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    public static GradientDrawable roundedStrokeBox(Context ctx, int fill, int stroke, float radiusDp, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0) {
            d.setStroke(Math.max(1, dp(ctx, strokeDp)), stroke);
        }
        return d;
    }

    public static LinearLayout buildCard(Context ctx, ThemePalette pal) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(ctx, 18), dp(ctx, 18), dp(ctx, 18), dp(ctx, 18));
        c.setBackground(roundedBox(ctx, pal.card, 22));
        c.setClipChildren(true);
        c.setClipToPadding(true);
        c.setClipToOutline(true);
        return c;
    }

    public static View buildHairline(Context ctx, ThemePalette pal, int topDp, int botDp) {
        View v = new View(ctx);
        v.setBackgroundColor(pal.line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1)));
        lp.topMargin = dp(ctx, topDp);
        lp.bottomMargin = dp(ctx, botDp);
        v.setLayoutParams(lp);
        return v;
    }

    public static TextView buildHelpBtn(Context ctx, ThemePalette pal, Runnable onClick) {
        TextView btn = new TextView(ctx);
        btn.setText("?");
        btn.setContentDescription("查看功能说明");
        btn.setTextColor(pal.muted);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setIncludeFontPadding(false);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(Math.max(1, dp(ctx, 1.5f)), pal.muted);
        btn.setBackground(ring);
        btn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            if (onClick != null) onClick.run();
        });
        MotionFx.attachPressFeedback(btn, 0.88f);
        return btn;
    }

    public static void addCardSpacing(Context ctx, LinearLayout parent, View card, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, bottomDp);
        parent.addView(card, lp);
    }

    public static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
    }

    public static int parseIntOr(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }
}
