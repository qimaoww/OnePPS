package io.github.qimaoww.onepps.ui.theme;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.graphics.Rect;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Unified 60/120fps native Material 3 motion, haptic & accessibility toolkit for OnePPS.
 * Zero external dependencies; respects system reduced-motion setting & 2.5s polling idempotency.
 */
public final class MotionFx {
    // Official Google Material 3 easing curves
    public static final Interpolator EASE_OUT = new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);       // Emphasized Decelerate
    public static final Interpolator EASE_IN_OUT = new PathInterpolator(0.2f, 0.0f, 0.0f, 1.0f);     // Standard
    public static final Interpolator SPRING_POP = new PathInterpolator(0.34f, 1.24f, 0.64f, 1f);   // Subtle fluid spring
    public static final Interpolator EASE_EXIT = new PathInterpolator(0.3f, 0.0f, 0.8f, 0.15f);      // Emphasized Accelerate

    private static final ArgbEvaluator ARGB = new ArgbEvaluator();
    private static final int TAG_BG_ANIM = 0x70110001;
    private static final int TAG_BG_STATE = 0x70110002;
    private static final int TAG_TXT_ANIM = 0x70110003;
    private static final int TAG_TXT_COL = 0x70110004;
    private static final int TAG_TRANS_QUEUED = 0x70110005;
    private static final int TAG_MULTI_DELEGATE = 0x70110006;

    private MotionFx() {}

    public static int evalColor(float fraction, int fromColor, int toColor) {
        float f = Math.max(0f, Math.min(1f, fraction));
        return (Integer) ARGB.evaluate(f, fromColor, toColor);
    }

    public static float dp(Context ctx, float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    public static boolean animatorsEnabled() {
        return ValueAnimator.areAnimatorsEnabled();
    }

    public static void hapticTick(View v) {
        if (v != null) {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    public static void hapticConfirm(View v) {
        if (v != null) {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        }
    }

    /**
     * Expand a compact visual icon button's touch area to at least 48dp x 48dp
     * per Google Android accessibility guidelines without altering visual layout.
     */
    public static void expandTouchTarget(View target, int minSizeDp) {
        if (target == null) return;
        android.view.ViewParent p = target.getParent();
        if (!(p instanceof ViewGroup)) return;
        expandTouchTarget((ViewGroup) p, target, minSizeDp);
    }

    /**
     * Expand a target's touch area inside an ancestor ViewGroup tall/wide enough to host
     * the full minSizeDp x minSizeDp hit rect (supports multiple expanded targets per host).
     */
    public static void expandTouchTarget(ViewGroup delegateHost, View target, int minSizeDp) {
        if (delegateHost == null || target == null) return;
        delegateHost.post(() -> {
            if (target.getWidth() <= 0 || target.getHeight() <= 0) return;
            try {
                Rect r = new Rect(0, 0, target.getWidth(), target.getHeight());
                delegateHost.offsetDescendantRectToMyCoords(target, r);
                int minPx = Math.round(dp(target.getContext(), minSizeDp));
                int dx = Math.max(0, (minPx - r.width()) / 2);
                int dy = Math.max(0, (minPx - r.height()) / 2);
                if (dx > 0 || dy > 0) {
                    r.inset(-dx, -dy);
                    MultiTouchDelegate multi = (MultiTouchDelegate) delegateHost.getTag(TAG_MULTI_DELEGATE);
                    if (multi == null) {
                        multi = new MultiTouchDelegate(delegateHost);
                        delegateHost.setTag(TAG_MULTI_DELEGATE, multi);
                        delegateHost.setTouchDelegate(multi);
                    }
                    multi.add(new TouchDelegate(r, target));
                }
            } catch (IllegalArgumentException ignored) {
                // Target no longer descendant of delegateHost
            }
        });
    }

    /**
     * Expose proper Switch role & checked state to Android TalkBack / Accessibility services.
     */
    public static void bindSwitchAccessibility(View switchView, String label, boolean checked) {
        if (switchView == null) return;
        switchView.setContentDescription(label);
        switchView.setAccessibilityDelegate(new SwitchA11yDelegate(checked));
    }

    /**
     * Lightweight tactile spring press feedback that never swallows clicks or scrolling.
     */
    public static void attachPressFeedback(View v, float pressedScale) {
        if (v == null) return;
        v.setOnTouchListener((view, event) -> {
            if (!view.isEnabled() || !view.isClickable() || !animatorsEnabled()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().cancel();
                view.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .setDuration(85L)
                        .setInterpolator(EASE_OUT)
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.animate().cancel();
                view.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(SPRING_POP)
                        .start();
            }
            return false;
        });
    }

    /**
     * Subtle row press alpha highlight for settings & list rows.
     */
    public static void attachRowFeedback(View v) {
        if (v == null) return;
        v.setOnTouchListener((view, event) -> {
            if (!view.isEnabled() || !view.isClickable()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().cancel();
                view.animate().alpha(0.68f).setDuration(75L).setInterpolator(EASE_OUT).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.animate().cancel();
                view.animate().alpha(1f).setDuration(180L).setInterpolator(EASE_OUT).start();
            }
            return false;
        });
    }

    /**
     * Crisp micro-pop feedback when an option or icon becomes newly active.
     */
    public static void microPop(View v, float peakScale) {
        if (v == null || !v.isLaidOut() || !animatorsEnabled()) return;
        v.animate().cancel();
        v.setScaleX(0.94f);
        v.setScaleY(0.94f);
        v.animate()
                .scaleX(peakScale)
                .scaleY(peakScale)
                .setDuration(110L)
                .setInterpolator(EASE_OUT)
                .withEndAction(() -> v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(150L)
                        .setInterpolator(SPRING_POP)
                        .start())
                .start();
    }

    /**
     * Crisp inward micro-pop (0.96 -> 1.0) safe for tightly packed horizontal tiles/chips:
     * never scales above 1.0f so adjacent siblings never clip or fight over z-order.
     */
    public static void microPopInward(View v) {
        if (v == null || !v.isLaidOut() || !animatorsEnabled()) return;
        v.animate().cancel();
        v.setScaleX(0.955f);
        v.setScaleY(0.955f);
        v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180L)
                .setInterpolator(EASE_OUT)
                .start();
    }

    /**
     * Resolve the best layout container for ChangeBounds so sibling cards stacked in a
     * vertical LinearLayout slide smoothly in lockstep with a resizing card (never jumping
     * or colliding). Never uses Fade.OUT so zero ghost views ever enter ViewGroupOverlay.
     */
    public static ViewGroup resolveMorphRoot(ViewGroup card) {
        if (card == null) return null;
        if (card.getParent() instanceof LinearLayout) {
            LinearLayout parent = (LinearLayout) card.getParent();
            if (parent.getOrientation() == LinearLayout.VERTICAL && parent.isLaidOut()) {
                return parent;
            }
        }
        return card;
    }

    /**
     * Begin a clean ChangeBounds-only layout transition (zero ViewGroupOverlay ghosting),
     * deduplicated per frame so multiple visibility updates in one render pass coalesce cleanly.
     */
    public static void beginCardTransition(ViewGroup container, long durationMs) {
        if (container == null || !container.isLaidOut() || !animatorsEnabled()) return;
        ViewGroup root = resolveMorphRoot(container);
        if (root == null || !root.isLaidOut()) return;
        if (Boolean.TRUE.equals(root.getTag(TAG_TRANS_QUEUED))) return;
        root.setTag(TAG_TRANS_QUEUED, Boolean.TRUE);
        root.post(() -> root.setTag(TAG_TRANS_QUEUED, null));
        ChangeBounds cb = new ChangeBounds();
        cb.setInterpolator(EASE_OUT);
        cb.setDuration(durationMs);
        TransitionManager.beginDelayedTransition(root, cb);
    }

    /**
     * Idempotent animated visibility toggle using ChangeBounds-only parent morph + in-place
     * alpha reveal. Never uses Fade.OUT overlay, so disappearing views never float on top of
     * sliding siblings below.
     */
    public static boolean setVisibleAnimated(ViewGroup container, View view, boolean show) {
        return setVisibleAnimated(container, view, show, true);
    }

    public static boolean setVisibleAnimated(ViewGroup container, View view, boolean show, boolean animate) {
        if (view == null) return false;
        int target = show ? View.VISIBLE : View.GONE;
        if (view.getVisibility() == target) return false;
        if (animate && container != null && container.isLaidOut()) {
            beginCardTransition(container, 220L);
        }
        view.animate().cancel();
        if (show) {
            view.setVisibility(View.VISIBLE);
            view.setTranslationY(0f);
            if (animate && view.isAttachedToWindow() && animatorsEnabled()) {
                view.setAlpha(0f);
                view.animate()
                        .alpha(1f)
                        .setDuration(200L)
                        .setInterpolator(EASE_OUT)
                        .start();
            } else {
                view.setAlpha(1f);
            }
        } else {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            view.setVisibility(View.GONE);
        }
        return true;
    }

    /**
     * Smoothly morph a rounded box background (fill + optional stroke).
     * Idempotent: skips animation if fill/stroke/radius already match target.
     */
    public static void animateRoundedBg(View v, int targetFill, int targetStroke,
                                        float radiusDp, float strokeDp, long durationMs) {
        if (v == null) return;
        int radiusPx = Math.round(dp(v.getContext(), radiusDp));
        int strokePx = strokeDp > 0f ? Math.max(1, Math.round(dp(v.getContext(), strokeDp))) : 0;

        int[] prev = (int[]) v.getTag(TAG_BG_STATE);
        if (prev != null && prev[0] == targetFill && prev[1] == targetStroke
                && prev[2] == radiusPx && prev[3] == strokePx) {
            return;
        }

        ValueAnimator running = (ValueAnimator) v.getTag(TAG_BG_ANIM);
        if (running != null) {
            running.cancel();
            v.setTag(TAG_BG_ANIM, null);
        }

        final int startFill = (prev != null) ? prev[0] : targetFill;
        final int startStroke = (prev != null) ? prev[1] : targetStroke;
        v.setTag(TAG_BG_STATE, new int[]{targetFill, targetStroke, radiusPx, strokePx});

        GradientDrawable gd;
        if (v.getBackground() instanceof GradientDrawable) {
            gd = (GradientDrawable) v.getBackground().mutate();
        } else {
            gd = new GradientDrawable();
            v.setBackground(gd);
        }
        gd.setCornerRadius(radiusPx);

        if (prev == null || !v.isLaidOut() || durationMs <= 0L || !animatorsEnabled()) {
            gd.setColor(targetFill);
            gd.setStroke(strokePx, targetStroke);
            return;
        }

        final GradientDrawable targetDrawable = gd;
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(durationMs);
        anim.setInterpolator(EASE_OUT);
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            targetDrawable.setColor(evalColor(f, startFill, targetFill));
            if (strokePx > 0 || startStroke != 0) {
                int sCol = evalColor(f, startStroke, targetStroke);
                int sW = strokePx > 0 ? strokePx : (f < 1f ? Math.max(1, Math.round(dp(v.getContext(), 1f))) : 0);
                targetDrawable.setStroke(sW, sCol);
            }
        });
        anim.addListener(new ClearTagListener(v, TAG_BG_ANIM));
        v.setTag(TAG_BG_ANIM, anim);
        anim.start();
    }

    /**
     * Smoothly morph a TextView's text color (idempotent).
     */
    public static void animateTextColor(TextView tv, int targetColor, long durationMs) {
        if (tv == null) return;
        Integer prevObj = (Integer) tv.getTag(TAG_TXT_COL);
        if (prevObj != null && prevObj == targetColor) {
            return;
        }
        ValueAnimator running = (ValueAnimator) tv.getTag(TAG_TXT_ANIM);
        if (running != null) {
            running.cancel();
            tv.setTag(TAG_TXT_ANIM, null);
        }
        final int startCol = prevObj != null ? prevObj : tv.getCurrentTextColor();
        tv.setTag(TAG_TXT_COL, targetColor);
        if (prevObj == null || !tv.isLaidOut() || durationMs <= 0L || !animatorsEnabled()) {
            tv.setTextColor(targetColor);
            return;
        }
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(durationMs);
        anim.setInterpolator(EASE_OUT);
        anim.addUpdateListener(a -> tv.setTextColor(evalColor((Float) a.getAnimatedValue(), startCol, targetColor)));
        anim.addListener(new ClearTagListener(tv, TAG_TXT_ANIM));
        tv.setTag(TAG_TXT_ANIM, anim);
        anim.start();
    }

    /**
     * Smoothly animate alpha only when target alpha actually changes.
     */
    public static void animateAlpha(View v, float targetAlpha, long durationMs) {
        if (v == null) return;
        if (Math.abs(v.getAlpha() - targetAlpha) < 0.01f) return;
        if (!v.isLaidOut() || durationMs <= 0L || !animatorsEnabled()) {
            v.setAlpha(targetAlpha);
            return;
        }
        v.animate().alpha(targetAlpha).setDuration(durationMs).setInterpolator(EASE_OUT).start();
    }

    /**
     * Smoothly animate an entering view with fade + vertical slide.
     */
    public static void animateEnterSlide(View v, float fromTranslationDp, long delayMs, long durationMs) {
        if (v == null) return;
        if (!animatorsEnabled()) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            return;
        }
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), fromTranslationDp));
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delayMs)
                .setDuration(durationMs)
                .setInterpolator(EASE_OUT)
                .start();
    }

    /**
     * Zero-nesting horizontal LinearLayout that draws a silky-smooth animated sliding
     * pill indicator behind the currently selected child tab/segment.
     */
    public static final class SlidingSegmentTray extends LinearLayout {
        private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF pillRect = new RectF();
        private final float cornerRadiusPx;
        private final boolean subtleShadow;
        private final float density;

        private int selectedIndex = -1;
        private int targetColor = Color.TRANSPARENT;
        private float curLeft = -1f;
        private float curRight = -1f;
        private float curTop = 0f;
        private float curBottom = 0f;
        private int curColor = Color.TRANSPARENT;
        private float curAlpha = 0f;
        private ValueAnimator slideAnim;

        public SlidingSegmentTray(Context ctx, float pillCornerDp, boolean subtleShadow) {
            super(ctx);
            setOrientation(HORIZONTAL);
            setWillNotDraw(false);
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.cornerRadiusPx = pillCornerDp * density;
            this.subtleShadow = subtleShadow;
            pillPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setStyle(Paint.Style.FILL);
        }

        public void select(int index, int fillColor, boolean animate) {
            boolean sameIdx = (index == selectedIndex);
            boolean sameCol = (fillColor == targetColor);
            if (sameIdx && sameCol) {
                return;
            }
            int prevIdx = selectedIndex;
            selectedIndex = index;
            targetColor = fillColor;

            if (slideAnim != null) {
                slideAnim.cancel();
                slideAnim = null;
            }

            if (!isLaidOut() || !animate || !animatorsEnabled()) {
                snapToTarget();
                invalidate();
                return;
            }

            if (index < 0 || index >= getChildCount()) {
                final float sAlpha = curAlpha;
                if (sAlpha <= 0.01f) {
                    curAlpha = 0f;
                    invalidate();
                    return;
                }
                slideAnim = ValueAnimator.ofFloat(0f, 1f);
                slideAnim.setDuration(180L);
                slideAnim.setInterpolator(EASE_OUT);
                slideAnim.addUpdateListener(a -> {
                    float f = (Float) a.getAnimatedValue();
                    curAlpha = sAlpha * (1f - f);
                    invalidate();
                });
                slideAnim.start();
                return;
            }

            View target = getChildAt(index);
            final float dstL = target.getLeft();
            final float dstR = target.getRight();
            final float dstT = target.getTop();
            final float dstB = target.getBottom();

            // If previously unselected (hidden), fade & gently pop in at target position
            if (prevIdx < 0 || curLeft < 0f || curAlpha <= 0.05f) {
                curLeft = dstL;
                curRight = dstR;
                curTop = dstT;
                curBottom = dstB;
                curColor = fillColor;
                final float sAlpha = curAlpha;
                slideAnim = ValueAnimator.ofFloat(0f, 1f);
                slideAnim.setDuration(200L);
                slideAnim.setInterpolator(EASE_OUT);
                slideAnim.addUpdateListener(a -> {
                    float f = (Float) a.getAnimatedValue();
                    curAlpha = sAlpha + (1f - sAlpha) * f;
                    invalidate();
                });
                slideAnim.start();
                return;
            }

            final float srcL = curLeft;
            final float srcR = curRight;
            final float srcT = curTop;
            final float srcB = curBottom;
            final int srcC = curColor;
            final float srcA = curAlpha;

            slideAnim = ValueAnimator.ofFloat(0f, 1f);
            slideAnim.setDuration(240L);
            slideAnim.setInterpolator(EASE_OUT);
            slideAnim.addUpdateListener(a -> {
                float f = (Float) a.getAnimatedValue();
                curLeft = srcL + (dstL - srcL) * f;
                curRight = srcR + (dstR - srcR) * f;
                curTop = srcT + (dstT - srcT) * f;
                curBottom = srcB + (dstB - srcB) * f;
                curColor = evalColor(f, srcC, fillColor);
                curAlpha = srcA + (1f - srcA) * f;
                invalidate();
            });
            slideAnim.start();
        }

        private void snapToTarget() {
            if (selectedIndex < 0 || selectedIndex >= getChildCount()) {
                curAlpha = 0f;
                return;
            }
            View child = getChildAt(selectedIndex);
            curLeft = child.getLeft();
            curRight = child.getRight();
            curTop = child.getTop();
            curBottom = child.getBottom();
            curColor = targetColor;
            curAlpha = 1f;
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (slideAnim == null || !slideAnim.isRunning()) {
                snapToTarget();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (curAlpha <= 0.01f || curRight <= curLeft || curBottom <= curTop) return;
            if (subtleShadow) {
                int shAlpha = Math.round(24f * curAlpha);
                shadowPaint.setColor(Color.argb(shAlpha, 15, 23, 42));
                pillRect.set(curLeft, curTop + density * 1.2f, curRight, curBottom + density * 1.4f);
                canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, shadowPaint);
            }
            int baseAlpha = Color.alpha(curColor);
            int drawAlpha = Math.round(baseAlpha * curAlpha);
            pillPaint.setColor(Color.argb(drawAlpha, Color.red(curColor), Color.green(curColor), Color.blue(curColor)));
            pillRect.set(curLeft, curTop, curRight, curBottom);
            canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, pillPaint);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (slideAnim != null) {
                slideAnim.cancel();
                slideAnim = null;
            }
            super.onDetachedFromWindow();
        }
    }

    private static final class MultiTouchDelegate extends TouchDelegate {
        private final List<TouchDelegate> delegates = new ArrayList<>();

        MultiTouchDelegate(View host) {
            super(new Rect(), host);
        }

        void add(TouchDelegate td) {
            if (td != null) delegates.add(td);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX();
            float y = event.getY();
            for (int i = delegates.size() - 1; i >= 0; i--) {
                event.setLocation(x, y);
                if (delegates.get(i).onTouchEvent(event)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final class SwitchA11yDelegate extends View.AccessibilityDelegate {
        private final boolean checked;

        SwitchA11yDelegate(boolean checked) {
            this.checked = checked;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName("android.widget.Switch");
            info.setCheckable(true);
            info.setChecked(checked);
        }
    }

    private static final class ClearTagListener extends AnimatorListenerAdapter {
        private final View target;
        private final int tagKey;

        ClearTagListener(View target, int tagKey) {
            this.target = target;
            this.tagKey = tagKey;
        }

        @Override
        public void onAnimationEnd(Animator animation) {
            if (target.getTag(tagKey) == animation) {
                target.setTag(tagKey, null);
            }
        }
    }
}
