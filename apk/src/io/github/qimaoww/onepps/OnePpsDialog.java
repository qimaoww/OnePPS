package io.github.qimaoww.onepps;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Signature OnePPS rounded card dialog matching ThemePalette across light & dark modes.
 * Zero stock Android AlertDialog chrome, zero nested card clutter, calibrated for 360dp+ screens.
 */
public final class OnePpsDialog {
    public static final int TONE_DEFAULT = 0;
    public static final int TONE_ACCENT = 1;
    public static final int TONE_DANGER = 2;

    private final Activity act;
    private final ThemePalette pal;
    private String badgeText;
    private int badgeTone = TONE_ACCENT;
    private String title;
    private String subtitle;
    private String message;
    private String codeBlock;
    private View customView;
    private String positiveText;
    private int positiveTone = TONE_ACCENT;
    private Runnable positiveAction;
    private String negativeText;
    private Runnable negativeAction;
    private String tertiaryText;
    private Runnable tertiaryAction;
    private boolean cancelable = true;

    private OnePpsDialog(Activity act, ThemePalette pal) {
        this.act = act;
        this.pal = pal;
    }

    public static OnePpsDialog of(Activity act, ThemePalette pal) {
        return new OnePpsDialog(act, pal);
    }

    public OnePpsDialog badge(String text, int tone) {
        this.badgeText = text;
        this.badgeTone = tone;
        return this;
    }

    public OnePpsDialog title(String t) {
        this.title = t;
        return this;
    }

    public OnePpsDialog subtitle(String s) {
        this.subtitle = s;
        return this;
    }

    public OnePpsDialog message(String m) {
        this.message = m;
        return this;
    }

    public OnePpsDialog codeBlock(String c) {
        this.codeBlock = c;
        return this;
    }

    public OnePpsDialog customView(View v) {
        this.customView = v;
        return this;
    }

    public OnePpsDialog positive(String text, Runnable action) {
        return positive(text, TONE_ACCENT, action);
    }

    public OnePpsDialog positive(String text, int tone, Runnable action) {
        this.positiveText = text;
        this.positiveTone = tone;
        this.positiveAction = action;
        return this;
    }

    public OnePpsDialog negative(String text, Runnable action) {
        this.negativeText = text;
        this.negativeAction = action;
        return this;
    }

    public OnePpsDialog tertiary(String text, Runnable action) {
        this.tertiaryText = text;
        this.tertiaryAction = action;
        return this;
    }

    public OnePpsDialog cancelable(boolean c) {
        this.cancelable = c;
        return this;
    }

    public Dialog show() {
        if (act == null || act.isFinishing() || act.isDestroyed()) return null;

        final Dialog dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(cancelable);
        dialog.setCanceledOnTouchOutside(cancelable);

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(18));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(pal.card);
        cardBg.setCornerRadius(dp(24));
        cardBg.setStroke(Math.max(1, dp(1)), pal.dark ? pal.line : Color.parseColor("#140F172A"));
        card.setBackground(cardBg);
        card.setElevation(dp(14));

        // 1. Optional top pill badge (e.g. "v1.2.0 → v1.2.1" or "高危操作")
        if (badgeText != null && !badgeText.isEmpty()) {
            TextView pill = new TextView(act);
            pill.setText(badgeText);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
            pill.setTypeface(Typeface.DEFAULT_BOLD);
            pill.setFontFeatureSettings("tnum");
            pill.setPadding(dp(10), dp(4), dp(10), dp(4));
            pill.setSingleLine(true);
            pill.setEllipsize(TextUtils.TruncateAt.END);
            int bgCol;
            int fgCol;
            if (badgeTone == TONE_DANGER) {
                bgCol = pal.dangerBg;
                fgCol = pal.danger;
            } else if (badgeTone == TONE_DEFAULT) {
                bgCol = pal.inset;
                fgCol = pal.muted;
            } else {
                bgCol = pal.tint;
                fgCol = pal.accent;
            }
            pill.setTextColor(fgCol);
            pill.setBackground(roundedBox(bgCol, 99));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pLp.bottomMargin = dp(10);
            card.addView(pill, pLp);
        }

        // 2. Title
        if (title != null && !title.isEmpty()) {
            TextView tvTitle = new TextView(act);
            tvTitle.setText(title);
            tvTitle.setTextColor(pal.ink);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(tvTitle);
        }

        // 3. Optional crisp subtitle
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(act);
            tvSub.setText(subtitle);
            tvSub.setTextColor(pal.muted);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvSub.setFontFeatureSettings("tnum");
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(4);
            card.addView(tvSub, sLp);
        }

        // 4. Bounded scrollable body for message / code / custom view
        boolean hasBody = (message != null && !message.isEmpty())
                || (codeBlock != null && !codeBlock.isEmpty())
                || customView != null;
        if (hasBody) {
            MaxHeightScrollView sv = new MaxHeightScrollView(act, dp(330));
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);

            LinearLayout body = new LinearLayout(act);
            body.setOrientation(LinearLayout.VERTICAL);

            if (message != null && !message.isEmpty()) {
                TextView tvMsg = new TextView(act);
                tvMsg.setText(message);
                tvMsg.setTextColor(pal.dark ? Color.parseColor("#CBD6EA") : Color.parseColor("#47546B"));
                tvMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                tvMsg.setLineSpacing(dp(4), 1.0f);
                body.addView(tvMsg);
            }

            if (codeBlock != null && !codeBlock.isEmpty()) {
                TextView tvCode = new TextView(act);
                tvCode.setText(codeBlock);
                tvCode.setTextColor(pal.ink);
                tvCode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                tvCode.setTypeface(Typeface.MONOSPACE);
                tvCode.setLineSpacing(dp(3), 1.0f);
                tvCode.setTextIsSelectable(true);
                tvCode.setPadding(dp(12), dp(10), dp(12), dp(10));
                tvCode.setBackground(roundedBox(pal.inset, 12));
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (message != null && !message.isEmpty()) cLp.topMargin = dp(12);
                body.addView(tvCode, cLp);
            }

            if (customView != null) {
                LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if ((message != null && !message.isEmpty()) || (codeBlock != null && !codeBlock.isEmpty())) {
                    vLp.topMargin = dp(12);
                }
                body.addView(customView, vLp);
            }

            sv.addView(body, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            svLp.topMargin = dp(12);
            card.addView(sv, svLp);
        }

        // 5. Primary & Secondary pill buttons (equal width on 2-button layout, full width on 1-button)
        boolean hasNeg = negativeText != null && !negativeText.isEmpty();
        boolean hasPos = positiveText != null && !positiveText.isEmpty();
        if (hasNeg || hasPos) {
            LinearLayout btnRow = new LinearLayout(act);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            brLp.topMargin = dp(18);

            if (hasNeg) {
                TextView btnNeg = buildActionBtn(negativeText, pal.inset, pal.ink);
                btnNeg.setOnClickListener(v -> {
                    dialog.dismiss();
                    if (negativeAction != null) negativeAction.run();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
                if (hasPos) lp.rightMargin = dp(10);
                btnRow.addView(btnNeg, lp);
            }

            if (hasPos) {
                int fill;
                if (positiveTone == TONE_DANGER) {
                    fill = pal.dark ? Color.parseColor("#E05248") : Color.parseColor("#D93F28");
                } else {
                    fill = pal.blue;
                }
                TextView btnPos = buildActionBtn(positiveText, fill, Color.WHITE);
                btnPos.setOnClickListener(v -> {
                    dialog.dismiss();
                    if (positiveAction != null) positiveAction.run();
                });
                btnRow.addView(btnPos, new LinearLayout.LayoutParams(0, dp(42), 1f));
            }
            card.addView(btnRow, brLp);
        }

        // 6. Optional tertiary subtle link (e.g. "忽略此版本")
        if (tertiaryText != null && !tertiaryText.isEmpty()) {
            TextView tvTer = new TextView(act);
            tvTer.setText(tertiaryText);
            tvTer.setTextColor(pal.muted);
            tvTer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvTer.setTypeface(Typeface.DEFAULT_BOLD);
            tvTer.setGravity(Gravity.CENTER);
            tvTer.setPadding(dp(12), dp(8), dp(12), dp(2));
            tvTer.setOnClickListener(v -> {
                dialog.dismiss();
                if (tertiaryAction != null) tertiaryAction.run();
            });
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = dp(6);
            card.addView(tvTer, tLp);
        }

        dialog.setContentView(card);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = act.getResources().getDisplayMetrics().widthPixels;
            int targetW = Math.min(screenW - dp(36), dp(380));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = targetW;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.CENTER;
            lp.dimAmount = pal.dark ? 0.64f : 0.46f;
            w.setAttributes(lp);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
        return dialog;
    }

    private TextView buildActionBtn(String label, int bgColor, int textColor) {
        TextView btn = new TextView(act);
        btn.setText(label);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        btn.setBackground(roundedBox(bgColor, 13));
        return btn;
    }

    private GradientDrawable roundedBox(int fill, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, act.getResources().getDisplayMetrics()));
    }

    private static final class MaxHeightScrollView extends ScrollView {
        private final int maxHeightPx;

        MaxHeightScrollView(Activity ctx, int maxHeightPx) {
            super(ctx);
            this.maxHeightPx = maxHeightPx;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int bounded = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST);
            super.onMeasure(widthMeasureSpec, bounded);
        }
    }
}
