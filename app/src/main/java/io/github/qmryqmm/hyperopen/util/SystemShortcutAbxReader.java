package io.github.qmryqmm.hyperopen.util;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Root 兜底系统快捷方式读取器：
 * 当 SystemUI 尚未重启挂载或缺少宿主权限时，通过 su 批量读取 `/data/system_ce/<uid>/shortcut_service/packages/*.xml`
 * 并使用 {@link AbxXmlDecoder} 解码，同时支持解析单条快捷方式明文 Intent 与 Pinned 位图图标。
 */
public final class SystemShortcutAbxReader {
    private static final String TAG = "HyperOpen_ScAbx";
    private static final String MARK_BEGIN_PREFIX = "===HO_FILE:";
    private static final String MARK_BEGIN_SUFFIX = "===";
    private static final String MARK_END = "===HO_END===";
    private static final long ROOT_QUERY_TIMEOUT_MS = 8_000L;
    private static final long ROOT_SINGLE_TIMEOUT_MS = 4_000L;
    private static final int MAX_STDOUT_BYTES = 4 * 1024 * 1024;
    private static final int MAX_ICON_PX = 128;

    private SystemShortcutAbxReader() {}

    /** 通过 Root 批量读取指定用户列表的全部系统快捷方式元数据。 */
    public static SystemShortcutBridge.QueryResult queryViaRoot(Context ctx, List<Integer> userIds) {
        if (ctx == null) {
            return new SystemShortcutBridge.QueryResult(false, false, new ArrayList<>(), "Context 为空", "root_abx");
        }
        List<Integer> targets = new ArrayList<>();
        if (userIds != null) {
            for (Integer id : userIds) {
                if (id != null && id >= 0 && !targets.contains(id)) {
                    targets.add(id);
                }
            }
        }
        if (targets.isEmpty()) {
            targets.add(0);
        }

        List<SystemShortcutBridge.ShortcutMeta> out = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        boolean anyRootSuccess = false;
        String lastError = "";

        for (int uid : targets) {
            String dir = "/data/system_ce/" + uid + "/shortcut_service/packages";
            String cmd = "for f in " + dir + "/*.xml; do "
                    + "[ -f \"$f\" ] || continue; "
                    + "echo \"" + MARK_BEGIN_PREFIX + "$(basename \"$f\")" + MARK_BEGIN_SUFFIX + "\"; "
                    + "(base64 \"$f\" 2>/dev/null || toybox base64 \"$f\" 2>/dev/null); "
                    + "echo \"" + MARK_END + "\"; "
                    + "done";
            ShellOutput res = runRootCommand(cmd, ROOT_QUERY_TIMEOUT_MS);
            if (!res.executed) {
                lastError = res.error.isEmpty() ? "未获取到 Root 权限" : res.error;
                continue;
            }
            if (res.exitCode != 0 && res.stdout.isEmpty()) {
                lastError = res.error.isEmpty() ? ("Root 命令退出码 " + res.exitCode) : res.error;
                continue;
            }
            anyRootSuccess = true;
            parseBatchedPackagesOutput(pm, uid, res.stdout, out);
        }

        if (!anyRootSuccess && out.isEmpty()) {
            return new SystemShortcutBridge.QueryResult(false, false, out, lastError, "root_abx");
        }
        return new SystemShortcutBridge.QueryResult(false, true, out, "", "root_abx");
    }

    /** 通过 Root 解析指定快捷方式为可直接用于 `am start` 的标准 Intent URI（兜底启动测试用）。 */
    public static String resolveLaunchIntentUriViaRoot(
            Context ctx, String pkg, String shortcutId, int userId) {
        if (pkg == null || pkg.trim().isEmpty() || shortcutId == null || shortcutId.trim().isEmpty()) {
            return null;
        }
        String cleanPkg = pkg.trim();
        if (!isSafePackageFileToken(cleanPkg)) {
            return null;
        }
        int uid = Math.max(0, userId);
        String file = "/data/system_ce/" + uid + "/shortcut_service/packages/" + cleanPkg + ".xml";
        String cmd = "if [ -f " + quoteForSh(file) + " ]; then "
                + "(base64 " + quoteForSh(file) + " 2>/dev/null || toybox base64 " + quoteForSh(file) + " 2>/dev/null); "
                + "fi";
        ShellOutput res = runRootCommand(cmd, ROOT_SINGLE_TIMEOUT_MS);
        if (!res.executed || res.stdout.trim().isEmpty()) {
            return null;
        }
        try {
            byte[] xmlBytes = Base64.decode(res.stdout.trim(), Base64.DEFAULT);
            List<AbxXmlDecoder.ParsedShortcutRecord> records =
                    AbxXmlDecoder.parsePackageShortcuts(xmlBytes, cleanPkg, uid);
            for (AbxXmlDecoder.ParsedShortcutRecord rec : records) {
                if (shortcutId.trim().equals(rec.shortcutId)) {
                    return buildLaunchUriFromRecord(rec);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Root ABX 解析单条快捷方式 Intent 失败: " + cleanPkg + "/" + shortcutId, t);
        }
        return null;
    }

    /** 通过 Root 读取系统持久化的 Pinned 位图图标并压缩为 <=128px PNG。 */
    public static byte[] readBitmapIconViaRoot(String bitmapPath) {
        if (bitmapPath == null) return null;
        String path = bitmapPath.trim();
        if (!isSafeShortcutBitmapPath(path)) {
            return null;
        }
        String cmd = "if [ -f " + quoteForSh(path) + " ]; then "
                + "(base64 " + quoteForSh(path) + " 2>/dev/null || toybox base64 " + quoteForSh(path) + " 2>/dev/null); "
                + "fi";
        ShellOutput res = runRootCommand(cmd, ROOT_SINGLE_TIMEOUT_MS);
        if (!res.executed || res.stdout.trim().isEmpty()) {
            return null;
        }
        try {
            byte[] raw = Base64.decode(res.stdout.trim(), Base64.DEFAULT);
            if (raw == null || raw.length == 0) return null;
            Bitmap bmp = BitmapFactory.decodeByteArray(raw, 0, raw.length);
            if (bmp == null) return null;
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            if (w <= 0 || h <= 0) {
                bmp.recycle();
                return null;
            }
            if (w > MAX_ICON_PX || h > MAX_ICON_PX) {
                float scale = Math.min((float) MAX_ICON_PX / w, (float) MAX_ICON_PX / h);
                int tw = Math.max(1, Math.round(w * scale));
                int th = Math.max(1, Math.round(h * scale));
                Bitmap scaled = Bitmap.createScaledBitmap(bmp, tw, th, true);
                if (scaled != bmp) {
                    bmp.recycle();
                    bmp = scaled;
                }
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, bos);
            bmp.recycle();
            return bos.toByteArray();
        } catch (Throwable t) {
            Log.w(TAG, "Root 读取快捷方式位图图标失败: " + path, t);
            return null;
        }
    }

    private static void parseBatchedPackagesOutput(
            PackageManager pm,
            int userId,
            String stdout,
            List<SystemShortcutBridge.ShortcutMeta> out) {
        if (stdout == null || stdout.isEmpty()) return;
        String currentFile = null;
        StringBuilder b64 = new StringBuilder();
        String[] lines = stdout.split("\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.startsWith(MARK_BEGIN_PREFIX) && line.endsWith(MARK_BEGIN_SUFFIX)) {
                currentFile = line.substring(
                        MARK_BEGIN_PREFIX.length(),
                        line.length() - MARK_BEGIN_SUFFIX.length()).trim();
                b64.setLength(0);
            } else if (MARK_END.equals(line)) {
                if (currentFile != null && b64.length() > 0) {
                    String fallbackPkg = currentFile.endsWith(".xml")
                            ? currentFile.substring(0, currentFile.length() - 4)
                            : currentFile;
                    decodeOnePackage(pm, userId, fallbackPkg, b64.toString(), out);
                }
                currentFile = null;
                b64.setLength(0);
            } else if (currentFile != null && !line.isEmpty()) {
                b64.append(line);
            }
        }
    }

    private static void decodeOnePackage(
            PackageManager pm,
            int userId,
            String fallbackPkg,
            String base64Payload,
            List<SystemShortcutBridge.ShortcutMeta> out) {
        try {
            byte[] xmlBytes = Base64.decode(base64Payload, Base64.DEFAULT);
            List<AbxXmlDecoder.ParsedShortcutRecord> records =
                    AbxXmlDecoder.parsePackageShortcuts(xmlBytes, fallbackPkg, userId);
            if (records.isEmpty()) return;

            Resources pkgRes = null;
            boolean resLookedUp = false;

            for (AbxXmlDecoder.ParsedShortcutRecord rec : records) {
                String label = rec.title;
                if (label.isEmpty() && rec.titleResId != 0 && pm != null) {
                    if (!resLookedUp) {
                        resLookedUp = true;
                        try {
                            pkgRes = pm.getResourcesForApplication(rec.packageName);
                        } catch (Throwable ignored) {}
                    }
                    if (pkgRes != null) {
                        try {
                            label = pkgRes.getString(rec.titleResId).trim();
                        } catch (Throwable ignored) {}
                    }
                }
                if (label.isEmpty()) {
                    label = !rec.text.isEmpty() ? rec.text : rec.shortcutId;
                }

                SystemShortcutBridge.ShortcutMeta meta = new SystemShortcutBridge.ShortcutMeta();
                meta.packageName = rec.packageName;
                meta.shortcutId = rec.shortcutId;
                meta.shortLabel = label;
                meta.longLabel = !rec.text.isEmpty() ? rec.text : label;
                meta.userId = userId;
                meta.isPinned = rec.isPinned();
                meta.isDynamic = rec.isDynamic();
                meta.isManifest = rec.isManifest();
                meta.rank = rec.rank;
                meta.iconResId = rec.iconResId;
                meta.iconResName = rec.iconResName;
                meta.hasBitmapIcon = rec.hasBitmapIcon();
                meta.bitmapPath = rec.bitmapPath;
                out.add(meta);
            }
        } catch (Throwable t) {
            Log.w(TAG, "解码快捷方式 XML 失败: pkg=" + fallbackPkg + ", user=" + userId, t);
        }
    }

    private static String buildLaunchUriFromRecord(AbxXmlDecoder.ParsedShortcutRecord rec) {
        if (rec == null || rec.intentBase == null || rec.intentBase.isEmpty()) {
            return null;
        }
        try {
            Intent intent = Intent.parseUri(rec.intentBase, Intent.URI_INTENT_SCHEME);
            for (AbxXmlDecoder.ParsedExtra ex : rec.extras) {
                if (ex.name.isEmpty()) continue;
                switch (ex.type) {
                    case "int":
                        try {
                            intent.putExtra(ex.name, Integer.parseInt(ex.value.trim()));
                        } catch (NumberFormatException ignored) {}
                        break;
                    case "long":
                        try {
                            intent.putExtra(ex.name, Long.parseLong(ex.value.trim()));
                        } catch (NumberFormatException ignored) {}
                        break;
                    case "boolean":
                        intent.putExtra(ex.name, "true".equalsIgnoreCase(ex.value.trim()));
                        break;
                    case "float":
                        try {
                            intent.putExtra(ex.name, Float.parseFloat(ex.value.trim()));
                        } catch (NumberFormatException ignored) {}
                        break;
                    default:
                        intent.putExtra(ex.name, ex.value);
                        break;
                }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return intent.toUri(Intent.URI_INTENT_SCHEME);
        } catch (Throwable t) {
            Log.w(TAG, "组装兜底 Intent URI 失败: " + rec.intentBase, t);
            return null;
        }
    }

    private static boolean isSafePackageFileToken(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.contains("/") || pkg.contains("..") || pkg.contains("\\")) {
            return false;
        }
        for (int i = 0; i < pkg.length(); i++) {
            char c = pkg.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    private static boolean isSafeShortcutBitmapPath(String path) {
        return path.startsWith("/data/system_ce/")
                && path.contains("/shortcut_service/bitmaps/")
                && path.endsWith(".png")
                && !path.contains("..")
                && !path.contains("\n")
                && !path.contains("\r");
    }

    private static String quoteForSh(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static final class ShellOutput {
        boolean executed = false;
        int exitCode = -1;
        String stdout = "";
        String error = "";
    }

    private static ShellOutput runRootCommand(String cmd, long timeoutMs) {
        ShellOutput out = new ShellOutput();
        String[] suBins = {"su", "/system/bin/su"};
        Process process = null;
        try {
            for (String bin : suBins) {
                try {
                    process = new ProcessBuilder(bin, "-c", cmd).start();
                    break;
                } catch (IOException ignored) {}
            }
            if (process == null) {
                out.error = "找不到 su 可执行文件";
                return out;
            }
            out.executed = true;
            try {
                process.getOutputStream().close();
            } catch (Throwable ignored) {}

            final Process p = process;
            final ByteArrayOutputStream stdoutBuf = new ByteArrayOutputStream();
            final ByteArrayOutputStream stderrBuf = new ByteArrayOutputStream();
            Thread tOut = new Thread(() -> drainQuiet(p.getInputStream(), stdoutBuf, MAX_STDOUT_BYTES), "HO-ScAbx-Out");
            Thread tErr = new Thread(() -> drainQuiet(p.getErrorStream(), stderrBuf, 16384), "HO-ScAbx-Err");
            tOut.setDaemon(true);
            tErr.setDaemon(true);
            tOut.start();
            tErr.start();

            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                out.error = "Root 读取快捷方式超时";
                return out;
            }
            try { tOut.join(300L); } catch (InterruptedException ignored) {}
            try { tErr.join(300L); } catch (InterruptedException ignored) {}

            out.exitCode = p.exitValue();
            out.stdout = new String(stdoutBuf.toByteArray(), StandardCharsets.UTF_8);
            out.error = new String(stderrBuf.toByteArray(), StandardCharsets.UTF_8).trim();
            return out;
        } catch (Throwable t) {
            out.error = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            return out;
        } finally {
            if (process != null) {
                try { process.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    private static void drainQuiet(InputStream is, ByteArrayOutputStream out, int maxBytes) {
        try {
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while ((n = is.read(buf)) != -1) {
                if (total < maxBytes) {
                    int keep = Math.min(n, maxBytes - total);
                    out.write(buf, 0, keep);
                    total += keep;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { is.close(); } catch (Throwable ignored) {}
        }
    }
}
