package io.github.qimaoww.onepps.ui.home;

import android.content.Context;
import android.os.Build;

import java.util.Locale;
import java.util.Map;

import io.github.qimaoww.onepps.core.RootShell;
import io.github.qimaoww.onepps.core.UpdateChecker;
import io.github.qimaoww.onepps.data.ChargeArchiveStore;
import io.github.qimaoww.onepps.ui.settings.SettingsTabView;
import io.github.qimaoww.onepps.ui.theme.ThemePalette;
import io.github.qimaoww.onepps.ui.theme.UiKit;

/**
 * Pure mapper assembling SettingsTabView.State from live runtime telemetry and preferences.
 */
public final class SettingsStateBuilder {
    private SettingsStateBuilder() {}

    public static SettingsTabView.State build(
            Context ctx, ThemePalette pal, boolean wide, String appVersionName,
            boolean lastDisconnected, Map<String, String> lastStatus, boolean lastViaDaemon,
            Map<String, String> lastDtbo, DtboState lastDtboState, boolean dtboBusy,
            String lastDriverLabel, int lastDriverColor, Runnable lastDriverAction,
            ChargeArchiveStore scopeStore, boolean diagExporting, boolean updateChecking,
            UpdateChecker.CheckResult availableUpdate,
            boolean keepAliveEnabled, boolean isColorOs, boolean batIgnored, boolean colorOsAllowed) {
        SettingsTabView.State st = new SettingsTabView.State();
        st.appVersion = appVersionName;
        String verTag = UpdateChecker.normalizeDisplayTag(appVersionName);
        String prefChannel = RootShell.getChannelMode(ctx);
        String chanSuffix = RootShell.CHANNEL_AUTO.equals(prefChannel) ? "（自动）" : "（固定）";

        if (lastDisconnected || lastStatus == null) {
            st.headerPill = verTag;
            st.channelLabel = lastDisconnected
                    ? ("未连接 · " + RootShell.channelModeLabel(prefChannel))
                    : "读取中";
            st.channelColor = lastDisconnected ? pal.amber : pal.accent;
            st.deviceFwLabel = Build.MODEL != null ? Build.MODEL : "Android";
            st.driverLabel = lastDisconnected ? "未连接" : "读取中";
            st.driverColor = pal.muted;
            st.driverClickable = false;
            st.showDtbo = false;
            st.showFuse = false;
        } else {
            Map<String, String> d = lastStatus;
            String adapter = d.get("adapter");
            if (adapter == null || adapter.isEmpty()) adapter = "generic";
            String model = d.get("model");
            if (model == null || model.isEmpty()) model = adapter.toUpperCase(Locale.US);
            String kver = d.get("kver");
            String shortKver = (kver != null && !kver.isEmpty()) ? kver.split("-")[0] : "--";
            String fwOrKver = HomeMeterSection.cleanFirmwareLabel(adapter, d.get("matched_firmware"), shortKver);
            boolean isKsuActive = lastViaDaemon || "ksu_linked".equals(d.get("run_mode"));
            boolean capPps = "1".equals(d.get("cap_pps"));
            boolean capDtbo = "1".equals(d.get("cap_dtbo"));
            boolean fuseTripped = "1".equals(d.get("fuse_tripped"));

            if (wide) {
                String friendly = HomeMeterSection.friendlyDeviceName(adapter, model);
                st.headerPill = friendly.equalsIgnoreCase(model)
                        ? (model + " · " + verTag)
                        : (friendly + " · " + model + " · " + verTag);
            } else {
                st.headerPill = verTag;
            }
            st.channelLabel = (isKsuActive ? "KSU 联动" : "独立 Root") + chanSuffix;
            st.channelColor = pal.accent;
            st.deviceFwLabel = model + " · " + fwOrKver;
            st.driverLabel = lastDriverLabel;
            st.driverColor = lastDriverColor != 0 ? lastDriverColor : pal.muted;
            st.driverClickable = lastDriverAction != null;

            st.showDtbo = capDtbo;
            if (capDtbo) {
                if (lastDtbo != null && lastDtboState != null) {
                    String sl = !UiKit.isEmpty(lastDtbo.get("slot")) ? lastDtbo.get("slot") : "—";
                    boolean conflict = "1".equals(lastDtbo.get("trusted_slot_conflict"));
                    st.dtboLabel = lastDtboState.modeLabel() + " · 槽位 " + sl;
                    st.dtboColor = conflict ? pal.danger : pal.muted;
                } else {
                    st.dtboLabel = dtboBusy ? "校验中…" : "点击查看";
                    st.dtboColor = pal.muted;
                }
            }
            st.showFuse = capPps;
            st.fuseTripped = fuseTripped;
        }

        st.keepAliveEnabled = keepAliveEnabled;
        st.showUnfreezeRow = isColorOs || !batIgnored;
        if (isColorOs) {
            st.unfreezeTitle = "ColorOS 防冻结设置";
            st.unfreezeAllowed = batIgnored && colorOsAllowed;
            st.unfreezeBadge = st.unfreezeAllowed ? "已放行" : "去设置";
        } else {
            st.unfreezeTitle = "电池优化白名单";
            st.unfreezeAllowed = batIgnored;
            st.unfreezeBadge = batIgnored ? "已放行" : "去设置";
        }

        st.maxArchives = scopeStore != null ? scopeStore.getMaxArchives() : ChargeArchiveStore.DEFAULT_MAX_ARCHIVES;
        st.themeMode = ThemePalette.getThemeMode(ctx);
        st.diagExporting = diagExporting;
        st.updateChecking = updateChecking;
        st.hasUpdate = availableUpdate != null && availableUpdate.hasUpdate;
        st.latestUpdateTag = st.hasUpdate ? availableUpdate.latestTag : "";
        return st;
    }
}
