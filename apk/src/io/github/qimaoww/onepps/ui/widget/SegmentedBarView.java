package io.github.qimaoww.onepps.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Lightweight pure-native horizontal segmented capsule bar with rounded ends and inner gaps.
 */
public final class SegmentedBarView extends View {
    private final float d;
    private final int emptyColor;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float[] weights = new float[0];
    private int[] colors = new int[0];

    public SegmentedBarView(Context ctx, int emptyColor) {
        super(ctx);
        this.d = ctx.getResources().getDisplayMetrics().density;
        this.emptyColor = emptyColor;
        paint.setStyle(Paint.Style.FILL);
    }

    public void setSegments(float[] weights, int[] colors) {
        this.weights = weights != null ? weights : new float[0];
        this.colors = colors != null ? colors : new int[0];
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = h * 0.5f;

        int visible = 0;
        float sum = 0f;
        int n = Math.min(weights.length, colors.length);
        for (int i = 0; i < n; i++) {
            if (weights[i] > 0.005f) {
                visible++;
                sum += weights[i];
            }
        }
        if (visible == 0 || sum <= 0f) {
            paint.setColor(emptyColor);
            rect.set(0f, 0f, w, h);
            canvas.drawRoundRect(rect, r, r, paint);
            return;
        }

        float gap = d * 2.2f;
        float avail = Math.max(1f, w - gap * (visible - 1));
        float minSeg = Math.min(d * 6f, avail / visible);
        float x = 0f;
        int drawn = 0;
        for (int i = 0; i < n; i++) {
            if (weights[i] <= 0.005f) continue;
            drawn++;
            float segW = (drawn == visible)
                    ? Math.max(minSeg, w - x)
                    : Math.max(minSeg, avail * (weights[i] / sum));
            if (x + segW > w) segW = Math.max(0f, w - x);
            paint.setColor(colors[i]);
            rect.set(x, 0f, x + segW, h);
            canvas.drawRoundRect(rect, r, r, paint);
            x += segW + gap;
        }
    }
}
