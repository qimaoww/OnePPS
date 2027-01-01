package io.github.qimaoww.onepps.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.battery.BatteryFormatters;
import io.github.qimaoww.onepps.ui.battery.BatteryFormatters.Pt;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;

/**
 * Smooth battery temperature curve canvas synchronized with BatteryCurveCanvas touch scrubbing.
 */
public final class BatteryTempCanvas extends View {

    private final BatteryCurveCanvas.OnScrubListener scrubListener;
    private final ThemePalette pal;
    private final float d;
    private final float touchSlop;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrubLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrubFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrubRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path areaPath = new Path();

    private List<ChargeArchiveStore.Sample> samples = new ArrayList<>();
    private boolean chargingCycle = true;
    private double tMin = 20, tMax = 50;
    private int scrubIdx = -1;
    private float lastPlotL, lastPlotR;
    private float downX, downY;
    private boolean scrubbing = false;

    public BatteryTempCanvas(Context ctx, BatteryCurveCanvas.OnScrubListener listener, ThemePalette pal) {
        super(ctx);
        this.scrubListener = listener;
        this.pal = pal;
        this.d = ctx.getResources().getDisplayMetrics().density;
        this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(Math.max(1f, d * 0.75f));
        gridPaint.setColor(pal.dark ? Color.parseColor("#20AFBCD3") : Color.parseColor("#1E606D83"));

        areaPaint.setStyle(Paint.Style.FILL);
        int traceCol = pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#F59E0B");

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeJoin(Paint.Join.ROUND);
        glowPaint.setStrokeWidth(d * 5.0f);
        glowPaint.setColor(BatteryFormatters.withAlpha(traceCol, pal.dark ? 56 : 40));

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setStrokeWidth(d * 2.2f);
        linePaint.setColor(traceCol);

        axisPaint.setTextSize(d * 9.5f);
        axisPaint.setColor(pal.muted);
        axisPaint.setTextAlign(Paint.Align.RIGHT);

        timePaint.setTextSize(d * 9.5f);
        timePaint.setColor(pal.muted);

        scrubLine.setStyle(Paint.Style.STROKE);
        scrubLine.setStrokeWidth(Math.max(1f, d));
        scrubLine.setColor(pal.dark ? Color.parseColor("#70FFFFFF") : Color.parseColor("#55161E30"));

        scrubFill.setStyle(Paint.Style.FILL);
        scrubFill.setColor(pal.card);

        scrubRing.setStyle(Paint.Style.STROKE);
        scrubRing.setStrokeWidth(d * 2.1f);
        scrubRing.setColor(traceCol);
    }

    public void setData(List<ChargeArchiveStore.Sample> raw, boolean chargingCycle) {
        this.chargingCycle = chargingCycle;
        samples = BatteryFormatters.downsample(raw, 360);
        if (scrubIdx >= samples.size()) scrubIdx = -1;
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (ChargeArchiveStore.Sample s : samples) {
            if (!Double.isNaN(s.temp)) {
                if (s.temp < lo) lo = s.temp;
                if (s.temp > hi) hi = s.temp;
            }
        }
        if (lo <= hi) {
            tMin = Math.max(0.0, Math.floor((lo - 2.0) / 5.0) * 5.0);
            tMax = Math.ceil((hi + 2.0) / 5.0) * 5.0;
            if (tMax - tMin < 15.0) tMax = tMin + 15.0;
        } else {
            tMin = 20;
            tMax = 50;
        }
        invalidate();
    }

    public void setExternalScrub(int idx) {
        if (scrubIdx != idx) {
            scrubIdx = idx;
            invalidate();
        }
    }

    private float mapY(double v, float top, float height) {
        double frac = Math.max(0.0, Math.min(1.0, (v - tMin) / Math.max(1e-6, tMax - tMin)));
        return (float) (top + height - frac * height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float plotL = d * 38f;
        float plotR = w - d * 8f;
        float plotT = d * 8f;
        float plotB = h - d * 18f;
        float plotW = Math.max(d * 30f, plotR - plotL);
        float plotH = Math.max(d * 24f, plotB - plotT);
        lastPlotL = plotL;
        lastPlotR = plotR;

        int rows = 3;
        for (int i = 0; i <= rows; i++) {
            float y = plotT + (plotH * i) / rows;
            canvas.drawLine(plotL, y, plotR, y, gridPaint);
            double tv = tMax - ((tMax - tMin) * i) / rows;
            canvas.drawText(String.format(Locale.US, "%.0f°C", tv), plotL - d * 5f, y + d * 3f, axisPaint);
        }

        int n = samples.size();
        if (n == 0) return;
        long startTs = samples.get(0).ts;
        long spanMs = Math.max(0L, samples.get(n - 1).ts - startTs);

        List<Pt> pts = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ChargeArchiveStore.Sample s = samples.get(i);
            if (!Double.isNaN(s.temp)) {
                float x = (n == 1 || spanMs <= 0L) ? plotR
                        : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
                pts.add(new Pt(x, mapY(s.temp, plotT, plotH)));
            }
        }
        if (!pts.isEmpty()) {
            if (pts.size() == 1) {
                linePath.reset();
                linePath.moveTo(plotL, pts.get(0).y);
                linePath.lineTo(plotR, pts.get(0).y);
                areaPath.set(linePath);
                areaPath.lineTo(plotR, plotB);
                areaPath.lineTo(plotL, plotB);
                areaPath.close();
            } else {
                BatteryFormatters.buildMonotonePath(linePath, pts);
                areaPath.set(linePath);
                areaPath.lineTo(pts.get(pts.size() - 1).x, plotB);
                areaPath.lineTo(pts.get(0).x, plotB);
                areaPath.close();
            }
            int col = linePaint.getColor();
            areaPaint.setShader(new LinearGradient(
                    0f, plotT, 0f, plotB,
                    BatteryFormatters.withAlpha(col, pal.dark ? 54 : 38), BatteryFormatters.withAlpha(col, 3),
                    Shader.TileMode.CLAMP));
            canvas.drawPath(areaPath, areaPaint);
            canvas.drawPath(linePath, glowPaint);
            canvas.drawPath(linePath, linePaint);
        }

        if (scrubIdx >= 0 && scrubIdx < n) {
            ChargeArchiveStore.Sample s = samples.get(scrubIdx);
            float sx = (n == 1 || spanMs <= 0L) ? plotR
                    : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
            canvas.drawLine(sx, plotT, sx, plotB, scrubLine);
            if (!Double.isNaN(s.temp)) {
                float sy = mapY(s.temp, plotT, plotH);
                canvas.drawCircle(sx, sy, d * 4.2f, scrubFill);
                canvas.drawCircle(sx, sy, d * 4.2f, scrubRing);
            }
        }

        float ty = h - d * 3f;
        long totalMs = spanMs;
        boolean clockAxis = !chargingCycle && totalMs >= 30L * 60_000L;
        int tickCount = (n >= 4 && totalMs >= 4000L) ? 5 : 2;
        for (int ti = 0; ti < tickCount; ti++) {
            float frac = ti / (float) Math.max(1, tickCount - 1);
            float tx = plotL + plotW * frac;
            if (ti == 0) timePaint.setTextAlign(Paint.Align.LEFT);
            else if (ti == tickCount - 1) timePaint.setTextAlign(Paint.Align.RIGHT);
            else timePaint.setTextAlign(Paint.Align.CENTER);
            String lbl;
            if (n < 2) {
                lbl = ti == 0 ? "0" : "实时";
            } else if (clockAxis) {
                lbl = BatteryFormatters.formatClockHm(startTs + Math.round(totalMs * frac));
            } else {
                lbl = ti == 0 ? "0" : BatteryFormatters.formatElapsedCompact(Math.round(totalMs * frac));
            }
            canvas.drawText(lbl, tx, ty, timePaint);
        }
    }

    private void scrubToX(float x) {
        int n = samples.size();
        if (n == 0) return;
        float span = Math.max(1f, lastPlotR - lastPlotL);
        float frac = Math.max(0f, Math.min(1f, (x - lastPlotL) / span));
        long startTs = samples.get(0).ts;
        long spanMs = Math.max(0L, samples.get(n - 1).ts - startTs);
        int idx = spanMs > 0L
                ? BatteryFormatters.findNearestByTime(samples, startTs + Math.round(frac * spanMs))
                : Math.min(n - 1, Math.round(frac * (n - 1)));
        if (idx != scrubIdx && scrubListener != null) scrubListener.onScrubChanged(idx);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (samples.isEmpty()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                scrubbing = false;
                scrubToX(downX);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = Math.abs(event.getX() - downX);
                float dy = Math.abs(event.getY() - downY);
                if (!scrubbing && (dx > touchSlop || dy > touchSlop)) {
                    if (dx >= dy) {
                        scrubbing = true;
                        ViewParent p = getParent();
                        if (p != null) p.requestDisallowInterceptTouchEvent(true);
                    } else {
                        if (scrubListener != null) scrubListener.onScrubChanged(-1);
                        return false;
                    }
                }
                scrubToX(event.getX());
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                scrubbing = false;
                if (scrubListener != null) scrubListener.onScrubChanged(-1);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }
}
