package io.github.qmryqmm.hyperopen.ui.pages

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.widget.ImageView
import android.widget.Toast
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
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
import top.yukonga.miuix.kmp.icon.extended.Photos
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale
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
        text = "每次亮出播放 1 轮后定格（推荐）",
        summary = "播完停在最后一帧并立即释放息屏唤醒锁，兼顾观感与续航",
    ),
    HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP to DropdownItem(
        text = "可见期间循环播放",
        summary = "图标亮出期间持续循环播放（隐藏即释放锁），息屏模式下会明显增加耗电",
    ),
)
private val GIF_PLAY_MODE_ITEMS: List<DropdownItem> = GIF_PLAY_MODE_OPTIONS.map { it.second }

/** 预览解码产物，统一管理资源释放。 */
private sealed class PreviewMedia {
    abstract val metaText: String
    abstract val isAnimated: Boolean

    data class Static(
        val bitmap: Bitmap,
        override val metaText: String,
    ) : PreviewMedia() {
        override val isAnimated: Boolean = false
    }

    data class Gif(
        val decoded: GifFrameDecoder.DecodedGif,
        override val metaText: String,
    ) : PreviewMedia() {
        override val isAnimated: Boolean = decoded.frames.size > 1
    }

    data class AnimatedWebp(
        val drawable: AnimatedImageDrawable,
        val width: Int,
        val height: Int,
        override val metaText: String,
    ) : PreviewMedia() {
        override val isAnimated: Boolean = true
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
@Composable
internal fun FodIconSettingsPage(
    contentPadding: PaddingValues,
    lazyListState: LazyListState,
    state: HyperOpenConfigState,
    onPersistImmediate: () -> Unit,
    onPersistDebounced: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var slotIndex by remember { mutableIntStateOf(0) } // 0 = AOD, 1 = Lock
    val isAod = slotIndex == 0
    val slotKey = if (isAod) FodIconStore.SLOT_AOD else FodIconStore.SLOT_LOCK

    val enabled = if (isAod) state.fodIconAodEnabled else state.fodIconLockEnabled
    val assetId = if (isAod) state.fodIconAodAssetId else state.fodIconLockAssetId
    val isAnimated = if (isAod) state.fodIconAodIsAnimated else state.fodIconLockIsAnimated
    val scale = if (isAod) state.fodIconAodScale else state.fodIconLockScale
    val alpha = if (isAod) state.fodIconAodAlpha else state.fodIconLockAlpha
    val cropShape = if (isAod) state.fodIconAodCropShape else state.fodIconLockCropShape
    val gifPlayMode = if (isAod) state.fodIconAodGifPlayMode else state.fodIconLockGifPlayMode
    val gifSpeed = if (isAod) state.fodIconAodGifSpeed else state.fodIconLockGifSpeed
    val gifMaxFps = if (isAod) state.fodIconAodGifMaxFps else state.fodIconLockGifMaxFps

    var showReferenceRing by remember { mutableStateOf(true) }
    var lockPreviewLightBg by remember { mutableStateOf(false) }
    var replayToken by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null && !importing) {
            importing = true
            val targetSlot = slotKey
            val targetIsAod = isAod
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    FodIconStore.importFromUri(ctx, targetSlot, uri)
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
                    replayToken++
                    onPersistImmediate()
                    Toast.makeText(ctx, res.message, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // 异步加载预览媒体，仅在资产/裁切/帧率上限变更时重解
    var previewMedia by remember { mutableStateOf<PreviewMedia?>(null) }
    LaunchedEffect(assetId, cropShape, gifMaxFps, isAnimated) {
        val old = previewMedia
        if (assetId.isEmpty()) {
            previewMedia = null
            old?.release()
            return@LaunchedEffect
        }
        val circleCrop = cropShape == HyperOpenConfig.FOD_ICON_CROP_CIRCLE
        val fpsCap = gifMaxFps.toInt().coerceIn(8, 30)
        val loaded = withContext(Dispatchers.IO) {
            loadPreviewMedia(ctx, assetId, circleCrop, fpsCap, isAnimated)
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
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                            .then(bgModifier)
                            .clickable {
                                if (previewMedia?.isAnimated == true) {
                                    replayToken++
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val baseSizeDp = 64f
                        val targetDp = (baseSizeDp * scale).coerceIn(28f, 180f)
                        val ringColor = if (isDarkPreview) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.45f)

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
                            when (media) {
                                is PreviewMedia.Static -> {
                                    Image(
                                        bitmap = media.bitmap.asImageBitmap(),
                                        contentDescription = "自定义指纹图标预览",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .size(targetDp.dp)
                                            .alpha(alpha),
                                    )
                                }
                                is PreviewMedia.Gif -> {
                                    val safeIdx = gifFrameIdx.coerceIn(0, media.decoded.frames.lastIndex)
                                    val bmp = media.decoded.frames[safeIdx]
                                    if (!bmp.isRecycled) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "自定义 GIF 指纹图标预览",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .size(targetDp.dp)
                                                .alpha(alpha),
                                        )
                                    }
                                }
                                is PreviewMedia.AnimatedWebp -> {
                                    val circleClipModifier = if (cropShape == HyperOpenConfig.FOD_ICON_CROP_CIRCLE) {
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
                                            .then(circleClipModifier)
                                            .alpha(alpha),
                                    )
                                    // 响应重播按钮
                                    LaunchedEffect(replayToken, media) {
                                        runCatching {
                                            media.drawable.stop()
                                            media.drawable.start()
                                        }
                                    }
                                }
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
                        Text(
                            text = if (isAod) "纯黑 OLED 预览" else if (lockPreviewLightBg) "浅色壁纸预览" else "深色壁纸预览",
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
                            assetId.isEmpty() -> "未选择素材，将使用系统原生圆环"
                            previewMedia == null -> "正在解码预览…"
                            !enabled -> "${previewMedia!!.metaText}（当前已停用）"
                            else -> previewMedia!!.metaText
                        }
                        Text(
                            text = meta,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.weight(1f),
                        )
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

        // 开关与素材卡片
        item(key = "asset_title") { SmallTitle(if (isAod) "息屏 (AOD) 开关与素材" else "亮屏锁屏开关与素材") }
        item(key = "asset_card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth(),
            ) {
                SwitchPreference(
                    title = if (isAod) "启用息屏自定义指纹图标" else "启用亮屏锁屏自定义指纹图标",
                    summary = if (assetId.isEmpty()) {
                        "请先选择图片或 GIF，关闭时保持系统原生圆环"
                    } else if (enabled) {
                        "已生效，SystemUI 实时热加载"
                    } else {
                        "已暂停使用自定义图标，保留已选素材"
                    },
                    checked = enabled,
                    onCheckedChange = { checked ->
                        if (isAod) state.fodIconAodEnabled = checked else state.fodIconLockEnabled = checked
                        onPersistImmediate()
                    },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                ArrowPreference(
                    title = if (importing) "正在导入并处理…" else "选择图片或 GIF",
                    summary = "支持 PNG / JPG / WebP / GIF / 动态 WebP（静态自动缩放 ≤512px，动图 ≤8 MB）",
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Photos,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    },
                    onClick = {
                        if (!importing) {
                            imagePicker.launch("image/*")
                        }
                    },
                )
                if (assetId.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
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
                        TextButton(
                            text = "清除图标",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val oldId = assetId
                                val targetSlot = slotKey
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
                                scope.launch(Dispatchers.IO) {
                                    FodIconStore.deleteAsset(ctx, oldId)
                                    FodIconStore.deleteSlotAssets(ctx, targetSlot)
                                }
                                Toast.makeText(ctx, "已清除当前槽位图标", Toast.LENGTH_SHORT).show()
                            },
                        )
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
                    title = if (isAod) "息屏亮度 / 透明度" else "图标亮度 / 透明度",
                    summary = if (isAod && alpha > 0.85f) {
                        "提示：息屏亮度偏高可能增加 OLED 烧屏风险，建议保持在 80% 左右"
                    } else if (isAod) {
                        "适当降低亮度更耐看，也有助于降低 OLED 烧屏风险"
                    } else {
                        "调节亮屏锁屏下自定义指纹图标的不透明度"
                    },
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
                        "高耗电提示：息屏期间持续持有唤醒锁循环播放（静止 5 秒自动隐藏即释放）"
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
                        val targetSlot = slotKey
                        state.resetFodIconSlot(targetIsAod)
                        onPersistImmediate()
                        scope.launch(Dispatchers.IO) {
                            FodIconStore.deleteSlotAssets(ctx, targetSlot)
                        }
                        Toast.makeText(
                            ctx,
                            if (targetIsAod) "已重置息屏 (AOD) 槽位" else "已重置亮屏锁屏槽位",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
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
    circleCrop: Boolean,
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
                circleCrop,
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
        PreviewMedia.Static(out, "静态图 · ${out.width}×${out.height}")
    } catch (_: Throwable) {
        null
    }
}
