package io.github.qimaoww.onepps.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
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

/**
 * Pure-native spring-animated rounded switch, plus reusable ToggleRow and TileBtn controls.
 */
public final class NativeSwitch extends View {
    public interface ToggleCallback {
        void onToggle(boolean checked);
    }

    public interface LockCheck {
        boolean isLocked();
    }

    private final ThemePalette pal;
    private final String a11yLabel;
    private final int padPx;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF thumbRect = new RectF();
    private boolean checked = false;
    private boolean initialized = false;
    private float progress = 0f;
    private ValueAnimator anim;

    public NativeSwitch(Context ctx, ThemePalette pal, int trackW, int trackH, int thumbSize, int pad, String label) {
        super(ctx);
        this.pal = pal;
        this.padPx = pad;
        this.a11yLabel = label != null ? label : "开关";
        setLayoutParams(new LinearLayout.LayoutParams(trackW, trackH));
        trackPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(Color.argb(34, 15, 23, 42));
        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(Color.WHITE);
        MotionFx.bindSwitchAccessibility(this, a11yLabel, false);
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean v) {
        if (initialized && checked == v) return;
        boolean firstBind = !initialized;
        initialized = true;
        checked = v;
        MotionFx.bindSwitchAccessibility(this, a11yLabel, checked);

        float target = checked ? 1f : 0f;
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        if (firstBind || !isLaidOut() || !MotionFx.animatorsEnabled()) {
            progress = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(progress, target);
        anim.setDuration(230L);
        anim.setInterpolator(MotionFx.SPRING_POP);
        anim.addUpdateListener(a -> {
            progress = (Float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = h / 2f;
        float clamped = Math.max(0f, Math.min(1f, progress));
        trackPaint.setColor(MotionFx.evalColor(clamped, pal.swOff, pal.blue));
        canvas.drawRoundRect(0f, 0f, w, h, r, r, trackPaint);

        float thumbD = Math.max(2f, h - padPx * 2f);
        float thumbR = thumbD / 2f;
        float travel = Math.max(0f, w - padPx * 2f - thumbD);
        float pos = Math.max(-0.04f, Math.min(1.04f, progress));
        float stretch = (float) Math.sin(clamped * Math.PI) * (thumbD * 0.14f);
        float cx = padPx + thumbR + travel * pos;
        float halfW = thumbR + stretch * 0.5f;
        float left = Math.max(padPx * 0.5f, cx - halfW);
        float right = Math.min(w - padPx * 0.5f, cx + halfW);

        thumbRect.set(left, padPx + 1.5f, right, h - padPx + 1.5f);
        canvas.drawRoundRect(thumbRect, thumbR, thumbR, shadowPaint);
        thumbRect.set(left, padPx, right, h - padPx);
        canvas.drawRoundRect(thumbRect, thumbR, thumbR, thumbPaint);
    }

    /** Labeled setting toggle row wrapping a NativeSwitch. */
    public static final class ToggleRow {
        public final LinearLayout row;
        public final TextView title;
        public final NativeSwitch toggle;
        private final ThemePalette pal;

        public ToggleRow(LinearLayout row, TextView title, NativeSwitch toggle, ThemePalette pal) {
            this.row = row;
            this.title = title;
            this.toggle = toggle;
            this.pal = pal;
        }

        public void setEnabled(boolean en) {
            row.setEnabled(en);
            toggle.setEnabled(en);
            title.setTextColor(en ? pal.ink : pal.muted);
            toggle.setAlpha(en ? 1.0f : 0.6f);
        }

        public static ToggleRow addTo(Context ctx, ThemePalette pal, LinearLayout parent,
                                      String title, LockCheck lockCheck, ToggleCallback cb) {
            return addTo(ctx, pal, parent, title, lockCheck, true, cb);
        }

        public static ToggleRow addTo(Context ctx, ThemePalette pal, LinearLayout parent,
                                      String title, LockCheck lockCheck, boolean autoFlip, ToggleCallback cb) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(ctx, 48));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = UiKit.dp(ctx, 2);
            row.setLayoutParams(lp);

            TextView label = new TextView(ctx);
            label.setText(title);
            label.setTextColor(pal.ink);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            NativeSwitch sw = new NativeSwitch(ctx, pal,
                    UiKit.dp(ctx, 46), UiKit.dp(ctx, 27), UiKit.dp(ctx, 21), UiKit.dp(ctx, 3), title);
            View.OnClickListener toggleAction = v -> {
                if ((lockCheck != null && lockCheck.isLocked()) || !sw.isEnabled()) return;
                MotionFx.hapticTick(v);
                boolean next = !sw.isChecked();
                if (autoFlip) sw.setChecked(next);
                if (cb != null) cb.onToggle(next);
            };
            sw.setOnClickListener(toggleAction);
            row.setOnClickListener(toggleAction);
            MotionFx.attachRowFeedback(row);
            row.addView(sw);

            parent.addView(row);
            return new ToggleRow(row, label, sw, pal);
        }
    }

    /** Power preset / DTBO tile button with animated active state. */
    public static final class TileBtn {
        public final LinearLayout box;
        public final TextView title;
        public final TextView sub;
        public final int radiusDp;
        private boolean wasActive = false;

        public TileBtn(LinearLayout box, TextView title, TextView sub, int radiusDp) {
            this.box = box;
            this.title = title;
            this.sub = sub;
            this.radiusDp = radiusDp;
        }

        public static TileBtn build(Context ctx, ThemePalette pal, String title, String sub,
                                    int leftM, int rightM, int heightDp, Runnable onClick) {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setBackground(UiKit.roundedBox(ctx, pal.inset, 15));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, heightDp), 1f);
            lp.leftMargin = leftM;
            lp.rightMargin = rightM;
            box.setLayoutParams(lp);

            TextView tvT = new TextView(ctx);
            tvT.setText(title);
            tvT.setTextColor(pal.ink);
            tvT.setTextSize(TypedValue.COMPLEX_UNIT_SP, heightDp >= 60 ? 20 : 17);
            tvT.setTypeface(Typeface.DEFAULT_BOLD);
            tvT.setGravity(Gravity.CENTER);
            box.addView(tvT);

            TextView tvS = null;
            if (sub != null && !sub.isEmpty()) {
                tvS = new TextView(ctx);
                tvS.setText(sub);
                tvS.setTextColor(pal.muted);
                tvS.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                tvS.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sLp.topMargin = UiKit.dp(ctx, 3);
                box.addView(tvS, sLp);
            }

            box.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                if (onClick != null) onClick.run();
            });
            MotionFx.attachPressFeedback(box, 0.95f);
            return new TileBtn(box, tvT, tvS, 15);
        }

        public void style(ThemePalette pal, boolean active, boolean clickable) {
            boolean newlyActivated = active && !wasActive;
            wasActive = active;
            box.setEnabled(clickable);
            box.setSelected(active);
            MotionFx.animateAlpha(box, (active || clickable) ? 1.0f : 0.48f, 180L);
            MotionFx.animateRoundedBg(box, active ? pal.blue : pal.inset, 0, radiusDp, 0f, 220L);
            MotionFx.animateTextColor(title, active ? Color.WHITE : pal.ink, 200L);
            if (sub != null) {
                MotionFx.animateTextColor(sub, active ? Color.parseColor("#E6EDFF") : pal.muted, 200L);
            }
            if (newlyActivated) {
                MotionFx.microPopInward(box);
            }
        }
    }
}
