package io.github.qimaoww.onepps.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.widget.LinearLayout;

import io.github.qimaoww.onepps.ui.theme.ThemePalette;

/**
 * Obsidian-cobalt hero power meter card with harmonic cyan-mint background waves.
 */
public final class MeterCardView extends LinearLayout {
    private final ThemePalette pal;
    private final float radius;
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final Path wavePath = new Path();
    private final RectF bounds = new RectF();
    private int lastW = -1;
    private int lastH = -1;

    public MeterCardView(Context ctx, ThemePalette pal, float radiusPx) {
        super(ctx);
        this.pal = pal;
        this.radius = radiusPx;
        setWillNotDraw(false);
        float d = ctx.getResources().getDisplayMetrics().density;
        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeWidth(d * 0.7f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (w != lastW || h != lastH) {
            lastW = w;
            lastH = h;
            bounds.set(0, 0, w, h);
            clipPath.reset();
            clipPath.addRoundRect(bounds, radius, radius, Path.Direction.CW);

            bgPaint.setShader(new LinearGradient(
                    0f, h, w * 0.9f, 0f,
                    new int[]{pal.meter0, pal.meter1, pal.meter2},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP));

            wavePaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{
                            Color.argb(56, 120, 210, 255),
                            Color.argb(14, 120, 210, 255),
                            Color.argb(52, 92, 232, 255),
                            Color.argb(22, 92, 232, 255),
                            Color.argb(82, 164, 255, 218)
                    },
                    new float[]{0f, 0.22f, 0.56f, 0.78f, 1f},
                    Shader.TileMode.CLAMP));
        }

        int save = canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawRect(bounds, bgPaint);

        float sx = w / 358f;
        float sy = (h * 0.44f) / 181f;
        for (int i = 0; i < 12; i++) {
            float y0 = (148f + i * 2.8f) * sy;
            float c1y = (220f - i * 2.6f) * sy;
            float c2y = (118f + i * 3.8f) * sy;
            float m1y = (146f + i * 1.3f) * sy;
            float c3y = (176f - i * 5.8f) * sy;
            float yEnd = (66f - i * 2.6f) * sy;

            wavePath.reset();
            wavePath.moveTo(0f, y0);
            wavePath.cubicTo(80f * sx, c1y, 135f * sx, c2y, 204f * sx, m1y);
            wavePath.cubicTo(273f * sx, 2f * m1y - c2y, 310f * sx, c3y, 358f * sx, yEnd);
            canvas.drawPath(wavePath, wavePaint);
        }
        canvas.restoreToCount(save);
    }
}
