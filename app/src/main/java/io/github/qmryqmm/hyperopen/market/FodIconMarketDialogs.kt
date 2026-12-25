package io.github.qmryqmm.hyperopen.market

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.qmryqmm.hyperopen.BuildConfig
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.ui.HyperOpenConfigState
import io.github.qmryqmm.hyperopen.ui.components.MiuixLoadingRow
import io.github.qmryqmm.hyperopen.util.FodIconStore
import io.github.qmryqmm.hyperopen.util.GifFrameDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/** 目标应用槽位选项。 */
enum class FodApplyTarget {
    AOD,
    LOCK,
    BOTH,
}

private sealed class FodPreviewMedia {
    abstract val isAnimated: Boolean

    class Static(val bitmap: Bitmap) : FodPreviewMedia() {
        override val isAnimated: Boolean = false
        override fun release() {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    class Gif(val decoded: GifFrameDecoder.DecodedGif) : FodPreviewMedia() {
        override val isAnimated: Boolean = decoded.frames != null && decoded.frames.size > 1
        override fun release() {
            decoded.recycleAll()
        }
    }

    class AnimatedWebp(val drawable: AnimatedImageDrawable) : FodPreviewMedia() {
        override val isAnimated: Boolean = true
        override fun release() {
            runCatching { drawable.stop() }
        }
    }

    abstract fun release()
}

private fun decodeFodPreviewMedia(
    bytes: ByteArray,
    circleCrop: Boolean,
    maxFps: Int,
    isAnimatedHint: Boolean,
): FodPreviewMedia? {
    if (bytes.isEmpty()) return null
    return try {
        if (GifFrameDecoder.isGif(bytes)) {
            val decoded = GifFrameDecoder.decodeBitmaps(
                bytes,
                FodIconStore.MAX_ANIMATED_DIM,
                FodIconStore.MAX_GIF_FRAMES,
                maxFps.coerceIn(8, 30),
                circleCrop,
            )
            if (decoded != null && decoded.frames.isNotEmpty()) {
                return FodPreviewMedia.Gif(decoded)
            }
        }
        if (isAnimatedHint && GifFrameDecoder.isAnimatedWebp(bytes)) {
            val src = ImageDecoder.createSource(bytes)
            val drawable = ImageDecoder.decodeDrawable(src) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val maxEdge = maxOf(w, h)
                if (maxEdge > FodIconStore.MAX_ANIMATED_DIM && w > 0 && h > 0) {
                    val ratio = FodIconStore.MAX_ANIMATED_DIM.toFloat() / maxEdge.toFloat()
                    decoder.setTargetSize(
                        (w * ratio).roundToInt().coerceAtLeast(1),
                        (h * ratio).roundToInt().coerceAtLeast(1),
                    )
                }
            }
            if (drawable is AnimatedImageDrawable) {
                return FodPreviewMedia.AnimatedWebp(drawable)
            }
        }
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val out = if (circleCrop) {
            val cropped = GifFrameDecoder.applyCircleCrop(raw)
            if (cropped != null && cropped !== raw) {
                raw.recycle()
                cropped
            } else {
                raw
            }
        } else {
            raw
        }
        FodPreviewMedia.Static(out)
    } catch (_: Throwable) {
        null
    }
}

@Composable
private fun FodLivePreviewStage(
    media: FodPreviewMedia?,
    loading: Boolean,
    errorText: String?,
    scale: Float,
    alpha: Float,
    cropShape: Int,
    gifPlayMode: Int,
    gifSpeed: Float,
    gifMaxFps: Int,
    bgMode: Int, // 0=OLED, 1=Dark, 2=Light
    showReferenceRing: Boolean,
    replayToken: Int,
    onStageClick: () -> Unit,
) {
    var gifFrameIdx by remember { mutableIntStateOf(0) }
    LaunchedEffect(media, gifPlayMode, gifSpeed, gifMaxFps, replayToken) {
        if (media !is FodPreviewMedia.Gif || media.decoded.frames.size <= 1) {
            gifFrameIdx = 0
            return@LaunchedEffect
        }
        gifFrameIdx = 0
        val frames = media.decoded.frames
        val delays = media.decoded.delaysMs
        val fpsCap = gifMaxFps.coerceIn(8, 30)
        while (true) {
            val waitMs = GifFrameDecoder.computeEffectiveDelayMs(
                delays[gifFrameIdx.coerceIn(0, delays.lastIndex)],
                gifSpeed,
                fpsCap,
            ).toLong()
            delay(waitMs)
            val next = gifFrameIdx + 1
            if (next >= frames.size) {
                if (gifPlayMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE) {
                    gifFrameIdx = frames.lastIndex
                    break
                } else {
                    gifFrameIdx = 0
                }
            } else {
                gifFrameIdx = next
            }
        }
    }

    val bgModifier = when (bgMode) {
        1 -> Modifier.background(Brush.verticalGradient(listOf(Color(0xFF1B2435), Color(0xFF0E131D))))
        2 -> Modifier.background(Brush.verticalGradient(listOf(Color(0xFFE9EEF5), Color(0xFFD0DCEB))))
        else -> Modifier.background(Color.Black)
    }
    val isDark = bgMode != 2
    val baseSizeDp = 64f
    val targetDp = (baseSizeDp * scale.coerceIn(0.50f, 2.50f)).coerceIn(28f, 176f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(14.dp))
            .then(bgModifier)
            .clickable(onClick = onStageClick),
        contentAlignment = Alignment.Center,
    ) {
        if (showReferenceRing) {
            val ringColor = if (isDark) Color.White.copy(alpha = 0.50f) else Color.Black.copy(alpha = 0.42f)
            Canvas(modifier = Modifier.size(baseSizeDp.dp)) {
                drawCircle(
                    color = ringColor,
                    radius = min(size.width, size.height) / 2f,
                    style = Stroke(
                        width = 1.8.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                    ),
                )
            }
        }

        when {
            loading -> MiuixLoadingRow(text = "正在加载预览…")
            errorText != null -> Text(
                text = errorText,
                fontSize = 12.sp,
                color = if (isDark) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.7f),
            )
            media is FodPreviewMedia.Static -> {
                if (!media.bitmap.isRecycled) {
                    Image(
                        bitmap = media.bitmap.asImageBitmap(),
                        contentDescription = "指纹图标预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(targetDp.dp)
                            .alpha(alpha.coerceIn(0.10f, 1.00f)),
                    )
                }
            }
            media is FodPreviewMedia.Gif -> {
                val safeIdx = gifFrameIdx.coerceIn(0, media.decoded.frames.lastIndex)
                val bmp = media.decoded.frames[safeIdx]
                if (!bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "GIF 指纹图标预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(targetDp.dp)
                            .alpha(alpha.coerceIn(0.10f, 1.00f)),
                    )
                }
            }
            media is FodPreviewMedia.AnimatedWebp -> {
                val clipMod = if (cropShape == HyperOpenConfig.FOD_ICON_CROP_CIRCLE) {
                    Modifier.clip(RoundedCornerShape(percent = 50))
                } else {
                    Modifier
                }
                AndroidView(
                    factory = { context ->
                        ImageView(context).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                        }
                    },
                    update = { iv ->
                        val aid = media.drawable
                        aid.setRepeatCount(
                            if (gifPlayMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP) {
                                AnimatedImageDrawable.REPEAT_INFINITE
                            } else {
                                0
                            }
                        )
                        iv.setImageDrawable(aid)
                        aid.start()
                    },
                    modifier = Modifier
                        .size(targetDp.dp)
                        .then(clipMod)
                        .alpha(alpha.coerceIn(0.10f, 1.00f)),
                )
                LaunchedEffect(replayToken, media) {
                    runCatching {
                        media.drawable.stop()
                        media.drawable.start()
                    }
                }
            }
        }
    }
}

/** 指纹图标市场详情与下载应用底部弹窗。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FodIconMarketDetailSheet(
    show: Boolean,
    item: MarketFodIconSummary,
    isOwner: Boolean,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onApply: (bytes: ByteArray, target: FodApplyTarget, applyRecParams: Boolean) -> Unit,
    onDeleted: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var mediaBytes by remember(item.id) { mutableStateOf<ByteArray?>(null) }
    var previewMedia by remember(item.id) { mutableStateOf<FodPreviewMedia?>(null) }
    var loadingMedia by remember(item.id) { mutableStateOf(true) }
    var mediaError by remember(item.id) { mutableStateOf<String?>(null) }

    var bgMode by remember(item.id) { mutableIntStateOf(0) }
    var showReferenceRing by remember(item.id) { mutableStateOf(true) }
    var replayToken by remember(item.id) { mutableIntStateOf(0) }

    var targetSlot by remember(item.id) { mutableStateOf(FodApplyTarget.BOTH) }
    var applyRecParams by remember(item.id) { mutableStateOf(true) }
    var applying by remember(item.id) { mutableStateOf(false) }

    var showReportDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var actionBusy by remember { mutableStateOf(false) }
    var actionMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(item.id) {
        loadingMedia = true
        mediaError = null
        val old = previewMedia
        val res = runCatching {
            val bytes = MarketApiClient.downloadFodIconMedia(ctx, item, download = false)
            val decoded = withContext(Dispatchers.IO) {
                decodeFodPreviewMedia(
                    bytes = bytes,
                    circleCrop = item.recCropShape == HyperOpenConfig.FOD_ICON_CROP_CIRCLE,
                    maxFps = item.recGifMaxFps,
                    isAnimatedHint = item.isAnimated,
                )
            }
            bytes to decoded
        }
        loadingMedia = false
        res.onSuccess { (bytes, decoded) ->
            mediaBytes = bytes
            previewMedia = decoded
            old?.release()
            if (decoded == null) {
                mediaError = "预览解码失败，但仍可尝试下载应用"
            }
        }.onFailure { err ->
            old?.release()
            mediaError = err.message ?: "媒体下载失败"
        }
    }

    DisposableEffect(item.id) {
        onDispose {
            previewMedia?.release()
            previewMedia = null
        }
    }

    WindowBottomSheet(
        show = show,
        title = item.name,
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MarketAuthorBadgeRow(
                author = item.author,
                isOfficial = item.authorIsOfficial,
                badgeLabel = item.authorBadgeLabel,
                prefix = "作者：",
                suffix = "· ${item.downloads} 次下载 · ${formatMarketShortTime(item.createdAt)}",
                fontSize = 12.sp,
            )

            FodLivePreviewStage(
                media = previewMedia,
                loading = loadingMedia,
                errorText = mediaError,
                scale = item.recScale,
                alpha = item.recAlpha,
                cropShape = item.recCropShape,
                gifPlayMode = item.recGifPlayMode,
                gifSpeed = item.recGifSpeed,
                gifMaxFps = item.recGifMaxFps,
                bgMode = bgMode,
                showReferenceRing = showReferenceRing,
                replayToken = replayToken,
                onStageClick = {
                    if (previewMedia?.isAnimated == true) replayToken++
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MarketFilterChip("纯黑 OLED", bgMode == 0, { bgMode = 0 })
                MarketFilterChip("深色底", bgMode == 1, { bgMode = 1 })
                MarketFilterChip("浅色底", bgMode == 2, { bgMode = 2 })
                Spacer(Modifier.weight(1f))
                if (previewMedia?.isAnimated == true) {
                    MarketFilterChip("重播", false, { replayToken++ })
                }
                MarketFilterChip(
                    label = if (showReferenceRing) "参考环开" else "参考环关",
                    selected = showReferenceRing,
                    onClick = { showReferenceRing = !showReferenceRing },
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MarketBadgePill(
                    item.formatLabel(),
                    if (item.isAnimated) MARKET_COLOR_AMBER else MiuixTheme.colorScheme.primary,
                    if (item.isAnimated) MARKET_COLOR_AMBER_BG else MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                )
                if (item.width > 0 && item.height > 0) {
                    MarketBadgePill(
                        "${item.width}×${item.height}",
                        MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        MiuixTheme.colorScheme.surfaceVariant,
                    )
                }
                if (item.isAnimated) {
                    val dur = item.durationText()
                    val txt = if (dur.isNotEmpty()) "${item.frameCount} 帧 · $dur" else "${item.frameCount} 帧"
                    MarketBadgePill(txt, MiuixTheme.colorScheme.onSurfaceVariantSummary, MiuixTheme.colorScheme.surfaceVariant)
                }
                MarketBadgePill(
                    formatMarketSize(item.sizeBytes),
                    MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    MiuixTheme.colorScheme.surfaceVariant,
                )
                item.tags.forEach { tag ->
                    MarketBadgePill("#$tag", MiuixTheme.colorScheme.primary, MiuixTheme.colorScheme.primary.copy(alpha = 0.1f))
                }
            }

            if (item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            val recCropLabel = if (item.recCropShape == HyperOpenConfig.FOD_ICON_CROP_CIRCLE) "圆形裁切" else "原图比例"
            val recPlayLabel = if (item.recGifPlayMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP) "循环" else "播 1 轮"
            val recSummary = buildString {
                append("推荐缩放 ${(item.recScale * 100).roundToInt()}%")
                append(" · 透明度 ${(item.recAlpha * 100).roundToInt()}%")
                append(" · $recCropLabel")
                if (item.isAnimated) {
                    append(" · $recPlayLabel ${String.format(Locale.US, "%.2fx", item.recGifSpeed)} ≤${item.recGifMaxFps}fps")
                }
            }
            Text(
                text = recSummary,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            Text("应用到哪个槽位", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MarketFilterChip("息屏 (AOD)", targetSlot == FodApplyTarget.AOD, { targetSlot = FodApplyTarget.AOD })
                MarketFilterChip("亮屏锁屏", targetSlot == FodApplyTarget.LOCK, { targetSlot = FodApplyTarget.LOCK })
                MarketFilterChip("同时应用", targetSlot == FodApplyTarget.BOTH, { targetSlot = FodApplyTarget.BOTH })
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { applyRecParams = !applyRecParams }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("同时应用作者推荐参数", fontSize = 14.sp)
                    Text(
                        "关闭时仅替换图标素材，保留你当前调整的缩放/亮度/裁切",
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Switch(checked = applyRecParams, onCheckedChange = { applyRecParams = it })
            }

            actionMsg?.let {
                MarketBannerBox(it, MARKET_COLOR_RED, MARKET_COLOR_RED_BG)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    text = "举报",
                    onClick = { showReportDialog = true },
                )
                if (isOwner) {
                    TextButton(
                        text = "撤回删除",
                        onClick = { showDeleteDialog = true },
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    text = if (applying) "应用中…" else "下载并应用",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    enabled = !applying && !loadingMedia && !actionBusy,
                    onClick = {
                        applying = true
                        actionMsg = null
                        scope.launch {
                            val res = runCatching {
                                val bytes = mediaBytes
                                    ?: MarketApiClient.downloadFodIconMedia(ctx, item, download = true)
                                if (mediaBytes != null) {
                                    // 已有缓存预览字节时异步上报一次下载计数
                                    launch(Dispatchers.IO) {
                                        runCatching { MarketApiClient.getFodIconDetail(ctx, item.id, download = true) }
                                    }
                                }
                                bytes
                            }
                            applying = false
                            res.onSuccess { bytes ->
                                onApply(bytes, targetSlot, applyRecParams)
                                onDismiss()
                            }.onFailure { err ->
                                actionMsg = err.message ?: "下载失败"
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }

    if (showReportDialog) {
        MarketReportDialog(
            show = true,
            itemName = item.name,
            isSubmitting = actionBusy,
            errorMessage = actionMsg,
            onDismiss = { showReportDialog = false },
            onSubmit = { reason ->
                actionBusy = true
                actionMsg = null
                scope.launch {
                    val res = runCatching { MarketApiClient.reportFodIcon(ctx, item.id, reason) }
                    actionBusy = false
                    res.onSuccess { r ->
                        showReportDialog = false
                        actionMsg = null
                        android.widget.Toast.makeText(
                            ctx,
                            if (r.hidden) "已举报，该条目因举报较多已自动隐藏" else "感谢反馈，已提交举报",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                        if (r.hidden) {
                            onDeleted()
                            onDismiss()
                        }
                    }.onFailure { err ->
                        actionMsg = err.message ?: "举报失败"
                    }
                }
            },
        )
    }

    if (showDeleteDialog) {
        MarketDeleteConfirmDialog(
            show = true,
            itemName = item.name,
            isDeleting = actionBusy,
            errorMessage = actionMsg,
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                actionBusy = true
                actionMsg = null
                scope.launch {
                    val res = runCatching { MarketApiClient.deleteFodIcon(ctx, item.id) }
                    actionBusy = false
                    res.onSuccess {
                        showDeleteDialog = false
                        android.widget.Toast.makeText(ctx, "已删除指纹图标", android.widget.Toast.LENGTH_SHORT).show()
                        onDeleted()
                        onDismiss()
                    }.onFailure { err ->
                        actionMsg = err.message ?: "删除失败"
                    }
                }
            },
        )
    }
}

private data class PreparedUploadAsset(
    val bytes: ByteArray,
    val fileName: String,
    val mimeType: String,
    val isAnimated: Boolean,
    val infoText: String,
)

private fun prepareUploadBytes(
    rawBytes: ByteArray,
    fallbackName: String,
): Result<PreparedUploadAsset> {
    if (rawBytes.isEmpty()) {
        return Result.failure(IllegalArgumentException("所选图片内容为空"))
    }
    if (GifFrameDecoder.isGif(rawBytes)) {
        val probe = GifFrameDecoder.probe(rawBytes)
        if (rawBytes.size > MarketApiClient.MAX_FOD_ICON_UPLOAD_BYTES) {
            return Result.failure(IllegalArgumentException("GIF 超过 5 MB 上限（当前 ${formatMarketSize(rawBytes.size)}），请压缩帧数或尺寸"))
        }
        val frameNote = if (probe != null && probe.frameCount > 1) "${probe.frameCount} 帧" else "单帧"
        val dimNote = if (probe != null) "${probe.width}×${probe.height}" else "未知尺寸"
        return Result.success(
            PreparedUploadAsset(
                bytes = rawBytes,
                fileName = if (fallbackName.endsWith(".gif", true)) fallbackName else "icon.gif",
                mimeType = "image/gif",
                isAnimated = probe != null && probe.frameCount > 1,
                infoText = "GIF · $dimNote · $frameNote · ${formatMarketSize(rawBytes.size)}",
            )
        )
    }
    if (GifFrameDecoder.isAnimatedWebp(rawBytes)) {
        if (rawBytes.size > MarketApiClient.MAX_FOD_ICON_UPLOAD_BYTES) {
            return Result.failure(IllegalArgumentException("动态 WebP 超过 5 MB 上限（当前 ${formatMarketSize(rawBytes.size)}）"))
        }
        return Result.success(
            PreparedUploadAsset(
                bytes = rawBytes,
                fileName = if (fallbackName.endsWith(".webp", true)) fallbackName else "icon.webp",
                mimeType = "image/webp",
                isAnimated = true,
                infoText = "动态 WebP · ${formatMarketSize(rawBytes.size)}",
            )
        )
    }

    // 静态图：如已合规且 <= 5 MB 直接校验尺寸；超限则自动缩放转 PNG
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
    val origW = opts.outWidth
    val origH = opts.outHeight
    val origMime = opts.outMimeType?.lowercase().orEmpty()
    val allowedDirectMime = origMime in setOf("image/png", "image/jpeg", "image/webp")
    if (allowedDirectMime &&
        rawBytes.size <= MarketApiClient.MAX_FOD_ICON_UPLOAD_BYTES &&
        origW in 16..2048 && origH in 16..2048
    ) {
        val ext = when (origMime) {
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            else -> "png"
        }
        return Result.success(
            PreparedUploadAsset(
                bytes = rawBytes,
                fileName = "icon.$ext",
                mimeType = origMime,
                isAnimated = false,
                infoText = "${ext.uppercase(Locale.US)} · ${origW}×${origH} · ${formatMarketSize(rawBytes.size)}",
            )
        )
    }

    return try {
        val src = ImageDecoder.createSource(rawBytes)
        val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
            val w = info.size.width
            val h = info.size.height
            val maxEdge = maxOf(w, h)
            if (maxEdge > FodIconStore.MAX_STATIC_DIM && w > 0 && h > 0) {
                val ratio = FodIconStore.MAX_STATIC_DIM.toFloat() / maxEdge.toFloat()
                decoder.setTargetSize(
                    (w * ratio).roundToInt().coerceAtLeast(16),
                    (h * ratio).roundToInt().coerceAtLeast(16),
                )
            }
        }
        val out = ByteArrayOutputStream()
        val w = bmp.width
        val h = bmp.height
        try {
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                return Result.failure(IllegalArgumentException("图片转码 PNG 失败"))
            }
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
        val pngBytes = out.toByteArray()
        if (pngBytes.size > MarketApiClient.MAX_FOD_ICON_UPLOAD_BYTES) {
            return Result.failure(IllegalArgumentException("转码后仍超过 5 MB 上限"))
        }
        Result.success(
            PreparedUploadAsset(
                bytes = pngBytes,
                fileName = "icon.png",
                mimeType = "image/png",
                isAnimated = false,
                infoText = "PNG（已自动优化）· ${w}×${h} · ${formatMarketSize(pngBytes.size)}",
            )
        )
    } catch (t: Throwable) {
        Result.failure(IllegalArgumentException("不支持或已损坏的图片格式"))
    }
}

/** 指纹图标上传弹窗（支持直接选择本地图标库素材、本机 AOD/锁屏槽位或从相册新选）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FodIconMarketUploadDialog(
    show: Boolean,
    state: HyperOpenConfigState,
    initialSlotIsAod: Boolean?,
    initialAssetId: String? = null,
    initialAssetName: String = "",
    onDismiss: () -> Unit,
    onUploaded: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val hasAod = state.fodIconAodAssetId.isNotEmpty()
    val hasLock = state.fodIconLockAssetId.isNotEmpty()
    val hasExplicitAsset = !initialAssetId.isNullOrBlank()

    var sourceMode by remember(show, initialSlotIsAod, initialAssetId) {
        mutableStateOf(
            when {
                hasExplicitAsset -> "asset"
                initialSlotIsAod == true && hasAod -> "aod"
                initialSlotIsAod == false && hasLock -> "lock"
                hasAod -> "aod"
                hasLock -> "lock"
                else -> "picker"
            }
        )
    }

    var prepared by remember(show) { mutableStateOf<PreparedUploadAsset?>(null) }
    var previewMedia by remember(show) { mutableStateOf<FodPreviewMedia?>(null) }
    var sourceError by remember(show) { mutableStateOf<String?>(null) }

    var name by remember(show, initialAssetName) { mutableStateOf(initialAssetName.take(60)) }
    var description by remember(show) { mutableStateOf("") }
    var author by remember(show) { mutableStateOf(MarketSettings.getLastAuthor(ctx)) }
    var tagsText by remember(show) { mutableStateOf("") }
    var recScale by remember(show) { mutableFloatStateOf(1.0f) }
    var recAlpha by remember(show) { mutableFloatStateOf(1.0f) }
    var recCropShape by remember(show) { mutableIntStateOf(HyperOpenConfig.FOD_ICON_CROP_ORIGINAL) }
    var recGifPlayMode by remember(show) { mutableIntStateOf(HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE) }
    var recGifSpeed by remember(show) { mutableFloatStateOf(1.0f) }
    var recGifMaxFps by remember(show) { mutableIntStateOf(20) }

    var submitting by remember(show) { mutableStateOf(false) }
    var submitError by remember(show) { mutableStateOf<String?>(null) }
    var uploadedId by remember(show) { mutableStateOf<String?>(null) }

    fun applyLoadedBytes(raw: ByteArray, fileName: String) {
        scope.launch {
            val res = withContext(Dispatchers.IO) { prepareUploadBytes(raw, fileName) }
            val old = previewMedia
            res.onSuccess { asset ->
                prepared = asset
                sourceError = null
                val decoded = withContext(Dispatchers.IO) {
                    decodeFodPreviewMedia(
                        bytes = asset.bytes,
                        circleCrop = recCropShape == HyperOpenConfig.FOD_ICON_CROP_CIRCLE,
                        maxFps = recGifMaxFps,
                        isAnimatedHint = asset.isAnimated,
                    )
                }
                previewMedia = decoded
                old?.release()
            }.onFailure { err ->
                prepared = null
                previewMedia = null
                old?.release()
                sourceError = err.message ?: "无法读取所选图片"
            }
        }
    }

    LaunchedEffect(show, sourceMode, initialAssetId) {
        if (!show) return@LaunchedEffect
        when (sourceMode) {
            "asset" -> {
                val targetId = initialAssetId ?: return@LaunchedEffect
                when (initialSlotIsAod) {
                    true -> {
                        recScale = state.fodIconAodScale
                        recAlpha = state.fodIconAodAlpha
                        recCropShape = state.fodIconAodCropShape
                        recGifPlayMode = state.fodIconAodGifPlayMode
                        recGifSpeed = state.fodIconAodGifSpeed
                        recGifMaxFps = state.fodIconAodGifMaxFps.toInt().coerceIn(8, 30)
                    }
                    false -> {
                        recScale = state.fodIconLockScale
                        recAlpha = state.fodIconLockAlpha
                        recCropShape = state.fodIconLockCropShape
                        recGifPlayMode = state.fodIconLockGifPlayMode
                        recGifSpeed = state.fodIconLockGifSpeed
                        recGifMaxFps = state.fodIconLockGifMaxFps.toInt().coerceIn(8, 30)
                    }
                    null -> Unit
                }
                val bytes = withContext(Dispatchers.IO) {
                    FodIconStore.readAssetBytesLocal(ctx, targetId)
                }
                if (bytes != null) {
                    applyLoadedBytes(bytes, targetId)
                } else {
                    sourceError = "读取所选本地图标失败"
                }
            }
            "aod" -> {
                if (hasAod) {
                    recScale = state.fodIconAodScale
                    recAlpha = state.fodIconAodAlpha
                    recCropShape = state.fodIconAodCropShape
                    recGifPlayMode = state.fodIconAodGifPlayMode
                    recGifSpeed = state.fodIconAodGifSpeed
                    recGifMaxFps = state.fodIconAodGifMaxFps.toInt().coerceIn(8, 30)
                    val bytes = withContext(Dispatchers.IO) {
                        FodIconStore.readAssetBytesLocal(ctx, state.fodIconAodAssetId)
                    }
                    if (bytes != null) {
                        applyLoadedBytes(bytes, state.fodIconAodAssetId)
                    } else {
                        sourceError = "读取本机息屏图标失败"
                    }
                }
            }
            "lock" -> {
                if (hasLock) {
                    recScale = state.fodIconLockScale
                    recAlpha = state.fodIconLockAlpha
                    recCropShape = state.fodIconLockCropShape
                    recGifPlayMode = state.fodIconLockGifPlayMode
                    recGifSpeed = state.fodIconLockGifSpeed
                    recGifMaxFps = state.fodIconLockGifMaxFps.toInt().coerceIn(8, 30)
                    val bytes = withContext(Dispatchers.IO) {
                        FodIconStore.readAssetBytesLocal(ctx, state.fodIconLockAssetId)
                    }
                    if (bytes != null) {
                        applyLoadedBytes(bytes, state.fodIconLockAssetId)
                    } else {
                        sourceError = "读取本机亮屏图标失败"
                    }
                }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            sourceMode = "picker"
            scope.launch {
                val rawRes = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("无法打开所选文件")
                    }
                }
                rawRes.onSuccess { bytes ->
                    applyLoadedBytes(bytes, uri.lastPathSegment ?: "icon.png")
                }.onFailure { err ->
                    sourceError = err.message ?: "读取图片失败"
                }
            }
        }
    }

    DisposableEffect(show) {
        onDispose {
            previewMedia?.release()
            previewMedia = null
        }
    }

    if (!show) return

    WindowDialog(
        show = show,
        title = if (uploadedId != null) "已提交人工审核" else "上传指纹图标到市场",
        onDismissRequest = { if (!submitting) onDismiss() },
    ) {
        if (uploadedId != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MarketBannerBox(
                    text = "你的指纹图标已成功提交！所有指纹图标均需管理员审核通过后才会公开上架。",
                    textColor = MARKET_COLOR_GREEN,
                    bgColor = MARKET_COLOR_GREEN_BG,
                )
                Text(
                    text = "条目 ID：$uploadedId",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                TextButton(
                    text = "完成",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        onUploaded()
                        onDismiss()
                    },
                )
            }
            return@WindowDialog
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MarketBannerBox(
                text = "所有指纹图标上传后均需管理员人工审核，通过后公开上架。",
                textColor = MARKET_COLOR_AMBER,
                bgColor = MARKET_COLOR_AMBER_BG,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (hasExplicitAsset) {
                    MarketFilterChip("已选本地图标", sourceMode == "asset", { sourceMode = "asset" })
                }
                if (hasAod) {
                    MarketFilterChip("本机息屏图标", sourceMode == "aod", { sourceMode = "aod" })
                }
                if (hasLock) {
                    MarketFilterChip("本机亮屏图标", sourceMode == "lock", { sourceMode = "lock" })
                }
                MarketFilterChip("从相册选取", sourceMode == "picker", { picker.launch("image/*") })
            }

            if (prepared != null || sourceError != null) {
                FodLivePreviewStage(
                    media = previewMedia,
                    loading = false,
                    errorText = sourceError,
                    scale = recScale,
                    alpha = recAlpha,
                    cropShape = recCropShape,
                    gifPlayMode = recGifPlayMode,
                    gifSpeed = recGifSpeed,
                    gifMaxFps = recGifMaxFps,
                    bgMode = if (sourceMode == "lock") 1 else 0,
                    showReferenceRing = true,
                    replayToken = 0,
                    onStageClick = {},
                )
                prepared?.let {
                    Text(
                        text = it.infoText,
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }

            TextField(
                value = name,
                onValueChange = { name = it.take(60) },
                label = "图标名称（必填）",
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            TextField(
                value = author,
                onValueChange = { author = it.take(40) },
                label = "作者昵称（必填）",
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            TextField(
                value = description,
                onValueChange = { description = it.take(500) },
                label = "简介说明（选填）",
                maxLines = 3,
            )
            TextField(
                value = tagsText,
                onValueChange = { tagsText = it.take(120) },
                label = "标签（空格或逗号分隔，最多 8 个）",
                singleLine = true,
            )

            submitError?.let {
                MarketBannerBox(it, MARKET_COLOR_RED, MARKET_COLOR_RED_BG)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    text = "取消",
                    enabled = !submitting,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = if (submitting) "上传中…" else "提交审核",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    enabled = !submitting && prepared != null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val asset = prepared ?: return@TextButton
                        val cleanName = name.trim()
                        val cleanAuthor = author.trim()
                        if (cleanName.isEmpty()) {
                            submitError = "请输入图标名称"
                            return@TextButton
                        }
                        if (cleanAuthor.isEmpty()) {
                            submitError = "请输入作者昵称"
                            return@TextButton
                        }
                        submitting = true
                        submitError = null
                        scope.launch {
                            val res = runCatching {
                                MarketApiClient.uploadFodIcon(
                                    ctx = ctx,
                                    name = cleanName,
                                    description = description.trim(),
                                    author = cleanAuthor,
                                    tags = parseMarketTagsInput(tagsText),
                                    recScale = recScale,
                                    recAlpha = recAlpha,
                                    recCropShape = recCropShape,
                                    recGifPlayMode = recGifPlayMode,
                                    recGifSpeed = recGifSpeed,
                                    recGifMaxFps = recGifMaxFps,
                                    minAppVersionCode = BuildConfig.VERSION_CODE,
                                    appVersion = BuildConfig.VERSION_NAME,
                                    fileBytes = asset.bytes,
                                    fileName = asset.fileName,
                                    mimeType = asset.mimeType,
                                )
                            }
                            submitting = false
                            res.onSuccess { uploaded ->
                                MarketSettings.setLastAuthor(ctx, cleanAuthor)
                                uploadedId = uploaded.id
                            }.onFailure { err ->
                                submitError = err.message ?: "上传失败"
                            }
                        }
                    },
                )
            }
        }
    }
}
