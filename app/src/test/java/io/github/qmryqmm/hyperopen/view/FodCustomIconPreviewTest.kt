package io.github.qmryqmm.hyperopen.view

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 验证预览界面自定义指纹图标槽位解析、参数钳制与目标尺寸计算。 */
class FodCustomIconPreviewTest {

    @Test
    fun resolveSlotSpecReturnsNullWhenConfigNullOrBothDisabled() {
        assertNull(FodCustomIconView.resolveSlotSpec(null))
        val cfg = HyperOpenConfig()
        assertNull(FodCustomIconView.resolveSlotSpec(cfg))
    }

    @Test
    fun resolveSlotSpecPrioritizesLockSlotOverAod() {
        val cfg = HyperOpenConfig().apply {
            fodIconAodEnabled = true
            fodIconAodAssetId = "aod_icon.gif"
            fodIconAodIsAnimated = true
            fodIconAodScale = 1.2f
            fodIconAodAlpha = 0.7f
            fodIconAodCropShape = HyperOpenConfig.FOD_ICON_CROP_CIRCLE
            fodIconAodGifPlayMode = HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP
            fodIconAodGifSpeed = 1.5f
            fodIconAodGifMaxFps = 15

            fodIconLockEnabled = true
            fodIconLockAssetId = "lock_icon.png"
            fodIconLockIsAnimated = false
            fodIconLockScale = 1.4f
            fodIconLockAlpha = 0.9f
            fodIconLockCropShape = HyperOpenConfig.FOD_ICON_CROP_ORIGINAL
            fodIconLockGifPlayMode = HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE
            fodIconLockGifSpeed = 1.0f
            fodIconLockGifMaxFps = 24
            fodIconLockOffsetX = 0.25f
            fodIconLockOffsetY = -0.15f
            fodIconLockCropZoom = 1.6f
        }

        val spec = FodCustomIconView.resolveSlotSpec(cfg)
        assertNotNull(spec)
        assertEquals("lock_icon.png", spec!!.assetId)
        assertEquals(false, spec.isAnimated)
        assertEquals(1.4f, spec.scale, 0.0001f)
        assertEquals(0.9f, spec.alpha, 0.0001f)
        assertEquals(HyperOpenConfig.FOD_ICON_CROP_ORIGINAL, spec.cropShape)
        assertEquals(HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE, spec.gifPlayMode)
        assertEquals(1.0f, spec.gifSpeed, 0.0001f)
        assertEquals(24, spec.gifMaxFps)
        assertEquals(0.25f, spec.offsetX, 0.0001f)
        assertEquals(-0.15f, spec.offsetY, 0.0001f)
        assertEquals(1.6f, spec.cropZoom, 0.0001f)
    }

    @Test
    fun resolveSlotSpecFallsBackToAodWhenLockDisabledOrInvalidAsset() {
        val cfg = HyperOpenConfig().apply {
            fodIconLockEnabled = true
            fodIconLockAssetId = "../evil.png"
            fodIconAodEnabled = true
            fodIconAodAssetId = "aod_fallback.gif"
            fodIconAodIsAnimated = true
            fodIconAodScale = 1.3f
            fodIconAodAlpha = 0.65f
            fodIconAodCropShape = HyperOpenConfig.FOD_ICON_CROP_CIRCLE
            fodIconAodGifPlayMode = HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP
            fodIconAodGifSpeed = 1.25f
            fodIconAodGifMaxFps = 18
            fodIconAodOffsetX = -0.4f
            fodIconAodOffsetY = 0.2f
        }

        val spec = FodCustomIconView.resolveSlotSpec(cfg)
        assertNotNull(spec)
        assertEquals("aod_fallback.gif", spec!!.assetId)
        assertEquals(true, spec.isAnimated)
        assertEquals(1.3f, spec.scale, 0.0001f)
        assertEquals(0.65f, spec.alpha, 0.0001f)
        assertEquals(HyperOpenConfig.FOD_ICON_CROP_CIRCLE, spec.cropShape)
        assertEquals(HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP, spec.gifPlayMode)
        assertEquals(1.25f, spec.gifSpeed, 0.0001f)
        assertEquals(18, spec.gifMaxFps)
        assertEquals(-0.4f, spec.offsetX, 0.0001f)
        assertEquals(0.2f, spec.offsetY, 0.0001f)
    }

    @Test
    fun resolveSlotSpecReturnsNullWhenEnabledAssetsAreEmptyOrInvalid() {
        val cfg = HyperOpenConfig().apply {
            fodIconLockEnabled = true
            fodIconLockAssetId = ""
            fodIconAodEnabled = true
            fodIconAodAssetId = "a/b.png"
        }
        assertNull(FodCustomIconView.resolveSlotSpec(cfg))
    }

    @Test
    fun resolveSlotSpecClampsOutOfRangeValues() {
        val cfg = HyperOpenConfig().apply {
            fodIconLockEnabled = true
            fodIconLockAssetId = "valid_1.gif"
            fodIconLockScale = 9.0f
            fodIconLockAlpha = -1.0f
            fodIconLockCropShape = 99
            fodIconLockGifPlayMode = -5
            fodIconLockGifSpeed = 0.1f
            fodIconLockGifMaxFps = 120
            fodIconLockOffsetX = 3.5f
            fodIconLockOffsetY = -4.2f
            fodIconLockCropZoom = 9.0f
        }

        val spec = FodCustomIconView.resolveSlotSpec(cfg)
        assertNotNull(spec)
        assertEquals(2.50f, spec!!.scale, 0.0001f)
        assertEquals(0.10f, spec.alpha, 0.0001f)
        assertEquals(1, spec.cropShape)
        assertEquals(0, spec.gifPlayMode)
        assertEquals(0.50f, spec.gifSpeed, 0.0001f)
        assertEquals(30, spec.gifMaxFps)
        assertEquals(1.0f, spec.offsetX, 0.0001f)
        assertEquals(-1.0f, spec.offsetY, 0.0001f)
        assertEquals(4.0f, spec.cropZoom, 0.0001f)
    }

    @Test
    fun decodeSignatureIgnoresCropShapeAndOffsets() {
        val base = FodCustomIconView.SlotSpec(
            assetId = "lib_abc.gif",
            isAnimated = true,
            scale = 1.0f,
            alpha = 1.0f,
            cropShape = HyperOpenConfig.FOD_ICON_CROP_ORIGINAL,
            gifPlayMode = HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE,
            gifSpeed = 1.0f,
            gifMaxFps = 20,
            offsetX = 0f,
            offsetY = 0f,
        )
        val framed = base.copy(
            cropShape = HyperOpenConfig.FOD_ICON_CROP_CIRCLE,
            offsetX = 0.45f,
            offsetY = -0.32f,
            cropZoom = 2.4f,
            scale = 1.8f,
        )
        assertEquals(base.decodeSignature(), framed.decodeSignature())
    }

    @Test
    fun computeTargetEdgePxRespectsScaleAndBounds() {
        assertEquals(180, FodCustomIconView.computeTargetEdgePx(180, 1.0f, 64, 720))
        assertEquals(270, FodCustomIconView.computeTargetEdgePx(180, 1.5f, 64, 720))
        assertEquals(64, FodCustomIconView.computeTargetEdgePx(100, 0.5f, 64, 720))
        assertEquals(400, FodCustomIconView.computeTargetEdgePx(300, 2.5f, 64, 400))
        assertEquals(100, FodCustomIconView.computeTargetEdgePx(100, 1.0f, 100, 50))
    }
}
