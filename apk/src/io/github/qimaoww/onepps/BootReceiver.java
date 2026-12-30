package io.github.qimaoww.onepps;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import io.github.qimaoww.onepps.core.RootShell;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        final PendingResult pending = goAsync();
        if (ChargeMonitorService.isEnabled(context)) {
            ChargeMonitorService.syncServiceState(context);
        }
        new Thread(() -> {
            try {
                String mode = RootShell.getChannelMode(context);
                if (RootShell.CHANNEL_KSU.equals(mode)) {
                    // KSU module owns boot when locked to KSU linkage
                    return;
                }
                // In Auto mode, if rootless OnePPS KSU daemon is running, module service.sh owns boot
                if (!RootShell.CHANNEL_ROOT.equals(mode) && RootShell.isDaemonReachable()) {
                    return;
                }
                String env = RootShell.CHANNEL_ROOT.equals(mode) ? "export ONEPPS_FORCE_STANDALONE=1; " : "";
                // Run universal standalone boot_run (safe no-op if already loaded in kernel)
                String cmd =
                        "if [ -f '" + RootShell.WORK_DIR + "/onepps_ctl.sh' ]; then " +
                        "  " + env + "/system/bin/sh '" + RootShell.WORK_DIR + "/onepps_ctl.sh' boot_run >/dev/null 2>&1 & " +
                        "fi";
                RootShell.execSu(cmd, 8000);
            } finally {
                pending.finish();
            }
        }).start();
    }
}
