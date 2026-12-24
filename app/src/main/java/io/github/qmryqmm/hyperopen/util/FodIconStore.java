package io.github.qmryqmm.hyperopen.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.regex.Pattern;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;

/**
 * 自定义指纹图标资产存储（Direct Boot DE 存储）：
 * 负责安全文件名校验、导入转码（动图原样校验保存 / 静态图自动缩放为 PNG）、
 * 槽位同步复制、清理以及 SystemUI 跨进程只读加载（Provider 优先、DE 文件兜底）。
 */
public final class FodIconStore {
    private static final String TAG = "HyperOpen_FodIconStore";

    public static final String SLOT_AOD = "aod";
    public static final String SLOT_LOCK = "lock";
    public static final String DIR_NAME = "fod_icons";
    public static final String PROVIDER_PATH_SEGMENT = "fod_icon";

    public static final int MAX_INPUT_BYTES = 12 * 1024 * 1024;
    public static final int MAX_ANIMATED_BYTES = 8 * 1024 * 1024;
    public static final int MAX_STATIC_DIM = 512;
    public static final int MAX_ANIMATED_DIM = 360;
    public static final int MAX_GIF_FRAMES = 60;

    private static final Pattern ASSET_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]{1,80}$");
    private static final String SYSTEMUI_FALLBACK_DIR =
            "/data/user_de/0/" + HyperOpenConfig.PACKAGE_NAME + "/files/" + DIR_NAME;

    private FodIconStore() {}

    /** 导入结果对象。 */
    public static final class ImportResult {
        public final boolean ok;
        public final String assetId;
        public final boolean isAnimated;
        public final String message;

        private ImportResult(boolean ok, String assetId, boolean isAnimated, String message) {
            this.ok = ok;
            this.assetId = assetId;
            this.isAnimated = isAnimated;
            this.message = message;
        }

        public static ImportResult success(String assetId, boolean isAnimated, String message) {
            return new ImportResult(true, assetId, isAnimated, message);
        }

        public static ImportResult fail(String message) {
            return new ImportResult(false, "", false, message);
        }
    }

    /** 严格校验资产文件名：禁止空串、超长、路径分隔符与 ".." 穿越。 */
    public static boolean isValidAssetId(String id) {
        if (id == null || id.isEmpty() || id.length() > 80) {
            return false;
        }
        if (id.contains("..") || id.contains("/") || id.contains("\\")) {
            return false;
        }
        return ASSET_ID_PATTERN.matcher(id).matches();
    }

    /** 返回 Direct Boot DE 存储目录（未解锁阶段也可读取）。 */
    public static File getStorageDir(Context ctx) {
        File dir = new File(DePrefs.deContext(ctx).getFilesDir(), DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /** 解析经过严格校验后的本地资产文件对象，不合法返回 null。 */
    public static File resolveAssetFile(Context ctx, String assetId) {
        if (ctx == null || !isValidAssetId(assetId)) {
            return null;
        }
        try {
            File dir = getStorageDir(ctx);
            File target = new File(dir, assetId);
            String dirPath = dir.getCanonicalPath();
            String targetPath = target.getCanonicalPath();
            if (!targetPath.startsWith(dirPath + File.separator)) {
                return null;
            }
            return target;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 从系统相册/文件选择器 Uri 导入自定义指纹图标（需在 IO 线程调用）。 */
    public static ImportResult importFromUri(Context ctx, String slot, Uri uri) {
        if (ctx == null || uri == null || (!SLOT_AOD.equals(slot) && !SLOT_LOCK.equals(slot))) {
            return ImportResult.fail("参数无效");
        }
        byte[] bytes;
        try {
            bytes = readUriWithLimit(ctx, uri, MAX_INPUT_BYTES);
        } catch (FileTooLargeException e) {
            return ImportResult.fail("图片体积超过 12 MB 上限");
        } catch (Throwable t) {
            Log.w(TAG, "读取所选图片失败", t);
            return ImportResult.fail("无法读取所选图片");
        }
        if (bytes == null || bytes.length == 0) {
            return ImportResult.fail("所选图片内容为空");
        }

        long ts = System.currentTimeMillis();
        // 1. GIF 分支：多帧且不超过上限直接原样保存，单帧回退为静态 PNG 节省体积
        if (GifFrameDecoder.isGif(bytes)) {
            GifFrameDecoder.ProbeResult probe = GifFrameDecoder.probe(bytes);
            if (probe != null && probe.frameCount > 1) {
                if (bytes.length > MAX_ANIMATED_BYTES) {
                    return ImportResult.fail("GIF 动图体积超过 8 MB 上限");
                }
                String assetId = slot + "_" + ts + ".gif";
                if (!writeAssetAndCleanupOld(ctx, slot, assetId, bytes)) {
                    return ImportResult.fail("保存 GIF 文件失败");
                }
                return ImportResult.success(assetId, true, "已导入 GIF 动图（" + probe.frameCount + " 帧）");
            }
        }

        // 2. 动态 WebP 分支：原样保存供 SystemUI ImageDecoder 播放
        if (GifFrameDecoder.isAnimatedWebp(bytes)) {
            if (bytes.length > MAX_ANIMATED_BYTES) {
                return ImportResult.fail("动态 WebP 体积超过 8 MB 上限");
            }
            String assetId = slot + "_" + ts + ".webp";
            if (!writeAssetAndCleanupOld(ctx, slot, assetId, bytes)) {
                return ImportResult.fail("保存动态 WebP 文件失败");
            }
            return ImportResult.success(assetId, true, "已导入动态 WebP");
        }

        // 3. 静态图片（PNG / JPEG / 静态 WebP / HEIF / BMP / 单帧 GIF）统一经 ImageDecoder 缩放转无损 PNG
        byte[] pngBytes;
        try {
            ImageDecoder.Source src = ImageDecoder.createSource(bytes);
            Bitmap bmp = ImageDecoder.decodeBitmap(src, (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w = info.getSize().getWidth();
                int h = info.getSize().getHeight();
                int maxEdge = Math.max(w, h);
                if (maxEdge > MAX_STATIC_DIM && w > 0 && h > 0) {
                    float ratio = (float) MAX_STATIC_DIM / (float) maxEdge;
                    int tw = Math.max(1, Math.round(w * ratio));
                    int th = Math.max(1, Math.round(h * ratio));
                    decoder.setTargetSize(tw, th);
                }
            });
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    return ImportResult.fail("静态图片编码 PNG 失败");
                }
                pngBytes = out.toByteArray();
            } finally {
                if (!bmp.isRecycled()) {
                    bmp.recycle();
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "解码静态图片失败", t);
            return ImportResult.fail("不支持或已损坏的图片格式");
        }

        String assetId = slot + "_" + ts + ".png";
        if (!writeAssetAndCleanupOld(ctx, slot, assetId, pngBytes)) {
            return ImportResult.fail("保存 PNG 文件失败");
        }
        return ImportResult.success(assetId, false, "已导入静态图片");
    }

    /** 将指定资产复制到另一槽位并生成新 assetId（清理目标槽位旧文件）。 */
    public static String copySlotAsset(Context ctx, String fromAssetId, String toSlot) {
        if (ctx == null || !isValidAssetId(fromAssetId) || (!SLOT_AOD.equals(toSlot) && !SLOT_LOCK.equals(toSlot))) {
            return null;
        }
        byte[] bytes = readAssetBytesLocal(ctx, fromAssetId);
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        String ext = ".png";
        int dot = fromAssetId.lastIndexOf('.');
        if (dot >= 0 && dot < fromAssetId.length() - 1) {
            ext = fromAssetId.substring(dot).toLowerCase();
            if (!".gif".equals(ext) && !".webp".equals(ext) && !".png".equals(ext)) {
                ext = ".png";
            }
        }
        String newAssetId = toSlot + "_" + System.currentTimeMillis() + ext;
        if (!writeAssetAndCleanupOld(ctx, toSlot, newAssetId, bytes)) {
            return null;
        }
        return newAssetId;
    }

    /** 安全删除单个资产文件。 */
    public static void deleteAsset(Context ctx, String assetId) {
        File f = resolveAssetFile(ctx, assetId);
        if (f != null && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /** 清理指定槽位下的全部历史资产文件。 */
    public static void deleteSlotAssets(Context ctx, String slot) {
        if (ctx == null || (!SLOT_AOD.equals(slot) && !SLOT_LOCK.equals(slot))) {
            return;
        }
        String prefix = slot + "_";
        File dir = getStorageDir(ctx);
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f.isFile() && f.getName().startsWith(prefix)) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    /** App 进程直读 DE 存储中的资产字节（供实时预览使用）。 */
    public static byte[] readAssetBytesLocal(Context ctx, String assetId) {
        File f = resolveAssetFile(ctx, assetId);
        if (f == null || !f.exists() || !f.isFile()) {
            return null;
        }
        try (FileInputStream fis = new FileInputStream(f)) {
            return readStreamWithLimit(fis, MAX_ANIMATED_BYTES);
        } catch (Throwable t) {
            Log.w(TAG, "本地读取资产失败: " + assetId, t);
            return null;
        }
    }

    /**
     * SystemUI 进程跨进程读取资产字节：优先通过 SettingsProvider.openFile，
     * 不可达时兜底直读 /data/user_de/0/<pkg>/files/fod_icons/<assetId>。
     */
    public static byte[] readAssetBytesForSystemUi(Context ctx, String assetId) {
        if (ctx == null || !isValidAssetId(assetId)) {
            return null;
        }
        Uri uri = Uri.parse("content://" + HyperOpenConfig.PACKAGE_NAME + ".provider/"
                + PROVIDER_PATH_SEGMENT + "/" + assetId);
        try (ParcelFileDescriptor pfd = ctx.getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd != null) {
                try (FileInputStream fis = new FileInputStream(pfd.getFileDescriptor())) {
                    return readStreamWithLimit(fis, MAX_ANIMATED_BYTES);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "通过 Provider 读取指纹图标失败，尝试 DE 文件兜底: " + assetId + " (" + t.getMessage() + ")");
        }

        try {
            File fallback = new File(SYSTEMUI_FALLBACK_DIR, assetId);
            if (fallback.exists() && fallback.isFile() && fallback.canRead()) {
                try (FileInputStream fis = new FileInputStream(fallback)) {
                    return readStreamWithLimit(fis, MAX_ANIMATED_BYTES);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "DE 兜底读取指纹图标失败: " + assetId, t);
        }
        return null;
    }

    /** 设置 DE 存储路径及指定资产文件为全局只读，供 Provider 异常时 SystemUI 兜底直读。 */
    public static void applyWorldReadable(Context ctx, File file) {
        try {
            File dataDir = DePrefs.deContext(ctx).getDataDir();
            //noinspection ResultOfMethodCallIgnored
            dataDir.setReadable(true, false);
            //noinspection ResultOfMethodCallIgnored
            dataDir.setExecutable(true, false);
            File filesDir = DePrefs.deContext(ctx).getFilesDir();
            if (filesDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                filesDir.setReadable(true, false);
                //noinspection ResultOfMethodCallIgnored
                filesDir.setExecutable(true, false);
            }
            File iconDir = getStorageDir(ctx);
            if (iconDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                iconDir.setReadable(true, false);
                //noinspection ResultOfMethodCallIgnored
                iconDir.setExecutable(true, false);
            }
            if (file != null && file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.setReadable(true, false);
            }
        } catch (Throwable ignored) {}
    }

    private static boolean writeAssetAndCleanupOld(Context ctx, String slot, String newAssetId, byte[] bytes) {
        File dir = getStorageDir(ctx);
        File target = new File(dir, newAssetId);
        File temp = new File(dir, newAssetId + ".tmp");
        try {
            try (FileOutputStream fos = new FileOutputStream(temp)) {
                fos.write(bytes);
                fos.getFD().sync();
            }
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            if (!temp.renameTo(target)) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                return false;
            }
            applyWorldReadable(ctx, target);
            // 仅在写入成功后清理同槽位旧文件
            String prefix = slot + "_";
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile() && f.getName().startsWith(prefix) && !f.getName().equals(newAssetId)) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "写入指纹图标资产失败: " + newAssetId, t);
            if (temp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
            return false;
        }
    }

    private static byte[] readUriWithLimit(Context ctx, Uri uri, int maxBytes) throws IOException {
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                return null;
            }
            return readStreamWithLimit(is, maxBytes);
        }
    }

    private static byte[] readStreamWithLimit(InputStream is, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int total = 0;
        int n;
        while ((n = is.read(buf)) >= 0) {
            total += n;
            if (total > maxBytes) {
                throw new FileTooLargeException();
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static final class FileTooLargeException extends IOException {}
}
