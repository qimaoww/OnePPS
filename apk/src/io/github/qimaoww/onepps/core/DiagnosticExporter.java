package io.github.qimaoww.onepps.core;

import io.github.qimaoww.onepps.ChargeMonitorService;
import io.github.qimaoww.onepps.DiagFileProvider;
import io.github.qimaoww.onepps.ui.dialog.OnePpsDialog;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * One-click precision diagnostic bundle collector, rule-based triage engine, and ZIP exporter.
 * Zero external dependencies, zero storage permissions (MediaStore.Downloads + DiagFileProvider).
 */
public final class DiagnosticExporter {
    public static final int SEV_OK = 0;
    public static final int SEV_WARN = 1;
    public static final int SEV_ERR = 2;

    private static final int MAX_CACHED_BUNDLES = 5;
    private static final int MAX_ARCHIVED_CURVES = 2;

    public static final class Finding {
        public final int severity;
        public final String tag;
        public final String message;

        public Finding(int severity, String tag, String message) {
            this.severity = severity;
            this.tag = tag == null ? "" : tag;
            this.message = message == null ? "" : message;
        }

        public String severityTag() {
            if (severity == SEV_ERR) return "异常";
            if (severity == SEV_WARN) return "注意";
            return "正常";
        }

        public String asciiLevel() {
            if (severity == SEV_ERR) return "ERR";
            if (severity == SEV_WARN) return "WARN";
            return "OK";
        }
    }

    public static final class BundleResult {
        public final boolean ok;
        public final String error;
        public final File zipFile;
        public final String fileName;
        public final long sizeBytes;
        public final String levelLabel;
        public final int levelTone;
        public final boolean includeCurves;
        public final int curveFileCount;
        public final List<Finding> findings;
        public final String summaryText;
        public final String compactSummaryText;

        BundleResult(boolean ok, String error, File zipFile, String fileName, long sizeBytes,
                     String levelLabel, int levelTone, boolean includeCurves, int curveFileCount,
                     List<Finding> findings, String summaryText, String compactSummaryText) {
            this.ok = ok;
            this.error = error == null ? "" : error;
            this.zipFile = zipFile;
            this.fileName = fileName == null ? "" : fileName;
            this.sizeBytes = sizeBytes;
            this.levelLabel = levelLabel == null ? "" : levelLabel;
            this.levelTone = levelTone;
            this.includeCurves = includeCurves;
            this.curveFileCount = curveFileCount;
            this.findings = findings != null ? findings : new ArrayList<>();
            this.summaryText = summaryText == null ? "" : summaryText;
            this.compactSummaryText = compactSummaryText == null ? "" : compactSummaryText;
        }

        static BundleResult fail(String err) {
            return new BundleResult(false, err, null, "", 0L, "", OnePpsDialog.TONE_DANGER,
                    false, 0, null, "", "");
        }

        public String formattedSize() {
            if (sizeBytes < 1024L) return sizeBytes + " B";
            double kb = sizeBytes / 1024.0;
            if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", Math.max(1.0, kb));
            return String.format(Locale.US, "%.2f MB", kb / 1024.0);
        }
    }

    public static final class TriageInput {
        public boolean connected;
        public boolean viaDaemon;
        public boolean fullDiagAvailable;
        public boolean oldDaemonDiagUnsupported;
        public boolean keepAliveEnabled;
        public boolean keepAliveRunning;
        public boolean batteryWhitelistOk;
        public boolean colorOsDevice;
        public boolean includeCurves;
        public int curveFileCount;
        public Map<String, String> statusKv = new HashMap<>();
        public Map<String, String> dtboKv = new HashMap<>();
        public Map<String, String> diagMetaKv = new HashMap<>();
        public Map<String, String> driverKv = new HashMap<>();
        public String votablesText = "";
        public int androidPlugged = -1;
        public int oplusTech = -1;
        public long oplusAgeMs = -1L;
    }

    private DiagnosticExporter() {}

    public static BundleResult export(Context ctx, boolean includeCurves) {
        if (ctx == null) return BundleResult.fail("上下文无效");
        Context app = ctx.getApplicationContext();

        String appVer = resolveAppVersion(app);
        long appVerCode = resolveAppVersionCode(app);
        String nowStamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        String nowHuman = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());

        // 1. Probe channels + App/Broadcast telemetry (works even when disconnected!)
        String channelProbe = RootShell.probeChannelSnapshot(app);
        OplusProtocolHelper.BroadcastSnapshot bcast = OplusProtocolHelper.readBroadcastSnapshot(app);

        boolean kaEnabled = ChargeMonitorService.isEnabled(app);
        boolean kaRunning = ChargeMonitorService.isRunning();
        boolean battWl = ChargeMonitorService.isBatteryOptimizationIgnored(app);
        boolean isColorOs = ChargeMonitorService.isColorOsDevice(app);
        long lastSampleMs = ChargeMonitorService.getLastSampleWrittenMs();
        boolean notifPerm = true;
        if (Build.VERSION.SDK_INT >= 33) {
            notifPerm = app.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == PackageManager.PERMISSION_GRANTED;
        }

        // 2. Query status (+ dtbo_status when cap_dtbo=1)
        RootShell.Result stRes = RootShell.callCtl(app, "status", "");
        boolean connected = (stRes != null && stRes.code == 0 && !stRes.stdout.trim().isEmpty());
        boolean viaDaemon = stRes != null && stRes.viaDaemon;
        Map<String, String> statusKv = connected ? RootShell.parseKv(stRes.stdout) : new HashMap<>();
        if (connected) {
            ChargeMonitorService.updateColorOsBgAllowed(statusKv.get("coloros_bg_allow"));
        }

        Map<String, String> dtboKv = new HashMap<>();
        String dtboRaw = "";
        if (connected && "1".equals(statusKv.get("cap_dtbo"))) {
            RootShell.Result dtRes = RootShell.callCtl(app, "dtbo_status", "");
            if (dtRes != null) {
                dtboRaw = dtRes.stdout.trim();
                if (dtRes.code == 0 && !dtboRaw.isEmpty()) {
                    dtboKv = RootShell.parseKv(dtboRaw);
                } else if (!dtRes.stderr.trim().isEmpty()) {
                    dtboRaw = "dtbo_status_rc=" + dtRes.code + "\nstderr=" + dtRes.stderr.trim();
                }
            }
        }

        // 3. Query full kernel diag (auto-degrades cleanly on legacy KSU daemon or disconnected state)
        boolean fullDiag = false;
        boolean oldDaemonNoDiag = false;
        Map<String, String> diagSections = new HashMap<>();
        String fallbackLogs = "";
        String diagErrNote = "";

        if (connected) {
            RootShell.Result diagRes = RootShell.callCtl(app, "diag", "");
            if (diagRes != null && diagRes.code == 0 && diagRes.stdout.contains("=== DIAG_META ===")) {
                fullDiag = true;
                viaDaemon = diagRes.viaDaemon;
                diagSections = splitDiagSections(diagRes.stdout);
            } else {
                if (diagRes != null && diagRes.code == RootShell.ERR_DAEMON_DIAG_UNSUPPORTED) {
                    oldDaemonNoDiag = true;
                }
                if (diagRes != null) {
                    diagErrNote = "diag_rc=" + diagRes.code + " stderr=" + diagRes.stderr.trim();
                }
                RootShell.Result logRes = RootShell.callCtl(app, "logs", "");
                if (logRes != null) {
                    fallbackLogs = !logRes.stdout.trim().isEmpty() ? logRes.stdout.trim() : logRes.stderr.trim();
                }
            }
        }

        Map<String, String> diagMetaKv = RootShell.parseKv(diagSections.get("DIAG_META"));
        Map<String, String> driverKv = RootShell.parseKv(diagSections.get("DIAG_KERNEL_DRIVER"));
        String votablesText = safeStr(diagSections.get("DIAG_VOTABLES"));
        String powerSysfsText = safeStr(diagSections.get("DIAG_POWER_SYSFS"));
        String kernelDriverText = safeStr(diagSections.get("DIAG_KERNEL_DRIVER"));
        String dmesgText = safeStr(diagSections.get("DIAG_DMESG"));
        String runtimeLogText = safeStr(diagSections.get("DIAG_RUNTIME_LOG"));

        // 4. Collect own-process logcat (strictly scoped to our PID; zero other-app privacy data)
        String appLogcat = collectOwnLogcat();

        // 5. Collect optional recent charge/discharge curve files
        Map<String, byte[]> curveEntries = new LinkedHashMap<>();
        if (includeCurves) {
            collectRecentCurveFiles(app, curveEntries);
        }

        // 6. Run deterministic auto-triage rules
        TriageInput ti = new TriageInput();
        ti.connected = connected;
        ti.viaDaemon = viaDaemon;
        ti.fullDiagAvailable = fullDiag;
        ti.oldDaemonDiagUnsupported = oldDaemonNoDiag;
        ti.keepAliveEnabled = kaEnabled;
        ti.keepAliveRunning = kaRunning;
        ti.batteryWhitelistOk = battWl;
        ti.colorOsDevice = isColorOs;
        ti.includeCurves = includeCurves;
        ti.curveFileCount = curveEntries.size();
        ti.statusKv = statusKv;
        ti.dtboKv = dtboKv;
        ti.diagMetaKv = diagMetaKv;
        ti.driverKv = driverKv;
        ti.votablesText = votablesText;
        ti.androidPlugged = bcast.androidPlugged;
        ti.oplusTech = bcast.oplusTech;
        ti.oplusAgeMs = bcast.oplusAgeMs;

        List<Finding> findings = analyzeFindings(ti);

        String levelLabel;
        int levelTone;
        if (fullDiag) {
            levelLabel = "完整内核诊断";
            levelTone = OnePpsDialog.TONE_GREEN;
        } else if (connected) {
            levelLabel = "KSU 基础诊断";
            levelTone = OnePpsDialog.TONE_AMBER;
        } else {
            levelLabel = "应用层诊断";
            levelTone = OnePpsDialog.TONE_ACCENT;
        }

        // Build 01_app_and_protocol.txt
        OplusProtocolHelper.Telemetry parsedTel = connected ? OplusProtocolHelper.parse(app, statusKv) : null;
        String appProtoText = buildAppAndProtocolReport(
                nowHuman, appVer, appVerCode, channelProbe,
                kaEnabled, kaRunning, battWl, isColorOs, notifPerm, lastSampleMs,
                bcast, parsedTel, connected, viaDaemon, stRes);

        // Build 02_status_raw.txt
        StringBuilder statusRawSb = new StringBuilder();
        statusRawSb.append("=== status (rc=").append(stRes != null ? stRes.code : -1)
                .append(", viaDaemon=").append(viaDaemon).append(") ===\n");
        if (stRes != null && !stRes.stdout.trim().isEmpty()) {
            statusRawSb.append(stRes.stdout.trim()).append('\n');
        } else {
            statusRawSb.append("(empty)\n");
            if (stRes != null && !stRes.stderr.trim().isEmpty()) {
                statusRawSb.append("stderr=").append(stRes.stderr.trim()).append('\n');
            }
        }
        if (!dtboRaw.isEmpty()) {
            statusRawSb.append("\n=== dtbo_status ===\n").append(dtboRaw).append('\n');
        }

        // Build 03_votables_sysfs.txt
        String votablesFileText;
        if (fullDiag) {
            votablesFileText = "=== DIAG_META ===\n" + safeStr(diagSections.get("DIAG_META"))
                    + "\n\n=== DIAG_VOTABLES ===\n" + votablesText
                    + "\n\n=== DIAG_POWER_SYSFS ===\n" + powerSysfsText + "\n";
        } else {
            votablesFileText = "Unavailable (" + levelLabel + ").\n"
                    + (oldDaemonNoDiag
                    ? "Installed KSU daemon predates read-only 'diag' action (upgrade PJX110-PPS-KSU to v1.3.0-rc13+ or grant Root).\n"
                    : (diagErrNote.isEmpty() ? "Channel disconnected.\n" : (diagErrNote + "\n")));
        }

        // Build 04_kernel_driver.txt
        String driverFileText = fullDiag
                ? ("=== DIAG_KERNEL_DRIVER ===\n" + kernelDriverText + "\n")
                : ("Unavailable (" + levelLabel + ").\n" + diagErrNote + "\n");

        // Build 05_kernel_dmesg.txt
        String dmesgFileText;
        if (fullDiag) {
            dmesgFileText = "=== DIAG_DMESG ===\n" + dmesgText
                    + "\n\n=== DIAG_RUNTIME_LOG ===\n" + runtimeLogText + "\n";
        } else if (!fallbackLogs.isEmpty()) {
            dmesgFileText = "=== FALLBACK logs ===\n" + fallbackLogs + "\n";
        } else {
            dmesgFileText = "(no kernel logs collected)\n";
        }

        // Build 00_summary.txt & compact clipboard summary
        String modelTag = sanitizeModelTag(
                !isEmpty(statusKv.get("model")) ? statusKv.get("model") : Build.MODEL);
        String fileName = "OnePPS_diag_" + modelTag + "_" + nowStamp + ".zip";
        String summaryText = buildSummaryReport(
                nowHuman, fileName, appVer, appVerCode, levelLabel,
                ti, parsedTel, findings, includeCurves, curveEntries.size());
        String compactSummary = buildCompactSummary(
                appVer, levelLabel, modelTag, ti, parsedTel, findings);

        // 7. Write ZIP into cache/diag/
        File diagDir = new File(app.getCacheDir(), "diag");
        if (!diagDir.exists() && !diagDir.mkdirs()) {
            return BundleResult.fail("无法创建诊断缓存目录");
        }
        pruneOldBundles(diagDir, MAX_CACHED_BUNDLES - 1);

        File outZip = new File(diagDir, fileName);
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outZip))) {
            zos.setLevel(6);
            writeZipText(zos, "00_summary.txt", summaryText);
            writeZipText(zos, "01_app_and_protocol.txt", appProtoText);
            writeZipText(zos, "02_status_raw.txt", statusRawSb.toString());
            writeZipText(zos, "03_votables_sysfs.txt", votablesFileText);
            writeZipText(zos, "04_kernel_driver.txt", driverFileText);
            writeZipText(zos, "05_kernel_dmesg.txt", dmesgFileText);
            writeZipText(zos, "06_app_logcat.txt", appLogcat);
            for (Map.Entry<String, byte[]> e : curveEntries.entrySet()) {
                writeZipBytes(zos, "07_curves/" + e.getKey(), e.getValue());
            }
            zos.finish();
        } catch (IOException e) {
            return BundleResult.fail("打包诊断文件失败：" + e.getMessage());
        }

        return new BundleResult(true, "", outZip, fileName, outZip.length(),
                levelLabel, levelTone, includeCurves, curveEntries.size(),
                findings, summaryText, compactSummary);
    }

    /**
     * Pure deterministic section splitter for shell `diag` output.
     */
    public static Map<String, String> splitDiagSections(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        String current = null;
        StringBuilder buf = new StringBuilder();
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            if (line.startsWith("=== ") && line.endsWith(" ===") && line.length() > 8) {
                if (current != null) {
                    out.put(current, buf.toString().trim());
                }
                current = line.substring(4, line.length() - 4).trim();
                buf.setLength(0);
            } else if (current != null) {
                if (buf.length() > 0) buf.append('\n');
                buf.append(line);
            }
        }
        if (current != null) {
            out.put(current, buf.toString().trim());
        }
        return out;
    }

    /**
     * Pure deterministic rule-based triage engine for fast root-cause pinpointing.
     * Independently unit-testable on desktop JVM without Android runtime.
     */
    public static List<Finding> analyzeFindings(TriageInput ti) {
        List<Finding> list = new ArrayList<>();
        if (ti == null) return list;

        Map<String, String> st = ti.statusKv != null ? ti.statusKv : new HashMap<>();
        Map<String, String> dt = ti.dtboKv != null ? ti.dtboKv : new HashMap<>();
        Map<String, String> meta = ti.diagMetaKv != null ? ti.diagMetaKv : new HashMap<>();
        Map<String, String> drv = ti.driverKv != null ? ti.driverKv : new HashMap<>();

        if (!ti.connected) {
            list.add(new Finding(SEV_ERR, "通道", "未连接 KSU 模块或 Root，仅导出应用层与广播诊断"));
            return list;
        }

        // 1. Legacy KSU module / degraded diag
        String modVer = safeStr(st.get("mod_version"));
        if (modVer.contains("需升级")) {
            list.add(new Finding(SEV_ERR, "模块", "检测到旧版 KSU 模块 (" + modVer + ")，请升级并重启"));
        } else if (ti.oldDaemonDiagUnsupported) {
            list.add(new Finding(SEV_WARN, "模块", "当前 KSU 模块未支持完整 diag 指令，升级至 rc13+ 可通过 KSU 联动完整采集"));
        }

        // 2. Kernel .ko version / channel / symbol checks
        boolean loaded = "1".equals(st.get("loaded"));
        boolean koNeedReboot = "1".equals(st.get("ko_need_reboot"));
        boolean koLatest = !"0".equals(st.get("ko_is_latest"));
        boolean koChanMatch = !"0".equals(st.get("ko_channel_match"));
        String koReason = safeStr(st.get("ko_reboot_reason"));
        String ksymDelta = safeStr(drv.get("kallsyms_boost_delta"));
        if ("0xd8".equalsIgnoreCase(ksymDelta)) {
            list.add(new Finding(SEV_ERR, "驱动", "内核内存仍驻留旧版 rc5 驱动 (delta=0xd8)，需重启后生效新版"));
        } else if (koNeedReboot || !koLatest || !koChanMatch) {
            String msg = !koReason.isEmpty() ? koReason : "内存驱动与当前版本/通道不一致，建议重启生效最新";
            list.add(new Finding(SEV_WARN, "驱动", msg));
        }

        // 3. Firmware / oplus_chg_v2.ko compatibility
        boolean capPps = "1".equals(st.get("cap_pps"));
        boolean koOk = "1".equals(st.get("ko_supported"));
        String drvMatch = safeStr(drv.get("oplus_chg_v2_profile_match"));
        String drvSha = safeStr(drv.get("oplus_chg_v2_sha256"));
        if (capPps && (!koOk || "UNMATCHED".equals(drvMatch))) {
            String shortSha = drvSha.length() >= 12 ? drvSha.substring(0, 12) : drvSha;
            String ota = !isEmpty(st.get("ota_ver")) ? st.get("ota_ver") : safeStr(meta.get("ota_ver"));
            String extra = (!shortSha.isEmpty() ? (" sha=" + shortSha) : "")
                    + (!ota.isEmpty() ? (" ota=" + ota) : "");
            list.add(new Finding(SEV_ERR, "适配", "当前固件驱动未在适配表中" + extra));
        }

        // 4. DTBO mutual exclusion & slot conflict
        if ("1".equals(st.get("dtbo_active"))) {
            list.add(new Finding(SEV_WARN, "DTBO", "当前运行 DTBO 模式，与动态模式互斥"));
        }
        if ("1".equals(dt.get("trusted_slot_conflict"))) {
            list.add(new Finding(SEV_ERR, "DTBO", "活动槽位来源冲突，已禁止 DTBO 写入"));
        }

        // 5. Boot fuse / deferred boot
        if ("1".equals(st.get("fuse_tripped"))) {
            list.add(new Finding(SEV_ERR, "熔断", "开机加载保护熔断已触发，自启已自动停用"));
        } else if ("1".equals(st.get("boot_deferred"))) {
            list.add(new Finding(SEV_WARN, "自启", "开机时处于快充，正等待拔线后自动加载动态驱动"));
        }

        // 6. Votable throttling inspection (PPS_CURR / PPS_DISABLE / COOL_DOWN / WIRED_CHARGING_DISABLE)
        if (!isEmpty(ti.votablesText)) {
            analyzeVotables(ti.votablesText, st, list);
        } else {
            String cdVal = safeStr(st.get("cooldown_val"));
            String cdVoter = safeStr(st.get("cooldown_voter"));
            int cdInt = parseIntOr(cdVal, 0);
            if (cdInt > 0 && !"PPS_BOOST_VOTER".equals(cdVoter)) {
                list.add(new Finding(SEV_WARN, "温控", "COOL_DOWN=" + cdInt + " (" + cdVoter + ") 正在限流"));
            }
        }

        // 7. Dual-cell voltage safety
        double c1 = parseCellVolt(st.get("cell1_v"));
        double c2 = parseCellVolt(st.get("cell2_v"));
        if (!Double.isNaN(c1) && !Double.isNaN(c2)) {
            double maxC = Math.max(c1, c2);
            double minC = Math.min(c1, c2);
            int deltaMv = (int) Math.round(Math.abs(c1 - c2) * 1000.0);
            if (maxC >= 4.585) {
                list.add(new Finding(SEV_ERR, "电芯",
                        String.format(Locale.US, "单电芯过压 %.3f V（超 4.585 V 截止保护阈）", maxC)));
            }
            if (deltaMv >= 120) {
                list.add(new Finding(SEV_ERR, "电芯",
                        String.format(Locale.US, "双电芯压差过大 Δ%d mV (%.3f / %.3f V)", deltaMv, c1, c2)));
            }
            if (minC <= 3.150) {
                list.add(new Finding(SEV_WARN, "电芯",
                        String.format(Locale.US, "单电芯偏低 %.3f V，请注意充电", minC)));
            }
        }

        // 8. Broadcast vs kernel sysfs conflict check
        if ("0".equals(st.get("usb_online")) && ti.androidPlugged > 0
                && !"1".equals(st.get("wireless_online"))) {
            list.add(new Finding(SEV_WARN, "广播",
                    "内核 usb_online=0 但 Android 广播 plugged=" + ti.androidPlugged + "（存在状态不同步）"));
        }

        // 9. Keep-alive & ColorOS Hans freezer check
        if (ti.keepAliveEnabled) {
            String freeze = safeStr(meta.get("app_cgroup_freeze"));
            String bgAllow = !isEmpty(meta.get("coloros_bg_allow"))
                    ? meta.get("coloros_bg_allow")
                    : safeStr(st.get("coloros_bg_allow"));
            if ("1".equals(freeze)) {
                list.add(new Finding(SEV_ERR, "保活", "ColorOS Hans 墓碑已冻结进程 (cgroup.freeze=1)，息屏将断数据"));
            } else if (ti.colorOsDevice && "0".equals(bgAllow)) {
                list.add(new Finding(SEV_WARN, "保活", "ColorOS 未开「完全允许后台行为」，退后台/息屏 5 秒会被冻结"));
            }
            if (!ti.batteryWhitelistOk) {
                list.add(new Finding(SEV_WARN, "保活", "未加入系统电池优化白名单，息屏采样可能受限"));
            }
            if (!ti.keepAliveRunning) {
                list.add(new Finding(SEV_WARN, "保活", "后台保活已开启但前台服务未在运行"));
            }
        }

        // 10. Append baseline OK summary entries so summary always carries crisp positive context
        boolean hasErrOrWarn = false;
        for (Finding f : list) {
            if (f.severity >= SEV_WARN) {
                hasErrOrWarn = true;
                break;
            }
        }

        String chanStr = ti.viaDaemon ? "KSU 联动" : ("ksu_linked".equals(st.get("run_mode")) ? "KSU 联动" : "独立 Root");
        String revStr = !isEmpty(st.get("ko_loaded_rev")) && !"0".equals(st.get("ko_loaded_rev"))
                ? ("r" + st.get("ko_loaded_rev")) : "未加载";
        String activeW = safeStr(st.get("active_w"));
        String drvSummary = chanStr + " · 驱动 " + (loaded ? (revStr + " (" + activeW + "W)") : "待命");
        if (!hasErrOrWarn) {
            list.add(new Finding(SEV_OK, "状态", drvSummary + "，未发现异常项"));
        }
        if (!Double.isNaN(c1) && !Double.isNaN(c2)) {
            int deltaMv = (int) Math.round(Math.abs(c1 - c2) * 1000.0);
            String curveSuffix = ti.includeCurves ? (" · 已含 " + ti.curveFileCount + " 份曲线") : "";
            list.add(new Finding(SEV_OK, "电芯",
                    String.format(Locale.US, "%.3f / %.3f V (Δ%dmV)%s", c1, c2, deltaMv, curveSuffix)));
        } else if (ti.includeCurves && ti.curveFileCount > 0) {
            list.add(new Finding(SEV_OK, "曲线", "已附带 " + ti.curveFileCount + " 份实时/归档曲线文件"));
        }
        return list;
    }

    private static final Pattern EFF_PATTERN = Pattern.compile("effective=([^\\s]+).*?\\bv=(-?\\d+)");

    private static void analyzeVotables(String votablesText, Map<String, String> st, List<Finding> out) {
        String current = "";
        int soc = parseIntOr(st != null ? st.get("soc") : null, -1);
        boolean charging = st != null && "Charging".equalsIgnoreCase(st.get("chg_status"));
        String[] lines = votablesText.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("[") && line.endsWith("]") && line.length() > 2) {
                current = line.substring(1, line.length() - 1);
                continue;
            }
            if (!line.contains("effective=")) continue;
            Matcher m = EFF_PATTERN.matcher(line);
            if (!m.find()) continue;
            String voter = m.group(1);
            int val = parseIntOr(m.group(2), 0);

            if ("PPS_CURR".equals(current)) {
                boolean knownThrottle = voter.contains("HIDL") || voter.contains("LED_ON")
                        || voter.contains("THERMAL") || voter.contains("COOL_DOWN")
                        || voter.contains("SHELL_TEMP") || voter.contains("TEMP");
                if (knownThrottle && val > 0 && val < 4500) {
                    out.add(new Finding(SEV_ERR, "限流",
                            "PPS_CURR 正被 " + voter + "=" + val + "mA 限流"));
                }
            } else if ("PPS_DISABLE".equals(current)) {
                boolean normalFullCutoff = (voter.contains("CHG_FULL") || voter.contains("BATT_FULL"))
                        && (!charging || soc >= 90);
                if (val != 0 && !"null".equalsIgnoreCase(voter) && !normalFullCutoff) {
                    out.add(new Finding(SEV_WARN, "协议",
                            "PPS_DISABLE 有效=1 (投票者 " + voter + ")，PPS 当前被禁"));
                }
            } else if ("COOL_DOWN".equals(current)) {
                if (val > 0 && !"PPS_BOOST_VOTER".equals(voter) && !"null".equalsIgnoreCase(voter)) {
                    out.add(new Finding(SEV_WARN, "温控",
                            "COOL_DOWN=" + val + " (" + voter + ") 正在限流"));
                }
            } else if ("WIRED_CHARGING_DISABLE".equals(current) || "CHGING_DISABLE".equals(current)) {
                if (val != 0 && !"null".equalsIgnoreCase(voter)) {
                    out.add(new Finding(SEV_WARN, "充电",
                            current + "=1 (" + voter + ") 正在暂停有线充电"));
                }
            }
        }
    }

    public static Uri saveToDownloads(Context ctx, File zipFile, String displayName) throws IOException {
        if (ctx == null || zipFile == null || !zipFile.isFile()) {
            throw new IOException("诊断包文件不存在");
        }
        ContentResolver cr = ctx.getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Downloads.DISPLAY_NAME, displayName);
        cv.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OnePPS");
            cv.put(MediaStore.Downloads.IS_PENDING, 1);
        }
        Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) {
            throw new IOException("无法创建下载目录条目");
        }
        try (InputStream in = new FileInputStream(zipFile);
             OutputStream out = cr.openOutputStream(uri)) {
            if (out == null) throw new IOException("无法写入下载目录");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
        } catch (IOException e) {
            try { cr.delete(uri, null, null); } catch (Exception ignored) {}
            throw e;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            cr.update(uri, done, null, null);
        }
        return uri;
    }

    public static Intent buildShareIntent(Context ctx, File zipFile, String summaryPreview) {
        Uri uri = DiagFileProvider.uriForFile(ctx, zipFile);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/zip");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_SUBJECT, zipFile.getName());
        if (summaryPreview != null && !summaryPreview.isEmpty()) {
            send.putExtra(Intent.EXTRA_TEXT, summaryPreview);
        }
        send.setClipData(ClipData.newUri(ctx.getContentResolver(), zipFile.getName(), uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return Intent.createChooser(send, "分享 OnePPS 诊断包");
    }

    private static String buildSummaryReport(
            String nowHuman, String fileName, String appVer, long appVerCode, String levelLabel,
            TriageInput ti, OplusProtocolHelper.Telemetry tel, List<Finding> findings,
            boolean includeCurves, int curveCount) {
        Map<String, String> st = ti.statusKv;
        Map<String, String> meta = ti.diagMetaKv;
        StringBuilder sb = new StringBuilder();
        sb.append("========================================\n");
        sb.append("OnePPS Precision Diagnostic Summary\n");
        sb.append("========================================\n");
        sb.append("Privacy: Read-only hardware & charging diagnostics only.\n");
        sb.append("         Excludes serialno, IMEI, MAC, Wi-Fi, accounts, and other apps.\n\n");
        sb.append("Bundle:   ").append(fileName).append('\n');
        sb.append("Time:     ").append(nowHuman).append('\n');
        sb.append("Level:    ").append(levelLabel).append('\n');
        sb.append("App:      OnePPS v").append(appVer).append(" (code=").append(appVerCode)
                .append(", payload=").append(RootShell.PAYLOAD_STAMP).append(")\n");
        sb.append("Device:   ").append(!isEmpty(st.get("model")) ? st.get("model") : Build.MODEL)
                .append(" / ").append(!isEmpty(st.get("device")) ? st.get("device") : Build.DEVICE)
                .append(" (Android ").append(Build.VERSION.RELEASE).append(", SDK ").append(Build.VERSION.SDK_INT).append(")\n");
        if (!isEmpty(st.get("kver"))) {
            sb.append("Kernel:   ").append(st.get("kver")).append('\n');
        }
        String ota = !isEmpty(st.get("ota_ver")) ? st.get("ota_ver") : safeStr(meta.get("ota_ver"));
        if (!ota.isEmpty()) {
            sb.append("OTA:      ").append(ota).append('\n');
        }
        sb.append("Channel:  ").append(ti.connected
                ? (ti.viaDaemon ? "KSU daemon (@onepps_ctl)" : ("ksu_linked".equals(st.get("run_mode")) ? "KSU linked (su)" : "Standalone Root"))
                : "DISCONNECTED").append('\n');
        if (!isEmpty(st.get("mod_version"))) {
            sb.append("KSU Mod:  ").append(st.get("mod_version")).append('\n');
        }
        sb.append("Driver:   loaded=").append(safeStr(st.get("loaded")))
                .append(" src=").append(safeStr(st.get("ko_loaded_source")))
                .append(" rev=").append(safeStr(st.get("ko_loaded_rev")))
                .append("/").append(safeStr(st.get("ko_expected_rev")))
                .append(" active=").append(safeStr(st.get("active_w"))).append("W")
                .append(" boost=").append(safeStr(st.get("active_boost")))
                .append(" pps_first=").append(safeStr(st.get("pps_first"))).append('\n');
        if (tel != null) {
            sb.append("Live:     ").append(tel.stateWord).append(" / ").append(tel.protocolLabel);
            if (!Double.isNaN(tel.powerW)) sb.append(String.format(Locale.US, " %.2fW", tel.powerW));
            if (!Double.isNaN(tel.signedCurrentA)) sb.append(String.format(Locale.US, " %+.3fA", tel.signedCurrentA));
            if (!Double.isNaN(tel.displayBattV)) sb.append(String.format(Locale.US, " %.3fV", tel.displayBattV));
            if (!Double.isNaN(tel.tempC)) sb.append(String.format(Locale.US, " %.1fC", tel.tempC));
            if (tel.soc >= 0) sb.append(" ").append(tel.soc).append('%');
            sb.append('\n');
        }
        sb.append("KeepAlive: enabled=").append(ti.keepAliveEnabled)
                .append(" running=").append(ti.keepAliveRunning)
                .append(" battWhitelist=").append(ti.batteryWhitelistOk)
                .append(" colorosBgAllow=").append(!isEmpty(meta.get("coloros_bg_allow")) ? meta.get("coloros_bg_allow") : safeStr(st.get("coloros_bg_allow")))
                .append(" cgroupFreeze=").append(safeStr(meta.get("app_cgroup_freeze"))).append('\n');
        sb.append("Curves:   ").append(includeCurves ? ("included (" + curveCount + " files)") : "excluded").append('\n');

        sb.append("\n--- Automatic Triage Findings ---\n");
        for (Finding f : findings) {
            sb.append('[').append(f.asciiLevel()).append("][").append(f.tag).append("] ")
                    .append(f.message).append('\n');
        }
        return sb.toString();
    }

    private static String buildCompactSummary(
            String appVer, String levelLabel, String modelTag,
            TriageInput ti, OplusProtocolHelper.Telemetry tel, List<Finding> findings) {
        Map<String, String> st = ti.statusKv;
        StringBuilder sb = new StringBuilder();
        sb.append("【OnePPS 诊断摘要】v").append(appVer).append(" · ").append(levelLabel).append('\n');
        sb.append("机型：").append(modelTag);
        if (!isEmpty(st.get("matched_firmware"))) {
            sb.append(" · ").append(st.get("matched_firmware"));
        } else if (!isEmpty(st.get("kver"))) {
            sb.append(" · ").append(st.get("kver").split("-")[0]);
        }
        if (!isEmpty(st.get("mod_version"))) {
            sb.append(" · 模块 ").append(st.get("mod_version"));
        }
        sb.append('\n');
        if (tel != null) {
            sb.append("实时：").append(tel.stateWord).append('/').append(tel.protocolLabel);
            if (!Double.isNaN(tel.powerW)) sb.append(String.format(Locale.US, " %.1fW", tel.powerW));
            if (!Double.isNaN(tel.signedCurrentA)) sb.append(String.format(Locale.US, " %+.2fA", tel.signedCurrentA));
            if (!Double.isNaN(tel.tempC)) sb.append(String.format(Locale.US, " %.1f°C", tel.tempC));
            if (tel.soc >= 0) sb.append(' ').append(tel.soc).append('%');
            sb.append('\n');
        }
        int shown = 0;
        for (Finding f : findings) {
            if (shown >= 5) break;
            sb.append('[').append(f.severityTag()).append("] ").append(f.tag).append("：").append(f.message).append('\n');
            shown++;
        }
        return sb.toString().trim();
    }

    private static String buildAppAndProtocolReport(
            String nowHuman, String appVer, long appVerCode, String channelProbe,
            boolean kaEnabled, boolean kaRunning, boolean battWl, boolean isColorOs,
            boolean notifPerm, long lastSampleMs,
            OplusProtocolHelper.BroadcastSnapshot bcast, OplusProtocolHelper.Telemetry tel,
            boolean connected, boolean viaDaemon, RootShell.Result stRes) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== APP_INFO ===\n");
        sb.append("timestamp=").append(nowHuman).append('\n');
        sb.append("package=io.github.qimaoww.onepps\n");
        sb.append("version_name=").append(appVer).append('\n');
        sb.append("version_code=").append(appVerCode).append('\n');
        sb.append("android_release=").append(Build.VERSION.RELEASE).append('\n');
        sb.append("android_sdk=").append(Build.VERSION.SDK_INT).append('\n');
        sb.append("brand=").append(Build.BRAND).append('\n');
        sb.append("manufacturer=").append(Build.MANUFACTURER).append('\n');
        sb.append("model=").append(Build.MODEL).append('\n');
        sb.append("device=").append(Build.DEVICE).append('\n');
        sb.append("coloros_detected=").append(isColorOs ? "1" : "0").append('\n');

        sb.append("\n=== CHANNEL_PROBE ===\n");
        sb.append(channelProbe);
        sb.append("status_connected=").append(connected ? "1" : "0").append('\n');
        sb.append("status_via_daemon=").append(viaDaemon ? "1" : "0").append('\n');
        if (stRes != null && stRes.code != 0) {
            sb.append("status_rc=").append(stRes.code).append('\n');
            sb.append("status_stderr=").append(stRes.stderr.trim()).append('\n');
        }

        sb.append("\n=== KEEP_ALIVE_STATE ===\n");
        sb.append("keep_alive_enabled=").append(kaEnabled ? "1" : "0").append('\n');
        sb.append("service_running=").append(kaRunning ? "1" : "0").append('\n');
        sb.append("battery_opt_ignored=").append(battWl ? "1" : "0").append('\n');
        sb.append("post_notifications_granted=").append(notifPerm ? "1" : "0").append('\n');
        sb.append("coloros_bg_allow_cached=").append(ChargeMonitorService.getColorOsBgAllowed()).append('\n');
        sb.append("last_service_sample_age_ms=").append(lastSampleMs > 0 ? (System.currentTimeMillis() - lastSampleMs) : -1).append('\n');

        sb.append("\n=== RAW_ANDROID_AND_OPLUS_BROADCASTS ===\n");
        sb.append(bcast.toDiagText());

        sb.append("\n=== RESOLVED_PROTOCOL_TELEMETRY ===\n");
        if (tel != null) {
            sb.append("charging=").append(tel.charging).append('\n');
            sb.append("stateWord=").append(tel.stateWord).append('\n');
            sb.append("protocolLabel=").append(tel.protocolLabel).append('\n');
            sb.append("shortProtocolLabel=").append(tel.shortProtocolLabel).append('\n');
            sb.append("negotiatedWattage=").append(tel.negotiatedWattage).append('\n');
            sb.append("usbOnline=").append(tel.usbOnline).append(" usbOffline=").append(tel.usbOffline)
                    .append(" wireless=").append(tel.wireless).append('\n');
            sb.append("powerW=").append(tel.powerW).append(" signedCurrentA=").append(tel.signedCurrentA)
                    .append(" displayBattV=").append(tel.displayBattV).append('\n');
            sb.append("cell1=").append(tel.c1).append(" cell2=").append(tel.c2)
                    .append(" usbV=").append(tel.usbV).append(" usbA=").append(tel.usbA).append('\n');
            sb.append("tempC=").append(tel.tempC).append(" soc=").append(tel.soc).append('\n');
            sb.append("activeProfileTag=").append(tel.activeProfileTag).append('\n');
        } else {
            sb.append("(unavailable while disconnected)\n");
        }
        return sb.toString();
    }

    private static String collectOwnLogcat() {
        java.lang.Process p = null;
        try {
            int pid = android.os.Process.myPid();
            ProcessBuilder pb = new ProcessBuilder("logcat", "-d", "-v", "time", "-t", "250", "--pid=" + pid);
            pb.redirectErrorStream(true);
            p = pb.start();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1 && bos.size() < 65536) {
                    bos.write(buf, 0, n);
                }
            }
            p.waitFor();
            String text = new String(bos.toByteArray(), StandardCharsets.UTF_8).trim();
            return text.isEmpty() ? "(no own-process logcat lines)" : text;
        } catch (Exception e) {
            return "(logcat unavailable: " + e.getMessage() + ")";
        } finally {
            if (p != null) p.destroy();
        }
    }

    private static void collectRecentCurveFiles(Context app, Map<String, byte[]> out) {
        File dir = new File(app.getFilesDir(), "charge_archives");
        if (!dir.isDirectory()) return;
        String[] fixed = {"index.json", "live_charge.tsv", "live_discharge.tsv"};
        for (String name : fixed) {
            File f = new File(dir, name);
            if (f.isFile() && f.length() > 0 && f.length() <= 512 * 1024) {
                byte[] raw = readFileBytes(f);
                if (raw != null) out.put(name, raw);
            }
        }
        File[] sessions = dir.listFiles((d, n) -> n.startsWith("session_") && n.endsWith(".tsv"));
        if (sessions != null && sessions.length > 0) {
            Arrays.sort(sessions, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            int added = 0;
            for (File sf : sessions) {
                if (added >= MAX_ARCHIVED_CURVES) break;
                if (sf.isFile() && sf.length() > 0 && sf.length() <= 512 * 1024) {
                    byte[] raw = readFileBytes(sf);
                    if (raw != null) {
                        out.put(sf.getName(), raw);
                        added++;
                    }
                }
            }
        }
    }

    private static byte[] readFileBytes(File f) {
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeZipText(ZipOutputStream zos, String name, String content) throws IOException {
        writeZipBytes(zos, name, safeStr(content).getBytes(StandardCharsets.UTF_8));
    }

    private static void writeZipBytes(ZipOutputStream zos, String name, byte[] bytes) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        zos.putNextEntry(entry);
        if (bytes != null && bytes.length > 0) {
            zos.write(bytes);
        }
        zos.closeEntry();
    }

    private static void pruneOldBundles(File diagDir, int keep) {
        File[] files = diagDir.listFiles((d, n) -> n.endsWith(".zip"));
        if (files == null || files.length <= keep) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        for (int i = keep; i < files.length; i++) {
            //noinspection ResultOfMethodCallIgnored
            files[i].delete();
        }
    }

    private static String resolveAppVersion(Context app) {
        try {
            PackageInfo pi = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
            if (pi != null && pi.versionName != null) return pi.versionName.trim();
        } catch (Exception ignored) {}
        return "1.2.7";
    }

    @SuppressWarnings("deprecation")
    private static long resolveAppVersionCode(Context app) {
        try {
            PackageInfo pi = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
            if (pi != null) {
                return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? pi.getLongVersionCode() : pi.versionCode;
            }
        } catch (Exception ignored) {}
        return 12700L;
    }

    private static String sanitizeModelTag(String model) {
        if (model == null || model.trim().isEmpty()) return "Android";
        String clean = model.trim().replaceAll("[^A-Za-z0-9_-]+", "");
        return clean.isEmpty() ? "Android" : clean;
    }

    private static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String safeStr(String s) {
        return s == null ? "" : s;
    }

    private static int parseIntOr(String s, int def) {
        if (isEmpty(s)) return def;
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }

    private static double parseCellVolt(String raw) {
        if (isEmpty(raw)) return Double.NaN;
        try {
            double v = Double.parseDouble(raw.trim());
            double volts = v >= 1e6 ? v / 1e6 : (v >= 1000 ? v / 1e3 : v);
            return (volts >= 2.0 && volts <= 5.0) ? volts : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
