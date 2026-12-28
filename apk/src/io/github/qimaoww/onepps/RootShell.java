package io.github.qimaoww.onepps;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class RootShell {
    public static final String WORK_DIR = "/data/adb/onepps";
    public static final String PAYLOAD_STAMP = "127_r8c";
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
            "dtbo_status", "dtbo_mode", "dtbo_apply", "reboot"
    ));

    private static volatile boolean payloadSynced = false;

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
        if (payloadSynced && !force) {
            return new Result(0, "ok", "");
        }

        String probeCmd =
                "if [ \"$(id -u)\" != \"0\" ]; then exit 13; fi; " +
                "if [ -x '" + WORK_DIR + "/onepps_ctl.sh' ] && [ \"$(cat '" + WORK_DIR + "/.apk_ver' 2>/dev/null)\" = '" + PAYLOAD_STAMP + "' ]; then " +
                "  echo READY; exit 0; " +
                "fi; " +
                "echo NEED_SYNC";
        Result probe = execSu(probeCmd, 6000);
        if (probe.code != 0) {
            payloadSynced = false;
            return new Result(ERR_ROOT_DENIED, "", "请刷入 KSU 模块启用 KSU 联动，或授予 Root 权限");
        }

        if (!force && "READY".equals(probe.stdout.trim())) {
            payloadSynced = true;
            return new Result(0, "READY", "");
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
                    "find '" + WORK_DIR + "' -type d -exec chmod 755 {} + && " +
                    "find '" + WORK_DIR + "' -type f -name '*.sh' -exec chmod 755 {} + && " +
                    "find '" + WORK_DIR + "' -type f ! -name '*.sh' -exec chmod 644 {} +";

            Result syncRes = execSu(cmd, 15000);
            if (syncRes.code != 0) {
                return new Result(syncRes.code, syncRes.stdout,
                        syncRes.stderr.isEmpty() ? "初始化 OnePPS 运行目录失败" : syncRes.stderr);
            }
            payloadSynced = true;
            return new Result(0, "synced", "");
        } catch (IOException e) {
            return new Result(-2, "", "释放内置驱动载荷失败: " + e.getMessage());
        }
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
        if ("dtbo_mode".equals(action)) {
            if (!("enable".equals(c1) || "recheck".equals(c1) || "promote".equals(c1) || "select_static".equals(c1)) || !c2.isEmpty()) {
                return new Result(-22, "", "参数格式无效");
            }
        } else if ("dtbo_apply".equals(action)) {
            if (!("stock".equals(c1) || "pps33".equals(c1) || "pps55".equals(c1)) || !c2.isEmpty()) {
                return new Result(-22, "", "参数格式无效");
            }
        } else {
            if (!c1.isEmpty() && !c1.matches("^[0-9]{1,3}$")) {
                return new Result(-22, "", "参数格式无效");
            }
            if (!c2.isEmpty() && !c2.matches("^[0-9]{1,3}$")) {
                return new Result(-22, "", "参数格式无效");
            }
        }

        long timeout;
        if ("dtbo_mode".equals(action) || "dtbo_apply".equals(action)) {
            timeout = 95000;
        } else if ("dtbo_status".equals(action)) {
            timeout = 65000;
        } else if ("diag".equals(action)) {
            timeout = 35000;
        } else if ("apply".equals(action) || "disable".equals(action) || "set_boost".equals(action)) {
            timeout = 15000;
        } else {
            timeout = 10000;
        }

        String channelMode = getChannelMode(ctx);
        boolean forceRoot = CHANNEL_ROOT.equals(channelMode);
        boolean forceKsu = CHANNEL_KSU.equals(channelMode);

        // 1. Primary path: Rootless KSU daemon socket (@onepps_ctl) unless forced to standalone Root
        boolean oldDaemonReject = false;
        if (!forceRoot) {
            Result daemonRes = callDaemon(action, c1, c2, (int) timeout);
            if (daemonRes != null) {
                if (daemonRes.code == 22 && "INVALID_CMD".equals(daemonRes.stderr.trim())
                        && (action.startsWith("dtbo_") || "reboot".equals(action) || "diag".equals(action))) {
                    oldDaemonReject = true;
                } else {
                    return daemonRes;
                }
            }
        }

        // 2. Universal Root path (auto-links KSU module, forces KSU, or forces standalone payload)
        Result init = ensureReady(ctx, false);
        if (init.code != 0) {
            if (oldDaemonReject) {
                if ("diag".equals(action)) {
                    return new Result(ERR_DAEMON_DIAG_UNSUPPORTED, "", "当前 KSU 模块版本暂不支持免 Root 完整诊断指令，已降级为基础诊断");
                }
                return new Result(22, "", "当前 KSU 模块不支持 KSU 联动控制 DTBO，请升级模块或授予 Root 权限");
            }
            if (init.code == ERR_ROOT_DENIED) {
                if (forceRoot) {
                    return new Result(ERR_ROOT_DENIED, "", "当前已锁定「独立 Root」，请授予 Root 权限或切换通道");
                }
                if (forceKsu) {
                    return new Result(ERR_CHANNEL_UNAVAILABLE, "", "未检测到已启用的 KSU 模块联动通道，请先启用模块或切换为「独立 Root」");
                }
            }
            return init;
        }

        StringBuilder cmd = new StringBuilder();
        if (forceRoot) {
            cmd.append("export ONEPPS_FORCE_STANDALONE=1; ");
        } else if (forceKsu) {
            cmd.append("export ONEPPS_FORCE_KSU=1; ");
        }
        cmd.append("/system/bin/sh '").append(WORK_DIR).append("/onepps_ctl.sh' ").append(action);
        if (!c1.isEmpty()) cmd.append(' ').append(c1);
        if (!c2.isEmpty()) cmd.append(' ').append(c2);

        Result res = execSu(cmd.toString(), timeout);
        if (res.code == 127 || (res.code != 0 && res.stderr.contains("No such file"))) {
            payloadSynced = false;
            Result reinit = ensureReady(ctx, true);
            if (reinit.code == 0) {
                res = execSu(cmd.toString(), timeout);
            }
        }
        if (forceKsu && res.code == 14) {
            String msg = res.stderr.trim().isEmpty()
                    ? "未检测到已启用的 KSU 模块，请先启用模块或切换为「独立 Root」"
                    : res.stderr.trim();
            return new Result(ERR_CHANNEL_UNAVAILABLE, res.stdout, msg);
        }
        return res;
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
