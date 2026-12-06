package io.github.qmryqmm.hyperopen.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.HsvHueSlider
import top.yukonga.miuix.kmp.basic.HsvSaturationSlider
import top.yukonga.miuix.kmp.basic.HsvValueSlider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 通用返回导航图标组件。
 * 遵循 MIUIX 设计规范，自动适配 RTL 镜像翻转与当前主题配色。
 */
@Composable
fun BackNavigationIcon(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    IconButton(
        modifier = modifier,
        onClick = onClick,
    ) {
        Icon(
            modifier = Modifier.graphicsLayer {
                if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
            },
            imageVector = MiuixIcons.Back,
            contentDescription = "返回",
            tint = MiuixTheme.colorScheme.onBackground,
        )
    }
}

/**
 * 折叠分区标题栏，包含标题文字和"展开/收起"指示器。
 * @param summary 收起时也能看到的关键参数摘要，让长设置页在不展开的情况下可被扫读
 */
@Composable
fun CollapsibleSectionTitle(
    title: String,
    expanded: Boolean,
    summary: String? = null,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            SmallTitle(title)
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 24.dp, end = 12.dp, bottom = 4.dp),
                )
            }
        }
        val chevronRotation by animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            label = "collapsible_chevron_rotation",
        )
        Icon(
            imageVector = MiuixIcons.ExpandMore,
            contentDescription = if (expanded) "收起" else "展开",
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier
                .padding(end = 20.dp)
                .size(20.dp)
                .graphicsLayer { rotationZ = chevronRotation },
        )
    }
}

/**
 * Bitmap 转换为 Compose ImageBitmap 扩展方法。
 */
fun Bitmap.toComposeImageBitmap(): ImageBitmap = this.asImageBitmap()

/** PullToRefresh 共用中文提示文案（下拉 / 释放 / 刷新中 / 完成）。 */
val APP_PULL_TO_REFRESH_TEXTS: List<String> = listOf(
    "下拉刷新",
    "松开立即刷新",
    "正在刷新…",
    "刷新完成",
)

/**
 * Miuix 风格的加载提示行，结合原生 [InfiniteProgressIndicator] 与居中提示文案。
 */
@Composable
fun MiuixLoadingRow(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        InfiniteProgressIndicator(size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/**
 * 基于 Miuix [HsvHueSlider] / [HsvSaturationSlider] / [HsvValueSlider] 的颜色选择器，
 * 输出不透明 ARGB Int（alpha 固定为 0xFF）。在本地保留 HSV 状态以免饱和度/明度归零时丢失色相。
 */
@Composable
fun MiuixRgbColorPicker(
    color: Int,
    onColorChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val initialHsv = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(color or (0xFF shl 24), it) }
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }

    LaunchedEffect(color and 0xFFFFFF) {
        val currentRgb = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value)) and 0xFFFFFF
        if (currentRgb != (color and 0xFFFFFF)) {
            val nextHsv = FloatArray(3)
            android.graphics.Color.colorToHSV(color or (0xFF shl 24), nextHsv)
            hue = nextHsv[0]
            saturation = nextHsv[1]
            value = nextHsv[2]
        }
    }

    val emitColor = { h: Float, s: Float, v: Float ->
        onColorChange(android.graphics.Color.HSVToColor(0xFF, floatArrayOf(h, s, v)))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val previewColor = Color(android.graphics.Color.HSVToColor(0xFF, floatArrayOf(hue, saturation, value)))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(previewColor)
                    .border(1.dp, MiuixTheme.colorScheme.outline, RoundedCornerShape(6.dp)),
            )
            Text(
                text = "RGB ${(color shr 16) and 0xFF}, ${(color shr 8) and 0xFF}, ${color and 0xFF}",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        HsvHueSlider(
            currentHue = hue,
            onHueChanged = { frac ->
                val nh = (frac * 360f).coerceIn(0f, 360f)
                hue = nh
                emitColor(nh, saturation, value)
            },
        )
        HsvSaturationSlider(
            currentHue = hue,
            currentSaturation = saturation,
            onSaturationChanged = { ns ->
                val clamped = ns.coerceIn(0f, 1f)
                saturation = clamped
                emitColor(hue, clamped, value)
            },
        )
        HsvValueSlider(
            currentHue = hue,
            currentSaturation = saturation,
            currentValue = value,
            onValueChanged = { nv ->
                val clamped = nv.coerceIn(0f, 1f)
                value = clamped
                emitColor(hue, saturation, clamped)
            },
        )
    }
}
