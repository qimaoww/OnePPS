package io.github.qimaoww.onepps.ui.home;

import java.util.Map;

/**
 * DTBO Control State Machine (exact mirror of PJX110-PPS-KSU controls.js).
 */
public final class DtboState {
    public final String mode;
    public final String profile;
    public final boolean valid;
    public final boolean driverOk;
    public final boolean toolsOk;
    public final boolean dynamicOk;
    public final boolean staticComplete;
    public final boolean staticStock;
    public final boolean staticDownload;
    public final boolean otaPatch;
    public final boolean canSelectStatic;
    public final boolean canEnable;
    public final boolean canPromote;
    public final boolean canRecheck;

    private DtboState(String mode, String profile, boolean valid, boolean driverOk, boolean toolsOk,
                      boolean dynamicOk, boolean staticComplete, boolean staticStock, boolean staticDownload,
                      boolean otaPatch, boolean canSelectStatic, boolean canEnable,
                      boolean canPromote, boolean canRecheck) {
        this.mode = mode;
        this.profile = profile;
        this.valid = valid;
        this.driverOk = driverOk;
        this.toolsOk = toolsOk;
        this.dynamicOk = dynamicOk;
        this.staticComplete = staticComplete;
        this.staticStock = staticStock;
        this.staticDownload = staticDownload;
        this.otaPatch = otaPatch;
        this.canSelectStatic = canSelectStatic;
        this.canEnable = canEnable;
        this.canPromote = canPromote;
        this.canRecheck = canRecheck;
    }

    public static DtboState from(Map<String, String> d) {
        String mm = d.get("management_mode");
        if (mm == null) mm = "";
        String sha = d.get("sha256");
        String slotSuf = d.get("slot_suffix");
        boolean mmKnown = "stock_idle".equals(mm) || "restore_only".equals(mm)
                || "full_static".equals(mm) || "full_dynamic".equals(mm)
                || "patch".equals(mm) || "none".equals(mm) || "error".equals(mm);
        boolean shaOk = sha != null && sha.matches("^[0-9a-f]{64}$");
        boolean slotOk = "_a".equals(slotSuf) || "_b".equals(slotSuf);
        boolean valid = mmKnown && shaOk && slotOk
                && "1".equals(d.get("trusted_slot_available"))
                && "0".equals(d.get("trusted_slot_conflict"));

        String st = d.get("state");
        String profile = ("stock".equals(st) || "pps33".equals(st) || "pps55".equals(st)) ? st : "unknown";
        String stockSha = d.get("stock_sha");
        boolean stockIdle = "stock_idle".equals(mm);
        String mode = (valid && (!stockIdle || ("stock".equals(st) && sha != null && sha.equals(stockSha)))) ? mm : "error";

        boolean driverOk = "1".equals(d.get("patch_driver_compatible"));
        boolean toolsOk = "1".equals(d.get("patch_runtime_assets_compatible"));
        boolean runtimeOk = driverOk && toolsOk;
        boolean dynamicOk = runtimeOk && "1".equals(d.get("dynamic_assets_complete"));
        boolean staticComplete = "1".equals(d.get("static_assets_complete"));
        boolean staticStock = "1".equals(d.get("static_stock_available"));
        boolean staticDownload = "1".equals(d.get("static_download_available"));
        boolean staticReady = staticStock && staticComplete;
        boolean exactStock = valid && "stock".equals(profile) && sha != null && sha.equals(stockSha);
        boolean bundled = "full_static".equals(mode) || "stock_idle".equals(mode);
        boolean otaPatch = bundled && exactStock && !staticComplete && "1".equals(d.get("ota_patch_available"));
        boolean fullStockPatch = exactStock && "1".equals(d.get("full_stock_patch_available"))
                && ((bundled && (staticReady || staticDownload)) || "full_dynamic".equals(mode));

        boolean canSelectStatic = (("stock_idle".equals(mode) && (staticReady || staticDownload))
                || ("full_static".equals(mode) && !staticComplete && staticDownload))
                && exactStock && "1".equals(d.get("static_full_selectable"));
        boolean canEnable = (("none".equals(mode) && ("unknown".equals(profile) || exactStock)) || otaPatch || fullStockPatch)
                && "1".equals(d.get("patch_can_enable")) && dynamicOk;
        boolean canPromote = "patch".equals(mode) && exactStock && "1".equals(d.get("patch_can_promote")) && dynamicOk;
        boolean canRecheck = "patch".equals(mode) && "stock".equals(profile) && "1".equals(d.get("patch_can_recheck")) && runtimeOk;

        return new DtboState(mode, profile, valid, driverOk, toolsOk, dynamicOk, staticComplete,
                staticStock, staticDownload, otaPatch, canSelectStatic, canEnable, canPromote, canRecheck);
    }

    public boolean canProfile(String target) {
        if (!("stock".equals(target) || "pps33".equals(target) || "pps55".equals(target))) return false;
        if (!("stock".equals(profile) || "pps33".equals(profile) || "pps55".equals(profile))) return false;
        if (target.equals(profile)) return false;
        if ("restore_only".equals(mode)) return "stock".equals(target) && (staticStock || staticDownload);
        if ("full_static".equals(mode)) return "stock".equals(target) ? (staticStock || staticDownload) : staticComplete;
        boolean dyn = "patch".equals(mode) || "full_dynamic".equals(mode);
        return dyn && ("stock".equals(target) || dynamicOk);
    }

    public String modeLabel() {
        if ("full_static".equals(mode)) return "全分区 · 官方";
        if ("full_dynamic".equals(mode)) return "全分区 · 动态";
        if ("patch".equals(mode)) return "补丁模式";
        if ("stock_idle".equals(mode)) return "未选择";
        if ("restore_only".equals(mode)) return "仅可恢复原厂";
        if ("none".equals(mode)) return "未启用";
        return "不可写入";
    }

    public String hint() {
        if (!valid || "error".equals(mode)) return "状态校验未通过，已禁止写入。";
        if ("restore_only".equals(mode)) {
            if (staticStock) return "尚未选择模式，请先恢复原厂再选择模式。";
            if (staticDownload) return "尚未选择模式，点击原厂将从 GitHub 下载原厂镜像恢复。";
            return "原厂镜像不可用，请联网重试或使用救援脚本恢复。";
        }
        if ("none".equals(mode)) {
            if (canEnable) return "当前版本需先点击「补丁模式」检测并启用。";
            if (!toolsOk) return "补丁工具校验失败，请重新安装模块。";
            if (!driverOk) return "未检测到受支持的 PPS 驱动，不能启用补丁。";
            return "当前 DTBO 不符合补丁启用条件。";
        }
        if (("stock_idle".equals(mode) || "full_static".equals(mode)) && !staticComplete) {
            if ("stock_idle".equals(mode) && staticDownload) {
                if (!canSelectStatic && !canEnable) return "当前状态校验未通过，不能选择模式。";
            } else if ("full_static".equals(mode) && staticDownload) {
                return "本地镜像缺失，请点击「全分区」从 GitHub 重新下载。";
            } else {
                return canEnable ? "本地镜像缺失，可联网下载全分区镜像或启用补丁模式。" : "当前版本镜像集缺失，请联网后重新选择全分区。";
            }
        }
        if (("patch".equals(mode) || "full_dynamic".equals(mode)) && !dynamicOk) {
            return canRecheck ? "原厂已恢复，可点击「补丁模式」重检补丁。" : "动态资源异常，仅可恢复原厂。";
        }
        if (canSelectStatic || canEnable || canPromote || canProfile("stock") || canProfile("pps33")) {
            return "";
        }
        return "镜像集或槽位未通过校验，暂不能切换。";
    }

    public static String profileLabel(String p) {
        if ("pps33".equals(p)) return "33W";
        if ("pps55".equals(p)) return "55W";
        if ("stock".equals(p)) return "原厂";
        return "未知";
    }
}
