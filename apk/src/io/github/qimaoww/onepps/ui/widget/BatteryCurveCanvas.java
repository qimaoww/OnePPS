package io.github.qimaoww.onepps.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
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

/**
 * Multi-channel smooth monotone charging/discharging curve canvas with live shimmer,
 * optional overlay channels (SOC/Voltage/Temp), and synchronized touch scrubbing.
 */
public final class BatteryCurveCanvas extends View {

    public static final int MODE_POWER = 0;
    public static final int MODE_CURRENT = 1;
    public static final int MODE_DUAL = 2;
    public static final int MODE_VOLTAGE = 3;

    public interface OnScrubListener {
        void onScrubChanged(int index);
    }

    private final OnScrubListener scrubListener;
    private final float d;
    private final float touchSlop;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakTagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint secLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ovPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leftAxis = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rightAxis = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beaconHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beaconCore = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beaconRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrubLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrubFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrubRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ribbonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.RectF ribbonRect = new android.graphics.RectF();

    private final Path mainPath = new Path();
    private final Path areaPath = new Path();
    private final Path subPath = new Path();
    private final Path ovPath = new Path();

    private List<ChargeArchiveStore.Sample> viewSamples = new ArrayList<>();
    private int drawMode = MODE_POWER;
    private int scrubIdx = -1;
    private boolean usbMode = false;
    private boolean liveMode = true;
    private boolean chargingCycle = true;
    private boolean ovCap = false;
    private boolean ovVolt = false;
    private boolean ovTemp = false;
    private float streamPhase = 0f;

    private double pMin = 0, pMax = 55, pPeak = Double.NaN;
    private double cMin = 0, cMax = 6, cPeak = Double.NaN;
    private double vMin = 5, vMax = 12, vPeak = Double.NaN;
    private double ovVMin = 3.5, ovVMax = 4.6;
    private double ovTMin = 20, ovTMax = 50;

    private float downX, downY;
    private boolean scrubbing = false;
    private float lastPlotL, lastPlotR;

    public BatteryCurveCanvas(Context ctx, OnScrubListener listener) {
        super(ctx);
        this.scrubListener = listener;
        this.d = ctx.getResources().getDisplayMetrics().density;
        this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(Math.max(1f, d * 0.75f));
        gridPaint.setColor(Color.parseColor("#22FFFFFF"));
        gridPaint.setPathEffect(new DashPathEffect(new float[]{d * 2.5f, d * 3f}, 0));

        vGridPaint.setStyle(Paint.Style.STROKE);
        vGridPaint.setStrokeWidth(Math.max(1f, d * 0.75f));
        vGridPaint.setColor(Color.parseColor("#14FFFFFF"));
        vGridPaint.setPathEffect(new DashPathEffect(new float[]{d * 2.5f, d * 3f}, 0));

        zeroPaint.setStyle(Paint.Style.STROKE);
        zeroPaint.setStrokeWidth(Math.max(1f, d * 0.9f));
        zeroPaint.setColor(Color.parseColor("#55FFFFFF"));
        zeroPaint.setPathEffect(new DashPathEffect(new float[]{d * 3f, d * 3f}, 0));

        peakLinePaint.setStyle(Paint.Style.STROKE);
        peakLinePaint.setStrokeWidth(Math.max(1f, d * 0.85f));
        peakLinePaint.setPathEffect(new DashPathEffect(new float[]{d * 4f, d * 3f}, 0));

        peakTagPaint.setTextSize(d * 9.2f);
        peakTagPaint.setTypeface(Typeface.DEFAULT_BOLD);
        peakTagPaint.setTextAlign(Paint.Align.RIGHT);

        areaPaint.setStyle(Paint.Style.FILL);

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeJoin(Paint.Join.ROUND);
        glowPaint.setStrokeWidth(d * 6.0f);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setStrokeWidth(d * 2.3f);

        sheenPaint.setStyle(Paint.Style.STROKE);
        sheenPaint.setStrokeCap(Paint.Cap.ROUND);
        sheenPaint.setStrokeJoin(Paint.Join.ROUND);
        sheenPaint.setStrokeWidth(d * 2.7f);

        curGlowPaint.setStyle(Paint.Style.STROKE);
        curGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        curGlowPaint.setStrokeJoin(Paint.Join.ROUND);
        curGlowPaint.setStrokeWidth(d * 5.0f);

        curLinePaint.setStyle(Paint.Style.STROKE);
        curLinePaint.setStrokeCap(Paint.Cap.ROUND);
        curLinePaint.setStrokeJoin(Paint.Join.ROUND);
        curLinePaint.setStrokeWidth(d * 1.9f);

        secLinePaint.setStyle(Paint.Style.STROKE);
        secLinePaint.setStrokeWidth(d * 1.4f);
        secLinePaint.setColor(Color.parseColor("#99FFFFFF"));
        secLinePaint.setPathEffect(new DashPathEffect(new float[]{d * 3f, d * 3f}, 0));

        ovPaint.setStyle(Paint.Style.STROKE);
        ovPaint.setStrokeCap(Paint.Cap.ROUND);
        ovPaint.setStrokeJoin(Paint.Join.ROUND);
        ovPaint.setStrokeWidth(d * 1.5f);

        leftAxis.setTextSize(d * 9.5f);
        leftAxis.setColor(Color.parseColor("#D4E8FF"));
        leftAxis.setTextAlign(Paint.Align.RIGHT);

        rightAxis.setTextSize(d * 9.5f);
        rightAxis.setColor(Color.parseColor("#8CFFE0"));
        rightAxis.setTextAlign(Paint.Align.RIGHT);

        timePaint.setTextSize(d * 9.5f);
        timePaint.setColor(Color.parseColor("#CBE3FF"));

        beaconHalo.setStyle(Paint.Style.FILL);
        beaconCore.setStyle(Paint.Style.FILL);
        beaconCore.setColor(Color.WHITE);
        beaconRing.setStyle(Paint.Style.STROKE);
        beaconRing.setStrokeWidth(d * 1.8f);

        scrubLine.setStyle(Paint.Style.STROKE);
        scrubLine.setStrokeWidth(Math.max(1f, d));
        scrubLine.setColor(Color.parseColor("#88FFFFFF"));

        scrubFill.setStyle(Paint.Style.FILL);
        scrubFill.setColor(Color.parseColor("#13328B"));

        scrubRing.setStyle(Paint.Style.STROKE);
        scrubRing.setStrokeWidth(d * 2.1f);

        ribbonPaint.setStyle(Paint.Style.FILL);
    }

    public List<ChargeArchiveStore.Sample> getViewSamples() {
        return viewSamples;
    }

    public boolean isChargingCycle() {
        return chargingCycle;
    }

    public void setLiveMode(boolean live) { liveMode = live; }

    public void setStreamPhase(float p) {
        streamPhase = p;
        if (liveMode && !viewSamples.isEmpty()) invalidate();
    }

    public void setMode(int m) {
        drawMode = m;
        scrubIdx = -1;
        invalidate();
    }

    public void setOverlays(boolean cap, boolean volt, boolean temp) {
        ovCap = cap;
        ovVolt = volt;
        ovTemp = temp;
        invalidate();
    }

    public void setExternalScrub(int idx) {
        if (scrubIdx != idx) {
            scrubIdx = idx;
            invalidate();
        }
    }

    public void setData(List<ChargeArchiveStore.Sample> raw, int m, boolean chargingCycle) {
        drawMode = m;
        this.chargingCycle = chargingCycle;
        viewSamples = BatteryFormatters.downsample(raw, 360);
        if (scrubIdx >= viewSamples.size()) scrubIdx = -1;
        computeBounds();
        invalidate();
    }

    private void computeBounds() {
        usbMode = false;
        double pHi = -1; int pN = 0;
        double cLo = Double.POSITIVE_INFINITY, cHi = Double.NEGATIVE_INFINITY; int cN = 0;
        double cAbsMax = -1, cSignedPeak = Double.NaN;
        double vLo = Double.POSITIVE_INFINITY, vHi = Double.NEGATIVE_INFINITY; int vN = 0;
        double cellLo = Double.POSITIVE_INFINITY, cellHi = Double.NEGATIVE_INFINITY;
        double tLo = Double.POSITIVE_INFINITY, tHi = Double.NEGATIVE_INFINITY;

        if (chargingCycle) {
            for (ChargeArchiveStore.Sample s : viewSamples) {
                if (!Double.isNaN(s.usbV) && s.usbV > 3.5) {
                    usbMode = true;
                    break;
                }
            }
        }
        for (ChargeArchiveStore.Sample s : viewSamples) {
            if (!Double.isNaN(s.power)) { if (s.power > pHi) pHi = s.power; pN++; }
            if (!Double.isNaN(s.current)) {
                if (s.current < cLo) cLo = s.current;
                if (s.current > cHi) cHi = s.current;
                if (Math.abs(s.current) >= cAbsMax) { cAbsMax = Math.abs(s.current); cSignedPeak = s.current; }
                cN++;
            }
            double v = usbMode ? ((!Double.isNaN(s.usbV) && s.usbV > 3.5) ? s.usbV : s.vbat) : s.vbat;
            if (!Double.isNaN(v)) { if (v < vLo) vLo = v; if (v > vHi) vHi = v; vN++; }
            if (usbMode && !Double.isNaN(s.vbat)) {
                if (s.vbat < vLo) vLo = s.vbat;
                if (s.vbat > vHi) vHi = s.vbat;
            }
            double cv = (!Double.isNaN(s.cellV) && s.cellV > 2.0) ? s.cellV : s.vbat;
            if (!Double.isNaN(cv)) { if (cv < cellLo) cellLo = cv; if (cv > cellHi) cellHi = cv; }
            if (!Double.isNaN(s.temp)) { if (s.temp < tLo) tLo = s.temp; if (s.temp > tHi) tHi = s.temp; }
        }
        pPeak = pN > 0 ? pHi : Double.NaN;
        pMin = 0;
        pMax = pN > 0 ? Math.max(5.0, pHi * 1.18) : 55.0;

        cPeak = cN > 0 ? (cHi > 0 ? cHi : cSignedPeak) : Double.NaN;
        if (cN == 0) { cMin = 0; cMax = 5; }
        else if (cLo >= 0) { cMin = 0; cMax = Math.max(1.0, cHi * 1.18); }
        else if (cHi <= 0) { cMin = Math.min(-1.0, cLo * 1.18); cMax = 0; }
        else { double sp = Math.max(0.5, cHi - cLo); cMin = cLo - sp * 0.16; cMax = cHi + sp * 0.16; }

        vPeak = vN > 0 ? vHi : Double.NaN;
        if (vN == 0) { vMin = 5; vMax = 12; }
        else { double sp = Math.max(0.6, vHi - vLo); vMin = Math.max(0.0, vLo - sp * 0.18); vMax = vHi + sp * 0.18; }

        if (cellLo <= cellHi) {
            double sp = Math.max(0.4, cellHi - cellLo);
            ovVMin = Math.max(0.0, cellLo - sp * 0.15);
            ovVMax = cellHi + sp * 0.15;
        } else { ovVMin = 3.5; ovVMax = 4.6; }

        if (tLo <= tHi) {
            ovTMin = Math.floor((tLo - 2.0) / 5.0) * 5.0;
            ovTMax = Math.ceil((tHi + 2.0) / 5.0) * 5.0;
            if (ovTMax - ovTMin < 10.0) ovTMax = ovTMin + 10.0;
        } else { ovTMin = 20; ovTMax = 50; }
    }

    private float mapY(double v, double lo, double hi, float top, float height) {
        double frac = Math.max(0.0, Math.min(1.0, (v - lo) / Math.max(1e-6, hi - lo)));
        return (float) (top + height - frac * height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        boolean dual = (drawMode == MODE_DUAL);
        float plotL = d * 38f;
        float plotR = dual ? (w - d * 38f) : (w - d * 8f);
        float plotT = d * 10f;
        boolean hasScreenRibbon = hasKnownScreenData();
        float plotB = h - d * (hasScreenRibbon ? 23f : 18f);
        float plotW = Math.max(d * 30f, plotR - plotL);
        float plotH = Math.max(d * 24f, plotB - plotT);
        lastPlotL = plotL;
        lastPlotR = plotR;

        int rows = 4;
        for (int i = 0; i <= rows; i++) {
            float y = plotT + (plotH * i) / rows;
            canvas.drawLine(plotL, y, plotR, y, gridPaint);
        }
        for (int i = 1; i <= 3; i++) {
            float x = plotL + (plotW * i) / 4f;
            canvas.drawLine(x, plotT, x, plotB, vGridPaint);
        }

        int n = viewSamples.size();
        if (n == 0) return;
        long startTs = viewSamples.get(0).ts;
        long spanMs = Math.max(0L, viewSamples.get(n - 1).ts - startTs);

        if (ovCap) {
            List<Pt> pts = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ChargeArchiveStore.Sample s = viewSamples.get(i);
                if (s.soc >= 0) {
                    float x = (n == 1 || spanMs <= 0L) ? plotR
                            : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
                    pts.add(new Pt(x, mapY(s.soc, 0.0, 100.0, plotT, plotH)));
                }
            }
            drawOverlay(canvas, pts, Color.parseColor("#F9A8D4"));
        }
        if (ovVolt && drawMode != MODE_VOLTAGE) {
            List<Pt> pts = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ChargeArchiveStore.Sample s = viewSamples.get(i);
                double cv = (!Double.isNaN(s.cellV) && s.cellV > 2.0) ? s.cellV : s.vbat;
                if (!Double.isNaN(cv)) {
                    float x = (n == 1 || spanMs <= 0L) ? plotR
                            : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
                    pts.add(new Pt(x, mapY(cv, ovVMin, ovVMax, plotT, plotH)));
                }
            }
            drawOverlay(canvas, pts, Color.parseColor("#D8B4FE"));
        }
        if (ovTemp) {
            List<Pt> pts = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ChargeArchiveStore.Sample s = viewSamples.get(i);
                if (!Double.isNaN(s.temp)) {
                    float x = (n == 1 || spanMs <= 0L) ? plotR
                            : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
                    pts.add(new Pt(x, mapY(s.temp, ovTMin, ovTMax, plotT, plotH)));
                }
            }
            drawOverlay(canvas, pts, Color.parseColor("#FFD27D"));
        }

        int pCol = Color.parseColor("#78F0FF");
        int cCol = Color.parseColor("#7CFFB8");
        int vCol = Color.parseColor("#FFD479");

        if (dual) {
            List<Pt> pPts = new ArrayList<>();
            List<Pt> cPts = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ChargeArchiveStore.Sample s = viewSamples.get(i);
                float x = (n == 1 || spanMs <= 0L) ? plotR
                        : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
                if (!Double.isNaN(s.power)) pPts.add(new Pt(x, mapY(s.power, pMin, pMax, plotT, plotH)));
                if (!Double.isNaN(s.current)) cPts.add(new Pt(x, mapY(s.current, cMin, cMax, plotT, plotH)));
            }
            drawPeakLine(canvas, pPeak, pMin, pMax, "峰 " + BatteryFormatters.fmtWCompact(pPeak), pCol, plotL, plotR, plotT, plotH);
            drawLuminousStream(canvas, pPts, pCol, plotL, plotR, plotT, plotB);
            if (!cPts.isEmpty()) {
                curLinePaint.setColor(cCol);
                curGlowPaint.setColor(BatteryFormatters.withAlpha(cCol, 60));
                if (cPts.size() == 1) {
                    subPath.reset(); subPath.moveTo(plotL, cPts.get(0).y); subPath.lineTo(plotR, cPts.get(0).y);
                } else {
                    BatteryFormatters.buildMonotonePath(subPath, cPts);
                }
                canvas.drawPath(subPath, curGlowPaint);
                canvas.drawPath(subPath, curLinePaint);
                if (liveMode && scrubIdx < 0) {
                    Pt tip = cPts.get(cPts.size() - 1);
                    drawLiveBeacon(canvas, tip.x, tip.y, cCol, 0.72f);
                }
            }

            int pd = pMax >= 10 ? 0 : 1;
            leftAxis.setColor(Color.parseColor("#D4E8FF"));
            for (int i = 0; i <= rows; i++) {
                float y = plotT + (plotH * i) / rows;
                double pv = pMax * (rows - i) / (double) rows;
                canvas.drawText(String.format(Locale.US, "%." + pd + "fW", pv), plotL - d * 5f, y + d * 3f, leftAxis);
            }
            rightAxis.setColor(cCol);
            canvas.drawText(String.format(Locale.US, "%.1fA", cMax), w - d * 1f, plotT + d * 3f, rightAxis);
            canvas.drawText(String.format(Locale.US, "%.1fA", (cMax + cMin) * 0.5), w - d * 1f, plotT + plotH * 0.5f + d * 3f, rightAxis);
            canvas.drawText(String.format(Locale.US, "%.1fA", cMin), w - d * 1f, plotB + d * 3f, rightAxis);

            if (scrubIdx >= 0 && scrubIdx < n) {
                ChargeArchiveStore.Sample s = viewSamples.get(scrubIdx);
                float sx = (n == 1 || spanMs <= 0L) ? plotR
                        : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
                canvas.drawLine(sx, plotT, sx, plotB, scrubLine);
                if (!Double.isNaN(s.power)) drawScrubDot(canvas, sx, mapY(s.power, pMin, pMax, plotT, plotH), pCol);
                if (!Double.isNaN(s.current)) drawScrubDot(canvas, sx, mapY(s.current, cMin, cMax, plotT, plotH), cCol);
            }
        } else {
            int col = drawMode == MODE_POWER ? pCol : (drawMode == MODE_CURRENT ? cCol : vCol);
            double lo = drawMode == MODE_POWER ? pMin : (drawMode == MODE_CURRENT ? cMin : vMin);
            double hi = drawMode == MODE_POWER ? pMax : (drawMode == MODE_CURRENT ? cMax : vMax);
            double pk = drawMode == MODE_POWER ? pPeak : (drawMode == MODE_CURRENT ? cPeak : vPeak);
            String pkTag = drawMode == MODE_POWER ? ("峰 " + BatteryFormatters.fmtWCompact(pk))
                    : (drawMode == MODE_CURRENT ? ("峰 " + BatteryFormatters.fmtACompact(pk))
                    : ("峰 " + String.format(Locale.US, "%.2fV", pk)));

            if (drawMode == MODE_CURRENT && lo < -0.05 && hi > 0.05) {
                float zy = mapY(0.0, lo, hi, plotT, plotH);
                canvas.drawLine(plotL, zy, plotR, zy, zeroPaint);
            }

            List<Pt> pts = new ArrayList<>();
            List<Pt> sec = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ChargeArchiveStore.Sample s = viewSamples.get(i);
                float x = (n == 1 || spanMs <= 0L) ? plotR
                        : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
                double v = drawMode == MODE_POWER ? s.power
                        : (drawMode == MODE_CURRENT ? s.current
                        : (usbMode ? ((!Double.isNaN(s.usbV) && s.usbV > 3.5) ? s.usbV : s.vbat) : s.vbat));
                if (!Double.isNaN(v)) pts.add(new Pt(x, mapY(v, lo, hi, plotT, plotH)));
                if (drawMode == MODE_VOLTAGE && usbMode && !Double.isNaN(s.vbat)) {
                    sec.add(new Pt(x, mapY(s.vbat, lo, hi, plotT, plotH)));
                }
            }
            if (pts.size() >= 2) {
                drawPeakLine(canvas, pk, lo, hi, pkTag, col, plotL, plotR, plotT, plotH);
            }
            drawLuminousStream(canvas, pts, col, plotL, plotR, plotT, plotB);
            if (sec.size() >= 2) {
                BatteryFormatters.buildMonotonePath(subPath, sec);
                canvas.drawPath(subPath, secLinePaint);
            }

            leftAxis.setColor(Color.parseColor("#D4E8FF"));
            int td = drawMode == MODE_POWER ? (hi >= 10 ? 0 : 1) : 1;
            int ch = drawMode == MODE_POWER ? TelemetryScopeView.CH_POWER
                    : (drawMode == MODE_CURRENT ? TelemetryScopeView.CH_CURRENT : TelemetryScopeView.CH_VOLTAGE);
            boolean signed = (drawMode == MODE_CURRENT);
            for (int i = 0; i <= rows; i++) {
                float y = plotT + (plotH * i) / rows;
                double val = hi - ((hi - lo) * i) / rows;
                canvas.drawText(TelemetryScopeView.fmtVal(val, ch, signed, td), plotL - d * 5f, y + d * 3f, leftAxis);
            }

            if (scrubIdx >= 0 && scrubIdx < n) {
                ChargeArchiveStore.Sample s = viewSamples.get(scrubIdx);
                double v = drawMode == MODE_POWER ? s.power
                        : (drawMode == MODE_CURRENT ? s.current
                        : (usbMode ? ((!Double.isNaN(s.usbV) && s.usbV > 3.5) ? s.usbV : s.vbat) : s.vbat));
                float sx = (n == 1 || spanMs <= 0L) ? plotR
                        : BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW);
                canvas.drawLine(sx, plotT, sx, plotB, scrubLine);
                if (!Double.isNaN(v)) drawScrubDot(canvas, sx, mapY(v, lo, hi, plotT, plotH), col);
            }
        }

        if (hasScreenRibbon) {
            drawScreenOnRibbon(canvas, plotL, plotR, plotB + d * 4.5f, d * 3.5f, startTs, spanMs);
        }

        float ty = h - d * 2.5f;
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

    private boolean hasKnownScreenData() {
        for (int i = 0; i < viewSamples.size(); i++) {
            if (viewSamples.get(i).screenOn >= 0) return true;
        }
        return false;
    }

    private void drawScreenOnRibbon(Canvas canvas, float plotL, float plotR, float top, float height,
                                    long startTs, long spanMs) {
        int n = viewSamples.size();
        if (n < 2 || spanMs <= 0L) return;
        float r = height * 0.5f;
        ribbonPaint.setColor(Color.parseColor("#26FFFFFF"));
        ribbonRect.set(plotL, top, plotR, top + height);
        canvas.drawRoundRect(ribbonRect, r, r, ribbonPaint);

        float plotW = Math.max(1f, plotR - plotL);
        ribbonPaint.setColor(Color.parseColor("#D878F0FF"));
        long segStartTs = -1L;
        for (int i = 0; i < n; i++) {
            ChargeArchiveStore.Sample s = viewSamples.get(i);
            boolean on = s.screenOn == 1;
            if (on && segStartTs < 0L) {
                segStartTs = s.ts;
            } else if (!on && segStartTs >= 0L) {
                float x1 = BatteryFormatters.mapTimeX(segStartTs, startTs, spanMs, plotL, plotW);
                float x2 = Math.max(x1 + height, BatteryFormatters.mapTimeX(s.ts, startTs, spanMs, plotL, plotW));
                ribbonRect.set(x1, top, Math.min(plotR, x2), top + height);
                canvas.drawRoundRect(ribbonRect, r, r, ribbonPaint);
                segStartTs = -1L;
            }
        }
        if (segStartTs >= 0L) {
            float x1 = BatteryFormatters.mapTimeX(segStartTs, startTs, spanMs, plotL, plotW);
            float x2 = Math.max(x1 + height, plotR);
            ribbonRect.set(x1, top, Math.min(plotR, x2), top + height);
            canvas.drawRoundRect(ribbonRect, r, r, ribbonPaint);
        }
    }

    private void drawPeakLine(Canvas canvas, double peakVal, double lo, double hi, String tag,
                              int col, float plotL, float plotR, float plotT, float plotH) {
        if (Double.isNaN(peakVal)) return;
        float py = mapY(peakVal, lo, hi, plotT, plotH);
        peakLinePaint.setColor(BatteryFormatters.withAlpha(col, 92));
        canvas.drawLine(plotL, py, plotR, py, peakLinePaint);
        peakTagPaint.setColor(BatteryFormatters.withAlpha(col, 230));
        float labelY = (py - d * 4f < plotT + d * 8f) ? (py + d * 11f) : (py - d * 4f);
        canvas.drawText(tag, plotR - d * 2f, labelY, peakTagPaint);
    }

    private void drawLuminousStream(Canvas canvas, List<Pt> pts, int col,
                                    float plotL, float plotR, float plotT, float plotB) {
        if (pts.isEmpty()) return;
        if (pts.size() == 1) {
            mainPath.reset();
            mainPath.moveTo(plotL, pts.get(0).y);
            mainPath.lineTo(plotR, pts.get(0).y);
            areaPath.set(mainPath);
            areaPath.lineTo(plotR, plotB);
            areaPath.lineTo(plotL, plotB);
            areaPath.close();
        } else {
            BatteryFormatters.buildMonotonePath(mainPath, pts);
            areaPath.set(mainPath);
            areaPath.lineTo(pts.get(pts.size() - 1).x, plotB);
            areaPath.lineTo(pts.get(0).x, plotB);
            areaPath.close();
        }
        areaPaint.setShader(new LinearGradient(
                0f, plotT, 0f, plotB,
                BatteryFormatters.withAlpha(col, 86), BatteryFormatters.withAlpha(col, 4),
                Shader.TileMode.CLAMP));
        canvas.drawPath(areaPath, areaPaint);

        glowPaint.setColor(BatteryFormatters.withAlpha(col, 76));
        linePaint.setColor(col);
        canvas.drawPath(mainPath, glowPaint);
        canvas.drawPath(mainPath, linePaint);

        if (liveMode && pts.size() >= 2 && scrubIdx < 0) {
            float span = Math.max(1f, plotR - plotL);
            float bandW = span * 0.24f;
            float cx = plotL - bandW + (span + bandW * 2f) * streamPhase;
            sheenPaint.setShader(new LinearGradient(
                    cx - bandW, 0f, cx + bandW, 0f,
                    new int[]{0x00FFFFFF, 0xCCFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawPath(mainPath, sheenPaint);
        }

        if (liveMode && scrubIdx < 0) {
            Pt tip = pts.get(pts.size() - 1);
            drawLiveBeacon(canvas, tip.x, tip.y, col, 1.0f);
        }
    }

    private void drawLiveBeacon(Canvas canvas, float x, float y, int col, float scale) {
        float wave = (streamPhase * 2f) % 1f;
        float haloR = (d * 4.5f + d * 7.5f * wave) * scale;
        int haloA = Math.round((1f - wave) * 115f);
        beaconHalo.setColor(BatteryFormatters.withAlpha(col, Math.max(0, haloA)));
        canvas.drawCircle(x, y, haloR, beaconHalo);

        float dotR = d * 3.4f * scale;
        beaconRing.setColor(col);
        canvas.drawCircle(x, y, dotR, beaconCore);
        canvas.drawCircle(x, y, dotR, beaconRing);
    }

    private void drawOverlay(Canvas canvas, List<Pt> pts, int color) {
        if (pts.size() < 2) return;
        ovPaint.setColor(BatteryFormatters.withAlpha(color, 195));
        BatteryFormatters.buildMonotonePath(ovPath, pts);
        canvas.drawPath(ovPath, ovPaint);
    }

    private void drawScrubDot(Canvas canvas, float x, float y, int color) {
        scrubRing.setColor(color);
        canvas.drawCircle(x, y, d * 4.2f, scrubFill);
        canvas.drawCircle(x, y, d * 4.2f, scrubRing);
    }

    private void scrubToX(float x) {
        int n = viewSamples.size();
        if (n == 0) return;
        float span = Math.max(1f, lastPlotR - lastPlotL);
        float frac = Math.max(0f, Math.min(1f, (x - lastPlotL) / span));
        long startTs = viewSamples.get(0).ts;
        long spanMs = Math.max(0L, viewSamples.get(n - 1).ts - startTs);
        int idx = spanMs > 0L
                ? BatteryFormatters.findNearestByTime(viewSamples, startTs + Math.round(frac * spanMs))
                : Math.min(n - 1, Math.round(frac * (n - 1)));
        if (idx != scrubIdx && scrubListener != null) scrubListener.onScrubChanged(idx);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (viewSamples.isEmpty()) return false;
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
