package io.github.qimaoww.onepps.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class RootShell {
    public static final String WORK_DIR = "/data/adb/onepps";
    public static final String PAYLOAD_STAMP = "131_r15_batt_unlock";
    public static final String DAEMON_SOCKET = "onepps_ctl";
    public static final int ERR_ROOT_DENIED = -13;
    public static final int ERR_CHANNEL_UNAVAILABLE = -14;
    public static final int ERR_DAEMON_DIAG_UNSUPPORTED = -22;

    public static final String CHANNEL_AUTO = "auto";
    public static final String CHANNEL_KSU = "ksu";
    public static final String CHANNEL_ROOT = "root";

    private static final String PREF_CHANNEL = "onepps_channel_cfg";
    private static final String KEY_CHANNEL_MODE = "channel_mode";
    private static volatile String cachedChannelMode = null;

    private static final Set<String> ALLOWED_ACTIONS = new HashSet<>(Arrays.asList(
            "status", "apply", "disable", "set_boost", "set_pps_first",
            "set_autoboot", "clear_fuse", "set_ufcs", "logs", "diag",
            "dtbo_status", "dtbo_mode", "dtbo_apply", "reboot",
            "batt_unlock_status", "batt_unlock_preset", "batt_unlock_param", "batt_unlock_batch"
    ));

    private static volatile boolean payloadSynced = false;
    private static volatile String syncedChannelMode = null;

    // Persistent interactive root shell for sub-100ms status polls (zero su spawn / zero thread churn)
    private static final Object PERSISTENT_LOCK = new Object();
    private static final AtomicLong CMD_SEQ = new AtomicLong(1);
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor();
    private static Process persistentProc = null;
    private static OutputStream persistentIn = null;
    private static BufferedReader persistentOut = null;
    private static boolean persistentVerifiedRoot = false;

    public static final class Result {
        public final int code;
        public final String stdout;
        public final String stderr;
        public final boolean viaDaemon;

        public Result(int code, String stdout, String stderr) {
            this(code, stdout, stderr, false);
        }

        public Result(int code, String stdout, String stderr, boolean viaDaemon) {
            this.code = code;
            this.stdout = stdout == null ? "" : stdout;
            this.stderr = stderr == null ? "" : stderr;
            this.viaDaemon = viaDaemon;
        }
    }

    private RootShell() {}

    public static String normalizeChannelMode(String mode) {
        if (CHANNEL_KSU.equals(mode)) return CHANNEL_KSU;
        if (CHANNEL_ROOT.equals(mode)) return CHANNEL_ROOT;
        return CHANNEL_AUTO;
    }

    public static String getChannelMode(Context ctx) {
        String cached = cachedChannelMode;
        if (cached != null) return cached;
        if (ctx == null) return CHANNEL_AUTO;
        SharedPreferences sp = ctx.getApplicationContext()
                .getSharedPreferences(PREF_CHANNEL, Context.MODE_PRIVATE);
        String resolved = normalizeChannelMode(sp.getString(KEY_CHANNEL_MODE, CHANNEL_AUTO));
        cachedChannelMode = resolved;
        return resolved;
    }

    public static String setChannelMode(Context ctx, String mode) {
        String resolved = normalizeChannelMode(mode);
        if (!resolved.equals(cachedChannelMode)) {
            syncedChannelMode = null;
        }
        cachedChannelMode = resolved;
        if (ctx != null) {
            ctx.getApplicationContext()
                    .getSharedPreferences(PREF_CHANNEL, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_CHANNEL_MODE, resolved)
                    .apply();
        }
        return resolved;
    }

    public static String channelModeLabel(String mode) {
        String m = normalizeChannelMode(mode);
        if (CHANNEL_KSU.equals(m)) return "KSU 联动";
        if (CHANNEL_ROOT.equals(m)) return "独立 Root";
        return "自动选择";
    }

    public static boolean isDaemonReachable() {
        try (LocalSocket sock = new LocalSocket()) {
            sock.connect(new LocalSocketAddress(DAEMON_SOCKET, LocalSocketAddress.Namespace.ABSTRACT));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(32);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') {
                bos.write(b);
                if (bos.size() > 64) {
                    throw new IOException("Header line too long");
                }
            }
        }
        if (b == -1 && bos.size() == 0) {
            return null;
        }
        return new String(bos.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static byte[] readExactBytes(InputStream in, int len) throws IOException {
        byte[] data = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(data, off, len - off);
            if (n <= 0) {
                throw new IOException("Unexpected EOF from daemon");
            }
            off += n;
        }
        return data;
    }

    /**
     * Rootless KSU linkage via abstract Unix domain socket ("\0onepps_ctl").
     * Falls back cleanly to su when no rootless daemon is running.
     */
    private static Result callDaemon(String action, String arg1, String arg2, int timeoutMs) {
        try (LocalSocket sock = new LocalSocket()) {
            sock.connect(new LocalSocketAddress(DAEMON_SOCKET, LocalSocketAddress.Namespace.ABSTRACT));
            sock.setSoTimeout(timeoutMs);

            StringBuilder sb = new StringBuilder(action);
            if (!arg1.isEmpty()) sb.append(' ').append(arg1);
            if (!arg2.isEmpty()) sb.append(' ').append(arg2);
            sb.append('\n');

            OutputStream out = sock.getOutputStream();
            out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
            out.flush();

            BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 4096);
            String rcLine = readAsciiLine(in);
            if (rcLine == null || !rcLine.startsWith("RC:")) return null;
            int rc = Integer.parseInt(rcLine.substring(3).trim());

            String outHdr = readAsciiLine(in);
            if (outHdr == null || !outHdr.startsWith("OUT:")) return null;
            int outLen = Integer.parseInt(outHdr.substring(4).trim());
            if (outLen < 0 || outLen > 262144) return null;
            byte[] outBytes = readExactBytes(in, outLen);

            String errHdr = readAsciiLine(in);
            if (errHdr == null || !errHdr.startsWith("ERR:")) return null;
            int errLen = Integer.parseInt(errHdr.substring(4).trim());
            if (errLen < 0 || errLen > 32768) return null;
            byte[] errBytes = readExactBytes(in, errLen);

            String outStr = new String(outBytes, StandardCharsets.UTF_8);
            String errStr = new String(errBytes, StandardCharsets.UTF_8);

            if ((rc == 126 && "MODULE_DISABLED".equals(errStr.trim())) ||
                (rc == 13 && "UNAUTHORIZED".equals(errStr.trim()))) {
                return null;
            }
            return new Result(rc, outStr, errStr, true);
        } catch (IOException | NumberFormatException e) {
            return null;
        }
    }

    public static void closePersistentSession() {
        synchronized (PERSISTENT_LOCK) {
            closePersistentLocked();
        }
    }

    private static void closePersistentLocked() {
        persistentVerifiedRoot = false;
        if (persistentIn != null) {
            try {
                persistentIn.write("exit\n".getBytes(StandardCharsets.US_ASCII));
                persistentIn.flush();
            } catch (Exception ignored) {}
            try { persistentIn.close(); } catch (Exception ignored) {}
            persistentIn = null;
        }
        if (persistentOut != null) {
            try { persistentOut.close(); } catch (Exception ignored) {}
            persistentOut = null;
        }
        if (persistentProc != null) {
            try { persistentProc.destroyForcibly(); } catch (Exception ignored) {}
            persistentProc = null;
        }
    }

    private static boolean ensurePersistentSessionLocked() {
        if (persistentProc != null && persistentIn != null && persistentOut != null) {
            if (persistentProc.isAlive()) {
                return true;
            }
            closePersistentLocked();
        }
        try {
            ProcessBuilder pb = new ProcessBuilder("su");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            persistentProc = p;
            persistentIn = p.getOutputStream();
            persistentOut = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8), 8192);
            persistentVerifiedRoot = false;
            return true;
        } catch (IOException e) {
            closePersistentLocked();
            return false;
        }
    }

    /**
     * Execute a fast command inside the persistent interactive su session.
     * Single-stream framed protocol: zero per-call su spawn, zero per-call threads, zero deadlock risk.
     */
    private static Result execSuFast(String command, long timeoutMs) {
        synchronized (PERSISTENT_LOCK) {
            for (int attempt = 0; attempt < 2; attempt++) {
                final boolean wasVerified = persistentVerifiedRoot;
                if (!ensurePersistentSessionLocked()) {
                    return new Result(ERR_ROOT_DENIED, "", "请刷入 KSU 模块启用 KSU 联动，或授予 Root 权限");
                }
                final Process procRef = persistentProc;
                final long seq = CMD_SEQ.getAndIncrement();
                final String errMark = "__ONEPPS_ERR_" + seq + "__";
                final String endPrefix = "__ONEPPS_END_" + seq + "_";
                final AtomicBoolean timedOut = new AtomicBoolean(false);
                ScheduledFuture<?> killTask = null;
                if (timeoutMs > 0) {
                    killTask = WATCHDOG.schedule(() -> {
                        timedOut.set(true);
                        try { procRef.destroyForcibly(); } catch (Exception ignored) {}
                    }, timeoutMs, TimeUnit.MILLISECONDS);
                }
                try {
                    String script =
                            "__ef=\"/dev/.onepps_err_$$\"\n" +
                            "trap 'rm -f \"$__ef\"' EXIT\n" +
                            "( " + command + " ) 2>\"$__ef\"\n" +
                            "__rc=$?\n" +
                            "printf '\\n" + errMark + "\\n'\n" +
                            "if [ -s \"$__ef\" ]; then cat \"$__ef\"; fi\n" +
                            "rm -f \"$__ef\"\n" +
                            "printf '\\n" + endPrefix + "%d__\\n' \"$__rc\"\n";
                    persistentIn.write(script.getBytes(StandardCharsets.UTF_8));
                    persistentIn.flush();

                    StringBuilder outSb = new StringBuilder(1024);
                    StringBuilder errSb = new StringBuilder(64);
                    boolean inErr = false;
                    int exitCode = -1;
                    boolean gotEnd = false;
                    String line;
                    while ((line = persistentOut.readLine()) != null) {
                        if (!inErr && errMark.equals(line)) {
                            inErr = true;
                            continue;
                        }
                        if (inErr && line.startsWith(endPrefix) && line.endsWith("__")) {
                            String rcStr = line.substring(endPrefix.length(), line.length() - 2);
                            try { exitCode = Integer.parseInt(rcStr); } catch (NumberFormatException ignored) {}
                            gotEnd = true;
                            break;
                        }
                        StringBuilder target = inErr ? errSb : outSb;
                        if (target.length() > 0) target.append('\n');
                        target.append(line);
                    }
                    if (killTask != null) killTask.cancel(false);

                    if (timedOut.get()) {
                        closePersistentLocked();
                        return new Result(-124, outSb.toString(), "执行超时");
                    }
                    if (!gotEnd) {
                        closePersistentLocked();
                        // Only retry once when recovering a previously verified root shell (avoid double su prompt)
                        if (attempt == 0 && wasVerified) continue;
                        return new Result(ERR_ROOT_DENIED, "", "请刷入 KSU 模块启用 KSU 联动，或授予 Root 权限");
                    }
                    persistentVerifiedRoot = true;
                    return new Result(exitCode, outSb.toString(), errSb.toString());
                } catch (IOException e) {
                    if (killTask != null) killTask.cancel(false);
                    closePersistentLocked();
                    if (timedOut.get()) {
                        return new Result(-124, "", "执行超时");
                    }
                    if (attempt == 0 && wasVerified) continue;
                    return new Result(ERR_ROOT_DENIED, "", "请刷入 KSU 模块启用 KSU 联动，或授予 Root 权限");
                }
            }
            return new Result(ERR_ROOT_DENIED, "", "请刷入 KSU 模块启用 KSU 联动，或授予 Root 权限");
        }
    }

    public static Result execSu(String command, long timeoutMs) {
        Process proc = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", command);
            proc = pb.start();

            final InputStream outStream = proc.getInputStream();
            final InputStream errStream = proc.getErrorStream();
            final StringBuilder outBuf = new StringBuilder();
            final StringBuilder errBuf = new StringBuilder();

            Thread tOut = new Thread(() -> outBuf.append(readAll(outStream)));
            Thread tErr = new Thread(() -> errBuf.append(readAll(errStream)));
            tOut.start();
            tErr.start();

            boolean finished;
            if (timeoutMs > 0) {
                finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            } else {
                proc.waitFor();
                finished = true;
            }

            if (!finished) {
                proc.destroyForcibly();
                return new Result(-124, outBuf.toString(), "执行超时");
            }

            tOut.join(2000);
            tErr.join(2000);
            return new Result(proc.exitValue(), outBuf.toString(), errBuf.toString());
        } catch (IOException e) {
            return new Result(ERR_ROOT_DENIED, "", "请刷入 KSU 模块启用 KSU 联动，或授予 Root 权限");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (proc != null) proc.destroyForcibly();
            return new Result(-1, "", "执行被中断");
        }
    }

    private static String readAll(InputStream in) {
        try (InputStream s = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void copyAssetRecursive(AssetManager am, String assetPath, File dst) throws IOException {
        String[] children = am.list(assetPath);
        if (children != null && children.length > 0) {
            if (!dst.exists() && !dst.mkdirs()) {
                throw new IOException("Cannot create dir: " + dst);
            }
            for (String child : children) {
                if (child == null || child.isEmpty() || child.contains("..")) continue;
                copyAssetRecursive(am, assetPath + "/" + child, new File(dst, child));
            }
            return;
        }
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (InputStream in = am.open(assetPath);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] list = f.listFiles();
            if (list != null) {
                for (File c : list) deleteRecursive(c);
            }
        }
        f.delete();
    }

    public static synchronized Result ensureReady(Context ctx, boolean force) {
        return ensureReadyAndChannel(ctx, force, null);
    }

    private static synchronized Result ensureReadyAndChannel(Context ctx, boolean force, String channelMode) {
        boolean needPayload = force || !payloadSynced;
        boolean needChannel = channelMode != null && !channelMode.equals(syncedChannelMode);
        if (!needPayload && !needChannel) {
            return new Result(0, "ok", "");
        }

        // Fast single round-trip probe inside persistent su session (checks root + payload stamp + channel_mode together)
        if (!force) {
            StringBuilder probe = new StringBuilder();
            probe.append("if [ \"$(id -u)\" != \"0\" ]; then exit 13; fi; ");
            probe.append("_av=''; [ -r '").append(WORK_DIR).append("/.apk_ver' ] && IFS= read -r _av < '").append(WORK_DIR).append("/.apk_ver'; ");
            probe.append("if [ -x '").append(WORK_DIR).append("/onepps_ctl.sh' ] && [ \"$_av\" = '").append(PAYLOAD_STAMP).append("' ]; then ");
            if (channelMode != null) {
                probe.append("_cm=''; [ -r '").append(WORK_DIR).append("/channel_mode' ] && IFS= read -r _cm < '").append(WORK_DIR).append("/channel_mode'; ");
                probe.append("if [ \"$_cm\" != '").append(channelMode).append("' ]; then ");
                probe.append("/system/bin/sh '").append(WORK_DIR).append("/onepps_ctl.sh' sync_channel ").append(channelMode).append(" >/dev/null 2>&1 || exit 15; ");
                probe.append("fi; ");
            }
            probe.append("echo READY; exit 0; ");
            probe.append("fi; echo NEED_SYNC");

            Result r = execSuFast(probe.toString(), 6000);
            if (r.code == 15) {
                // Payload is valid, but sync_channel failed transiently: allow call to proceed and retry sync next time
                payloadSynced = true;
                syncedChannelMode = null;
                return new Result(0, "READY_SYNC_RETRY", "");
            }
            if (r.code != 0) {
                payloadSynced = false;
                return new Result(ERR_ROOT_DENIED, "", "请刷入 KSU 模块启用 KSU 联动，或授予 Root 权限");
            }
            if ("READY".equals(r.stdout.trim())) {
                payloadSynced = true;
                if (channelMode != null) syncedChannelMode = channelMode;
                return new Result(0, "READY", "");
            }
        } else {
            Result r = execSuFast("if [ \"$(id -u)\" != \"0\" ]; then exit 13; fi; echo OK", 6000);
            if (r.code != 0) {
                payloadSynced = false;
                return new Result(ERR_ROOT_DENIED, "", "请刷入 KSU 模块启用 KSU 联动，或授予 Root 权限");
            }
        }

        try {
            AssetManager am = ctx.getAssets();
            File stageDir = new File(ctx.getFilesDir(), "payload");
            deleteRecursive(stageDir);
            copyAssetRecursive(am, "payload", stageDir);

            String cmd =
                    "mkdir -p '" + WORK_DIR + "' && " +
                    "cp -rf '" + stageDir.getAbsolutePath() + "/.' '" + WORK_DIR + "/' && " +
                    "printf '%s\\n' '" + PAYLOAD_STAMP + "' > '" + WORK_DIR + "/.apk_ver' && " +
                    "rm -f /dev/.onepps_static_cache_v* /dev/.onepps_pjx110_env_cache_v* /dev/.onepps_opd2407_ko_cache_v* 2>/dev/null; " +
                    "chmod 755 '" + WORK_DIR + "' '" + WORK_DIR + "/onepps_ctl.sh' && " +
                    "chmod 644 '" + WORK_DIR + "/.apk_ver' && " +
                    "if [ -d '" + WORK_DIR + "/lib' ]; then " +
                    "  find '" + WORK_DIR + "/lib' -type d -exec chmod 755 {} + && " +
                    "  find '" + WORK_DIR + "/lib' -type f -exec chmod 644 {} +; " +
                    "fi && " +
                    "if [ -d '" + WORK_DIR + "/common' ]; then " +
                    "  find '" + WORK_DIR + "/common' -type d -exec chmod 755 {} + && " +
                    "  find '" + WORK_DIR + "/common' -type f -exec chmod 644 {} +; " +
                    "fi && " +
                    "if [ -d '" + WORK_DIR + "/devices' ]; then " +
                    "  find '" + WORK_DIR + "/devices' -type d -exec chmod 755 {} + && " +
                    "  find '" + WORK_DIR + "/devices' -type f -name '*.sh' -exec chmod 755 {} + && " +
                    "  find '" + WORK_DIR + "/devices' -type f ! -name '*.sh' -exec chmod 644 {} +; " +
                    "fi" +
                    (channelMode != null
                            ? " && /system/bin/sh '" + WORK_DIR + "/onepps_ctl.sh' sync_channel " + channelMode + " >/dev/null 2>&1"
                            : "");

            Result syncRes = execSuFast(cmd, 15000);
            if (syncRes.code != 0) {
                return new Result(syncRes.code, syncRes.stdout,
                        syncRes.stderr.isEmpty() ? "初始化 OnePPS 运行目录失败" : syncRes.stderr);
            }
            payloadSynced = true;
            if (channelMode != null) syncedChannelMode = channelMode;
            return new Result(0, "synced", "");
        } catch (IOException e) {
            return new Result(-2, "", "释放内置驱动载荷失败: " + e.getMessage());
        }
    }

    /**
     * Persist channel_mode to /data/adb/onepps/channel_mode and enforce boot-autostart
     * mutual exclusion between KSU modules and OnePPS standalone Root.
     */
    public static Result syncChannelMode(Context ctx, String mode) {
        String resolved = normalizeChannelMode(mode);
        Result init = ensureReady(ctx, false);
        if (init.code != 0) {
            syncedChannelMode = null;
            if (init.code == ERR_ROOT_DENIED && !CHANNEL_ROOT.equals(resolved)) {
                return new Result(0,
                        "channel_mode=" + resolved + "\nksu_boot_disabled=0\nstandalone_boot_disabled=0\nsync_skipped_no_root=1\n",
                        "");
            }
            return init;
        }
        String cmd = "/system/bin/sh '" + WORK_DIR + "/onepps_ctl.sh' sync_channel " + resolved;
        Result res = execSuFast(cmd, 10000);
        if (res.code == 0) {
            syncedChannelMode = resolved;
        }
        return res;
    }

    public static Result callCtl(Context ctx, String action, String arg1) {
        return callCtl(ctx, action, arg1, "");
    }

    public static Result callCtl(Context ctx, String action, String arg1, String arg2) {
        if (action == null || !ALLOWED_ACTIONS.contains(action)) {
            return new Result(-22, "", "不支持的操作");
        }
        String c1 = arg1 == null ? "" : arg1.trim();
        String c2 = arg2 == null ? "" : arg2.trim();
        if (!isValidCtlArgs(action, c1, c2)) {
            return new Result(-22, "", "参数格式无效");
        }

        long timeout = ("dtbo_mode".equals(action) || "dtbo_apply".equals(action)) ? 95000
                : "dtbo_status".equals(action) ? 65000
                : "diag".equals(action) ? 35000
                : ("apply".equals(action) || "disable".equals(action) || "set_boost".equals(action)
                        || action.startsWith("batt_unlock_")) ? 15000
                : 10000;

        String channelMode = getChannelMode(ctx);
        boolean isBattUnlockAction = action.startsWith("batt_unlock_");
        boolean forceRoot = CHANNEL_ROOT.equals(channelMode);
        boolean forceKsu = CHANNEL_KSU.equals(channelMode);

        // 1. Primary path: Rootless KSU daemon socket (@onepps_ctl) unless forced to standalone Root
        boolean oldDaemonReject = false;
        if (!forceRoot) {
            Result daemonRes = callDaemon(action, c1, c2, (int) timeout);
            if (daemonRes != null) {
                if (daemonRes.code == 22 && "INVALID_CMD".equals(daemonRes.stderr.trim())
                        && (action.startsWith("dtbo_") || "reboot".equals(action) || "diag".equals(action) || isBattUnlockAction)) {
                    oldDaemonReject = true;
                } else {
                    return daemonRes;
                }
            }
        }

        // 2. Universal Root path (auto-links KSU module, forces KSU, or forces standalone payload)
        Result init = ensureReadyAndChannel(ctx, false, channelMode);
        if (init.code != 0) {
            if (oldDaemonReject) {
                if ("diag".equals(action)) {
                    return new Result(ERR_DAEMON_DIAG_UNSUPPORTED, "", "当前 KSU 模块版本暂不支持免 Root 完整诊断指令，已降级为基础诊断");
                }
                if (isBattUnlockAction) {
                    return new Result(22, "", "当前 KSU 模块版本暂不支持免 Root 电池解容，请升级模块或授予 Root 权限");
                }
                return new Result(22, "", "当前 KSU 模块不支持 KSU 联动控制 DTBO，请升级模块或授予 Root 权限");
            }
            if (init.code == ERR_ROOT_DENIED) {
                if (forceRoot) return new Result(ERR_ROOT_DENIED, "", "当前已锁定「独立 Root」，请授予 Root 权限或切换通道");
                if (forceKsu) return new Result(ERR_CHANNEL_UNAVAILABLE, "", "未检测到已启用的 KSU 模块联动通道，请先启用模块或切换为「独立 Root」");
            }
            return init;
        }

        StringBuilder cmd = new StringBuilder();
        if (!isBattUnlockAction) {
            if (forceRoot) cmd.append("export ONEPPS_FORCE_STANDALONE=1; ");
            else if (forceKsu) cmd.append("export ONEPPS_FORCE_KSU=1; ");
        }
        cmd.append("/system/bin/sh '").append(WORK_DIR).append("/onepps_ctl.sh' ").append(action);
        if (!c1.isEmpty()) cmd.append(' ').append(c1);
        if (!c2.isEmpty()) cmd.append(' ').append(c2);

        boolean useIsolatedSu = action.startsWith("dtbo_") || "diag".equals(action) || "reboot".equals(action);
        Result res = useIsolatedSu ? execSu(cmd.toString(), timeout) : execSuFast(cmd.toString(), timeout);
        if (res.code == 127 || (res.code != 0 && res.stderr.contains("No such file"))) {
            payloadSynced = false;
            Result reinit = ensureReadyAndChannel(ctx, true, channelMode);
            if (reinit.code == 0) {
                res = useIsolatedSu ? execSu(cmd.toString(), timeout) : execSuFast(cmd.toString(), timeout);
            }
        }
        if (forceKsu && res.code == 14) {
            String msg = res.stderr.trim().isEmpty()
                    ? "未检测到已启用的 KSU 模块，请先启用模块或切换为「独立 Root」" : res.stderr.trim();
            return new Result(ERR_CHANNEL_UNAVAILABLE, res.stdout, msg);
        }
        return res;
    }

    private static boolean isValidCtlArgs(String action, String c1, String c2) {
        if ("dtbo_mode".equals(action)) {
            return ("enable".equals(c1) || "recheck".equals(c1) || "promote".equals(c1) || "select_static".equals(c1)) && c2.isEmpty();
        }
        if ("dtbo_apply".equals(action)) {
            return ("stock".equals(c1) || "pps33".equals(c1) || "pps55".equals(c1)) && c2.isEmpty();
        }
        if ("batt_unlock_status".equals(action)) return c1.isEmpty() && c2.isEmpty();
        if ("batt_unlock_preset".equals(action)) return ("stock".equals(c1) || "standard".equals(c1)) && c2.isEmpty();
        if ("batt_unlock_param".equals(action)) {
            return ("term".equals(c1) || "shut".equals(c1) || "fv_max".equals(c1) || "fv_min".equals(c1)
                    || "fv_both".equals(c1) || "dec_delta".equals(c1) || "reserve_soc".equals(c1)
                    || "boot".equals(c1) || "clear_deep".equals(c1) || "clear_fuse".equals(c1))
                    && c2.matches("^[0-9]{1,4}$");
        }
        if ("batt_unlock_batch".equals(action)) {
            return c1.matches("^[0-9]{1,4},[0-9]{1,4},[0-9]{1,4},[0-9]{1,4},[0-9]{1,3}$") && c2.isEmpty();
        }
        return (c1.isEmpty() || c1.matches("^[0-9]{1,3}$")) && (c2.isEmpty() || c2.matches("^[0-9]{1,3}$"));
    }

    public static String probeChannelSnapshot(Context ctx) {
        String mode = getChannelMode(ctx);
        boolean daemonReachable = isDaemonReachable();
        Result suCheck = execSu("id -u", 4000);
        boolean suOk = suCheck.code == 0 && "0".equals(suCheck.stdout.trim());
        StringBuilder sb = new StringBuilder();
        sb.append("channel_pref=").append(mode).append('\n');
        sb.append("daemon_socket_reachable=").append(daemonReachable ? "1" : "0").append('\n');
        sb.append("su_root_available=").append(suOk ? "1" : "0").append('\n');
        sb.append("payload_stamp=").append(PAYLOAD_STAMP).append('\n');
        return sb.toString();
    }

    public static Map<String, String> parseKv(String text) {
        Map<String, String> map = new HashMap<>();
        if (text == null) return map;
        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            int i = line.indexOf('=');
            if (i > 0) {
                map.put(line.substring(0, i).trim(), line.substring(i + 1).trim());
            }
        }
        return map;
    }
}
