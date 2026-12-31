package io.github.qimaoww.onepps.ui.dialog;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Map;

import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.NativeSwitch;

/**
 * Pure-native OnePpsDialog builders for the Home Battery Capacity Unlock card:
 * help guide, standard preset confirmation, per-parameter customization, batch customization,
 * and deep-discharge counter reset. Zero anonymous/non-static inner classes (JDK 21 + D8 safe).
 */
public final class BattUnlockDialogs {
    public static final String KEY_TERM = "term";
    public static final String KEY_SHUT = "shut";
    public static final String KEY_FV_MAX = "fv_max";
    public static final String KEY_FV_MIN = "fv_min";
    public static final String KEY_DEC_DELTA = "dec_delta";

    public interface ParamApplyCallback {
        void onApply(String actionKey, int valueMv);
    }

    public interface BatchApplyCallback {
        void onApply(int termMv, int shutMv, int fvMaxMv, int fvMinMv, int decDelta);
    }

    public interface ToastCallback {
        void show(String type, String msg);
    }

    private BattUnlockDialogs() {}

    public static void showHelp(Activity ctx, ThemePalette pal) {
        OnePpsDialog.of(ctx, pal)
                .title("电池解容说明")
                .tagRow("截止/关机", OnePpsDialog.TONE_GREEN,
                        "可独立设置；Ace 3 Pro 推荐 2850 / 2800 mV，过低可能跳过超级省电")
                .tagRow("浮充上下限", OnePpsDialog.TONE_ACCENT,
                        "标准仅设 FV_MAX=4520 mV，FV_MIN 自动跟随并保留过压保护（稳妥 ≤4525）")
                .tagRow("降压修正", OnePpsDialog.TONE_DEFAULT,
                        "dec_delta 仅在未覆盖上下限时有效，一般设为 FV_DEC 正数值")
                .tagRow("预留/计数", OnePpsDialog.TONE_AMBER,
                        "可关闭 3% 顶底预留（reserve_soc）并归零电量计深放计数")
                .divider()
                .bullet("点击任意参数胶囊均可单独自定义或还原厂商策略，随时一键恢复默认", OnePpsDialog.TONE_ACCENT)
                .bullet("开机自动保持自带防砖熔断，保留电芯过温与硬件欠压保护", OnePpsDialog.TONE_GREEN)
                .positive("知道了", null)
                .show();
    }

    public static void showStockConfirm(Activity ctx, ThemePalette pal, Runnable onConfirm) {
        OnePpsDialog.of(ctx, pal)
                .badge("恢复 ColorOS 默认策略", OnePpsDialog.TONE_AMBER)
                .title("切回原厂挡位")
                .bullet("清除全部电压覆盖（截止 / 关机 / 浮充上下限与降压修正）", OnePpsDialog.TONE_ACCENT)
                .bullet("恢复原厂后将同步取消「开机自动保持」（若未开启预留电量解除）", OnePpsDialog.TONE_AMBER)
                .negative("取消", null)
                .positive("确认恢复", onConfirm)
                .show();
    }

    public static void confirmToggleReserveSoc(Activity ctx, ThemePalette pal, boolean disableReserve,
                                               Runnable onConfirm) {
        if (disableReserve) {
            OnePpsDialog.of(ctx, pal)
                    .badge("reserve_soc_debug · 3,3 → 0,0", OnePpsDialog.TONE_AMBER)
                    .title("解除 3% 预留电量")
                    .bullet("关闭原厂 3% 电量缓冲与 UI 平滑映射，状态栏直接显示真实电量", OnePpsDialog.TONE_ACCENT)
                    .bullet("低电量（1%–3%）或高负载时更容易直接关机，日常建议保持关闭", OnePpsDialog.TONE_AMBER)
                    .negative("取消", null)
                    .positive("确认解除", onConfirm)
                    .show();
        } else {
            OnePpsDialog.of(ctx, pal)
                    .badge("reserve_soc_debug · 0,0 → 3,3", OnePpsDialog.TONE_GREEN)
                    .title("恢复 3% 预留电量")
                    .message("恢复 ColorOS 原厂 3% 电量缓冲与平滑映射，避免低电量时突然关机。")
                    .negative("取消", null)
                    .positive("确认恢复", onConfirm)
                    .show();
        }
    }

    public static void showStandardConfirm(Activity ctx, ThemePalette pal, Map<String, String> st,
                                           Runnable onConfirm) {
        int recTerm = UiKit.parseIntOr(st != null ? st.get("bu_rec_term") : null, 2850);
        int recShut = UiKit.parseIntOr(st != null ? st.get("bu_rec_shut") : null, 2800);
        int recFvMax = UiKit.parseIntOr(st != null ? st.get("bu_rec_fv_max") : null, 4520);
        int recFvMin = UiKit.parseIntOr(st != null ? st.get("bu_rec_fv_min") : null, 0);
        int tgtTerm = UiKit.parseIntOr(st != null ? st.get("bu_target_term") : null, 0);
        String termDesc = tgtTerm > recTerm
                ? (recTerm + " mV（拦截系统目标 " + tgtTerm + " mV）")
                : (recTerm + " mV（电量计校验写入）");
        String fvDesc = recFvMin > 0
                ? ("上限 " + recFvMax + " / 下限 " + recFvMin + " mV")
                : ("上限 " + recFvMax + " mV（下限自动跟随，保留过压保护）");

        OnePpsDialog.of(ctx, pal)
                .badge("Ace 3 Pro · 标准解容策略", OnePpsDialog.TONE_ACCENT)
                .title("启用标准解容")
                .tagRow("截止电压", OnePpsDialog.TONE_GREEN, termDesc)
                .tagRow("软件关机", OnePpsDialog.TONE_ACCENT, recShut + " mV（GAUGE_SHUTDOWN_VOLTAGE）")
                .tagRow("浮充电压", OnePpsDialog.TONE_AMBER, fvDesc)
                .divider()
                .bullet("通过官方投票器覆盖实时生效，不修改系统分区", OnePpsDialog.TONE_ACCENT)
                .bullet("随时可切回「原厂」立即恢复 ColorOS 默认策略", OnePpsDialog.TONE_GREEN)
                .negative("取消", null)
                .positive("确认启用", onConfirm)
                .show();
    }

    public static void showSingleParamDialog(Activity ctx, ThemePalette pal, String paramKey,
                                             Map<String, String> st, ParamApplyCallback onApply,
                                             ToastCallback toast) {
        final String title;
        final String badgeTxt;
        final int minV;
        final int maxV;
        final int curOverride;
        final int stockVal;
        final int[] presets;
        final String hint;
        final boolean isFvPair = KEY_FV_MAX.equals(paramKey) || KEY_FV_MIN.equals(paramKey);

        if (KEY_TERM.equals(paramKey)) {
            title = "电量计截止电压";
            stockVal = UiKit.parseIntOr(st != null ? st.get("bu_stock_term") : null, 2890);
            curOverride = UiKit.parseIntOr(st != null ? st.get("bu_ovr_term") : null, 0);
            badgeTxt = "GAUGE_TERM_VOLTAGE · 原厂 " + stockVal + " mV";
            minV = 2500; maxV = 3500;
            presets = new int[]{0, 2850, 2890, 2800};
            hint = "稳妥设置值为 2850 mV 以上，设置过低可能导致跳过超级省电";
        } else if (KEY_SHUT.equals(paramKey)) {
            title = "软件关机电压";
            stockVal = UiKit.parseIntOr(st != null ? st.get("bu_stock_shut") : null, 3000);
            curOverride = UiKit.parseIntOr(st != null ? st.get("bu_ovr_shut") : null, 0);
            badgeTxt = "GAUGE_SHUTDOWN_VOLTAGE · 原厂 " + stockVal + " mV";
            minV = 2500; maxV = 3500;
            presets = new int[]{0, 2800, 2850, 3000};
            hint = "可与截止电压相同或略低（如 2800 mV），设置过低可能跳过超级省电";
        } else if (KEY_FV_MAX.equals(paramKey)) {
            title = "浮充电压上限";
            stockVal = UiKit.parseIntOr(st != null ? st.get("bu_stock_fv_max") : null, 4500);
            curOverride = UiKit.parseIntOr(st != null ? st.get("bu_ovr_fv_max") : null, 0);
            badgeTxt = "FV_MAX · 实时原厂 " + stockVal + " mV";
            minV = 4100; maxV = 4550;
            presets = new int[]{0, 4500, 4520, 4525};
            hint = "稳妥设置值为 4525 mV 以下，过高可能导致浮充无法进行";
        } else if (KEY_FV_MIN.equals(paramKey)) {
            title = "浮充电压下限";
            stockVal = UiKit.parseIntOr(st != null ? st.get("bu_stock_fv_min") : null, 4500);
            curOverride = UiKit.parseIntOr(st != null ? st.get("bu_ovr_fv_min") : null, 0);
            badgeTxt = "FV_MIN · 实时原厂 " + stockVal + " mV";
            minV = 4100; maxV = 4550;
            presets = new int[]{0, 4500, 4520, 4525};
            hint = "稳妥设置值为 4525 mV 以下，一般与浮充上限设为相同数值";
        } else {
            title = "浮充降压修正";
            stockVal = UiKit.parseIntOr(st != null ? st.get("bu_fv_dec") : null, 0);
            curOverride = UiKit.parseIntOr(st != null ? st.get("bu_dec_delta") : null, 0);
            badgeTxt = "dec_delta · 当前 FV_DEC " + stockVal + " mV";
            minV = 0; maxV = 100;
            presets = new int[]{0, 10, 20, 30};
            hint = "直接修改 FV_MAX / FV_MIN 后无需设置，一般设为 FV_DEC 的正数值";
        }

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Quick preset chips row
        LinearLayout chipRow = new LinearLayout(ctx);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.bottomMargin = UiKit.dp(ctx, 10);

        // Numeric input box
        LinearLayout inpBox = new LinearLayout(ctx);
        inpBox.setOrientation(LinearLayout.HORIZONTAL);
        inpBox.setGravity(Gravity.CENTER_VERTICAL);
        inpBox.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 2), UiKit.dp(ctx, 14), UiKit.dp(ctx, 2));
        inpBox.setBackground(UiKit.roundedBox(ctx, pal.inset, 12));

        final EditText input = new EditText(ctx);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(curOverride > 0 ? String.valueOf(curOverride) : "0");
        input.setSelection(input.getText().length());
        input.setTextColor(pal.ink);
        input.setHintTextColor(pal.muted);
        input.setHint("0 = 厂商策略");
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        input.setTypeface(Typeface.DEFAULT_BOLD);
        input.setFontFeatureSettings("tnum");
        input.setBackground(null);
        input.setPadding(0, UiKit.dp(ctx, 10), UiKit.dp(ctx, 8), UiKit.dp(ctx, 10));
        inpBox.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView unit = new TextView(ctx);
        unit.setText(KEY_DEC_DELTA.equals(paramKey) ? "mV（0–100）" : ("mV（" + minV + "–" + maxV + "）"));
        unit.setTextColor(pal.muted);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        unit.setTypeface(Typeface.DEFAULT_BOLD);
        unit.setFontFeatureSettings("tnum");
        inpBox.addView(unit);

        final TextView[] chips = new TextView[presets.length];
        for (int i = 0; i < presets.length; i++) {
            final int pv = presets[i];
            TextView c = new TextView(ctx);
            c.setText(pv == 0 ? "厂商策略" : String.valueOf(pv));
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            c.setTypeface(Typeface.DEFAULT_BOLD);
            c.setFontFeatureSettings("tnum");
            c.setGravity(Gravity.CENTER);
            boolean sel = (pv == curOverride);
            c.setTextColor(sel ? Color.WHITE : pal.accent);
            c.setBackground(UiKit.roundedBox(ctx, sel ? pal.blue : pal.tint, 10));
            c.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                input.setText(String.valueOf(pv));
                input.setSelection(input.getText().length());
                for (int j = 0; j < chips.length; j++) {
                    boolean active = (presets[j] == pv);
                    chips[j].setTextColor(active ? Color.WHITE : pal.accent);
                    chips[j].setBackground(UiKit.roundedBox(ctx, active ? pal.blue : pal.tint, 10));
                }
            });
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 36), 1f);
            if (i > 0) cLp.leftMargin = UiKit.dp(ctx, 6);
            chipRow.addView(c, cLp);
            chips[i] = c;
        }
        wrap.addView(chipRow, crLp);
        wrap.addView(inpBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final boolean[] syncBoth = new boolean[]{false};
        if (isFvPair) {
            LinearLayout syncRow = new LinearLayout(ctx);
            syncRow.setOrientation(LinearLayout.HORIZONTAL);
            syncRow.setGravity(Gravity.CENTER_VERTICAL);
            syncRow.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 10));
            syncRow.setBackground(UiKit.roundedBox(ctx, pal.inset, 12));
            LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srLp.topMargin = UiKit.dp(ctx, 10);

            TextView sLbl = new TextView(ctx);
            sLbl.setText(KEY_FV_MAX.equals(paramKey) ? "同时强制锁定浮充下限 (FV_MIN)" : "同步修改浮充电压上限 (FV_MAX)");
            sLbl.setTextColor(pal.ink);
            sLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.8f);
            sLbl.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slLp.rightMargin = UiKit.dp(ctx, 8);
            syncRow.addView(sLbl, slLp);

            NativeSwitch sw = new NativeSwitch(ctx, pal,
                    UiKit.dp(ctx, 44), UiKit.dp(ctx, 25), UiKit.dp(ctx, 19), UiKit.dp(ctx, 3), "同步修改浮充电压");
            sw.setChecked(false);
            View.OnClickListener toggleSync = v -> {
                MotionFx.hapticTick(v);
                syncBoth[0] = !syncBoth[0];
                sw.setChecked(syncBoth[0]);
            };
            sw.setOnClickListener(toggleSync);
            syncRow.setOnClickListener(toggleSync);
            syncRow.addView(sw);
            wrap.addView(syncRow, srLp);
        }

        OnePpsDialog.of(ctx, pal)
                .badge(badgeTxt, OnePpsDialog.TONE_ACCENT)
                .title(title)
                .customView(wrap)
                .bullet(hint, OnePpsDialog.TONE_AMBER)
                .negative("取消", null)
                .positive("确认应用", () -> {
                    String raw = input.getText().toString().trim();
                    int parsed = raw.isEmpty() ? 0 : UiKit.parseIntOr(raw, -1);
                    if (parsed < 0 || (parsed != 0 && (parsed < minV || parsed > maxV))) {
                        if (toast != null) {
                            toast.show("err", "数值需为 0（厂商策略）或 " + minV + "–" + maxV + " mV");
                        }
                        return;
                    }
                    String targetKey = (isFvPair && syncBoth[0]) ? "fv_both" : paramKey;
                    if (onApply != null) onApply.onApply(targetKey, parsed);
                })
                .show();
    }

    public static void showBatchCustomDialog(Activity ctx, ThemePalette pal, Map<String, String> st,
                                             BatchApplyCallback onApply, ToastCallback toast) {
        int curTerm = UiKit.parseIntOr(st != null ? st.get("bu_ovr_term") : null, 0);
        int curShut = UiKit.parseIntOr(st != null ? st.get("bu_ovr_shut") : null, 0);
        int curFvMax = UiKit.parseIntOr(st != null ? st.get("bu_ovr_fv_max") : null, 0);
        int curFvMin = UiKit.parseIntOr(st != null ? st.get("bu_ovr_fv_min") : null, 0);
        int curDd = UiKit.parseIntOr(st != null ? st.get("bu_dec_delta") : null, 0);

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        final EditText etTerm = addBatchField(ctx, pal, wrap, "电量计截止电压", "2500–3500", curTerm, false);
        final EditText etShut = addBatchField(ctx, pal, wrap, "软件关机电压", "2500–3500", curShut, false);
        final EditText etFvMax = addBatchField(ctx, pal, wrap, "浮充电压上限", "4100–4550", curFvMax, false);
        final EditText etFvMin = addBatchField(ctx, pal, wrap, "浮充电压下限", "4100–4550", curFvMin, false);
        final EditText etDd = addBatchField(ctx, pal, wrap, "浮充降压修正", "0–100", curDd, true);

        // Quick fill bar
        LinearLayout qRow = new LinearLayout(ctx);
        qRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qrLp.topMargin = UiKit.dp(ctx, 8);

        TextView fillStd = buildChipBtn(ctx, pal, "填入标准 (2850/2800/4520)", false);
        fillStd.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            etTerm.setText("2850");
            etShut.setText("2800");
            etFvMax.setText("4520");
            etFvMin.setText("0");
            etDd.setText("0");
        });
        TextView fillZero = buildChipBtn(ctx, pal, "全部清零", false);
        fillZero.setOnClickListener(v -> {
            MotionFx.hapticTick(v);
            etTerm.setText("0");
            etShut.setText("0");
            etFvMax.setText("0");
            etFvMin.setText("0");
            etDd.setText("0");
        });
        LinearLayout.LayoutParams q1Lp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 34), 1.6f);
        q1Lp.rightMargin = UiKit.dp(ctx, 6);
        qRow.addView(fillStd, q1Lp);
        qRow.addView(fillZero, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 34), 1f));
        wrap.addView(qRow, qrLp);

        OnePpsDialog.of(ctx, pal)
                .badge("0 = 厂商策略 · 留空保持原厂", OnePpsDialog.TONE_ACCENT)
                .title("自定义解容参数")
                .customView(wrap)
                .bullet("稳妥参考：截止/关机 ≥ 2850 mV，浮充上下限 ≤ 4525 mV", OnePpsDialog.TONE_AMBER)
                .negative("取消", null)
                .positive("应用自定义", () -> {
                    int t = parseOrZero(etTerm);
                    int s = parseOrZero(etShut);
                    int fx = parseOrZero(etFvMax);
                    int fn = parseOrZero(etFvMin);
                    int dd = parseOrZero(etDd);
                    if (!validRange(t, 2500, 3500) || !validRange(s, 2500, 3500)
                            || !validRange(fx, 4100, 4550) || !validRange(fn, 4100, 4550)
                            || dd < 0 || dd > 100) {
                        if (toast != null) {
                            toast.show("err", "参数超出安全范围（截止/关机 2500–3500，浮充 4100–4550，降压 0–100）");
                        }
                        return;
                    }
                    if (onApply != null) onApply.onApply(t, s, fx, fn, dd);
                })
                .show();
    }

    public static void confirmClearDeepCounts(Activity ctx, ThemePalette pal, int count, Runnable onConfirm) {
        OnePpsDialog.of(ctx, pal)
                .badge("BQ28Z610 · 0x004A", OnePpsDialog.TONE_AMBER)
                .title("重置深放计数")
                .message("将电量计当前深放计数（" + count + " 次）归零，降低 ColorOS 阶梯锁容触发等级。")
                .negative("取消", null)
                .positive("确认清零", onConfirm)
                .show();
    }

    private static EditText addBatchField(Activity ctx, ThemePalette pal, LinearLayout parent,
                                          String label, String rangeHint, int curVal, boolean last) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 4), UiKit.dp(ctx, 12), UiKit.dp(ctx, 4));
        row.setBackground(UiKit.roundedBox(ctx, pal.inset, 11));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!last) rLp.bottomMargin = UiKit.dp(ctx, 7);

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(pal.ink);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        EditText et = new EditText(ctx);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(Math.max(0, curVal)));
        et.setHint(rangeHint);
        et.setTextColor(pal.ink);
        et.setHintTextColor(pal.muted);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        et.setTypeface(Typeface.DEFAULT_BOLD);
        et.setFontFeatureSettings("tnum");
        et.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        et.setBackground(null);
        et.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 6), UiKit.dp(ctx, 6), UiKit.dp(ctx, 6));
        row.addView(et, new LinearLayout.LayoutParams(UiKit.dp(ctx, 84), ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView u = new TextView(ctx);
        u.setText("mV");
        u.setTextColor(pal.muted);
        u.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        u.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(u);

        parent.addView(row, rLp);
        return et;
    }

    private static TextView buildChipBtn(Activity ctx, ThemePalette pal, String text, boolean primary) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(primary ? Color.WHITE : pal.accent);
        tv.setBackground(UiKit.roundedBox(ctx, primary ? pal.blue : pal.tint, 10));
        MotionFx.attachPressFeedback(tv, 0.95f);
        return tv;
    }

    private static int parseOrZero(EditText et) {
        String s = et.getText().toString().trim();
        if (s.isEmpty()) return 0;
        return UiKit.parseIntOr(s, -1);
    }

    private static boolean validRange(int v, int min, int max) {
        return v == 0 || (v >= min && v <= max);
    }
}
