package io.github.qimaoww.onepps.ui.battery;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.Map;

import io.github.qimaoww.onepps.core.OplusProtocolHelper;
import io.github.qimaoww.onepps.ui.theme.UiKit;

/**
 * Fused Battery Health & Hardware KPI footer inside the Blue Hero Card of BatteryDetailsView.
 */
final class BatteryHardwareSection {

    private final Activity ctx;
    private TextView hwTitleText;
    private TextView hwHealthPill;
    private TextView kpiSohVal;
    private TextView kpiCycleVal;
    private TextView kpiFccVal;
    private LinearLayout hwCapRow;
    private TextView hwCapLabel;
    private TextView hwCapVal;
    private TextView hwCellAlertText;

    private double liveShellTempC = Double.NaN;
    private int liveDualCellDeltaMv = -1;

    BatteryHardwareSection(Activity ctx) {
        this.ctx = ctx;
    }

    double getLiveShellTempC() {
        return liveShellTempC;
    }

    int getLiveDualCellDeltaMv() {
        return liveDualCellDeltaMv;
    }

    void appendTo(LinearLayout blueCard, int divCol) {
        View topDiv = new View(ctx);
        topDiv.setBackgroundColor(divCol);
        LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiKit.dp(ctx, 1)));
        tdLp.topMargin = UiKit.dp(ctx, 10);
        tdLp.bottomMargin = UiKit.dp(ctx, 11);
        blueCard.addView(topDiv, tdLp);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        hwTitleText = new TextView(ctx);
        hwTitleText.setText("电池健康与硬件");
        hwTitleText.setTextColor(Color.WHITE);
        hwTitleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.8f);
        hwTitleText.setTypeface(Typeface.DEFAULT_BOLD);
        hwTitleText.setSingleLine(true);
        hwTitleText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        htLp.rightMargin = UiKit.dp(ctx, 8);
        hdr.addView(hwTitleText, htLp);

        hwHealthPill = new TextView(ctx);
        hwHealthPill.setText("状态良好");
        hwHealthPill.setTextColor(Color.parseColor("#A4FFDA"));
        hwHealthPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        hwHealthPill.setTypeface(Typeface.DEFAULT_BOLD);
        hwHealthPill.setSingleLine(true);
        hwHealthPill.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 2.5f), UiKit.dp(ctx, 8), UiKit.dp(ctx, 2.5f));
        hwHealthPill.setBackground(UiKit.roundedBox(ctx, Color.parseColor("#28A4FFDA"), 8));
        hdr.addView(hwHealthPill);
        blueCard.addView(hdr);

        LinearLayout kpiRow = new LinearLayout(ctx);
        kpiRow.setOrientation(LinearLayout.HORIZONTAL);
        kpiRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krLp.topMargin = UiKit.dp(ctx, 10);
        krLp.bottomMargin = UiKit.dp(ctx, 9);

        kpiSohVal = addBlueKpiCol(kpiRow, "健康度 SOH", Color.parseColor("#A4FFDA"), 16f);
        addBlueKpiDivider(kpiRow, divCol);
        kpiCycleVal = addBlueKpiCol(kpiRow, "循环次数", Color.WHITE, 16f);
        addBlueKpiDivider(kpiRow, divCol);
        kpiFccVal = addBlueKpiCol(kpiRow, "满充容量", Color.parseColor("#8AF0FF"), 15f);
        blueCard.addView(kpiRow, krLp);

        hwCapRow = new LinearLayout(ctx);
        hwCapRow.setOrientation(LinearLayout.HORIZONTAL);
        hwCapRow.setGravity(Gravity.CENTER_VERTICAL);
        hwCapRow.setVisibility(View.GONE);

        hwCapLabel = new TextView(ctx);
        hwCapLabel.setText("设计 / Qmax / 剩余");
        hwCapLabel.setTextColor(Color.parseColor("#BFE0FF"));
        hwCapLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        hwCapLabel.setSingleLine(true);
        hwCapRow.addView(hwCapLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        hwCapVal = new TextView(ctx);
        hwCapVal.setText("—");
        hwCapVal.setTextColor(Color.WHITE);
        hwCapVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        hwCapVal.setTypeface(Typeface.DEFAULT_BOLD);
        hwCapVal.setFontFeatureSettings("tnum");
        hwCapVal.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        hwCapVal.setSingleLine(true);
        hwCapVal.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hvLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hvLp.leftMargin = UiKit.dp(ctx, 8);
        hwCapRow.addView(hwCapVal, hvLp);
        blueCard.addView(hwCapRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        hwCellAlertText = new TextView(ctx);
        hwCellAlertText.setTextColor(Color.parseColor("#FFB4B4"));
        hwCellAlertText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        hwCellAlertText.setTypeface(Typeface.DEFAULT_BOLD);
        hwCellAlertText.setFontFeatureSettings("tnum");
        hwCellAlertText.setLineSpacing(UiKit.dp(ctx, 2), 1.0f);
        hwCellAlertText.setVisibility(View.GONE);
        LinearLayout.LayoutParams haLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        haLp.topMargin = UiKit.dp(ctx, 6);
        blueCard.addView(hwCellAlertText, haLp);
    }

    private TextView addBlueKpiCol(LinearLayout parent, String label, int valColor, float valSp) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(UiKit.dp(ctx, 2), 0, UiKit.dp(ctx, 2), 0);

        TextView k = new TextView(ctx);
        k.setText(label);
        k.setTextColor(Color.parseColor("#BFE0FF"));
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        k.setSingleLine(true);
        k.setGravity(Gravity.CENTER);
        col.addView(k);

        TextView v = new TextView(ctx);
        v.setText("—");
        v.setTextColor(valColor);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, valSp);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setFontFeatureSettings("tnum");
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = UiKit.dp(ctx, 3);
        col.addView(v, vLp);

        parent.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return v;
    }

    private void addBlueKpiDivider(LinearLayout parent, int color) {
        View d = new View(ctx);
        d.setBackgroundColor(color);
        parent.addView(d, new LinearLayout.LayoutParams(Math.max(1, UiKit.dp(ctx, 1)), UiKit.dp(ctx, 26)));
    }

    void render(Map<String, String> d) {
        if (hwTitleText == null) return;
        OplusProtocolHelper.BroadcastSnapshot snap = OplusProtocolHelper.readBroadcastSnapshot(ctx);

        if (d == null || d.isEmpty()) {
            liveShellTempC = Double.NaN;
            liveDualCellDeltaMv = -1;
            String tech = snap.androidTech;
            hwTitleText.setText(tech.isEmpty() ? "电池健康与硬件" : ("电池硬件 · " + tech));
            applyHealthPill(BatteryFormatters.mapAndroidHealth(snap.androidHealth));

            int dimCol = Color.parseColor("#9EC5FF");
            kpiSohVal.setText("—");
            kpiSohVal.setTextColor(dimCol);
            kpiCycleVal.setText("—");
            kpiCycleVal.setTextColor(dimCol);
            kpiFccVal.setText("—");
            kpiFccVal.setTextColor(dimCol);
            hwCapRow.setVisibility(View.GONE);
            hwCellAlertText.setVisibility(View.GONE);
            return;
        }

        OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(ctx, d);
        boolean capDualCell = "1".equals(d.get("cap_dual_cell")) || t.hasDualCell;
        String battType = BatteryFormatters.safeTrim(d.get("batt_type"));
        if (!battType.isEmpty() && battType.toLowerCase(Locale.US).contains("silicon")) {
            hwTitleText.setText((capDualCell ? "冰川硅碳双电芯" : "硅碳电池") + " · " + battType);
        } else if (!battType.isEmpty()) {
            hwTitleText.setText((capDualCell ? "双电芯电池" : "锂离子电池") + " · " + battType);
        } else if (capDualCell) {
            hwTitleText.setText("双电芯串联电池");
        } else if (!snap.androidTech.isEmpty()) {
            hwTitleText.setText("电池硬件 · " + snap.androidTech);
        } else {
            hwTitleText.setText("电池健康与硬件");
        }

        String rawHealth = BatteryFormatters.safeTrim(d.get("batt_health"));
        applyHealthPill(rawHealth.isEmpty() ? BatteryFormatters.mapAndroidHealth(snap.androidHealth) : rawHealth);

        int dimCol = Color.parseColor("#9EC5FF");
        int soh = BatteryFormatters.parseIntOr(d.get("soh"), -1);
        if (soh > 0 && soh <= 120) {
            kpiSohVal.setText(soh + "%");
            kpiSohVal.setTextColor(soh >= 85 ? Color.parseColor("#A4FFDA")
                    : (soh >= 75 ? Color.parseColor("#FFD479") : Color.parseColor("#FFB4B4")));
        } else {
            kpiSohVal.setText("—");
            kpiSohVal.setTextColor(dimCol);
        }

        int cycle = BatteryFormatters.parseIntOr(d.get("batt_cycle"), -1);
        if (cycle >= 0) {
            kpiCycleVal.setText(cycle + " 次");
            kpiCycleVal.setTextColor(Color.WHITE);
        } else {
            kpiCycleVal.setText("—");
            kpiCycleVal.setTextColor(dimCol);
        }

        int fcc = BatteryFormatters.parseIntOr(d.get("batt_fcc_mah"), -1);
        if (fcc > 500) {
            kpiFccVal.setText(fcc + " mAh");
            kpiFccVal.setTextColor(Color.parseColor("#8AF0FF"));
        } else {
            kpiFccVal.setText("—");
            kpiFccVal.setTextColor(dimCol);
        }

        int design = BatteryFormatters.parseIntOr(d.get("batt_design_mah"), -1);
        int qmax = BatteryFormatters.parseIntOr(d.get("batt_qmax_mah"), -1);
        int rm = BatteryFormatters.parseIntOr(d.get("batt_rm_mah"), -1);
        if (design > 500 || qmax > 500 || rm > 0) {
            StringBuilder lbl = new StringBuilder();
            StringBuilder val = new StringBuilder();
            if (design > 500) {
                lbl.append("设计");
                val.append(design);
            }
            if (qmax > 500) {
                if (lbl.length() > 0) { lbl.append(" / "); val.append(" / "); }
                lbl.append("Qmax");
                val.append(qmax);
            }
            if (rm > 0) {
                if (lbl.length() > 0) { lbl.append(" / "); val.append(" / "); }
                lbl.append("剩余");
                val.append(rm);
            }
            val.append(" mAh");
            hwCapLabel.setText(lbl.toString());
            hwCapVal.setText(val.toString());
            hwCapRow.setVisibility(View.VISIBLE);
        } else {
            hwCapRow.setVisibility(View.GONE);
        }

        double shellX10 = BatteryFormatters.parseDoubleOrNaN(d.get("shell_temp_x10"));
        liveShellTempC = (!Double.isNaN(shellX10) && shellX10 > 0 && shellX10 < 1000)
                ? (shellX10 / 10.0) : Double.NaN;

        if (t.hasDualCell) {
            int deltaMv = (int) Math.round(Math.abs(t.c1 - t.c2) * 1000.0);
            liveDualCellDeltaMv = deltaMv;
            boolean abnormal = deltaMv >= 120 || t.c1 >= 4.585 || t.c2 >= 4.585
                    || t.c1 <= 3.150 || t.c2 <= 3.150;
            if (abnormal) {
                hwCellAlertText.setText(String.format(Locale.US,
                        "! 双电芯 %.3fV / %.3fV · 压差 Δ%dmV 异常，建议检测电池", t.c1, t.c2, deltaMv));
                hwCellAlertText.setVisibility(View.VISIBLE);
            } else {
                hwCellAlertText.setVisibility(View.GONE);
            }
        } else {
            liveDualCellDeltaMv = -1;
            hwCellAlertText.setVisibility(View.GONE);
        }
    }

    private void applyHealthPill(String rawHealth) {
        String h = rawHealth == null ? "" : rawHealth.trim().toLowerCase(Locale.US);
        if (h.contains("overheat") || h.contains("hot")) {
            hwHealthPill.setText("温度过高");
            hwHealthPill.setTextColor(Color.parseColor("#FFB4B4"));
            hwHealthPill.setBackground(UiKit.roundedBox(ctx, Color.parseColor("#38EF4444"), 8));
        } else if (h.contains("over voltage") || h.contains("overvoltage")) {
            hwHealthPill.setText("电压过高");
            hwHealthPill.setTextColor(Color.parseColor("#FFB4B4"));
            hwHealthPill.setBackground(UiKit.roundedBox(ctx, Color.parseColor("#38EF4444"), 8));
        } else if (h.contains("dead") || h.contains("fail")) {
            hwHealthPill.setText("健康异常");
            hwHealthPill.setTextColor(Color.parseColor("#FFB4B4"));
            hwHealthPill.setBackground(UiKit.roundedBox(ctx, Color.parseColor("#38EF4444"), 8));
        } else if (h.contains("cold")) {
            hwHealthPill.setText("温度偏低");
            hwHealthPill.setTextColor(Color.parseColor("#FFD479"));
            hwHealthPill.setBackground(UiKit.roundedBox(ctx, Color.parseColor("#34F59E0B"), 8));
        } else {
            hwHealthPill.setText("状态良好");
            hwHealthPill.setTextColor(Color.parseColor("#A4FFDA"));
            hwHealthPill.setBackground(UiKit.roundedBox(ctx, Color.parseColor("#28A4FFDA"), 8));
        }
    }
}
