package io.github.qmryqmm.hyperopen.market

import org.junit.Assert.assertEquals
import org.junit.Test

/** 验证指纹图标市场模型标签格式化与文件体积格式化逻辑。 */
class FodIconMarketModelTest {

    @Test
    fun summaryFormatsFormatAndDurationLabels() {
        val animGif = MarketFodIconSummary(
            id = "id-1",
            name = "星环",
            description = "",
            author = "Tester",
            tags = listOf("极简"),
            fileExt = "gif",
            isAnimated = true,
            durationMs = 2450,
        )
        assertEquals("GIF 动图", animGif.formatLabel())
        assertEquals("2.5s", animGif.durationText())

        val animWebp = animGif.copy(
            fileExt = "webp",
            isAnimated = true,
            durationMs = 1200,
        )
        assertEquals("动态 WebP", animWebp.formatLabel())
        assertEquals("1.2s", animWebp.durationText())

        val staticPng = animGif.copy(
            fileExt = "png",
            isAnimated = false,
            durationMs = 0,
        )
        assertEquals("PNG", staticPng.formatLabel())
        assertEquals("", staticPng.durationText())
    }

    @Test
    fun formatMarketSizeHandlesBytesKilobytesAndMegabytes() {
        assertEquals("0 B", formatMarketSize(0))
        assertEquals("512 B", formatMarketSize(512))
        assertEquals("2.0 KB", formatMarketSize(2048))
        assertEquals("1.50 MB", formatMarketSize(1536 * 1024))
        assertEquals(8 * 1024 * 1024, MarketApiClient.MAX_FOD_ICON_UPLOAD_BYTES)
        assertEquals("8.00 MB", formatMarketSize(8 * 1024 * 1024))
    }
}
