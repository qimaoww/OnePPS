package io.github.qimaoww.onepps.ui.dialog;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Map;

import io.github.qimaoww.onepps.core.DiagnosticExporter;
import io.github.qimaoww.onepps.core.RootShell;
import io.github.qimaoww.onepps.core.UpdateChecker;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.home.DtboState;
import io.github.qimaoww.onepps.ui.theme.MotionFx;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;
import io.github.qimaoww.onepps.ui.widget.NativeSwitch;

/**
 * Centralized modal dialog builders for OnePPS MainActivity (all rendered through OnePpsDialog).
 */
public final class MainDialogs {
    private MainDialogs() {}

    public interface ToastFn {
        void show(String type, String msg);
    }

    public interface StringCallback {
        void accept(String value);
    }

    public interface IntCallback {
        void accept(int value);
    }

    public interface BoolCallback {
        void accept(boolean value);
    }

    public interface DtboActionCallback {
        void run(String action, String arg, String phaseMsg, String okMsg);
    }

    public static final class LogsHolder {
        public final TextView output;
        public final ScrollView scroll;
        public LogsHolder(TextView output, ScrollView scroll) {
            this.output = output;
            this.scroll = scroll;
        }
    }

    public static void showPpsHelp(Activity ctx, ThemePalette pal, String powerMode, boolean capDtbo) {
        if ("slider".equals(powerMode)) {
            OnePpsDialog.of(ctx, pal)
                    .title("动态模式")
                    .tagRow("功率调节", OnePpsDialog.TONE_ACCENT, "18–55W 内存热切，不写分区，重启还原")
                    .tagRow("充电加速", OnePpsDialog.TONE_AMBER, "COOL_DOWN=0 且亮屏不降流，保留原厂保护")
                    .divider()
                    .bullet("开机自启自带异常熔断保护", OnePpsDialog.TONE_GREEN)
                    .positive("知道了", null)
                    .show();
            return;
        }

        OnePpsDialog dlg = OnePpsDialog.of(ctx, pal)
                .title(capDtbo ? "PPS 模式" : "动态模式")
                .tagRow("关闭", OnePpsDialog.TONE_DEFAULT, "4.46V 原厂曲线与温控")
                .tagRow("均衡加速", OnePpsDialog.TONE_AMBER, "4.565V 冰川曲线 · 亮屏不降流 · 41°C 温控")
                .tagRow("极速", OnePpsDialog.TONE_DANGER, "4.570V 满血 · 拦截 FCL · 44–47°C 温控")
                .divider()
                .bullet("内存热切不写分区，拔线切换，重启还原", OnePpsDialog.TONE_ACCENT)
                .bullet("全档位保留高温与 4.585V 硬件保护，自启自带熔断", OnePpsDialog.TONE_GREEN);

        if (capDtbo) {
            dlg.divider()
                    .tagRow("DTBO", OnePpsDialog.TONE_ACCENT, "仅写活动槽位并保留 AVB，重启生效；与动态互斥");
        }
        dlg.positive("知道了", null).show();
    }

    public static void showUfcsHelp(Activity ctx, ThemePalette pal) {
        OnePpsDialog.of(ctx, pal)
                .title("UFCS 协议")
                .tagRow("关闭 UFCS", OnePpsDialog.TONE_ACCENT, "立即生效不写分区，关掉恢复默认")
                .tagRow("重启保持", OnePpsDialog.TONE_DEFAULT, "下次开机自动维持关闭")
                .divider()
                .bullet("关闭后不保证切至 PPS，部分充电器功率可能下降", OnePpsDialog.TONE_AMBER)
                .positive("知道了", null)
                .show();
    }

    public static void showRescueDialog(Activity ctx, ThemePalette pal, ToastFn toast) {
        final String cmds = "sh /data/adb/PJX110_PPS_KSU/rescue/restore_stock.sh check last\n"
                + "sh /data/adb/PJX110_PPS_KSU/rescue/restore_stock.sh restore last";
        OnePpsDialog.of(ctx, pal)
                .title("启动失败恢复")
                .message("Recovery 挂载 /data 后先 check 再 restore（卸载模块不撤销 DTBO）：")
                .codeBlock(cmds)
                .negative("复制命令", () -> {
                    ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("OnePPS Rescue", cmds));
                        if (toast != null) toast.show("ok", "救援命令已复制");
                    }
                })
                .positive("知道了", null)
                .show();
    }

    public static void showChannelDialog(Activity ctx, ThemePalette pal, String curMode, StringCallback onSelected) {
        final Dialog[] holder = new Dialog[1];
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);

        final String[][] items = new String[][]{
                {RootShell.CHANNEL_AUTO, "自动选择", "优先 KSU 联动，否则独立 Root"},
                {RootShell.CHANNEL_KSU, "KSU 联动", "由 KSU 模块接管，支持 DTBO"},
                {RootShell.CHANNEL_ROOT, "独立 Root", "独立配置与驱动，自动关 KSU 自启"}
        };

        for (int i = 0; i < items.length; i++) {
            final String mode = items[i][0];
            final String title = items[i][1];
            final String sub = items[i][2];
            final boolean active = mode.equals(curMode);

            LinearLayout opt = new LinearLayout(ctx);
            opt.setOrientation(LinearLayout.HORIZONTAL);
            opt.setGravity(Gravity.CENTER_VERTICAL);
            opt.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
            opt.setBackground(active
                    ? UiKit.roundedStrokeBox(ctx, pal.tint, pal.blue, 14, 1.5f)
                    : UiKit.roundedBox(ctx, pal.inset, 14));

            LinearLayout texts = new LinearLayout(ctx);
            texts.setOrientation(LinearLayout.VERTICAL);

            TextView tvTitle = new TextView(ctx);
            tvTitle.setText(title);
            tvTitle.setTextColor(active ? pal.accent : pal.ink);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            texts.addView(tvTitle);

            TextView tvSub = new TextView(ctx);
            tvSub.setText(sub);
            tvSub.setTextColor(pal.muted);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            tvSub.setSingleLine(true);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = UiKit.dp(ctx, 3);
            texts.addView(tvSub, subLp);

            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (active) tLp.rightMargin = UiKit.dp(ctx, 10);
            opt.addView(texts, tLp);

            if (active) {
                TextView pill = new TextView(ctx);
                pill.setText("当前");
                pill.setTextColor(Color.WHITE);
                pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                pill.setTypeface(Typeface.DEFAULT_BOLD);
                pill.setGravity(Gravity.CENTER);
                pill.setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 4), UiKit.dp(ctx, 10), UiKit.dp(ctx, 4));
                pill.setBackground(UiKit.roundedBox(ctx, pal.blue, 11));
                opt.addView(pill, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            opt.setOnClickListener(v -> {
                MotionFx.hapticTick(v);
                if (holder[0] != null) holder[0].dismiss();
                if (onSelected != null) onSelected.accept(mode);
            });
            MotionFx.attachPressFeedback(opt, 0.97f);

            LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < items.length - 1) oLp.bottomMargin = UiKit.dp(ctx, 10);
            list.addView(opt, oLp);
        }

        holder[0] = OnePpsDialog.of(ctx, pal)
                .title("运行通道")
                .customView(list)
                .negative("取消", null)
                .show();
    }

    public static void showColorOsUnfreezeDialog(Activity ctx, ThemePalette pal, Runnable onOpenPowerSettings) {
        OnePpsDialog.of(ctx, pal)
                .title("防止 ColorOS 息屏冻结")
                .bullet("ColorOS 墓碑会在退后台 5 秒后冻结进程，导致息屏断数据", OnePpsDialog.TONE_AMBER)
                .bullet("在应用详情进入「耗电管理 → 完全允许后台行为」即可彻底解除", OnePpsDialog.TONE_ACCENT)
                .negative("稍后", null)
                .positive("前往设置", onOpenPowerSettings)
                .show();
    }

    public static void showArchiveLimitDialog(Activity ctx, ThemePalette pal, int current, IntCallback onSave) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout presets = new LinearLayout(ctx);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = UiKit.dp(ctx, 10);

        LinearLayout inputRow = new LinearLayout(ctx);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 2), UiKit.dp(ctx, 14), UiKit.dp(ctx, 2));
        inputRow.setBackground(UiKit.roundedBox(ctx, pal.inset, 12));

        final EditText input = new EditText(ctx);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(current));
        input.setSelection(input.getText().length());
        input.setTextColor(pal.ink);
        input.setHintTextColor(pal.muted);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        input.setTypeface(Typeface.DEFAULT_BOLD);
        input.setFontFeatureSettings("tnum");
        input.setBackground(null);
        input.setPadding(0, UiKit.dp(ctx, 10), UiKit.dp(ctx, 8), UiKit.dp(ctx, 10));
        inputRow.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView unit = new TextView(ctx);
        unit.setText("次");
        unit.setTextColor(pal.muted);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        unit.setTypeface(Typeface.DEFAULT_BOLD);
        inputRow.addView(unit);

        final int[] vals = {10, 20, 30, 50, 100};
        final TextView[] chips = new TextView[vals.length];
        for (int i = 0; i < vals.length; i++) {
            final int val = vals[i];
            TextView c = new TextView(ctx);
            c.setText(String.valueOf(val));
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            c.setTypeface(Typeface.DEFAULT_BOLD);
            c.setFontFeatureSettings("tnum");
            c.setGravity(Gravity.CENTER);
            boolean sel = (val == current);
            c.setTextColor(sel ? Color.WHITE : pal.accent);
            c.setBackground(UiKit.roundedBox(ctx, sel ? pal.blue : pal.tint, 10));
            c.setOnClickListener(v -> {
                input.setText(String.valueOf(val));
                input.setSelection(input.getText().length());
                for (int j = 0; j < chips.length; j++) {
                    boolean active = (vals[j] == val);
                    chips[j].setTextColor(active ? Color.WHITE : pal.accent);
                    chips[j].setBackground(UiKit.roundedBox(ctx, active ? pal.blue : pal.tint, 10));
                }
            });
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 36), 1f);
            if (i > 0) cLp.leftMargin = UiKit.dp(ctx, 6);
            presets.addView(c, cLp);
            chips[i] = c;
        }
        wrap.addView(presets, prLp);
        wrap.addView(inputRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        OnePpsDialog.of(ctx, pal)
                .title("历史存档上限")
                .subtitle("1–200 次，超出自动淘汰最早记录")
                .customView(wrap)
                .negative("取消", null)
                .positive("保存", () -> {
                    int parsed = UiKit.parseIntOr(input.getText().toString().trim(), current);
                    int clamped = Math.max(ChargeArchiveStore.MIN_MAX_ARCHIVES,
                            Math.min(ChargeArchiveStore.MAX_MAX_ARCHIVES, parsed));
                    if (onSave != null) onSave.accept(clamped);
                })
                .show();
    }

    public static void showDtboInfoDialog(Activity ctx, ThemePalette pal, Map<String, String> lastDtbo,
                                          DtboState lastDtboState, boolean dtboBusy,
                                          Runnable onFetchSilent, Runnable onRescue, Runnable onGoDtboPane) {
        OnePpsDialog dlg = OnePpsDialog.of(ctx, pal).title("DTBO 管理");
        if (lastDtbo != null && lastDtboState != null) {
            String fam = !UiKit.isEmpty(lastDtbo.get("dtbo_family")) ? lastDtbo.get("dtbo_family") : "—";
            String sl = !UiKit.isEmpty(lastDtbo.get("slot")) ? lastDtbo.get("slot") : "—";
            boolean conflict = "1".equals(lastDtbo.get("trusted_slot_conflict"));
            String sha = lastDtbo.get("sha256");
            String shortSha = (sha != null && sha.length() >= 16)
                    ? (sha.substring(0, 8) + "…" + sha.substring(sha.length() - 7)) : "—";
            boolean rOk = "1".equals(lastDtbo.get("rescue_ready"));
            String lastWr = lastDtbo.get("rescue_last_written_slot");
            String rTxt = rOk ? "已验证" : "写入前生成";
            if (!UiKit.isEmpty(lastWr) && !"none".equals(lastWr)) rTxt += "（槽位 " + lastWr + "）";

            dlg.tagRow("固件槽位", OnePpsDialog.TONE_DEFAULT, fam + " · 槽位 " + sl)
                    .tagRow("管理模式", conflict ? OnePpsDialog.TONE_DANGER : OnePpsDialog.TONE_GREEN,
                            lastDtboState.modeLabel() + (conflict ? " · 槽位冲突" : " · 校验一致"))
                    .tagRow("SHA256", OnePpsDialog.TONE_DEFAULT, shortSha)
                    .tagRow("救援快照", rOk ? OnePpsDialog.TONE_GREEN : OnePpsDialog.TONE_AMBER, rTxt);
        } else {
            dlg.message(dtboBusy ? "正在校验 DTBO 状态…" : "点击下方进入充电页 DTBO 面板进行校验与管理。");
            if (!dtboBusy && onFetchSilent != null) onFetchSilent.run();
        }
        dlg.negative("启动失败恢复", onRescue)
                .positive("前往 DTBO 面板", onGoDtboPane)
                .show();
    }

    public static LogsHolder showLogsDialog(Activity ctx, ThemePalette pal, String initialLogs,
                                            Runnable onCopy, Runnable onRefresh, Runnable onDismiss) {
        ScrollView sv = new ScrollView(ctx);
        sv.setBackground(UiKit.roundedBox(ctx, pal.logBg, 12));
        sv.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 10));
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 240)));

        TextView tv = new TextView(ctx);
        tv.setText((initialLogs == null || initialLogs.isEmpty()) ? "正在读取运行日志…" : initialLogs);
        tv.setTextColor(pal.muted);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setLineSpacing(UiKit.dp(ctx, 3), 1.0f);
        tv.setTextIsSelectable(true);
        sv.addView(tv);

        Dialog dlg = OnePpsDialog.of(ctx, pal)
                .title("运行日志")
                .customView(sv)
                .negative("关闭", null)
                .positive("复制日志", onCopy)
                .tertiary("刷新日志", onRefresh)
                .show();
        dlg.setOnDismissListener(d -> {
            if (onDismiss != null) onDismiss.run();
        });
        return new LogsHolder(tv, sv);
    }

    public static void showDiagConfirmDialog(Activity ctx, ThemePalette pal, BoolCallback onStart) {
        final boolean[] includeCurves = new boolean[]{true};

        LinearLayout curveCard = new LinearLayout(ctx);
        curveCard.setOrientation(LinearLayout.HORIZONTAL);
        curveCard.setGravity(Gravity.CENTER_VERTICAL);
        curveCard.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
        curveCard.setBackground(UiKit.roundedBox(ctx, pal.inset, 14));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("附带最近充/放电曲线");
        tvTitle.setTextColor(pal.ink);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(tvTitle);

        TextView tvSub = new TextView(ctx);
        tvSub.setText("含实时与最近 2 条归档，便于定位掉功率");
        tvSub.setTextColor(pal.muted);
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.4f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(ctx, 2);
        texts.addView(tvSub, sLp);

        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.rightMargin = UiKit.dp(ctx, 10);
        curveCard.addView(texts, tLp);

        NativeSwitch curveSw = new NativeSwitch(ctx, pal,
                UiKit.dp(ctx, 46), UiKit.dp(ctx, 27), UiKit.dp(ctx, 21), UiKit.dp(ctx, 3), "附带最近充/放电曲线");
        curveSw.setChecked(true);
        View.OnClickListener toggleCurve = v -> {
            MotionFx.hapticTick(v);
            includeCurves[0] = !includeCurves[0];
            curveSw.setChecked(includeCurves[0]);
        };
        curveSw.setOnClickListener(toggleCurve);
        curveCard.setOnClickListener(toggleCurve);
        curveCard.addView(curveSw);

        OnePpsDialog.of(ctx, pal)
                .title("导出诊断包")
                .bullet("采集内核驱动、投票器、dmesg、协议广播与运行日志", OnePpsDialog.TONE_ACCENT)
                .bullet("已自动脱敏，不含序列号、IMEI 或第三方应用信息", OnePpsDialog.TONE_GREEN)
                .customView(curveCard)
                .negative("取消", null)
                .positive("开始采集", () -> {
                    if (onStart != null) onStart.accept(includeCurves[0]);
                })
                .show();
    }

    public static void showDiagResultDialog(Activity ctx, ThemePalette pal, DiagnosticExporter.BundleResult res,
                                            Runnable onSave, Runnable onShare, ToastFn toast) {
        if (res == null) return;
        OnePpsDialog dlg = OnePpsDialog.of(ctx, pal)
                .badge(res.levelLabel + " · " + res.formattedSize(), res.levelTone)
                .title("诊断包已就绪")
                .subtitle(res.fileName);

        int shown = 0;
        for (DiagnosticExporter.Finding f : res.findings) {
            if (shown >= 4) break;
            int tone = f.severity == DiagnosticExporter.SEV_ERR
                    ? OnePpsDialog.TONE_DANGER
                    : (f.severity == DiagnosticExporter.SEV_WARN ? OnePpsDialog.TONE_AMBER : OnePpsDialog.TONE_GREEN);
            dlg.tagRow(f.severityTag(), tone, f.message);
            shown++;
        }

        dlg.negative("保存到下载", onSave)
                .positive("直接分享", onShare)
                .tertiary("复制精简摘要", () -> {
                    ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("OnePPS Diag", res.compactSummaryText));
                        if (toast != null) toast.show("ok", "诊断摘要已复制");
                    }
                })
                .show();
    }

    public static void showUpdateDialog(Activity ctx, ThemePalette pal, UpdateChecker.CheckResult info,
                                        boolean allowIgnore, Runnable onDownload, Runnable onIgnore) {
        if (info == null) return;
        OnePpsDialog dlg = OnePpsDialog.of(ctx, pal)
                .badge(info.currentVersion + " → " + info.latestTag, OnePpsDialog.TONE_ACCENT)
                .title("发现新版本");

        if (info.notes != null && !info.notes.isEmpty()) {
            String[] lines = info.notes.split("\n");
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("【") && line.endsWith("】") && line.length() > 2) {
                    dlg.section(line.substring(1, line.length() - 1));
                } else if (line.startsWith("• ")) {
                    dlg.bullet(line.substring(2).trim(), OnePpsDialog.TONE_ACCENT);
                } else {
                    dlg.bullet(line, OnePpsDialog.TONE_DEFAULT);
                }
            }
        } else {
            dlg.message("新版本已发布，前往下载安装包。");
        }

        dlg.negative("稍后", null).positive("前往下载", onDownload);
        if (allowIgnore) {
            dlg.tertiary("忽略此版本", onIgnore);
        }
        dlg.show();
    }

    public static void showDtboFullDialog(Activity ctx, ThemePalette pal, DtboState st, DtboActionCallback onAction) {
        if (st == null) return;
        if (st.canSelectStatic) {
            boolean needDl = !st.staticComplete && st.staticDownload;
            OnePpsDialog.of(ctx, pal)
                    .title(needDl ? "下载并使用全分区模式" : "使用全分区模式")
                    .message(needDl
                            ? "将从 GitHub 下载当前固件完整镜像集（约 1 MB）并校验 SHA256 与 AVB，不写入分区。"
                            : "校验当前槽原厂/33W/55W 完整镜像，不写入分区。")
                    .negative("取消", null)
                    .positive(needDl ? "下载并启用" : "确认", () -> onAction.run("dtbo_mode", "select_static",
                            needDl ? "正在从 GitHub 下载并校验镜像…" : "正在校验完整镜像…",
                            needDl ? "镜像下载校验完成，已切换全分区模式" : "已切换全分区模式"))
                    .show();
        } else if (st.canPromote) {
            OnePpsDialog.of(ctx, pal)
                    .title("切换全分区模式")
                    .message("重新生成并校验三个完整镜像，不写入分区。")
                    .negative("取消", null)
                    .positive("确认", () -> onAction.run("dtbo_mode", "promote", "正在生成并校验全分区镜像…", "已切换全分区模式"))
                    .show();
        }
    }

    public static void showDtboPatchDialog(Activity ctx, ThemePalette pal, DtboState st, DtboActionCallback onAction) {
        if (st == null) return;
        if (st.canEnable) {
            String msg = (st.otaPatch ? "为 OTA 新原厂 DTBO " : "")
                    + "检测驱动、DTBO 与 AVB 并保存原厂救援快照，不写入分区。";
            OnePpsDialog.of(ctx, pal)
                    .title("启用补丁模式")
                    .message(msg)
                    .negative("取消", null)
                    .positive("启用", () -> onAction.run("dtbo_mode", "enable", "正在检测补丁并备份原厂 DTBO…", "已启用补丁模式"))
                    .show();
        } else if (st.canRecheck) {
            OnePpsDialog.of(ctx, pal)
                    .title("重新检测补丁")
                    .message("重新检测驱动、DTBO 与 AVB，不写入分区。")
                    .negative("取消", null)
                    .positive("检测", () -> onAction.run("dtbo_mode", "recheck", "正在重新检测补丁…", "补丁检测完成"))
                    .show();
        }
    }

    public static void confirmDtboProfile(Activity ctx, ThemePalette pal, DtboState st,
                                          Map<String, String> lastDtbo, String target, Runnable onFlash) {
        if (st == null || !st.canProfile(target)) return;
        boolean stock = "stock".equals(target);
        String pLabel = DtboState.profileLabel(target);
        String slot = (lastDtbo != null && !UiKit.isEmpty(lastDtbo.get("slot"))) ? lastDtbo.get("slot") : "当前";
        String modeStr = "patch".equals(st.mode) ? "补丁模式" : "全分区模式";

        OnePpsDialog dlg = OnePpsDialog.of(ctx, pal)
                .badge(modeStr + " · 槽位 " + slot, stock ? OnePpsDialog.TONE_ACCENT : OnePpsDialog.TONE_DANGER)
                .title(stock ? "恢复原厂 DTBO" : ("写入 " + pLabel + " DTBO"))
                .bullet("仅写活动槽位，保留 AVB 校验与原厂救援快照", OnePpsDialog.TONE_ACCENT)
                .bullet("写入完成后需重启生效", OnePpsDialog.TONE_GREEN);
        if (stock && !st.staticStock && st.staticDownload) {
            dlg.bullet("本地原厂镜像缺失，将自动从 GitHub 下载并校验后恢复", OnePpsDialog.TONE_AMBER);
        }
        if ("pps55".equals(target)) {
            dlg.bullet("55W 需支持 5A PPS 的充电器与线材", OnePpsDialog.TONE_AMBER);
        }
        dlg.negative("取消", null)
                .positive(stock ? "恢复原厂" : "确认写入",
                        stock ? OnePpsDialog.TONE_ACCENT : OnePpsDialog.TONE_DANGER,
                        onFlash)
                .show();
    }

    public static void confirmReboot(Activity ctx, ThemePalette pal, Runnable onReboot) {
        OnePpsDialog.of(ctx, pal)
                .title("立即重启")
                .message("重启后新写入的 DTBO 将立即生效。")
                .negative("稍后", null)
                .positive("立即重启", OnePpsDialog.TONE_DANGER, onReboot)
                .show();
    }

    public static void confirmKoReboot(Activity ctx, ThemePalette pal, String reason, Runnable onReboot) {
        String msg = !UiKit.isEmpty(reason)
                ? (reason + "。\n重启后将释放当前内存驻留驱动，并由所选运行通道独立接管。")
                : "重启后将释放当前内存驻留驱动，并由所选运行通道独立接管。";
        OnePpsDialog.of(ctx, pal)
                .title("重启以生效驱动")
                .message(msg)
                .negative("稍后", null)
                .positive("立即重启", OnePpsDialog.TONE_DANGER, onReboot)
                .show();
    }
}
