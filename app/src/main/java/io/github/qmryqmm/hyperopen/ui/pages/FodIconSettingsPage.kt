package io.github.qmryqmm.hyperopen.ui.pages

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.market.MARKET_COLOR_RED
import io.github.qmryqmm.hyperopen.market.MARKET_COLOR_RED_BG
import io.github.qmryqmm.hyperopen.market.MarketFilterChip
import io.github.qmryqmm.hyperopen.market.formatMarketSize
import io.github.qmryqmm.hyperopen.ui.HyperOpenConfigState
import io.github.qmryqmm.hyperopen.ui.SegmentedTopTabBar
import io.github.qmryqmm.hyperopen.util.FodIconStore
import io.github.qmryqmm.hyperopen.util.GifFrameDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private val CROP_SHAPE_OPTIONS: List<Pair<Int, DropdownItem>> = listOf(
    HyperOpenConfig.FOD_ICON_CROP_ORIGINAL to DropdownItem(
        text = "原图比例",
        summary = "保持图片/动图原始宽高比居中显示",
    ),
    HyperOpenConfig.FOD_ICON_CROP_CIRCLE to DropdownItem(
        text = "圆形裁切",
        summary = "以中心正方形裁切为抗锯齿正圆，更贴合指纹区域",
    ),
)
private val CROP_SHAPE_ITEMS: List<DropdownItem> = CROP_SHAPE_OPTIONS.map { it.second }

private val GIF_PLAY_MODE_OPTIONS: List<Pair<Int, DropdownItem>> = listOf(
    HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE to DropdownItem(
        text = "每次亮出播放 1 轮后定格",
        summary = "播完停在最后一帧",
    ),
    HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP to DropdownItem(
        text = "可见期间循环播放",
        summary = "图标亮出期间持续循环播放",
    ),
)
private val GIF_PLAY_MODE_ITEMS: List<DropdownItem> = GIF_PLAY_MODE_OPTIONS.map { it.second }

/** 预览解码产物，统一管理资源释放。 */
private sealed class PreviewMedia {
    abstract val metaText: String
    abstract val isAnimated: Boolean
    abstract val intrinsicWidth: Int
    abstract val intrinsicHeight: Int

    data class Static(
        val bitmap: Bitmap,
        override val metaText: String,
    ) : PreviewMedia() {
        override val isAnimated: Boolean = false
        override val intrinsicWidth: Int = bitmap.width.coerceAtLeast(1)
        override val intrinsicHeight: Int = bitmap.height.coerceAtLeast(1)
    }

    data class Gif(
        val decoded: GifFrameDecoder.DecodedGif,
        override val metaText: String,
    ) : PreviewMedia() {
        override val isAnimated: Boolean = decoded.frames.size > 1
        override val intrinsicWidth: Int = decoded.width.coerceAtLeast(1)
        override val intrinsicHeight: Int = decoded.height.coerceAtLeast(1)
    }

    data class AnimatedWebp(
        val drawable: AnimatedImageDrawable,
        val width: Int,
        val height: Int,
        override val metaText: String,
    ) : PreviewMedia() {
        override val isAnimated: Boolean = true
        override val intrinsicWidth: Int = width.coerceAtLeast(1)
        override val intrinsicHeight: Int = height.coerceAtLeast(1)
    }

    fun release() {
        when (this) {
            is Static -> if (!bitmap.isRecycled) bitmap.recycle()
            is Gif -> decoded.recycleAll()
            is AnimatedWebp -> runCatching { drawable.stop() }
        }
    }
}

/**
 * 息屏 (AOD) 与亮屏锁屏独立自定义指纹图标配置子页。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FodIconSettingsPage(
    contentPadding: PaddingValues,
    lazyListState: LazyListState,
    state: HyperOpenConfigState,
    onPersistImmediate: () -> Unit,
    onPersistDebounced: () -> Unit,
    libraryRevision: Int = 0,
    onShareAssetToMarket: ((assetId: String, label: String, slotIsAod: Boolean?) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var slotIndex by remember { mutableIntStateOf(0) } // 0 = AOD, 1 = Lock
    val isAod = slotIndex == 0

    val enabled = if (isAod) state.fodIconAodEnabled else state.fodIconLockEnabled
    val assetId = if (isAod) state.fodIconAodAssetId else state.fodIconLockAssetId
    val isAnimated = if (isAod) state.fodIconAodIsAnimated else state.fodIconLockIsAnimated
    val scale = if (isAod) state.fodIconAodScale else state.fodIconLockScale
    val alpha = if (isAod) state.fodIconAodAlpha else state.fodIconLockAlpha
    val cropShape = if (isAod) state.fodIconAodCropShape else state.fodIconLockCropShape
    val gifPlayMode = if (isAod) state.fodIconAodGifPlayMode else state.fodIconLockGifPlayMode
    val gifSpeed = if (isAod) state.fodIconAodGifSpeed else state.fodIconLockGifSpeed
    val gifMaxFps = if (isAod) state.fodIconAodGifMaxFps else state.fodIconLockGifMaxFps
    val offsetX = if (isAod) state.fodIconAodOffsetX else state.fodIconLockOffsetX
    val offsetY = if (isAod) state.fodIconAodOffsetY else state.fodIconLockOffsetY
    val cropZoom = if (isAod) state.fodIconAodCropZoom else state.fodIconLockCropZoom

    var showReferenceRing by remember { mutableStateOf(true) }
    var lockPreviewLightBg by remember { mutableStateOf(false) }
    var replayToken by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var isGestureActive by remember { mutableStateOf(false) }

    var localAssets by remember { mutableStateOf<List<FodIconStore.LocalAsset>>(emptyList()) }
    var internalLibraryRevision by remember { mutableIntStateOf(0) }
    var showManageSheet by remember { mutableStateOf(false) }
    var actionTargetAsset by remember { mutableStateOf<FodIconStore.LocalAsset?>(null) }
    val thumbCache = remember { mutableStateMapOf<String, Bitmap>() }

    LaunchedEffect(libraryRevision, internalLibraryRevision, state.fodIconAodAssetId, state.fodIconLockAssetId) {
        val list = withContext(Dispatchers.IO) { FodIconStore.listLocalAssets(ctx) }
        val validIds = list.map { it.assetId }.toHashSet()
        val staleKeys = thumbCache.keys.filter { it !in validIds }
        staleKeys.forEach { key ->
            val oldBmp = thumbCache.remove(key)
            if (oldBmp != null && !oldBmp.isRecycled) oldBmp.recycle()
        }
        localAssets = list
    }

    DisposableEffect(Unit) {
        onDispose {
            thumbCache.values.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            thumbCache.clear()
        }
    }

    fun applyLocalAsset(asset: FodIconStore.LocalAsset, toAod: Boolean, toLock: Boolean) {
        if (toAod) {
            state.fodIconAodAssetId = asset.assetId
            state.fodIconAodIsAnimated = asset.isAnimated
            state.fodIconAodEnabled = true
        }
        if (toLock) {
            state.fodIconLockAssetId = asset.assetId
            state.fodIconLockIsAnimated = asset.isAnimated
            state.fodIconLockEnabled = true
        }
        replayToken++
        onPersistImmediate()
    }

    fun deleteLocalAssets(targetIds: Set<String>) {
        if (targetIds.isEmpty()) return
        scope.launch {
            val deletedCount = withContext(Dispatchers.IO) {
                FodIconStore.deleteAssets(ctx, targetIds)
            }
            var changedSlot = false
            if (state.fodIconAodAssetId in targetIds) {
                state.fodIconAodEnabled = false
                state.fodIconAodAssetId = ""
                state.fodIconAodIsAnimated = false
                changedSlot = true
            }
            if (state.fodIconLockAssetId in targetIds) {
                state.fodIconLockEnabled = false
                state.fodIconLockAssetId = ""
                state.fodIconLockIsAnimated = false
                changedSlot = true
            }
            if (changedSlot) {
                onPersistImmediate()
            }
            targetIds.forEach { id ->
                val oldBmp = thumbCache.remove(id)
                if (oldBmp != null && !oldBmp.isRecycled) oldBmp.recycle()
            }
            internalLibraryRevision++
            Toast.makeText(
                ctx,
                if (deletedCount > 0) "已从本地图标库删除 $deletedCount 个图标" else "已移除无效图标记录",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null && !importing) {
            importing = true
            val targetIsAod = isAod
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    FodIconStore.importFromUriToLibrary(ctx, uri, null)
                }
                importing = false
                if (res.ok) {
                    if (targetIsAod) {
                        state.fodIconAodAssetId = res.assetId
                        state.fodIconAodIsAnimated = res.isAnimated
                        state.fodIconAodEnabled = true
                    } else {
                        state.fodIconLockAssetId = res.assetId
                        state.fodIconLockIsAnimated = res.isAnimated
                        state.fodIconLockEnabled = true
                    }
                    internalLibraryRevision++
                    replayToken++
                    onPersistImmediate()
                    Toast.makeText(ctx, res.message, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // 异步加载预览媒体，仅在资产/帧率上限变更时重解（裁切与偏移改为绘制期实时应用）
    var previewMedia by remember { mutableStateOf<PreviewMedia?>(null) }
    LaunchedEffect(assetId, gifMaxFps, isAnimated) {
        val old = previewMedia
        if (assetId.isEmpty()) {
            previewMedia = null
            old?.release()
            return@LaunchedEffect
        }
        val fpsCap = gifMaxFps.toInt().coerceIn(8, 30)
        val loaded = withContext(Dispatchers.IO) {
            loadPreviewMedia(ctx, assetId, fpsCap, isAnimated)
        }
        previewMedia = loaded
        old?.release()
    }
    DisposableEffect(Unit) {
        onDispose {
            previewMedia?.release()
            previewMedia = null
        }
    }

    // GIF 预览帧推进
    var gifFrameIdx by remember { mutableIntStateOf(0) }
    LaunchedEffect(previewMedia, gifPlayMode, gifSpeed, gifMaxFps, replayToken) {
        val media = previewMedia
        if (media !is PreviewMedia.Gif || media.decoded.frames.size <= 1) {
            gifFrameIdx = 0
            return@LaunchedEffect
        }
        gifFrameIdx = 0
        val frames = media.decoded.frames
        val delays = media.decoded.delaysMs
        val fpsCap = gifMaxFps.toInt().coerceIn(8, 30)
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

    val isDarkPreview = isAod || !lockPreviewLightBg
    val previewSubColor = if (isDarkPreview) Color.White.copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.65f)
    val selectedCropIdx = CROP_SHAPE_OPTIONS.indexOfFirst { it.first == cropShape }.coerceAtLeast(0)
    val selectedPlayModeIdx = GIF_PLAY_MODE_OPTIONS.indexOfFirst { it.first == gifPlayMode }.coerceAtLeast(0)

    LazyColumn(
        state = lazyListState,
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .scrollEndHaptic(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部槽位切换
        item(key = "slot_tabs") {
            SegmentedTopTabBar(
                labels = listOf("息屏 (AOD)", "亮屏锁屏"),
                selectedIndex = slotIndex,
                transparentBackground = true,
                onSelected = { slotIndex = it },
            )
        }

        // 实时预览卡片
        item(key = "preview_card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val bgModifier = if (isAod) {
                        Modifier.background(Color.Black)
                    } else if (lockPreviewLightBg) {
                        Modifier.background(
                            Brush.verticalGradient(
                                listOf(Color(0xFFE9EEF5), Color(0xFFD0DCEB))
                            )
                        )
                    } else {
                        Modifier.background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF1B2435), Color(0xFF0E131D))
                            )
                        )
                    }
                    val density = LocalDensity.current
                    val baseSizeDp = 64f
                    val targetDp = (baseSizeDp * scale).coerceIn(28f, 180f)
                    val isCircleCrop = cropShape == HyperOpenConfig.FOD_ICON_CROP_CIRCLE
                    val ringColor = if (isDarkPreview) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.45f)
                    val primaryGuideColor = MiuixTheme.colorScheme.primary
                    val guideBaseColor = if (isDarkPreview) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.22f)

                    val latestIsAod by rememberUpdatedState(isAod)
                    val latestEnabled by rememberUpdatedState(enabled)
                    val latestHasMedia by rememberUpdatedState(previewMedia != null)
                    val latestIsAnimated by rememberUpdatedState(previewMedia?.isAnimated == true)
                    val latestIsCircleCrop by rememberUpdatedState(isCircleCrop)
                    val latestOnPersistImmediate by rememberUpdatedState(onPersistImmediate)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                            .then(bgModifier)
                            .clipToBounds()
                            .pointerInput(Unit) {
                                val touchSlop = viewConfiguration.touchSlop
                                val snapThreshold = 0.025f
                                val basePx = with(density) { baseSizeDp.dp.toPx() }.coerceAtLeast(1f)
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = true)
                                    val canTransform = latestEnabled && latestHasMedia
                                    var activeDragOrPinch = false
                                    var totalMoved = 0f
                                    var rawOffsetX = if (latestIsAod) state.fodIconAodOffsetX else state.fodIconLockOffsetX
                                    var rawOffsetY = if (latestIsAod) state.fodIconAodOffsetY else state.fodIconLockOffsetY
                                    var didMutate = false

                                    do {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) break

                                        if (!canTransform) continue

                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        if (pressed.size >= 2) {
                                            activeDragOrPinch = true
                                        } else {
                                            totalMoved += panChange.getDistance()
                                            if (totalMoved > touchSlop) {
                                                activeDragOrPinch = true
                                            }
                                        }

                                        if (activeDragOrPinch) {
                                            isGestureActive = true
                                            val curScale = if (latestIsAod) state.fodIconAodScale else state.fodIconLockScale
                                            val circleDenomPx = with(density) {
                                                (baseSizeDp * curScale).coerceIn(28f, 180f).dp.toPx()
                                            }.coerceAtLeast(1f)

                                            if (latestIsCircleCrop) {
                                                // 圆形裁切模式下，双指缩放仅作用于圆框内的图片本身，保持圆环尺寸不变
                                                if (abs(zoomChange - 1f) > 0.0005f) {
                                                    val curZoom = if (latestIsAod) state.fodIconAodCropZoom else state.fodIconLockCropZoom
                                                    val newZoom = (curZoom * zoomChange).coerceIn(0.50f, 4.00f)
                                                    val zoomRatio = if (curZoom > 0.001f) newZoom / curZoom else 1f
                                                    rawOffsetX = (rawOffsetX * zoomRatio).coerceIn(-1.0f, 1.0f)
                                                    rawOffsetY = (rawOffsetY * zoomRatio).coerceIn(-1.0f, 1.0f)
                                                    val snappedX = if (abs(rawOffsetX) < snapThreshold) 0f else rawOffsetX
                                                    val snappedY = if (abs(rawOffsetY) < snapThreshold) 0f else rawOffsetY
                                                    if (latestIsAod) {
                                                        state.fodIconAodCropZoom = newZoom
                                                        state.fodIconAodOffsetX = snappedX
                                                        state.fodIconAodOffsetY = snappedY
                                                    } else {
                                                        state.fodIconLockCropZoom = newZoom
                                                        state.fodIconLockOffsetX = snappedX
                                                        state.fodIconLockOffsetY = snappedY
                                                    }
                                                    didMutate = true
                                                }
                                            } else {
                                                // 原图比例下无裁切圆框，双指缩放直接缩放图片显示尺寸
                                                if (abs(zoomChange - 1f) > 0.0005f) {
                                                    val newScale = (curScale * zoomChange).coerceIn(0.50f, 2.50f)
                                                    if (latestIsAod) {
                                                        state.fodIconAodScale = newScale
                                                    } else {
                                                        state.fodIconLockScale = newScale
                                                    }
                                                    didMutate = true
                                                }
                                            }

                                            if (panChange != Offset.Zero) {
                                                val denomPx = if (latestIsCircleCrop) circleDenomPx else basePx
                                                rawOffsetX = (rawOffsetX + panChange.x / denomPx).coerceIn(-1.0f, 1.0f)
                                                rawOffsetY = (rawOffsetY + panChange.y / denomPx).coerceIn(-1.0f, 1.0f)
                                                val snappedX = if (abs(rawOffsetX) < snapThreshold) 0f else rawOffsetX
                                                val snappedY = if (abs(rawOffsetY) < snapThreshold) 0f else rawOffsetY
                                                if (latestIsAod) {
                                                    state.fodIconAodOffsetX = snappedX
                                                    state.fodIconAodOffsetY = snappedY
                                                } else {
                                                    state.fodIconLockOffsetX = snappedX
                                                    state.fodIconLockOffsetY = snappedY
                                                }
                                                didMutate = true
                                            }

                                            event.changes.forEach { change ->
                                                if (change.positionChanged() || pressed.size >= 2) {
                                                    change.consume()
                                                }
                                            }
                                        }
                                    } while (true)

                                    isGestureActive = false
                                    if (didMutate) {
                                        latestOnPersistImmediate()
                                    } else if (!activeDragOrPinch && !down.isConsumed && latestIsAnimated) {
                                        replayToken++
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isGestureActive) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width * 0.5f
                                val cy = size.height * 0.5f
                                val xSnapped = abs(offsetX) < 0.001f
                                val ySnapped = abs(offsetY) < 0.001f
                                drawLine(
                                    color = if (xSnapped) primaryGuideColor.copy(alpha = 0.75f) else guideBaseColor,
                                    start = Offset(cx, 0f),
                                    end = Offset(cx, size.height),
                                    strokeWidth = if (xSnapped) 1.4.dp.toPx() else 0.8.dp.toPx(),
                                )
                                drawLine(
                                    color = if (ySnapped) primaryGuideColor.copy(alpha = 0.75f) else guideBaseColor,
                                    start = Offset(0f, cy),
                                    end = Offset(size.width, cy),
                                    strokeWidth = if (ySnapped) 1.4.dp.toPx() else 0.8.dp.toPx(),
                                )
                            }
                        }

                        if (showReferenceRing) {
                            Canvas(modifier = Modifier.size(baseSizeDp.dp)) {
                                drawCircle(
                                    color = ringColor,
                                    radius = min(size.width, size.height) / 2f,
                                    style = Stroke(
                                        width = 2.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                                    ),
                                )
                            }
                        }

                        val media = previewMedia
                        if (enabled && media != null) {
                            val mediaW = media.intrinsicWidth.coerceAtLeast(1).toFloat()
                            val mediaH = media.intrinsicHeight.coerceAtLeast(1).toFloat()
                            val drawRatio = if (isCircleCrop) {
                                (targetDp / min(mediaW, mediaH)) * cropZoom.coerceIn(0.50f, 4.00f)
                            } else {
                                targetDp / maxOf(mediaW, mediaH)
                            }
                            val imgWdp = mediaW * drawRatio
                            val imgHdp = mediaH * drawRatio
                            val offsetDenomDp = if (isCircleCrop) targetDp else baseSizeDp
                            val imgTransformModifier = Modifier
                                .requiredSize(imgWdp.dp, imgHdp.dp)
                                .graphicsLayer {
                                    translationX = (offsetX * offsetDenomDp).dp.toPx()
                                    translationY = (offsetY * offsetDenomDp).dp.toPx()
                                }
                                .alpha(alpha)

                            val renderInner: @Composable () -> Unit = {
                                when (media) {
                                    is PreviewMedia.Static -> {
                                        if (!media.bitmap.isRecycled) {
                                            Image(
                                                bitmap = media.bitmap.asImageBitmap(),
                                                contentDescription = "自定义指纹图标预览",
                                                contentScale = ContentScale.FillBounds,
                                                modifier = imgTransformModifier,
                                            )
                                        }
                                    }
                                    is PreviewMedia.Gif -> {
                                        val safeIdx = gifFrameIdx.coerceIn(0, media.decoded.frames.lastIndex)
                                        val bmp = media.decoded.frames[safeIdx]
                                        if (!bmp.isRecycled) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "自定义 GIF 指纹图标预览",
                                                contentScale = ContentScale.FillBounds,
                                                modifier = imgTransformModifier,
                                            )
                                        }
                                    }
                                    is PreviewMedia.AnimatedWebp -> {
                                        val density = LocalDensity.current
                                        val imgWpx = with(density) { imgWdp.dp.roundToPx().coerceAtLeast(1) }
                                        val imgHpx = with(density) { imgHdp.dp.roundToPx().coerceAtLeast(1) }
                                        val txPx = with(density) { (offsetX * offsetDenomDp).dp.toPx() }
                                        val tyPx = with(density) { (offsetY * offsetDenomDp).dp.toPx() }
                                        AndroidView(
                                            factory = { context ->
                                                val iv = ImageView(context).apply {
                                                    scaleType = ImageView.ScaleType.FIT_XY
                                                }
                                                FrameLayout(context).apply {
                                                    outlineProvider = object : ViewOutlineProvider() {
                                                        override fun getOutline(view: View, outline: Outline) {
                                                            outline.setOval(0, 0, view.width, view.height)
                                                        }
                                                    }
                                                    addView(
                                                        iv,
                                                        FrameLayout.LayoutParams(
                                                            imgWpx,
                                                            imgHpx,
                                                            Gravity.CENTER,
                                                        ),
                                                    )
                                                }
                                            },
                                            update = { container ->
                                                container.clipChildren = isCircleCrop
                                                container.clipToPadding = isCircleCrop
                                                container.clipToOutline = isCircleCrop
                                                container.invalidateOutline()
                                                val iv = container.getChildAt(0) as ImageView
                                                val lp = (iv.layoutParams as? FrameLayout.LayoutParams)
                                                    ?: FrameLayout.LayoutParams(imgWpx, imgHpx, Gravity.CENTER)
                                                if (lp.width != imgWpx || lp.height != imgHpx || lp.gravity != Gravity.CENTER) {
                                                    lp.width = imgWpx
                                                    lp.height = imgHpx
                                                    lp.gravity = Gravity.CENTER
                                                    iv.layoutParams = lp
                                                }
                                                iv.translationX = txPx
                                                iv.translationY = tyPx
                                                iv.alpha = alpha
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
                                            modifier = if (isCircleCrop) {
                                                Modifier.size(targetDp.dp)
                                            } else {
                                                Modifier.requiredSize(imgWdp.dp, imgHdp.dp)
                                            },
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

                            if (isCircleCrop) {
                                Box(
                                    modifier = Modifier
                                        .size(targetDp.dp)
                                        .clip(CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    renderInner()
                                }
                                if (isGestureActive) {
                                    Canvas(modifier = Modifier.size(targetDp.dp)) {
                                        drawCircle(
                                            color = ringColor.copy(alpha = 0.70f),
                                            radius = min(size.width, size.height) / 2f,
                                            style = Stroke(
                                                width = 1.2.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                                            ),
                                        )
                                    }
                                }
                            } else {
                                renderInner()
                            }
                        } else {
                            // 未启用或无素材时展示原生圆环示意
                            Canvas(modifier = Modifier.size(baseSizeDp.dp)) {
                                drawCircle(
                                    color = if (isDarkPreview) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.75f),
                                    radius = min(size.width, size.height) / 2f,
                                    style = Stroke(width = 2.5.dp.toPx()),
                                )
                                drawCircle(
                                    color = if (isDarkPreview) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.20f),
                                    radius = min(size.width, size.height) * 0.28f,
                                    style = Stroke(width = 1.5.dp.toPx()),
                                )
                            }
                        }

                        // 预览角落提示
                        val cornerPrefix = if (isAod) "纯黑 OLED" else if (lockPreviewLightBg) "浅色壁纸" else "深色壁纸"
                        val cornerHint = if (enabled && media != null) {
                            if (isGestureActive) {
                                val pct = ((if (isCircleCrop) cropZoom else scale) * 100f).roundToInt()
                                if (isCircleCrop) "$cornerPrefix · 图片缩放 $pct%" else "$cornerPrefix · 缩放 $pct%"
                            } else {
                                if (isCircleCrop) "$cornerPrefix · 拖动调构图 / 双指缩放图片" else "$cornerPrefix · 拖动调位 / 双指缩放"
                            }
                        } else {
                            "$cornerPrefix 预览"
                        }
                        Text(
                            text = cornerHint,
                            fontSize = 11.sp,
                            color = previewSubColor,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                        if (!isAod) {
                            PreviewChip(
                                label = if (lockPreviewLightBg) "切深色底" else "切浅色底",
                                darkBg = isDarkPreview,
                                onClick = { lockPreviewLightBg = !lockPreviewLightBg },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }

                    // 预览底部元数据与操作栏
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val meta = when {
                            assetId.isEmpty() || !enabled -> "当前使用系统原生圆环"
                            previewMedia == null -> "正在解码预览…"
                            else -> previewMedia!!.metaText
                        }
                        Text(
                            text = meta,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.weight(1f),
                        )
                        val hasOffset = abs(offsetX) > 0.001f || abs(offsetY) > 0.001f
                        val hasCropZoom = isCircleCrop && abs(cropZoom - 1.0f) > 0.001f
                        if (enabled && assetId.isNotEmpty() && (hasOffset || hasCropZoom)) {
                            PreviewActionPill(
                                label = if (hasCropZoom) "复位" else "居中",
                                onClick = {
                                    if (isAod) {
                                        state.fodIconAodOffsetX = 0f
                                        state.fodIconAodOffsetY = 0f
                                        if (isCircleCrop) state.fodIconAodCropZoom = 1.0f
                                    } else {
                                        state.fodIconLockOffsetX = 0f
                                        state.fodIconLockOffsetY = 0f
                                        if (isCircleCrop) state.fodIconLockCropZoom = 1.0f
                                    }
                                    onPersistImmediate()
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        if (previewMedia?.isAnimated == true) {
                            PreviewActionPill(
                                label = "重播",
                                onClick = { replayToken++ },
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        PreviewActionPill(
                            label = if (showReferenceRing) "隐藏参考环" else "显示参考环",
                            onClick = { showReferenceRing = !showReferenceRing },
                        )
                    }
                }
            }
        }

        // 方案 A：预览卡下方横向快切画廊条
        item(key = "local_gallery_card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "本地图标",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = " (${localAssets.size})",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.weight(1f))
                        if (localAssets.isNotEmpty()) {
                            Text(
                                text = "管理 >",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showManageSheet = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "__import__") {
                            LocalGalleryImportTile(
                                importing = importing,
                                onClick = { if (!importing) imagePicker.launch("image/*") },
                            )
                        }
                        item(key = "__native_ring__") {
                            LocalGalleryNativeRingTile(
                                selected = !enabled || assetId.isEmpty(),
                                onClick = {
                                    if (isAod) {
                                        state.fodIconAodEnabled = false
                                        state.fodIconAodAssetId = ""
                                        state.fodIconAodIsAnimated = false
                                    } else {
                                        state.fodIconLockEnabled = false
                                        state.fodIconLockAssetId = ""
                                        state.fodIconLockIsAnimated = false
                                    }
                                    onPersistImmediate()
                                },
                            )
                        }
                        items(items = localAssets, key = { it.assetId }) { item ->
                            val cachedBmp = thumbCache[item.assetId]
                            LaunchedEffect(item.assetId) {
                                if (thumbCache[item.assetId]?.isRecycled != false) {
                                    val decoded = withContext(Dispatchers.IO) {
                                        decodeLocalThumbnail(ctx, item.assetId)
                                    }
                                    if (decoded != null) {
                                        val prev = thumbCache.put(item.assetId, decoded)
                                        if (prev != null && prev !== decoded && !prev.isRecycled) {
                                            prev.recycle()
                                        }
                                    }
                                }
                            }
                            val inAod = state.fodIconAodEnabled && state.fodIconAodAssetId == item.assetId
                            val inLock = state.fodIconLockEnabled && state.fodIconLockAssetId == item.assetId
                            val slotBadge = when {
                                inAod && inLock -> "双"
                                inAod -> "息"
                                inLock -> "亮"
                                else -> null
                            }
                            LocalGalleryAssetTile(
                                asset = item,
                                thumbnail = cachedBmp,
                                selected = enabled && assetId == item.assetId,
                                slotBadge = slotBadge,
                                modifier = Modifier.combinedClickable(
                                    onClick = { applyLocalAsset(item, toAod = isAod, toLock = !isAod) },
                                    onLongClick = { actionTargetAsset = item },
                                ),
                            )
                        }
                    }

                    Text(
                        text = if (localAssets.isEmpty()) {
                            "导入相册图片或从市场下载的图标会自动保存在这里，方便随时切换"
                        } else {
                            "点选立即切换当前槽位，长按可管理、分享或删除"
                        },
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                    if (enabled && assetId.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                text = if (isAod) "同步到亮屏锁屏" else "同步到息屏 (AOD)",
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                onClick = {
                                    val fromAod = isAod
                                    val srcAsset = assetId
                                    val dstSlot = if (fromAod) FodIconStore.SLOT_LOCK else FodIconStore.SLOT_AOD
                                    scope.launch {
                                        val copiedId = withContext(Dispatchers.IO) {
                                            FodIconStore.copySlotAsset(ctx, srcAsset, dstSlot)
                                        }
                                        if (copiedId != null) {
                                            state.copyFodIconSlotParams(fromAod, copiedId)
                                            onPersistImmediate()
                                            Toast.makeText(
                                                ctx,
                                                if (fromAod) "已同步至亮屏锁屏" else "已同步至息屏 (AOD)",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else {
                                            Toast.makeText(ctx, "同步失败，素材文件不存在", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            )
                            if (onShareAssetToMarket != null) {
                                TextButton(
                                    text = "分享到市场",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val currentLabel = localAssets.firstOrNull { it.assetId == assetId }?.label.orEmpty()
                                        onShareAssetToMarket(assetId, currentLabel, isAod)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 外观调节卡片
        item(key = "appearance_title") { SmallTitle("外观调节") }
        item(key = "appearance_card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth(),
            ) {
                SliderPreference(
                    title = "尺寸缩放",
                    summary = "相对于原生传感器圆环的显示比例",
                    valueText = "${(scale * 100f).roundToInt()} %",
                    value = scale * 100f,
                    valueRange = 50f..250f,
                    showKeyPoints = true,
                    keyPoints = listOf(100f),
                    hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                    onValueChange = { v ->
                        val ratio = (v / 100f).coerceIn(0.50f, 2.50f)
                        if (isAod) state.fodIconAodScale = ratio else state.fodIconLockScale = ratio
                        onPersistDebounced()
                    },
                )
                val alphaPct = (alpha * 100f).roundToInt()
                SliderPreference(
                    title = if (isAod) "息屏透明度" else "图标透明度",
                    valueText = "$alphaPct %",
                    value = alpha * 100f,
                    valueRange = 10f..100f,
                    onValueChange = { v ->
                        val a = (v / 100f).coerceIn(0.10f, 1.00f)
                        if (isAod) state.fodIconAodAlpha = a else state.fodIconLockAlpha = a
                        onPersistDebounced()
                    },
                )
                OverlaySpinnerPreference(
                    title = "形状裁切",
                    summary = CROP_SHAPE_OPTIONS[selectedCropIdx].second.summary,
                    items = CROP_SHAPE_ITEMS,
                    selectedIndex = selectedCropIdx,
                    onSelectedIndexChange = { idx ->
                        val crop = CROP_SHAPE_OPTIONS[idx].first
                        if (isAod) state.fodIconAodCropShape = crop else state.fodIconLockCropShape = crop
                        onPersistImmediate()
                    },
                )
            }
        }

        // 动图播放设置卡片
        item(key = "anim_title") { SmallTitle("动图播放设置") }
        item(key = "anim_card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth(),
            ) {
                OverlaySpinnerPreference(
                    title = "播放模式",
                    summary = if (isAod && gifPlayMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP) {
                        "略微增加耗电量"
                    } else {
                        GIF_PLAY_MODE_OPTIONS[selectedPlayModeIdx].second.summary
                    },
                    items = GIF_PLAY_MODE_ITEMS,
                    selectedIndex = selectedPlayModeIdx,
                    onSelectedIndexChange = { idx ->
                        val mode = GIF_PLAY_MODE_OPTIONS[idx].first
                        if (isAod) state.fodIconAodGifPlayMode = mode else state.fodIconLockGifPlayMode = mode
                        replayToken++
                        onPersistImmediate()
                    },
                )
                SliderPreference(
                    title = "播放倍速",
                    summary = "缩放 GIF 帧间隔，点击预览区可随时重播体验节奏",
                    valueText = String.format(Locale.US, "%.2f x", gifSpeed),
                    value = gifSpeed,
                    valueRange = 0.50f..2.00f,
                    showKeyPoints = true,
                    keyPoints = listOf(1.00f),
                    onValueChange = { v ->
                        val sp = v.coerceIn(0.50f, 2.00f)
                        if (isAod) state.fodIconAodGifSpeed = sp else state.fodIconLockGifSpeed = sp
                        onPersistDebounced()
                    },
                )
                SliderPreference(
                    title = "最大帧率上限",
                    summary = "限制 GIF 解码与播放帧率；较低帧率更省电且显著减少 SystemUI 内存占用",
                    valueText = "${gifMaxFps.toInt()} fps",
                    value = gifMaxFps,
                    valueRange = 8f..30f,
                    onValueChange = { v ->
                        val fps = v.roundToInt().coerceIn(8, 30).toFloat()
                        if (isAod) state.fodIconAodGifMaxFps = fps else state.fodIconLockGifMaxFps = fps
                        onPersistDebounced()
                    },
                )
            }
        }

        // 说明与重置卡片
        item(key = "hint_card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth(),
            ) {
                Text(
                    text = "· 修改保存后即时热生效，无需重启系统界面。\n" +
                        "· 息屏静止约 5 秒隐藏指纹图标时会自动停止动图并立即释放唤醒锁；按压识别、熄屏或移除窗口同理。\n" +
                        "· 第三方应用指纹验证与指纹录入界面保持系统原生圆环，且本机图片不会随配置档案导入/导出。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                TextButton(
                    text = "重置当前槽位为默认值",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        val targetIsAod = isAod
                        state.resetFodIconSlot(targetIsAod)
                        onPersistImmediate()
                        Toast.makeText(
                            ctx,
                            if (targetIsAod) "已重置息屏 (AOD) 槽位（素材保留在本地图标库）" else "已重置亮屏锁屏槽位（素材保留在本地图标库）",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    actionTargetAsset?.let { target ->
        LocalAssetActionDialog(
            asset = target,
            thumbnail = thumbCache[target.assetId],
            inAod = state.fodIconAodEnabled && state.fodIconAodAssetId == target.assetId,
            inLock = state.fodIconLockEnabled && state.fodIconLockAssetId == target.assetId,
            onDismiss = { actionTargetAsset = null },
            onApplyAod = {
                applyLocalAsset(target, toAod = true, toLock = false)
                actionTargetAsset = null
                Toast.makeText(ctx, "已设为息屏 (AOD) 图标", Toast.LENGTH_SHORT).show()
            },
            onApplyLock = {
                applyLocalAsset(target, toAod = false, toLock = true)
                actionTargetAsset = null
                Toast.makeText(ctx, "已设为亮屏锁屏图标", Toast.LENGTH_SHORT).show()
            },
            onApplyBoth = {
                applyLocalAsset(target, toAod = true, toLock = true)
                actionTargetAsset = null
                Toast.makeText(ctx, "已同时应用到息屏与亮屏锁屏", Toast.LENGTH_SHORT).show()
            },
            onShare = onShareAssetToMarket?.let { cb ->
                {
                    val slotHint = when {
                        state.fodIconAodAssetId == target.assetId -> true
                        state.fodIconLockAssetId == target.assetId -> false
                        else -> null
                    }
                    actionTargetAsset = null
                    cb(target.assetId, target.label, slotHint)
                }
            },
            onDelete = {
                actionTargetAsset = null
                deleteLocalAssets(setOf(target.assetId))
            },
        )
    }

    if (showManageSheet) {
        LocalIconManageSheet(
            show = showManageSheet,
            assets = localAssets,
            thumbCache = thumbCache,
            aodAssetId = if (state.fodIconAodEnabled) state.fodIconAodAssetId else "",
            lockAssetId = if (state.fodIconLockEnabled) state.fodIconLockAssetId else "",
            currentIsAod = isAod,
            importing = importing,
            onDismiss = { showManageSheet = false },
            onImportClick = { if (!importing) imagePicker.launch("image/*") },
            onEnsureThumb = { id ->
                if (thumbCache[id]?.isRecycled != false) {
                    val decoded = withContext(Dispatchers.IO) { decodeLocalThumbnail(ctx, id) }
                    if (decoded != null) {
                        val prev = thumbCache.put(id, decoded)
                        if (prev != null && prev !== decoded && !prev.isRecycled) prev.recycle()
                    }
                }
            },
            onSelectAsset = { asset ->
                applyLocalAsset(asset, toAod = isAod, toLock = !isAod)
                showManageSheet = false
            },
            onLongPressAsset = { asset -> actionTargetAsset = asset },
            onBatchDelete = { ids -> deleteLocalAssets(ids) },
        )
    }
}

@Composable
private fun LocalGalleryImportTile(
    importing: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = MiuixTheme.colorScheme.outline.copy(alpha = 0.7f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    style = Stroke(
                        width = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                    ),
                )
            }
            Icon(
                imageVector = MiuixIcons.Add,
                contentDescription = "导入",
                tint = MiuixTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = if (importing) "导入中" else "导入",
            fontSize = 10.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(64.dp),
        )
    }
}

@Composable
private fun LocalGalleryNativeRingTile(
    selected: Boolean,
    onClick: () -> Unit,
) {
    val primary = MiuixTheme.colorScheme.primary
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(
                    width = if (selected) 2.dp else 0.6.dp,
                    color = if (selected) primary else Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(14.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(34.dp)) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.90f),
                    radius = min(size.width, size.height) / 2f,
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.30f),
                    radius = min(size.width, size.height) * 0.28f,
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }
        }
        Text(
            text = "原生圆环",
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(64.dp),
        )
    }
}

@Composable
private fun LocalGalleryAssetTile(
    asset: FodIconStore.LocalAsset,
    thumbnail: Bitmap?,
    selected: Boolean,
    slotBadge: String?,
    modifier: Modifier = Modifier,
) {
    val primary = MiuixTheme.colorScheme.primary
    val title = asset.label.ifBlank { if (asset.isAnimated) "动图" else "静态图" }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .then(modifier),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(
                    width = if (selected) 2.dp else 0.6.dp,
                    color = if (selected) primary else Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(14.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(36.dp)) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.22f),
                    radius = min(size.width, size.height) / 2f,
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
                    ),
                )
            }
            if (thumbnail != null && !thumbnail.isRecycled) {
                Image(
                    bitmap = thumbnail.asImageBitmap(),
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(48.dp),
                )
            }
            if (slotBadge != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(primary.copy(alpha = 0.90f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = slotBadge,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
            if (asset.isAnimated) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCCFAAD14))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = "动",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                    )
                }
            }
        }
        Text(
            text = title,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(64.dp),
        )
    }
}

@Composable
private fun LocalAssetActionDialog(
    asset: FodIconStore.LocalAsset,
    thumbnail: Bitmap?,
    inAod: Boolean,
    inLock: Boolean,
    onDismiss: () -> Unit,
    onApplyAod: () -> Unit,
    onApplyLock: () -> Unit,
    onApplyBoth: () -> Unit,
    onShare: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val displayTitle = asset.label.ifBlank { if (asset.isAnimated) "本地动图" else "本地静态图" }
    val usageText = when {
        inAod && inLock -> "当前用于息屏与亮屏"
        inAod -> "当前用于息屏 (AOD)"
        inLock -> "当前用于亮屏锁屏"
        else -> "暂未应用到槽位"
    }
    val typeText = if (asset.isAnimated) "动图" else "静态图"
    val sizeText = formatMarketSize(asset.sizeBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

    WindowDialog(
        show = true,
        title = displayTitle,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbnail != null && !thumbnail.isRecycled) {
                        Image(
                            bitmap = thumbnail.asImageBitmap(),
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(56.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "$typeText · $sizeText",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = usageText,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    text = "设为息屏",
                    onClick = onApplyAod,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "设为亮屏",
                    onClick = onApplyLock,
                    modifier = Modifier.weight(1f),
                )
            }
            TextButton(
                text = "同时应用到双槽位",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = onApplyBoth,
                modifier = Modifier.fillMaxWidth(),
            )
            if (onShare != null) {
                TextButton(
                    text = "分享到图标市场",
                    onClick = onShare,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    text = "从本地库删除",
                    colors = ButtonDefaults.textButtonColors(
                        color = MARKET_COLOR_RED_BG,
                        textColor = MARKET_COLOR_RED,
                    ),
                    onClick = onDelete,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalIconManageSheet(
    show: Boolean,
    assets: List<FodIconStore.LocalAsset>,
    thumbCache: Map<String, Bitmap>,
    aodAssetId: String,
    lockAssetId: String,
    currentIsAod: Boolean,
    importing: Boolean,
    onDismiss: () -> Unit,
    onImportClick: () -> Unit,
    onEnsureThumb: suspend (String) -> Unit,
    onSelectAsset: (FodIconStore.LocalAsset) -> Unit,
    onLongPressAsset: (FodIconStore.LocalAsset) -> Unit,
    onBatchDelete: (Set<String>) -> Unit,
) {
    var filterMode by remember(show) { mutableIntStateOf(0) } // 0=全部 1=静态 2=动图
    var batchMode by remember(show) { mutableStateOf(false) }
    var selectedIds by remember(show) { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirmBatchDelete by remember(show) { mutableStateOf(false) }

    val filtered = remember(assets, filterMode) {
        when (filterMode) {
            1 -> assets.filter { !it.isAnimated }
            2 -> assets.filter { it.isAnimated }
            else -> assets
        }
    }
    val rows = remember(filtered) { filtered.chunked(3) }
    val activeSlotId = if (currentIsAod) aodAssetId else lockAssetId

    WindowBottomSheet(
        show = show,
        title = "管理本地图标 (${assets.size})",
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MarketFilterChip("全部", filterMode == 0, { filterMode = 0 })
                MarketFilterChip("静态图", filterMode == 1, { filterMode = 1 })
                MarketFilterChip("动图", filterMode == 2, { filterMode = 2 })
                MarketFilterChip(
                    label = if (importing) "导入中…" else "+ 导入",
                    selected = false,
                    onClick = onImportClick,
                )
                MarketFilterChip(
                    label = if (batchMode) "完成" else "批量删除",
                    selected = batchMode,
                    onClick = {
                        batchMode = !batchMode
                        selectedIds = emptySet()
                    },
                )
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "当前分类下暂无图标",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowItems.forEach { item ->
                                LaunchedEffect(item.assetId) { onEnsureThumb(item.assetId) }
                                val inAod = aodAssetId == item.assetId
                                val inLock = lockAssetId == item.assetId
                                val slotBadge = when {
                                    inAod && inLock -> "双"
                                    inAod -> "息"
                                    inLock -> "亮"
                                    else -> null
                                }
                                val checked = item.assetId in selectedIds
                                val primary = MiuixTheme.colorScheme.primary
                                val isActive = activeSlotId == item.assetId
                                val title = item.label.ifBlank { if (item.isAnimated) "动图" else "静态图" }
                                val thumb = thumbCache[item.assetId]
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (batchMode) {
                                                    selectedIds = if (checked) {
                                                        selectedIds - item.assetId
                                                    } else {
                                                        selectedIds + item.assetId
                                                    }
                                                } else {
                                                    onSelectAsset(item)
                                                }
                                            },
                                            onLongClick = {
                                                if (!batchMode) onLongPressAsset(item)
                                            },
                                        ),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(88.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color.Black)
                                            .border(
                                                width = if ((batchMode && checked) || (!batchMode && isActive)) 2.dp else 0.6.dp,
                                                color = when {
                                                    batchMode && checked -> MARKET_COLOR_RED
                                                    !batchMode && isActive -> primary
                                                    else -> Color.White.copy(alpha = 0.16f)
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (thumb != null && !thumb.isRecycled) {
                                            Image(
                                                bitmap = thumb.asImageBitmap(),
                                                contentDescription = title,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.size(58.dp),
                                            )
                                        }
                                        if (slotBadge != null && !batchMode) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(primary.copy(alpha = 0.90f))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            ) {
                                                Text(slotBadge, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                            }
                                        }
                                        if (batchMode) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                                    .size(20.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (checked) MARKET_COLOR_RED else Color.Black.copy(alpha = 0.55f))
                                                    .border(1.2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(10.dp)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (checked) {
                                                    Icon(
                                                        imageVector = MiuixIcons.Ok,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                }
                                            }
                                        }
                                        if (item.isAnimated) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(6.dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(Color(0xCCFAAD14))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            ) {
                                                Text("动", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                                            }
                                        }
                                    }
                                    Text(
                                        text = title,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (!batchMode && isActive) primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (batchMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        text = "全选",
                        onClick = { selectedIds = filtered.map { it.assetId }.toSet() },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "取消",
                        onClick = {
                            batchMode = false
                            selectedIds = emptySet()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "删除所选 (${selectedIds.size})",
                        enabled = selectedIds.isNotEmpty(),
                        colors = ButtonDefaults.textButtonColors(
                            color = MARKET_COLOR_RED_BG,
                            textColor = MARKET_COLOR_RED,
                        ),
                        onClick = { showConfirmBatchDelete = true },
                        modifier = Modifier.weight(1.4f),
                    )
                }
            } else {
                Spacer(Modifier.height(4.dp))
            }
        }
    }

    if (showConfirmBatchDelete) {
        WindowDialog(
            show = true,
            title = "确认删除所选图标？",
            onDismissRequest = { showConfirmBatchDelete = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "将从本地图标库永久删除 ${selectedIds.size} 个图标，正在使用它们的槽位会自动恢复原生圆环。",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { showConfirmBatchDelete = false },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "确认删除",
                        colors = ButtonDefaults.textButtonColors(
                            color = MARKET_COLOR_RED_BG,
                            textColor = MARKET_COLOR_RED,
                        ),
                        onClick = {
                            val toDelete = selectedIds.toSet()
                            showConfirmBatchDelete = false
                            batchMode = false
                            selectedIds = emptySet()
                            onBatchDelete(toDelete)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** 缩略图解码（≤160px 首帧），避免画廊条多图/GIF 解码卡顿。 */
private fun decodeLocalThumbnail(ctx: android.content.Context, assetId: String): Bitmap? {
    val bytes = FodIconStore.readAssetBytesLocal(ctx, assetId) ?: return null
    if (bytes.isEmpty()) return null
    return try {
        if (GifFrameDecoder.isGif(bytes)) {
            val decoded = GifFrameDecoder.decodeBitmaps(bytes, 160, 1, 8, false)
            val first = decoded?.frames?.firstOrNull()
            if (first != null && !first.isRecycled) {
                return first
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val maxEdge = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxEdge / sample > 200) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    } catch (_: Throwable) {
        null
    }
}

@Composable
private fun PreviewChip(
    label: String,
    darkBg: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (darkBg) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    val fg = if (darkBg) Color.White.copy(alpha = 0.90f) else Color.Black.copy(alpha = 0.85f)
    Text(
        text = label,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = fg,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun PreviewActionPill(
    label: String,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = MiuixTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .border(
                width = 0.8.dp,
                color = MiuixTheme.colorScheme.primary.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

private fun loadPreviewMedia(
    ctx: android.content.Context,
    assetId: String,
    maxFps: Int,
    isAnimatedHint: Boolean,
): PreviewMedia? {
    val bytes = FodIconStore.readAssetBytesLocal(ctx, assetId) ?: return null
    if (bytes.isEmpty()) return null
    return try {
        if (GifFrameDecoder.isGif(bytes)) {
            val decoded = GifFrameDecoder.decodeBitmaps(
                bytes,
                FodIconStore.MAX_ANIMATED_DIM,
                FodIconStore.MAX_GIF_FRAMES,
                maxFps,
                false,
            )
            if (decoded != null && decoded.frames.isNotEmpty()) {
                val durText = String.format(Locale.US, "%.1fs", decoded.totalDurationMs / 1000f)
                return PreviewMedia.Gif(
                    decoded,
                    "GIF · ${decoded.frames.size} 帧 · $durText · ${decoded.width}×${decoded.height}",
                )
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
                val w = drawable.intrinsicWidth.coerceAtLeast(1)
                val h = drawable.intrinsicHeight.coerceAtLeast(1)
                return PreviewMedia.AnimatedWebp(
                    drawable,
                    w,
                    h,
                    "动态 WebP · ${w}×${h}",
                )
            }
        }
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        PreviewMedia.Static(raw, "静态图 · ${raw.width}×${raw.height}")
    } catch (_: Throwable) {
        null
    }
}
