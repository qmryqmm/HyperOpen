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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.json.JSONObject;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;

/**
 * 自定义指纹图标资产存储与本地图标库（Direct Boot DE 存储）：
 * 负责安全文件名校验、基于 SHA-256 的去重入库保留、元数据管理、
 * 槽位引用复用、清理以及 SystemUI 跨进程只读加载（Provider 优先、DE 文件兜底）。
 */
public final class FodIconStore {
    private static final String TAG = "HyperOpen_FodIconStore";

    public static final String SLOT_AOD = "aod";
    public static final String SLOT_LOCK = "lock";
    public static final String DIR_NAME = "fod_icons";
    private static final String META_FILE_NAME = "fod_icons_meta.json";
    public static final String PROVIDER_PATH_SEGMENT = "fod_icon";

    public static final int MAX_INPUT_BYTES = 12 * 1024 * 1024;
    public static final int MAX_ANIMATED_BYTES = 8 * 1024 * 1024;
    public static final int MAX_STATIC_DIM = 512;
    public static final int MAX_ANIMATED_DIM = 360;
    public static final int MAX_GIF_FRAMES = 60;

    private static final Pattern ASSET_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]{1,80}$");
    private static final String SYSTEMUI_FALLBACK_DIR =
            "/data/user_de/0/" + HyperOpenConfig.PACKAGE_NAME + "/files/" + DIR_NAME;
    private static final Object META_LOCK = new Object();

    private FodIconStore() {}

    /** 本地指纹图标库条目元数据。 */
    public static final class LocalAsset {
        public final String assetId;
        public final String label;
        public final boolean isAnimated;
        public final long sizeBytes;
        public final long addedAtMs;

        public LocalAsset(String assetId, String label, boolean isAnimated, long sizeBytes, long addedAtMs) {
            this.assetId = assetId;
            this.label = label != null ? label : "";
            this.isAnimated = isAnimated;
            this.sizeBytes = sizeBytes;
            this.addedAtMs = addedAtMs;
        }
    }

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

    /** 校验是否为本地图标库支持的图片文件名（仅允许 .png / .gif / .webp）。 */
    public static boolean isSupportedAssetFileName(String name) {
        if (!isValidAssetId(name)) {
            return false;
        }
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".png") || lower.endsWith(".gif") || lower.endsWith(".webp");
    }

    /** 基于内容 SHA-256 生成确定性本地图标库 ID（lib_<hex16><ext>），实现天然去重。 */
    public static String buildLibraryAssetId(byte[] bytes, String ext) {
        String normalizedExt = ext != null ? ext.trim().toLowerCase(Locale.US) : ".png";
        if (!normalizedExt.startsWith(".")) {
            normalizedExt = "." + normalizedExt;
        }
        if (!".gif".equals(normalizedExt) && !".webp".equals(normalizedExt) && !".png".equals(normalizedExt)) {
            normalizedExt = ".png";
        }
        byte[] source = bytes != null ? bytes : new byte[0];
        String hexPrefix;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(source);
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8 && i < digest.length; i++) {
                int v = digest[i] & 0xFF;
                if (v < 0x10) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            hexPrefix = sb.toString();
        } catch (Throwable t) {
            hexPrefix = Long.toHexString(System.currentTimeMillis());
        }
        return "lib_" + hexPrefix + normalizedExt;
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

    /** 从系统相册/文件选择器 Uri 导入到本地图标库（去重保留，需在 IO 线程调用）。 */
    public static ImportResult importFromUriToLibrary(Context ctx, Uri uri, String label) {
        if (ctx == null || uri == null) {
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
        return importToLibrary(ctx, bytes, label);
    }

    /** 从原始图片/动图字节数组导入到本地图标库（按内容去重保留，需在 IO 线程调用）。 */
    public static ImportResult importToLibrary(Context ctx, byte[] bytes, String label) {
        if (ctx == null) {
            return ImportResult.fail("参数无效");
        }
        if (bytes == null || bytes.length == 0) {
            return ImportResult.fail("所选图片内容为空");
        }
        if (bytes.length > MAX_INPUT_BYTES) {
            return ImportResult.fail("图片体积超过 12 MB 上限");
        }

        // 1. GIF 分支：多帧且不超过上限直接原样保存，单帧回退为静态 PNG 节省体积
        if (GifFrameDecoder.isGif(bytes)) {
            GifFrameDecoder.ProbeResult probe = GifFrameDecoder.probe(bytes);
            if (probe != null && probe.frameCount > 1) {
                if (bytes.length > MAX_ANIMATED_BYTES) {
                    return ImportResult.fail("GIF 动图体积超过 8 MB 上限");
                }
                String assetId = buildLibraryAssetId(bytes, ".gif");
                if (!writeLibraryAsset(ctx, assetId, bytes)) {
                    return ImportResult.fail("保存 GIF 文件失败");
                }
                upsertAssetMeta(ctx, assetId, label, true, System.currentTimeMillis());
                return ImportResult.success(assetId, true, "已导入 GIF 动图（" + probe.frameCount + " 帧）");
            }
        }

        // 2. 动态 WebP 分支：原样保存供 SystemUI ImageDecoder 播放
        if (GifFrameDecoder.isAnimatedWebp(bytes)) {
            if (bytes.length > MAX_ANIMATED_BYTES) {
                return ImportResult.fail("动态 WebP 体积超过 8 MB 上限");
            }
            String assetId = buildLibraryAssetId(bytes, ".webp");
            if (!writeLibraryAsset(ctx, assetId, bytes)) {
                return ImportResult.fail("保存动态 WebP 文件失败");
            }
            upsertAssetMeta(ctx, assetId, label, true, System.currentTimeMillis());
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

        String assetId = buildLibraryAssetId(pngBytes, ".png");
        if (!writeLibraryAsset(ctx, assetId, pngBytes)) {
            return ImportResult.fail("保存 PNG 文件失败");
        }
        upsertAssetMeta(ctx, assetId, label, false, System.currentTimeMillis());
        return ImportResult.success(assetId, false, "已导入静态图片");
    }

    /** 从系统相册/文件选择器 Uri 导入自定义指纹图标（兼容旧槽位签名，底层统一去重入库）。 */
    public static ImportResult importFromUri(Context ctx, String slot, Uri uri) {
        if (ctx == null || uri == null || (!SLOT_AOD.equals(slot) && !SLOT_LOCK.equals(slot))) {
            return ImportResult.fail("参数无效");
        }
        return importFromUriToLibrary(ctx, uri, null);
    }

    /** 从原始图片/动图字节数组导入自定义指纹图标（兼容旧槽位签名，底层统一去重入库）。 */
    public static ImportResult importFromBytes(Context ctx, String slot, byte[] bytes) {
        if (ctx == null || (!SLOT_AOD.equals(slot) && !SLOT_LOCK.equals(slot))) {
            return ImportResult.fail("参数无效");
        }
        return importToLibrary(ctx, bytes, null);
    }

    /** 将指定资产复用到另一槽位（共用同一本地图标库文件，不产生重复拷贝）。 */
    public static String copySlotAsset(Context ctx, String fromAssetId, String toSlot) {
        if (ctx == null || !isValidAssetId(fromAssetId) || (!SLOT_AOD.equals(toSlot) && !SLOT_LOCK.equals(toSlot))) {
            return null;
        }
        File f = resolveAssetFile(ctx, fromAssetId);
        if (f == null || !f.exists() || !f.isFile()) {
            return null;
        }
        applyWorldReadable(ctx, f);
        return fromAssetId;
    }

    /** 列出本地指纹图标库中的全部有效图片/动图，按最近添加时间倒序排列。 */
    public static List<LocalAsset> listLocalAssets(Context ctx) {
        if (ctx == null) {
            return Collections.emptyList();
        }
        File dir = getStorageDir(ctx);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return Collections.emptyList();
        }
        List<File> validFiles = new ArrayList<>();
        for (File f : files) {
            if (f.isFile() && isSupportedAssetFileName(f.getName())) {
                validFiles.add(f);
            }
        }
        List<LocalAsset> result = new ArrayList<>(validFiles.size());
        synchronized (META_LOCK) {
            JSONObject meta = readMetaLocked(ctx);
            boolean metaChanged = false;
            java.util.HashSet<String> presentIds = new java.util.HashSet<>(validFiles.size());
            for (File f : validFiles) {
                String id = f.getName();
                presentIds.add(id);
                String lower = id.toLowerCase(Locale.US);
                JSONObject entry = meta.optJSONObject(id);
                String label = entry != null ? entry.optString("label", "") : "";
                boolean isAnimated = entry != null && entry.has("isAnimated")
                        ? entry.optBoolean("isAnimated", false)
                        : (lower.endsWith(".gif") || lower.endsWith(".webp"));
                long addedAt = entry != null && entry.optLong("addedAt", 0L) > 0L
                        ? entry.optLong("addedAt", 0L)
                        : f.lastModified();
                result.add(new LocalAsset(id, label, isAnimated, f.length(), addedAt));
            }
            Iterator<String> keys = meta.keys();
            List<String> staleKeys = new ArrayList<>();
            while (keys.hasNext()) {
                String k = keys.next();
                if (!presentIds.contains(k)) {
                    staleKeys.add(k);
                }
            }
            for (String k : staleKeys) {
                meta.remove(k);
                metaChanged = true;
            }
            if (metaChanged) {
                writeMetaLocked(ctx, meta);
            }
        }
        result.sort((a, b) -> {
            int cmp = Long.compare(b.addedAtMs, a.addedAtMs);
            if (cmp != 0) return cmp;
            return b.assetId.compareTo(a.assetId);
        });
        return result;
    }

    /** 查询指定本地资产的显示名称，不存在或无记录返回空串。 */
    public static String getAssetLabel(Context ctx, String assetId) {
        if (ctx == null || !isValidAssetId(assetId)) {
            return "";
        }
        synchronized (META_LOCK) {
            JSONObject entry = readMetaLocked(ctx).optJSONObject(assetId);
            return entry != null ? entry.optString("label", "") : "";
        }
    }

    /** 安全删除单个资产文件并移除对应元数据。 */
    public static void deleteAsset(Context ctx, String assetId) {
        File f = resolveAssetFile(ctx, assetId);
        if (f != null && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        if (ctx != null && isValidAssetId(assetId)) {
            synchronized (META_LOCK) {
                JSONObject meta = readMetaLocked(ctx);
                if (meta.has(assetId)) {
                    meta.remove(assetId);
                    writeMetaLocked(ctx, meta);
                }
            }
        }
    }

    /** 批量安全删除多个资产文件并同步清理元数据，返回成功删除的文件数量。 */
    public static int deleteAssets(Context ctx, Collection<String> assetIds) {
        if (ctx == null || assetIds == null || assetIds.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        synchronized (META_LOCK) {
            JSONObject meta = readMetaLocked(ctx);
            boolean metaChanged = false;
            for (String assetId : assetIds) {
                if (!isValidAssetId(assetId)) {
                    continue;
                }
                File f = resolveAssetFile(ctx, assetId);
                if (f != null && f.exists() && f.isFile() && f.delete()) {
                    deleted++;
                }
                if (meta.has(assetId)) {
                    meta.remove(assetId);
                    metaChanged = true;
                }
            }
            if (metaChanged) {
                writeMetaLocked(ctx, meta);
            }
        }
        return deleted;
    }

    /** 清理指定槽位下的全部历史前缀资产文件（仅保留给显式清理调用）。 */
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
        List<String> toDelete = new ArrayList<>();
        for (File f : files) {
            if (f.isFile() && f.getName().startsWith(prefix)) {
                toDelete.add(f.getName());
            }
        }
        if (!toDelete.isEmpty()) {
            deleteAssets(ctx, toDelete);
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

    private static boolean writeLibraryAsset(Context ctx, String assetId, byte[] bytes) {
        File dir = getStorageDir(ctx);
        File target = new File(dir, assetId);
        if (target.exists() && target.isFile() && target.length() > 0) {
            applyWorldReadable(ctx, target);
            return true;
        }
        File temp = new File(dir, assetId + ".tmp");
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
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "写入指纹图标库资产失败: " + assetId, t);
            if (temp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
            return false;
        }
    }

    private static File getMetaFile(Context ctx) {
        return new File(DePrefs.deContext(ctx).getFilesDir(), META_FILE_NAME);
    }

    private static JSONObject readMetaLocked(Context ctx) {
        File metaFile = getMetaFile(ctx);
        if (!metaFile.exists() || !metaFile.isFile()) {
            return new JSONObject();
        }
        try (FileInputStream fis = new FileInputStream(metaFile)) {
            byte[] data = readStreamWithLimit(fis, 512 * 1024);
            if (data.length == 0) {
                return new JSONObject();
            }
            return new JSONObject(new String(data, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.w(TAG, "读取本地图标库元数据失败，将重建", t);
            return new JSONObject();
        }
    }

    private static void writeMetaLocked(Context ctx, JSONObject meta) {
        File metaFile = getMetaFile(ctx);
        File temp = new File(metaFile.getParentFile(), META_FILE_NAME + ".tmp");
        try {
            byte[] data = meta.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(temp)) {
                fos.write(data);
                fos.getFD().sync();
            }
            if (metaFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                metaFile.delete();
            }
            if (!temp.renameTo(metaFile)) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        } catch (Throwable t) {
            Log.w(TAG, "写入本地图标库元数据失败", t);
            if (temp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    private static void upsertAssetMeta(Context ctx, String assetId, String label, boolean isAnimated, long addedAtMs) {
        if (ctx == null || !isValidAssetId(assetId)) {
            return;
        }
        String trimmedLabel = label != null ? label.trim() : "";
        if (trimmedLabel.length() > 60) {
            trimmedLabel = trimmedLabel.substring(0, 60);
        }
        synchronized (META_LOCK) {
            JSONObject meta = readMetaLocked(ctx);
            JSONObject entry = meta.optJSONObject(assetId);
            if (entry == null) {
                entry = new JSONObject();
            }
            try {
                if (!trimmedLabel.isEmpty()) {
                    entry.put("label", trimmedLabel);
                } else if (!entry.has("label")) {
                    entry.put("label", "");
                }
                entry.put("isAnimated", isAnimated);
                entry.put("addedAt", addedAtMs);
                meta.put(assetId, entry);
                writeMetaLocked(ctx, meta);
            } catch (Throwable t) {
                Log.w(TAG, "更新本地图标库元数据失败: " + assetId, t);
            }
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
