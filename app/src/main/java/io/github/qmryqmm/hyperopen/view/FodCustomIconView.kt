package io.github.qmryqmm.hyperopen.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.util.FodIconStore
import io.github.qmryqmm.hyperopen.util.GifFrameDecoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 快捷方式预览界面专用的自定义指纹图标视图（静态图 / GIF / 动态 WebP）：
 * - 在独立单线程后台解码，绝不阻塞主线程；
 * - 视觉参数（缩放、透明度、圆形裁切、倍速、帧率上限、单次/循环播放）与 SystemUI FodIconHook 对齐；
 * - 槽位优先级：亮屏锁屏（匹配亮屏壁纸预览）-> 息屏 AOD 兜底 -> 原生按钮兜底。
 */
class FodCustomIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    enum class VisualState {
        DISABLED,
        LOADING,
        READY,
        FAILED,
    }

    data class SlotSpec(
        val assetId: String,
        val isAnimated: Boolean,
        val scale: Float,
        val alpha: Float,
        val cropShape: Int,
        val gifPlayMode: Int,
        val gifSpeed: Float,
        val gifMaxFps: Int,
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
        val cropZoom: Float = 1.0f,
    ) {
        fun decodeSignature(): String = "$assetId|$gifMaxFps|$isAnimated"
    }

    private sealed class DecodedMedia {
        abstract val intrinsicWidth: Int
        abstract val intrinsicHeight: Int
        abstract val isAnimated: Boolean

        class Static(
            val bitmap: Bitmap,
            override val intrinsicWidth: Int,
            override val intrinsicHeight: Int,
        ) : DecodedMedia() {
            override val isAnimated: Boolean = false
            override fun release() {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }

        class Gif(
            val decoded: GifFrameDecoder.DecodedGif,
            override val intrinsicWidth: Int,
            override val intrinsicHeight: Int,
        ) : DecodedMedia() {
            override val isAnimated: Boolean =
                decoded.frames != null && decoded.frames.size > 1
            override fun release() {
                decoded.recycleAll()
            }
        }

        class AnimatedWebp(
            val drawable: AnimatedImageDrawable,
            override val intrinsicWidth: Int,
            override val intrinsicHeight: Int,
        ) : DecodedMedia() {
            override val isAnimated: Boolean = true
            override fun release() {
                try {
                    drawable.stop()
                    drawable.callback = null
                    drawable.clearAnimationCallbacks()
                } catch (_: Throwable) {
                }
            }
        }

        abstract fun release()
    }

    var onVisualStateChanged: ((VisualState, Int) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val loadGen = AtomicInteger(0)
    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val circleMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    private val circleSrcInLayerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    }
    private val srcRect = Rect()
    private val dstRect = RectF()

    private var currentSpec: SlotSpec? = null
    private var requestedSig: String = ""
    private var visualState: VisualState = VisualState.DISABLED
    private var media: DecodedMedia? = null
    private var lastBasePx: Int = 0
    private var lastMaxAllowedPx: Int = 0
    private var targetEdgePx: Int = 0
    private var playbackAllowed: Boolean = false
    private var currentFrameIndex: Int = 0
    private var finishedOnce: Boolean = false
    private var gifTickScheduled: Boolean = false
    private var released: Boolean = false

    private val gifTickRunnable = object : Runnable {
        override fun run() {
            gifTickScheduled = false
            if (released || !playbackAllowed || !isAttachedToWindow) {
                return
            }
            val spec = currentSpec ?: return
            val gifMedia = media as? DecodedMedia.Gif ?: return
            val frames = gifMedia.decoded.frames ?: return
            val delays = gifMedia.decoded.delaysMs ?: return
            if (frames.size <= 1 || delays.isEmpty()) {
                return
            }
            val next = currentFrameIndex + 1
            if (next >= frames.size) {
                if (spec.gifPlayMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE) {
                    currentFrameIndex = frames.lastIndex
                    finishedOnce = true
                    invalidate()
                    return
                } else {
                    currentFrameIndex = 0
                }
            } else {
                currentFrameIndex = next
            }
            invalidate()
            scheduleNextGifTick(gifMedia, spec)
        }
    }

    private fun minEdgePx(): Int =
        (28f * resources.displayMetrics.density).roundToInt().coerceAtLeast(32)

    fun updateSpec(spec: SlotSpec?, basePx: Int, maxAllowedPx: Int) {
        lastBasePx = basePx
        lastMaxAllowedPx = maxAllowedPx
        val minEdge = minEdgePx()
        targetEdgePx = if (spec != null) {
            computeTargetEdgePx(basePx, spec.scale, minEdge, maxAllowedPx)
        } else {
            minEdge
        }

        if (spec == null) {
            loadGen.incrementAndGet()
            stopPlayback()
            releaseMedia()
            currentSpec = null
            requestedSig = ""
            visualState = VisualState.DISABLED
            onVisualStateChanged?.invoke(visualState, targetEdgePx)
            invalidate()
            return
        }

        val sig = spec.decodeSignature()
        if (sig == requestedSig && visualState != VisualState.FAILED) {
            val prevPlayMode = currentSpec?.gifPlayMode
            currentSpec = spec
            applyWebpRepeatMode(spec)
            if (visualState == VisualState.READY && playbackAllowed && isAttachedToWindow) {
                val activeMedia = media
                if (activeMedia is DecodedMedia.Gif && activeMedia.isAnimated) {
                    val switchedToLoop =
                        prevPlayMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE &&
                            spec.gifPlayMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP
                    if (switchedToLoop && finishedOnce) {
                        finishedOnce = false
                        currentFrameIndex = 0
                        scheduleNextGifTick(activeMedia, spec)
                    } else if (!finishedOnce && !gifTickScheduled) {
                        scheduleNextGifTick(activeMedia, spec)
                    }
                } else if (activeMedia is DecodedMedia.AnimatedWebp) {
                    if (prevPlayMode != spec.gifPlayMode) {
                        try {
                            activeMedia.drawable.stop()
                            activeMedia.drawable.start()
                        } catch (_: Throwable) {
                        }
                    } else if (!activeMedia.drawable.isRunning) {
                        try {
                            activeMedia.drawable.start()
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            onVisualStateChanged?.invoke(visualState, targetEdgePx)
            invalidate()
            return
        }

        released = false
        currentSpec = spec
        requestedSig = sig
        val gen = loadGen.incrementAndGet()
        stopPlayback()
        releaseMedia()
        visualState = VisualState.LOADING
        onVisualStateChanged?.invoke(visualState, targetEdgePx)
        invalidate()

        val appCtx = context.applicationContext
        val decodeSpec = spec
        val capturedEdge = targetEdgePx
        DECODER_EXECUTOR.execute {
            val loaded = decodeMedia(appCtx, decodeSpec)
            mainHandler.post {
                if (loadGen.get() != gen || released) {
                    loaded?.release()
                    return@post
                }
                val old = media
                media = loaded
                currentFrameIndex = 0
                finishedOnce = false
                if (old != null && old !== loaded) {
                    old.release()
                }
                if (loaded == null) {
                    visualState = VisualState.FAILED
                    onVisualStateChanged?.invoke(visualState, targetEdgePx.takeIf { it > 0 } ?: capturedEdge)
                    invalidate()
                    return@post
                }
                if (loaded is DecodedMedia.AnimatedWebp) {
                    loaded.drawable.callback = this
                    currentSpec?.let(::applyWebpRepeatMode)
                }
                visualState = VisualState.READY
                onVisualStateChanged?.invoke(visualState, targetEdgePx.takeIf { it > 0 } ?: capturedEdge)
                if (playbackAllowed && isAttachedToWindow) {
                    restartPlaybackFromStart()
                }
                invalidate()
            }
        }
    }

    fun setPlaybackAllowed(allowed: Boolean) {
        val wasAllowed = playbackAllowed
        playbackAllowed = allowed
        if (!allowed) {
            stopPlayback()
            return
        }
        if (!wasAllowed && isAttachedToWindow && visualState == VisualState.READY) {
            restartPlaybackFromStart()
        }
    }

    private fun applyWebpRepeatMode(spec: SlotSpec) {
        val webp = media as? DecodedMedia.AnimatedWebp ?: return
        try {
            webp.drawable.repeatCount =
                if (spec.gifPlayMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP) {
                    AnimatedImageDrawable.REPEAT_INFINITE
                } else {
                    0
                }
        } catch (_: Throwable) {
        }
    }

    private fun restartPlaybackFromStart() {
        stopPlayback()
        val spec = currentSpec ?: return
        val activeMedia = media ?: return
        if (!activeMedia.isAnimated) {
            return
        }
        currentFrameIndex = 0
        finishedOnce = false
        when (activeMedia) {
            is DecodedMedia.Gif -> {
                scheduleNextGifTick(activeMedia, spec)
                invalidate()
            }
            is DecodedMedia.AnimatedWebp -> {
                try {
                    applyWebpRepeatMode(spec)
                    activeMedia.drawable.stop()
                    activeMedia.drawable.start()
                } catch (_: Throwable) {
                }
                invalidate()
            }
            is DecodedMedia.Static -> Unit
        }
    }

    private fun scheduleNextGifTick(gifMedia: DecodedMedia.Gif, spec: SlotSpec) {
        mainHandler.removeCallbacks(gifTickRunnable)
        gifTickScheduled = false
        val delays = gifMedia.decoded.delaysMs ?: return
        if (delays.isEmpty() || !playbackAllowed || !isAttachedToWindow || released) {
            return
        }
        val safeIdx = currentFrameIndex.coerceIn(0, delays.lastIndex)
        val waitMs = GifFrameDecoder.computeEffectiveDelayMs(
            delays[safeIdx],
            spec.gifSpeed,
            spec.gifMaxFps,
        ).toLong()
        gifTickScheduled = true
        mainHandler.postDelayed(gifTickRunnable, waitMs)
    }

    private fun stopPlayback() {
        mainHandler.removeCallbacks(gifTickRunnable)
        gifTickScheduled = false
        val webp = media as? DecodedMedia.AnimatedWebp
        if (webp != null) {
            try {
                webp.drawable.stop()
            } catch (_: Throwable) {
            }
        }
    }

    private fun releaseMedia() {
        val old = media
        media = null
        old?.release()
        currentFrameIndex = 0
        finishedOnce = false
    }

    fun release() {
        released = true
        loadGen.incrementAndGet()
        stopPlayback()
        releaseMedia()
        requestedSig = ""
    }

    override fun verifyDrawable(who: Drawable): Boolean {
        val webp = media as? DecodedMedia.AnimatedWebp
        if (webp != null && who === webp.drawable) {
            return true
        }
        return super.verifyDrawable(who)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        released = false
        val spec = currentSpec
        if (spec != null && media == null && visualState != VisualState.LOADING) {
            requestedSig = ""
            updateSpec(spec, lastBasePx, lastMaxAllowedPx)
        } else if (playbackAllowed && visualState == VisualState.READY) {
            restartPlaybackFromStart()
        }
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val spec = currentSpec ?: return
        val activeMedia = media ?: return
        val viewW = width
        val viewH = height
        if (viewW <= 0 || viewH <= 0) return

        val mediaW = max(1, activeMedia.intrinsicWidth).toFloat()
        val mediaH = max(1, activeMedia.intrinsicHeight).toFloat()
        val paintAlpha = (spec.alpha.coerceIn(0.10f, 1.00f) * 255f).roundToInt().coerceIn(0, 255)
        val circleCrop = spec.cropShape == HyperOpenConfig.FOD_ICON_CROP_CIRCLE
        val cx = viewW * 0.5f
        val cy = viewH * 0.5f
        val circleDiameter = min(viewW, viewH).toFloat()
        val radius = circleDiameter * 0.5f

        val dstW: Float
        val dstH: Float
        val left: Float
        val top: Float
        if (circleCrop) {
            val coverRatio = (circleDiameter / min(mediaW, mediaH)) * spec.cropZoom.coerceIn(0.50f, 4.00f)
            dstW = mediaW * coverRatio
            dstH = mediaH * coverRatio
            left = cx - dstW * 0.5f + spec.offsetX.coerceIn(-1.0f, 1.0f) * circleDiameter
            top = cy - dstH * 0.5f + spec.offsetY.coerceIn(-1.0f, 1.0f) * circleDiameter
        } else {
            val fitRatio = min(viewW / mediaW, viewH / mediaH)
            dstW = mediaW * fitRatio
            dstH = mediaH * fitRatio
            left = cx - dstW * 0.5f
            top = cy - dstH * 0.5f
        }

        var outerSaved = -1
        var innerSaved = -1
        if (circleCrop) {
            val l = cx - radius
            val t = cy - radius
            val r = cx + radius
            val b = cy + radius
            outerSaved = canvas.saveLayer(l, t, r, b, null)
            canvas.drawCircle(cx, cy, radius, circleMaskPaint)
            innerSaved = canvas.saveLayer(l, t, r, b, circleSrcInLayerPaint)
        }
        try {
            when (activeMedia) {
                is DecodedMedia.AnimatedWebp -> {
                    val aid = activeMedia.drawable
                    aid.setBounds(
                        left.roundToInt(),
                        top.roundToInt(),
                        (left + dstW).roundToInt(),
                        (top + dstH).roundToInt(),
                    )
                    aid.alpha = paintAlpha
                    aid.draw(canvas)
                }
                is DecodedMedia.Static -> {
                    drawBitmap(canvas, activeMedia.bitmap, left, top, dstW, dstH, paintAlpha)
                }
                is DecodedMedia.Gif -> {
                    val frames = activeMedia.decoded.frames ?: return
                    if (frames.isEmpty()) return
                    val idx = currentFrameIndex.coerceIn(0, frames.lastIndex)
                    drawBitmap(canvas, frames[idx], left, top, dstW, dstH, paintAlpha)
                }
            }
        } finally {
            if (innerSaved >= 0) {
                canvas.restoreToCount(innerSaved)
            }
            if (outerSaved >= 0) {
                canvas.restoreToCount(outerSaved)
            }
        }
    }

    private fun drawBitmap(
        canvas: Canvas,
        bmp: Bitmap?,
        left: Float,
        top: Float,
        dstW: Float,
        dstH: Float,
        paintAlpha: Int,
    ) {
        if (bmp == null || bmp.isRecycled) return
        drawPaint.alpha = paintAlpha
        srcRect.set(0, 0, bmp.width, bmp.height)
        dstRect.set(left, top, left + dstW, top + dstH)
        canvas.drawBitmap(bmp, srcRect, dstRect, drawPaint)
    }

    companion object {
        private val DECODER_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor { r ->
            Thread(r, "HyperOpen-PreviewFodDecoder").apply {
                isDaemon = true
            }
        }

        /**
         * 解析预览界面生效的自定义指纹图标槽位：
         * 优先亮屏锁屏槽位（匹配亮屏壁纸预览），未启用/无效时回退息屏 AOD 槽位，均无效返回 null。
         */
        @JvmStatic
        fun resolveSlotSpec(config: HyperOpenConfig?): SlotSpec? {
            if (config == null) return null
            if (config.fodIconLockEnabled && FodIconStore.isValidAssetId(config.fodIconLockAssetId)) {
                return SlotSpec(
                    assetId = config.fodIconLockAssetId,
                    isAnimated = config.fodIconLockIsAnimated,
                    scale = config.fodIconLockScale.coerceIn(0.50f, 2.50f),
                    alpha = config.fodIconLockAlpha.coerceIn(0.10f, 1.00f),
                    cropShape = config.fodIconLockCropShape.coerceIn(0, 1),
                    gifPlayMode = config.fodIconLockGifPlayMode.coerceIn(0, 1),
                    gifSpeed = config.fodIconLockGifSpeed.coerceIn(0.50f, 2.00f),
                    gifMaxFps = config.fodIconLockGifMaxFps.coerceIn(8, 30),
                    offsetX = config.fodIconLockOffsetX.coerceIn(-1.0f, 1.0f),
                    offsetY = config.fodIconLockOffsetY.coerceIn(-1.0f, 1.0f),
                    cropZoom = config.fodIconLockCropZoom.coerceIn(0.50f, 4.00f),
                )
            }
            if (config.fodIconAodEnabled && FodIconStore.isValidAssetId(config.fodIconAodAssetId)) {
                return SlotSpec(
                    assetId = config.fodIconAodAssetId,
                    isAnimated = config.fodIconAodIsAnimated,
                    scale = config.fodIconAodScale.coerceIn(0.50f, 2.50f),
                    alpha = config.fodIconAodAlpha.coerceIn(0.10f, 1.00f),
                    cropShape = config.fodIconAodCropShape.coerceIn(0, 1),
                    gifPlayMode = config.fodIconAodGifPlayMode.coerceIn(0, 1),
                    gifSpeed = config.fodIconAodGifSpeed.coerceIn(0.50f, 2.00f),
                    gifMaxFps = config.fodIconAodGifMaxFps.coerceIn(8, 30),
                    offsetX = config.fodIconAodOffsetX.coerceIn(-1.0f, 1.0f),
                    offsetY = config.fodIconAodOffsetY.coerceIn(-1.0f, 1.0f),
                    cropZoom = config.fodIconAodCropZoom.coerceIn(0.50f, 4.00f),
                )
            }
            return null
        }

        /** 计算目标渲染边长（像素），受最小可辨识尺寸与屏幕安全上限钳制。 */
        @JvmStatic
        fun computeTargetEdgePx(
            basePx: Int,
            scale: Float,
            minEdgePx: Int,
            maxAllowedPx: Int,
        ): Int {
            val clampedMax = max(minEdgePx, maxAllowedPx)
            return (basePx * scale.coerceIn(0.50f, 2.50f))
                .roundToInt()
                .coerceIn(minEdgePx, clampedMax)
        }

        private fun decodeMedia(appCtx: Context, spec: SlotSpec): DecodedMedia? {
            val bytes = FodIconStore.readAssetBytesLocal(appCtx, spec.assetId) ?: return null
            if (bytes.isEmpty()) return null
            return try {
                // 1. GIF 动图（统一解码完整未裁切帧，绘制时实时应用圆形裁切与偏移）
                if (GifFrameDecoder.isGif(bytes)) {
                    val gif = GifFrameDecoder.decodeBitmaps(
                        bytes,
                        FodIconStore.MAX_ANIMATED_DIM,
                        FodIconStore.MAX_GIF_FRAMES,
                        spec.gifMaxFps,
                        false,
                    )
                    if (gif != null && gif.frames != null && gif.frames.isNotEmpty()) {
                        return DecodedMedia.Gif(gif, max(1, gif.width), max(1, gif.height))
                    }
                }

                // 2. 动态 WebP（minSdk = 29）
                if (spec.isAnimated && GifFrameDecoder.isAnimatedWebp(bytes)) {
                    val src = ImageDecoder.createSource(bytes)
                    val drawable = ImageDecoder.decodeDrawable(src) { decoder, info, _ ->
                        val w = info.size.width
                        val h = info.size.height
                        val maxEdge = max(w, h)
                        if (maxEdge > FodIconStore.MAX_ANIMATED_DIM && w > 0 && h > 0) {
                            val ratio = FodIconStore.MAX_ANIMATED_DIM.toFloat() / maxEdge.toFloat()
                            decoder.setTargetSize(
                                (w * ratio).roundToInt().coerceAtLeast(1),
                                (h * ratio).roundToInt().coerceAtLeast(1),
                            )
                        }
                    }
                    if (drawable is AnimatedImageDrawable) {
                        return DecodedMedia.AnimatedWebp(
                            drawable,
                            max(1, drawable.intrinsicWidth),
                            max(1, drawable.intrinsicHeight),
                        )
                    }
                }

                // 3. 静态图兜底
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
                var processed = raw
                val maxEdge = max(processed.width, processed.height)
                if (maxEdge > FodIconStore.MAX_STATIC_DIM) {
                    val ratio = FodIconStore.MAX_STATIC_DIM.toFloat() / maxEdge.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        processed,
                        (processed.width * ratio).roundToInt().coerceAtLeast(1),
                        (processed.height * ratio).roundToInt().coerceAtLeast(1),
                        true,
                    )
                    if (scaled !== processed) {
                        processed.recycle()
                        processed = scaled
                    }
                }
                DecodedMedia.Static(processed, max(1, processed.width), max(1, processed.height))
            } catch (_: Throwable) {
                null
            }
        }
    }
}
