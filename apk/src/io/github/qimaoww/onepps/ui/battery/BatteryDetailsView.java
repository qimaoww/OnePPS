package io.github.qimaoww.onepps.ui.battery;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.qimaoww.onepps.core.SystemBatteryStats;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.BatteryTempCanvas;

/**
 * Battery Details tab coordinator: composes BatteryCurvePanel (with fused BatteryHardwareSection),
 * Temperature Curve card, and Independent Charging/Discharging BatteryArchivePanel.
 */
public final class BatteryDetailsView extends FrameLayout implements ChargeArchiveStore.Listener {

    public interface Host {
        void onEditArchiveLimit();
        void onShowToast(String type, String msg);
    }

    private static final long SEL_LIVE_AUTO = -1L;
    private static final long SEL_LIVE_CHARGE = -2L;
    private static final long SEL_LIVE_DISCHARGE = -3L;

    private final Activity ctx;
    private final ThemePalette pal;
    private final boolean wide;
    private final Host host;
    private final ChargeArchiveStore store;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final BatteryHardwareSection hardwareSection;
    private final BatteryCurvePanel curvePanel;
    private final BatteryUsageCard usageCard;
    private final BatteryArchivePanel archivePanel;
    private ValueAnimator streamAnim;

    private boolean activeVisible = false;
    private long selectedArchiveId = SEL_LIVE_AUTO;
    private boolean archiveTabCharging = true;
    private boolean archiveTabUserPinned = false;

    private Map<String, String> lastStatus;
    private boolean lastDisconnected = false;
    private SystemBatteryStats.Snapshot sysBatteryStats;

    private TextView tempStatsMeta;
    private BatteryTempCanvas tempCanvas;
    private TextView tempMinText;
    private TextView tempAvgText;
    private TextView tempPeakText;
    private int lastScrubIndex = -1;

    public BatteryDetailsView(Activity ctx, ThemePalette pal, boolean wide, Host host) {
        super(ctx);
        this.ctx = ctx;
        this.pal = pal;
        this.wide = wide;
        this.host = host;
        this.store = ChargeArchiveStore.get(ctx);
        this.sysBatteryStats = SystemBatteryStats.getCached();
        this.hardwareSection = new BatteryHardwareSection(ctx);
        this.curvePanel = new BatteryCurvePanel(ctx, pal, store, hardwareSection, this::syncScrub);
        this.usageCard = new BatteryUsageCard(ctx, pal);
        this.archivePanel = new BatteryArchivePanel(ctx, pal, store, new ArchiveCallback(this));
        buildLayout();
        refreshArchiveAndCurves();
        hardwareSection.render(null);
    }

    public void setActiveVisible(boolean visible) {
        if (this.activeVisible == visible) return;
        this.activeVisible = visible;
        if (visible) {
            store.addListener(this);
            sysBatteryStats = SystemBatteryStats.getCached();
            refreshArchiveAndCurves();
            hardwareSection.render(lastStatus);
            startStreamAnimation();
            SystemBatteryStats.fetchAsync(ctx, false, this::onSysBatteryStatsUpdated);
        } else {
            store.removeListener(this);
            stopStreamAnimation();
        }
    }

    private void onSysBatteryStatsUpdated(SystemBatteryStats.Snapshot snapshot) {
        this.sysBatteryStats = snapshot;
        if (activeVisible) {
            refreshArchiveAndCurves();
        }
    }

    public void onHostDestroy() {
        activeVisible = false;
        store.removeListener(this);
        stopStreamAnimation();
    }

    public void updateLiveStatus(Map<String, String> status, boolean disconnected) {
        this.lastStatus = status;
        this.lastDisconnected = disconnected;
        hardwareSection.render(status);
        if (activeVisible) {
            refreshArchiveAndCurves();
        }
    }

    public void refreshLimitDisplay() {
        archivePanel.updateLimitText(store.getMaxArchives());
        refreshArchiveAndCurves();
    }

    @Override
    public void onArchiveStoreChanged() {
        mainHandler.post(() -> {
            if (activeVisible) {
                refreshArchiveAndCurves();
            }
        });
    }

    private void startStreamAnimation() {
        stopStreamAnimation();
        if (!MotionFx.animatorsEnabled()) {
            curvePanel.resetStatusDotAlpha();
            return;
        }
        streamAnim = ValueAnimator.ofFloat(0f, 1f);
        streamAnim.setDuration(2400L);
        streamAnim.setRepeatCount(ValueAnimator.INFINITE);
        streamAnim.setInterpolator(new LinearInterpolator());
        streamAnim.addUpdateListener(anim ->
                curvePanel.setStreamPhase((Float) anim.getAnimatedValue(), selectedArchiveId < 0));
        streamAnim.start();
    }

    private void stopStreamAnimation() {
        if (streamAnim != null) {
            streamAnim.cancel();
            streamAnim = null;
        }
    }

    private void buildLayout() {
        ScrollView scroll = new ScrollView(ctx);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);

        FrameLayout centerHolder = new FrameLayout(ctx);
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        int hPad = UiKit.dp(ctx, wide ? 28 : 16);
        int topPad = UiKit.dp(ctx, wide ? 22 : 14);
        int botPad = UiKit.dp(ctx, wide ? 28 : 24);
        content.setPadding(hPad, topPad, hPad, botPad);

        int maxW = UiKit.dp(ctx, 1040);
        int availW = ctx.getResources().getDisplayMetrics().widthPixels - (wide ? UiKit.dp(ctx, 88) : 0);
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(
                Math.min(Math.max(UiKit.dp(ctx, 320), availW), maxW), ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        centerHolder.addView(content, wrapLp);

        scroll.addView(centerHolder, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout mainCard = curvePanel.buildCard();
        LinearLayout usageView = usageCard.buildCard();
        LinearLayout tempCard = buildTempCard();
        LinearLayout archCard = archivePanel.buildCard();

        if (wide) {
            LinearLayout grid = new LinearLayout(ctx);
            grid.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout leftCol = new LinearLayout(ctx);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(mainCard);

            LinearLayout rightCol = new LinearLayout(ctx);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.addView(usageView);
            addWithTopMargin(rightCol, tempCard, 14);
            addWithTopMargin(rightCol, archCard, 14);

            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 52f);
            lLp.rightMargin = UiKit.dp(ctx, 9);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 48f);
            rLp.leftMargin = UiKit.dp(ctx, 9);
            grid.addView(leftCol, lLp);
            grid.addView(rightCol, rLp);
            content.addView(grid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            content.addView(mainCard, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            addWithTopMargin(content, usageView, 12);
            addWithTopMargin(content, tempCard, 12);
            addWithTopMargin(content, archCard, 12);
        }
    }

    private void addWithTopMargin(LinearLayout parent, View child, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, topDp);
        parent.addView(child, lp);
    }

    private LinearLayout buildTempCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 14), UiKit.dp(ctx, 16), UiKit.dp(ctx, 14));
        card.setBackground(UiKit.roundedBox(ctx, pal.card, 22));
        card.setClipChildren(true);
        card.setClipToPadding(true);
        card.setClipToOutline(true);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("温度变化曲线");
        title.setTextColor(pal.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ttLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ttLp.rightMargin = UiKit.dp(ctx, 8);
        hdr.addView(title, ttLp);

        tempStatsMeta = new TextView(ctx);
        tempStatsMeta.setText("—");
        tempStatsMeta.setTextColor(pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#B45309"));
        tempStatsMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tempStatsMeta.setTypeface(Typeface.DEFAULT_BOLD);
        tempStatsMeta.setFontFeatureSettings("tnum");
        tempStatsMeta.setSingleLine(true);
        hdr.addView(tempStatsMeta);
        card.addView(hdr);

        tempCanvas = new BatteryTempCanvas(ctx, this::syncScrub, pal);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 124));
        tcLp.topMargin = UiKit.dp(ctx, 10);
        card.addView(tempCanvas, tcLp);

        card.addView(UiKit.buildHairline(ctx, pal, 8, 8));
        LinearLayout sumRow = new LinearLayout(ctx);
        sumRow.setOrientation(LinearLayout.HORIZONTAL);
        sumRow.setGravity(Gravity.CENTER_VERTICAL);

        int amberText = pal.dark ? Color.parseColor("#FBBF24") : Color.parseColor("#B45309");
        tempMinText = buildTempSummaryCell("最低 —", pal.muted, Gravity.START | Gravity.CENTER_VERTICAL);
        tempAvgText = buildTempSummaryCell("均温 —", pal.ink, Gravity.CENTER);
        tempPeakText = buildTempSummaryCell("峰值 —", amberText, Gravity.END | Gravity.CENTER_VERTICAL);
        sumRow.addView(tempMinText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sumRow.addView(buildSmallVDiv());
        sumRow.addView(tempAvgText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sumRow.addView(buildSmallVDiv());
        sumRow.addView(tempPeakText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(sumRow);
        return card;
    }

    private TextView buildTempSummaryCell(String text, int color, int gravity) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setFontFeatureSettings("tnum");
        tv.setGravity(gravity);
        tv.setSingleLine(true);
        return tv;
    }

    private View buildSmallVDiv() {
        View d = new View(ctx);
        d.setBackgroundColor(pal.line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 11));
        lp.leftMargin = UiKit.dp(ctx, 6);
        lp.rightMargin = UiKit.dp(ctx, 6);
        d.setLayoutParams(lp);
        return d;
    }

    private void renderTempSummary(ChargeArchiveStore.SessionMeta m, List<ChargeArchiveStore.Sample> pts) {
        if (tempMinText == null) return;
        double minT = (m != null && !Double.isNaN(m.minTemp) && m.minTemp > 0) ? m.minTemp : Double.NaN;
        double avgT = (m != null && !Double.isNaN(m.avgTemp) && m.avgTemp > 0) ? m.avgTemp : Double.NaN;
        double maxT = (m != null && !Double.isNaN(m.peakTemp) && m.peakTemp > 0) ? m.peakTemp : Double.NaN;
        if ((Double.isNaN(minT) || Double.isNaN(maxT) || Double.isNaN(avgT)) && pts != null && !pts.isEmpty()) {
            double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY, sum = 0.0;
            int cnt = 0;
            for (int i = 0; i < pts.size(); i++) {
                double t = pts.get(i).temp;
                if (!Double.isNaN(t) && t > 0) {
                    if (t < lo) lo = t;
                    if (t > hi) hi = t;
                    sum += t;
                    cnt++;
                }
            }
            if (cnt > 0) {
                if (Double.isNaN(minT)) minT = lo;
                if (Double.isNaN(maxT)) maxT = hi;
                if (Double.isNaN(avgT)) avgT = sum / cnt;
            }
        }
        tempMinText.setText(!Double.isNaN(minT) ? String.format(Locale.US, "最低 %.1f°C", minT) : "最低 —");
        tempAvgText.setText(!Double.isNaN(avgT) ? String.format(Locale.US, "均温 %.1f°C", avgT) : "均温 —");
        tempPeakText.setText(!Double.isNaN(maxT) ? String.format(Locale.US, "峰值 %.1f°C", maxT) : "峰值 —");
    }

    private void refreshArchiveAndCurves() {
        if (!archivePanel.isReady() || !curvePanel.isReady()) return;
        int maxLim = store.getMaxArchives();
        if (!archiveTabUserPinned) {
            archiveTabCharging = store.isLastSampleCharging() || store.isFullPluggedStandby();
        }
        List<ChargeArchiveStore.SessionMeta> chgArchives = store.getArchives(true);
        List<ChargeArchiveStore.SessionMeta> disArchives = store.getArchives(false);
        List<ChargeArchiveStore.SessionMeta> tabArchives = archiveTabCharging ? chgArchives : disArchives;

        int archiveBtnCount = archiveTabCharging
                ? store.getLiveChargeSamples().size()
                : store.getLiveDischargeSamples().size();
        archivePanel.renderHeaderAndTabs(maxLim, chgArchives.size(), disArchives.size(), archiveTabCharging, archiveBtnCount);

        ChargeArchiveStore.SessionMeta activeMeta = null;
        if (selectedArchiveId >= 0) {
            for (ChargeArchiveStore.SessionMeta m : tabArchives) {
                if (m.id == selectedArchiveId) {
                    activeMeta = m;
                    break;
                }
            }
            if (activeMeta == null) {
                if (archiveTabCharging && store.getLiveChargeSummary() == null && !chgArchives.isEmpty()) {
                    selectedArchiveId = chgArchives.get(0).id;
                    activeMeta = chgArchives.get(0);
                } else {
                    selectedArchiveId = archiveTabCharging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
                }
            }
        } else if (archiveTabCharging && store.getLiveChargeSummary() == null && !chgArchives.isEmpty()) {
            selectedArchiveId = chgArchives.get(0).id;
            activeMeta = chgArchives.get(0);
        }

        boolean isLive = (selectedArchiveId < 0);
        boolean viewingChargeLive;
        List<ChargeArchiveStore.Sample> pts;
        if (selectedArchiveId == SEL_LIVE_CHARGE || (isLive && archiveTabCharging)) {
            viewingChargeLive = true;
            pts = store.getLiveChargeSamples();
            activeMeta = store.getLiveChargeSummary();
        } else if (selectedArchiveId == SEL_LIVE_DISCHARGE || isLive) {
            viewingChargeLive = false;
            pts = store.getLiveDischargeSamples();
            activeMeta = store.getLiveDischargeSummary();
        } else {
            viewingChargeLive = activeMeta.chargingSession;
            pts = store.loadArchiveSamples(selectedArchiveId);
        }

        boolean chargingCycle = activeMeta != null ? activeMeta.chargingSession : viewingChargeLive;
        boolean liveActivelySampling = isLive && (chargingCycle ? store.isLastSampleCharging() : !store.isDischargeCyclePaused());
        boolean fullStandbyLatest = !isLive && chargingCycle && store.isFullPluggedStandby()
                && !chgArchives.isEmpty() && activeMeta != null && chgArchives.get(0).id == activeMeta.id;
        String tempMeta = curvePanel.render(activeMeta, pts, lastStatus, isLive, chargingCycle, liveActivelySampling);
        usageCard.render(activeMeta, pts, lastStatus, sysBatteryStats, isLive, chargingCycle, fullStandbyLatest);
        if (tempStatsMeta != null) tempStatsMeta.setText(tempMeta);
        if (tempCanvas != null) tempCanvas.setData(pts, chargingCycle);
        renderTempSummary(activeMeta, pts);
        syncScrub(-1);
        archivePanel.renderList(tabArchives, archiveTabCharging, selectedArchiveId, sysBatteryStats);
        if (activeVisible && isLive && !chargingCycle) {
            SystemBatteryStats.fetchAsync(ctx, false, this::onSysBatteryStatsUpdated);
        }
    }

    private void syncScrub(int scrubIndex) {
        if (scrubIndex >= 0 && scrubIndex != lastScrubIndex) {
            MotionFx.hapticTick(curvePanel.getHapticAnchor());
        }
        lastScrubIndex = scrubIndex;
        curvePanel.setExternalScrub(scrubIndex);
        if (tempCanvas != null) tempCanvas.setExternalScrub(scrubIndex);
        curvePanel.updateScrubReadout(scrubIndex);
    }

    private static final class ArchiveCallback implements BatteryArchivePanel.Callback {
        private final BatteryDetailsView v;
        ArchiveCallback(BatteryDetailsView v) { this.v = v; }
        @Override public void onEditArchiveLimit() { if (v.host != null) v.host.onEditArchiveLimit(); }
        @Override public void onShowToast(String type, String msg) { if (v.host != null) v.host.onShowToast(type, msg); }
        @Override public boolean isArchiveTabCharging() { return v.archiveTabCharging; }
        @Override public long getSelectedArchiveId() { return v.selectedArchiveId; }

        @Override
        public void onSwitchTab(boolean charging) {
            boolean switched = (v.archiveTabCharging != charging);
            v.archiveTabUserPinned = true;
            v.archiveTabCharging = charging;
            if (charging) {
                if (v.store.getLiveChargeSummary() != null) {
                    v.selectedArchiveId = SEL_LIVE_CHARGE;
                } else {
                    List<ChargeArchiveStore.SessionMeta> chgs = v.store.getArchives(true);
                    v.selectedArchiveId = chgs.isEmpty() ? SEL_LIVE_CHARGE : chgs.get(0).id;
                }
            } else {
                v.selectedArchiveId = SEL_LIVE_DISCHARGE;
            }
            v.refreshArchiveAndCurves();
            if (switched) {
                v.archivePanel.animateSwap();
                v.curvePanel.fadeCanvas();
            }
        }

        @Override
        public void onSelectLive(boolean charging) {
            v.archiveTabUserPinned = true;
            v.selectedArchiveId = charging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
            v.refreshArchiveAndCurves();
            v.curvePanel.fadeCanvas();
        }

        @Override
        public void onSelectArchive(long archiveId) {
            v.archiveTabUserPinned = true;
            v.selectedArchiveId = archiveId;
            v.refreshArchiveAndCurves();
            v.curvePanel.fadeCanvas();
        }

        @Override
        public void onArchiveDeleted(long archiveId) {
            if (v.selectedArchiveId == archiveId) {
                v.selectedArchiveId = v.archiveTabCharging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
            }
            v.refreshArchiveAndCurves();
        }

        @Override
        public void onArchivesCleared(boolean charging) {
            v.selectedArchiveId = charging ? SEL_LIVE_CHARGE : SEL_LIVE_DISCHARGE;
            v.refreshArchiveAndCurves();
        }
    }
}
