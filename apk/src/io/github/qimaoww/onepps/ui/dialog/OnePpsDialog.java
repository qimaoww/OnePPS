package io.github.qimaoww.onepps.ui.dialog;

import io.github.qimaoww.onepps.R;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * Signature OnePPS rounded card dialog matching ThemePalette across light & dark modes.
 * Supports structured sections, tagged rows, dot checklists, monospace code blocks, and custom views.
 */
public final class OnePpsDialog {
    public static final int TONE_DEFAULT = 0;
    public static final int TONE_ACCENT = 1;
    public static final int TONE_DANGER = 2;
    public static final int TONE_AMBER = 3;
    public static final int TONE_GREEN = 4;

    private static WeakReference<AnimatedDialog> activeDialogRef = null;

    public static void dismissActive(Activity act) {
        if (activeDialogRef == null) return;
        AnimatedDialog prev = activeDialogRef.get();
        if (prev != null && (act == null || prev.hostAct == act)) {
            prev.dismissImmediate();
            activeDialogRef = null;
        }
    }

    private static void finishDismissingDialog(Activity act) {
        if (activeDialogRef == null) return;
        AnimatedDialog prev = activeDialogRef.get();
        if (prev != null && prev.hostAct == act && prev.isDismissing()) {
            prev.dismissImmediate();
        }
    }

    private static final class Block {
        static final int KIND_PARAGRAPH = 0;
        static final int KIND_SECTION = 1;
        static final int KIND_TAG_ROW = 2;
        static final int KIND_BULLET = 3;
        static final int KIND_DIVIDER = 4;
        static final int KIND_CODE = 5;
        static final int KIND_VIEW = 6;

        final int kind;
        final String primary;
        final String secondary;
        final int tone;
        final View view;

        Block(int kind, String primary, String secondary, int tone, View view) {
            this.kind = kind;
            this.primary = primary;
            this.secondary = secondary;
            this.tone = tone;
            this.view = view;
        }
    }

    private final Activity act;
    private final ThemePalette pal;
    private String badgeText;
    private int badgeTone = TONE_ACCENT;
    private String title;
    private String subtitle;
    private final List<Block> blocks = new ArrayList<>();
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
        if (m != null && !m.isEmpty()) {
            blocks.add(new Block(Block.KIND_PARAGRAPH, m, null, TONE_DEFAULT, null));
        }
        return this;
    }

    public OnePpsDialog section(String heading) {
        if (heading != null && !heading.isEmpty()) {
            blocks.add(new Block(Block.KIND_SECTION, heading, null, TONE_ACCENT, null));
        }
        return this;
    }

    public OnePpsDialog tagRow(String tag, int tone, String desc) {
        blocks.add(new Block(Block.KIND_TAG_ROW, tag, desc, tone, null));
        return this;
    }

    public OnePpsDialog bullet(String text, int tone) {
        if (text != null && !text.isEmpty()) {
            blocks.add(new Block(Block.KIND_BULLET, text, null, tone, null));
        }
        return this;
    }

    public OnePpsDialog divider() {
        blocks.add(new Block(Block.KIND_DIVIDER, null, null, TONE_DEFAULT, null));
        return this;
    }

    public OnePpsDialog codeBlock(String code) {
        if (code != null && !code.isEmpty()) {
            blocks.add(new Block(Block.KIND_CODE, code, null, TONE_DEFAULT, null));
        }
        return this;
    }

    public OnePpsDialog customView(View v) {
        if (v != null) {
            blocks.add(new Block(Block.KIND_VIEW, null, null, TONE_DEFAULT, v));
        }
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
        finishDismissingDialog(act);

        final AnimatedDialog dialog = new AnimatedDialog(act);
        final boolean[] actionFired = new boolean[]{false};
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(cancelable);
        dialog.setCanceledOnTouchOutside(cancelable);

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(19), dp(20), dp(18));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(pal.card);
        cardBg.setCornerRadius(dp(24));
        cardBg.setStroke(Math.max(1, dp(1)), pal.dark ? pal.line : Color.parseColor("#180F172A"));
        card.setBackground(cardBg);
        card.setElevation(dp(12));

        // 1. Optional top pill badge
        if (badgeText != null && !badgeText.isEmpty()) {
            TextView pill = buildPill(badgeText, badgeTone, 11f, 10, 4);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pLp.bottomMargin = dp(8);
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
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            tvSub.setLineSpacing(dp(2), 1.0f);
            tvSub.setFontFeatureSettings("tnum");
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(4);
            card.addView(tvSub, sLp);
        }

        // 4. Structured scrollable body
        if (!blocks.isEmpty()) {
            View headerDiv = new View(act);
            headerDiv.setBackgroundColor(pal.line);
            LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
            hdLp.topMargin = dp(13);
            hdLp.bottomMargin = dp(12);
            card.addView(headerDiv, hdLp);

            MaxHeightScrollView sv = new MaxHeightScrollView(act, dp(360));
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);

            LinearLayout body = new LinearLayout(act);
            body.setOrientation(LinearLayout.VERTICAL);

            int bodyTextCol = pal.dark ? Color.parseColor("#CFD9EB") : Color.parseColor("#3B475C");
            for (int i = 0; i < blocks.size(); i++) {
                Block b = blocks.get(i);
                int prevKind = i > 0 ? blocks.get(i - 1).kind : -1;

                if (b.kind == Block.KIND_DIVIDER) {
                    View div = new View(act);
                    div.setBackgroundColor(pal.line);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
                    lp.topMargin = dp(11);
                    lp.bottomMargin = dp(11);
                    body.addView(div, lp);
                } else if (b.kind == Block.KIND_SECTION) {
                    TextView sec = new TextView(act);
                    sec.setText(b.primary);
                    sec.setTextColor(pal.ink);
                    sec.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    sec.setTypeface(Typeface.DEFAULT_BOLD);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0 && prevKind != Block.KIND_DIVIDER) lp.topMargin = dp(10);
                    lp.bottomMargin = dp(6);
                    body.addView(sec, lp);
                } else if (b.kind == Block.KIND_PARAGRAPH) {
                    TextView tv = new TextView(act);
                    tv.setText(formatBulletLead(b.primary));
                    tv.setTextColor(bodyTextCol);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.2f);
                    tv.setLineSpacing(dp(4), 1.0f);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0 && prevKind != Block.KIND_DIVIDER && prevKind != Block.KIND_SECTION) {
                        lp.topMargin = dp(8);
                    }
                    body.addView(tv, lp);
                } else if (b.kind == Block.KIND_TAG_ROW) {
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.TOP);

                    TextView tag = buildPill(b.primary, b.tone, 11f, 8, 3);
                    tag.setMinWidth(dp(68));
                    tag.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tLp.topMargin = dp(1);
                    tLp.rightMargin = dp(10);
                    row.addView(tag, tLp);

                    TextView desc = new TextView(act);
                    desc.setText(b.secondary != null ? b.secondary : "");
                    desc.setTextColor(bodyTextCol);
                    desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.6f);
                    desc.setLineSpacing(dp(3), 1.0f);
                    desc.setFontFeatureSettings("tnum");
                    row.addView(desc, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0 && prevKind != Block.KIND_DIVIDER && prevKind != Block.KIND_SECTION) {
                        rLp.topMargin = dp(8);
                    }
                    body.addView(row, rLp);
                } else if (b.kind == Block.KIND_BULLET) {
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.TOP);

                    View dot = new View(act);
                    GradientDrawable dBg = new GradientDrawable();
                    dBg.setShape(GradientDrawable.OVAL);
                    dBg.setColor(toneDotColor(b.tone));
                    dot.setBackground(dBg);
                    LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(6), dp(6));
                    dLp.topMargin = dp(6.5f);
                    dLp.rightMargin = dp(9);
                    row.addView(dot, dLp);

                    TextView tv = new TextView(act);
                    tv.setText(formatBulletLead(b.primary));
                    tv.setTextColor(bodyTextCol);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.6f);
                    tv.setLineSpacing(dp(3), 1.0f);
                    tv.setFontFeatureSettings("tnum");
                    row.addView(tv, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0 && prevKind != Block.KIND_DIVIDER && prevKind != Block.KIND_SECTION) {
                        rLp.topMargin = dp(6);
                    }
                    body.addView(row, rLp);
                } else if (b.kind == Block.KIND_CODE) {
                    TextView tvCode = new TextView(act);
                    tvCode.setText(b.primary);
                    tvCode.setTextColor(pal.ink);
                    tvCode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                    tvCode.setTypeface(Typeface.MONOSPACE);
                    tvCode.setLineSpacing(dp(3), 1.0f);
                    tvCode.setTextIsSelectable(true);
                    tvCode.setPadding(dp(12), dp(10), dp(12), dp(10));
                    tvCode.setBackground(roundedBox(pal.inset, 12));
                    LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0 && prevKind != Block.KIND_DIVIDER) cLp.topMargin = dp(10);
                    body.addView(tvCode, cLp);
                } else if (b.kind == Block.KIND_VIEW && b.view != null) {
                    LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0 && prevKind != Block.KIND_DIVIDER && prevKind != Block.KIND_SECTION) {
                        vLp.topMargin = dp(10);
                    }
                    body.addView(b.view, vLp);
                }
            }

            sv.addView(body, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(sv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // 5. Primary & Secondary pill buttons
        boolean hasNeg = negativeText != null && !negativeText.isEmpty();
        boolean hasPos = positiveText != null && !positiveText.isEmpty();
        if (hasNeg || hasPos) {
            LinearLayout btnRow = new LinearLayout(act);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            brLp.topMargin = dp(16);

            if (hasNeg) {
                TextView btnNeg = buildActionBtn(negativeText, pal.inset, pal.ink);
                btnNeg.setOnClickListener(v -> {
                    if (actionFired[0] || dialog.isDismissing()) return;
                    actionFired[0] = true;
                    dialog.dismiss();
                    if (negativeAction != null) negativeAction.run();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(43), 1f);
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
                    if (actionFired[0] || dialog.isDismissing()) return;
                    actionFired[0] = true;
                    dialog.dismiss();
                    if (positiveAction != null) positiveAction.run();
                });
                btnRow.addView(btnPos, new LinearLayout.LayoutParams(0, dp(43), 1f));
            }
            card.addView(btnRow, brLp);
        }

        // 6. Optional tertiary subtle link
        if (tertiaryText != null && !tertiaryText.isEmpty()) {
            TextView tvTer = new TextView(act);
            tvTer.setText(tertiaryText);
            tvTer.setTextColor(pal.muted);
            tvTer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            tvTer.setTypeface(Typeface.DEFAULT_BOLD);
            tvTer.setGravity(Gravity.CENTER);
            tvTer.setPadding(dp(12), dp(8), dp(12), dp(2));
            tvTer.setOnClickListener(v -> {
                if (actionFired[0] || dialog.isDismissing()) return;
                actionFired[0] = true;
                dialog.dismiss();
                if (tertiaryAction != null) tertiaryAction.run();
            });
            MotionFx.attachPressFeedback(tvTer, 0.96f);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = dp(4);
            card.addView(tvTer, tLp);
        }

        // Full-screen 2-layer container: Layer 0 = edge-to-edge scrim, Layer 1 = centered card.
        // Both animate on the exact same RenderThread frame (zero WMS dimAmount IPC lag, zero shadow clipping).
        FrameLayout root = new FrameLayout(act);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        View scrimView = new View(act);
        int scrimAlpha = Math.round(255f * (pal.dark ? 0.62f : 0.44f));
        scrimView.setBackgroundColor(Color.argb(scrimAlpha, 0, 0, 0));
        root.addView(scrimView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout cardStage = new FrameLayout(act);
        cardStage.setClipChildren(false);
        cardStage.setClipToPadding(false);
        final int basePadH = dp(16);
        final int basePadV = dp(24);
        cardStage.setPadding(basePadH, basePadV, basePadH, basePadV);

        int screenW = act.getResources().getDisplayMetrics().widthPixels;
        int cardW = Math.min(screenW - dp(32), dp(372));
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        card.setClickable(true);
        cardStage.addView(card, cardLp);

        if (cancelable) {
            View.OnClickListener outsideCancel = v -> dialog.cancel();
            scrimView.setOnClickListener(outsideCancel);
            cardStage.setOnClickListener(outsideCancel);
        }

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets ins = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                l = ins.left;
                t = ins.top;
                r = ins.right;
                b = ins.bottom;
            } else {
                @SuppressWarnings("deprecation")
                int dl = insets.getSystemWindowInsetLeft();
                @SuppressWarnings("deprecation")
                int dt = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation")
                int dr = insets.getSystemWindowInsetRight();
                @SuppressWarnings("deprecation")
                int db = insets.getSystemWindowInsetBottom();
                l = dl;
                t = dt;
                r = dr;
                b = db;
            }
            cardStage.setPadding(basePadH + l, basePadV + t, basePadH + r, basePadV + b);
            return insets;
        });

        root.addView(cardStage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        dialog.attachAnimatedViews(scrimView, card);
        dialog.setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setWindowAnimations(0);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                w.setDecorFitsSystemWindows(false);
            } else {
                @SuppressWarnings("deprecation")
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                w.getDecorView().setSystemUiVisibility(flags);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                w.setNavigationBarContrastEnforced(false);
            }
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.CENTER;
            lp.dimAmount = 0f;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            w.setAttributes(lp);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        activeDialogRef = new WeakReference<>(dialog);
        dialog.show();
        return dialog;
    }

    private CharSequence formatBulletLead(String text) {
        if (text == null) return "";
        int colon = text.indexOf('：');
        if (colon > 0 && colon <= 18 && colon < text.length() - 1) {
            SpannableString ss = new SpannableString(text);
            ss.setSpan(new StyleSpan(Typeface.BOLD), 0, colon + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new ForegroundColorSpan(pal.ink), 0, colon + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return ss;
        }
        return text;
    }

    private TextView buildPill(String text, int tone, float sp, int padH, int padV) {
        TextView pill = new TextView(act);
        pill.setText(text);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setFontFeatureSettings("tnum");
        pill.setPadding(dp(padH), dp(padV), dp(padH), dp(padV));
        pill.setSingleLine(true);
        pill.setEllipsize(TextUtils.TruncateAt.END);
        int bgCol;
        int fgCol;
        if (tone == TONE_DANGER) {
            bgCol = pal.turboBg;
            fgCol = pal.turboInk;
        } else if (tone == TONE_AMBER) {
            bgCol = pal.boostBg;
            fgCol = pal.boostInk;
        } else if (tone == TONE_GREEN) {
            bgCol = pal.dark ? Color.parseColor("#1A352A") : Color.parseColor("#E6F7F0");
            fgCol = pal.green;
        } else if (tone == TONE_DEFAULT) {
            bgCol = pal.inset;
            fgCol = pal.muted;
        } else {
            bgCol = pal.tint;
            fgCol = pal.accent;
        }
        pill.setTextColor(fgCol);
        pill.setBackground(roundedBox(bgCol, 8));
        return pill;
    }

    private int toneDotColor(int tone) {
        if (tone == TONE_DANGER) return pal.turboAccent;
        if (tone == TONE_AMBER) return pal.boostSwitch;
        if (tone == TONE_GREEN) return pal.green;
        if (tone == TONE_DEFAULT) return pal.muted;
        return pal.blue;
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
        btn.setBackground(roundedBox(bgColor, 14));
        MotionFx.attachPressFeedback(btn, 0.96f);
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

    private static final class AnimatedDialog extends Dialog {
        final Activity hostAct;
        private View scrimView;
        private View cardView;
        private boolean dismissing = false;
        private boolean dismissCompleted = false;

        AnimatedDialog(Activity act) {
            super(act, android.R.style.Theme_Translucent_NoTitleBar);
            this.hostAct = act;
        }

        void attachAnimatedViews(View scrim, View card) {
            this.scrimView = scrim;
            this.cardView = card;
        }

        boolean isDismissing() {
            return dismissing;
        }

        void dismissImmediate() {
            if (dismissCompleted) return;
            dismissing = true;
            if (scrimView != null) scrimView.animate().cancel();
            if (cardView != null) cardView.animate().setListener(null).cancel();
            completeDismiss();
        }

        @Override
        public void show() {
            if (hostAct == null || hostAct.isFinishing() || hostAct.isDestroyed()) return;
            dismissing = false;
            dismissCompleted = false;
            if (!MotionFx.animatorsEnabled()) {
                if (scrimView != null) scrimView.setAlpha(1f);
                if (cardView != null) {
                    cardView.setAlpha(1f);
                    cardView.setScaleX(1f);
                    cardView.setScaleY(1f);
                    cardView.setTranslationY(0f);
                }
                super.show();
                return;
            }
            if (scrimView != null) {
                scrimView.setAlpha(0f);
            }
            if (cardView != null) {
                cardView.setAlpha(0f);
                cardView.setScaleX(0.92f);
                cardView.setScaleY(0.92f);
                cardView.setTranslationY(MotionFx.dp(hostAct, 12f));
            }
            super.show();
            if (scrimView != null) {
                scrimView.animate().cancel();
                scrimView.animate()
                        .alpha(1f)
                        .setDuration(200L)
                        .setInterpolator(MotionFx.EASE_OUT)
                        .start();
            }
            if (cardView != null) {
                cardView.animate().cancel();
                cardView.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .setDuration(240L)
                        .setInterpolator(MotionFx.SPRING_POP)
                        .start();
            }
        }

        @Override
        public void dismiss() {
            if (!isShowing()) return;
            if (hostAct == null || hostAct.isFinishing() || hostAct.isDestroyed()
                    || cardView == null || !MotionFx.animatorsEnabled()) {
                super.dismiss();
                return;
            }
            if (dismissing) return;
            dismissing = true;

            if (scrimView != null) {
                scrimView.animate().cancel();
                scrimView.animate()
                        .alpha(0f)
                        .setDuration(155L)
                        .setInterpolator(MotionFx.EASE_EXIT)
                        .start();
            }
            cardView.animate().cancel();
            cardView.animate()
                    .alpha(0f)
                    .scaleX(0.94f)
                    .scaleY(0.94f)
                    .translationY(MotionFx.dp(hostAct, 10f))
                    .setDuration(155L)
                    .setInterpolator(MotionFx.EASE_EXIT)
                    .setListener(new DismissEndListener(this))
                    .start();
        }

        void completeDismiss() {
            if (dismissCompleted) return;
            dismissCompleted = true;
            if (cardView != null) {
                cardView.animate().setListener(null);
            }
            if (isShowing() && hostAct != null && !hostAct.isDestroyed()) {
                try {
                    super.dismiss();
                } catch (Exception ignored) {}
            }
        }
    }

    private static final class DismissEndListener extends AnimatorListenerAdapter {
        private final AnimatedDialog dialog;

        DismissEndListener(AnimatedDialog dialog) {
            this.dialog = dialog;
        }

        @Override
        public void onAnimationEnd(Animator animation) {
            dialog.completeDismiss();
        }

        @Override
        public void onAnimationCancel(Animator animation) {
            // Always finish dismissing if exit animation is interrupted (never leave window stuck)
            dialog.completeDismiss();
        }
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
