package io.github.qmryqmm.hyperopen.util;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 验证纯 Java GIF89a 解码核心、动态 WebP 魔数检测、帧率/抽帧节奏保护及资产名校验逻辑。
 */
public class GifFrameDecoderTest {

    private static final int COLOR_RED = 0xFFFF0000;
    private static final int COLOR_GREEN = 0xFF00FF00;
    private static final int COLOR_BLUE = 0xFF0000FF;
    private static final int TRANSPARENT = 0x00000000;

    /** 构建简易未压缩（bit-packed clear + literal codes）的 2×2 GIF89a 帧字节。 */
    private static void writeUncompressedLzw2Bit(ByteArrayOutputStream out, int[] indices) {
        final int minCodeSize = 2; // code size starts at 3 bits; clear=4, eoi=5
        final int clear = 4;
        final int eoi = 5;
        out.write(minCodeSize);

        // 将所有像素索引打包为 3-bit 码流（每码前插 clear 防止码表升位）
        int bitBuf = 0;
        int bitCount = 0;
        ByteArrayOutputStream sub = new ByteArrayOutputStream();
        int[] codes = new int[indices.length * 2 + 2];
        int ci = 0;
        codes[ci++] = clear;
        for (int i = 0; i < indices.length; i++) {
            codes[ci++] = indices[i] & 0x03;
            if (i < indices.length - 1) {
                codes[ci++] = clear;
            }
        }
        codes[ci++] = eoi;
        for (int i = 0; i < ci; i++) {
            bitBuf |= (codes[i] & 0x07) << bitCount;
            bitCount += 3;
            while (bitCount >= 8) {
                sub.write(bitBuf & 0xFF);
                bitBuf >>= 8;
                bitCount -= 8;
            }
        }
        if (bitCount > 0) {
            sub.write(bitBuf & 0xFF);
        }
        byte[] bytes = sub.toByteArray();
        out.write(bytes.length);
        out.write(bytes, 0, bytes.length);
        out.write(0x00); // block terminator
    }

    private static void writeU16LE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
    }

    private static void writeHeader(ByteArrayOutputStream out, int w, int h) {
        byte[] sig = "GIF89a".getBytes(StandardCharsets.US_ASCII);
        out.write(sig, 0, sig.length);
        writeU16LE(out, w);
        writeU16LE(out, h);
        // GCT flag = 1, color res = 1, sort = 0, GCT size = 1 (4 colors)
        out.write(0x91);
        out.write(0x00); // bg color index
        out.write(0x00); // pixel aspect ratio
        // Global Color Table (4 entries: 0=black, 1=red, 2=green, 3=blue)
        out.write(new byte[]{
                0x00, 0x00, 0x00,
                (byte) 0xFF, 0x00, 0x00,
                0x00, (byte) 0xFF, 0x00,
                0x00, 0x00, (byte) 0xFF
        }, 0, 12);
    }

    private static void writeGce(
            ByteArrayOutputStream out,
            int disposal,
            boolean transparent,
            int delayCs,
            int transparentIdx
    ) {
        out.write(0x21);
        out.write(0xF9);
        out.write(0x04);
        int packed = ((disposal & 0x07) << 2) | (transparent ? 0x01 : 0x00);
        out.write(packed);
        writeU16LE(out, delayCs);
        out.write(transparentIdx & 0xFF);
        out.write(0x00);
    }

    private static void writeImage(ByteArrayOutputStream out, int x, int y, int w, int h, int[] indices) {
        out.write(0x2C);
        writeU16LE(out, x);
        writeU16LE(out, y);
        writeU16LE(out, w);
        writeU16LE(out, h);
        out.write(0x00); // no LCT, not interlaced
        writeUncompressedLzw2Bit(out, indices);
    }

    @Test
    public void decodeMultiFrameTransparencyAndDisposalRestoreBg() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeHeader(out, 2, 2);

        // 帧 1: 120ms, disposal=RESTORE_BG(2), 左上红、右上绿、左下蓝、右下透明(0)
        writeGce(out, 2, true, 12, 0);
        writeImage(out, 0, 0, 2, 2, new int[]{1, 2, 3, 0});

        // 帧 2: 0ms（规范化为 100ms）, disposal=NONE(1), 仅在 (1,1) 绘制蓝色，其它区域因上一帧 RESTORE_BG 清除为透明
        writeGce(out, 1, false, 0, 0);
        writeImage(out, 1, 1, 1, 1, new int[]{3});

        out.write(0x3B);
        byte[] gif = out.toByteArray();

        assertTrue(GifFrameDecoder.isGif(gif));
        GifFrameDecoder.ProbeResult probe = GifFrameDecoder.probe(gif);
        assertNotNull(probe);
        assertEquals(2, probe.width);
        assertEquals(2, probe.height);
        assertEquals(2, probe.frameCount);
        assertEquals(220, probe.totalDurationMs);

        GifFrameDecoder.DecodedRawFrames decoded = GifFrameDecoder.decodeRawFrames(gif, 60, 30);
        assertNotNull(decoded);
        assertEquals(2, decoded.frames.size());
        assertEquals(120, decoded.frames.get(0).delayMs);
        assertEquals(100, decoded.frames.get(1).delayMs);
        assertEquals(220, decoded.totalDurationMs);

        int[] f0 = decoded.frames.get(0).pixels;
        assertEquals(COLOR_RED, f0[0]);
        assertEquals(COLOR_GREEN, f0[1]);
        assertEquals(COLOR_BLUE, f0[2]);
        assertEquals(TRANSPARENT, f0[3]);

        int[] f1 = decoded.frames.get(1).pixels;
        assertEquals(TRANSPARENT, f1[0]);
        assertEquals(TRANSPARENT, f1[1]);
        assertEquals(TRANSPARENT, f1[2]);
        assertEquals(COLOR_BLUE, f1[3]);
    }

    @Test
    public void decodeDisposalRestorePreviousRestoresCanvas() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeHeader(out, 2, 2);

        // 帧 1: 整张红色，disposal=NONE(1)
        writeGce(out, 1, false, 10, 0);
        writeImage(out, 0, 0, 2, 2, new int[]{1, 1, 1, 1});

        // 帧 2: 整张绿色，disposal=RESTORE_PREV(3)（绘制前保存红色画布）
        writeGce(out, 3, false, 10, 0);
        writeImage(out, 0, 0, 2, 2, new int[]{2, 2, 2, 2});

        // 帧 3: 仅 (0,0) 画蓝色，disposal=NONE(1)；其余像素应恢复自帧 1 的红色画布
        writeGce(out, 1, false, 10, 0);
        writeImage(out, 0, 0, 1, 1, new int[]{3});

        out.write(0x3B);
        byte[] gif = out.toByteArray();

        GifFrameDecoder.DecodedRawFrames decoded = GifFrameDecoder.decodeRawFrames(gif, 60, 30);
        assertNotNull(decoded);
        assertEquals(3, decoded.frames.size());
        assertEquals(COLOR_GREEN, decoded.frames.get(1).pixels[0]);

        int[] f2 = decoded.frames.get(2).pixels;
        assertEquals(COLOR_BLUE, f2[0]);
        assertEquals(COLOR_RED, f2[1]);
        assertEquals(COLOR_RED, f2[2]);
        assertEquals(COLOR_RED, f2[3]);
    }

    @Test
    public void shortDelayNormalizationSpeedAndFpsClampAndFrameSampling() {
        // 0ms / 10ms -> 100ms
        assertEquals(100, GifFrameDecoder.computeEffectiveDelayMs(0, 1.0f, 30));
        assertEquals(100, GifFrameDecoder.computeEffectiveDelayMs(10, 1.0f, 30));
        // 2x 倍速缩短为 50ms
        assertEquals(50, GifFrameDecoder.computeEffectiveDelayMs(100, 2.0f, 30));
        // 8 fps 上限 -> 最小帧间隔 125ms
        assertEquals(125, GifFrameDecoder.computeEffectiveDelayMs(50, 2.0f, 8));
        // 0.5x 倍速翻倍为 200ms
        assertEquals(200, GifFrameDecoder.computeEffectiveDelayMs(100, 0.5f, 30));

        // 构造 6 帧 GIF（每帧 50ms = 总计 300ms），限制 maxFrames=3 后总时长必须仍为 300ms
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeHeader(out, 2, 2);
        for (int i = 0; i < 6; i++) {
            writeGce(out, 1, false, 5, 0);
            int c = (i % 3) + 1;
            writeImage(out, 0, 0, 2, 2, new int[]{c, c, c, c});
        }
        out.write(0x3B);

        GifFrameDecoder.DecodedRawFrames sampled = GifFrameDecoder.decodeRawFrames(out.toByteArray(), 3, 30);
        assertNotNull(sampled);
        assertEquals(3, sampled.frames.size());
        assertEquals(300, sampled.totalDurationMs);
    }

    @Test
    public void detectsAnimatedWebpAndHandlesMalformedInputSafely() {
        // RIFF + size + WEBP + VP8X (animation bit 0x02 set)
        byte[] animWebp = new byte[]{
                'R', 'I', 'F', 'F', 0x20, 0x00, 0x00, 0x00,
                'W', 'E', 'B', 'P',
                'V', 'P', '8', 'X', 0x0A, 0x00, 0x00, 0x00,
                0x02, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
        };
        assertTrue(GifFrameDecoder.isAnimatedWebp(animWebp));

        // 静态 WebP（VP8X 标志位不含 0x02）
        byte[] staticWebp = Arrays.copyOf(animWebp, animWebp.length);
        staticWebp[20] = 0x10;
        assertFalse(GifFrameDecoder.isAnimatedWebp(staticWebp));

        // 畸形与截断数据不崩且安全返回 null
        assertFalse(GifFrameDecoder.isGif(null));
        assertFalse(GifFrameDecoder.isGif(new byte[]{1, 2, 3}));
        assertNull(GifFrameDecoder.probe("GIF89a".getBytes(StandardCharsets.US_ASCII)));
        assertNull(GifFrameDecoder.decodeRawFrames(
                new byte[]{'G', 'I', 'F', '8', '9', 'a', 0x02, 0x00, 0x02, 0x00, (byte) 0x80}, 10, 20));
    }

    @Test
    public void fodIconStoreValidatesAssetIdsStrictly() {
        assertTrue(FodIconStore.isValidAssetId("aod_1700000000000.gif"));
        assertTrue(FodIconStore.isValidAssetId("lock_1700000000000.png"));
        assertTrue(FodIconStore.isValidAssetId("aod_1.webp"));

        assertFalse(FodIconStore.isValidAssetId(null));
        assertFalse(FodIconStore.isValidAssetId(""));
        assertFalse(FodIconStore.isValidAssetId("../secret.png"));
        assertFalse(FodIconStore.isValidAssetId("aod/../b.png"));
        assertFalse(FodIconStore.isValidAssetId("a/b.png"));
        assertFalse(FodIconStore.isValidAssetId("a\\b.png"));
        char[] longName = new char[81];
        Arrays.fill(longName, 'a');
        assertFalse(FodIconStore.isValidAssetId(new String(longName)));
    }

    @Test
    public void fodIconStoreLibraryHelpersValidateExtensionsAndDeduplicateBySha256() {
        assertTrue(FodIconStore.isSupportedAssetFileName("lib_0123456789abcdef.png"));
        assertTrue(FodIconStore.isSupportedAssetFileName("aod_123.GIF"));
        assertTrue(FodIconStore.isSupportedAssetFileName("lock_456.webp"));
        assertFalse(FodIconStore.isSupportedAssetFileName("lib_0123.tmp"));
        assertFalse(FodIconStore.isSupportedAssetFileName("fod_icons_meta.json"));
        assertFalse(FodIconStore.isSupportedAssetFileName("../evil.png"));

        byte[] sampleA = "hyperopen-fod-a".getBytes(StandardCharsets.UTF_8);
        byte[] sampleACopy = Arrays.copyOf(sampleA, sampleA.length);
        byte[] sampleB = "hyperopen-fod-b".getBytes(StandardCharsets.UTF_8);

        String idA1 = FodIconStore.buildLibraryAssetId(sampleA, ".png");
        String idA2 = FodIconStore.buildLibraryAssetId(sampleACopy, "PNG");
        String idB = FodIconStore.buildLibraryAssetId(sampleB, ".gif");

        assertEquals(idA1, idA2);
        assertTrue(idA1.startsWith("lib_") && idA1.endsWith(".png"));
        assertTrue(idB.startsWith("lib_") && idB.endsWith(".gif"));
        assertFalse(idA1.equals(idB));
        assertTrue(FodIconStore.isValidAssetId(idA1));
        assertTrue(FodIconStore.isValidAssetId(idB));
    }
}
