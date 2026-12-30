package io.github.qimaoww.onepps.ui.home;

import java.util.Map;

import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;

/**
 * Pure deterministic evaluator for kernel driver status labels, channel conflict notices,
 * and reboot/reapply banners shared by HomeControlSection and SettingsTabView.
 */
public final class DriverStatusHelper {
    private DriverStatusHelper() {}

    public interface Actions {
        void onOpenChannelDialog();
        void onApplyWatts(int watts, String okMsg);
        void onConfirmKoReboot(String reason);
    }

    public static final class EvalResult {
        public final String driverLabel;
        public final int driverColor;
        public final Runnable driverAction;
        public final boolean showBanner;
        public final boolean bannerDanger;
        public final String bannerMsg;
        public final String bannerBtnLabel;
        public final Runnable bannerAction;

        EvalResult(String driverLabel, int driverColor, Runnable driverAction,
                   boolean showBanner, boolean bannerDanger, String bannerMsg,
                   String bannerBtnLabel, Runnable bannerAction) {
            this.driverLabel = driverLabel;
            this.driverColor = driverColor;
            this.driverAction = driverAction;
            this.showBanner = showBanner;
            this.bannerDanger = bannerDanger;
            this.bannerMsg = bannerMsg;
            this.bannerBtnLabel = bannerBtnLabel;
            this.bannerAction = bannerAction;
        }
    }

    public static EvalResult evaluate(ThemePalette pal, Map<String, String> d, String adapter, String koName,
                                      boolean loaded, boolean isKsuActive, boolean dtboActive, boolean koOk,
                                      boolean bootDeferred, int configW, int selectedWatt, Actions actions) {
        if (koName == null || koName.isEmpty()) {
            return new EvalResult("通用监测模式", pal.muted, null, false, false, "", "", null);
        }

        String expRevStr = d.get("ko_expected_rev");
        boolean hasRevMeta = !UiKit.isEmpty(expRevStr);
        boolean showBannerInDyn = !dtboActive && koOk;

        if (!hasRevMeta && "pjx110".equals(adapter) && isKsuActive) {
            if (loaded) {
                return new EvalResult("KSU 模块 · 旧版（建议升级 rc9+）", pal.amber, actions::onOpenChannelDialog,
                        showBannerInDyn, false,
                        "当前 KSU 模块版本较旧，无法识别驱动来源，建议升级至 v1.3.0-rc9+ 或切至独立 Root",
                        "切换通道", actions::onOpenChannelDialog);
            }
            return new EvalResult("未加载 · KSU 模块旧版", pal.muted, null, false, false, "", "", null);
        }

        int loadedRev = UiKit.parseIntOr(d.get("ko_loaded_rev"), 0);
        int expRev = UiKit.parseIntOr(expRevStr, "pjx110".equals(adapter) ? 3 : 1);
        String src = d.get("ko_loaded_source");
        if (src == null || src.isEmpty()) src = loaded ? "legacy" : "none";
        boolean isLatest = !"0".equals(d.get("ko_is_latest"));
        boolean chanMatch = !"0".equals(d.get("ko_channel_match"));
        boolean needReboot = "1".equals(d.get("ko_need_reboot"));
        boolean hotReloadable = "1".equals(d.get("ko_hot_reloadable"));
        String reason = d.get("ko_reboot_reason");
        String revTag = expRev > 1 ? (" (r" + (loadedRev > 0 ? loadedRev : expRev) + ")") : "";
        String wantChan = isKsuActive ? "KSU" : "APK";

        if (!loaded) {
            if (bootDeferred) {
                String defReason = d.get("boot_deferred_reason");
                final int targetW = configW > 0 ? configW : 55;
                String readyRev = expRev > 1 ? (" (r" + expRev + ")") : "";
                Runnable applyDeferred = () -> actions.onApplyWatts(targetW, "已启用 " + targetW + "W");
                return new EvalResult("待拔线自启 · " + wantChan + " 最新" + readyRev, pal.amber, applyDeferred,
                        showBannerInDyn, false,
                        !UiKit.isEmpty(defReason) ? defReason : ("开机时正在快充，拔线后自动启用 " + targetW + "W"),
                        "立即启用", applyDeferred);
            }
            if (!isLatest) {
                return new EvalResult("未加载 · " + wantChan + " 驱动非最新", pal.amber, actions::onOpenChannelDialog,
                        showBannerInDyn, false,
                        !UiKit.isEmpty(reason) ? reason : "当前 KSU 模块驱动非最新，建议升级模块或切至独立 Root",
                        "切换通道", actions::onOpenChannelDialog);
            }
            String readyRev = expRev > 1 ? (" (r" + expRev + ")") : "";
            return new EvalResult("未加载 · " + wantChan + " 最新就绪" + readyRev, pal.muted, null,
                    false, false, "", "", null);
        }

        String srcText = "ksu".equals(src) ? "KSU 模块" : ("apk".equals(src) ? "APK 内置" : "旧版驱动");

        if (isLatest && chanMatch) {
            return new EvalResult(srcText + " · 最新" + revTag, pal.green, null, false, false, "", "", null);
        }

        if (hotReloadable) {
            String detail = !isLatest ? (srcText + " · 非最新 · 需热重载") : (srcText + " · 待热切至 " + wantChan);
            Runnable reapply = () -> actions.onApplyWatts(selectedWatt, "已重新加载当前通道驱动");
            return new EvalResult(detail, pal.amber, reapply,
                    showBannerInDyn, !isLatest,
                    !UiKit.isEmpty(reason) ? reason : "点击「重新应用」即可热切换至当前通道最新驱动",
                    "重新应用", reapply);
        }

        if (!isLatest) {
            String rTxt = loadedRev > 0 ? (" (r" + loadedRev + ")") : "";
            if (needReboot) {
                final String finalReason = !UiKit.isEmpty(reason) ? reason : "内核内存仍驻留旧版驱动，请重启手机生效最新版";
                Runnable rebootAct = () -> actions.onConfirmKoReboot(finalReason);
                return new EvalResult(srcText + rTxt + " · 非最新 · 需重启", pal.danger, rebootAct,
                        showBannerInDyn, true, finalReason, "立即重启", rebootAct);
            }
            return new EvalResult(srcText + rTxt + " · 非最新", pal.amber, actions::onOpenChannelDialog,
                    showBannerInDyn, false,
                    !UiKit.isEmpty(reason) ? reason : "当前 KSU 模块驱动非最新，请升级至 v1.3.0-rc9+ 并重启或切至独立 Root",
                    "切换通道", actions::onOpenChannelDialog);
        }

        final String crossReason = !UiKit.isEmpty(reason)
                ? reason
                : ("内存仍运行" + srcText + "驱动，重启后生效" + (isKsuActive ? " KSU 模块" : " APK 内置") + "驱动");
        Runnable crossAct = () -> actions.onConfirmKoReboot(crossReason);
        return new EvalResult(srcText + revTag + " · 需重启切至 " + wantChan, pal.amber, crossAct,
                showBannerInDyn, false, crossReason, "立即重启", crossAct);
    }
}
