package io.github.qmryqmm.hyperopen.util;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 零第三方依赖的纯 Java GIF87a/89a 解码器与静态/动图位图工具：
 * 核心字节/像素解析逻辑不依赖 Android API，便于 JVM 单测直接覆盖。
 */
public final class GifFrameDecoder {

    public static final int DEFAULT_MAX_ANIMATED_DIM = 360;
    public static final int DEFAULT_MAX_GIF_FRAMES = 60;
    public static final int DEFAULT_MAX_FPS = 24;
    /** 帧序列总像素内存上限（ARGB_8888 每像素 4 字节，16 MB ≈ 4M 像素） */
    public static final long MAX_TOTAL_MEMORY_BYTES = 16L * 1024L * 1024L;
    private static final int MAX_GIF_CANVAS_DIM = 4096;
    private static final int DEFAULT_FRAME_DELAY_MS = 100;
    private static final int MIN_EFFECTIVE_DELAY_MS = 16;

    private static final int DISPOSAL_UNSPECIFIED = 0;
    private static final int DISPOSAL_NONE = 1;
    private static final int DISPOSAL_RESTORE_BG = 2;
    private static final int DISPOSAL_RESTORE_PREV = 3;

    private GifFrameDecoder() {}

    /** GIF 探测结果（不分配帧像素缓存）。 */
    public static final class ProbeResult {
        public final int width;
        public final int height;
        public final int frameCount;
        public final int totalDurationMs;

        public ProbeResult(int width, int height, int frameCount, int totalDurationMs) {
            this.width = width;
            this.height = height;
            this.frameCount = frameCount;
            this.totalDurationMs = totalDurationMs;
        }
    }

    /** 纯 Java 单帧 ARGB 像素数据。 */
    public static final class RawFrame {
        public final int[] pixels;
        public final int delayMs;

        public RawFrame(int[] pixels, int delayMs) {
            this.pixels = pixels;
            this.delayMs = delayMs;
        }
    }

    /** 纯 Java 多帧解码结果（含抽帧后的总时长）。 */
    public static final class DecodedRawFrames {
        public final int width;
        public final int height;
        public final List<RawFrame> frames;
        public final int totalDurationMs;

        public DecodedRawFrames(int width, int height, List<RawFrame> frames, int totalDurationMs) {
            this.width = width;
            this.height = height;
            this.frames = frames;
            this.totalDurationMs = totalDurationMs;
        }
    }

    /** Android 位图帧序列解码结果。 */
    public static final class DecodedGif {
        public final Bitmap[] frames;
        public final int[] delaysMs;
        public final int totalDurationMs;
        public final int width;
        public final int height;

        public DecodedGif(Bitmap[] frames, int[] delaysMs, int totalDurationMs, int width, int height) {
            this.frames = frames;
            this.delaysMs = delaysMs;
            this.totalDurationMs = totalDurationMs;
            this.width = width;
            this.height = height;
        }

        public void recycleAll() {
            if (frames == null) return;
            for (Bitmap bmp : frames) {
                if (bmp != null && !bmp.isRecycled()) {
                    bmp.recycle();
                }
            }
        }
    }

    /** 检测是否为 GIF87a 或 GIF89a。 */
    public static boolean isGif(byte[] data) {
        if (data == null || data.length < 6) {
            return false;
        }
        return data[0] == 'G' && data[1] == 'I' && data[2] == 'F'
                && data[3] == '8'
                && (data[4] == '7' || data[4] == '9')
                && data[5] == 'a';
    }

    /**
     * 检测是否为动态 WebP：检查 RIFF....WEBP 头，以及 VP8X 扩展块动画标志位 (0x02) 或 ANIM 块。
     */
    public static boolean isAnimatedWebp(byte[] data) {
        if (data == null || data.length < 16) {
            return false;
        }
        if (data[0] != 'R' || data[1] != 'I' || data[2] != 'F' || data[3] != 'F'
                || data[8] != 'W' || data[9] != 'E' || data[10] != 'B' || data[11] != 'P') {
            return false;
        }
        int offset = 12;
        while (offset + 8 <= data.length) {
            int c0 = data[offset] & 0xFF;
            int c1 = data[offset + 1] & 0xFF;
            int c2 = data[offset + 2] & 0xFF;
            int c3 = data[offset + 3] & 0xFF;
            long chunkSize = readU32LE(data, offset + 4);
            if (chunkSize < 0) {
                break;
            }
            int payloadStart = offset + 8;
            if (c0 == 'V' && c1 == 'P' && c2 == '8' && c3 == 'X') {
                if (payloadStart < data.length && chunkSize >= 1) {
                    int flags = data[payloadStart] & 0xFF;
                    if ((flags & 0x02) != 0) {
                        return true;
                    }
                }
            } else if (c0 == 'A' && c1 == 'N' && c2 == 'I' && c3 == 'M') {
                return true;
            }
            long paddedSize = chunkSize + (chunkSize & 1L);
            long nextOffset = (long) payloadStart + paddedSize;
            if (nextOffset <= offset || nextOffset > data.length) {
                break;
            }
            offset = (int) nextOffset;
        }
        return false;
    }

    /** 按倍速与最大帧率计算单帧实际延时（毫秒），确保不低于 1000/maxFps 且不低于 16ms。 */
    public static int computeEffectiveDelayMs(int rawDelayMs, float speed, int maxFps) {
        int baseDelay = rawDelayMs <= 10 ? DEFAULT_FRAME_DELAY_MS : rawDelayMs;
        float clampedSpeed = (Float.isNaN(speed) || Float.isInfinite(speed))
                ? 1.0f : Math.max(0.50f, Math.min(2.00f, speed));
        int clampedFps = Math.max(1, Math.min(60, maxFps));
        int minFpsDelay = Math.max(MIN_EFFECTIVE_DELAY_MS, Math.round(1000f / clampedFps));
        int scaled = Math.round(baseDelay / clampedSpeed);
        return Math.max(minFpsDelay, scaled);
    }

    /** 快速探测 GIF 宽高、帧数与总时长（不解码像素）。 */
    public static ProbeResult probe(byte[] data) {
        if (!isGif(data)) {
            return null;
        }
        try {
            Parser parser = new Parser(data, false);
            if (!parser.readHeader()) {
                return null;
            }
            int frameCount = 0;
            int totalDuration = 0;
            while (parser.nextBlock()) {
                if (parser.lastBlockWasFrame) {
                    frameCount++;
                    totalDuration += normalizeDelayMs(parser.lastFrameDelayMs);
                }
            }
            if (frameCount <= 0 || parser.logicalWidth <= 0 || parser.logicalHeight <= 0) {
                return null;
            }
            return new ProbeResult(parser.logicalWidth, parser.logicalHeight, frameCount, totalDuration);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 纯 Java 解码 GIF 为 ARGB 像素帧列表，并按 maxFrames / maxFps 做时间累加抽帧，
     * 将被跳过帧的延时并入保留帧，确保总时长与播放节奏不变。
     */
    public static DecodedRawFrames decodeRawFrames(byte[] data, int maxFrames, int maxFps) {
        if (!isGif(data)) {
            return null;
        }
        int frameCap = Math.max(1, Math.min(240, maxFrames));
        int fpsCap = Math.max(1, Math.min(60, maxFps));
        int minIntervalMs = Math.max(MIN_EFFECTIVE_DELAY_MS, Math.round(1000f / fpsCap));
        try {
            Parser parser = new Parser(data, true);
            if (!parser.readHeader()) {
                return null;
            }
            List<int[]> rawPixels = new ArrayList<>();
            List<Integer> rawDelays = new ArrayList<>();
            int totalDuration = 0;

            while (parser.nextBlock()) {
                if (parser.lastBlockWasFrame && parser.lastFramePixels != null) {
                    int delay = normalizeDelayMs(parser.lastFrameDelayMs);
                    rawPixels.add(parser.lastFramePixels);
                    rawDelays.add(delay);
                    totalDuration += delay;
                }
            }
            if (rawPixels.isEmpty()) {
                return null;
            }

            // 第一轮：按 maxFps 合并过密的相邻帧
            List<RawFrame> fpsMerged = new ArrayList<>(rawPixels.size());
            int accumDelay = 0;
            int[] pendingPixels = null;
            for (int i = 0; i < rawPixels.size(); i++) {
                int[] px = rawPixels.get(i);
                int d = rawDelays.get(i);
                if (pendingPixels == null) {
                    pendingPixels = px;
                    accumDelay = d;
                } else if (accumDelay < minIntervalMs) {
                    // 延时累加到当前保留帧，丢弃过密中间帧，保持首帧即时显示与总时长守恒
                    accumDelay += d;
                } else {
                    fpsMerged.add(new RawFrame(pendingPixels, accumDelay));
                    pendingPixels = px;
                    accumDelay = d;
                }
            }
            if (pendingPixels != null) {
                fpsMerged.add(new RawFrame(pendingPixels, accumDelay));
            }

            // 第二轮：若帧数仍超过 maxFrames，按均匀时间/索引抽样并合并延时
            List<RawFrame> finalFrames;
            if (fpsMerged.size() <= frameCap) {
                finalFrames = fpsMerged;
            } else {
                finalFrames = new ArrayList<>(frameCap);
                int n = fpsMerged.size();
                if (frameCap == 1) {
                    finalFrames.add(new RawFrame(fpsMerged.get(0).pixels, totalDuration));
                } else {
                    int lastPicked = -1;
                    for (int k = 0; k < frameCap; k++) {
                        int pick = Math.round(k * (n - 1f) / (frameCap - 1f));
                        if (pick <= lastPicked) {
                            pick = Math.min(n - 1, lastPicked + 1);
                        }
                        int nextPick = (k + 1 < frameCap)
                                ? Math.round((k + 1) * (n - 1f) / (frameCap - 1f))
                                : n;
                        if (nextPick <= pick) {
                            nextPick = Math.min(n, pick + 1);
                        }
                        int sumDelay = 0;
                        for (int j = pick; j < nextPick; j++) {
                            sumDelay += fpsMerged.get(j).delayMs;
                        }
                        finalFrames.add(new RawFrame(fpsMerged.get(pick).pixels, Math.max(1, sumDelay)));
                        lastPicked = pick;
                    }
                    // 修正因取整可能遗漏的尾部时长
                    int mergedTotal = 0;
                    for (RawFrame rf : finalFrames) {
                        mergedTotal += rf.delayMs;
                    }
                    if (mergedTotal != totalDuration && !finalFrames.isEmpty()) {
                        RawFrame tail = finalFrames.get(finalFrames.size() - 1);
                        int adjusted = Math.max(1, tail.delayMs + (totalDuration - mergedTotal));
                        finalFrames.set(finalFrames.size() - 1, new RawFrame(tail.pixels, adjusted));
                    }
                }
            }

            int recomputedTotal = 0;
            for (RawFrame rf : finalFrames) {
                recomputedTotal += rf.delayMs;
            }
            return new DecodedRawFrames(parser.logicalWidth, parser.logicalHeight, finalFrames, recomputedTotal);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 解码 GIF 为 Android ARGB_8888 Bitmap[]，带边长、帧数和总内存上限保护及可选圆形裁切。 */
    public static DecodedGif decodeBitmaps(
            byte[] data,
            int maxDimPx,
            int maxFrames,
            int maxFps,
            boolean circleCrop
    ) {
        if (!isGif(data)) {
            return null;
        }
        int clampedMaxDim = Math.max(32, Math.min(1024, maxDimPx));
        int clampedMaxFrames = Math.max(1, Math.min(120, maxFrames));
        int clampedMaxFps = Math.max(1, Math.min(60, maxFps));
        try {
            DecodedRawFrames raw = decodeRawFrames(data, clampedMaxFrames, clampedMaxFps);
            if (raw == null || raw.frames.isEmpty() || raw.width <= 0 || raw.height <= 0) {
                return null;
            }

            int srcW = raw.width;
            int srcH = raw.height;
            float maxEdge = Math.max(srcW, srcH);
            float scale = maxEdge > clampedMaxDim ? (clampedMaxDim / maxEdge) : 1.0f;
            int targetW = Math.max(1, Math.round(srcW * scale));
            int targetH = Math.max(1, Math.round(srcH * scale));
            int outW = circleCrop ? Math.min(targetW, targetH) : targetW;
            int outH = circleCrop ? Math.min(targetW, targetH) : targetH;

            // 按 16 MB 内存预算进一步动态限制帧数或缩放尺寸
            int frameCount = raw.frames.size();
            long bytesPerFrame = (long) outW * (long) outH * 4L;
            if (bytesPerFrame <= 0) {
                return null;
            }
            long estimatedTotal = bytesPerFrame * frameCount;
            if (estimatedTotal > MAX_TOTAL_MEMORY_BYTES) {
                float shrink = (float) Math.sqrt((double) MAX_TOTAL_MEMORY_BYTES / (double) estimatedTotal);
                targetW = Math.max(32, Math.round(targetW * shrink));
                targetH = Math.max(32, Math.round(targetH * shrink));
                outW = circleCrop ? Math.min(targetW, targetH) : targetW;
                outH = circleCrop ? Math.min(targetW, targetH) : targetH;
                bytesPerFrame = (long) outW * (long) outH * 4L;
                if (bytesPerFrame * frameCount > MAX_TOTAL_MEMORY_BYTES) {
                    int safeFrames = (int) Math.max(1L, MAX_TOTAL_MEMORY_BYTES / bytesPerFrame);
                    if (safeFrames < frameCount) {
                        frameCount = safeFrames;
                    }
                }
            }

            Bitmap[] bitmaps = new Bitmap[frameCount];
            int[] delays = new int[frameCount];
            int totalDuration = 0;

            for (int i = 0; i < frameCount; i++) {
                RawFrame rf = raw.frames.get(i);
                Bitmap frameBmp = Bitmap.createBitmap(rf.pixels, srcW, srcH, Bitmap.Config.ARGB_8888);
                Bitmap processed = frameBmp;
                try {
                    if (targetW != srcW || targetH != srcH) {
                        Bitmap scaled = Bitmap.createScaledBitmap(processed, targetW, targetH, true);
                        if (scaled != processed) {
                            processed.recycle();
                            processed = scaled;
                        }
                    }
                    if (circleCrop) {
                        Bitmap cropped = applyCircleCrop(processed);
                        if (cropped != null && cropped != processed) {
                            processed.recycle();
                            processed = cropped;
                        }
                    }
                } catch (Throwable t) {
                    if (processed != null && !processed.isRecycled()) {
                        processed.recycle();
                    }
                    for (int j = 0; j < i; j++) {
                        if (bitmaps[j] != null && !bitmaps[j].isRecycled()) {
                            bitmaps[j].recycle();
                        }
                    }
                    return null;
                }
                bitmaps[i] = processed;
                delays[i] = rf.delayMs;
                totalDuration += rf.delayMs;
            }

            // 抽帧若触发内存上限截断，修正最后一帧时长以保持一致
            if (frameCount < raw.frames.size()) {
                int extra = 0;
                for (int i = frameCount; i < raw.frames.size(); i++) {
                    extra += raw.frames.get(i).delayMs;
                }
                if (extra > 0) {
                    delays[frameCount - 1] += extra;
                    totalDuration += extra;
                }
            }

            return new DecodedGif(bitmaps, delays, totalDuration, outW, outH);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 取中心正方形并执行抗锯齿正圆裁切（供静态图与动图帧共用）。 */
    public static Bitmap applyCircleCrop(Bitmap src) {
        if (src == null || src.isRecycled()) {
            return null;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        int size = Math.min(w, h);
        if (size <= 0) {
            return src;
        }
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float radius = size / 2f;
        canvas.drawARGB(0, 0, 0, 0);
        canvas.drawCircle(radius, radius, radius, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        int left = (w - size) / 2;
        int top = (h - size) / 2;
        Rect srcRect = new Rect(left, top, left + size, top + size);
        Rect dstRect = new Rect(0, 0, size, size);
        canvas.drawBitmap(src, srcRect, dstRect, paint);
        return out;
    }

    private static int normalizeDelayMs(int delayMs) {
        return delayMs <= 10 ? DEFAULT_FRAME_DELAY_MS : delayMs;
    }

    private static int readU16LE(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static long readU32LE(byte[] data, int offset) {
        return (data[offset] & 0xFFL)
                | ((data[offset + 1] & 0xFFL) << 8)
                | ((data[offset + 2] & 0xFFL) << 16)
                | ((data[offset + 3] & 0xFFL) << 24);
    }

    /** 标准 GIF87a/89a 流式解析器。 */
    private static final class Parser {
        private final byte[] data;
        private final boolean decodePixels;
        private int pos;

        int logicalWidth;
        int logicalHeight;
        private int[] gct;
        private int[] canvas;
        private int[] prevCanvas;
        private int[] lastRect = new int[4]; // x, y, w, h
        private int lastDisposal = DISPOSAL_UNSPECIFIED;
        private int bgColorIndex;

        // Graphic Control Extension 当前帧状态
        private int gceDisposal = DISPOSAL_UNSPECIFIED;
        private boolean gceTransparencyFlag;
        private int gceTransparentIndex;
        private int gceDelayMs = DEFAULT_FRAME_DELAY_MS;

        boolean lastBlockWasFrame;
        int lastFrameDelayMs;
        int[] lastFramePixels;

        Parser(byte[] data, boolean decodePixels) {
            this.data = data;
            this.decodePixels = decodePixels;
            this.pos = 6; // 跳过 GIF87a/GIF89a 头
        }

        boolean readHeader() {
            if (pos + 7 > data.length) {
                return false;
            }
            logicalWidth = readU16LE(data, pos);
            logicalHeight = readU16LE(data, pos + 2);
            int packed = data[pos + 4] & 0xFF;
            bgColorIndex = data[pos + 5] & 0xFF;
            pos += 7;

            if (logicalWidth <= 0 || logicalHeight <= 0
                    || logicalWidth > MAX_GIF_CANVAS_DIM || logicalHeight > MAX_GIF_CANVAS_DIM) {
                return false;
            }

            boolean hasGct = (packed & 0x80) != 0;
            int gctSize = 1 << ((packed & 0x07) + 1);
            if (hasGct) {
                gct = readColorTable(gctSize);
                if (gct == null) {
                    return false;
                }
            }

            if (decodePixels) {
                long pixels = (long) logicalWidth * (long) logicalHeight;
                if (pixels > (long) MAX_GIF_CANVAS_DIM * (long) MAX_GIF_CANVAS_DIM) {
                    return false;
                }
                canvas = new int[(int) pixels];
            }
            return true;
        }

        private int[] readColorTable(int count) {
            int needed = count * 3;
            if (pos + needed > data.length) {
                return null;
            }
            int[] table = new int[count];
            for (int i = 0; i < count; i++) {
                int r = data[pos++] & 0xFF;
                int g = data[pos++] & 0xFF;
                int b = data[pos++] & 0xFF;
                table[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
            return table;
        }

        boolean nextBlock() {
            lastBlockWasFrame = false;
            lastFramePixels = null;
            lastFrameDelayMs = DEFAULT_FRAME_DELAY_MS;

            while (pos < data.length) {
                int blockId = data[pos++] & 0xFF;
                switch (blockId) {
                    case 0x3B: // Trailer
                        return false;
                    case 0x21: // Extension
                        if (pos >= data.length) {
                            return false;
                        }
                        int label = data[pos++] & 0xFF;
                        if (label == 0xF9) {
                            readGraphicsControlExt();
                        } else {
                            skipSubBlocks();
                        }
                        break;
                    case 0x2C: // Image Descriptor
                        boolean ok = readImageBlock();
                        resetGce();
                        if (!ok) {
                            return false;
                        }
                        return true;
                    case 0x00:
                        // 某些畸形 GIF 在块之间多填充 0x00，跳过继续
                        break;
                    default:
                        return false;
                }
            }
            return false;
        }

        private void readGraphicsControlExt() {
            if (pos >= data.length) {
                return;
            }
            int blockSize = data[pos++] & 0xFF;
            if (blockSize == 4 && pos + 4 <= data.length) {
                int packed = data[pos] & 0xFF;
                gceDisposal = (packed >> 2) & 0x07;
                gceTransparencyFlag = (packed & 0x01) != 0;
                int delayCs = readU16LE(data, pos + 1);
                gceDelayMs = delayCs * 10;
                gceTransparentIndex = data[pos + 3] & 0xFF;
                pos += 4;
            } else {
                pos = Math.min(data.length, pos + blockSize);
            }
            skipSubBlocks();
        }

        private void resetGce() {
            gceDisposal = DISPOSAL_UNSPECIFIED;
            gceTransparencyFlag = false;
            gceTransparentIndex = 0;
            gceDelayMs = DEFAULT_FRAME_DELAY_MS;
        }

        private void skipSubBlocks() {
            while (pos < data.length) {
                int size = data[pos++] & 0xFF;
                if (size == 0) {
                    return;
                }
                int next = pos + size;
                if (next > data.length) {
                    pos = data.length;
                    return;
                }
                pos = next;
            }
        }

        private byte[] readSubBlocksData() {
            int start = pos;
            int total = 0;
            int scan = start;
            while (scan < data.length) {
                int size = data[scan++] & 0xFF;
                if (size == 0) {
                    break;
                }
                int avail = Math.min(size, data.length - scan);
                total += avail;
                scan += avail;
            }
            if (total <= 0) {
                pos = scan;
                return new byte[0];
            }
            byte[] out = new byte[total];
            int dst = 0;
            while (pos < data.length) {
                int size = data[pos++] & 0xFF;
                if (size == 0) {
                    break;
                }
                int avail = Math.min(size, data.length - pos);
                System.arraycopy(data, pos, out, dst, avail);
                dst += avail;
                pos += avail;
            }
            return out;
        }

        private boolean readImageBlock() {
            if (pos + 9 > data.length) {
                return false;
            }
            int ix = readU16LE(data, pos);
            int iy = readU16LE(data, pos + 2);
            int iw = readU16LE(data, pos + 4);
            int ih = readU16LE(data, pos + 6);
            int packed = data[pos + 8] & 0xFF;
            pos += 9;

            boolean hasLct = (packed & 0x80) != 0;
            boolean interlaced = (packed & 0x40) != 0;
            int lctSize = 1 << ((packed & 0x07) + 1);
            int[] colorTable = gct;
            if (hasLct) {
                colorTable = readColorTable(lctSize);
                if (colorTable == null) {
                    return false;
                }
            }
            if (pos >= data.length) {
                return false;
            }
            int minCodeSize = data[pos++] & 0xFF;
            if (minCodeSize < 2 || minCodeSize > 11) {
                skipSubBlocks();
                return false;
            }

            lastBlockWasFrame = true;
            lastFrameDelayMs = gceDelayMs;

            if (!decodePixels) {
                skipSubBlocks();
                return true;
            }

            byte[] lzwData = readSubBlocksData();
            if (colorTable == null || colorTable.length == 0 || iw <= 0 || ih <= 0) {
                return false;
            }

            // 先按上一帧 disposal 清理或恢复画布
            applyPreviousDisposal();

            // 若当前帧要求 RESTORE_PREV，则在绘制前备份当前画布
            if (gceDisposal == DISPOSAL_RESTORE_PREV) {
                if (prevCanvas == null || prevCanvas.length != canvas.length) {
                    prevCanvas = new int[canvas.length];
                }
                System.arraycopy(canvas, 0, prevCanvas, 0, canvas.length);
            }

            int pixelCount = iw * ih;
            byte[] indices = decodeLzw(minCodeSize, lzwData, pixelCount);
            if (indices == null) {
                return false;
            }

            int pass = 1;
            int inc = 8;
            int iLine = 0;
            int maxTransIndex = colorTable.length;
            for (int row = 0; row < ih; row++) {
                int targetRow = row;
                if (interlaced) {
                    if (iLine >= ih) {
                        pass++;
                        switch (pass) {
                            case 2:
                                iLine = 4;
                                break;
                            case 3:
                                iLine = 2;
                                inc = 4;
                                break;
                            case 4:
                                iLine = 1;
                                inc = 2;
                                break;
                            default:
                                iLine = ih - 1;
                                break;
                        }
                    }
                    targetRow = iLine;
                    iLine += inc;
                }
                int cy = iy + targetRow;
                if (cy < 0 || cy >= logicalHeight) {
                    continue;
                }
                int srcRowOff = row * iw;
                int dstRowOff = cy * logicalWidth;
                for (int col = 0; col < iw; col++) {
                    int cx = ix + col;
                    if (cx < 0 || cx >= logicalWidth) {
                        continue;
                    }
                    int idx = indices[srcRowOff + col] & 0xFF;
                    if (gceTransparencyFlag && idx == gceTransparentIndex) {
                        continue;
                    }
                    if (idx < maxTransIndex) {
                        canvas[dstRowOff + cx] = colorTable[idx];
                    }
                }
            }

            lastFramePixels = Arrays.copyOf(canvas, canvas.length);
            lastDisposal = gceDisposal;
            lastRect[0] = ix;
            lastRect[1] = iy;
            lastRect[2] = iw;
            lastRect[3] = ih;
            return true;
        }

        private void applyPreviousDisposal() {
            if (lastDisposal == DISPOSAL_RESTORE_BG) {
                int x0 = Math.max(0, lastRect[0]);
                int y0 = Math.max(0, lastRect[1]);
                int x1 = Math.min(logicalWidth, lastRect[0] + lastRect[2]);
                int y1 = Math.min(logicalHeight, lastRect[1] + lastRect[3]);
                // 统一清除为全透明，避免在息屏 OLED 黑底上残留不透明色块
                for (int y = y0; y < y1; y++) {
                    int rowOff = y * logicalWidth;
                    for (int x = x0; x < x1; x++) {
                        canvas[rowOff + x] = 0x00000000;
                    }
                }
            } else if (lastDisposal == DISPOSAL_RESTORE_PREV && prevCanvas != null) {
                System.arraycopy(prevCanvas, 0, canvas, 0, canvas.length);
            }
            // DISPOSAL_UNSPECIFIED(0) 和 DISPOSAL_NONE(1) 保留当前画布
            // 注：若需使用 bgColorIndex，可保留字段供调试；GIF 在透明覆盖层上默认清除为透明
            @SuppressWarnings("unused")
            int unusedBg = bgColorIndex;
        }

        /** 标准 GIF LZW 可变位宽解码（支持 Clear/EOI、KwKwK 特例与越界保护）。 */
        private static byte[] decodeLzw(int dataSize, byte[] lzwData, int pixelCount) {
            final int maxStackSize = 4096;
            final int nullCode = -1;
            int clear = 1 << dataSize;
            int endOfInfo = clear + 1;
            int available = clear + 2;
            int oldCode = nullCode;
            int codeSize = dataSize + 1;
            int codeMask = (1 << codeSize) - 1;

            short[] prefix = new short[maxStackSize];
            byte[] suffix = new byte[maxStackSize];
            byte[] pixelStack = new byte[maxStackSize + 1];
            byte[] dst = new byte[pixelCount];

            for (int code = 0; code < clear; code++) {
                prefix[code] = 0;
                suffix[code] = (byte) code;
            }

            int bits = 0;
            int datum = 0;
            int top = 0;
            int first = 0;
            int pi = 0;
            int bi = 0;
            int dataLen = lzwData.length;

            while (pi < pixelCount) {
                if (top == 0) {
                    if (bits < codeSize) {
                        while (bits < codeSize) {
                            if (bi >= dataLen) {
                                // 流提前结束时保留已解码像素，避免抛异常
                                return dst;
                            }
                            datum |= (lzwData[bi++] & 0xFF) << bits;
                            bits += 8;
                        }
                    }
                    int code = datum & codeMask;
                    datum >>= codeSize;
                    bits -= codeSize;

                    if (code > available || code == endOfInfo) {
                        break;
                    }
                    if (code == clear) {
                        codeSize = dataSize + 1;
                        codeMask = (1 << codeSize) - 1;
                        available = clear + 2;
                        oldCode = nullCode;
                        continue;
                    }
                    if (oldCode == nullCode) {
                        if (code >= clear) {
                            break;
                        }
                        pixelStack[top++] = suffix[code];
                        oldCode = code;
                        first = code;
                        continue;
                    }
                    int inCode = code;
                    if (code == available) {
                        // KwKwK 经典特例
                        pixelStack[top++] = (byte) first;
                        code = oldCode;
                    }
                    while (code >= clear) {
                        if (code >= maxStackSize || top >= maxStackSize) {
                            return dst;
                        }
                        pixelStack[top++] = suffix[code];
                        code = prefix[code] & 0xFFF;
                    }
                    first = suffix[code] & 0xFF;
                    if (available >= maxStackSize) {
                        dst[pi++] = (byte) first;
                        oldCode = inCode;
                        continue;
                    }
                    pixelStack[top++] = (byte) first;
                    prefix[available] = (short) oldCode;
                    suffix[available] = (byte) first;
                    available++;
                    if (((available & codeMask) == 0) && available < maxStackSize) {
                        codeSize++;
                        codeMask += available;
                    }
                    oldCode = inCode;
                }
                top--;
                dst[pi++] = pixelStack[top];
            }
            return dst;
        }
    }
}
