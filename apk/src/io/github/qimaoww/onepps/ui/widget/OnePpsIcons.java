package io.github.qimaoww.onepps.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import io.github.qimaoww.onepps.ui.theme.MotionFx;

/**
 * Pure-native vector iconography and LED matrix views (zero bitmaps, zero WebView).
 */
public final class OnePpsIcons {
    private OnePpsIcons() {}

    /** Native vector icons matching WebUI's SVG iconography (Sparkle, Flame, Plug, Stats). */
    public static final class CardIconView extends View {
        public static final int SPARKLE = 0;
        public static final int FLAME = 1;
        public static final int PLUG = 2;
        public static final int STATS = 3;
        public static final int BATT_UNLOCK = 4;

        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int targetColor;
        private ValueAnimator colorAnim;

        public CardIconView(Context ctx, int kind, int color) {
            super(ctx);
            this.kind = kind;
            this.targetColor = color;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * 1.75f);
        }

        public void setColor(int color) {
            if (targetColor == color) return;
            int from = paint.getColor();
            targetColor = color;
            if (colorAnim != null) {
                colorAnim.cancel();
                colorAnim = null;
            }
            if (!isLaidOut() || !MotionFx.animatorsEnabled()) {
                paint.setColor(color);
                invalidate();
                return;
            }
            colorAnim = ValueAnimator.ofFloat(0f, 1f);
            colorAnim.setDuration(220L);
            colorAnim.setInterpolator(MotionFx.EASE_OUT);
            colorAnim.addUpdateListener(a -> {
                paint.setColor(MotionFx.evalColor((Float) a.getAnimatedValue(), from, color));
                invalidate();
            });
            colorAnim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (colorAnim != null) {
                colorAnim.cancel();
                colorAnim = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight()) / 24f;
            if (s <= 0f) return;
            path.reset();
            if (kind == SPARKLE) {
                path.moveTo(12f * s, 3f * s);
                path.lineTo(13.9f * s, 8.1f * s);
                path.lineTo(19f * s, 10f * s);
                path.lineTo(13.9f * s, 11.9f * s);
                path.lineTo(12f * s, 17f * s);
                path.lineTo(10.1f * s, 11.9f * s);
                path.lineTo(5f * s, 10f * s);
                path.lineTo(10.1f * s, 8.1f * s);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(19f * s, 16f * s, 19f * s, 20f * s, paint);
                canvas.drawLine(17f * s, 18f * s, 21f * s, 18f * s, paint);
                canvas.drawLine(5f * s, 4f * s, 5f * s, 7f * s, paint);
                canvas.drawLine(3.5f * s, 5.5f * s, 6.5f * s, 5.5f * s, paint);
            } else if (kind == FLAME) {
                path.moveTo(12f * s, 3f * s);
                path.cubicTo(15.6f * s, 6.6f * s, 19f * s, 9.8f * s, 19f * s, 14f * s);
                path.cubicTo(19f * s, 17.9f * s, 15.9f * s, 21f * s, 12f * s, 21f * s);
                path.cubicTo(8.1f * s, 21f * s, 5f * s, 17.9f * s, 5f * s, 14f * s);
                path.cubicTo(5f * s, 9.8f * s, 8.4f * s, 6.6f * s, 12f * s, 3f * s);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(12f * s, 10.5f * s);
                path.cubicTo(13.8f * s, 12.2f * s, 14.8f * s, 13.6f * s, 14.8f * s, 15.2f * s);
                path.cubicTo(14.8f * s, 16.8f * s, 13.5f * s, 18f * s, 12f * s, 18f * s);
                path.cubicTo(10.5f * s, 18f * s, 9.2f * s, 16.8f * s, 9.2f * s, 15.2f * s);
                path.cubicTo(9.2f * s, 13.6f * s, 10.2f * s, 12.2f * s, 12f * s, 10.5f * s);
                canvas.drawPath(path, paint);
            } else if (kind == PLUG) {
                canvas.drawLine(8f * s, 3f * s, 8f * s, 7f * s, paint);
                canvas.drawLine(16f * s, 3f * s, 16f * s, 7f * s, paint);
                path.moveTo(6f * s, 7f * s);
                path.lineTo(18f * s, 7f * s);
                path.lineTo(18f * s, 11f * s);
                path.cubicTo(18f * s, 14.5f * s, 15.3f * s, 17f * s, 12f * s, 17f * s);
                path.cubicTo(8.7f * s, 17f * s, 6f * s, 14.5f * s, 6f * s, 11f * s);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(12f * s, 17f * s, 12f * s, 21f * s, paint);
            } else if (kind == BATT_UNLOCK) {
                RectF r = new RectF(2.5f * s, 6.2f * s, 18.2f * s, 17.8f * s);
                canvas.drawRoundRect(r, 2.8f * s, 2.8f * s, paint);
                canvas.drawLine(20.6f * s, 9.6f * s, 20.6f * s, 14.4f * s, paint);
                canvas.drawLine(6.8f * s, 12.0f * s, 13.8f * s, 12.0f * s, paint);
                canvas.drawLine(10.3f * s, 8.8f * s, 10.3f * s, 15.2f * s, paint);
            } else {
                canvas.drawLine(5f * s, 20f * s, 5f * s, 14f * s, paint);
                canvas.drawLine(12f * s, 20f * s, 12f * s, 4f * s, paint);
                canvas.drawLine(19f * s, 20f * s, 19f * s, 9f * s, paint);
            }
        }
    }

    /** 12-cell precision LED battery matrix with smooth animated fill transitions. */
    public static final class LedSocMatrixView extends View {
        private static final int SEGMENTS = 12;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cell = new RectF();
        private final float corner;
        private int socPct = 0;
        private float displaySoc = 0f;
        private boolean hasBound = false;
        private boolean charging = false;
        private ValueAnimator socAnim;

        public LedSocMatrixView(Context ctx) {
            super(ctx);
            corner = ctx.getResources().getDisplayMetrics().density * 1.5f;
        }

        public void update(int soc, boolean chg) {
            int clamped = Math.max(0, Math.min(100, soc));
            boolean chgChanged = (this.charging != chg);
            boolean socChanged = (this.socPct != clamped);
            this.charging = chg;
            this.socPct = clamped;

            if (!hasBound || !isLaidOut() || !MotionFx.animatorsEnabled()) {
                hasBound = true;
                displaySoc = clamped;
                if (socAnim != null) { socAnim.cancel(); socAnim = null; }
                invalidate();
                return;
            }
            if (socChanged) {
                if (socAnim != null) socAnim.cancel();
                final float from = displaySoc;
                socAnim = ValueAnimator.ofFloat(from, clamped);
                socAnim.setDuration(280L);
                socAnim.setInterpolator(MotionFx.EASE_OUT);
                socAnim.addUpdateListener(a -> {
                    displaySoc = (Float) a.getAnimatedValue();
                    invalidate();
                });
                socAnim.start();
            } else if (chgChanged) {
                invalidate();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (socAnim != null) {
                socAnim.cancel();
                socAnim = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float gap = getResources().getDisplayMetrics().density * 3f;
            float cellW = (w - gap * (SEGMENTS - 1)) / SEGMENTS;
            int lit = displaySoc > 0.5f ? Math.max(1, Math.round((displaySoc / 100f) * SEGMENTS)) : 0;

            for (int i = 0; i < SEGMENTS; i++) {
                float x = i * (cellW + gap);
                if (i < lit) {
                    if (charging) {
                        paint.setColor(i >= lit - 2 ? Color.parseColor("#A4FFDA")
                                : (i >= 6 ? Color.parseColor("#5CE6D8") : Color.parseColor("#4CC6FF")));
                    } else {
                        paint.setColor(i >= 6 ? Color.parseColor("#7CE8D8") : Color.parseColor("#64BEFF"));
                    }
                } else {
                    paint.setColor(Color.argb(45, 255, 255, 255));
                }
                cell.set(x, 0f, x + cellW, h);
                canvas.drawRoundRect(cell, corner, corner, paint);
            }
        }
    }

    /** Navigation bar & tablet rail vector icons (Home, Battery, Settings Gear). */
    public static final class TabIconView extends View {
        public static final int HOME = 0;
        public static final int BATTERY = 1;
        public static final int GEAR = 2;

        private final int kind;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cutoutPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private boolean selected = false;

        public TabIconView(Context ctx, int kind, int color, int cutoutColor) {
            super(ctx);
            this.kind = kind;
            float d = ctx.getResources().getDisplayMetrics().density;
            fillPaint.setColor(color);
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setColor(color);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setStrokeWidth(d * 1.75f);
            cutoutPaint.setColor(cutoutColor);
            cutoutPaint.setStyle(Paint.Style.FILL);
        }

        public void setState(int color, int cutoutColor, boolean sel) {
            if (fillPaint.getColor() != color || cutoutPaint.getColor() != cutoutColor || selected != sel) {
                fillPaint.setColor(color);
                strokePaint.setColor(color);
                cutoutPaint.setColor(cutoutColor);
                selected = sel;
                invalidate();
            }
        }

        private void buildHomePath(float ox, float oy, float s, boolean includeDoorCutout) {
            path.reset();
            if (includeDoorCutout) {
                path.moveTo(ox + 3.4f * s, oy + 10.6f * s);
                path.lineTo(ox + 12.0f * s, oy + 3.4f * s);
                path.lineTo(ox + 20.6f * s, oy + 10.6f * s);
                path.lineTo(ox + 20.6f * s, oy + 19.2f * s);
                path.quadTo(ox + 20.6f * s, oy + 20.8f * s, ox + 19.0f * s, oy + 20.8f * s);
                path.lineTo(ox + 14.6f * s, oy + 20.8f * s);
                path.lineTo(ox + 14.6f * s, oy + 15.2f * s);
                path.quadTo(ox + 14.6f * s, oy + 14.0f * s, ox + 13.4f * s, oy + 14.0f * s);
                path.lineTo(ox + 10.6f * s, oy + 14.0f * s);
                path.quadTo(ox + 9.4f * s, oy + 14.0f * s, ox + 9.4f * s, oy + 15.2f * s);
                path.lineTo(ox + 9.4f * s, oy + 20.8f * s);
                path.lineTo(ox + 5.0f * s, oy + 20.8f * s);
                path.quadTo(ox + 3.4f * s, oy + 20.8f * s, ox + 3.4f * s, oy + 19.2f * s);
                path.close();
            } else {
                path.moveTo(ox + 3.4f * s, oy + 10.6f * s);
                path.lineTo(ox + 12.0f * s, oy + 3.4f * s);
                path.lineTo(ox + 20.6f * s, oy + 10.6f * s);
                path.lineTo(ox + 20.6f * s, oy + 19.2f * s);
                path.quadTo(ox + 20.6f * s, oy + 20.8f * s, ox + 19.0f * s, oy + 20.8f * s);
                path.lineTo(ox + 5.0f * s, oy + 20.8f * s);
                path.quadTo(ox + 3.4f * s, oy + 20.8f * s, ox + 3.4f * s, oy + 19.2f * s);
                path.close();
            }
        }

        private void buildGearPath(float cx, float cy, float s) {
            final int teeth = 6;
            final float rOut = 9.7f * s;
            final float rIn = 7.1f * s;
            final double step = (Math.PI * 2.0) / teeth;
            path.reset();
            for (int i = 0; i < teeth; i++) {
                double base = -Math.PI / 2.0 + i * step;
                double a1 = base - step * 0.21;
                double a2 = base - step * 0.13;
                double a3 = base + step * 0.13;
                double a4 = base + step * 0.21;
                double a5 = base + step * 0.50;

                float x1 = cx + (float) Math.cos(a1) * rIn;
                float y1 = cy + (float) Math.sin(a1) * rIn;
                float x2 = cx + (float) Math.cos(a2) * rOut;
                float y2 = cy + (float) Math.sin(a2) * rOut;
                float x3 = cx + (float) Math.cos(a3) * rOut;
                float y3 = cy + (float) Math.sin(a3) * rOut;
                float x4 = cx + (float) Math.cos(a4) * rIn;
                float y4 = cy + (float) Math.sin(a4) * rIn;
                float x5 = cx + (float) Math.cos(a5) * rIn;
                float y5 = cy + (float) Math.sin(a5) * rIn;

                if (i == 0) path.moveTo(x1, y1);
                else path.lineTo(x1, y1);
                path.lineTo(x2, y2);
                path.lineTo(x3, y3);
                path.lineTo(x4, y4);
                path.lineTo(x5, y5);
            }
            path.close();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float s = Math.min(w, h) / 24f;
            if (s <= 0f) return;
            float ox = (w - 24f * s) * 0.5f;
            float oy = (h - 24f * s) * 0.5f;

            if (kind == HOME) {
                if (selected) {
                    buildHomePath(ox, oy, s, false);
                    canvas.drawPath(path, fillPaint);
                    rect.set(ox + 9.5f * s, oy + 13.8f * s, ox + 14.5f * s, oy + 20.9f * s);
                    canvas.drawRoundRect(rect, 1.5f * s, 1.5f * s, cutoutPaint);
                } else {
                    buildHomePath(ox, oy, s, true);
                    canvas.drawPath(path, strokePaint);
                }
            } else if (kind == BATTERY) {
                rect.set(ox + 2.0f * s, oy + 6.0f * s, ox + 18.6f * s, oy + 18.0f * s);
                if (selected) {
                    canvas.drawRoundRect(rect, 3.0f * s, 3.0f * s, fillPaint);
                    rect.set(ox + 19.6f * s, oy + 9.4f * s, ox + 22.0f * s, oy + 14.6f * s);
                    canvas.drawRoundRect(rect, 1.1f * s, 1.1f * s, fillPaint);
                    rect.set(ox + 5.0f * s, oy + 9.0f * s, ox + 8.6f * s, oy + 15.0f * s);
                    canvas.drawRoundRect(rect, 1.0f * s, 1.0f * s, cutoutPaint);
                    rect.set(ox + 10.2f * s, oy + 9.0f * s, ox + 13.8f * s, oy + 15.0f * s);
                    canvas.drawRoundRect(rect, 1.0f * s, 1.0f * s, cutoutPaint);
                } else {
                    canvas.drawRoundRect(rect, 3.0f * s, 3.0f * s, strokePaint);
                    rect.set(ox + 19.8f * s, oy + 9.5f * s, ox + 22.0f * s, oy + 14.5f * s);
                    canvas.drawRoundRect(rect, 1.1f * s, 1.1f * s, fillPaint);
                    rect.set(ox + 5.2f * s, oy + 9.2f * s, ox + 8.4f * s, oy + 14.8f * s);
                    canvas.drawRoundRect(rect, 0.9f * s, 0.9f * s, fillPaint);
                    rect.set(ox + 10.0f * s, oy + 9.2f * s, ox + 13.2f * s, oy + 14.8f * s);
                    canvas.drawRoundRect(rect, 0.9f * s, 0.9f * s, fillPaint);
                }
            } else {
                float cx = ox + 12f * s;
                float cy = oy + 12f * s;
                buildGearPath(cx, cy, s);
                if (selected) {
                    canvas.drawPath(path, fillPaint);
                    canvas.drawCircle(cx, cy, 3.3f * s, cutoutPaint);
                } else {
                    canvas.drawPath(path, strokePaint);
                    canvas.drawCircle(cx, cy, 3.3f * s, strokePaint);
                }
            }
        }
    }

    /** Crisp lightning bolt mark. */
    public static final class BoltIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        public BoltIconView(Context ctx, int color) {
            super(ctx);
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            path.reset();
            path.moveTo(w * 0.56f, h * 0.06f);
            path.lineTo(w * 0.16f, h * 0.56f);
            path.lineTo(w * 0.48f, h * 0.56f);
            path.lineTo(w * 0.40f, h * 0.94f);
            path.lineTo(w * 0.84f, h * 0.44f);
            path.lineTo(w * 0.52f, h * 0.44f);
            path.close();
            canvas.drawPath(path, paint);
        }
    }

    /** Dual-arc refresh icon. */
    public static final class RefreshIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private final Path arrow = new Path();

        public RefreshIconView(Context ctx, int color) {
            super(ctx);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * 1.8f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float pl = getPaddingLeft();
            float pt = getPaddingTop();
            float w = getWidth() - pl - getPaddingRight();
            float h = getHeight() - pt - getPaddingBottom();
            float s = Math.min(w, h);
            float cx = pl + w / 2f;
            float cy = pt + h / 2f;
            float r = s * 0.38f;
            arc.set(cx - r, cy - r, cx + r, cy + r);
            canvas.drawArc(arc, -150f, 130f, false, paint);
            canvas.drawArc(arc, 30f, 130f, false, paint);

            float ah = r * 0.42f;
            float tx = cx + r * 0.92f;
            float ty = cy - r * 0.34f;
            arrow.reset();
            arrow.moveTo(tx - ah, ty + ah * 0.1f);
            arrow.lineTo(tx, ty);
            arrow.lineTo(tx - ah * 0.12f, ty - ah);
            canvas.drawPath(arrow, paint);

            float bx = cx - r * 0.92f;
            float by = cy + r * 0.34f;
            arrow.reset();
            arrow.moveTo(bx + ah, by - ah * 0.1f);
            arrow.lineTo(bx, by);
            arrow.lineTo(bx + ah * 0.12f, by + ah);
            canvas.drawPath(arrow, paint);
        }
    }

    /** Expand/collapse or dropdown caret icon. */
    public static final class ChevronIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean expanded = false;

        public ChevronIconView(Context ctx, int color) {
            this(ctx, color, 1.7f);
        }

        public ChevronIconView(Context ctx, int color, float strokeDp) {
            super(ctx);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * strokeDp);
        }

        public void setExpanded(boolean v) {
            expanded = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            path.reset();
            if (expanded) {
                path.moveTo(w * 0.22f, h * 0.62f);
                path.lineTo(w * 0.50f, h * 0.34f);
                path.lineTo(w * 0.78f, h * 0.62f);
            } else {
                path.moveTo(w * 0.22f, h * 0.38f);
                path.lineTo(w * 0.50f, h * 0.66f);
                path.lineTo(w * 0.78f, h * 0.38f);
            }
            canvas.drawPath(path, paint);
        }
    }
}
