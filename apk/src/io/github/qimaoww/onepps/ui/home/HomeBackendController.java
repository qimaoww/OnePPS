package io.github.qimaoww.onepps.ui.home;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.view.View;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import io.github.qimaoww.onepps.core.DiagnosticExporter;
import io.github.qimaoww.onepps.core.OplusProtocolHelper;
import io.github.qimaoww.onepps.core.RootShell;
import io.github.qimaoww.onepps.core.SystemBatteryStats;
import io.github.qimaoww.onepps.core.UpdateChecker;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.dialog.MainDialogs;
import io.github.qimaoww.onepps.ui.theme.UiKit;

/**
 * Background execution, RootShell/DTBO state orchestration, diagnostic export,
 * update checking, and external link/clipboard dispatch for MainActivity.
 */
public final class HomeBackendController {
    public static final String PROJECT_REPO_URL = "https://github.com/qimaoww/OnePPS";
    public static final String QQ_GROUP_NUMBER = "462913534";
    public static final String QQ_GROUP_URL = "https://qm.qq.com/q/TD6oOJQgwg";
    private static final String PREF_UPDATE = "onepps_update";
    private static final String KEY_IGNORED_TAG = "ignored_tag";

    public interface Host {
        boolean isAlive();
        void onBusyChanged(boolean busy);
        void onShowToast(String type, String msg);
        void onDisconnected(boolean silent, String errMsg);
        void onStatusLoaded(Map<String, String> data, boolean viaDaemon);
        void onMutationSucceeded();
        void onChannelResetForSwitch();
        void onDtboUpdated();
        void onDiagStateChanged();
        void onDiagReady(DiagnosticExporter.BundleResult res);
        void onUpdateStateChanged();
        void onShowUpdateDialog(UpdateChecker.CheckResult info, boolean allowIgnore);
        void onStopPoll();
        void onSchedulePoll();
    }

    private final Activity act;
    private final Handler mainHandler;
    private final ChargeArchiveStore scopeStore;
    private final Host host;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService updateExecutor = Executors.newSingleThreadExecutor();
    private final AtomicLong stateSeq = new AtomicLong(0);

    public boolean busy = false;
    public boolean dtboBusy = false;
    public boolean diagExporting = false;
    public boolean updateChecking = false;
    private boolean startupUpdatePrompted = false;
    private volatile boolean battUnlockSuDenied = false;
    public UpdateChecker.CheckResult availableUpdate = null;

    public Map<String, String> lastDtbo = null;
    public DtboState lastDtboState = null;
    public boolean dtboNeedsReboot = false;
    public String dtboPendingTargetLabel = "";
    public String dtboReadError = "";
    public String dtboPhase = "";
    public String lastLogs = "";
    public MainDialogs.LogsHolder dialogLogsHolder = null;

    public HomeBackendController(Activity act, Handler mainHandler, ChargeArchiveStore scopeStore, Host host) {
        this.act = act;
        this.mainHandler = mainHandler;
        this.scopeStore = scopeStore;
        this.host = host;
    }

    public void shutdown() {
        executor.shutdownNow();
        updateExecutor.shutdownNow();
    }

    private void recordFreshSampleBg(Context appCtx, Map<String, String> data) {
        if (scopeStore == null || data == null || data.isEmpty()) return;
        OplusProtocolHelper.Telemetry t = OplusProtocolHelper.parse(appCtx, data);
        int scrOn = 1;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) scrOn = pm.isInteractive() ? 1 : 0;
        } catch (Exception ignored) {}
        scopeStore.recordSample(System.currentTimeMillis(), t.signedCurrentA, t.powerW, t.displayBattV,
                t.usbVSample, t.tempC, t.soc, t.charging, t.protocolLabel, t.activeProfileTag,
                t.usbPSample, t.cellVSample, t.pluggedOnline, t.statusFull, scrOn);
    }

    private void mergeBattUnlockIfDaemon(Context appCtx, Map<String, String> data, boolean viaDaemon) {
        if (!viaDaemon || data == null || data.containsKey("cap_batt_unlock") || battUnlockSuDenied) return;
        RootShell.Result buRes = RootShell.callCtl(appCtx, "batt_unlock_status", "");
        if (buRes != null && buRes.code == 0) {
            data.putAll(RootShell.parseKv(buRes.stdout));
        } else if (buRes != null && (buRes.code == RootShell.ERR_ROOT_DENIED || buRes.code == 22)) {
            battUnlockSuDenied = true;
        }
    }

    public void fetchStatus(boolean silent) {
        final Context appCtx = act.getApplicationContext();
        final long mySeq = stateSeq.get();
        executor.execute(() -> {
            if (mySeq != stateSeq.get()) return;
            RootShell.Result res = RootShell.callCtl(appCtx, "status", "");
            Map<String, String> parsed = (res.code == 0) ? RootShell.parseKv(res.stdout) : null;
            if (parsed != null && !parsed.isEmpty() && mySeq == stateSeq.get()) {
                mergeBattUnlockIfDaemon(appCtx, parsed, res.viaDaemon);
                recordFreshSampleBg(appCtx, parsed);
            }
            mainHandler.post(() -> {
                if (!host.isAlive() || mySeq != stateSeq.get()) return;
                if (res.code == RootShell.ERR_ROOT_DENIED || res.code == RootShell.ERR_CHANNEL_UNAVAILABLE) {
                    host.onDisconnected(silent, res.stderr.trim());
                    return;
                }
                if (res.code != 0) {
                    if (!silent) {
                        host.onShowToast("err", res.stderr.isEmpty() ? ("读取失败 (rc=" + res.code + ")") : res.stderr.trim());
                    }
                    return;
                }
                Map<String, String> data = parsed != null ? parsed : RootShell.parseKv(res.stdout);
                host.onStatusLoaded(data, res.viaDaemon);
            });
        });
    }

    public void runMutation(String action, String arg1, String arg2, String fallbackOk) {
        if (busy || dtboBusy) return;
        busy = true;
        host.onBusyChanged(true);
        host.onStopPoll();
        final long mySeq = stateSeq.incrementAndGet();
        final Context appCtx = act.getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, action, arg1, arg2);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "status", "");
            Map<String, String> stData = (stRes != null && stRes.code == 0) ? RootShell.parseKv(stRes.stdout) : null;
            if (stData != null && !stData.isEmpty() && mySeq == stateSeq.get()) {
                mergeBattUnlockIfDaemon(appCtx, stData, stRes.viaDaemon);
                recordFreshSampleBg(appCtx, stData);
            }
            final RootShell.Result logRes = dialogLogsHolder != null ? RootShell.callCtl(appCtx, "logs", "") : null;
            mainHandler.post(() -> {
                if (!host.isAlive()) return;
                busy = false;
                host.onBusyChanged(false);
                String out = res.stdout.trim();
                String err = res.stderr.trim();
                if (res.code == 0) {
                    host.onMutationSucceeded();
                    host.onShowToast("ok", !out.isEmpty() ? out : fallbackOk);
                } else {
                    String msg = !err.isEmpty() ? err : (!out.isEmpty() ? out : ("失败 (rc=" + res.code + ")"));
                    host.onShowToast("err", msg);
                }
                if (mySeq == stateSeq.get() && stRes != null) {
                    if (stRes.code == RootShell.ERR_ROOT_DENIED || stRes.code == RootShell.ERR_CHANNEL_UNAVAILABLE) {
                        host.onDisconnected(true, stRes.stderr.trim());
                    } else if (stData != null) {
                        host.onStatusLoaded(stData, stRes.viaDaemon);
                    }
                }
                if (logRes != null) applyLogResult(logRes);
                host.onSchedulePoll();
            });
        });
    }

    public void onChannelSelected(String nextMode, boolean lastDisconnected) {
        if (busy || dtboBusy) {
            host.onShowToast("warn", "请等待当前操作完成");
            return;
        }
        String prevMode = RootShell.getChannelMode(act);
        String resolved = RootShell.setChannelMode(act.getApplicationContext(), nextMode);
        if (resolved.equals(prevMode) && !lastDisconnected) return;

        busy = true;
        host.onBusyChanged(true);
        host.onStopPoll();
        final long mySeq = stateSeq.incrementAndGet();
        lastDtbo = null;
        lastDtboState = null;
        dtboReadError = "";
        dtboPhase = "";
        dtboNeedsReboot = false;
        dtboPendingTargetLabel = "";
        lastLogs = "";
        battUnlockSuDenied = false;
        SystemBatteryStats.resetSuDenied();
        host.onChannelResetForSwitch();

        final Context appCtx = act.getApplicationContext();
        executor.execute(() -> {
            RootShell.Result syncRes = RootShell.syncChannelMode(appCtx, resolved);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "status", "");
            Map<String, String> freshData = (stRes != null && stRes.code == 0) ? RootShell.parseKv(stRes.stdout) : null;
            if (freshData != null && !freshData.isEmpty()) {
                mergeBattUnlockIfDaemon(appCtx, freshData, stRes.viaDaemon);
                recordFreshSampleBg(appCtx, freshData);
            }
            mainHandler.post(() -> {
                if (!host.isAlive()) return;
                busy = false;
                host.onBusyChanged(false);
                Map<String, String> syncKv = (syncRes != null && syncRes.code == 0) ? RootShell.parseKv(syncRes.stdout) : null;
                boolean ksuBootOff = syncKv != null && "1".equals(syncKv.get("ksu_boot_disabled"));
                boolean standaloneBootOff = syncKv != null && "1".equals(syncKv.get("standalone_boot_disabled"));
                boolean syncSkippedNoRoot = syncKv != null && "1".equals(syncKv.get("sync_skipped_no_root"));
                String label = RootShell.channelModeLabel(resolved);
                if (ksuBootOff) {
                    host.onShowToast("ok", "已切至" + label + "，已自动关闭 KSU 开机自启");
                } else if (standaloneBootOff) {
                    host.onShowToast("ok", "已切至" + label + "，已自动关闭独立 Root 开机自启");
                } else if (syncSkippedNoRoot && RootShell.CHANNEL_ROOT.equals(prevMode)) {
                    host.onShowToast("warn", "已切至" + label + "（无 Root 权限，若曾开独立自启请确认关闭）");
                } else {
                    host.onShowToast("ok", "已切换为" + label);
                }

                if (mySeq == stateSeq.get() && stRes != null) {
                    if (stRes.code == RootShell.ERR_ROOT_DENIED || stRes.code == RootShell.ERR_CHANNEL_UNAVAILABLE) {
                        host.onDisconnected(false, stRes.stderr.trim());
                    } else if (freshData != null) {
                        host.onStatusLoaded(freshData, stRes.viaDaemon);
                    } else {
                        host.onShowToast("err", stRes.stderr.isEmpty()
                                ? ("读取失败 (rc=" + stRes.code + ")") : stRes.stderr.trim());
                    }
                }
                host.onSchedulePoll();
            });
        });
    }

    public void fetchDtboStatus(boolean capDtbo, boolean silent) {
        if (!capDtbo || dtboBusy) return;
        dtboBusy = true;
        dtboReadError = "";
        dtboPhase = "正在校验 DTBO…";
        host.onDtboUpdated();
        final Context appCtx = act.getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, "dtbo_status", "");
            mainHandler.post(() -> {
                if (!host.isAlive()) return;
                dtboBusy = false;
                dtboPhase = "";
                if (res.code != 0) {
                    lastDtbo = null;
                    lastDtboState = null;
                    Map<String, String> kvErr = RootShell.parseKv(res.stdout);
                    String em = !UiKit.isEmpty(res.stderr) ? res.stderr.trim() : kvErr.get("message");
                    if (UiKit.isEmpty(em)) {
                        em = (res.code == 124 || res.code == -124) ? "DTBO 校验超时，请重新校验。" : "DTBO 读取失败，请重新校验。";
                    }
                    dtboReadError = em;
                    if (!silent) host.onShowToast("err", em);
                } else {
                    lastDtbo = RootShell.parseKv(res.stdout);
                    lastDtboState = DtboState.from(lastDtbo);
                    dtboReadError = "";
                }
                host.onDtboUpdated();
            });
        });
    }

    public void runDtboAction(String action, String arg, String phaseMsg, String okMsg) {
        if (busy || dtboBusy) return;
        dtboBusy = true;
        dtboPhase = phaseMsg;
        dtboReadError = "";
        host.onDtboUpdated();
        final Context appCtx = act.getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, action, arg);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "dtbo_status", "");
            mainHandler.post(() -> {
                if (!host.isAlive()) return;
                dtboBusy = false;
                dtboPhase = "";
                if (res.code == 0) {
                    host.onShowToast("ok", okMsg);
                } else {
                    String msg = !UiKit.isEmpty(res.stderr) ? res.stderr.trim()
                            : (!UiKit.isEmpty(res.stdout) ? res.stdout.trim() : ("操作失败 (rc=" + res.code + ")"));
                    host.onShowToast("err", msg);
                }
                if (stRes != null && stRes.code == 0) {
                    lastDtbo = RootShell.parseKv(stRes.stdout);
                    lastDtboState = DtboState.from(lastDtbo);
                    dtboReadError = "";
                }
                host.onDtboUpdated();
            });
        });
    }

    public void runDtboFlash(String target, String slot, String pLabel) {
        if (busy || dtboBusy) return;
        dtboBusy = true;
        dtboPhase = "正在写入并回读 DTBO，请勿重启…";
        dtboReadError = "";
        host.onDtboUpdated();
        final Context appCtx = act.getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, "dtbo_apply", target);
            RootShell.Result stRes = RootShell.callCtl(appCtx, "dtbo_status", "");
            mainHandler.post(() -> {
                if (!host.isAlive()) return;
                dtboBusy = false;
                dtboPhase = "";
                if (res.code == 0) {
                    dtboNeedsReboot = true;
                    dtboPendingTargetLabel = "已写入槽位 " + slot + "（" + pLabel + "）";
                    host.onShowToast("ok", dtboPendingTargetLabel + "，请重启生效");
                } else {
                    String msg = !UiKit.isEmpty(res.stderr) ? res.stderr.trim()
                            : (!UiKit.isEmpty(res.stdout) ? res.stdout.trim() : ("DTBO 写入失败 (rc=" + res.code + ")"));
                    host.onShowToast("err", msg);
                }
                if (stRes != null && stRes.code == 0) {
                    lastDtbo = RootShell.parseKv(stRes.stdout);
                    lastDtboState = DtboState.from(lastDtbo);
                    dtboReadError = "";
                }
                host.onDtboUpdated();
            });
        });
    }

    public void triggerReboot() {
        host.onShowToast("warn", "正在重启…");
        final Context appCtx = act.getApplicationContext();
        executor.execute(() -> RootShell.callCtl(appCtx, "reboot", ""));
    }

    public void fetchLogs() {
        final Context appCtx = act.getApplicationContext();
        executor.execute(() -> {
            RootShell.Result res = RootShell.callCtl(appCtx, "logs", "");
            mainHandler.post(() -> {
                if (host.isAlive()) applyLogResult(res);
            });
        });
    }

    public void copyLogs() {
        if (lastLogs == null || lastLogs.isEmpty()) {
            final Context appCtx = act.getApplicationContext();
            executor.execute(() -> {
                RootShell.Result res = RootShell.callCtl(appCtx, "logs", "");
                mainHandler.post(() -> {
                    if (!host.isAlive()) return;
                    applyLogResult(res);
                    ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null && !lastLogs.isEmpty()) {
                        cm.setPrimaryClip(ClipData.newPlainText("OnePPS", lastLogs));
                        host.onShowToast("ok", "运行日志已复制");
                    }
                });
            });
            return;
        }
        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("OnePPS", lastLogs));
            host.onShowToast("ok", "运行日志已复制");
        }
    }

    private void applyLogResult(RootShell.Result res) {
        if (res == null) return;
        if (res.code == RootShell.ERR_ROOT_DENIED || res.code == RootShell.ERR_CHANNEL_UNAVAILABLE) {
            lastLogs = res.stderr.isEmpty() ? "未连接模块或 Root" : res.stderr.trim();
        } else {
            String txt = !res.stdout.trim().isEmpty() ? res.stdout.trim() : res.stderr.trim();
            lastLogs = txt.isEmpty() ? "暂无日志" : txt;
        }
        if (dialogLogsHolder != null) {
            dialogLogsHolder.output.setText(lastLogs);
            dialogLogsHolder.scroll.post(() -> {
                if (dialogLogsHolder != null) dialogLogsHolder.scroll.fullScroll(View.FOCUS_DOWN);
            });
        }
    }

    public void startDiagnosticExport(boolean includeCurves) {
        if (diagExporting) return;
        diagExporting = true;
        host.onDiagStateChanged();
        host.onShowToast("ok", "正在采集诊断信息…");
        final Context appCtx = act.getApplicationContext();
        updateExecutor.execute(() -> {
            DiagnosticExporter.BundleResult res = DiagnosticExporter.export(appCtx, includeCurves);
            mainHandler.post(() -> {
                if (!host.isAlive()) return;
                diagExporting = false;
                host.onDiagStateChanged();
                if (!res.ok) {
                    host.onShowToast("err", res.error.isEmpty() ? "导出诊断包失败" : res.error);
                    return;
                }
                host.onDiagReady(res);
            });
        });
    }

    public void saveDiagBundleToDownloads(DiagnosticExporter.BundleResult res) {
        final Context appCtx = act.getApplicationContext();
        updateExecutor.execute(() -> {
            try {
                DiagnosticExporter.saveToDownloads(appCtx, res.zipFile, res.fileName);
                mainHandler.post(() -> {
                    if (host.isAlive()) {
                        host.onShowToast("ok", "已保存至 Download/OnePPS/" + res.fileName);
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    if (host.isAlive()) host.onShowToast("err", "保存失败：" + e.getMessage());
                });
            }
        });
    }

    public void shareDiagBundle(DiagnosticExporter.BundleResult res) {
        try {
            act.startActivity(DiagnosticExporter.buildShareIntent(act, res.zipFile, res.compactSummaryText));
        } catch (Exception e) {
            host.onShowToast("err", "无法拉起分享面板，已改为保存到下载");
            saveDiagBundleToDownloads(res);
        }
    }

    public void checkForUpdates(String curVer, boolean manual) {
        if (updateChecking) return;
        updateChecking = true;
        if (manual) host.onUpdateStateChanged();
        updateExecutor.execute(() -> {
            UpdateChecker.CheckResult res = UpdateChecker.checkLatest(curVer);
            mainHandler.post(() -> {
                if (!host.isAlive()) return;
                updateChecking = false;
                if (!res.ok) {
                    host.onUpdateStateChanged();
                    if (manual) host.onShowToast("err", "检查更新失败，请检查网络");
                    return;
                }
                if (res.hasUpdate) {
                    availableUpdate = res;
                    host.onUpdateStateChanged();
                    if (manual) {
                        host.onShowUpdateDialog(res, false);
                    } else if (!startupUpdatePrompted) {
                        SharedPreferences sp = act.getSharedPreferences(PREF_UPDATE, Context.MODE_PRIVATE);
                        if (!res.latestTag.equals(sp.getString(KEY_IGNORED_TAG, ""))) {
                            startupUpdatePrompted = true;
                            host.onShowUpdateDialog(res, true);
                        }
                    }
                } else {
                    availableUpdate = null;
                    host.onUpdateStateChanged();
                    if (manual) host.onShowToast("ok", "已是最新版本 (" + res.currentVersion + ")");
                }
            });
        });
    }

    public void ignoreUpdateTag(String tag) {
        act.getSharedPreferences(PREF_UPDATE, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_IGNORED_TAG, tag)
                .apply();
        host.onShowToast("ok", "已忽略 " + tag + " 提醒");
    }

    public void openQqGroup() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(QQ_GROUP_URL));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            copyQqGroupNumber("未找到 QQ 或浏览器，已复制群号 " + QQ_GROUP_NUMBER);
        }
    }

    public void copyQqGroupNumber(String toastMsg) {
        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("OnePPS QQ Group", QQ_GROUP_NUMBER));
            host.onShowToast("ok", toastMsg);
        } else {
            host.onShowToast("err", "无法复制到剪贴板");
        }
    }

    public void openReleaseUrl(String url) {
        String target = (url != null && !url.isEmpty()) ? url : UpdateChecker.RELEASES_PAGE;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("OnePPS Release", target));
                host.onShowToast("warn", "未找到浏览器，已复制下载链接");
            } else {
                host.onShowToast("err", "无法打开浏览器");
            }
        }
    }
}
