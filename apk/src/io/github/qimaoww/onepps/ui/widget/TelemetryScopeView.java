package io.github.qimaoww.onepps.ui.widget;

import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.theme.MotionFx;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class TelemetryScopeView extends LinearLayout {
    public static final int CH_CURRENT = 0;
    public static final int CH_POWER = 1;
    public static final int CH_VOLTAGE = 2;

    private final ChargeArchiveStore store;
    private final float density;
    private final MotionFx.SlidingSegmentTray tabTray;
    private final TextView[] tabBtns = new TextView[3];
    private final TextView statsText;
    private final TextView detailBtn;
    private final ScopeCanvas canvasView;
    private Runnable onOpenDetail;

    int channel = CH_CURRENT;
    int scrubIdx = -1;
    private List<ChargeArchiveStore.Sample> cachedSamples = new ArrayList<>();

    public TelemetryScopeView(Context ctx, ChargeArchiveStore store, int initialChannel, Runnable onOpenDetail) {
        super(ctx);
        this.store = store;
        this.channel = initialChannel;
        this.onOpenDetail = onOpenDetail;
        this.density = ctx.getResources().getDisplayMetrics().density;

        setOrientation(VERTICAL);
        setPadding(0, dp(2), 0, 0);

        // Hairline divider separating metrics from live data stream directly on blue gradient (ZERO nested box!)
        View topDiv = new View(ctx);
        topDiv.setBackgroundColor(Color.parseColor("#2EFFFFFF"));
        LayoutParams tdLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        tdLp.bottomMargin = dp(9);
        addView(topDiv, tdLp);

        // Top HUD row: [电流|功率|电压]  <--->  [峰 / 均  详情›]
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams barLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.bottomMargin = dp(6);
        addView(bar, barLp);

        tabTray = new MotionFx.SlidingSegmentTray(ctx, 7f, false);

        String[] labels = {"电流", "功率", "电压"};
        for (int i = 0; i < 3; i++) {
            final int ch = i;
            TextView t = new TextView(ctx);
            t.setText(labels[i]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(6f), 0, dp(6f), 0);
            t.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                setChannel(ch);
            });
            MotionFx.attachPressFeedback(t, 0.94f);
            LayoutParams tLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(23));
            if (i > 0) tLp.leftMargin = dp(1);
            tabTray.addView(t, tLp);
            tabBtns[i] = t;
        }
        bar.addView(tabTray, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        statsText = new TextView(ctx);
        statsText.setText("—");
        statsText.setTextColor(Color.parseColor("#DCEAFF"));
        statsText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f);
        statsText.setTypeface(Typeface.DEFAULT_BOLD);
        statsText.setFontFeatureSettings("tnum");
        statsText.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        statsText.setSingleLine(true);
        statsText.setEllipsize(TextUtils.TruncateAt.END);
        statsText.setOnClickListener(v -> triggerOpenDetail());
        LayoutParams stLp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stLp.leftMargin = dp(4);
        bar.addView(statsText, stLp);

        detailBtn = new TextView(ctx);
        detailBtn.setText("电池详情›");
        detailBtn.setTextColor(Color.parseColor("#A4FFDA"));
        detailBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        detailBtn.setTypeface(Typeface.DEFAULT_BOLD);
        detailBtn.setGravity(Gravity.CENTER);
        detailBtn.setPadding(dp(4), dp(2), dp(1), dp(2));
        detailBtn.setSingleLine(true);
        detailBtn.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            triggerOpenDetail();
        });
        MotionFx.attachPressFeedback(detailBtn, 0.93f);
        LayoutParams dlLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(24));
        dlLp.leftMargin = dp(2);
        bar.addView(detailBtn, dlLp);

        canvasView = new ScopeCanvas(ctx, this);
        addView(canvasView, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(100)));

        refreshFromStore();
    }

    void triggerOpenDetail() {
        if (onOpenDetail != null) onOpenDetail.run();
    }

    public int getChannel() {
        return channel;
    }

    public void setChannel(int ch) {
        if (ch < CH_CURRENT || ch > CH_VOLTAGE || ch == channel) return;
        channel = ch;
        scrubIdx = -1;
        renderAll();
        if (MotionFx.animatorsEnabled()) {
            canvasView.animate().cancel();
            canvasView.setAlpha(0.35f);
            canvasView.animate().alpha(1f).setDuration(190L).setInterpolator(MotionFx.EASE_OUT).start();
        }
    }

    public void refreshFromStore() {
        cachedSamples = store.getLiveSamples();
        if (scrubIdx >= cachedSamples.size()) scrubIdx = -1;
        renderAll();
    }

    public void setAnimating(boolean active) {
        if (canvasView != null) {
            canvasView.setAnimating(active);
        }
    }

    private void renderAll() {
        tabTray.select(channel, Color.parseColor("#26FFFFFF"), true);
        for (int i = 0; i < 3; i++) {
            boolean active = (i == channel);
            tabBtns[i].setSelected(active);
            tabBtns[i].setBackground(null);
            MotionFx.animateTextColor(tabBtns[i], active ? Color.WHITE : Color.parseColor("#B8D3FF"), 180L);
        }
        canvasView.updateData(cachedSamples, channel, scrubIdx);
        updateStatsLabel();
    }

    void updateStatsLabel() {
        List<SeriesPt> primary = canvasView.primaryPts;
        if (primary.isEmpty()) {
            statsText.setText("—");
            return;
        }
        if (scrubIdx >= 0 && scrubIdx < primary.size()) {
            SeriesPt p = primary.get(scrubIdx);
            ChargeArchiveStore.Sample s = p.sample;
            StringBuilder sb = new StringBuilder();
            sb.append(fmtVal(p.val, channel, channel == CH_CURRENT, -1));
            if (channel == CH_CURRENT && !Double.isNaN(s.power)) {
                sb.append(" · ").append(fmtVal(s.power, CH_POWER, false, 1));
            } else if (channel == CH_POWER && !Double.isNaN(s.current)) {
                sb.append(" · ").append(fmtVal(s.current, CH_CURRENT, true, 2));
            } else if (channel == CH_VOLTAGE && canvasView.usbMode && !Double.isNaN(s.vbat)) {
                sb.append(" · ").append(String.format(Locale.US, "%.2fV", s.vbat));
            }
            sb.append(" · ").append(formatTime(p.ts, false));
            statsText.setText(sb.toString());
            return;
        }
        if (primary.size() == 1) {
            statsText.setText(fmtVal(primary.get(0).val, channel, channel == CH_CURRENT, -1));
            return;
        }
        double peak = canvasView.statPeak;
        double avg = canvasView.statAvg;
        boolean signed = (channel == CH_CURRENT);
        int d = channel == CH_POWER ? (Math.abs(peak) >= 10.0 ? 1 : 2) : (channel == CH_CURRENT ? 1 : 2);
        statsText.setText("峰" + fmtVal(peak, channel, signed, d) + " 均" + fmtVal(avg, channel, signed, d));
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    public static String fmtVal(double v, int ch, boolean signed, int fixedDigits) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "—";
        if (ch == CH_CURRENT) {
            int d = fixedDigits >= 0 ? fixedDigits : 2;
            String prefix = (signed && v > 0.004) ? "+" : "";
            return prefix + String.format(Locale.US, "%." + d + "fA", v);
        }
        if (ch == CH_POWER) {
            int d = fixedDigits >= 0 ? fixedDigits : (Math.abs(v) >= 10.0 ? 1 : 2);
            return String.format(Locale.US, "%." + d + "fW", v);
        }
        int d = fixedDigits >= 0 ? fixedDigits : 2;
        return String.format(Locale.US, "%." + d + "fV", v);
    }

    public static String formatTime(long ts, boolean withSeconds) {
        SimpleDateFormat sdf = new SimpleDateFormat(withSeconds ? "HH:mm:ss" : "HH:mm", Locale.US);
        return sdf.format(new Date(ts));
    }

    private static final class SeriesPt {
        final int idx;
        final long ts;
        final double val;
        final ChargeArchiveStore.Sample sample;
        float x;
        float y;

        SeriesPt(int idx, long ts, double val, ChargeArchiveStore.Sample sample) {
            this.idx = idx;
            this.ts = ts;
            this.val = val;
            this.sample = sample;
        }
    }

    private static final class ScopeCanvas extends View {
        private final TelemetryScopeView owner;
        private final float density;
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint vGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint zeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint peakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint secPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator flowAnim;
        private float streamPhase = 0f;
        private boolean animating = false;
        private final Paint scrubLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrubFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrubRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint legendPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Path linePath = new Path();
        private final Path areaPath = new Path();
        private final Path secPath = new Path();

        private final float touchSlop;
        private float downX;
        private float downY;
        private boolean moved = false;
        private boolean scrubbing = false;

        final List<SeriesPt> primaryPts = new ArrayList<>();
        final List<SeriesPt> secondaryPts = new ArrayList<>();
        boolean usbMode = false;
        double boundMin = 0;
        double boundMax = 5;
        double statPeak = 0;
        double statAvg = 0;
        int totalCount = 0;
        int traceColor = Color.parseColor("#6BFFDC");
        int traceEndColor = Color.parseColor("#3CE4FF");

        ScopeCanvas(Context ctx, TelemetryScopeView owner) {
            super(ctx);
            this.owner = owner;
            this.density = owner.density;
            touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(Math.max(1f, density * 0.8f));
            gridPaint.setColor(Color.parseColor("#229BD2FF"));
            gridPaint.setPathEffect(new DashPathEffect(new float[]{density * 2f, density * 3f}, 0));

            vGridPaint.setStyle(Paint.Style.STROKE);
            vGridPaint.setStrokeWidth(Math.max(1f, density * 0.8f));
            vGridPaint.setColor(Color.parseColor("#169BD2FF"));
            vGridPaint.setPathEffect(new DashPathEffect(new float[]{density * 2f, density * 3f}, 0));

            zeroPaint.setStyle(Paint.Style.STROKE);
            zeroPaint.setStrokeWidth(Math.max(1f, density * 0.9f));
            zeroPaint.setColor(Color.parseColor("#52FFFFFF"));
            zeroPaint.setPathEffect(new DashPathEffect(new float[]{density * 3f, density * 3f}, 0));

            peakPaint.setStyle(Paint.Style.STROKE);
            peakPaint.setStrokeWidth(Math.max(1f, density * 0.9f));
            peakPaint.setPathEffect(new DashPathEffect(new float[]{density * 3f, density * 3f}, 0));

            areaPaint.setStyle(Paint.Style.FILL);

            secPaint.setStyle(Paint.Style.STROKE);
            secPaint.setStrokeWidth(density * 1.3f);
            secPaint.setColor(Color.parseColor("#788CE4FF"));
            secPaint.setPathEffect(new DashPathEffect(new float[]{density * 3f, density * 3f}, 0));

            glowPaint.setStyle(Paint.Style.STROKE);
            glowPaint.setStrokeCap(Paint.Cap.ROUND);
            glowPaint.setStrokeJoin(Paint.Join.ROUND);
            glowPaint.setStrokeWidth(density * 6.0f);

            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            linePaint.setStrokeJoin(Paint.Join.ROUND);
            linePaint.setStrokeWidth(density * 2.2f);

            sheenPaint.setStyle(Paint.Style.STROKE);
            sheenPaint.setStrokeCap(Paint.Cap.ROUND);
            sheenPaint.setStrokeJoin(Paint.Join.ROUND);
            sheenPaint.setStrokeWidth(density * 2.6f);

            dotPaint.setStyle(Paint.Style.FILL);
            dotRingPaint.setStyle(Paint.Style.STROKE);
            dotRingPaint.setStrokeWidth(density * 1.6f);
            haloPaint.setStyle(Paint.Style.FILL);

            scrubLinePaint.setStyle(Paint.Style.STROKE);
            scrubLinePaint.setStrokeWidth(Math.max(1f, density));
            scrubLinePaint.setColor(Color.parseColor("#66FFFFFF"));

            scrubFillPaint.setStyle(Paint.Style.FILL);
            scrubFillPaint.setColor(Color.parseColor("#0A183B"));

            scrubRingPaint.setStyle(Paint.Style.STROKE);
            scrubRingPaint.setStrokeWidth(density * 2.0f);

            axisPaint.setTextSize(density * 9.5f);
            axisPaint.setTypeface(Typeface.DEFAULT);
            axisPaint.setColor(Color.parseColor("#A8B7D4FF"));
            axisPaint.setTextAlign(Paint.Align.RIGHT);

            timePaint.setTextSize(density * 9.5f);
            timePaint.setTypeface(Typeface.DEFAULT);
            timePaint.setColor(Color.parseColor("#8FB7D4FF"));

            legendPaint.setTextSize(density * 9.5f);
            legendPaint.setTypeface(Typeface.DEFAULT_BOLD);
            legendPaint.setColor(Color.parseColor("#CCFFD479"));
        }

        void updateData(List<ChargeArchiveStore.Sample> samples, int ch, int activeScrub) {
            primaryPts.clear();
            secondaryPts.clear();
            // Downsample gracefully to <=160 visual points for silky smooth mini-scope drawing
            List<ChargeArchiveStore.Sample> viewSamples = downsample(samples, 160);
            totalCount = viewSamples.size();
            usbMode = false;
            if (ch == CH_VOLTAGE) {
                for (ChargeArchiveStore.Sample s : viewSamples) {
                    if (!Double.isNaN(s.usbV) && s.usbV > 3.5) {
                        usbMode = true;
                        break;
                    }
                }
            }
            for (int i = 0; i < viewSamples.size(); i++) {
                ChargeArchiveStore.Sample s = viewSamples.get(i);
                double v;
                if (ch == CH_CURRENT) v = s.current;
                else if (ch == CH_POWER) v = s.power;
                else v = usbMode ? ((!Double.isNaN(s.usbV) && s.usbV > 3.5) ? s.usbV : s.vbat) : s.vbat;
                if (!Double.isNaN(v)) {
                    primaryPts.add(new SeriesPt(i, s.ts, v, s));
                }
                if (usbMode && !Double.isNaN(s.vbat)) {
                    secondaryPts.add(new SeriesPt(i, s.ts, s.vbat, s));
                }
            }

            if (primaryPts.isEmpty()) {
                boundMin = ch == CH_VOLTAGE ? 5 : 0;
                boundMax = ch == CH_POWER ? 55 : (ch == CH_VOLTAGE ? 12 : 5);
                statPeak = 0;
                statAvg = 0;
                updatePalette(ch, 0);
                invalidate();
                return;
            }

            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            double pMax = Double.NEGATIVE_INFINITY;
            double sum = 0;
            double peakMag = 0;
            double peakSigned = 0;
            for (SeriesPt p : primaryPts) {
                if (p.val > pMax) pMax = p.val;
                if (p.val < min) min = p.val;
                if (p.val > max) max = p.val;
                if (Math.abs(p.val) >= peakMag) {
                    peakMag = Math.abs(p.val);
                    peakSigned = p.val;
                }
                sum += p.val;
            }
            for (SeriesPt p : secondaryPts) {
                if (p.val < min) min = p.val;
                if (p.val > max) max = p.val;
            }
            statPeak = pMax > 0 ? pMax : peakSigned;
            statAvg = sum / primaryPts.size();

            if (ch == CH_POWER) {
                boundMin = 0;
                boundMax = Math.max(5.0, max * 1.15);
            } else if (ch == CH_CURRENT) {
                if (min >= 0) {
                    boundMin = 0;
                    boundMax = Math.max(1.0, max * 1.15);
                } else if (max <= 0) {
                    boundMin = Math.min(-1.0, min * 1.15);
                    boundMax = 0;
                } else {
                    double sp = Math.max(0.5, max - min);
                    boundMin = min - sp * 0.14;
                    boundMax = max + sp * 0.14;
                }
            } else {
                double sp = Math.max(0.6, max - min);
                double pad = sp * 0.18;
                boundMin = Math.max(0.0, min - pad);
                boundMax = max + pad;
            }
            updatePalette(ch, primaryPts.get(primaryPts.size() - 1).val);
            invalidate();
        }

        private static List<ChargeArchiveStore.Sample> downsample(List<ChargeArchiveStore.Sample> src, int maxN) {
            if (src.size() <= maxN) return src;
            List<ChargeArchiveStore.Sample> out = new ArrayList<>(maxN);
            double step = (double) (src.size() - 1) / (maxN - 1);
            for (int i = 0; i < maxN; i++) {
                int idx = Math.min(src.size() - 1, (int) Math.round(i * step));
                out.add(src.get(idx));
            }
            return out;
        }

        private void updatePalette(int ch, double latest) {
            if (ch == CH_POWER) {
                traceColor = Color.parseColor("#52E8FF");
                traceEndColor = Color.parseColor("#245CF3");
            } else if (ch == CH_VOLTAGE) {
                traceColor = Color.parseColor("#FFD479");
                traceEndColor = Color.parseColor("#FF9F43");
            } else if (latest < -0.02) {
                traceColor = Color.parseColor("#82C0FF");
                traceEndColor = Color.parseColor("#4D90FE");
            } else {
                traceColor = Color.parseColor("#6BFFDC");
                traceEndColor = Color.parseColor("#3CE4FF");
            }
            linePaint.setColor(traceColor);
            glowPaint.setColor(withAlpha(traceColor, 76));
            peakPaint.setColor(withAlpha(traceColor, 96));
            dotPaint.setColor(traceColor);
            haloPaint.setColor(withAlpha(traceColor, 72));
            scrubRingPaint.setColor(traceColor);
        }

        private int withAlpha(int color, int alpha) {
            return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
        }

        private float mapY(double val, float top, float height) {
            double span = Math.max(1e-6, boundMax - boundMin);
            double frac = Math.max(0.0, Math.min(1.0, (val - boundMin) / span));
            return (float) (top + height - frac * height);
        }

        private void buildMonotonePath(Path out, List<SeriesPt> pts) {
            out.reset();
            int n = pts.size();
            if (n == 0) return;
            out.moveTo(pts.get(0).x, pts.get(0).y);
            if (n == 1) return;
            if (n == 2) {
                out.lineTo(pts.get(1).x, pts.get(1).y);
                return;
            }
            float[] dx = new float[n - 1];
            float[] m = new float[n - 1];
            for (int i = 0; i < n - 1; i++) {
                dx[i] = Math.max(0.001f, pts.get(i + 1).x - pts.get(i).x);
                m[i] = (pts.get(i + 1).y - pts.get(i).y) / dx[i];
            }
            float[] t = new float[n];
            t[0] = m[0];
            t[n - 1] = m[n - 2];
            for (int i = 1; i < n - 1; i++) {
                t[i] = (m[i - 1] * m[i] <= 0f) ? 0f : (m[i - 1] + m[i]) * 0.5f;
            }
            for (int i = 0; i < n - 1; i++) {
                if (Math.abs(m[i]) < 1e-6f) {
                    t[i] = 0f;
                    t[i + 1] = 0f;
                } else {
                    float a = t[i] / m[i];
                    float b = t[i + 1] / m[i];
                    float h = (float) Math.hypot(a, b);
                    if (h > 3f) {
                        float s = 3f / h;
                        t[i] = s * a * m[i];
                        t[i + 1] = s * b * m[i];
                    }
                }
            }
            for (int i = 0; i < n - 1; i++) {
                float step = dx[i] / 3f;
                float c1x = pts.get(i).x + step;
                float c1y = pts.get(i).y + t[i] * step;
                float c2x = pts.get(i + 1).x - step;
                float c2y = pts.get(i + 1).y - t[i + 1] * step;
                out.cubicTo(c1x, c1y, c2x, c2y, pts.get(i + 1).x, pts.get(i + 1).y);
            }
        }

        void setAnimating(boolean active) {
            if (animating == active) return;
            animating = active;
            syncFlowAnim();
        }

        private void syncFlowAnim() {
            boolean shouldRun = animating && isAttachedToWindow()
                    && getVisibility() == VISIBLE && MotionFx.animatorsEnabled();
            if (shouldRun) {
                if (flowAnim == null) {
                    flowAnim = ValueAnimator.ofFloat(0f, 1f);
                    flowAnim.setDuration(2400L);
                    flowAnim.setRepeatCount(ValueAnimator.INFINITE);
                    flowAnim.setInterpolator(new LinearInterpolator());
                    flowAnim.addUpdateListener(anim -> {
                        streamPhase = (Float) anim.getAnimatedValue();
                        if (!primaryPts.isEmpty()) invalidate();
                    });
                    flowAnim.start();
                }
            } else {
                if (flowAnim != null) {
                    flowAnim.cancel();
                    flowAnim = null;
                }
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            syncFlowAnim();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (flowAnim != null) {
                flowAnim.cancel();
                flowAnim = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            syncFlowAnim();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float axisW = density * 38f;
            float plotL = density * 3f;
            float plotR = Math.max(plotL + density * 20f, w - axisW);
            float plotT = density * 7f;
            float plotB = h - density * 16f;
            float plotW = plotR - plotL;
            float plotH = Math.max(density * 20f, plotB - plotT);

            for (int i = 0; i <= 2; i++) {
                float y = plotT + (plotH * i) / 2f;
                canvas.drawLine(plotL, y, plotR, y, gridPaint);
            }
            for (int i = 1; i <= 3; i++) {
                float x = plotL + (plotW * i) / 4f;
                canvas.drawLine(x, plotT, x, plotB, vGridPaint);
            }

            if (usbMode) {
                canvas.drawText("VBUS / VBAT", plotL + density * 2f, plotT + density * 9f, legendPaint);
            }

            if (primaryPts.isEmpty()) {
                canvas.drawText("—", w - density * 1f, plotT + density * 6f, axisPaint);
                return;
            }

            int denom = Math.max(1, totalCount - 1);
            for (SeriesPt p : primaryPts) {
                float fx = totalCount <= 1 ? 1f : (float) p.idx / denom;
                p.x = plotL + fx * plotW;
                p.y = mapY(p.val, plotT, plotH);
            }
            for (SeriesPt p : secondaryPts) {
                float fx = totalCount <= 1 ? 1f : (float) p.idx / denom;
                p.x = plotL + fx * plotW;
                p.y = mapY(p.val, plotT, plotH);
            }

            if (owner.channel == CH_CURRENT && boundMin < -0.05 && boundMax > 0.05) {
                float zy = mapY(0.0, plotT, plotH);
                canvas.drawLine(plotL, zy, plotR, zy, zeroPaint);
            }

            if (primaryPts.size() >= 2) {
                float py = mapY(statPeak, plotT, plotH);
                canvas.drawLine(plotL, py, plotR, py, peakPaint);
            }

            if (primaryPts.size() == 1) {
                float y = primaryPts.get(0).y;
                linePath.reset();
                linePath.moveTo(plotL, y);
                linePath.lineTo(plotR, y);
                areaPath.set(linePath);
                areaPath.lineTo(plotR, plotB);
                areaPath.lineTo(plotL, plotB);
                areaPath.close();
            } else {
                buildMonotonePath(linePath, primaryPts);
                float baseY = (owner.channel == CH_CURRENT && boundMin < 0 && boundMax > 0)
                        ? mapY(0.0, plotT, plotH) : plotB;
                areaPath.set(linePath);
                areaPath.lineTo(primaryPts.get(primaryPts.size() - 1).x, baseY);
                areaPath.lineTo(primaryPts.get(0).x, baseY);
                areaPath.close();
            }

            areaPaint.setShader(new LinearGradient(
                    0f, plotT, 0f, plotB,
                    withAlpha(traceColor, 88), withAlpha(traceEndColor, 6),
                    Shader.TileMode.CLAMP));
            canvas.drawPath(areaPath, areaPaint);

            if (secondaryPts.size() >= 2) {
                buildMonotonePath(secPath, secondaryPts);
                canvas.drawPath(secPath, secPaint);
            }

            canvas.drawPath(linePath, glowPaint);
            canvas.drawPath(linePath, linePaint);

            if (primaryPts.size() >= 2 && owner.scrubIdx < 0) {
                float bandW = Math.max(1f, plotW * 0.25f);
                float cx = plotL - bandW + (plotW + bandW * 2f) * streamPhase;
                sheenPaint.setShader(new LinearGradient(
                        cx - bandW, 0f, cx + bandW, 0f,
                        new int[]{0x00FFFFFF, 0xCCFFFFFF, 0x00FFFFFF},
                        new float[]{0f, 0.5f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawPath(linePath, sheenPaint);
            }

            SeriesPt tip = primaryPts.get(primaryPts.size() - 1);
            float wave = (streamPhase * 2f) % 1f;
            float haloR = density * (4.0f + 6.5f * wave);
            haloPaint.setColor(withAlpha(traceColor, Math.max(0, Math.round((1f - wave) * 115f))));
            canvas.drawCircle(tip.x, tip.y, haloR, haloPaint);
            dotPaint.setColor(Color.WHITE);
            dotRingPaint.setColor(traceColor);
            canvas.drawCircle(tip.x, tip.y, density * 3.0f, dotPaint);
            canvas.drawCircle(tip.x, tip.y, density * 3.0f, dotRingPaint);

            if (owner.scrubIdx >= 0 && owner.scrubIdx < primaryPts.size()) {
                SeriesPt sp = primaryPts.get(owner.scrubIdx);
                canvas.drawLine(sp.x, plotT, sp.x, plotB, scrubLinePaint);
                canvas.drawCircle(sp.x, sp.y, density * 4.5f, scrubFillPaint);
                canvas.drawCircle(sp.x, sp.y, density * 4.5f, scrubRingPaint);
            }

            int td = owner.channel == CH_POWER ? (boundMax >= 10.0 ? 0 : 1) : 1;
            boolean signed = (owner.channel == CH_CURRENT);
            float rightX = w - density * 1f;
            canvas.drawText(fmtVal(boundMax, owner.channel, signed, td), rightX, plotT + density * 4f, axisPaint);
            canvas.drawText(fmtVal((boundMax + boundMin) * 0.5, owner.channel, signed, td), rightX, plotT + plotH * 0.5f + density * 3f, axisPaint);
            canvas.drawText(fmtVal(boundMin, owner.channel, signed, td), rightX, plotB + density * 2f, axisPaint);

            float timeY = h - density * 2.5f;
            if (primaryPts.size() >= 2) {
                timePaint.setTextAlign(Paint.Align.LEFT);
                canvas.drawText(formatTime(primaryPts.get(0).ts, false), plotL, timeY, timePaint);
                timePaint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(formatTime(primaryPts.get(primaryPts.size() - 1).ts, false), plotR, timeY, timePaint);
            } else {
                timePaint.setTextAlign(Paint.Align.LEFT);
                canvas.drawText(formatTime(primaryPts.get(0).ts, true), plotL, timeY, timePaint);
                timePaint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText("实时", plotR, timeY, timePaint);
            }
        }

        private void pickNearest(float touchX) {
            if (primaryPts.isEmpty()) return;
            int best = 0;
            float bestDist = Float.MAX_VALUE;
            for (int i = 0; i < primaryPts.size(); i++) {
                float d = Math.abs(primaryPts.get(i).x - touchX);
                if (d < bestDist) {
                    bestDist = d;
                    best = i;
                }
            }
            if (best != owner.scrubIdx) {
                owner.scrubIdx = best;
                MotionFx.hapticTick(this);
                owner.updateStatsLabel();
                invalidate();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    moved = false;
                    scrubbing = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = Math.abs(event.getX() - downX);
                    float dy = Math.abs(event.getY() - downY);
                    if (!moved && (dx > touchSlop || dy > touchSlop)) {
                        moved = true;
                        if (dx >= dy && !primaryPts.isEmpty()) {
                            scrubbing = true;
                            ViewParent p = getParent();
                            if (p != null) p.requestDisallowInterceptTouchEvent(true);
                        } else {
                            return false;
                        }
                    }
                    if (scrubbing) {
                        pickNearest(event.getX());
                        return true;
                    }
                    return false;
                }
                case MotionEvent.ACTION_UP: {
                    boolean wasTap = !moved && !scrubbing;
                    scrubbing = false;
                    owner.scrubIdx = -1;
                    owner.updateStatsLabel();
                    invalidate();
                    if (wasTap) {
                        owner.triggerOpenDetail();
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    scrubbing = false;
                    moved = false;
                    owner.scrubIdx = -1;
                    owner.updateStatsLabel();
                    invalidate();
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }
    }
}
