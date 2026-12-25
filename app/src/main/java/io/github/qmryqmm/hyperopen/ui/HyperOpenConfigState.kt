package io.github.qmryqmm.hyperopen.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.layout.LayoutCapacity
import io.github.qmryqmm.hyperopen.model.ShortcutItem
import io.github.qmryqmm.hyperopen.ui.pages.FolderLayoutSettings
import io.github.qmryqmm.hyperopen.ui.pages.FolderMotionSettings
import io.github.qmryqmm.hyperopen.ui.pages.HapticSettings
import io.github.qmryqmm.hyperopen.ui.pages.HeaderHintSettings
import io.github.qmryqmm.hyperopen.ui.pages.MaterialSurfaceSettings
import io.github.qmryqmm.hyperopen.ui.pages.PanelMotionSettings

/**
 * [HyperOpenApp] 的配置镜像状态容器：
 * 统一持有约 125 项可编辑参数的 Compose 响应式状态及 [shortcuts] 列表，
 * 并以单一数据源提供状态写回（[writeParamsTo] / [writeAppUiPrefsTo]）、状态加载（[applyFrom]）、
 * 预览构建（[buildLivePreviewConfig] / [rememberBubblePreviewConfig]）及设置分组组装器。
 */
internal class HyperOpenConfigState(
    initialConfig: HyperOpenConfig,
    val softGlassSupported: Boolean,
) {
    var materialStyle by mutableStateOf(
        if (!softGlassSupported || initialConfig.materialStyle == HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR) {
            HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR
        } else {
            HyperOpenConfig.MATERIAL_SOFT_GLASS
        }
    )
    var offsetY by mutableFloatStateOf(initialConfig.offsetY.toFloat())
    var regionDiameter by mutableFloatStateOf(initialConfig.regionDiameter.toFloat())
    var showRegionBg by mutableStateOf(initialConfig.showRegionBg)
    var showHeaderPill by mutableStateOf(initialConfig.showHeaderPill)
    var showHeaderPillBg by mutableStateOf(initialConfig.showHeaderPillBg)
    var headerTopMargin by mutableFloatStateOf(initialConfig.headerTopMargin.toFloat())
    var headerTitleSize by mutableFloatStateOf(initialConfig.headerTitleSize.toFloat())
    var headerSubtitleSize by mutableFloatStateOf(initialConfig.headerSubtitleSize.toFloat())
    var headerBlurRadius by mutableFloatStateOf(initialConfig.headerBlurRadius.toFloat())
    var headerTextCentered by mutableStateOf(initialConfig.headerTextCentered)
    var iconSize by mutableFloatStateOf(initialConfig.iconSize.toFloat())
    var maxScale by mutableFloatStateOf(initialConfig.maxScale)
    var influenceRadius by mutableFloatStateOf(initialConfig.influenceRadius.toFloat())
    var iconAlpha by mutableFloatStateOf(initialConfig.iconAlpha)
    var fisheyeZoomAlpha by mutableFloatStateOf(initialConfig.fisheyeZoomAlpha)
    var fisheyeOtherAlpha by mutableFloatStateOf(initialConfig.fisheyeOtherAlpha)
    var iconCornerRadius by mutableFloatStateOf(initialConfig.iconCornerRadius.toFloat())
    var fullscreenBlurMaskAlpha by mutableFloatStateOf(initialConfig.fullscreenBlurMaskAlpha)
    var fullscreenDimAlpha by mutableFloatStateOf(initialConfig.fullscreenDimAlpha)
    var headerDimAlpha by mutableFloatStateOf(initialConfig.headerDimAlpha)
    var regionDimAlpha by mutableFloatStateOf(initialConfig.regionDimAlpha)
    var bubbleDimAlpha by mutableFloatStateOf(initialConfig.bubbleDimAlpha)
    var showDelayMs by mutableFloatStateOf(initialConfig.showDelayMs.toFloat())
    var disableSystemEnterAnim by mutableStateOf(initialConfig.disableSystemEnterAnim)
    var faceUnlockQuickOpen by mutableStateOf(initialConfig.faceUnlockQuickOpen)
    var bleUnlockQuickOpen by mutableStateOf(initialConfig.bleUnlockQuickOpen)
    var disableBleUnlockToast by mutableStateOf(initialConfig.disableBleUnlockToast)
    var fingerprintUnlockAppLock by mutableStateOf(initialConfig.fingerprintUnlockAppLock)
    var faceUnlockAppLock by mutableStateOf(initialConfig.faceUnlockAppLock)
    var bleUnlockAppLock by mutableStateOf(initialConfig.bleUnlockAppLock)
    var hapticEnabled by mutableStateOf(initialConfig.hapticEnabled)
    var hapticStrength by mutableFloatStateOf(initialConfig.hapticStrength.toFloat())
    var hapticDurationMs by mutableFloatStateOf(initialConfig.hapticDurationMs.toFloat())
    var hapticMode by mutableIntStateOf(initialConfig.hapticMode)
    var hapticSlideEnabled by mutableStateOf(initialConfig.hapticSlideEnabled)
    var hapticSlideStrength by mutableFloatStateOf(initialConfig.hapticSlideStrength.toFloat())
    var hapticSlideDurationMs by mutableFloatStateOf(initialConfig.hapticSlideDurationMs.toFloat())
    var hapticSlideMode by mutableIntStateOf(initialConfig.hapticSlideMode)
    var hapticStockWaveExpand by mutableIntStateOf(initialConfig.hapticStockWaveExpand)
    var hapticStockWaveSlide by mutableIntStateOf(initialConfig.hapticStockWaveSlide)
    var hapticBrakePulse by mutableStateOf(initialConfig.hapticBrakePulse)
    var hapticDoubleGapMs by mutableFloatStateOf(initialConfig.hapticDoubleGapMs.toFloat())
    var hapticSlideBrakePulse by mutableStateOf(initialConfig.hapticSlideBrakePulse)
    var hapticSlideDoubleGapMs by mutableFloatStateOf(initialConfig.hapticSlideDoubleGapMs.toFloat())
    var regionBlurRadius by mutableFloatStateOf(initialConfig.regionBlurRadius.toFloat())
    var iconSpacingOffset by mutableFloatStateOf(initialConfig.iconSpacingOffset.toFloat())
    var showBubbleBg by mutableStateOf(initialConfig.showBubbleBg)
    var bubblePaddingPercent by mutableFloatStateOf(initialConfig.bubblePaddingPercent.toFloat())
    var bubbleBlurRadius by mutableFloatStateOf(initialConfig.bubbleBlurRadius.toFloat())
    var glyphPadEnabled by mutableStateOf(initialConfig.glyphPadEnabled)
    var glyphPadColor by mutableIntStateOf(initialConfig.glyphPadColor)
    var glyphPadMode by mutableIntStateOf(initialConfig.glyphPadMode)
    var glassPreset by mutableIntStateOf(initialConfig.glassPreset)
    var glassRefractIor by mutableFloatStateOf(initialConfig.glassRefractIor)
    var glassThickness by mutableFloatStateOf(initialConfig.glassThickness)
    var glassSpecular by mutableFloatStateOf(initialConfig.glassSpecular)
    var glassMatteAlpha by mutableFloatStateOf(initialConfig.glassMatteAlpha)
    var glassBorderLight by mutableFloatStateOf(initialConfig.glassBorderLight)
    var glassBackgroundSaturation by mutableFloatStateOf(initialConfig.glassBackgroundSaturation)
    var glassBackgroundBrightness by mutableFloatStateOf(initialConfig.glassBackgroundBrightness)
    var glassBackgroundBurn by mutableFloatStateOf(initialConfig.glassBackgroundBurn)
    var glassMatteWhiteMix by mutableFloatStateOf(initialConfig.glassMatteWhiteMix)
    var glassMatteColorMix by mutableFloatStateOf(initialConfig.glassMatteColorMix)
    var glassMatteColorPower by mutableFloatStateOf(initialConfig.glassMatteColorPower)
    var glassEdgeRange by mutableFloatStateOf(initialConfig.glassEdgeRange)
    var glassEdgePower by mutableFloatStateOf(initialConfig.glassEdgePower)
    var glassReflectOffset by mutableFloatStateOf(initialConfig.glassReflectOffset)

    // 全局模糊材质与组件跟随开关
    var globalBlurRadius by mutableFloatStateOf(initialConfig.globalBlurRadius.toFloat())
    var globalDimAlpha by mutableFloatStateOf(initialConfig.globalDimAlpha)
    var bubbleMaterialFollowGlobal by mutableStateOf(initialConfig.bubbleMaterialFollowGlobal)
    var regionMaterialFollowGlobal by mutableStateOf(initialConfig.regionMaterialFollowGlobal)
    var headerMaterialFollowGlobal by mutableStateOf(initialConfig.headerMaterialFollowGlobal)
    var bubbleGlassMatteAlpha by mutableFloatStateOf(initialConfig.bubbleGlassMatteAlpha)
    var regionGlassMatteAlpha by mutableFloatStateOf(initialConfig.regionGlassMatteAlpha)
    var headerGlassMatteAlpha by mutableFloatStateOf(initialConfig.headerGlassMatteAlpha)

    // App 自身界面偏好
    var themeMode by mutableStateOf(initialConfig.themeMode)
    var monetColors by mutableStateOf(initialConfig.monetColors)
    var barBlur by mutableStateOf(initialConfig.barBlur)
    var floatingNavBar by mutableStateOf(initialConfig.floatingNavBar)
    var predictiveBack by mutableStateOf(initialConfig.predictiveBack)

    // 布局、扇区与动效参数
    var maxIconCount by mutableStateOf(initialConfig.maxIconCount.toFloat())
    var layoutStyle by mutableStateOf(initialConfig.layoutStyle)
    var honeycombPanMode by mutableStateOf(initialConfig.honeycombPanMode)
    var selectedIconRingEnabled by mutableStateOf(initialConfig.selectedIconRingEnabled)
    var stockSystemRegion by mutableStateOf(initialConfig.stockSystemRegion)
    var ringSectorMode by mutableStateOf(initialConfig.ringSectorMode)
    var sectorLineColor by mutableIntStateOf(initialConfig.sectorLineColor)
    var sectorLineAlpha by mutableStateOf(initialConfig.sectorLineAlpha)
    var sectorDashLength by mutableStateOf(initialConfig.sectorDashLength.toFloat())
    var sectorDashGap by mutableStateOf(initialConfig.sectorDashGap.toFloat())
    var sectorLineWidth by mutableStateOf(initialConfig.sectorLineWidth)
    var sectorHighlightEnabled by mutableStateOf(initialConfig.sectorHighlightEnabled)
    var animDurationMs by mutableFloatStateOf(initialConfig.animDurationMs.toFloat())
    var panelExpandAnimType by mutableIntStateOf(initialConfig.panelExpandAnimType)
    var panelExpandStaggerMs by mutableFloatStateOf(initialConfig.panelExpandStaggerMs.toFloat())
    var dismissAnimEnabled by mutableStateOf(initialConfig.dismissAnimEnabled)
    var panelCollapseAnimType by mutableIntStateOf(initialConfig.panelCollapseAnimType)
    var panelCollapseDurationMs by mutableFloatStateOf(initialConfig.panelCollapseDurationMs.toFloat())
    var panelCollapseStaggerMs by mutableFloatStateOf(initialConfig.panelCollapseStaggerMs.toFloat())
    var panelSelectedPopScale by mutableFloatStateOf(initialConfig.panelSelectedPopScale)
    var globalHintColorMode by mutableIntStateOf(initialConfig.globalHintColorMode)
    var globalHintCustomColor by mutableIntStateOf(initialConfig.globalHintCustomColor)
    var defaultHintTextStroke by mutableFloatStateOf(initialConfig.defaultHintTextStroke.toFloat())
    var defaultHintTextShadow by mutableFloatStateOf(initialConfig.defaultHintTextShadow.toFloat())
    var defaultHintTextWeight by mutableIntStateOf(initialConfig.defaultHintTextWeight)
    var defaultHintTextLetterSpacing by mutableFloatStateOf(initialConfig.defaultHintTextLetterSpacing)
    var defaultShowHintTitle by mutableStateOf(initialConfig.defaultShowHintTitle)
    var defaultShowHintSubtitle by mutableStateOf(initialConfig.defaultShowHintSubtitle)
    var folderHoverDelayMs by mutableFloatStateOf(initialConfig.folderHoverDelayMs.toFloat())
    var folderChildDisplayRangeScale by mutableFloatStateOf(initialConfig.folderChildDisplayRangeScale)
    var folderChildDirectionMode by mutableIntStateOf(initialConfig.folderChildDirectionMode)
    var folderChildDirectionOffsetDeg by mutableFloatStateOf(initialConfig.folderChildDirectionOffsetDeg)
    var folderChildOrderMode by mutableIntStateOf(initialConfig.folderChildOrderMode)
    var folderChildMinGapDp by mutableFloatStateOf(initialConfig.folderChildMinGapDp.toFloat())
    var folderChildSizeScale by mutableFloatStateOf(initialConfig.folderChildSizeScale)
    var folderChildExpandAnimType by mutableIntStateOf(initialConfig.folderChildExpandAnimType)
    var folderChildExpandDurationMs by mutableFloatStateOf(initialConfig.folderChildExpandDurationMs.toFloat())
    var folderChildExpandStaggerMs by mutableFloatStateOf(initialConfig.folderChildExpandStaggerMs.toFloat())
    var folderChildCollapseAnimType by mutableIntStateOf(initialConfig.folderChildCollapseAnimType)
    var folderChildCollapseDurationMs by mutableFloatStateOf(initialConfig.folderChildCollapseDurationMs.toFloat())
    var folderChildCollapseStaggerMs by mutableFloatStateOf(initialConfig.folderChildCollapseStaggerMs.toFloat())
    var folderChildStartScale by mutableFloatStateOf(initialConfig.folderChildStartScale)
    var folderChildOvershoot by mutableFloatStateOf(initialConfig.folderChildOvershoot)

    // 息屏 (AOD) 与亮屏锁屏独立自定义指纹图标状态
    var fodIconAodEnabled by mutableStateOf(initialConfig.fodIconAodEnabled)
    var fodIconAodAssetId by mutableStateOf(initialConfig.fodIconAodAssetId.orEmpty())
    var fodIconAodIsAnimated by mutableStateOf(initialConfig.fodIconAodIsAnimated)
    var fodIconAodScale by mutableFloatStateOf(initialConfig.fodIconAodScale)
    var fodIconAodAlpha by mutableFloatStateOf(initialConfig.fodIconAodAlpha)
    var fodIconAodCropShape by mutableIntStateOf(initialConfig.fodIconAodCropShape)
    var fodIconAodGifPlayMode by mutableIntStateOf(initialConfig.fodIconAodGifPlayMode)
    var fodIconAodGifSpeed by mutableFloatStateOf(initialConfig.fodIconAodGifSpeed)
    var fodIconAodGifMaxFps by mutableFloatStateOf(initialConfig.fodIconAodGifMaxFps.toFloat())
    var fodIconAodOffsetX by mutableFloatStateOf(initialConfig.fodIconAodOffsetX)
    var fodIconAodOffsetY by mutableFloatStateOf(initialConfig.fodIconAodOffsetY)
    var fodIconAodCropZoom by mutableFloatStateOf(initialConfig.fodIconAodCropZoom)

    var fodIconLockEnabled by mutableStateOf(initialConfig.fodIconLockEnabled)
    var fodIconLockAssetId by mutableStateOf(initialConfig.fodIconLockAssetId.orEmpty())
    var fodIconLockIsAnimated by mutableStateOf(initialConfig.fodIconLockIsAnimated)
    var fodIconLockScale by mutableFloatStateOf(initialConfig.fodIconLockScale)
    var fodIconLockAlpha by mutableFloatStateOf(initialConfig.fodIconLockAlpha)
    var fodIconLockCropShape by mutableIntStateOf(initialConfig.fodIconLockCropShape)
    var fodIconLockGifPlayMode by mutableIntStateOf(initialConfig.fodIconLockGifPlayMode)
    var fodIconLockGifSpeed by mutableFloatStateOf(initialConfig.fodIconLockGifSpeed)
    var fodIconLockGifMaxFps by mutableFloatStateOf(initialConfig.fodIconLockGifMaxFps.toFloat())
    var fodIconLockOffsetX by mutableFloatStateOf(initialConfig.fodIconLockOffsetX)
    var fodIconLockOffsetY by mutableFloatStateOf(initialConfig.fodIconLockOffsetY)
    var fodIconLockCropZoom by mutableFloatStateOf(initialConfig.fodIconLockCropZoom)

    val shortcuts: SnapshotStateList<ShortcutItem> =
        mutableStateListOf<ShortcutItem>().apply { addAll(initialConfig.shortcuts) }

    /** 将可编辑参数写回目标配置对象。 */
    fun writeParamsTo(target: HyperOpenConfig) {
        target.materialStyle = materialStyle
        target.offsetY = offsetY.toInt()
        target.regionDiameter = regionDiameter.toInt()
        target.showRegionBg = showRegionBg
        target.showHeaderPill = showHeaderPill
        target.showHeaderPillBg = showHeaderPillBg
        target.headerTopMargin = headerTopMargin.toInt()
        target.headerTitleSize = headerTitleSize.toInt()
        target.headerSubtitleSize = headerSubtitleSize.toInt()
        target.headerBlurRadius = headerBlurRadius.toInt()
        target.headerTextCentered = headerTextCentered
        target.iconSize = iconSize.toInt()
        target.maxIconCount = maxIconCount.toInt()
        target.layoutStyle = layoutStyle
        target.honeycombPanMode = honeycombPanMode
        target.selectedIconRingEnabled = selectedIconRingEnabled
        target.stockSystemRegion = stockSystemRegion
        target.ringSectorMode = ringSectorMode
        target.sectorLineColor = sectorLineColor
        target.sectorLineAlpha = sectorLineAlpha
        target.sectorDashLength = sectorDashLength.toInt()
        target.sectorDashGap = sectorDashGap.toInt()
        target.sectorLineWidth = sectorLineWidth
        target.sectorHighlightEnabled = sectorHighlightEnabled
        target.animDurationMs = animDurationMs.toInt()
        target.panelExpandAnimType = panelExpandAnimType
        target.panelExpandStaggerMs = panelExpandStaggerMs.toInt()
        target.dismissAnimEnabled = dismissAnimEnabled
        target.panelCollapseAnimType = panelCollapseAnimType
        target.panelCollapseDurationMs = panelCollapseDurationMs.toInt()
        target.panelCollapseStaggerMs = panelCollapseStaggerMs.toInt()
        target.panelSelectedPopScale = panelSelectedPopScale
        target.globalHintColorMode = globalHintColorMode
        target.globalHintCustomColor = globalHintCustomColor
        target.defaultHintTextStroke = defaultHintTextStroke.toInt()
        target.defaultHintTextShadow = defaultHintTextShadow.toInt()
        target.defaultHintTextWeight = defaultHintTextWeight
        target.defaultHintTextLetterSpacing = defaultHintTextLetterSpacing
        target.defaultShowHintTitle = defaultShowHintTitle
        target.defaultShowHintSubtitle = defaultShowHintSubtitle
        target.folderHoverDelayMs = folderHoverDelayMs.toInt()
        target.folderChildDisplayRangeScale = folderChildDisplayRangeScale
        target.folderChildDirectionMode = folderChildDirectionMode
        target.folderChildDirectionOffsetDeg = folderChildDirectionOffsetDeg
        target.folderChildOrderMode = folderChildOrderMode
        target.folderChildMinGapDp = folderChildMinGapDp.toInt()
        target.folderChildSizeScale = folderChildSizeScale
        target.folderChildExpandAnimType = folderChildExpandAnimType
        target.folderChildExpandDurationMs = folderChildExpandDurationMs.toInt()
        target.folderChildExpandStaggerMs = folderChildExpandStaggerMs.toInt()
        target.folderChildCollapseAnimType = folderChildCollapseAnimType
        target.folderChildCollapseDurationMs = folderChildCollapseDurationMs.toInt()
        target.folderChildCollapseStaggerMs = folderChildCollapseStaggerMs.toInt()
        target.folderChildStartScale = folderChildStartScale
        target.folderChildOvershoot = folderChildOvershoot
        target.maxScale = maxScale
        target.influenceRadius = influenceRadius.toInt()
        target.iconAlpha = iconAlpha
        target.fisheyeZoomAlpha = fisheyeZoomAlpha
        target.fisheyeOtherAlpha = fisheyeOtherAlpha
        target.iconCornerRadius = iconCornerRadius.toInt().coerceIn(0, 50)
        target.fullscreenBlurMaskAlpha = fullscreenBlurMaskAlpha
        target.fullscreenDimAlpha = fullscreenDimAlpha
        target.headerDimAlpha = headerDimAlpha
        target.regionDimAlpha = regionDimAlpha
        target.bubbleDimAlpha = bubbleDimAlpha
        target.showDelayMs = showDelayMs.toInt()
        target.disableSystemEnterAnim = disableSystemEnterAnim
        target.faceUnlockQuickOpen = faceUnlockQuickOpen
        target.bleUnlockQuickOpen = bleUnlockQuickOpen
        target.disableBleUnlockToast = disableBleUnlockToast
        target.fingerprintUnlockAppLock = fingerprintUnlockAppLock
        target.faceUnlockAppLock = faceUnlockAppLock
        target.bleUnlockAppLock = bleUnlockAppLock
        target.hapticEnabled = hapticEnabled
        target.hapticStrength = hapticStrength.toInt()
        target.hapticDurationMs = hapticDurationMs.toInt()
        target.hapticMode = hapticMode
        target.hapticStockWaveExpand = hapticStockWaveExpand
        target.hapticBrakePulse = hapticBrakePulse
        target.hapticDoubleGapMs = hapticDoubleGapMs.toInt()
        target.hapticSlideEnabled = hapticSlideEnabled
        target.hapticSlideStrength = hapticSlideStrength.toInt()
        target.hapticSlideDurationMs = hapticSlideDurationMs.toInt()
        target.hapticSlideMode = hapticSlideMode
        target.hapticStockWaveSlide = hapticStockWaveSlide
        target.hapticSlideBrakePulse = hapticSlideBrakePulse
        target.hapticSlideDoubleGapMs = hapticSlideDoubleGapMs.toInt()
        target.regionBlurRadius = regionBlurRadius.toInt()
        target.iconSpacingOffset = iconSpacingOffset.toInt()
        target.showBubbleBg = showBubbleBg
        target.bubblePaddingPercent = bubblePaddingPercent.toInt()
        target.bubbleBlurRadius = bubbleBlurRadius.toInt()
        target.glyphPadEnabled = glyphPadEnabled
        target.glyphPadColor = glyphPadColor
        target.glyphPadMode = glyphPadMode
        target.glassPreset = glassPreset
        target.glassRefractIor = glassRefractIor
        target.glassThickness = glassThickness
        target.glassSpecular = glassSpecular
        target.glassMatteAlpha = glassMatteAlpha
        target.glassBorderLight = glassBorderLight
        target.glassBackgroundSaturation = glassBackgroundSaturation
        target.glassBackgroundBrightness = glassBackgroundBrightness
        target.glassBackgroundBurn = glassBackgroundBurn
        target.glassMatteWhiteMix = glassMatteWhiteMix
        target.glassMatteColorMix = glassMatteColorMix
        target.glassMatteColorPower = glassMatteColorPower
        target.glassEdgeRange = glassEdgeRange
        target.glassEdgePower = glassEdgePower
        target.glassReflectOffset = glassReflectOffset
        target.globalBlurRadius = globalBlurRadius.toInt()
        target.globalDimAlpha = globalDimAlpha
        target.bubbleMaterialFollowGlobal = bubbleMaterialFollowGlobal
        target.regionMaterialFollowGlobal = regionMaterialFollowGlobal
        target.headerMaterialFollowGlobal = headerMaterialFollowGlobal
        target.bubbleGlassMatteAlpha = bubbleGlassMatteAlpha
        target.regionGlassMatteAlpha = regionGlassMatteAlpha
        target.headerGlassMatteAlpha = headerGlassMatteAlpha
        target.fodIconAodEnabled = fodIconAodEnabled
        target.fodIconAodAssetId = fodIconAodAssetId
        target.fodIconAodIsAnimated = fodIconAodIsAnimated
        target.fodIconAodScale = fodIconAodScale.coerceIn(0.50f, 2.50f)
        target.fodIconAodAlpha = fodIconAodAlpha.coerceIn(0.10f, 1.00f)
        target.fodIconAodCropShape = fodIconAodCropShape.coerceIn(0, 1)
        target.fodIconAodGifPlayMode = fodIconAodGifPlayMode.coerceIn(0, 1)
        target.fodIconAodGifSpeed = fodIconAodGifSpeed.coerceIn(0.50f, 2.00f)
        target.fodIconAodGifMaxFps = fodIconAodGifMaxFps.toInt().coerceIn(8, 30)
        target.fodIconAodOffsetX = fodIconAodOffsetX.coerceIn(-1.0f, 1.0f)
        target.fodIconAodOffsetY = fodIconAodOffsetY.coerceIn(-1.0f, 1.0f)
        target.fodIconAodCropZoom = fodIconAodCropZoom.coerceIn(0.50f, 4.00f)
        target.fodIconLockEnabled = fodIconLockEnabled
        target.fodIconLockAssetId = fodIconLockAssetId
        target.fodIconLockIsAnimated = fodIconLockIsAnimated
        target.fodIconLockScale = fodIconLockScale.coerceIn(0.50f, 2.50f)
        target.fodIconLockAlpha = fodIconLockAlpha.coerceIn(0.10f, 1.00f)
        target.fodIconLockCropShape = fodIconLockCropShape.coerceIn(0, 1)
        target.fodIconLockGifPlayMode = fodIconLockGifPlayMode.coerceIn(0, 1)
        target.fodIconLockGifSpeed = fodIconLockGifSpeed.coerceIn(0.50f, 2.00f)
        target.fodIconLockGifMaxFps = fodIconLockGifMaxFps.toInt().coerceIn(8, 30)
        target.fodIconLockOffsetX = fodIconLockOffsetX.coerceIn(-1.0f, 1.0f)
        target.fodIconLockOffsetY = fodIconLockOffsetY.coerceIn(-1.0f, 1.0f)
        target.fodIconLockCropZoom = fodIconLockCropZoom.coerceIn(0.50f, 4.00f)
    }

    /** 将 App 界面偏好写回目标配置对象。 */
    fun writeAppUiPrefsTo(target: HyperOpenConfig) {
        target.themeMode = themeMode
        target.monetColors = monetColors
        target.barBlur = barBlur
        target.floatingNavBar = floatingNavBar
        target.predictiveBack = predictiveBack
    }

    /** 从配置对象加载参数、界面偏好与快捷项目列表到当前状态。 */
    fun applyFrom(
        config: HyperOpenConfig,
        applyShortcuts: Boolean,
        applyAppUiPrefs: Boolean,
        applyParams: Boolean = true,
        applyFodIcon: Boolean = false,
        onShortcutsReplaced: () -> Unit = {},
    ) {
        if (applyParams) {
            materialStyle = if (!softGlassSupported || config.materialStyle == HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR) {
                HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR
            } else {
                HyperOpenConfig.MATERIAL_SOFT_GLASS
            }
            offsetY = config.offsetY.toFloat()
            regionDiameter = config.regionDiameter.toFloat()
            showRegionBg = config.showRegionBg
            showHeaderPill = config.showHeaderPill
            showHeaderPillBg = config.showHeaderPillBg
            headerTopMargin = config.headerTopMargin.toFloat()
            headerTitleSize = config.headerTitleSize.toFloat()
            headerSubtitleSize = config.headerSubtitleSize.toFloat()
            headerBlurRadius = config.headerBlurRadius.toFloat()
            headerTextCentered = config.headerTextCentered
            iconSize = config.iconSize.toFloat()
            maxIconCount = config.maxIconCount.toFloat()
            layoutStyle = config.layoutStyle
            honeycombPanMode = config.honeycombPanMode
            selectedIconRingEnabled = config.selectedIconRingEnabled
            stockSystemRegion = config.stockSystemRegion
            ringSectorMode = config.ringSectorMode
            sectorLineColor = config.sectorLineColor
            sectorLineAlpha = config.sectorLineAlpha
            sectorDashLength = config.sectorDashLength.toFloat()
            sectorDashGap = config.sectorDashGap.toFloat()
            sectorLineWidth = config.sectorLineWidth
            sectorHighlightEnabled = config.sectorHighlightEnabled
            animDurationMs = config.animDurationMs.toFloat()
            panelExpandAnimType = config.panelExpandAnimType
            panelExpandStaggerMs = config.panelExpandStaggerMs.toFloat()
            dismissAnimEnabled = config.dismissAnimEnabled
            panelCollapseAnimType = config.panelCollapseAnimType
            panelCollapseDurationMs = config.panelCollapseDurationMs.toFloat()
            panelCollapseStaggerMs = config.panelCollapseStaggerMs.toFloat()
            panelSelectedPopScale = config.panelSelectedPopScale
            globalHintColorMode = config.globalHintColorMode
            globalHintCustomColor = config.globalHintCustomColor
            defaultHintTextStroke = config.defaultHintTextStroke.toFloat()
            defaultHintTextShadow = config.defaultHintTextShadow.toFloat()
            defaultHintTextWeight = config.defaultHintTextWeight
            defaultHintTextLetterSpacing = config.defaultHintTextLetterSpacing
            defaultShowHintTitle = config.defaultShowHintTitle
            defaultShowHintSubtitle = config.defaultShowHintSubtitle
            folderHoverDelayMs = config.folderHoverDelayMs.toFloat()
            folderChildDisplayRangeScale = config.folderChildDisplayRangeScale
            folderChildDirectionMode = config.folderChildDirectionMode
            folderChildDirectionOffsetDeg = config.folderChildDirectionOffsetDeg
            folderChildOrderMode = config.folderChildOrderMode
            folderChildMinGapDp = config.folderChildMinGapDp.toFloat()
            folderChildSizeScale = config.folderChildSizeScale
            folderChildExpandAnimType = config.folderChildExpandAnimType
            folderChildExpandDurationMs = config.folderChildExpandDurationMs.toFloat()
            folderChildExpandStaggerMs = config.folderChildExpandStaggerMs.toFloat()
            folderChildCollapseAnimType = config.folderChildCollapseAnimType
            folderChildCollapseDurationMs = config.folderChildCollapseDurationMs.toFloat()
            folderChildCollapseStaggerMs = config.folderChildCollapseStaggerMs.toFloat()
            folderChildStartScale = config.folderChildStartScale
            folderChildOvershoot = config.folderChildOvershoot
            maxScale = config.maxScale
            influenceRadius = config.influenceRadius.toFloat()
            iconAlpha = config.iconAlpha
            fisheyeZoomAlpha = config.fisheyeZoomAlpha
            fisheyeOtherAlpha = config.fisheyeOtherAlpha
            iconCornerRadius = config.iconCornerRadius.toFloat()
            fullscreenBlurMaskAlpha = config.fullscreenBlurMaskAlpha
            fullscreenDimAlpha = config.fullscreenDimAlpha
            headerDimAlpha = config.headerDimAlpha
            regionDimAlpha = config.regionDimAlpha
            bubbleDimAlpha = config.bubbleDimAlpha
            showDelayMs = config.showDelayMs.toFloat()
            disableSystemEnterAnim = config.disableSystemEnterAnim
            faceUnlockQuickOpen = config.faceUnlockQuickOpen
            bleUnlockQuickOpen = config.bleUnlockQuickOpen
            disableBleUnlockToast = config.disableBleUnlockToast
            fingerprintUnlockAppLock = config.fingerprintUnlockAppLock
            faceUnlockAppLock = config.faceUnlockAppLock
            bleUnlockAppLock = config.bleUnlockAppLock
            hapticEnabled = config.hapticEnabled
            hapticStrength = config.hapticStrength.toFloat()
            hapticDurationMs = config.hapticDurationMs.toFloat()
            hapticMode = config.hapticMode
            hapticStockWaveExpand = config.hapticStockWaveExpand
            hapticBrakePulse = config.hapticBrakePulse
            hapticDoubleGapMs = config.hapticDoubleGapMs.toFloat()
            hapticSlideEnabled = config.hapticSlideEnabled
            hapticSlideStrength = config.hapticSlideStrength.toFloat()
            hapticSlideDurationMs = config.hapticSlideDurationMs.toFloat()
            hapticSlideMode = config.hapticSlideMode
            hapticStockWaveSlide = config.hapticStockWaveSlide
            hapticSlideBrakePulse = config.hapticSlideBrakePulse
            hapticSlideDoubleGapMs = config.hapticSlideDoubleGapMs.toFloat()
            regionBlurRadius = config.regionBlurRadius.toFloat()
            iconSpacingOffset = config.iconSpacingOffset.toFloat()
            showBubbleBg = config.showBubbleBg
            bubblePaddingPercent = config.bubblePaddingPercent.toFloat()
            bubbleBlurRadius = config.bubbleBlurRadius.toFloat()
            glyphPadEnabled = config.glyphPadEnabled
            glyphPadColor = config.glyphPadColor
            glyphPadMode = config.glyphPadMode
            glassPreset = config.glassPreset
            glassRefractIor = config.glassRefractIor
            glassThickness = config.glassThickness
            glassSpecular = config.glassSpecular
            glassMatteAlpha = config.glassMatteAlpha
            glassBorderLight = config.glassBorderLight
            glassBackgroundSaturation = config.glassBackgroundSaturation
            glassBackgroundBrightness = config.glassBackgroundBrightness
            glassBackgroundBurn = config.glassBackgroundBurn
            glassMatteWhiteMix = config.glassMatteWhiteMix
            glassMatteColorMix = config.glassMatteColorMix
            glassMatteColorPower = config.glassMatteColorPower
            glassEdgeRange = config.glassEdgeRange
            glassEdgePower = config.glassEdgePower
            glassReflectOffset = config.glassReflectOffset
            globalBlurRadius = config.globalBlurRadius.toFloat()
            globalDimAlpha = config.globalDimAlpha
            bubbleMaterialFollowGlobal = config.bubbleMaterialFollowGlobal
            regionMaterialFollowGlobal = config.regionMaterialFollowGlobal
            headerMaterialFollowGlobal = config.headerMaterialFollowGlobal
            bubbleGlassMatteAlpha = config.bubbleGlassMatteAlpha
            regionGlassMatteAlpha = config.regionGlassMatteAlpha
            headerGlassMatteAlpha = config.headerGlassMatteAlpha
        }
        if (applyAppUiPrefs) {
            themeMode = config.themeMode
            monetColors = config.monetColors
            barBlur = config.barBlur
            floatingNavBar = config.floatingNavBar
            predictiveBack = config.predictiveBack
        }
        if (applyShortcuts) {
            shortcuts.clear()
            shortcuts.addAll(config.shortcuts)
            onShortcutsReplaced()
        }
        if (applyFodIcon) {
            fodIconAodEnabled = config.fodIconAodEnabled
            fodIconAodAssetId = config.fodIconAodAssetId.orEmpty()
            fodIconAodIsAnimated = config.fodIconAodIsAnimated
            fodIconAodScale = config.fodIconAodScale
            fodIconAodAlpha = config.fodIconAodAlpha
            fodIconAodCropShape = config.fodIconAodCropShape
            fodIconAodGifPlayMode = config.fodIconAodGifPlayMode
            fodIconAodGifSpeed = config.fodIconAodGifSpeed
            fodIconAodGifMaxFps = config.fodIconAodGifMaxFps.toFloat()
            fodIconAodOffsetX = config.fodIconAodOffsetX
            fodIconAodOffsetY = config.fodIconAodOffsetY
            fodIconAodCropZoom = config.fodIconAodCropZoom
            fodIconLockEnabled = config.fodIconLockEnabled
            fodIconLockAssetId = config.fodIconLockAssetId.orEmpty()
            fodIconLockIsAnimated = config.fodIconLockIsAnimated
            fodIconLockScale = config.fodIconLockScale
            fodIconLockAlpha = config.fodIconLockAlpha
            fodIconLockCropShape = config.fodIconLockCropShape
            fodIconLockGifPlayMode = config.fodIconLockGifPlayMode
            fodIconLockGifSpeed = config.fodIconLockGifSpeed
            fodIconLockGifMaxFps = config.fodIconLockGifMaxFps.toFloat()
            fodIconLockOffsetX = config.fodIconLockOffsetX
            fodIconLockOffsetY = config.fodIconLockOffsetY
            fodIconLockCropZoom = config.fodIconLockCropZoom
        }
    }

    /** 重置指定槽位的自定义指纹图标参数为默认值。 */
    fun resetFodIconSlot(isAod: Boolean) {
        if (isAod) {
            fodIconAodEnabled = false
            fodIconAodAssetId = ""
            fodIconAodIsAnimated = false
            fodIconAodScale = 1.0f
            fodIconAodAlpha = 0.80f
            fodIconAodCropShape = HyperOpenConfig.FOD_ICON_CROP_ORIGINAL
            fodIconAodGifPlayMode = HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE
            fodIconAodGifSpeed = 1.0f
            fodIconAodGifMaxFps = 20f
            fodIconAodOffsetX = 0f
            fodIconAodOffsetY = 0f
            fodIconAodCropZoom = 1.0f
        } else {
            fodIconLockEnabled = false
            fodIconLockAssetId = ""
            fodIconLockIsAnimated = false
            fodIconLockScale = 1.0f
            fodIconLockAlpha = 1.00f
            fodIconLockCropShape = HyperOpenConfig.FOD_ICON_CROP_ORIGINAL
            fodIconLockGifPlayMode = HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE
            fodIconLockGifSpeed = 1.0f
            fodIconLockGifMaxFps = 24f
            fodIconLockOffsetX = 0f
            fodIconLockOffsetY = 0f
            fodIconLockCropZoom = 1.0f
        }
    }

    /** 将一侧槽位的外观、播放参数及复制后的资产 ID 同步到另一侧槽位。 */
    fun copyFodIconSlotParams(fromAod: Boolean, copiedAssetId: String) {
        if (fromAod) {
            fodIconLockEnabled = fodIconAodEnabled || copiedAssetId.isNotEmpty()
            fodIconLockAssetId = copiedAssetId
            fodIconLockIsAnimated = fodIconAodIsAnimated
            fodIconLockScale = fodIconAodScale
            fodIconLockAlpha = fodIconAodAlpha
            fodIconLockCropShape = fodIconAodCropShape
            fodIconLockGifPlayMode = fodIconAodGifPlayMode
            fodIconLockGifSpeed = fodIconAodGifSpeed
            fodIconLockGifMaxFps = fodIconAodGifMaxFps
            fodIconLockOffsetX = fodIconAodOffsetX
            fodIconLockOffsetY = fodIconAodOffsetY
            fodIconLockCropZoom = fodIconAodCropZoom
        } else {
            fodIconAodEnabled = fodIconLockEnabled || copiedAssetId.isNotEmpty()
            fodIconAodAssetId = copiedAssetId
            fodIconAodIsAnimated = fodIconLockIsAnimated
            fodIconAodScale = fodIconLockScale
            fodIconAodAlpha = fodIconLockAlpha
            fodIconAodCropShape = fodIconLockCropShape
            fodIconAodGifPlayMode = fodIconLockGifPlayMode
            fodIconAodGifSpeed = fodIconLockGifSpeed
            fodIconAodGifMaxFps = fodIconLockGifMaxFps
            fodIconAodOffsetX = fodIconLockOffsetX
            fodIconAodOffsetY = fodIconLockOffsetY
            fodIconAodCropZoom = fodIconLockCropZoom
        }
    }

    /** 构建当前实时预览配置（不落盘），并按设备能力自动回退柔光玻璃。 */
    fun buildLivePreviewConfig(
        ctx: Context,
        overrideShortcuts: List<ShortcutItem>? = null,
    ): HyperOpenConfig {
        return HyperOpenConfig.loadFromApp(ctx, false).also { cfg ->
            writeParamsTo(cfg)
            cfg.shortcuts = ArrayList(overrideShortcuts ?: shortcuts)
            HyperOpenConfig.adaptUnsupportedSoftGlass(cfg, softGlassSupported)
        }
    }

    @Composable
    fun rememberBubblePreviewConfig(ctx: Context): HyperOpenConfig {
        return remember(
            materialStyle, bubbleDimAlpha, iconCornerRadius, iconAlpha,
            showBubbleBg, bubblePaddingPercent, glyphPadEnabled, glyphPadColor, glyphPadMode,
            glassPreset, glassRefractIor, glassThickness, glassSpecular, glassMatteAlpha, glassBorderLight,
            glassBackgroundSaturation, glassBackgroundBrightness, glassBackgroundBurn,
            glassMatteWhiteMix, glassMatteColorMix, glassMatteColorPower,
            glassEdgeRange, glassEdgePower, glassReflectOffset,
            // 依赖全局开关、模糊/压暗及气泡磨砂浓度，确保列表卡片气泡材质同步刷新
            bubbleMaterialFollowGlobal, globalBlurRadius, globalDimAlpha, bubbleGlassMatteAlpha, bubbleBlurRadius
        ) {
            HyperOpenConfig.loadFromApp(ctx, false).also { cfg ->
                cfg.materialStyle = materialStyle
                cfg.bubbleDimAlpha = bubbleDimAlpha
                cfg.iconCornerRadius = iconCornerRadius.toInt().coerceIn(0, 50)
                cfg.iconAlpha = iconAlpha
                cfg.showBubbleBg = showBubbleBg
                cfg.bubblePaddingPercent = bubblePaddingPercent.toInt().coerceIn(0, 40)
                cfg.glyphPadEnabled = glyphPadEnabled
                cfg.glyphPadColor = glyphPadColor
                cfg.glyphPadMode = glyphPadMode
                cfg.glassPreset = glassPreset
                cfg.glassRefractIor = glassRefractIor
                cfg.glassThickness = glassThickness
                cfg.glassSpecular = glassSpecular
                cfg.glassMatteAlpha = glassMatteAlpha
                cfg.glassBorderLight = glassBorderLight
                cfg.glassBackgroundSaturation = glassBackgroundSaturation
                cfg.glassBackgroundBrightness = glassBackgroundBrightness
                cfg.glassBackgroundBurn = glassBackgroundBurn
                cfg.glassMatteWhiteMix = glassMatteWhiteMix
                cfg.glassMatteColorMix = glassMatteColorMix
                cfg.glassMatteColorPower = glassMatteColorPower
                cfg.glassEdgeRange = glassEdgeRange
                cfg.glassEdgePower = glassEdgePower
                cfg.glassReflectOffset = glassReflectOffset
                cfg.bubbleMaterialFollowGlobal = bubbleMaterialFollowGlobal
                cfg.globalBlurRadius = globalBlurRadius.toInt()
                cfg.globalDimAlpha = globalDimAlpha
                cfg.bubbleGlassMatteAlpha = bubbleGlassMatteAlpha
                cfg.bubbleBlurRadius = bubbleBlurRadius.toInt()
            }
        }
    }

    /** 按当前几何参数计算布局容量上限。 */
    fun computeLayoutCapacity(density: Float): Int = LayoutCapacity.maxFeasibleCount(
        layoutStyle,
        honeycombPanMode,
        (regionDiameter / 2f) * density,
        iconSize * density,
        iconSpacingOffset * density,
        density,
    )

    /** 钳制图标数量到当前几何容量（0 表示显示全部）；调用方负责持久化。 */
    fun clampIconCountToCapacity(density: Float) {
        val cap = computeLayoutCapacity(density)
        if (maxIconCount > cap) maxIconCount = cap.toFloat()
    }

    fun resetSoftGlassToDefaultPreset() {
        glassPreset = HyperOpenConfig.GLASS_PRESET_DEFAULT
        glassRefractIor = 1.12f
        glassThickness = 1.5f
        glassSpecular = 0.8f
        glassMatteAlpha = 0.12f
        glassBorderLight = 0.45f
        glassBackgroundSaturation = 1.5f
        glassBackgroundBrightness = 0f
        glassBackgroundBurn = 0f
        glassMatteWhiteMix = 0f
        glassMatteColorMix = 0.4f
        glassMatteColorPower = 1.5f
        glassEdgeRange = 50f
        glassEdgePower = 4f
        glassReflectOffset = 600f
    }

    fun resetBlurMaterialToDefaults() {
        globalBlurRadius = 25f
        globalDimAlpha = 0f
    }

    fun currentLayoutLabel(): String = when (layoutStyle) {
        HyperOpenConfig.LAYOUT_RING -> "空心圆环"
        HyperOpenConfig.LAYOUT_ARC -> "弧形扇面"
        HyperOpenConfig.LAYOUT_SYSTEM_STOCK -> "系统经典"
        else -> "蜂窝"
    }

    fun currentMaterialLabel(): String = if (materialStyle == HyperOpenConfig.MATERIAL_SOFT_GLASS) {
        "柔光玻璃"
    } else {
        "高斯模糊"
    }

    fun buildPanelMotionSettings(
        onDebounced: () -> Unit,
        onImmediate: () -> Unit,
    ) = PanelMotionSettings(
        animDurationMs = animDurationMs,
        onAnimDurationMs = { animDurationMs = it; onDebounced() },
        expandAnimType = panelExpandAnimType,
        onExpandAnimType = { panelExpandAnimType = it; onImmediate() },
        expandStaggerMs = panelExpandStaggerMs,
        onExpandStaggerMs = { panelExpandStaggerMs = it; onDebounced() },
        dismissEnabled = dismissAnimEnabled,
        onDismissEnabled = { dismissAnimEnabled = it; onImmediate() },
        collapseAnimType = panelCollapseAnimType,
        onCollapseAnimType = { panelCollapseAnimType = it; onImmediate() },
        collapseDurationMs = panelCollapseDurationMs,
        onCollapseDurationMs = { panelCollapseDurationMs = it; onDebounced() },
        collapseStaggerMs = panelCollapseStaggerMs,
        onCollapseStaggerMs = { panelCollapseStaggerMs = it; onDebounced() },
        selectedPopScale = panelSelectedPopScale,
        onSelectedPopScale = { panelSelectedPopScale = it; onDebounced() },
    )

    fun buildFolderLayoutSettings(
        density: Float,
        onDebounced: () -> Unit,
        onImmediate: () -> Unit,
    ) = FolderLayoutSettings(
        iconSize = iconSize,
        onIconSize = { iconSize = it; clampIconCountToCapacity(density); onDebounced() },
        displayRangeScale = folderChildDisplayRangeScale,
        onDisplayRangeScale = { folderChildDisplayRangeScale = it; onDebounced() },
        directionMode = folderChildDirectionMode,
        onDirectionMode = { folderChildDirectionMode = it; onImmediate() },
        directionOffsetDeg = folderChildDirectionOffsetDeg,
        onDirectionOffsetDeg = { folderChildDirectionOffsetDeg = it; onDebounced() },
        minGapDp = folderChildMinGapDp,
        onMinGapDp = { folderChildMinGapDp = it; onDebounced() },
        sizeScale = folderChildSizeScale,
        onSizeScale = { folderChildSizeScale = it; onDebounced() },
    )

    fun buildFolderMotionSettings(
        onDebounced: () -> Unit,
        onImmediate: () -> Unit,
    ) = FolderMotionSettings(
        hoverDelayMs = folderHoverDelayMs,
        onHoverDelayMs = { folderHoverDelayMs = it; onDebounced() },
        expandAnimType = folderChildExpandAnimType,
        onExpandAnimType = { folderChildExpandAnimType = it; onImmediate() },
        expandDurationMs = folderChildExpandDurationMs,
        onExpandDurationMs = { folderChildExpandDurationMs = it; onDebounced() },
        expandStaggerMs = folderChildExpandStaggerMs,
        onExpandStaggerMs = { folderChildExpandStaggerMs = it; onDebounced() },
        collapseAnimType = folderChildCollapseAnimType,
        onCollapseAnimType = { folderChildCollapseAnimType = it; onImmediate() },
        collapseDurationMs = folderChildCollapseDurationMs,
        onCollapseDurationMs = { folderChildCollapseDurationMs = it; onDebounced() },
        collapseStaggerMs = folderChildCollapseStaggerMs,
        onCollapseStaggerMs = { folderChildCollapseStaggerMs = it; onDebounced() },
        orderMode = folderChildOrderMode,
        onOrderMode = { folderChildOrderMode = it; onImmediate() },
        startScale = folderChildStartScale,
        onStartScale = { folderChildStartScale = it; onDebounced() },
        overshoot = folderChildOvershoot,
        onOvershoot = { folderChildOvershoot = it; onDebounced() },
    )

    fun buildMaterialSurfaceSettings(
        ctx: Context,
        onDebounced: () -> Unit,
        onImmediate: () -> Unit,
        onOpenSoftGlassPage: () -> Unit,
        onOpenBlurMaterialPage: () -> Unit,
    ) = MaterialSurfaceSettings(
        materialStyle = materialStyle,
        onMaterialStyle = {
            if (it == HyperOpenConfig.MATERIAL_SOFT_GLASS && !softGlassSupported) {
                Toast.makeText(
                    ctx,
                    "当前系统不支持柔光玻璃材质，已自动使用高斯模糊",
                    Toast.LENGTH_SHORT,
                ).show()
                materialStyle = HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR
            } else {
                materialStyle = it
            }
            onImmediate()
        },
        onOpenSoftGlassPage = onOpenSoftGlassPage,
        onOpenBlurMaterialPage = onOpenBlurMaterialPage,
        bubbleMaterialFollowGlobal = bubbleMaterialFollowGlobal,
        onBubbleMaterialFollowGlobal = { bubbleMaterialFollowGlobal = it; onImmediate() },
        regionMaterialFollowGlobal = regionMaterialFollowGlobal,
        onRegionMaterialFollowGlobal = { regionMaterialFollowGlobal = it; onImmediate() },
        headerMaterialFollowGlobal = headerMaterialFollowGlobal,
        onHeaderMaterialFollowGlobal = { headerMaterialFollowGlobal = it; onImmediate() },
        bubbleGlassMatteAlpha = bubbleGlassMatteAlpha,
        onBubbleGlassMatteAlpha = { bubbleGlassMatteAlpha = it; onDebounced() },
        regionGlassMatteAlpha = regionGlassMatteAlpha,
        onRegionGlassMatteAlpha = { regionGlassMatteAlpha = it; onDebounced() },
        headerGlassMatteAlpha = headerGlassMatteAlpha,
        onHeaderGlassMatteAlpha = { headerGlassMatteAlpha = it; onDebounced() },
        fullscreenBlurMaskAlpha = fullscreenBlurMaskAlpha,
        onFullscreenBlurMaskAlpha = { fullscreenBlurMaskAlpha = it; onDebounced() },
        fullscreenDimAlpha = fullscreenDimAlpha,
        onFullscreenDimAlpha = { fullscreenDimAlpha = it; onDebounced() },
        headerDimAlpha = headerDimAlpha,
        onHeaderDimAlpha = { headerDimAlpha = it; onDebounced() },
        regionDimAlpha = regionDimAlpha,
        onRegionDimAlpha = { regionDimAlpha = it; onDebounced() },
        bubbleDimAlpha = bubbleDimAlpha,
        onBubbleDimAlpha = { bubbleDimAlpha = it; onDebounced() },
        regionBlurRadius = regionBlurRadius,
        onRegionBlurRadius = { regionBlurRadius = it; onDebounced() },
        showBubbleBg = showBubbleBg,
        onShowBubbleBg = { showBubbleBg = it; onImmediate() },
        bubblePaddingPercent = bubblePaddingPercent,
        onBubblePaddingPercent = { bubblePaddingPercent = it; onDebounced() },
        bubbleBlurRadius = bubbleBlurRadius,
        onBubbleBlurRadius = { bubbleBlurRadius = it; onDebounced() },
    )

    fun buildHeaderHintSettings(
        onDebounced: () -> Unit,
        onImmediate: () -> Unit,
    ) = HeaderHintSettings(
        showHeaderPill = showHeaderPill,
        onShowHeaderPill = { showHeaderPill = it; onImmediate() },
        showHeaderPillBg = showHeaderPillBg,
        onShowHeaderPillBg = { showHeaderPillBg = it; onImmediate() },
        headerTopMargin = headerTopMargin,
        onHeaderTopMargin = { headerTopMargin = it; onDebounced() },
        headerTitleSize = headerTitleSize,
        onHeaderTitleSize = { headerTitleSize = it; onDebounced() },
        headerSubtitleSize = headerSubtitleSize,
        onHeaderSubtitleSize = { headerSubtitleSize = it; onDebounced() },
        headerBlurRadius = headerBlurRadius,
        onHeaderBlurRadius = { headerBlurRadius = it; onDebounced() },
        headerTextCentered = headerTextCentered,
        onHeaderTextCentered = { headerTextCentered = it; onImmediate() },
        globalHintColorMode = globalHintColorMode,
        onGlobalHintColorMode = { globalHintColorMode = it; onImmediate() },
        globalHintCustomColor = globalHintCustomColor,
        onGlobalHintCustomColor = { globalHintCustomColor = it; onImmediate() },
        defaultHintTextStroke = defaultHintTextStroke,
        onDefaultHintTextStroke = { defaultHintTextStroke = it; onDebounced() },
        defaultHintTextShadow = defaultHintTextShadow,
        onDefaultHintTextShadow = { defaultHintTextShadow = it; onDebounced() },
        defaultHintTextWeight = defaultHintTextWeight,
        onDefaultHintTextWeight = { defaultHintTextWeight = it; onImmediate() },
        defaultHintTextLetterSpacing = defaultHintTextLetterSpacing,
        onDefaultHintTextLetterSpacing = { defaultHintTextLetterSpacing = it; onDebounced() },
        defaultShowHintTitle = defaultShowHintTitle,
        onDefaultShowHintTitle = { defaultShowHintTitle = it; onImmediate() },
        defaultShowHintSubtitle = defaultShowHintSubtitle,
        onDefaultShowHintSubtitle = { defaultShowHintSubtitle = it; onImmediate() },
    )

    fun buildHapticSettings(
        onDebounced: () -> Unit,
        onImmediate: () -> Unit,
    ) = HapticSettings(
        hapticEnabled = hapticEnabled,
        onHapticEnabled = { hapticEnabled = it; onImmediate() },
        hapticStrength = hapticStrength,
        onHapticStrength = { hapticStrength = it; onDebounced() },
        hapticDurationMs = hapticDurationMs,
        onHapticDurationMs = { hapticDurationMs = it; onDebounced() },
        hapticMode = hapticMode,
        onHapticMode = { hapticMode = it; onImmediate() },
        hapticSlideEnabled = hapticSlideEnabled,
        onHapticSlideEnabled = { hapticSlideEnabled = it; onImmediate() },
        hapticSlideStrength = hapticSlideStrength,
        onHapticSlideStrength = { hapticSlideStrength = it; onDebounced() },
        hapticSlideDurationMs = hapticSlideDurationMs,
        onHapticSlideDurationMs = { hapticSlideDurationMs = it; onDebounced() },
        hapticSlideMode = hapticSlideMode,
        onHapticSlideMode = { hapticSlideMode = it; onImmediate() },
        hapticStockWaveExpand = hapticStockWaveExpand,
        onHapticStockWaveExpand = { hapticStockWaveExpand = it; onImmediate() },
        hapticStockWaveSlide = hapticStockWaveSlide,
        onHapticStockWaveSlide = { hapticStockWaveSlide = it; onImmediate() },
        hapticBrakePulse = hapticBrakePulse,
        onHapticBrakePulse = { hapticBrakePulse = it; onImmediate() },
        hapticDoubleGapMs = hapticDoubleGapMs,
        onHapticDoubleGapMs = { hapticDoubleGapMs = it; onDebounced() },
        hapticSlideBrakePulse = hapticSlideBrakePulse,
        onHapticSlideBrakePulse = { hapticSlideBrakePulse = it; onImmediate() },
        hapticSlideDoubleGapMs = hapticSlideDoubleGapMs,
        onHapticSlideDoubleGapMs = { hapticSlideDoubleGapMs = it; onDebounced() },
    )
}

@Composable
internal fun rememberHyperOpenConfigState(
    initialConfig: HyperOpenConfig,
    softGlassSupported: Boolean,
): HyperOpenConfigState = remember {
    HyperOpenConfigState(initialConfig, softGlassSupported)
}
