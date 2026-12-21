package io.github.qimaoww.onepps;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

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
                // If rootless OnePPS KSU daemon is running, module service.sh owns boot
                if (RootShell.isDaemonReachable()) {
                    return;
                }
                // Run universal standalone boot_run (internally skips if device's KSU module is active)
                String cmd =
                        "if [ -f '" + RootShell.WORK_DIR + "/onepps_ctl.sh' ]; then " +
                        "  /system/bin/sh '" + RootShell.WORK_DIR + "/onepps_ctl.sh' boot_run >/dev/null 2>&1 & " +
                        "fi";
                RootShell.execSu(cmd, 8000);
            } finally {
                pending.finish();
            }
        }).start();
    }
}
