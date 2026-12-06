package io.github.qmryqmm.hyperopen.ui.pages

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.layout.LayoutCapacity
import io.github.qmryqmm.hyperopen.ui.components.CollapsibleSectionTitle
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private val LAYOUT_STYLE_OPTIONS: List<Pair<Int, DropdownItem>> = listOf(
    HyperOpenConfig.LAYOUT_HONEYCOMB to DropdownItem(
        text = "蜂窝阵列布局",
        summary = "图标紧凑排布在整个圆形显示区域内（默认）",
    ),
    HyperOpenConfig.LAYOUT_RING to DropdownItem(
        text = "空心圆环布局",
        summary = "中心留空，所有图标沿单圈圆环均匀排布",
    ),
    HyperOpenConfig.LAYOUT_ARC to DropdownItem(
        text = "弧形扇面布局",
        summary = "图标沿 150° 弧带排布，贴合拇指热区",
    ),
    HyperOpenConfig.LAYOUT_SYSTEM_STOCK to DropdownItem(
        text = "系统经典扇形布局",
        summary = "完全复用 MIUI/HyperOS 原生 45°/60° 扇形几何与直线展开动画",
    ),
)
private val LAYOUT_STYLE_ITEMS: List<DropdownItem> = LAYOUT_STYLE_OPTIONS.map { it.second }

private val FOLDER_DIRECTION_OPTIONS: List<Pair<Int, DropdownItem>> = listOf(
    HyperOpenConfig.FOLDER_CHILD_DIRECTION_OUTWARD to DropdownItem(
        text = "背离指纹",
        summary = "沿指纹中心到文件夹的延长线展开",
    ),
    HyperOpenConfig.FOLDER_CHILD_DIRECTION_INWARD to DropdownItem(text = "指向指纹"),
    HyperOpenConfig.FOLDER_CHILD_DIRECTION_UP to DropdownItem(text = "向上"),
    HyperOpenConfig.FOLDER_CHILD_DIRECTION_DOWN to DropdownItem(text = "向下"),
    HyperOpenConfig.FOLDER_CHILD_DIRECTION_LEFT to DropdownItem(text = "向左"),
    HyperOpenConfig.FOLDER_CHILD_DIRECTION_RIGHT to DropdownItem(text = "向右"),
    HyperOpenConfig.FOLDER_CHILD_DIRECTION_CUSTOM to DropdownItem(
        text = "自定义相对角度",
        summary = "以背离指纹方向为 0°，自由偏转子项展开方向",
    ),
)
private val FOLDER_DIRECTION_ITEMS: List<DropdownItem> = FOLDER_DIRECTION_OPTIONS.map { it.second }

private val PANEL_EXPAND_ANIM_OPTIONS: List<Pair<Int, String>> = listOf(
    HyperOpenConfig.PANEL_EXPAND_STOCK_LINE to "原生直线",
    HyperOpenConfig.PANEL_EXPAND_BLOOM to "弹性绽放",
    HyperOpenConfig.PANEL_EXPAND_FADE_SCALE to "淡入缩放",
)
private val PANEL_EXPAND_ANIM_LABELS: List<String> = PANEL_EXPAND_ANIM_OPTIONS.map { it.second }

private val PANEL_COLLAPSE_ANIM_OPTIONS: List<Pair<Int, String>> = listOf(
    HyperOpenConfig.PANEL_COLLAPSE_CENTER to "向心收拢",
    HyperOpenConfig.PANEL_COLLAPSE_FADE_SCALE to "淡出缩小",
    HyperOpenConfig.PANEL_COLLAPSE_SELECTED_POP to "选中回弹",
    HyperOpenConfig.PANEL_COLLAPSE_STOCK_LINE to "原生直线回收",
)
private val PANEL_COLLAPSE_ANIM_LABELS: List<String> = PANEL_COLLAPSE_ANIM_OPTIONS.map { it.second }

private val FOLDER_EXPAND_ANIM_OPTIONS: List<Pair<Int, String>> = listOf(
    HyperOpenConfig.FOLDER_CHILD_EXPAND_FAN_SPRING to "弹性扇形弹出",
    HyperOpenConfig.FOLDER_CHILD_EXPAND_STOCK_LINE to "原生直线飞出",
    HyperOpenConfig.FOLDER_CHILD_EXPAND_FADE_SCALE to "原地淡入放大",
    HyperOpenConfig.FOLDER_CHILD_EXPAND_WAVE to "波浪弹出",
)
private val FOLDER_EXPAND_ANIM_LABELS: List<String> = FOLDER_EXPAND_ANIM_OPTIONS.map { it.second }

private val FOLDER_COLLAPSE_ANIM_OPTIONS: List<Pair<Int, String>> = listOf(
    HyperOpenConfig.FOLDER_CHILD_COLLAPSE_CENTER to "向中心收拢",
    HyperOpenConfig.FOLDER_CHILD_COLLAPSE_FADE_SCALE to "原地淡出缩小",
    HyperOpenConfig.FOLDER_CHILD_COLLAPSE_REVERSE_WAVE to "反向波浪收拢",
)
private val FOLDER_COLLAPSE_ANIM_LABELS: List<String> = FOLDER_COLLAPSE_ANIM_OPTIONS.map { it.second }

private val FOLDER_ORDER_LABELS: List<String> = listOf(
    "几何顺序",
    "从左到右",
    "从右到左",
    "由内向外",
    "中心波浪",
)

private val HINT_COLOR_MODE_OPTIONS: List<Pair<Int, DropdownItem>> = listOf(
    HyperOpenConfig.HINT_COLOR_MODE_AUTO to DropdownItem(
        text = "智能跟随图标底色 / 主题色（推荐）",
        summary = "每个快捷方式激活时，提示文字自动提取该图标底垫色或主题色，灵动且高辨识度",
    ),
    HyperOpenConfig.HINT_COLOR_MODE_WHITE to DropdownItem(
        text = "统一纯白文字",
        summary = "所有快捷方式标题均保持纯白高对比度展示",
    ),
)
private val HINT_COLOR_MODE_ITEMS: List<DropdownItem> = HINT_COLOR_MODE_OPTIONS.map { it.second }

@Composable
private fun CardSectionCaption(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

/** 布局样式的展示名，用于分区标题摘要 */
private fun layoutNameOf(style: Int): String = when (style) {
    HyperOpenConfig.LAYOUT_HONEYCOMB -> "蜂窝阵列"
    HyperOpenConfig.LAYOUT_RING -> "空心圆环"
    HyperOpenConfig.LAYOUT_ARC -> "弧形扇面"
    HyperOpenConfig.LAYOUT_SYSTEM_STOCK -> "系统经典扇形"
    else -> "自定义布局"
}

/** 震动模式的展示名，用于分区标题摘要 */
private fun hapticModeNameOf(mode: Int): String = when (mode) {
    HyperOpenConfig.HAPTIC_MODE_STOCK -> "系统原生波形"
    HyperOpenConfig.HAPTIC_MODE_TICK -> "清脆短震"
    HyperOpenConfig.HAPTIC_MODE_CLICK -> "标准点按"
    HyperOpenConfig.HAPTIC_MODE_HEAVY -> "浑厚重按"
    HyperOpenConfig.HAPTIC_MODE_DOUBLE -> "双脉冲"
    else -> "自定义时长"
}

private fun panelExpandAnimNameOf(type: Int): String = when (type) {
    HyperOpenConfig.PANEL_EXPAND_STOCK_LINE -> "原生直线"
    HyperOpenConfig.PANEL_EXPAND_BLOOM -> "弹性绽放"
    HyperOpenConfig.PANEL_EXPAND_FADE_SCALE -> "淡入缩放"
    else -> "自定义"
}

private fun panelCollapseAnimNameOf(type: Int): String = when (type) {
    HyperOpenConfig.PANEL_COLLAPSE_CENTER -> "向心收拢"
    HyperOpenConfig.PANEL_COLLAPSE_FADE_SCALE -> "淡出缩小"
    HyperOpenConfig.PANEL_COLLAPSE_SELECTED_POP -> "选中回弹"
    HyperOpenConfig.PANEL_COLLAPSE_STOCK_LINE -> "原生直线回收"
    else -> "自定义"
}

private fun folderExpandAnimNameOf(type: Int): String = when (type) {
    HyperOpenConfig.FOLDER_CHILD_EXPAND_FAN_SPRING -> "弹性扇形弹出"
    HyperOpenConfig.FOLDER_CHILD_EXPAND_STOCK_LINE -> "原生直线飞出"
    HyperOpenConfig.FOLDER_CHILD_EXPAND_FADE_SCALE -> "原地淡入放大"
    HyperOpenConfig.FOLDER_CHILD_EXPAND_WAVE -> "波浪弹出"
    else -> "自定义"
}

private fun folderCollapseAnimNameOf(type: Int): String = when (type) {
    HyperOpenConfig.FOLDER_CHILD_COLLAPSE_CENTER -> "向中心收拢"
    HyperOpenConfig.FOLDER_CHILD_COLLAPSE_FADE_SCALE -> "原地淡出缩小"
    HyperOpenConfig.FOLDER_CHILD_COLLAPSE_REVERSE_WAVE -> "反向波浪收拢"
    else -> "自定义"
}

data class PanelMotionSettings(
    val animDurationMs: Float,
    val onAnimDurationMs: (Float) -> Unit,
    val expandAnimType: Int,
    val onExpandAnimType: (Int) -> Unit,
    val expandStaggerMs: Float,
    val onExpandStaggerMs: (Float) -> Unit,
    val dismissEnabled: Boolean,
    val onDismissEnabled: (Boolean) -> Unit,
    val collapseAnimType: Int,
    val onCollapseAnimType: (Int) -> Unit,
    val collapseDurationMs: Float,
    val onCollapseDurationMs: (Float) -> Unit,
    val collapseStaggerMs: Float,
    val onCollapseStaggerMs: (Float) -> Unit,
    val selectedPopScale: Float,
    val onSelectedPopScale: (Float) -> Unit,
)

data class FolderLayoutSettings(
    val iconSize: Float,
    val onIconSize: (Float) -> Unit,
    val displayRangeScale: Float,
    val onDisplayRangeScale: (Float) -> Unit,
    val directionMode: Int,
    val onDirectionMode: (Int) -> Unit,
    val directionOffsetDeg: Float,
    val onDirectionOffsetDeg: (Float) -> Unit,
    val minGapDp: Float,
    val onMinGapDp: (Float) -> Unit,
    val sizeScale: Float,
    val onSizeScale: (Float) -> Unit,
)

data class FolderMotionSettings(
    val hoverDelayMs: Float,
    val onHoverDelayMs: (Float) -> Unit,
    val expandAnimType: Int,
    val onExpandAnimType: (Int) -> Unit,
    val expandDurationMs: Float,
    val onExpandDurationMs: (Float) -> Unit,
    val expandStaggerMs: Float,
    val onExpandStaggerMs: (Float) -> Unit,
    val collapseAnimType: Int,
    val onCollapseAnimType: (Int) -> Unit,
    val collapseDurationMs: Float,
    val onCollapseDurationMs: (Float) -> Unit,
    val collapseStaggerMs: Float,
    val onCollapseStaggerMs: (Float) -> Unit,
    val orderMode: Int,
    val onOrderMode: (Int) -> Unit,
    val startScale: Float,
    val onStartScale: (Float) -> Unit,
    val overshoot: Float,
    val onOvershoot: (Float) -> Unit,
)

data class MaterialSurfaceSettings(
    val materialStyle: Int,
    val onMaterialStyle: (Int) -> Unit,
    val onOpenSoftGlassPage: () -> Unit = {},
    val onOpenBlurMaterialPage: () -> Unit = {},
    val bubbleMaterialFollowGlobal: Boolean,
    val onBubbleMaterialFollowGlobal: (Boolean) -> Unit,
    val regionMaterialFollowGlobal: Boolean,
    val onRegionMaterialFollowGlobal: (Boolean) -> Unit,
    val headerMaterialFollowGlobal: Boolean,
    val onHeaderMaterialFollowGlobal: (Boolean) -> Unit,
    val bubbleGlassMatteAlpha: Float,
    val onBubbleGlassMatteAlpha: (Float) -> Unit,
    val regionGlassMatteAlpha: Float,
    val onRegionGlassMatteAlpha: (Float) -> Unit,
    val headerGlassMatteAlpha: Float,
    val onHeaderGlassMatteAlpha: (Float) -> Unit,
    val fullscreenBlurMaskAlpha: Float,
    val onFullscreenBlurMaskAlpha: (Float) -> Unit,
    val fullscreenDimAlpha: Float,
    val onFullscreenDimAlpha: (Float) -> Unit,
    val headerDimAlpha: Float,
    val onHeaderDimAlpha: (Float) -> Unit,
    val regionDimAlpha: Float,
    val onRegionDimAlpha: (Float) -> Unit,
    val bubbleDimAlpha: Float,
    val onBubbleDimAlpha: (Float) -> Unit,
    val regionBlurRadius: Float,
    val onRegionBlurRadius: (Float) -> Unit,
    val showBubbleBg: Boolean,
    val onShowBubbleBg: (Boolean) -> Unit,
    val bubblePaddingPercent: Float,
    val onBubblePaddingPercent: (Float) -> Unit,
    val bubbleBlurRadius: Float,
    val onBubbleBlurRadius: (Float) -> Unit,
)

data class HeaderHintSettings(
    val showHeaderPill: Boolean,
    val onShowHeaderPill: (Boolean) -> Unit,
    val showHeaderPillBg: Boolean,
    val onShowHeaderPillBg: (Boolean) -> Unit,
    val headerTopMargin: Float,
    val onHeaderTopMargin: (Float) -> Unit,
    val headerTitleSize: Float,
    val onHeaderTitleSize: (Float) -> Unit,
    val headerSubtitleSize: Float,
    val onHeaderSubtitleSize: (Float) -> Unit,
    val headerBlurRadius: Float,
    val onHeaderBlurRadius: (Float) -> Unit,
    val headerTextCentered: Boolean,
    val onHeaderTextCentered: (Boolean) -> Unit,
    val globalHintColorMode: Int,
    val onGlobalHintColorMode: (Int) -> Unit,
    val globalHintCustomColor: Int,
    val onGlobalHintCustomColor: (Int) -> Unit,
    val defaultHintTextStroke: Float,
    val onDefaultHintTextStroke: (Float) -> Unit,
    val defaultHintTextShadow: Float,
    val onDefaultHintTextShadow: (Float) -> Unit,
    val defaultHintTextWeight: Int,
    val onDefaultHintTextWeight: (Int) -> Unit,
    val defaultHintTextLetterSpacing: Float,
    val onDefaultHintTextLetterSpacing: (Float) -> Unit,
    val defaultShowHintTitle: Boolean,
    val onDefaultShowHintTitle: (Boolean) -> Unit,
    val defaultShowHintSubtitle: Boolean,
    val onDefaultShowHintSubtitle: (Boolean) -> Unit,
)

data class HapticSettings(
    val hapticEnabled: Boolean,
    val onHapticEnabled: (Boolean) -> Unit,
    val hapticStrength: Float,
    val onHapticStrength: (Float) -> Unit,
    val hapticDurationMs: Float,
    val onHapticDurationMs: (Float) -> Unit,
    val hapticMode: Int,
    val onHapticMode: (Int) -> Unit,
    val hapticSlideEnabled: Boolean,
    val onHapticSlideEnabled: (Boolean) -> Unit,
    val hapticSlideStrength: Float,
    val onHapticSlideStrength: (Float) -> Unit,
    val hapticSlideDurationMs: Float,
    val onHapticSlideDurationMs: (Float) -> Unit,
    val hapticSlideMode: Int,
    val onHapticSlideMode: (Int) -> Unit,
    val hapticStockWaveExpand: Int,
    val onHapticStockWaveExpand: (Int) -> Unit,
    val hapticStockWaveSlide: Int,
    val onHapticStockWaveSlide: (Int) -> Unit,
    val hapticBrakePulse: Boolean,
    val onHapticBrakePulse: (Boolean) -> Unit,
    val hapticDoubleGapMs: Float,
    val onHapticDoubleGapMs: (Float) -> Unit,
    val hapticSlideBrakePulse: Boolean,
    val onHapticSlideBrakePulse: (Boolean) -> Unit,
    val hapticSlideDoubleGapMs: Float,
    val onHapticSlideDoubleGapMs: (Float) -> Unit,
)

/**
 * 参数配置页面（Tab 0），按 5 页 Tab 分页：布局 / 动效 / 外观 / 图标 / 震动。
 * 集中管理指纹快捷方式的材质风格（液态玻璃 / 高斯模糊）、几何排布（蜂窝 / 空心圆环 / 扇区 / 系统扇形）、
 * 顶部胶囊提示位置字号、鱼眼缩放动力学曲线与线性马达触觉反馈。
 */
@Composable
fun ParamsPage(
    contentPadding: PaddingValues,
    lazyListState: LazyListState,
    selectedTab: Int,
    panelMotion: PanelMotionSettings,
    folderLayout: FolderLayoutSettings,
    folderMotion: FolderMotionSettings,
    materialSurface: MaterialSurfaceSettings,
    headerHint: HeaderHintSettings,
    haptic: HapticSettings,
    offsetY: Float, onOffsetY: (Float) -> Unit,
    regionDiameter: Float, onRegionDiameter: (Float) -> Unit,
    iconSpacingOffset: Float, onIconSpacingOffset: (Float) -> Unit,
    showRegionBg: Boolean, onShowRegionBg: (Boolean) -> Unit,
    maxIconCount: Float, onMaxIconCount: (Float) -> Unit,
    iconCapacity: Int, enabledShortcutsCount: Int,
    layoutStyle: Int, onLayoutStyle: (Int) -> Unit,
    stockSystemRegion: Boolean, onStockSystemRegion: (Boolean) -> Unit,
    ringSectorMode: Boolean, onRingSectorMode: (Boolean) -> Unit,
    sectorLineColor: Int, onSectorLineColor: (Int) -> Unit,
    sectorLineAlpha: Float, onSectorLineAlpha: (Float) -> Unit,
    sectorDashLength: Float, onSectorDashLength: (Float) -> Unit,
    sectorDashGap: Float, onSectorDashGap: (Float) -> Unit,
    sectorLineWidth: Float, onSectorLineWidth: (Float) -> Unit,
    sectorHighlightEnabled: Boolean, onSectorHighlightEnabled: (Boolean) -> Unit,
    maxScale: Float, onMaxScale: (Float) -> Unit,
    influenceRadius: Float, onInfluenceRadius: (Float) -> Unit,
    iconAlpha: Float, onIconAlpha: (Float) -> Unit,
    fisheyeZoomAlpha: Float, onFisheyeZoomAlpha: (Float) -> Unit,
    fisheyeOtherAlpha: Float, onFisheyeOtherAlpha: (Float) -> Unit,
    iconCornerRadius: Float, onIconCornerRadius: (Float) -> Unit,
    showDelayMs: Float, onShowDelayMs: (Float) -> Unit,
    disableSystemEnterAnim: Boolean, onDisableSystemEnterAnim: (Boolean) -> Unit,
    faceUnlockQuickOpen: Boolean, onFaceUnlockQuickOpen: (Boolean) -> Unit,
    bleUnlockQuickOpen: Boolean, onBleUnlockQuickOpen: (Boolean) -> Unit,
    disableBleUnlockToast: Boolean, onDisableBleUnlockToast: (Boolean) -> Unit,
    fingerprintUnlockAppLock: Boolean, onFingerprintUnlockAppLock: (Boolean) -> Unit,
    faceUnlockAppLock: Boolean, onFaceUnlockAppLock: (Boolean) -> Unit,
    bleUnlockAppLock: Boolean, onBleUnlockAppLock: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val animDurationMs = panelMotion.animDurationMs
    val onAnimDurationMs: (Float) -> Unit = { panelMotion.onAnimDurationMs(it) }
    val panelExpandAnimType = panelMotion.expandAnimType
    val onPanelExpandAnimType: (Int) -> Unit = { panelMotion.onExpandAnimType(it) }
    val panelExpandStaggerMs = panelMotion.expandStaggerMs
    val onPanelExpandStaggerMs: (Float) -> Unit = { panelMotion.onExpandStaggerMs(it) }
    val dismissAnimEnabled = panelMotion.dismissEnabled
    val onDismissAnimEnabled: (Boolean) -> Unit = { panelMotion.onDismissEnabled(it) }
    val panelCollapseAnimType = panelMotion.collapseAnimType
    val onPanelCollapseAnimType: (Int) -> Unit = { panelMotion.onCollapseAnimType(it) }
    val panelCollapseDurationMs = panelMotion.collapseDurationMs
    val onPanelCollapseDurationMs: (Float) -> Unit = { panelMotion.onCollapseDurationMs(it) }
    val panelCollapseStaggerMs = panelMotion.collapseStaggerMs
    val onPanelCollapseStaggerMs: (Float) -> Unit = { panelMotion.onCollapseStaggerMs(it) }
    val panelSelectedPopScale = panelMotion.selectedPopScale
    val onPanelSelectedPopScale: (Float) -> Unit = { panelMotion.onSelectedPopScale(it) }

    val iconSize = folderLayout.iconSize
    val onIconSize: (Float) -> Unit = { folderLayout.onIconSize(it) }
    val folderChildDisplayRangeScale = folderLayout.displayRangeScale
    val onFolderChildDisplayRangeScale: (Float) -> Unit = { folderLayout.onDisplayRangeScale(it) }
    val folderChildDirectionMode = folderLayout.directionMode
    val onFolderChildDirectionMode: (Int) -> Unit = { folderLayout.onDirectionMode(it) }
    val folderChildDirectionOffsetDeg = folderLayout.directionOffsetDeg
    val onFolderChildDirectionOffsetDeg: (Float) -> Unit = { folderLayout.onDirectionOffsetDeg(it) }
    val folderChildMinGapDp = folderLayout.minGapDp
    val onFolderChildMinGapDp: (Float) -> Unit = { folderLayout.onMinGapDp(it) }
    val folderChildSizeScale = folderLayout.sizeScale
    val onFolderChildSizeScale: (Float) -> Unit = { folderLayout.onSizeScale(it) }

    val folderHoverDelayMs = folderMotion.hoverDelayMs
    val onFolderHoverDelayMs: (Float) -> Unit = { folderMotion.onHoverDelayMs(it) }
    val folderChildExpandAnimType = folderMotion.expandAnimType
    val onFolderChildExpandAnimType: (Int) -> Unit = { folderMotion.onExpandAnimType(it) }
    val folderChildExpandDurationMs = folderMotion.expandDurationMs
    val onFolderChildExpandDurationMs: (Float) -> Unit = { folderMotion.onExpandDurationMs(it) }
    val folderChildExpandStaggerMs = folderMotion.expandStaggerMs
    val onFolderChildExpandStaggerMs: (Float) -> Unit = { folderMotion.onExpandStaggerMs(it) }
    val folderChildCollapseAnimType = folderMotion.collapseAnimType
    val onFolderChildCollapseAnimType: (Int) -> Unit = { folderMotion.onCollapseAnimType(it) }
    val folderChildCollapseDurationMs = folderMotion.collapseDurationMs
    val onFolderChildCollapseDurationMs: (Float) -> Unit = { folderMotion.onCollapseDurationMs(it) }
    val folderChildCollapseStaggerMs = folderMotion.collapseStaggerMs
    val onFolderChildCollapseStaggerMs: (Float) -> Unit = { folderMotion.onCollapseStaggerMs(it) }
    val folderChildOrderMode = folderMotion.orderMode
    val onFolderChildOrderMode: (Int) -> Unit = { folderMotion.onOrderMode(it) }
    val folderChildStartScale = folderMotion.startScale
    val onFolderChildStartScale: (Float) -> Unit = { folderMotion.onStartScale(it) }
    val folderChildOvershoot = folderMotion.overshoot
    val onFolderChildOvershoot: (Float) -> Unit = { folderMotion.onOvershoot(it) }

    val materialStyle = materialSurface.materialStyle
    val onMaterialStyle = materialSurface.onMaterialStyle
    val onOpenSoftGlassPage = materialSurface.onOpenSoftGlassPage
    val onOpenBlurMaterialPage = materialSurface.onOpenBlurMaterialPage
    val bubbleMaterialFollowGlobal = materialSurface.bubbleMaterialFollowGlobal
    val onBubbleMaterialFollowGlobal = materialSurface.onBubbleMaterialFollowGlobal
    val regionMaterialFollowGlobal = materialSurface.regionMaterialFollowGlobal
    val onRegionMaterialFollowGlobal = materialSurface.onRegionMaterialFollowGlobal
    val headerMaterialFollowGlobal = materialSurface.headerMaterialFollowGlobal
    val onHeaderMaterialFollowGlobal = materialSurface.onHeaderMaterialFollowGlobal
    val bubbleGlassMatteAlpha = materialSurface.bubbleGlassMatteAlpha
    val onBubbleGlassMatteAlpha = materialSurface.onBubbleGlassMatteAlpha
    val regionGlassMatteAlpha = materialSurface.regionGlassMatteAlpha
    val onRegionGlassMatteAlpha = materialSurface.onRegionGlassMatteAlpha
    val headerGlassMatteAlpha = materialSurface.headerGlassMatteAlpha
    val onHeaderGlassMatteAlpha = materialSurface.onHeaderGlassMatteAlpha
    val fullscreenBlurMaskAlpha = materialSurface.fullscreenBlurMaskAlpha
    val onFullscreenBlurMaskAlpha = materialSurface.onFullscreenBlurMaskAlpha
    val fullscreenDimAlpha = materialSurface.fullscreenDimAlpha
    val onFullscreenDimAlpha = materialSurface.onFullscreenDimAlpha
    val headerDimAlpha = materialSurface.headerDimAlpha
    val onHeaderDimAlpha = materialSurface.onHeaderDimAlpha
    val regionDimAlpha = materialSurface.regionDimAlpha
    val onRegionDimAlpha = materialSurface.onRegionDimAlpha
    val bubbleDimAlpha = materialSurface.bubbleDimAlpha
    val onBubbleDimAlpha = materialSurface.onBubbleDimAlpha
    val regionBlurRadius = materialSurface.regionBlurRadius
    val onRegionBlurRadius = materialSurface.onRegionBlurRadius
    val showBubbleBg = materialSurface.showBubbleBg
    val onShowBubbleBg = materialSurface.onShowBubbleBg
    val bubblePaddingPercent = materialSurface.bubblePaddingPercent
    val onBubblePaddingPercent = materialSurface.onBubblePaddingPercent
    val bubbleBlurRadius = materialSurface.bubbleBlurRadius
    val onBubbleBlurRadius = materialSurface.onBubbleBlurRadius

    val showHeaderPill = headerHint.showHeaderPill
    val onShowHeaderPill = headerHint.onShowHeaderPill
    val showHeaderPillBg = headerHint.showHeaderPillBg
    val onShowHeaderPillBg = headerHint.onShowHeaderPillBg
    val headerTopMargin = headerHint.headerTopMargin
    val onHeaderTopMargin = headerHint.onHeaderTopMargin
    val headerTitleSize = headerHint.headerTitleSize
    val onHeaderTitleSize = headerHint.onHeaderTitleSize
    val headerSubtitleSize = headerHint.headerSubtitleSize
    val onHeaderSubtitleSize = headerHint.onHeaderSubtitleSize
    val headerBlurRadius = headerHint.headerBlurRadius
    val onHeaderBlurRadius = headerHint.onHeaderBlurRadius
    val headerTextCentered = headerHint.headerTextCentered
    val onHeaderTextCentered = headerHint.onHeaderTextCentered
    val globalHintColorMode = headerHint.globalHintColorMode
    val onGlobalHintColorMode = headerHint.onGlobalHintColorMode
    val globalHintCustomColor = headerHint.globalHintCustomColor
    val onGlobalHintCustomColor = headerHint.onGlobalHintCustomColor
    val defaultHintTextStroke = headerHint.defaultHintTextStroke
    val onDefaultHintTextStroke = headerHint.onDefaultHintTextStroke
    val defaultHintTextShadow = headerHint.defaultHintTextShadow
    val onDefaultHintTextShadow = headerHint.onDefaultHintTextShadow
    val defaultHintTextWeight = headerHint.defaultHintTextWeight
    val onDefaultHintTextWeight = headerHint.onDefaultHintTextWeight
    val defaultHintTextLetterSpacing = headerHint.defaultHintTextLetterSpacing
    val onDefaultHintTextLetterSpacing = headerHint.onDefaultHintTextLetterSpacing
    val defaultShowHintTitle = headerHint.defaultShowHintTitle
    val onDefaultShowHintTitle = headerHint.onDefaultShowHintTitle
    val defaultShowHintSubtitle = headerHint.defaultShowHintSubtitle
    val onDefaultShowHintSubtitle = headerHint.onDefaultShowHintSubtitle

    val hapticEnabled = haptic.hapticEnabled
    val onHapticEnabled = haptic.onHapticEnabled
    val hapticStrength = haptic.hapticStrength
    val onHapticStrength = haptic.onHapticStrength
    val hapticDurationMs = haptic.hapticDurationMs
    val onHapticDurationMs = haptic.onHapticDurationMs
    val hapticMode = haptic.hapticMode
    val onHapticMode = haptic.onHapticMode
    val hapticSlideEnabled = haptic.hapticSlideEnabled
    val onHapticSlideEnabled = haptic.onHapticSlideEnabled
    val hapticSlideStrength = haptic.hapticSlideStrength
    val onHapticSlideStrength = haptic.onHapticSlideStrength
    val hapticSlideDurationMs = haptic.hapticSlideDurationMs
    val onHapticSlideDurationMs = haptic.onHapticSlideDurationMs
    val hapticSlideMode = haptic.hapticSlideMode
    val onHapticSlideMode = haptic.onHapticSlideMode
    val hapticStockWaveExpand = haptic.hapticStockWaveExpand
    val onHapticStockWaveExpand = haptic.onHapticStockWaveExpand
    val hapticStockWaveSlide = haptic.hapticStockWaveSlide
    val onHapticStockWaveSlide = haptic.onHapticStockWaveSlide
    val hapticBrakePulse = haptic.hapticBrakePulse
    val onHapticBrakePulse = haptic.onHapticBrakePulse
    val hapticDoubleGapMs = haptic.hapticDoubleGapMs
    val onHapticDoubleGapMs = haptic.onHapticDoubleGapMs
    val hapticSlideBrakePulse = haptic.hapticSlideBrakePulse
    val onHapticSlideBrakePulse = haptic.onHapticSlideBrakePulse
    val hapticSlideDoubleGapMs = haptic.hapticSlideDoubleGapMs
    val onHapticSlideDoubleGapMs = haptic.onHapticSlideDoubleGapMs

    // 各分区折叠状态（key → 是否已收起），通过 SharedPreferences 记忆持久化
    val uiPrefs = remember { ctx.getSharedPreferences("hyperopen_ui_state", android.content.Context.MODE_PRIVATE) }
    val collapsed = remember {
        androidx.compose.runtime.mutableStateMapOf<String, Boolean>().apply {
            // 默认仅收起「扇区分隔线样式」，其余分区保持展开
            listOf(
                "layout", "folder_layout", "sector", "panel_motion", "folder_motion",
                "material", "header_pill",
                "icon", "bubble", "trigger", "haptic_expand", "haptic_slide",
            ).forEach { k ->
                if (uiPrefs.getBoolean("section_collapsed_$k", k == "sector")) {
                    put(k, true)
                }
            }
        }
    }
    fun isOpen(key: String) = collapsed[key] != true
    fun toggle(key: String) {
        val willCollapse = isOpen(key)
        collapsed[key] = willCollapse
        uiPrefs.edit().putBoolean("section_collapsed_$key", willCollapse).apply()
    }

    val pendingHapticRef = remember { arrayOfNulls<Runnable>(1) }
    androidx.compose.runtime.DisposableEffect(view) {
        onDispose {
            pendingHapticRef[0]?.let { view.removeCallbacks(it) }
            pendingHapticRef[0] = null
        }
    }

    fun triggerSampleHaptic(
        mode: Int = hapticMode,
        strength: Int? = null,
        durationMs: Int = hapticDurationMs.toInt(),
        enabled: Boolean = hapticEnabled,
        isSlide: Boolean = false,
        stockWave: Int = hapticStockWaveExpand,
        slideWave: Int = hapticStockWaveSlide,
        brake: Boolean = hapticBrakePulse,
        doubleGap: Int = hapticDoubleGapMs.toInt(),
        slideMode: Int = hapticSlideMode,
        slideDur: Int = hapticSlideDurationMs.toInt(),
        slideBrake: Boolean = hapticSlideBrakePulse,
        slideDoubleGap: Int = hapticSlideDoubleGapMs.toInt(),
    ) {
        try {
            pendingHapticRef[0]?.let { view.removeCallbacks(it) }
            val resolvedExpandStrength = if (!isSlide && strength != null) strength else hapticStrength.toInt()
            val resolvedSlideStrength = if (isSlide) (strength ?: hapticSlideStrength.toInt()) else hapticSlideStrength.toInt()
            val runnable = Runnable {
                pendingHapticRef[0] = null
                try {
                    @Suppress("DEPRECATION")
                    val vibrator = ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                    val sampleCfg = HyperOpenConfig().apply {
                        this.hapticEnabled = if (isSlide) true else enabled
                        this.hapticMode = mode
                        this.hapticStrength = resolvedExpandStrength
                        this.hapticDurationMs = durationMs
                        this.hapticStockWaveExpand = stockWave
                        this.hapticBrakePulse = brake
                        this.hapticDoubleGapMs = doubleGap
                        this.hapticSlideEnabled = if (isSlide) enabled else hapticSlideEnabled
                        this.hapticSlideStrength = resolvedSlideStrength
                        this.hapticSlideDurationMs = if (isSlide) slideDur else hapticSlideDurationMs.toInt()
                        this.hapticSlideMode = if (isSlide) slideMode else hapticSlideMode
                        this.hapticStockWaveSlide = slideWave
                        this.hapticSlideBrakePulse = if (isSlide) slideBrake else hapticSlideBrakePulse
                        this.hapticSlideDoubleGapMs = if (isSlide) slideDoubleGap else hapticSlideDoubleGapMs.toInt()
                    }
                    io.github.qmryqmm.hyperopen.view.CustomHyperOpenContainer.performConfiguredHaptic(ctx, vibrator, sampleCfg, isSlide)
                } catch (_: Throwable) {}
            }
            pendingHapticRef[0] = runnable
            // 复用单一挂起 Runnable 防抖 70ms：既避开控件点击瞬间默认触感，又防止拖动滑块时马达高频连续蜂鸣
            view.postDelayed(runnable, 70L)
        } catch (_: Throwable) {}
    }

    val layoutName = layoutNameOf(layoutStyle)

    LazyColumn(
        state = lazyListState,
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .scrollEndHaptic(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Tab 0：布局
        if (selectedTab == 0) {
            // 面板布局与几何
            item(key = "layout_title") {
                CollapsibleSectionTitle(
                    title = "面板布局与几何",
                    expanded = isOpen("layout"),
                    onToggle = { toggle("layout") },
                    summary = "$layoutName · 图标 " +
                        (if (maxIconCount.toInt() <= 0) "全部" else "${maxIconCount.toInt()} 个") +
                        " · 已启用 $enabledShortcutsCount 项",
                )
            }
            if (isOpen("layout")) item(key = "layout_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    val selectedLayoutIdx = LAYOUT_STYLE_OPTIONS.indexOfFirst { it.first == layoutStyle }.coerceAtLeast(0)
                    OverlaySpinnerPreference(
                        title = "面板布局样式",
                        summary = LAYOUT_STYLE_OPTIONS[selectedLayoutIdx].second.summary,
                        items = LAYOUT_STYLE_ITEMS,
                        selectedIndex = selectedLayoutIdx,
                        onSelectedIndexChange = { onLayoutStyle(LAYOUT_STYLE_OPTIONS[it].first) },
                    )
                    val maxIconCap = maxOf(iconCapacity, 1)
                    SliderPreference(
                        title = "图标数量",
                        summary = when {
                            layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK -> "系统经典扇形建议 3~5 项（最多支持 $iconCapacity 项）；已启用 $enabledShortcutsCount 项"
                            layoutStyle == HyperOpenConfig.LAYOUT_ARC -> "弧形扇面布局不设几何上限；已启用 $enabledShortcutsCount 项"
                            layoutStyle == HyperOpenConfig.LAYOUT_RING && ringSectorMode -> "扇区触发模式支持 1~6 个，7 个及以上自动回退常规圆环；当前参数最多容纳 $iconCapacity 个，已启用 $enabledShortcutsCount 项"
                            else -> "当前参数下最多容纳 $iconCapacity 个；已启用 $enabledShortcutsCount 项，超出上限的启用项不显示"
                        },
                        valueText = if (maxIconCount.toInt() <= 0) "全部显示" else "${maxIconCount.toInt()} 个",
                        value = maxIconCount.coerceIn(0f, maxIconCap.toFloat()),
                        valueRange = 0f..maxIconCap.toFloat(),
                        steps = if (maxIconCap >= 2) maxIconCap - 1 else 0,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = maxIconCap in 2..10,
                        onValueChange = { onMaxIconCount(kotlin.math.round(it).coerceIn(0f, maxIconCap.toFloat())) },
                    )
                    if (layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK) {
                        SwitchPreference(
                            title = "复用系统几何扇区判定",
                            summary = "开启后使用系统原生 Path 差集多边形扇区判定当前选中项（无缝还原官方手感）",
                            checked = stockSystemRegion,
                            onCheckedChange = onStockSystemRegion,
                        )
                    }
                    if (layoutStyle == HyperOpenConfig.LAYOUT_RING) {
                        val effectiveDisplayedCount = if (maxIconCount.toInt() > 0) {
                            minOf(enabledShortcutsCount, maxIconCount.toInt())
                        } else {
                            enabledShortcutsCount
                        }
                        SwitchPreference(
                            title = "扇区触发模式",
                            summary = when {
                                !ringSectorMode -> "开启后：快捷方式 1~6 个时，图标沿圆周均分，中心圆内为取消区，圆外按图标数量均分为扇形（虚线分隔），滑入扇区即选中；该模式下强制开启图标吸附"
                                effectiveDisplayedCount in 1..6 -> "已生效（当前实际显示 $effectiveDisplayedCount 个快捷方式）：中心圆内松手取消，圆外 $effectiveDisplayedCount 个扇区各对应一个图标；图标吸附已锁定开启"
                                effectiveDisplayedCount <= 0 -> "当前无启用的快捷方式，启用 1~6 个快捷方式后生效"
                                else -> "实际显示快捷方式达到 7 个及以上时自动回退为常规同心圆环布局（当前显示 $effectiveDisplayedCount 个）"
                            },
                            checked = ringSectorMode,
                            onCheckedChange = onRingSectorMode,
                        )
                    }
                    if (layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK) {
                        SliderPreference(
                            title = "整体垂直高度偏移",
                            summary = "改变整体图标高度",
                            valueText = "${offsetY.toInt()} dp",
                            value = offsetY,
                            valueRange = 0f..450f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 100f, 200f, 300f, 450f),
                            onValueChange = onOffsetY,
                        )
                    }
                    SliderPreference(
                        title = if (layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK) "扇面展开直径" else "图标显示区域大小",
                        summary = if (layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK) {
                            "调节系统经典扇形距指纹中心的展开半径尺度"
                        } else {
                            "修改此项同时会影响最大图标显示数量"
                        },
                        valueText = "${regionDiameter.toInt()} dp",
                        value = regionDiameter,
                        valueRange = 150f..420f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(150f, 220f, 300f, 360f, 420f),
                        onValueChange = onRegionDiameter,
                    )
                    if (layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK) {
                        SliderPreference(
                            title = "图标紧凑程度",
                            summary = "仅调整面板图标之间的疏密程度，不影响文件夹子项，同时会影响最大图标显示数量",
                            valueText = when {
                                iconSpacingOffset.toInt() < 0 -> "紧凑 (${iconSpacingOffset.toInt()} dp)"
                                iconSpacingOffset.toInt() > 0 -> "松散 (+${iconSpacingOffset.toInt()} dp)"
                                else -> "标准 (0 dp)"
                            },
                            value = iconSpacingOffset.coerceIn(-10f, 20f),
                            valueRange = -10f..20f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(-10f, 0f, 5f, 10f, 20f),
                            onValueChange = onIconSpacingOffset,
                        )
                    }
                }
            }

            // 文件夹布局与几何
            item(key = "folder_layout_title") {
                CollapsibleSectionTitle(
                    title = "文件夹布局与几何",
                    expanded = isOpen("folder_layout"),
                    onToggle = { toggle("folder_layout") },
                    summary = "固定圆环 · 显示范围 ${(folderChildDisplayRangeScale * 100).toInt()}% · 子项 ${(folderChildSizeScale * 100).toInt()}%",
                )
            }
            if (isOpen("folder_layout")) item(key = "folder_layout_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    SliderPreference(
                        title = "子项显示范围",
                        summary = "缩放固定圆环的显示范围，不改变子项图标尺寸",
                        valueText = "${(folderChildDisplayRangeScale * 100).toInt()}%",
                        value = folderChildDisplayRangeScale * 100f,
                        valueRange = 60f..180f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(60f, 100f, 140f, 180f),
                        onValueChange = { onFolderChildDisplayRangeScale(it / 100f) },
                    )
                    SliderPreference(
                        title = "子项图标紧凑程度",
                        summary = "仅调整文件夹子项图标之间的疏密程度，不影响面板图标",
                        valueText = when {
                            folderChildMinGapDp.toInt() < 0 -> "紧凑 (${folderChildMinGapDp.toInt()} dp)"
                            folderChildMinGapDp.toInt() > 0 -> "松散 (+${folderChildMinGapDp.toInt()} dp)"
                            else -> "标准 (0 dp)"
                        },
                        value = folderChildMinGapDp.coerceIn(-10f, 20f),
                        valueRange = -10f..20f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(-10f, 0f, 8f, 20f),
                        onValueChange = onFolderChildMinGapDp,
                    )
                    SliderPreference(
                        title = "子项尺寸比例",
                        summary = "仅缩放文件夹二级子项，不影响一级图标",
                        valueText = "${(folderChildSizeScale * 100).toInt()}%",
                        value = folderChildSizeScale * 100f,
                        valueRange = 70f..120f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(70f, 85f, 100f, 120f),
                        onValueChange = { onFolderChildSizeScale(it / 100f) },
                    )
                    val selectedDirIdx = FOLDER_DIRECTION_OPTIONS
                        .indexOfFirst { it.first == folderChildDirectionMode }
                        .coerceAtLeast(0)
                    OverlaySpinnerPreference(
                        title = "子项展开方向",
                        summary = FOLDER_DIRECTION_OPTIONS[selectedDirIdx].second.summary ?: "控制文件夹二级子项相对文件夹的展开方位",
                        items = FOLDER_DIRECTION_ITEMS,
                        selectedIndex = selectedDirIdx,
                        onSelectedIndexChange = { onFolderChildDirectionMode(FOLDER_DIRECTION_OPTIONS[it].first) },
                    )
                    if (folderChildDirectionMode == HyperOpenConfig.FOLDER_CHILD_DIRECTION_CUSTOM) {
                        SliderPreference(
                            title = "自定义方向偏移",
                            valueText = if (folderChildDirectionOffsetDeg > 0f) {
                                "+${folderChildDirectionOffsetDeg.toInt()}°"
                            } else {
                                "${folderChildDirectionOffsetDeg.toInt()}°"
                            },
                            value = folderChildDirectionOffsetDeg,
                            valueRange = -180f..180f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(-180f, -90f, 0f, 90f, 180f),
                            onValueChange = onFolderChildDirectionOffsetDeg,
                        )
                    }
                }
            }

            // 扇区分隔线样式（仅空心圆环 + 扇区触发模式可见）
            if (layoutStyle == HyperOpenConfig.LAYOUT_RING && ringSectorMode) {
                item(key = "sector_title") {
                    CollapsibleSectionTitle(
                        title = "扇区分隔线样式",
                        expanded = isOpen("sector"),
                        onToggle = { toggle("sector") },
                        summary = String.format(
                            "#%06X · 透明度 %d%% · 虚线 %d/%d dp · 线宽 %.1f dp",
                            sectorLineColor and 0xFFFFFF,
                            kotlin.math.round(sectorLineAlpha * 100f).toInt(),
                            sectorDashLength.toInt(),
                            sectorDashGap.toInt(),
                            sectorLineWidth,
                        ),
                    )
                }
                if (isOpen("sector")) item(key = "sector_card") {
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .fillMaxWidth(),
                    ) {
                        var sectorHexInput by remember {
                            mutableStateOf(String.format("#%06X", sectorLineColor and 0xFFFFFF))
                        }
                        var showRgbSliders by remember { mutableStateOf(false) }
                        fun parseSectorHex(text: String): Int? {
                            val t = text.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
                            if (t.length != 6) return null
                            return try {
                                (0xFF shl 24) or t.toLong(16).toInt()
                            } catch (_: Throwable) {
                                null
                            }
                        }
                        fun syncSectorHex(color: Int) {
                            sectorHexInput = String.format("#%06X", color and 0xFFFFFF)
                        }
                        androidx.compose.runtime.LaunchedEffect(sectorLineColor) {
                            if (parseSectorHex(sectorHexInput)?.and(0xFFFFFF) != (sectorLineColor and 0xFFFFFF)) {
                                syncSectorHex(sectorLineColor)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Color(0xFF000000.toInt() or (sectorLineColor and 0xFFFFFF))
                                            .copy(alpha = sectorLineAlpha.coerceIn(0f, 1f))
                                    ),
                            )
                            TextField(
                                value = sectorHexInput,
                                onValueChange = { s ->
                                    sectorHexInput = s
                                    parseSectorHex(s)?.let { onSectorLineColor(it) }
                                },
                                label = "分隔线颜色 (#RRGGBB)",
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        val sectorPresets = listOf(
                            "淡灰" to 0xFFBFBFBF.toInt(),
                            "白色" to 0xFFFFFFFF.toInt(),
                            "黑色" to 0xFF000000.toInt(),
                            "青色" to 0xFF5DCAA5.toInt(),
                            "蓝色" to 0xFF378ADD.toInt(),
                            "橙色" to 0xFFEF9F27.toInt(),
                            "红色" to 0xFFE24B4A.toInt(),
                            "紫色" to 0xFF7F77DD.toInt(),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            sectorPresets.forEach { (_, colorValue) ->
                                val selected = (sectorLineColor and 0xFFFFFF) == (colorValue and 0xFFFFFF)
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(Color(colorValue))
                                        .clickable {
                                            onSectorLineColor((0xFF shl 24) or (colorValue and 0xFFFFFF))
                                            syncSectorHex(colorValue)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Text(
                                            "✓",
                                            color = if ((colorValue and 0xFFFFFF) == 0xFFFFFF) Color.Black else Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                        )
                                    }
                                }
                            }
                        }

                        // RGB 三分量属于精调，收进二级开关，避免一屏十来个颜色控件
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showRgbSliders = !showRgbSliders }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "自定义 RGB 分量（当前 ${(sectorLineColor shr 16) and 0xFF}, ${(sectorLineColor shr 8) and 0xFF}, ${sectorLineColor and 0xFF}）",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            val rgbChevronRotation by animateFloatAsState(
                                targetValue = if (showRgbSliders) 180f else 0f,
                                label = "rgb_chevron_rotation",
                            )
                            Icon(
                                imageVector = MiuixIcons.ExpandMore,
                                contentDescription = if (showRgbSliders) "收起" else "展开",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer { rotationZ = rgbChevronRotation },
                            )
                        }
                        if (showRgbSliders) {
                            SliderPreference(
                                title = "红色分量",
                                summary = "分隔线颜色的红色通道 (R)",
                                valueText = "${(sectorLineColor shr 16) and 0xFF}",
                                value = ((sectorLineColor shr 16) and 0xFF).toFloat(),
                                valueRange = 0f..255f,
                                onValueChange = { r ->
                                    val nc = (0xFF shl 24) or ((r.toInt() and 0xFF) shl 16) or
                                        (sectorLineColor and 0xFF00) or (sectorLineColor and 0xFF)
                                    onSectorLineColor(nc)
                                    syncSectorHex(nc)
                                },
                            )
                            SliderPreference(
                                title = "绿色分量",
                                summary = "分隔线颜色的绿色通道 (G)",
                                valueText = "${(sectorLineColor shr 8) and 0xFF}",
                                value = ((sectorLineColor shr 8) and 0xFF).toFloat(),
                                valueRange = 0f..255f,
                                onValueChange = { g ->
                                    val nc = (0xFF shl 24) or (sectorLineColor and 0xFF0000) or
                                        ((g.toInt() and 0xFF) shl 8) or (sectorLineColor and 0xFF)
                                    onSectorLineColor(nc)
                                    syncSectorHex(nc)
                                },
                            )
                            SliderPreference(
                                title = "蓝色分量",
                                summary = "分隔线颜色的蓝色通道 (B)",
                                valueText = "${sectorLineColor and 0xFF}",
                                value = (sectorLineColor and 0xFF).toFloat(),
                                valueRange = 0f..255f,
                                onValueChange = { b ->
                                    val nc = (0xFF shl 24) or (sectorLineColor and 0xFF0000) or
                                        (sectorLineColor and 0xFF00) or (b.toInt() and 0xFF)
                                    onSectorLineColor(nc)
                                    syncSectorHex(nc)
                                },
                            )
                        }

                        SliderPreference(
                            title = "分隔线透明度",
                            summary = "虚线的整体不透明度，0% 完全隐藏分隔线",
                            valueText = "${kotlin.math.round(sectorLineAlpha * 100f).toInt()} %",
                            value = sectorLineAlpha * 100f,
                            valueRange = 0f..100f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 40f, 70f, 100f),
                            onValueChange = { onSectorLineAlpha(it / 100f) },
                        )
                        SliderPreference(
                            title = "虚线实线段长度",
                            summary = "每一段虚线的长度，越大线条越接近实线",
                            valueText = "${sectorDashLength.toInt()} dp",
                            value = sectorDashLength,
                            valueRange = 2f..20f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(2f, 6f, 12f, 20f),
                            onValueChange = onSectorDashLength,
                        )
                        SliderPreference(
                            title = "虚线间隔长度",
                            summary = "相邻虚线段之间的空隙，越大越稀疏",
                            valueText = "${sectorDashGap.toInt()} dp",
                            value = sectorDashGap,
                            valueRange = 2f..20f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(2f, 5f, 12f, 20f),
                            onValueChange = onSectorDashGap,
                        )
                        SliderPreference(
                            title = "分隔线粗细",
                            summary = "虚线线宽，细线更含蓄，粗线更醒目",
                            valueText = String.format("%.1f dp", sectorLineWidth),
                            value = sectorLineWidth,
                            valueRange = 0.5f..4f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(0.5f, 1.2f, 2f, 3f, 4f),
                            onValueChange = onSectorLineWidth,
                        )
                        SwitchPreference(
                            title = "扇区选中动态高光反馈",
                            summary = "滑入扇区时在该扇区投射柔和径向渐变光晕，大幅强化方位视觉感知",
                            checked = sectorHighlightEnabled,
                            onCheckedChange = onSectorHighlightEnabled,
                        )
                    }
                }
            }

        }

        // Tab 1：动效
        if (selectedTab == 1) {
            // 面板动效
            item(key = "panel_motion_title") {
                CollapsibleSectionTitle(
                    title = "面板动效",
                    expanded = isOpen("panel_motion"),
                    onToggle = { toggle("panel_motion") },
                    summary = when {
                        showDelayMs.toInt() <= 0 -> "指纹解锁后立即弹出"
                        showDelayMs.toInt() == 500 -> "等待 500 ms（系统默认）"
                        else -> "等待 ${showDelayMs.toInt()} ms"
                    } + " · ${panelExpandAnimNameOf(panelExpandAnimType)} · ${panelCollapseAnimNameOf(panelCollapseAnimType)}",
                )
            }
            if (isOpen("panel_motion")) item(key = "panel_motion_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    SliderPreference(
                        title = "解锁进入快捷方式等待时间",
                        summary = "指纹解锁后按住传感器多久进入面板（500 ms 为系统默认，0 为立即弹出）",
                        valueText = when {
                            showDelayMs.toInt() <= 0 -> "立即弹出"
                            showDelayMs.toInt() == 500 -> "系统默认"
                            else -> "${showDelayMs.toInt()} ms"
                        },
                        value = showDelayMs,
                        valueRange = 0f..2000f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 500f, 1000f, 1500f, 2000f),
                        onValueChange = onShowDelayMs,
                    )
                    SwitchPreference(
                        title = "关闭系统进入快捷方式动画",
                        summary = "跳过系统界面进入快捷方式前的 600ms 原生圆环扩散加载动画，达到等待时间后立即展开面板",
                        checked = disableSystemEnterAnim,
                        onCheckedChange = onDisableSystemEnterAnim,
                    )
                    SwitchPreference(
                        title = "人脸解锁后长按快捷方式",
                        summary = "人脸识别成功停留在锁屏时，长按指纹进入桌面并继续唤出快捷方式（短按轻触仅进入桌面）",
                        checked = faceUnlockQuickOpen,
                        onCheckedChange = onFaceUnlockQuickOpen,
                    )
                    SwitchPreference(
                        title = "蓝牙解锁后长按快捷方式",
                        summary = "蓝牙设备或可信设备解锁停留在锁屏时，长按指纹进入桌面并继续唤出快捷方式（短按轻触仅进入桌面）",
                        checked = bleUnlockQuickOpen,
                        onCheckedChange = onBleUnlockQuickOpen,
                    )
                    SwitchPreference(
                        title = "关闭蓝牙解锁成功提示",
                        summary = "蓝牙设备解锁手机时，拦截系统界面弹出的「已通过蓝牙设备解锁」Toast 提示",
                        checked = disableBleUnlockToast,
                        onCheckedChange = onDisableBleUnlockToast,
                    )
                    SwitchPreference(
                        title = "指纹联动解锁应用锁",
                        summary = "指纹解锁后启动受应用锁保护的应用时联动解除应用锁（兼容免 Root 与 Root/Shell 快捷方式）",
                        checked = fingerprintUnlockAppLock,
                        onCheckedChange = onFingerprintUnlockAppLock,
                    )
                    if (fingerprintUnlockAppLock) {
                        SwitchPreference(
                            title = "人脸解锁联动应用锁",
                            summary = "人脸识别停留锁屏并长按唤出快捷方式时，一并联动解除应用锁（模块内开启即生效）",
                            checked = faceUnlockAppLock,
                            onCheckedChange = onFaceUnlockAppLock,
                        )
                        SwitchPreference(
                            title = "蓝牙解锁联动应用锁",
                            summary = "蓝牙或可信设备停留锁屏并长按唤出快捷方式时，一并联动解除应用锁（安全等级低于生物识别，请按需开启）",
                            checked = bleUnlockAppLock,
                            onCheckedChange = onBleUnlockAppLock,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    val selectedPanelExpandIdx = PANEL_EXPAND_ANIM_OPTIONS
                        .indexOfFirst { it.first == panelExpandAnimType }
                        .coerceAtLeast(0)
                    OverlayDropdownPreference(
                        title = "面板展开动画",
                        items = PANEL_EXPAND_ANIM_LABELS,
                        selectedIndex = selectedPanelExpandIdx,
                        onSelectedIndexChange = { onPanelExpandAnimType(PANEL_EXPAND_ANIM_OPTIONS[it].first) },
                    )
                    SliderPreference(
                        title = "面板展开动画时长",
                        summary = "快捷方式气泡展开的动画速度，0 ms 为无动画瞬显",
                        valueText = if (animDurationMs.toInt() <= 0) "瞬显 (0 ms)" else "${animDurationMs.toInt()} ms",
                        value = animDurationMs,
                        valueRange = 0f..500f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 150f, 320f, 500f),
                        onValueChange = onAnimDurationMs,
                    )
                    SliderPreference(
                        title = "面板展开错峰",
                        summary = "相邻快捷方式依次弹出的延迟",
                        valueText = "${panelExpandStaggerMs.toInt()} ms",
                        value = panelExpandStaggerMs,
                        valueRange = 0f..100f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 12f, 50f, 100f),
                        onValueChange = onPanelExpandStaggerMs,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    SwitchPreference(
                        title = "启用面板收起动画",
                        checked = dismissAnimEnabled,
                        onCheckedChange = onDismissAnimEnabled,
                    )
                    if (dismissAnimEnabled) {
                        val selectedPanelCollapseIdx = PANEL_COLLAPSE_ANIM_OPTIONS
                            .indexOfFirst { it.first == panelCollapseAnimType }
                            .coerceAtLeast(0)
                        OverlayDropdownPreference(
                            title = "面板收起动画",
                            items = PANEL_COLLAPSE_ANIM_LABELS,
                            selectedIndex = selectedPanelCollapseIdx,
                            onSelectedIndexChange = { onPanelCollapseAnimType(PANEL_COLLAPSE_ANIM_OPTIONS[it].first) },
                        )
                        SliderPreference(
                            title = "面板收起动画时长",
                            valueText = "${panelCollapseDurationMs.toInt()} ms",
                            value = panelCollapseDurationMs,
                            valueRange = 0f..400f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 120f, 250f, 400f),
                            onValueChange = onPanelCollapseDurationMs,
                        )
                        SliderPreference(
                            title = "面板收起错峰",
                            valueText = "${panelCollapseStaggerMs.toInt()} ms",
                            value = panelCollapseStaggerMs,
                            valueRange = 0f..100f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 25f, 50f, 100f),
                            onValueChange = onPanelCollapseStaggerMs,
                        )
                        if (panelCollapseAnimType == HyperOpenConfig.PANEL_COLLAPSE_SELECTED_POP) {
                            SliderPreference(
                                title = "选中项回弹倍率",
                                valueText = "${"%.2f".format(panelSelectedPopScale)}x",
                                value = panelSelectedPopScale,
                                valueRange = 1.05f..1.60f,
                                hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                showKeyPoints = true,
                                keyPoints = listOf(1.05f, 1.30f, 1.60f),
                                onValueChange = onPanelSelectedPopScale,
                            )
                        }
                    }
                }
            }

            // 文件夹动效
            item(key = "folder_motion_title") {
                CollapsibleSectionTitle(
                    title = "文件夹动效",
                    expanded = isOpen("folder_motion"),
                    onToggle = { toggle("folder_motion") },
                    summary = "${folderExpandAnimNameOf(folderChildExpandAnimType)} · ${folderChildExpandDurationMs.toInt()} ms · ${folderCollapseAnimNameOf(folderChildCollapseAnimType)}",
                )
            }
            if (isOpen("folder_motion")) item(key = "folder_motion_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    SliderPreference(
                        title = "文件夹悬停展开延迟",
                        summary = "手指滑到文件夹气泡上悬停多久展开二级子菜单",
                        valueText = "${folderHoverDelayMs.toInt()} ms",
                        value = folderHoverDelayMs,
                        valueRange = 100f..600f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(100f, 250f, 400f, 600f),
                        onValueChange = onFolderHoverDelayMs,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    val selectedFolderExpandIdx = FOLDER_EXPAND_ANIM_OPTIONS
                        .indexOfFirst { it.first == folderChildExpandAnimType }
                        .coerceAtLeast(0)
                    OverlayDropdownPreference(
                        title = "子项展开动画",
                        items = FOLDER_EXPAND_ANIM_LABELS,
                        selectedIndex = selectedFolderExpandIdx,
                        onSelectedIndexChange = { onFolderChildExpandAnimType(FOLDER_EXPAND_ANIM_OPTIONS[it].first) },
                    )
                    SliderPreference(
                        title = "子项展开动画时长",
                        valueText = "${folderChildExpandDurationMs.toInt()} ms",
                        value = folderChildExpandDurationMs,
                        valueRange = 0f..500f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 180f, 320f, 500f),
                        onValueChange = onFolderChildExpandDurationMs,
                    )
                    SliderPreference(
                        title = "子项展开错峰",
                        valueText = "${folderChildExpandStaggerMs.toInt()} ms",
                        value = folderChildExpandStaggerMs,
                        valueRange = 0f..100f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 15f, 50f, 100f),
                        onValueChange = onFolderChildExpandStaggerMs,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    val selectedFolderCollapseIdx = FOLDER_COLLAPSE_ANIM_OPTIONS
                        .indexOfFirst { it.first == folderChildCollapseAnimType }
                        .coerceAtLeast(0)
                    OverlayDropdownPreference(
                        title = "子项收起动画",
                        items = FOLDER_COLLAPSE_ANIM_LABELS,
                        selectedIndex = selectedFolderCollapseIdx,
                        onSelectedIndexChange = { onFolderChildCollapseAnimType(FOLDER_COLLAPSE_ANIM_OPTIONS[it].first) },
                    )
                    SliderPreference(
                        title = "子项收起动画时长",
                        valueText = "${folderChildCollapseDurationMs.toInt()} ms",
                        value = folderChildCollapseDurationMs,
                        valueRange = 0f..400f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 140f, 260f, 400f),
                        onValueChange = onFolderChildCollapseDurationMs,
                    )
                    SliderPreference(
                        title = "子项收起错峰",
                        valueText = "${folderChildCollapseStaggerMs.toInt()} ms",
                        value = folderChildCollapseStaggerMs,
                        valueRange = 0f..100f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 25f, 50f, 100f),
                        onValueChange = onFolderChildCollapseStaggerMs,
                    )
                    OverlayDropdownPreference(
                        title = "子项展开顺序",
                        items = FOLDER_ORDER_LABELS,
                        selectedIndex = folderChildOrderMode.coerceIn(0, FOLDER_ORDER_LABELS.lastIndex),
                        onSelectedIndexChange = onFolderChildOrderMode,
                    )
                    if (folderChildExpandAnimType == HyperOpenConfig.FOLDER_CHILD_EXPAND_FAN_SPRING ||
                        folderChildExpandAnimType == HyperOpenConfig.FOLDER_CHILD_EXPAND_WAVE
                    ) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        SliderPreference(
                            title = "子项起始缩放",
                            valueText = "${(folderChildStartScale * 100).toInt()}%",
                            value = folderChildStartScale * 100f,
                            valueRange = 5f..80f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(5f, 10f, 40f, 80f),
                            onValueChange = { onFolderChildStartScale(it / 100f) },
                        )
                        SliderPreference(
                            title = "子项弹性强度",
                            valueText = "${"%.2f".format(folderChildOvershoot)}",
                            value = folderChildOvershoot,
                            valueRange = 0f..2f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 1.2f, 2f),
                            onValueChange = onFolderChildOvershoot,
                        )
                    }
                }
            }
        }

        // Tab 2：外观
        if (selectedTab == 2) {
            // 材质与视觉
            item(key = "material_title") {
                CollapsibleSectionTitle(
                    title = "材质与视觉",
                    expanded = isOpen("material"),
                    onToggle = { toggle("material") },
                    summary = (if (materialStyle == HyperOpenConfig.MATERIAL_SOFT_GLASS) "柔光玻璃" else "高斯模糊") +
                        " · 全屏模糊 ${(fullscreenBlurMaskAlpha * 100).toInt()}%" +
                        if (layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK) "" else (if (showRegionBg) " · 底衬开" else " · 底衬关"),
                )
            }
            if (isOpen("material")) item(key = "material_card") {
                val softGlassSupported = remember {
                    io.github.qmryqmm.hyperopen.factory.HyperOSMaterialFactory.isSoftGlassSupported()
                }
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    RadioButtonPreference(
                        title = "柔光玻璃",
                        summary = if (softGlassSupported) {
                            "Soft Light Glass · 系统级桌面与系统界面光学"
                        } else {
                            "当前设备系统不支持原生柔光玻璃，已自动回退高斯模糊"
                        },
                        enabled = softGlassSupported,
                        selected = softGlassSupported && materialStyle == HyperOpenConfig.MATERIAL_SOFT_GLASS,
                        onClick = {
                            if (softGlassSupported) {
                                onMaterialStyle(HyperOpenConfig.MATERIAL_SOFT_GLASS)
                            }
                        },
                    )
                    RadioButtonPreference(
                        title = "高斯模糊",
                        summary = "Gaussian Blur",
                        selected = materialStyle == HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR,
                        onClick = { onMaterialStyle(HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR) },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                    if (materialStyle == HyperOpenConfig.MATERIAL_SOFT_GLASS) {
                        ArrowPreference(
                            title = "柔光玻璃参数微调",
                            summary = "系统默认值 · 光学折射 · 漫射雾度微调",
                            onClick = onOpenSoftGlassPage,
                        )
                    }
                    if (materialStyle == HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR) {
                        ArrowPreference(
                            title = "全局模糊材质调节",
                            summary = "统一调节模糊半径与压暗程度",
                            onClick = onOpenBlurMaterialPage,
                        )
                    }
                    SliderPreference(
                        title = "全屏模糊遮罩程度",
                        summary = "控制呼出面板时全屏背景高斯模糊强度",
                        valueText = "${(fullscreenBlurMaskAlpha * 100).toInt()} %",
                        value = fullscreenBlurMaskAlpha * 100f,
                        valueRange = 0f..100f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 50f, 100f),
                        onValueChange = { onFullscreenBlurMaskAlpha(it / 100f) },
                    )
                    SliderPreference(
                        title = "全屏遮罩压暗程度",
                        summary = "独立调节全屏背景黑色压暗遮罩深浅",
                        valueText = if (kotlin.math.round(fullscreenDimAlpha * 100f) <= 0.5f) "不压暗" else "${kotlin.math.round(fullscreenDimAlpha * 100f).toInt()} %",
                        value = fullscreenDimAlpha * 100f,
                        valueRange = 0f..100f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 45f, 100f),
                        onValueChange = { onFullscreenDimAlpha(it / 100f) },
                    )
                    if (layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK) {
                        SwitchPreference(
                            title = "显示图标显示区域底衬与边框",
                            summary = if (showRegionBg)
                                "当前显示毛玻璃底衬与圆形边框；关闭后屏上只保留图标"
                            else
                                "已关闭底衬与边框",
                            checked = showRegionBg,
                            onCheckedChange = onShowRegionBg,
                        )
                        if (showRegionBg) {
                            SwitchPreference(
                                title = "跟随全局材质",
                                summary = if (regionMaterialFollowGlobal) "使用全局模糊/压暗参数" else "使用本组件独立参数",
                                checked = regionMaterialFollowGlobal,
                                onCheckedChange = onRegionMaterialFollowGlobal,
                            )
                            if (!regionMaterialFollowGlobal) {
                                if (materialStyle == HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR) {
                                    SliderPreference(
                                        title = "图标显示区域背景模糊半径",
                                        summary = "结合高斯模糊与次表面散射渲染毛玻璃底盘",
                                        valueText = if (regionBlurRadius.toInt() == 0) "已关闭模糊" else "${regionBlurRadius.toInt()} dp",
                                        value = regionBlurRadius,
                                        valueRange = 0f..50f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(0f, 25f, 50f),
                                        onValueChange = onRegionBlurRadius,
                                    )
                                    SliderPreference(
                                        title = "图标显示区域背景压暗程度",
                                        summary = "在毛玻璃底盘之上叠加黑色压暗，提升图标对比度",
                                        valueText = if (kotlin.math.round(regionDimAlpha * 100f) <= 0.5f) "不压暗" else "${kotlin.math.round(regionDimAlpha * 100f).toInt()} %",
                                        value = regionDimAlpha * 100f,
                                        valueRange = 0f..100f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(0f, 50f, 100f),
                                        onValueChange = { onRegionDimAlpha(it / 100f) },
                                    )
                                } else {
                                    SliderPreference(
                                        title = "区域柔光磨砂浓度",
                                        summary = "控制本组件柔光玻璃的磨砂强度（同时影响模糊半径）",
                                        valueText = "${(regionGlassMatteAlpha * 100).toInt()}%",
                                        value = regionGlassMatteAlpha * 100f,
                                        valueRange = 5f..40f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(5f, 12f, 25f, 40f),
                                        onValueChange = { onRegionGlassMatteAlpha(it / 100f) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 顶部提示胶囊参数
            item(key = "header_pill_title") {
                CollapsibleSectionTitle(
                    title = "顶部提示胶囊",
                    expanded = isOpen("header_pill"),
                    onToggle = { toggle("header_pill") },
                    summary = (if (showHeaderPill) "已启用" else "已关闭") +
                        (if (showHeaderPill && showHeaderPillBg) " · 背景开" else "") +
                        (if (headerTextCentered) " · 居中" else " · 靠左"),
                )
            }
            if (isOpen("header_pill")) item(key = "header_pill_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    SwitchPreference(
                        title = "显示顶部提示文本",
                        summary = "展示当前选中的快捷方式标题与描述，顶部提示总开关",
                        checked = showHeaderPill,
                        onCheckedChange = onShowHeaderPill,
                    )
                    if (showHeaderPill) {
                        SwitchPreference(
                            title = "顶部提示水平居中",
                            summary = "关闭后顶部提示胶囊将靠左对齐展示",
                            checked = headerTextCentered,
                            onCheckedChange = onHeaderTextCentered,
                        )
                        SliderPreference(
                            title = "顶部提示高低位置",
                            summary = "调节顶部提示胶囊距离屏幕顶部的垂直高度",
                            valueText = "${headerTopMargin.toInt()} dp",
                            value = headerTopMargin,
                            valueRange = 24f..360f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(24f, 100f, 200f, 360f),
                            onValueChange = onHeaderTopMargin,
                        )
                        SliderPreference(
                            title = "主标题文字大小",
                            valueText = "${kotlin.math.round(headerTitleSize).toInt().coerceIn(12, 26)} sp",
                            value = kotlin.math.round(headerTitleSize).coerceIn(12f, 26f),
                            valueRange = 12f..26f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(12f, 17f, 22f, 26f),
                            onValueChange = { onHeaderTitleSize(kotlin.math.round(it).coerceIn(12f, 26f)) },
                        )
                        SliderPreference(
                            title = "副标题文字大小",
                            valueText = "${kotlin.math.round(headerSubtitleSize).toInt().coerceIn(9, 18)} sp",
                            value = kotlin.math.round(headerSubtitleSize).coerceIn(9f, 18f),
                            valueRange = 9f..18f,
                            steps = 8,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            onValueChange = { onHeaderSubtitleSize(kotlin.math.round(it).coerceIn(9f, 18f)) },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        CardSectionCaption("全局文字版式与智能色彩（未单独指定的项均生效）")
                        SwitchPreference(
                            title = "默认显示提示标题",
                            summary = "未单独设置的快捷方式，选中时默认在胶囊内展示主标题",
                            checked = defaultShowHintTitle,
                            onCheckedChange = onDefaultShowHintTitle,
                        )
                        SwitchPreference(
                            title = "默认显示提示副标题",
                            summary = "未单独设置的快捷方式，选中时默认在胶囊内展示副标题描述",
                            checked = defaultShowHintSubtitle,
                            onCheckedChange = onDefaultShowHintSubtitle,
                        )
                        val selectedHintColorIdx = HINT_COLOR_MODE_OPTIONS
                            .indexOfFirst { it.first == globalHintColorMode }
                            .coerceAtLeast(0)
                        OverlaySpinnerPreference(
                            title = "全局提示文字颜色",
                            summary = HINT_COLOR_MODE_OPTIONS[selectedHintColorIdx].second.summary,
                            items = HINT_COLOR_MODE_ITEMS,
                            selectedIndex = selectedHintColorIdx,
                            onSelectedIndexChange = { onGlobalHintColorMode(HINT_COLOR_MODE_OPTIONS[it].first) },
                        )
                        val roundedStroke = kotlin.math.round(defaultHintTextStroke).toInt().coerceIn(0, 4)
                        SliderPreference(
                            title = "全局文字描边宽度",
                            summary = "为提示文字添加深色描边，提升在浅色或复杂壁纸上的清晰度",
                            valueText = if (roundedStroke <= 0) "无描边" else "$roundedStroke dp",
                            value = roundedStroke.toFloat(),
                            valueRange = 0f..4f,
                            steps = 3,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            onValueChange = { onDefaultHintTextStroke(kotlin.math.round(it).toInt().coerceIn(0, 4).toFloat()) },
                        )
                        SliderPreference(
                            title = "全局文字投影柔光",
                            summary = "调节文字黑色柔光阴影立体感",
                            valueText = if (defaultHintTextShadow.toInt() <= 0) "无投影" else "${defaultHintTextShadow.toInt()} %",
                            value = defaultHintTextShadow,
                            valueRange = 0f..100f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 25f, 50f, 75f, 100f),
                            onValueChange = onDefaultHintTextShadow,
                        )
                        SliderPreference(
                            title = "全局标题字重",
                            summary = when (defaultHintTextWeight) {
                                0 -> "细体 (Light)"
                                1 -> "常规 (Regular)"
                                2 -> "中粗 (Medium)"
                                else -> "粗体 (Bold)"
                            },
                            valueText = when (defaultHintTextWeight) {
                                0 -> "Light"
                                1 -> "Regular"
                                2 -> "Medium"
                                else -> "Bold"
                            },
                            value = defaultHintTextWeight.toFloat().coerceIn(0f, 3f),
                            valueRange = 0f..3f,
                            steps = 2,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            onValueChange = { onDefaultHintTextWeight(kotlin.math.round(it).toInt().coerceIn(0, 3)) },
                        )
                        SliderPreference(
                            title = "全局文字字间距",
                            valueText = java.lang.String.format(java.util.Locale.US, "%.2f em", defaultHintTextLetterSpacing * 0.05f),
                            value = defaultHintTextLetterSpacing,
                            valueRange = -2f..6f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(-2f, 0f, 2f, 4f, 6f),
                            onValueChange = onDefaultHintTextLetterSpacing,
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        SwitchPreference(
                            title = "显示顶部提示胶囊背景",
                            checked = showHeaderPillBg,
                            onCheckedChange = onShowHeaderPillBg,
                        )
                        if (showHeaderPillBg) {
                            SwitchPreference(
                                title = "跟随全局材质",
                                summary = if (headerMaterialFollowGlobal) "使用全局模糊/压暗参数" else "使用本组件独立参数",
                                checked = headerMaterialFollowGlobal,
                                onCheckedChange = onHeaderMaterialFollowGlobal,
                            )
                            if (!headerMaterialFollowGlobal) {
                                if (materialStyle == HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR) {
                                    SliderPreference(
                                        title = "顶部提示背景模糊程度",
                                        summary = "独立调节顶部胶囊背景毛玻璃模糊半径",
                                        valueText = if (headerBlurRadius.toInt() == 0) "已关闭模糊" else "${headerBlurRadius.toInt()} dp",
                                        value = headerBlurRadius,
                                        valueRange = 0f..50f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(0f, 25f, 50f),
                                        onValueChange = onHeaderBlurRadius,
                                    )
                                    SliderPreference(
                                        title = "顶部提示背景压暗程度",
                                        summary = "在胶囊毛玻璃背景之上叠加黑色压暗",
                                        valueText = if (kotlin.math.round(headerDimAlpha * 100f) <= 0.5f) "不压暗" else "${kotlin.math.round(headerDimAlpha * 100f).toInt()} %",
                                        value = headerDimAlpha * 100f,
                                        valueRange = 0f..100f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(0f, 50f, 100f),
                                        onValueChange = { onHeaderDimAlpha(it / 100f) },
                                    )
                                } else {
                                    SliderPreference(
                                        title = "胶囊柔光磨砂浓度",
                                        summary = "控制本组件柔光玻璃的磨砂强度（同时影响模糊半径）",
                                        valueText = "${(headerGlassMatteAlpha * 100).toInt()}%",
                                        value = headerGlassMatteAlpha * 100f,
                                        valueRange = 5f..40f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(5f, 12f, 25f, 40f),
                                        onValueChange = { onHeaderGlassMatteAlpha(it / 100f) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Tab 3：图标
        if (selectedTab == 3) {
            // 图标与物理动力学
            item(key = "icon_title") {
                CollapsibleSectionTitle(
                    title = "图标与物理动力学",
                    expanded = isOpen("icon"),
                    onToggle = { toggle("icon") },
                    summary = "尺寸 ${iconSize.toInt()} dp · 圆角 ${iconCornerRadius.toInt()}% · 放大 ${"%.2f".format(maxScale)}x",
                )
            }
            if (isOpen("icon")) item(key = "icon_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    SliderPreference(
                        title = "图标基础尺寸",
                        valueText = "${iconSize.toInt()} dp",
                        value = iconSize,
                        valueRange = 40f..80f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(40f, 60f, 80f),
                        onValueChange = onIconSize,
                    )
                    SliderPreference(
                        title = "图标圆角比例",
                        summary = "调节图标与气泡圆角弧度（50% 为正圆形，0% 为直角矩形）",
                        valueText = when {
                            iconCornerRadius.toInt() >= 50 -> "正圆 (50 %)"
                            iconCornerRadius.toInt() <= 0 -> "直角 (0 %)"
                            else -> "${iconCornerRadius.toInt()} %"
                        },
                        value = iconCornerRadius,
                        valueRange = 0f..50f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 22f, 35f, 50f),
                        onValueChange = onIconCornerRadius,
                    )
                    SliderPreference(
                        title = "图标常态透明度",
                        valueText = "${(iconAlpha * 100).toInt()} %",
                        value = iconAlpha * 100f,
                        valueRange = 0f..100f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 50f, 100f),
                        onValueChange = { onIconAlpha(it / 100f) },
                    )
                    SliderPreference(
                        title = "鱼眼放大时透明度",
                        summary = "手指划过选中/放大目标图标时的动态透明度（全布局通用）",
                        valueText = "${(fisheyeZoomAlpha * 100).toInt()} %",
                        value = fisheyeZoomAlpha * 100f,
                        valueRange = 0f..100f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 50f, 100f),
                        onValueChange = { onFisheyeZoomAlpha(it / 100f) },
                    )
                    SliderPreference(
                        title = "鱼眼放大时其他图标透明度",
                        summary = "手指划过放大目标图标时，其余未选中图标的动态透明度",
                        valueText = "${(fisheyeOtherAlpha * 100).toInt()} %",
                        value = fisheyeOtherAlpha * 100f,
                        valueRange = 0f..100f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(0f, 50f, 100f),
                        onValueChange = { onFisheyeOtherAlpha(it / 100f) },
                    )
                    SliderPreference(
                        title = "鱼眼最大放大倍率",
                        summary = "手指命中图标的最终放大倍率，所有布局统一生效，不再叠加其他倍率",
                        valueText = "%.2f x".format(maxScale),
                        value = maxScale,
                        valueRange = 1.10f..2.00f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(1.10f, 1.35f, 1.60f, 2.00f),
                        onValueChange = onMaxScale,
                    )
                    SliderPreference(
                        title = "感应辐射范围",
                        summary = "鱼眼衰减半径：离手指多远开始放大，超出后回到常态；调小可只放大命中图标",
                        valueText = "${influenceRadius.toInt()} dp",
                        value = influenceRadius,
                        valueRange = 60f..200f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        showKeyPoints = true,
                        keyPoints = listOf(60f, 70f, 120f, 200f),
                        onValueChange = onInfluenceRadius,
                    )
                }
            }

            // 气泡与动效
            item(key = "bubble_title") {
                CollapsibleSectionTitle(
                    title = "气泡与动效",
                    expanded = isOpen("bubble"),
                    onToggle = { toggle("bubble") },
                    summary = if (!showBubbleBg) {
                        "已关闭（仅显示图标）"
                    } else {
                        val padDesc = if (bubblePaddingPercent.toInt() <= 0) "贴合图标 (0%)" else "留白 ${bubblePaddingPercent.toInt()}%"
                        when {
                            bubbleMaterialFollowGlobal -> "$padDesc · 跟随全局材质"
                            materialStyle == HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR ->
                                "$padDesc · 模糊 ${bubbleBlurRadius.toInt()} dp · 压暗 ${(bubbleDimAlpha * 100).toInt()}%"
                            else -> "$padDesc · 磨砂 ${(bubbleGlassMatteAlpha * 100).toInt()}%"
                        }
                    },
                )
            }
            if (isOpen("bubble")) item(key = "bubble_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    SwitchPreference(
                        title = "启用图标气泡材质",
                        summary = if (showBubbleBg)
                            "为图标渲染柔光玻璃 / 高斯模糊与光学边框；留白 0% 时直接贴合图标本体"
                        else
                            "已关闭底衬、模糊与压暗，仅显示图标",
                        checked = showBubbleBg,
                        onCheckedChange = onShowBubbleBg,
                    )
                    if (showBubbleBg) {
                        SliderPreference(
                            title = "气泡内部留白比例",
                            summary = "图标与材质边缘的空隙；0% 时无外圈留白，材质直接贴合图标本体",
                            valueText = "${bubblePaddingPercent.toInt()} %",
                            value = bubblePaddingPercent,
                            valueRange = 0f..40f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 10f, 20f, 40f),
                            onValueChange = onBubblePaddingPercent,
                        )
                        SwitchPreference(
                            title = "跟随全局材质",
                            summary = if (bubbleMaterialFollowGlobal) "使用全局模糊/压暗参数" else "使用本组件独立参数",
                            checked = bubbleMaterialFollowGlobal,
                            onCheckedChange = onBubbleMaterialFollowGlobal,
                        )
                        if (!bubbleMaterialFollowGlobal) {
                            if (materialStyle == HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR) {
                                SliderPreference(
                                    title = "气泡背景模糊半径",
                                    summary = "与图标显示区域底衬统一的高斯模糊毛玻璃样式",
                                    valueText = if (bubbleBlurRadius.toInt() == 0) "已关闭模糊" else "${bubbleBlurRadius.toInt()} dp",
                                    value = bubbleBlurRadius,
                                    valueRange = 0f..50f,
                                    hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                    showKeyPoints = true,
                                    keyPoints = listOf(0f, 25f, 50f),
                                    onValueChange = onBubbleBlurRadius,
                                )
                                SliderPreference(
                                    title = "气泡背景压暗程度",
                                    summary = "在每个图标气泡的毛玻璃底衬之上叠加黑色压暗",
                                    valueText = if (kotlin.math.round(bubbleDimAlpha * 100f) <= 0.5f) "不压暗" else "${kotlin.math.round(bubbleDimAlpha * 100f).toInt()} %",
                                    value = bubbleDimAlpha * 100f,
                                    valueRange = 0f..100f,
                                    hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                    showKeyPoints = true,
                                    keyPoints = listOf(0f, 50f, 100f),
                                    onValueChange = { onBubbleDimAlpha(it / 100f) },
                                )
                            } else {
                                SliderPreference(
                                    title = "气泡柔光磨砂浓度",
                                    summary = "控制本组件柔光玻璃的磨砂强度（同时影响模糊半径）",
                                    valueText = "${(bubbleGlassMatteAlpha * 100).toInt()}%",
                                    value = bubbleGlassMatteAlpha * 100f,
                                    valueRange = 5f..40f,
                                    hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                    showKeyPoints = true,
                                    keyPoints = listOf(5f, 12f, 25f, 40f),
                                    onValueChange = { onBubbleGlassMatteAlpha(it / 100f) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Tab 4：震动
        if (selectedTab == 4) {
            // 进入面板震动
            item(key = "haptic_expand_title") {
                CollapsibleSectionTitle(
                    title = "进入面板震动",
                    expanded = isOpen("haptic_expand"),
                    onToggle = { toggle("haptic_expand") },
                    summary = (if (hapticEnabled) hapticModeNameOf(hapticMode) else "已关闭") +
                        (if (hapticMode != HyperOpenConfig.HAPTIC_MODE_STOCK) " · 强度 ${(hapticStrength / 255f * 100).toInt()}%" else ""),
                )
            }
            if (isOpen("haptic_expand")) item(key = "haptic_expand_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    SwitchPreference(
                        title = "开启进入面板震动",
                        summary = "长按指纹完成、快捷方式面板完全展开时触发",
                        checked = hapticEnabled,
                        onCheckedChange = {
                            onHapticEnabled(it)
                            if (it) triggerSampleHaptic(enabled = true)
                        },
                    )
                    if (hapticEnabled) {
                        RadioButtonPreference(
                            title = "系统原生触感 (HyperOS Stock)",
                            summary = "调用澎湃OS原生线性马达波形库,震动强度跟随系统",
                            selected = hapticMode == HyperOpenConfig.HAPTIC_MODE_STOCK,
                            onClick = {
                                onHapticMode(HyperOpenConfig.HAPTIC_MODE_STOCK)
                                triggerSampleHaptic(mode = HyperOpenConfig.HAPTIC_MODE_STOCK)
                            },
                        )
                        RadioButtonPreference(
                            title = "清脆短震 (Tick)",
                            summary = "轻快短促的微动点按手感",
                            selected = hapticMode == HyperOpenConfig.HAPTIC_MODE_TICK,
                            onClick = {
                                onHapticMode(HyperOpenConfig.HAPTIC_MODE_TICK)
                                triggerSampleHaptic(mode = HyperOpenConfig.HAPTIC_MODE_TICK)
                            },
                        )
                        RadioButtonPreference(
                            title = "标准点按 (Click)",
                            summary = "扎实均衡的系统级确认震感",
                            selected = hapticMode == HyperOpenConfig.HAPTIC_MODE_CLICK,
                            onClick = {
                                onHapticMode(HyperOpenConfig.HAPTIC_MODE_CLICK)
                                triggerSampleHaptic(mode = HyperOpenConfig.HAPTIC_MODE_CLICK)
                            },
                        )
                        RadioButtonPreference(
                            title = "浑厚重按 (Heavy)",
                            summary = "深沉有力的重击触感反馈",
                            selected = hapticMode == HyperOpenConfig.HAPTIC_MODE_HEAVY,
                            onClick = {
                                onHapticMode(HyperOpenConfig.HAPTIC_MODE_HEAVY)
                                triggerSampleHaptic(mode = HyperOpenConfig.HAPTIC_MODE_HEAVY)
                            },
                        )
                        RadioButtonPreference(
                            title = "双脉冲震动 (Double)",
                            summary = "连续两次轻快短脉冲反馈",
                            selected = hapticMode == HyperOpenConfig.HAPTIC_MODE_DOUBLE,
                            onClick = {
                                onHapticMode(HyperOpenConfig.HAPTIC_MODE_DOUBLE)
                                triggerSampleHaptic(mode = HyperOpenConfig.HAPTIC_MODE_DOUBLE)
                            },
                        )
                        RadioButtonPreference(
                            title = "自定义时长脉冲",
                            summary = "自由设定单次震动脉冲持续毫秒数与振幅",
                            selected = hapticMode == HyperOpenConfig.HAPTIC_MODE_CUSTOM,
                            onClick = {
                                onHapticMode(HyperOpenConfig.HAPTIC_MODE_CUSTOM)
                                triggerSampleHaptic(mode = HyperOpenConfig.HAPTIC_MODE_CUSTOM)
                            },
                        )
                        if (hapticMode == HyperOpenConfig.HAPTIC_MODE_CUSTOM) {
                            SliderPreference(
                                title = "自定义震动持续时长",
                                valueText = "${hapticDurationMs.toInt()} ms",
                                value = hapticDurationMs,
                                valueRange = 4f..80f,
                                hapticEffect = SliderDefaults.SliderHapticEffect.None,
                                showKeyPoints = true,
                                keyPoints = listOf(4f, 24f, 50f, 80f),
                                onValueChange = {
                                    onHapticDurationMs(it)
                                    triggerSampleHaptic(durationMs = it.toInt())
                                },
                            )
                        }
                        if (hapticMode != HyperOpenConfig.HAPTIC_MODE_STOCK) {
                            SliderPreference(
                                title = "震动强度",
                                summary = "调节马达脉冲振幅强弱",
                                valueText = "${
                                    ((hapticStrength / 255f) * 100).toInt().coerceIn(1, 100)
                                } % (${hapticStrength.toInt()})",
                                value = hapticStrength,
                                valueRange = 1f..255f,
                                hapticEffect = SliderDefaults.SliderHapticEffect.None,
                                showKeyPoints = true,
                                keyPoints = listOf(1f, 140f, 255f),
                                onValueChange = {
                                    onHapticStrength(it)
                                    triggerSampleHaptic(strength = it.toInt())
                                },
                            )
                        }

                        if (hapticMode == HyperOpenConfig.HAPTIC_MODE_DOUBLE) {
                            SliderPreference(
                                title = "双脉冲间隔时间",
                                summary = "调节两次敲击脉冲之间的停顿间隔",
                                valueText = "${hapticDoubleGapMs.toInt()} ms",
                                value = hapticDoubleGapMs,
                                valueRange = 10f..60f,
                                hapticEffect = SliderDefaults.SliderHapticEffect.None,
                                showKeyPoints = true,
                                keyPoints = listOf(10f, 28f, 60f),
                                onValueChange = {
                                    onHapticDoubleGapMs(it)
                                    triggerSampleHaptic(doubleGap = it.toInt())
                                },
                            )
                        }

                        if (hapticMode != HyperOpenConfig.HAPTIC_MODE_STOCK &&
                            hapticMode != HyperOpenConfig.HAPTIC_MODE_DOUBLE
                        ) {
                            SwitchPreference(
                                title = "反向制动脉冲 (Brake Pulse)",
                                summary = "在主震动末尾施加反向制动微脉冲",
                                checked = hapticBrakePulse,
                                onCheckedChange = {
                                    onHapticBrakePulse(it)
                                    triggerSampleHaptic(brake = it)
                                },
                            )
                        }

                        if (hapticMode == HyperOpenConfig.HAPTIC_MODE_STOCK) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                            CardSectionCaption("系统线性马达波形库选择")
                            RadioButtonPreference(
                                title = "长按回弹波形 (long_press)",
                                summary = "系统默认波形，带有充沛饱满的阻尼吸附感",
                                selected = hapticStockWaveExpand == HyperOpenConfig.HAPTIC_STOCK_WAVE_LONG_PRESS,
                                onClick = {
                                    onHapticStockWaveExpand(HyperOpenConfig.HAPTIC_STOCK_WAVE_LONG_PRESS)
                                    triggerSampleHaptic(
                                        mode = HyperOpenConfig.HAPTIC_MODE_STOCK,
                                        stockWave = HyperOpenConfig.HAPTIC_STOCK_WAVE_LONG_PRESS
                                    )
                                },
                            )
                            RadioButtonPreference(
                                title = "网格微动波形 (mesh_normal)",
                                summary = "紧凑细腻的高频颗粒感，轻巧利落",
                                selected = hapticStockWaveExpand == HyperOpenConfig.HAPTIC_STOCK_WAVE_MESH_NORMAL,
                                onClick = {
                                    onHapticStockWaveExpand(HyperOpenConfig.HAPTIC_STOCK_WAVE_MESH_NORMAL)
                                    triggerSampleHaptic(
                                        mode = HyperOpenConfig.HAPTIC_MODE_STOCK,
                                        stockWave = HyperOpenConfig.HAPTIC_STOCK_WAVE_MESH_NORMAL
                                    )
                                },
                            )
                            RadioButtonPreference(
                                title = "轻触弹击波形 (flick)",
                                summary = "如同物理拨动开关的微弹质感",
                                selected = hapticStockWaveExpand == HyperOpenConfig.HAPTIC_STOCK_WAVE_FLICK,
                                onClick = {
                                    onHapticStockWaveExpand(HyperOpenConfig.HAPTIC_STOCK_WAVE_FLICK)
                                    triggerSampleHaptic(
                                        mode = HyperOpenConfig.HAPTIC_MODE_STOCK,
                                        stockWave = HyperOpenConfig.HAPTIC_STOCK_WAVE_FLICK
                                    )
                                },
                            )
                            RadioButtonPreference(
                                title = "气泡轻爆波形 (pop)",
                                summary = "柔和轻快的微泡破裂声学振动",
                                selected = hapticStockWaveExpand == HyperOpenConfig.HAPTIC_STOCK_WAVE_POP,
                                onClick = {
                                    onHapticStockWaveExpand(HyperOpenConfig.HAPTIC_STOCK_WAVE_POP)
                                    triggerSampleHaptic(
                                        mode = HyperOpenConfig.HAPTIC_MODE_STOCK,
                                        stockWave = HyperOpenConfig.HAPTIC_STOCK_WAVE_POP
                                    )
                                },
                            )
                        }
                    }
                }
            }

            // 滑动选择震动
            item(key = "haptic_slide_title") {
                CollapsibleSectionTitle(
                    title = "滑动选择震动",
                    expanded = isOpen("haptic_slide"),
                    onToggle = { toggle("haptic_slide") },
                    summary = (if (hapticSlideEnabled) hapticModeNameOf(hapticSlideMode) else "已关闭") +
                        (if (hapticSlideMode != HyperOpenConfig.HAPTIC_MODE_STOCK) " · 强度 ${(hapticSlideStrength / 255f * 100).toInt()}%" else ""),
                )
            }
            if (isOpen("haptic_slide")) item(key = "haptic_slide_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    SwitchPreference(
                        title = "开启滑动选择震动",
                        summary = "手指在各个图标间滑动吸附时提供独立震动反馈",
                        checked = hapticSlideEnabled,
                        onCheckedChange = {
                            onHapticSlideEnabled(it)
                            if (it) triggerSampleHaptic(isSlide = true, enabled = true)
                        },
                    )
                    if (hapticSlideEnabled) {
                        RadioButtonPreference(
                            title = "系统原生触感 (HyperOS Stock)",
                            summary = "调用澎湃OS原生线性马达波形库,震动强度跟随系统",
                            selected = hapticSlideMode == HyperOpenConfig.HAPTIC_MODE_STOCK,
                            onClick = {
                                onHapticSlideMode(HyperOpenConfig.HAPTIC_MODE_STOCK)
                                triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_STOCK)
                            },
                        )
                        RadioButtonPreference(
                            title = "清脆短震 (Tick)",
                            summary = "极短促微动吸附手感",
                            selected = hapticSlideMode == HyperOpenConfig.HAPTIC_MODE_TICK,
                            onClick = {
                                onHapticSlideMode(HyperOpenConfig.HAPTIC_MODE_TICK)
                                triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_TICK)
                            },
                        )
                        RadioButtonPreference(
                            title = "标准点按 (Click)",
                            summary = "稳健确认感",
                            selected = hapticSlideMode == HyperOpenConfig.HAPTIC_MODE_CLICK,
                            onClick = {
                                onHapticSlideMode(HyperOpenConfig.HAPTIC_MODE_CLICK)
                                triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_CLICK)
                            },
                        )
                        RadioButtonPreference(
                            title = "双脉冲震动 (Double)",
                            summary = "两次轻快微震",
                            selected = hapticSlideMode == HyperOpenConfig.HAPTIC_MODE_DOUBLE,
                            onClick = {
                                onHapticSlideMode(HyperOpenConfig.HAPTIC_MODE_DOUBLE)
                                triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_DOUBLE)
                            },
                        )
                        RadioButtonPreference(
                            title = "自定义时长脉冲",
                            summary = "自由设定滑动吸附时长",
                            selected = hapticSlideMode == HyperOpenConfig.HAPTIC_MODE_CUSTOM,
                            onClick = {
                                onHapticSlideMode(HyperOpenConfig.HAPTIC_MODE_CUSTOM)
                                triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_CUSTOM)
                            },
                        )

                        if (hapticSlideMode != HyperOpenConfig.HAPTIC_MODE_STOCK) {
                            SliderPreference(
                                title = "震动强度",
                                summary = "调节滑动选择图标时的振幅强弱",
                                valueText = "${((hapticSlideStrength / 255f) * 100).toInt().coerceIn(1, 100)} % (${hapticSlideStrength.toInt()})",
                                value = hapticSlideStrength,
                                valueRange = 1f..255f,
                                hapticEffect = SliderDefaults.SliderHapticEffect.None,
                                showKeyPoints = true,
                                keyPoints = listOf(1f, 100f, 255f),
                                onValueChange = {
                                    onHapticSlideStrength(it)
                                    triggerSampleHaptic(isSlide = true, strength = it.toInt())
                                },
                            )
                        }

                        if (hapticSlideMode == HyperOpenConfig.HAPTIC_MODE_CUSTOM) {
                            SliderPreference(
                                title = "自定义震动持续时长",
                                valueText = "${hapticSlideDurationMs.toInt()} ms",
                                value = hapticSlideDurationMs,
                                valueRange = 4f..80f,
                                hapticEffect = SliderDefaults.SliderHapticEffect.None,
                                showKeyPoints = true,
                                keyPoints = listOf(4f, 12f, 40f, 80f),
                                onValueChange = {
                                    onHapticSlideDurationMs(it)
                                    triggerSampleHaptic(isSlide = true, slideDur = it.toInt())
                                },
                            )
                        }

                        if (hapticSlideMode == HyperOpenConfig.HAPTIC_MODE_DOUBLE) {
                            SliderPreference(
                                title = "双脉冲间隔时间",
                                summary = "调节两次敲击脉冲之间的停顿间隔",
                                valueText = "${hapticSlideDoubleGapMs.toInt()} ms",
                                value = hapticSlideDoubleGapMs,
                                valueRange = 10f..60f,
                                hapticEffect = SliderDefaults.SliderHapticEffect.None,
                                showKeyPoints = true,
                                keyPoints = listOf(10f, 28f, 60f),
                                onValueChange = {
                                    onHapticSlideDoubleGapMs(it)
                                    triggerSampleHaptic(isSlide = true, slideDoubleGap = it.toInt())
                                },
                            )
                        }

                        if (hapticSlideMode != HyperOpenConfig.HAPTIC_MODE_STOCK &&
                            hapticSlideMode != HyperOpenConfig.HAPTIC_MODE_DOUBLE
                        ) {
                            SwitchPreference(
                                title = "反向制动脉冲 (Brake Pulse)",
                                summary = "在主震动末尾施加反向制动微脉冲",
                                checked = hapticSlideBrakePulse,
                                onCheckedChange = {
                                    onHapticSlideBrakePulse(it)
                                    triggerSampleHaptic(isSlide = true, slideBrake = it)
                                },
                            )
                        }

                        if (hapticSlideMode == HyperOpenConfig.HAPTIC_MODE_STOCK) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                            CardSectionCaption("系统线性马达波形库选择")
                            RadioButtonPreference(
                                title = "长按回弹波形 (long_press)",
                                summary = "系统默认波形，带有充沛饱满的阻尼吸附感",
                                selected = hapticStockWaveSlide == HyperOpenConfig.HAPTIC_STOCK_WAVE_LONG_PRESS,
                                onClick = {
                                    onHapticStockWaveSlide(HyperOpenConfig.HAPTIC_STOCK_WAVE_LONG_PRESS)
                                    triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_STOCK, slideWave = HyperOpenConfig.HAPTIC_STOCK_WAVE_LONG_PRESS)
                                },
                            )
                            RadioButtonPreference(
                                title = "网格微动 (mesh_normal)",
                                summary = "齿轮滚珠质感",
                                selected = hapticStockWaveSlide == HyperOpenConfig.HAPTIC_STOCK_WAVE_MESH_NORMAL,
                                onClick = {
                                    onHapticStockWaveSlide(HyperOpenConfig.HAPTIC_STOCK_WAVE_MESH_NORMAL)
                                    triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_STOCK, slideWave = HyperOpenConfig.HAPTIC_STOCK_WAVE_MESH_NORMAL)
                                },
                            )
                            RadioButtonPreference(
                                title = "轻触弹击 (flick)",
                                summary = "轻拨微弹质感",
                                selected = hapticStockWaveSlide == HyperOpenConfig.HAPTIC_STOCK_WAVE_FLICK,
                                onClick = {
                                    onHapticStockWaveSlide(HyperOpenConfig.HAPTIC_STOCK_WAVE_FLICK)
                                    triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_STOCK, slideWave = HyperOpenConfig.HAPTIC_STOCK_WAVE_FLICK)
                                },
                            )
                            RadioButtonPreference(
                                title = "气泡轻爆 (pop)",
                                summary = "轻柔微弹质感",
                                selected = hapticStockWaveSlide == HyperOpenConfig.HAPTIC_STOCK_WAVE_POP,
                                onClick = {
                                    onHapticStockWaveSlide(HyperOpenConfig.HAPTIC_STOCK_WAVE_POP)
                                    triggerSampleHaptic(isSlide = true, slideMode = HyperOpenConfig.HAPTIC_MODE_STOCK, slideWave = HyperOpenConfig.HAPTIC_STOCK_WAVE_POP)
                                },
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
