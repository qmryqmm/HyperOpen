package io.github.qmryqmm.hyperopen.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.Color
import android.graphics.Point
import android.graphics.PointF
import android.os.Build
import android.os.Vibrator
import android.os.VibratorManager
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.factory.HyperOSMaterialFactory
import io.github.qmryqmm.hyperopen.layout.ArcFanPacking
import io.github.qmryqmm.hyperopen.layout.CircularHoneycombPacking
import io.github.qmryqmm.hyperopen.layout.FolderChildPacking
import io.github.qmryqmm.hyperopen.layout.FolderKeepAliveZone
import io.github.qmryqmm.hyperopen.layout.HollowRingPacking
import io.github.qmryqmm.hyperopen.layout.HoneycombWatchLens
import io.github.qmryqmm.hyperopen.layout.RingSectorPacking
import io.github.qmryqmm.hyperopen.layout.StockFanPacking
import io.github.qmryqmm.hyperopen.model.ShortcutItem
import io.github.qmryqmm.hyperopen.util.BubbleBlurSpec
import io.github.qmryqmm.hyperopen.util.BubblePanelAnimator
import io.github.qmryqmm.hyperopen.util.FisheyeScale
import io.github.qmryqmm.hyperopen.util.FolderChildAnimator
import io.github.qmryqmm.hyperopen.view.BubbleInteractionHelper
import io.github.qmryqmm.hyperopen.view.CircularBubbleView
import io.github.qmryqmm.hyperopen.view.CircularRegionBackdropView
import io.github.qmryqmm.hyperopen.view.FodCustomIconView
import io.github.qmryqmm.hyperopen.view.SectorOverlayView
import io.github.qmryqmm.hyperopen.view.WatchSelectionRingView
import io.github.qmryqmm.hyperopen.view.CustomHyperOpenContainer
import io.github.qmryqmm.hyperopen.view.HintTextStyler
import io.github.qmryqmm.hyperopen.view.StrokeTextView
import io.github.qmryqmm.hyperopen.view.ViewMaterialController

/**
 * 整体指纹快捷面板高保真预览与拖拽排版视图，复用 SystemUI 同源渲染组件确保所见即所得。
 * 支持按住指纹展开、手指滑动鱼眼预览、长按进入拖拽排版以及市场纯内存沙箱预览。
 */
class HyperOpenPreviewView(
    context: Context,
    private var config: HyperOpenConfig,
    private val onBackClick: () -> Unit,
    private val onOrderChanged: (List<ShortcutItem>) -> Unit,
    /** 面板显隐变化回调（全屏模糊 / 压暗门控用） */
    private val onPanelVisibleChanged: ((Boolean) -> Unit)? = null,
    /** 「始终显示面板」开关：true 时面板常驻，无需按住指纹按钮，可直接长按排版 / 滑动预览 */
    private var alwaysShowPanel: Boolean = false,
    private val onHeaderTopMarginChanged: (Float) -> Unit = {},
) : FrameLayout(context) {

    private var resolvedStyle = HyperOSMaterialFactory.resolveActiveStyle(context, config.materialStyle)
    private var vibrator: Vibrator? = null

    private lateinit var topHeaderContainer: LinearLayout
    private lateinit var headerPill: LinearLayout
    private lateinit var headerTitle: TextView
    private lateinit var headerSubtitle: TextView
    private lateinit var editBanner: TextView
    /** 顶部提示胶囊背景控制器（与真机 CustomHyperOpenContainer 同源：统一材质参数 + blur 生命周期） */
    private var headerPillBackdrop: io.github.qmryqmm.hyperopen.view.HeaderPillBackdrop? = null
    private val previewMaterialControllers = java.util.WeakHashMap<View, ViewMaterialController>()
    private val headerHeightLongPressRunnable = Runnable {
        headerHeightDragging = true
        editingHeaderHeight = true
        enterEditMode()
    }
    private var headerHeightDragging = false
    private var headerHeightGestureActive = false
    private var editingHeaderHeight = false
    private var headerDragStartRawY = 0f
    private var headerDragStartTopMargin = 0f

    private lateinit var regionBackdrop: CircularRegionBackdropView
    /** 全屏扇区分隔虚线覆盖层（独立于圆形底衬，虚线可延伸到屏幕外） */
    private lateinit var sectorOverlay: SectorOverlayView
    private lateinit var bubblesContainer: FrameLayout
    /** Apple Watch 平移模式顶层选中外高光环覆盖层（位于气泡容器上方，避免改根裁切引发闪烁） */
    private lateinit var watchSelectionRing: WatchSelectionRingView
    private val bubbleViews = mutableListOf<CircularBubbleView>()
    private val stockSpecs = mutableListOf<StockFanPacking.StockItemSpec>()
    private val activeShortcuts = mutableListOf<ShortcutItem>()
    private val gridPoints = mutableListOf<PointF>()

    private var lastFodX = 0f
    private var lastFodY = 0f
    private var lastRegionCenterX = 0f
    private var lastRegionCenterY = 0f
    private var lastRegionDiameterPx = 0f

    // 面板显隐与按住展开状态机
    /** 当前面板是否处于展开可见态（变化时回调 [onPanelVisibleChanged]，供全屏模糊/压暗门控） */
    private var panelVisibleInternal: Boolean = false
    private var panelVisible: Boolean
        get() = panelVisibleInternal
        set(value) {
            if (panelVisibleInternal != value) {
                panelVisibleInternal = value
                onPanelVisibleChanged?.invoke(value)
            }
        }
    /** 手指是否正按在「指纹按钮」上 */
    private var fingerprintHolding: Boolean = false
    /** 按住后等待 showDelayMs 再展开的任务 */
    private val expandRunnable = Runnable {
        if (fingerprintHolding && !alwaysShowPanel && !panelVisible) {
            showPanel(animated = true)
        }
    }
    /** 入场动画期间暂存最后悬停坐标，动画结束后再补一次选中计算以避免缩放冲突。 */
    private var panelExpandAnimating: Boolean = false
    private var pendingHoverX: Float = 0f
    private var pendingHoverY: Float = 0f
    private var hasPendingHover: Boolean = false
    private val finishExpandGateRunnable = Runnable {
        panelExpandAnimating = false
        if (fingerprintHolding && panelVisible && hasPendingHover) {
            hasPendingHover = false
            handleFingerHover(pendingHoverX, pendingHoverY)
        }
    }
    /** 指纹按钮容器（位于 FOD 指纹中心，隐藏态时可见；自身保持透明不挂材质） */
    private var fingerprintButton: FrameLayout? = null
    /** 原生兜底锁形图标与毛玻璃圆底 */
    private var fingerprintStockBackdrop: FrameLayout? = null
    /** 自定义指纹图标（静态图 / GIF / 动态 WebP） */
    private var fingerprintCustomView: FodCustomIconView? = null
    /** 当前是否处于自定义指纹图标模式（LOADING 或 READY） */
    private var fingerprintCustomActive: Boolean = false
    /** 缓存的物理指纹图标基准尺寸（px） */
    private var cachedFodBaseSizePx: Int = 0
    /** 退场动画期间的标记，避免重复触发 */
    private var isDismissing: Boolean = false
    private var dismissGeneration: Int = 0
    private var pendingDismissComplete: (() -> Unit)? = null

    private var currentSelectedBubble: CircularBubbleView? = null
    private var pendingFolderBubble: CircularBubbleView? = null
    private var activeFolderBubble: CircularBubbleView? = null
    private var activeFolderSelected: Boolean = false
    private var suppressReexpandFolderBubble: CircularBubbleView? = null
    private var activeFolderKeepAlive: FolderKeepAliveZone? = null
    private val folderSubBubbles = mutableListOf<CircularBubbleView>()
    private val collapsingSubBubbles = mutableListOf<CircularBubbleView>()
    private var hasLastTouch: Boolean = false
    private var lastTouchX: Float = 0f
    private var lastTouchY: Float = 0f
    /** 图标幻影层：气泡压盖时在玻璃内显示邻居磨砂虚影（除自身录制，与真机同源） */
    private val ghostLayer = io.github.qmryqmm.hyperopen.view.IconGhostLayer(bubbleViews, folderSubBubbles, 1.5f)
    private var currentSelectedSubBubble: CircularBubbleView? = null

    private val folderHoverRunnable = Runnable {
        val target = pendingFolderBubble
        if (target != null && target == currentSelectedBubble && !isEditMode && !isDraggingActive) {
            expandFolder(target)
        }
    }

    private val folderCollapseRunnable = Runnable {
        if (!isDismissing && !isEditMode && !isDraggingActive && isTouching &&
            activeFolderBubble != null && activeFolderSelected && folderSubBubbles.isNotEmpty()
        ) {
            collapseActiveFolderByHover()
        }
    }
    /** 空心圆环扇区触发模式的几何规格（非扇区模式时为 null） */
    private var ringSectorSpec: RingSectorPacking.Result? = null
    // Apple Watch 蜂窝平移模式状态
    private val watchPoseTmp = HoneycombWatchLens.BubblePose()
    private var rootPanBounds: HoneycombWatchLens.PanBounds? = null
    private var rootPanX = 0f
    private var rootPanY = 0f
    private var hasPanAnchor = false
    private var panAnchorTouchX = 0f
    private var panAnchorTouchY = 0f
    private var panSelectionActivated = false
    private var folderPanBounds: HoneycombWatchLens.PanBounds? = null
    private var folderPanX = 0f
    private var folderPanY = 0f
    private var folderPanAnchorTouchX = 0f
    private var folderPanAnchorTouchY = 0f
    // Apple Watch 文件夹两阶段动画状态（吸入 -> 弹出；收拢 -> 弹出）
    private var watchFolderTransitionGen = 0
    private var watchFolderAbsorbing = false
    private var watchAbsorbStartTouchX = 0f
    private var watchAbsorbStartTouchY = 0f
    private var watchFolderChildExpanding = false
    private var watchFolderCollapsing = false
    private var rootEmergeAnimator: android.animation.ValueAnimator? = null
    private var rootEmergeProgress = 1f
    private var rootEmergeOriginX = 0f
    private var rootEmergeOriginY = 0f
    private var rootEmergeAnchorBubble: CircularBubbleView? = null
    private var rootEmergeAnchorStartScale = 1f

    // 拖拽排版相关状态
    var isEditMode: Boolean = false
        private set
    private var isTouching: Boolean = false
    private var draggingBubble: CircularBubbleView? = null
    private var dragTouchStartX = 0f
    private var dragTouchStartY = 0f
    private var isDraggingActive = false
    private val longPressRunnable = Runnable {
        val target = pendingPressBubble
        removeCallbacks(folderHoverRunnable)
        cancelFolderCollapseHover()
        pendingFolderBubble = null
        suppressReexpandFolderBubble = null
        dismissFolderSubBubbles()
        // 扇区触发模式下允许自定义排版，但自动禁用图标吸附开关
        if (target != null && !sandboxMode && !isEditMode && !isDraggingActive) {
            currentSelectedBubble?.setSelectedState(false)
            currentSelectedBubble = null
            enterEditMode(target)
        }
    }
    private var pendingPressBubble: CircularBubbleView? = null

    // 排版模式下的图标吸附开关（持久化到 hyperopen_ui_state/snap_enabled）
    var snapEnabled: Boolean = true
        private set
    private var snapToggleButton: TextView? = null
    private var alwaysShowToggleButton: TextView? = null
    /** 预览松手是否真正执行选中的快捷方式（默认关闭，避免调参时误启动） */
    private var executeShortcutOnRelease: Boolean = false
    private var executeToggleButton: TextView? = null
    /** 纯内存沙箱预览模式：禁用长按编辑与拖拽，保留真实材质、鱼眼与松手执行开关。 */
    private var sandboxMode: Boolean = false
    private val freePlacedBubbles = mutableSetOf<CircularBubbleView>()

    // 会话布局快照：进入界面/保存后捕获，用于返回键退出时判断是否存在未保存的排版修改
    private data class LayoutSig(val id: String, val offX: Float, val offY: Float)
    private var sessionSnapshot: List<LayoutSig> = emptyList()
    // 各快捷项进入会话时的原始偏移（item 与 MainActivity 列表共享对象，放弃修改时据此还原字段）
    private var pristineOffsets: Map<String, FloatArray> = emptyMap()
    private var pristineHeaderTopMargin: Int = config.headerTopMargin.coerceIn(24, 360)
    private var sessionSnapshotHeaderTopMargin: Int = config.headerTopMargin.coerceIn(24, 360)
    private var tentativeHeaderTopMargin: Int? = null

    init {
        snapEnabled = loadSnapEnabled()
        alwaysShowPanel = loadAlwaysShowPanel()
        executeShortcutOnRelease = loadExecuteShortcutOnRelease()
        initVibrator()
        initViews()
    }

    private fun loadSnapEnabled(): Boolean {
        return try {
            context.getSharedPreferences("hyperopen_ui_state", Context.MODE_PRIVATE)
                .getBoolean("snap_enabled", true)
        } catch (_: Throwable) {
            true
        }
    }

    private fun persistSnapEnabled() {
        try {
            context.getSharedPreferences("hyperopen_ui_state", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("snap_enabled", snapEnabled)
                .apply()
        } catch (_: Throwable) {}
    }

    /** 「面板常驻」开关跨会话记忆（与 snap_enabled 同一 SharedPreferences） */
    private fun loadAlwaysShowPanel(): Boolean {
        return try {
            context.getSharedPreferences("hyperopen_ui_state", Context.MODE_PRIVATE)
                .getBoolean("always_show_panel", false)
        } catch (_: Throwable) {
            false
        }
    }

    private fun persistAlwaysShowPanel() {
        try {
            context.getSharedPreferences("hyperopen_ui_state", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("always_show_panel", alwaysShowPanel)
                .apply()
        } catch (_: Throwable) {}
    }

    /** 「松手执行」开关跨会话记忆：默认关闭，避免在预览调参时意外启动应用 */
    private fun loadExecuteShortcutOnRelease(): Boolean {
        return try {
            context.getSharedPreferences("hyperopen_ui_state", Context.MODE_PRIVATE)
                .getBoolean("execute_shortcut_on_release", false)
        } catch (_: Throwable) {
            false
        }
    }

    private fun persistExecuteShortcutOnRelease() {
        try {
            context.getSharedPreferences("hyperopen_ui_state", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("execute_shortcut_on_release", executeShortcutOnRelease)
                .apply()
        } catch (_: Throwable) {}
    }

    private fun initVibrator() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibrator = vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Throwable) {}
    }

    private fun triggerHaptic() {
        CustomHyperOpenContainer.performConfiguredHaptic(context, vibrator, config, false)
    }

    private fun triggerSlideHaptic() {
        CustomHyperOpenContainer.performConfiguredHaptic(context, vibrator, config, true)
    }

    private var lastLayoutW = 0
    private var lastLayoutH = 0

    private fun initViews() {
        clipChildren = false
        clipToPadding = false
        refreshBackdropMask()

        // 顶部提示胶囊与编辑横幅
        buildHeader()

        // 圆形区域底衬（硬件模糊）
        regionBackdrop = CircularRegionBackdropView(context)
        regionBackdrop.setSystemBlurEnabled(true)
        regionBackdrop.setStyle(resolvedStyle)
        addView(regionBackdrop)

        // 全屏扇区分隔虚线覆盖层
        sectorOverlay = SectorOverlayView(context)
        addView(sectorOverlay)

        // 气泡容器
        bubblesContainer = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        addView(bubblesContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        watchSelectionRing = WatchSelectionRingView(context)
        addView(watchSelectionRing, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // 左上角悬浮返回按钮
        buildFloatingBackButton()

        // 右上角吸附开关（仅排版模式可见）
        buildSnapToggleButton()

        // 右上角「面板常驻」开关
        buildAlwaysShowToggleButton()

        // 右上角「松手执行」开关
        buildExecuteToggleButton()

        // FOD 指纹中心按压按钮
        buildFingerprintButton()
        refreshFloatingBackButtonBackground()

        // 在首次测量前建立气泡视图树
        setupLayout()

        // 置顶提示胶囊与悬浮控制按钮
        topHeaderContainer.bringToFront()
        floatingBackButton?.bringToFront()
        snapToggleButton?.bringToFront()
        alwaysShowToggleButton?.bringToFront()
        executeToggleButton?.bringToFront()
        fingerprintButton?.bringToFront()
    }

    private var floatingBackButton: FrameLayout? = null

    private fun buildFloatingBackButton() {
        val btnSize = dpToPx(40f).toInt()
        val backBtn = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                // 统一由宿主返回回调触发保存确认弹窗，不在此直接提交未结算状态
                onBackClick()
            }
        }

        val iconView = android.widget.ImageView(context).apply {
            val arrowDrawable = io.github.qmryqmm.hyperopen.view.IconGlyphFactory.createGlyph("arrow_left", 0xFFFFFFFF.toInt())
            setImageDrawable(arrowDrawable)
            val p = dpToPx(10f).toInt()
            setPadding(p, p, p, p)
        }
        backBtn.addView(iconView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val btnLp = LayoutParams(btnSize, btnSize).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = dpToPx(18f).toInt()
            topMargin = dpToPx(46f).toInt()
        }
        addView(backBtn, btnLp)
        floatingBackButton = backBtn
    }

    private fun snapToggleText(): String = when {
        isRingSectorActive() -> "图标吸附：已锁定"
        snapEnabled -> "图标吸附：开"
        else -> "图标吸附：关"
    }

    private fun alwaysShowToggleText(): String =
        if (alwaysShowPanel) "面板常驻：开" else "面板常驻：关"

    private fun executeToggleText(): String =
        if (executeShortcutOnRelease) "松手执行：开" else "松手执行：关"

    private fun buildSnapToggleButton() {
        val btn = TextView(context).apply {
            text = snapToggleText()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            val padH = dpToPx(14f).toInt()
            setPadding(padH, 0, padH, 0)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    if (view.width <= 0 || view.height <= 0) return
                    outline.setRoundRect(0, 0, view.width, view.height, Math.min(view.width, view.height) / 2f)
                    outline.alpha = 0f
                }
            }
            clipToOutline = true
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            setOnClickListener {
                if (isRingSectorActive()) {
                    // 扇区触发模式下禁止关闭图标吸附
                    triggerHaptic()
                    return@setOnClickListener
                }
                snapEnabled = !snapEnabled
                persistSnapEnabled()
                text = snapToggleText()
                triggerHaptic()
                if (snapEnabled) {
                    // 重新开启吸附：所有被自由摆放的图标立即归位到蜂窝槽位
                    snapAllBubblesToGrid(animated = true)
                }
            }
        }
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, dpToPx(40f).toInt()).apply {
            gravity = Gravity.TOP or Gravity.END
            rightMargin = dpToPx(18f).toInt()
            topMargin = dpToPx(46f).toInt()
        }
        addView(btn, lp)
        snapToggleButton = btn
    }

    /** 「面板常驻」开关：开启后面板常驻可见，可直接滑动预览或长按排版。 */
    private fun buildAlwaysShowToggleButton() {
        val btn = TextView(context).apply {
            text = alwaysShowToggleText()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            val padH = dpToPx(14f).toInt()
            setPadding(padH, 0, padH, 0)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    if (view.width <= 0 || view.height <= 0) return
                    outline.setRoundRect(0, 0, view.width, view.height, Math.min(view.width, view.height) / 2f)
                    outline.alpha = 0f
                }
            }
            clipToOutline = true
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setAlwaysShowPanel(!alwaysShowPanel)
                triggerHaptic()
            }
        }
        // 位于图标吸附开关正下方（吸附开关 46dp 顶距 + 40dp 高 + 8dp 间距）
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, dpToPx(40f).toInt()).apply {
            gravity = Gravity.TOP or Gravity.END
            rightMargin = dpToPx(18f).toInt()
            topMargin = dpToPx(94f).toInt()
        }
        addView(btn, lp)
        alwaysShowToggleButton = btn
    }

    /** 「松手执行」开关：控制预览滑动选中松手后是否真正执行快捷方式。 */
    private fun buildExecuteToggleButton() {
        val btn = TextView(context).apply {
            text = executeToggleText()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            val padH = dpToPx(14f).toInt()
            setPadding(padH, 0, padH, 0)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    if (view.width <= 0 || view.height <= 0) return
                    outline.setRoundRect(0, 0, view.width, view.height, Math.min(view.width, view.height) / 2f)
                    outline.alpha = 0f
                }
            }
            clipToOutline = true
            isClickable = true
            isFocusable = true
            setOnClickListener {
                executeShortcutOnRelease = !executeShortcutOnRelease
                persistExecuteShortcutOnRelease()
                text = executeToggleText()
                if (::headerTitle.isInitialized && ::headerSubtitle.isInitialized &&
                    currentSelectedBubble == null && activeFolderBubble == null && !isEditMode
                ) {
                    headerSubtitle.text = defaultHeaderSubtitle()
                }
                triggerHaptic()
                android.widget.Toast.makeText(
                    context,
                    if (executeShortcutOnRelease) {
                        "松手执行已开启：滑动选中后松手将直接启动应用"
                    } else {
                        "松手执行已关闭：只预览选中效果，不启动应用"
                    },
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
        // 位于「面板常驻」开关正下方（面板常驻 94dp 顶距 + 40dp 高 + 8dp 间距）
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, dpToPx(40f).toInt()).apply {
            gravity = Gravity.TOP or Gravity.END
            rightMargin = dpToPx(18f).toInt()
            topMargin = dpToPx(142f).toInt()
        }
        addView(btn, lp)
        executeToggleButton = btn
    }

    /** 隐藏态下显示在 FOD 指纹中心的按压按钮：按住 showDelayMs 后展开，松手收起。 */
    private fun buildFingerprintButton() {
        val defaultSize = dpToPx(72f).toInt()
        val btn = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            isClickable = true
            isFocusable = true
        }
        val stockBackdrop = FrameLayout(context).apply {
            alpha = 0.92f
        }
        val iconView = android.widget.ImageView(context).apply {
            setImageDrawable(
                io.github.qmryqmm.hyperopen.view.IconGlyphFactory.createGlyph("lock", 0xFFFFFFFF.toInt())
            )
            val p = dpToPx(16f).toInt()
            setPadding(p, p, p, p)
        }
        stockBackdrop.addView(iconView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        btn.addView(
            stockBackdrop,
            LayoutParams(defaultSize, defaultSize, Gravity.CENTER)
        )

        val customSize = dpToPx(64f).toInt()
        val customView = FodCustomIconView(context).apply {
            visibility = View.GONE
            onVisualStateChanged = { state, targetSizePx ->
                applyFingerprintVisualState(state, targetSizePx)
            }
        }
        btn.addView(
            customView,
            LayoutParams(customSize, customSize, Gravity.CENTER)
        )

        // 精确的 FOD 位置需等首次测量后由 calculateFodCoordinates 写入；此处先给屏幕底部兜底
        val lp = LayoutParams(defaultSize, defaultSize).apply {
            leftMargin = (resources.displayMetrics.widthPixels / 2f - defaultSize / 2f).toInt()
            topMargin = (resources.displayMetrics.heightPixels * BubbleBlurSpec.FOD_CENTER_Y_RATIO - defaultSize / 2f).toInt()
        }
        addView(btn, lp)
        fingerprintButton = btn
        fingerprintStockBackdrop = stockBackdrop
        fingerprintCustomView = customView
        syncCustomFingerprintIcon()
    }

    /** 读取设备物理指纹图标基准边长（px），依次回退 SystemProperties / MiuiGxzwUtils / 64dp。 */
    private fun resolveFodIconBaseSizePx(): Int {
        if (cachedFodBaseSizePx > 0) return cachedFodBaseSizePx
        var resolved = 0
        try {
            val spClass = Class.forName("android.os.SystemProperties")
            val getMethod = spClass.getMethod("get", String::class.java, String::class.java)
            val sizeStr = (getMethod.invoke(null, "persist.vendor.sys.fp.fod.size.width_height", "") as? String)?.trim().orEmpty()
            if (sizeStr.contains(",")) {
                val parts = sizeStr.split(",")
                val fw = parts[0].trim().toFloat()
                val fh = parts[1].trim().toFloat()
                val maxEdge = Math.round(Math.max(fw, fh))
                if (maxEdge > 0) {
                    resolved = maxEdge
                }
            }
        } catch (_: Throwable) {}
        if (resolved <= 0) {
            try {
                val utilsClass = Class.forName("com.miui.keyguard.biometrics.fod.MiuiGxzwUtils")
                val calcMethod = utilsClass.getMethod("caculateGxzwIconSize", Context::class.java)
                calcMethod.invoke(null, context)
                val iconW = utilsClass.getField("GXZW_ICON_WIDTH").getInt(null)
                val iconH = utilsClass.getField("GXZW_ICON_HEIGHT").getInt(null)
                val maxEdge = Math.max(iconW, iconH)
                if (maxEdge > 0) {
                    resolved = maxEdge
                }
            } catch (_: Throwable) {}
        }
        if (resolved <= 0) {
            resolved = dpToPx(64f).toInt()
        }
        cachedFodBaseSizePx = resolved
        return resolved
    }

    private fun syncCustomFingerprintIcon() {
        val customView = fingerprintCustomView ?: return
        val spec = FodCustomIconView.resolveSlotSpec(config)
        val basePx = resolveFodIconBaseSizePx()
        val dm = resources.displayMetrics
        val maxAllowedPx = (Math.min(dm.widthPixels, dm.heightPixels) * 0.67f).toInt()
            .coerceAtLeast(dpToPx(120f).toInt())
        customView.updateSpec(spec, basePx, maxAllowedPx)
        applyCustomFingerprintTranslation(spec, basePx)
    }

    private fun applyCustomFingerprintTranslation(
        spec: FodCustomIconView.SlotSpec?,
        basePx: Int,
    ) {
        val customView = fingerprintCustomView ?: return
        if (spec != null && spec.cropShape == HyperOpenConfig.FOD_ICON_CROP_ORIGINAL) {
            customView.translationX = spec.offsetX * basePx
            customView.translationY = spec.offsetY * basePx
        } else {
            customView.translationX = 0f
            customView.translationY = 0f
        }
    }

    private fun applyFingerprintVisualState(
        state: FodCustomIconView.VisualState,
        targetSizePx: Int,
    ) {
        val useCustom = state == FodCustomIconView.VisualState.LOADING ||
            state == FodCustomIconView.VisualState.READY
        fingerprintCustomActive = useCustom

        fingerprintStockBackdrop?.let { stock ->
            if (useCustom) {
                stock.visibility = View.GONE
                previewMaterialControllers.remove(stock)?.release()
                stock.background = null
                stock.foreground = null
            } else {
                stock.visibility = View.VISIBLE
                applyPreviewMaterial(stock, HyperOSMaterialFactory.SHAPE_CIRCLE, HyperOpenConfig.COMPONENT_BUBBLE)
            }
        }

        fingerprintCustomView?.let { custom ->
            custom.visibility = if (state == FodCustomIconView.VisualState.READY) View.VISIBLE else View.GONE
            val lp = custom.layoutParams as? LayoutParams
            if (lp != null && (lp.width != targetSizePx || lp.height != targetSizePx || lp.gravity != Gravity.CENTER)) {
                lp.width = targetSizePx
                lp.height = targetSizePx
                lp.gravity = Gravity.CENTER
                custom.layoutParams = lp
            }
            applyCustomFingerprintTranslation(FodCustomIconView.resolveSlotSpec(config), resolveFodIconBaseSizePx())
        }

        fingerprintButton?.let { btn ->
            val minTouchSize = dpToPx(72f).toInt()
            val containerSize = if (useCustom) Math.max(minTouchSize, targetSizePx) else minTouchSize
            val lp = btn.layoutParams as? LayoutParams
            if (lp != null && (lp.width != containerSize || lp.height != containerSize)) {
                lp.width = containerSize
                lp.height = containerSize
                btn.layoutParams = lp
                repositionFingerprintButton()
            }
        }
    }

    /** 首次测量 / FOD 坐标变化时把指纹按钮摆到与真实一致的指纹中心。 */
    private fun repositionFingerprintButton() {
        val btn = fingerprintButton ?: return
        val lp = btn.layoutParams as? LayoutParams ?: return
        val size = if (lp.width > 0) lp.width else dpToPx(72f).toInt()
        val cx = if (lastFodX > 0f) lastFodX else resources.displayMetrics.widthPixels / 2f
        val cy = if (lastFodY > 0f) lastFodY else resources.displayMetrics.heightPixels * BubbleBlurSpec.FOD_CENTER_Y_RATIO
        lp.leftMargin = (cx - size / 2f).toInt()
        lp.topMargin = (cy - size / 2f).toInt()
        btn.layoutParams = lp
    }

    /**
     * 管理指纹按钮可见性与触摸态：展开中设 alpha=0 但保持 VISIBLE，
     * 避免改为 GONE 触发系统补发 ACTION_CANCEL 打断当前手势。
     */
    private fun updateFingerprintButtonState() {
        val btn = fingerprintButton ?: return
        when {
            alwaysShowPanel -> {
                btn.visibility = View.GONE
                btn.alpha = 1f
            }
            panelVisible -> {
                btn.visibility = View.VISIBLE
                btn.alpha = 0f
            }
            else -> {
                btn.visibility = View.VISIBLE
                btn.alpha = 1f
            }
        }
        fingerprintCustomView?.setPlaybackAllowed(!alwaysShowPanel && !panelVisible)
    }

    /** 两阶段退场第一阶段：仅取消悬停/长按任务并立即清理子气泡，保留主气泡选中放大态与模糊。 */
    fun prepareForDismiss() {
        cancelWatchFolderTransitions()
        removeCallbacks(folderHoverRunnable)
        cancelFolderCollapseHover()
        removeCallbacks(longPressRunnable)
        removeCallbacks(headerHeightLongPressRunnable)
        pendingFolderBubble = null
        suppressReexpandFolderBubble = null
        pendingPressBubble = null
        dismissFolderSubBubbles(animated = false)
        for (b in bubbleViews) {
            b.setActiveFolderLayer(false)
        }
    }

    /** 立即结束正在进行的退场动画（清理面板并确保未执行动作最多执行一次）。 */
    private fun finishPendingDismissNow() {
        cancelWatchFolderTransitions()
        val pending = pendingDismissComplete
        pendingDismissComplete = null
        isDismissing = false
        dismissGeneration++
        for (b in bubbleViews) {
            b.animate().setListener(null).setUpdateListener(null).cancel()
            b.endExternalScaleAnimation()
            b.clearFisheyeTakeover()
        }
        panelVisible = false
        setPanelChromeVisible(false)
        resetHoverSelection()
        BubblePanelAnimator.applyHiddenState(bubbleViews, lastFodX, lastFodY)
        updateFingerprintButtonState()
        pending?.invoke()
    }

    /** 展开面板：播放与真实同源的入场动画，并通知 Compose 层恢复毛玻璃。 */
    private fun showPanel(animated: Boolean) {
        if (isDismissing || pendingDismissComplete != null) {
            finishPendingDismissNow()
        }
        isDismissing = false
        dismissGeneration++
        hasLastTouch = false
        suppressReexpandFolderBubble = null
        resetWatchPanState()
        if (isHoneycombWatchMode() && fingerprintHolding) {
            panAnchorTouchX = dragTouchStartX
            panAnchorTouchY = dragTouchStartY
            hasPanAnchor = true
        }
        panelVisible = true
        updateFingerprintButtonState()
        setPanelChromeVisible(true)
        removeCallbacks(finishExpandGateRunnable)
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        val regionRadiusPx = lastRegionDiameterPx / 2f
        val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.clear()
        }
        if (animated) {
            // 与真机面板弹出时机对齐：展开瞬间触发一次配置触觉反馈
            triggerHaptic()
            val expandMs = Math.max(0, config.animDurationMs)
            panelExpandAnimating = expandMs > 0
            hasPendingHover = false
            if (isHoneycombWatchMode()) {
                BubblePanelAnimator.playWatchExpand(
                    bubbleViews, lastFodX, lastFodY,
                    lastFodX, lastRegionCenterY, regionRadiusPx, iconSizePx, influenceRadiusPx, config
                )
            } else {
                BubblePanelAnimator.playExpand(bubbleViews, lastFodX, lastFodY, config)
            }
            if (panelExpandAnimating) {
                postDelayed(finishExpandGateRunnable, expandMs.toLong() + 100L)
            }
        } else {
            panelExpandAnimating = false
            hasPendingHover = false
            if (isHoneycombWatchMode()) {
                BubblePanelAnimator.applyWatchShownState(
                    bubbleViews, lastFodX, lastRegionCenterY, regionRadiusPx, iconSizePx, influenceRadiusPx, config
                )
            } else {
                BubblePanelAnimator.applyShownState(bubbleViews)
            }
        }
    }

    /** 收起面板：两阶段退场（先快照并清理子气泡，退场回调中再复位主气泡与状态）。 */
    private fun hidePanel(
        animated: Boolean,
        selectedBubble: CircularBubbleView? = null,
        onDismissFinished: (() -> Unit)? = null,
    ) {
        if (isDismissing) {
            if (!animated) {
                finishPendingDismissNow()
            }
            return
        }
        removeCallbacks(finishExpandGateRunnable)
        panelExpandAnimating = false
        hasPendingHover = false
        // 排版模式下先退出，避免退场动画与拖拽状态冲突
        if (isEditMode) exitEditMode()

        val snapshotBubble = selectedBubble
            ?: if (resolveSelectedShortcut() != null) currentSelectedBubble else null

        prepareForDismiss()
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.clear()
        }
        isDismissing = false
        val gen = ++dismissGeneration
        val executed = AtomicBoolean(false)
        val executeOnce: () -> Unit = {
            if (executed.compareAndSet(false, true)) {
                onDismissFinished?.invoke()
            }
        }

        if (animated && config.dismissAnimEnabled && bubbleViews.isNotEmpty()) {
            isDismissing = true
            pendingDismissComplete = executeOnce
            BubblePanelAnimator.playDismiss(
                bubbleViews, snapshotBubble, lastFodX, lastFodY, config
            ) {
                if (gen != dismissGeneration) return@playDismiss
                pendingDismissComplete = null
                isDismissing = false
                dismissGeneration++
                panelVisible = false
                updateFingerprintButtonState()
                setPanelChromeVisible(false)
                resetHoverSelection()
                BubblePanelAnimator.applyHiddenState(bubbleViews, lastFodX, lastFodY)
                executeOnce()
            }
        } else {
            pendingDismissComplete = null
            isDismissing = false
            panelVisible = false
            updateFingerprintButtonState()
            setPanelChromeVisible(false)
            resetHoverSelection()
            BubblePanelAnimator.applyHiddenState(bubbleViews, lastFodX, lastFodY)
            executeOnce()
        }
    }

    /** 隐藏态下收敛顶部提示 / 圆形底衬 / 扇区线，只保留指纹按钮与壁纸。 */
    private fun setPanelChromeVisible(visible: Boolean) {
        if (::topHeaderContainer.isInitialized) {
            topHeaderContainer.visibility = if (visible) View.VISIBLE else View.GONE
        }
        if (::regionBackdrop.isInitialized) {
            val showRegion = visible && config.showRegionBg && config.layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK
            if (showRegion) {
                regionBackdrop.visibility = View.VISIBLE
                regionBackdrop.prepareForUse()
            } else {
                regionBackdrop.reset()
                regionBackdrop.visibility = View.GONE
            }
        }
        if (::sectorOverlay.isInitialized) {
            sectorOverlay.visibility = if (visible) View.VISIBLE else View.GONE
        }
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.visibility = if (visible) View.VISIBLE else View.GONE
            if (!visible) watchSelectionRing.clear()
        }
        snapToggleButton?.let {
            if (!visible) {
                it.animate().cancel()
                it.visibility = View.GONE
            }
        }
        // 「面板常驻」开关永远可见，便于随时切回按住模式
    }

    /** 由「面板常驻」开关驱动。 */
    fun setAlwaysShowPanel(enabled: Boolean) {
        // 不按同值早退，确保初始化阶段 alwaysShowPanel=true 时视图状态也能正确同步
        val changed = alwaysShowPanel != enabled
        alwaysShowPanel = enabled
        alwaysShowToggleButton?.let {
            it.text = alwaysShowToggleText()
            if (!changed) return@let
        }
        persistAlwaysShowPanel()
        if (!changed && panelVisible == enabled) return
        removeCallbacks(expandRunnable)
        removeCallbacks(finishExpandGateRunnable)
        fingerprintHolding = false
        panelExpandAnimating = false
        hasPendingHover = false
        isTouching = false
        if (isDismissing || pendingDismissComplete != null) {
            finishPendingDismissNow()
        }
        if (enabled) {
            // 常驻：直接显示终态，可继续长按排版 / 滑动预览
            showPanel(animated = false)
        } else {
            // 切回按住触发前先退出编辑并复位拖拽状态
            if (isEditMode) {
                exitEditMode()
            }
            if (isDraggingActive) {
                isDraggingActive = false
                draggingBubble = null
            }
            resetHoverSelection()
            isDismissing = false
            dismissGeneration++
            panelVisible = false
            setPanelChromeVisible(false)
            BubblePanelAnimator.applyHiddenState(bubbleViews, lastFodX, lastFodY)
        }
        updateFingerprintButtonState()
    }

    /** 当前面板是否可见（供 Compose 层读取，决定压暗层是否绘制）。 */
    fun isPanelVisible(): Boolean = panelVisible

    private fun isHoneycombWatchMode(): Boolean =
        config.layoutStyle == HyperOpenConfig.LAYOUT_HONEYCOMB && config.honeycombPanMode

    private fun isSelectionRingEnabled(): Boolean = config.selectedIconRingEnabled

    private fun cancelWatchFolderTransitions() {
        watchFolderTransitionGen++
        watchFolderAbsorbing = false
        watchFolderChildExpanding = false
        watchFolderCollapsing = false
        val anim = rootEmergeAnimator
        rootEmergeAnimator = null
        anim?.cancel()
        rootEmergeProgress = 1f
        rootEmergeAnchorBubble = null
        rootEmergeAnchorStartScale = 1f
    }

    private fun resetWatchPanState() {
        cancelWatchFolderTransitions()
        rootPanX = 0f
        rootPanY = 0f
        hasPanAnchor = false
        panAnchorTouchX = 0f
        panAnchorTouchY = 0f
        panSelectionActivated = false
        folderPanX = 0f
        folderPanY = 0f
        folderPanAnchorTouchX = 0f
        folderPanAnchorTouchY = 0f
        folderPanBounds = null
    }

    private fun recomputeRootPanBounds(regionCenterY: Float, iconSizePx: Float, spacingPx: Float) {
        val pts = bubbleViews.map { PointF(it.targetX, it.targetY) }
        val cancelMargin = maxOf(iconSizePx * 1.10f, spacingPx * 0.95f)
        rootPanBounds = HoneycombWatchLens.computePanBounds(pts, lastFodX, regionCenterY, cancelMargin)
    }

    private fun defaultHeaderTitle(): String =
        if (isHoneycombWatchMode()) "拖动面板选择快捷方式" else "滑动选择快捷方式"

    private fun defaultHeaderSubtitle(): String = when {
        sandboxMode && executeShortcutOnRelease -> if (isHoneycombWatchMode()) {
            "沙箱预览模式 · 将目标移至中心后松手直接打开"
        } else {
            "沙箱预览模式 · 移至目标图标后松手直接打开"
        }
        sandboxMode -> "沙箱预览模式 · 松手仅收起不触发动作"
        isHoneycombWatchMode() -> "将目标移至中心后松手直接打开"
        else -> "移至目标图标后松手直接打开"
    }

    /** 切换纯内存沙箱预览模式：开启时禁用长按排版与拖拽，关闭时恢复编辑能力。 */
    fun setSandboxMode(enabled: Boolean) {
        if (sandboxMode == enabled) return
        sandboxMode = enabled
        if (enabled) {
            removeCallbacks(longPressRunnable)
            removeCallbacks(headerHeightLongPressRunnable)
            pendingPressBubble = null
            headerHeightGestureActive = false
            headerHeightDragging = false
            if (isEditMode) {
                discardLayoutChanges()
            }
            isDraggingActive = false
            draggingBubble = null
            executeToggleButton?.visibility = View.VISIBLE
            snapToggleButton?.visibility = View.GONE
            if (::editBanner.isInitialized) {
                editBanner.visibility = View.GONE
            }
            (alwaysShowToggleButton?.layoutParams as? LayoutParams)?.let { lp ->
                lp.topMargin = dpToPx(46f).toInt()
                alwaysShowToggleButton?.layoutParams = lp
            }
            (executeToggleButton?.layoutParams as? LayoutParams)?.let { lp ->
                lp.topMargin = dpToPx(94f).toInt()
                executeToggleButton?.layoutParams = lp
            }
        } else {
            executeToggleButton?.visibility = View.VISIBLE
            (alwaysShowToggleButton?.layoutParams as? LayoutParams)?.let { lp ->
                lp.topMargin = dpToPx(94f).toInt()
                alwaysShowToggleButton?.layoutParams = lp
            }
            (executeToggleButton?.layoutParams as? LayoutParams)?.let { lp ->
                lp.topMargin = dpToPx(142f).toInt()
                executeToggleButton?.layoutParams = lp
            }
        }
        if (::headerTitle.isInitialized && ::headerSubtitle.isInitialized &&
            currentSelectedBubble == null && activeFolderBubble == null && !isEditMode
        ) {
            HintTextStyler.reset(headerTitle, true, config)
            HintTextStyler.reset(headerSubtitle, false, config)
            headerTitle.text = defaultHeaderTitle()
            headerSubtitle.text = defaultHeaderSubtitle()
        }
    }

    /**
     * 将所有气泡（含被自由摆放的）归位到各自蜂窝槽位
     */
    private fun snapAllBubblesToGrid(animated: Boolean) {
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        freePlacedBubbles.clear()
        for (i in 0 until bubbleViews.size.coerceAtMost(gridPoints.size)) {
            val b = bubbleViews[i]
            b.animate().setListener(null).setUpdateListener(null).cancel()
            val pt = gridPoints[i]
            b.item.customOffsetX = 0f
            b.item.customOffsetY = 0f
            b.targetX = pt.x
            b.targetY = pt.y
            val left = (pt.x - iconSizePx / 2f).toInt()
            val top = (pt.y - iconSizePx / 2f).toInt()
            val lp = b.layoutParams as LayoutParams
            if (animated) {
                val fromX = lp.leftMargin + b.translationX
                val fromY = lp.topMargin + b.translationY
                lp.leftMargin = left
                lp.topMargin = top
                b.layoutParams = lp
                b.translationX = fromX - left
                b.translationY = fromY - top
                b.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(OvershootInterpolator(1.1f))
                    .start()
            } else {
                lp.leftMargin = left
                lp.topMargin = top
                b.layoutParams = lp
                b.translationX = 0f
                b.translationY = 0f
            }
        }
    }

    /** 刷新预览悬浮按钮背景，复用与气泡一致的 GlassParams 光学参数。 */
    private fun refreshFloatingBackButtonBackground() {
        floatingBackButton?.let { btn ->
            applyPreviewMaterial(btn, HyperOSMaterialFactory.SHAPE_CIRCLE, HyperOpenConfig.COMPONENT_BUBBLE)
        }
        fingerprintStockBackdrop?.let { stock ->
            if (fingerprintCustomActive) {
                previewMaterialControllers.remove(stock)?.release()
                stock.background = null
                stock.foreground = null
            } else {
                applyPreviewMaterial(stock, HyperOSMaterialFactory.SHAPE_CIRCLE, HyperOpenConfig.COMPONENT_BUBBLE)
            }
        }
        snapToggleButton?.let { btn ->
            applyPreviewMaterial(btn, HyperOSMaterialFactory.SHAPE_CAPSULE, HyperOpenConfig.COMPONENT_HEADER)
        }
        alwaysShowToggleButton?.let { btn ->
            applyPreviewMaterial(btn, HyperOSMaterialFactory.SHAPE_CAPSULE, HyperOpenConfig.COMPONENT_HEADER)
        }
        executeToggleButton?.let { btn ->
            applyPreviewMaterial(btn, HyperOSMaterialFactory.SHAPE_CAPSULE, HyperOpenConfig.COMPONENT_HEADER)
        }
    }

    private fun applyPreviewMaterial(view: View, shape: Int, component: Int) {
        val params = config.glassParamsFor(component)
        val blurPx = dpToPx(config.effectiveBlurRadiusDp(component).toFloat()).toInt()
        val dim = config.effectiveDimAlpha(component)
        val controller = previewMaterialControllers.getOrPut(view) {
            ViewMaterialController(shape, resolvedStyle, params, blurPx, dim, 50)
        }
        controller.attach(view)
        controller.update(resolvedStyle, params, blurPx, dim, true)
        view.invalidate()
    }

    private fun buildHeader() {
        topHeaderContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        headerPill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val padH = dpToPx(24f).toInt()
            val padV = dpToPx(10f).toInt()
            setPadding(padH, padV, padH, padV)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    val w = view.width
                    val h = view.height
                    if (w <= 0 || h <= 0) return
                    outline.setRoundRect(0, 0, w, h, Math.min(w, h) / 2f)
                    outline.alpha = 0f
                }
            }
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if ((r - l) != (or - ol) || (b - t) != (ob - ot) || l != ol || t != ot) {
                    applyHeaderPillBackground()
                }
            }
        }

        headerTitle = StrokeTextView(context).apply {
            text = "滑动选择快捷方式"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
        }

        headerSubtitle = StrokeTextView(context).apply {
            text = defaultHeaderSubtitle()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(0xAAFFFFFF.toInt())
            gravity = Gravity.CENTER
        }

        headerPill.addView(headerTitle)
        headerPill.addView(headerSubtitle)

        // 编辑模式横幅
        editBanner = TextView(context).apply {
            text = "✦ 自定义排版模式：拖拽移动图标，点击空白完成 ✦"
            textSize = 11f
            setTextColor(0xFFFF9933.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            val padH = dpToPx(14f).toInt()
            val padV = dpToPx(5f).toInt()
            setPadding(padH, padV, padH, padV)
            visibility = View.GONE
        }

        topHeaderContainer.addView(headerPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val bannerLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dpToPx(8f).toInt()
        }
        topHeaderContainer.addView(editBanner, bannerLp)

        val topLp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dpToPx(100f).toInt()
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }
        addView(topHeaderContainer, topLp)

        applyHeaderPillStyleAndLayout()
    }

    /**
     * 1:1 对齐 CustomHyperOpenContainer：同步应用顶部提示显隐、高度位置、文字大小、水平居中和胶囊背景
     */
    private fun applyHeaderPillStyleAndLayout() {
        if (!::topHeaderContainer.isInitialized || !::headerPill.isInitialized) return
        val showHeader = config.showHeaderPill
        headerPill.visibility = if (showHeader) View.VISIBLE else View.GONE

        val titleSp = config.headerTitleSize.coerceIn(12, 26).toFloat()
        val subtitleSp = config.headerSubtitleSize.coerceIn(9, 18).toFloat()
        val centered = config.headerTextCentered
        val topMarginDp = config.headerTopMargin.coerceIn(24, 360).toFloat()

        headerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, titleSp)
        headerTitle.gravity = if (centered) Gravity.CENTER else Gravity.START
        headerSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleSp)
        headerSubtitle.gravity = if (centered) Gravity.CENTER else Gravity.START

        headerPill.gravity = if (centered) Gravity.CENTER else (Gravity.START or Gravity.CENTER_VERTICAL)
        topHeaderContainer.gravity = if (centered) Gravity.CENTER_HORIZONTAL else Gravity.START

        val pillLp = (headerPill.layoutParams as? LinearLayout.LayoutParams)
            ?: LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        pillLp.gravity = if (centered) Gravity.CENTER_HORIZONTAL else Gravity.START
        pillLp.leftMargin = if (centered) 0 else dpToPx(24f).toInt()
        pillLp.rightMargin = if (centered) 0 else dpToPx(24f).toInt()
        headerPill.layoutParams = pillLp

        val topLp = (topHeaderContainer.layoutParams as? LayoutParams)
            ?: LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        topLp.topMargin = dpToPx(topMarginDp).toInt()
        topLp.gravity = Gravity.TOP or (if (centered) Gravity.CENTER_HORIZONTAL else Gravity.START)
        topHeaderContainer.layoutParams = topLp

        applyHeaderPillBackground()
    }

    /** 动态更新顶部提示胶囊背景（与真机 HeaderPillBackdrop 同源）。 */
    private fun applyHeaderPillBackground() {
        if (!::headerPill.isInitialized) return
        val show = config.showHeaderPill && config.showHeaderPillBg
        if (show) {
            val blurDp = stackedBlurDp(HyperOpenConfig.COMPONENT_HEADER)
            val blurPx = if (blurDp > 0) dpToPx(blurDp).toInt() else 0
            val params = config.glassParamsFor(HyperOpenConfig.COMPONENT_HEADER)
            val dim = config.effectiveDimAlpha(HyperOpenConfig.COMPONENT_HEADER)
            val backdrop = headerPillBackdrop ?: io.github.qmryqmm.hyperopen.view.HeaderPillBackdrop(
                resolvedStyle, params, blurPx, dim
            ).also { headerPillBackdrop = it }
            backdrop.update(resolvedStyle, params, blurPx, dim)
            backdrop.applyTo(headerPill)
            headerPill.clipToOutline = true
        } else {
            headerPillBackdrop?.removeFrom(headerPill)
            headerPill.background = null
            headerPill.clipToOutline = false
        }
        headerPill.invalidateOutline()
        headerPill.invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (w != lastLayoutW || h != lastLayoutH || bubbleViews.isEmpty())) {
            setupLayout(w, h)
        }
    }

    override fun onDetachedFromWindow() {
        cancelWatchFolderTransitions()
        removeCallbacks(longPressRunnable)
        removeCallbacks(headerHeightLongPressRunnable)
        removeCallbacks(expandRunnable)
        removeCallbacks(finishExpandGateRunnable)
        removeCallbacks(folderHoverRunnable)
        cancelFolderCollapseHover()
        suppressReexpandFolderBubble = null
        val pending = pendingDismissComplete
        pendingDismissComplete = null
        isDismissing = false
        dismissGeneration++
        dismissFolderSubBubbles(animated = false)
        for (b in bubbleViews) {
            b.animate().setListener(null).setUpdateListener(null).cancel()
            b.endExternalScaleAnimation()
            b.clearFisheyeTakeover()
        }
        previewMaterialControllers.values.forEach { it.release() }
        previewMaterialControllers.clear()
        fingerprintCustomView?.release()
        headerPillBackdrop?.release()
        fingerprintHolding = false
        panelExpandAnimating = false
        hasPendingHover = false
        pending?.invoke()
        // 退出保存与否由外部确认弹窗决定，detach 时不自动提交排版
        super.onDetachedFromWindow()
    }

    /**
     * 计算与真实锁屏 1:1 对齐的 FOD 指纹中心局部坐标：
     * 依次读取 SystemUI 上报坐标、系统属性、MiuiGxzwUtils 反射字段，最终以物理屏幕尺寸兜底。
     */
    private fun calculateFodCoordinates(targetW: Float, targetH: Float): PointF {
        val loc = IntArray(2)
        try {
            getLocationOnScreen(loc)
        } catch (_: Throwable) {}
        val viewOffsetX = loc[0].toFloat()
        val viewOffsetY = loc[1].toFloat()

        // 1) 优先读取 SystemUI 真实上报的精准 FOD 中心坐标
        if (config.lastRealFodX > 0f && config.lastRealFodY > 0f) {
            return PointF(config.lastRealFodX - viewOffsetX, config.lastRealFodY - viewOffsetY)
        }

        // 2) 尝试读取小米底层 FOD 硬件坐标系统属性 (与 MiuiGxzwUtils 数据源一致)
        try {
            val spClass = Class.forName("android.os.SystemProperties")
            val getMethod = spClass.getMethod("get", String::class.java, String::class.java)
            val locStr = (getMethod.invoke(null, "persist.vendor.sys.fp.fod.location.X_Y", "") as? String)?.trim().orEmpty()
            val sizeStr = (getMethod.invoke(null, "persist.vendor.sys.fp.fod.size.width_height", "") as? String)?.trim().orEmpty()
            if (locStr.contains(",") && sizeStr.contains(",")) {
                val locParts = locStr.split(",")
                val sizeParts = sizeStr.split(",")
                val fx = locParts[0].trim().toFloat()
                val fy = locParts[1].trim().toFloat()
                val fw = sizeParts[0].trim().toFloat()
                val fh = sizeParts[1].trim().toFloat()
                if (fw > 0f && fh > 0f && fy > 0f) {
                    return PointF(fx + fw / 2f - viewOffsetX, fy + fh / 2f - viewOffsetY)
                }
            }
        } catch (_: Throwable) {}

        // 3) 尝试反射读取 MiuiGxzwUtils
        try {
            val utilsClass = Class.forName("com.miui.keyguard.biometrics.fod.MiuiGxzwUtils")
            val caculateMethod = utilsClass.getMethod("caculateGxzwIconSize", Context::class.java)
            caculateMethod.invoke(null, context)
            val iconX = utilsClass.getField("GXZW_ICON_X").getInt(null)
            val iconY = utilsClass.getField("GXZW_ICON_Y").getInt(null)
            val iconW = utilsClass.getField("GXZW_ICON_WIDTH").getInt(null)
            val iconH = utilsClass.getField("GXZW_ICON_HEIGHT").getInt(null)
            if (iconW > 0 && iconH > 0 && iconY > 0) {
                return PointF(iconX + iconW / 2.0f - viewOffsetX, iconY + iconH / 2.0f - viewOffsetY)
            }
        } catch (_: Throwable) {}

        // 4) 真实物理屏幕尺寸兜底（使用 Display.getRealSize，与 HyperOpenHook.getDisplaySize 完全一致）
        val realSize = Point()
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.getRealSize(realSize)
        } catch (_: Throwable) {}
        val realW = if (realSize.x > 0) realSize.x.toFloat() else targetW
        val realH = if (realSize.y > 0) realSize.y.toFloat() else targetH
        return PointF(realW / 2.0f - viewOffsetX, realH * BubbleBlurSpec.FOD_CENTER_Y_RATIO - viewOffsetY)
    }

    private fun refreshBackdropMask() {
        // 保持预览容器自身透明，避免遮挡下层 Compose 统一渲染的实时毛玻璃图层
        setBackgroundColor(Color.TRANSPARENT)
    }

    /** 参数热更新：即刻刷新材质、几何与气泡参数；手势按压或拖拽期间不重建视图树。 */
    fun updateConfig(newConfig: HyperOpenConfig) {
        tentativeHeaderTopMargin?.let { newConfig.headerTopMargin = it }
        if (isTouching || isEditMode || isDraggingActive) {
            this.config = newConfig
            return
        }
        val old = this.config
        val needRebuild = old.offsetY != newConfig.offsetY ||
            old.regionDiameter != newConfig.regionDiameter ||
            old.showRegionBg != newConfig.showRegionBg ||
            old.iconSize != newConfig.iconSize ||
            old.iconSpacingOffset != newConfig.iconSpacingOffset ||
            old.materialStyle != newConfig.materialStyle ||
            old.showBubbleBg != newConfig.showBubbleBg ||
            old.bubblePaddingPercent != newConfig.bubblePaddingPercent ||
            old.bubbleBlurRadius != newConfig.bubbleBlurRadius ||
            old.appIconCropMode != newConfig.appIconCropMode ||
            old.iconCornerRadius != newConfig.iconCornerRadius ||
            old.maxIconCount != newConfig.maxIconCount ||
            old.layoutStyle != newConfig.layoutStyle ||
            old.honeycombPanMode != newConfig.honeycombPanMode ||
            old.ringSectorMode != newConfig.ringSectorMode ||
            old.folderChildDisplayRangeScale != newConfig.folderChildDisplayRangeScale ||
            old.folderChildDirectionMode != newConfig.folderChildDirectionMode ||
            old.folderChildDirectionOffsetDeg != newConfig.folderChildDirectionOffsetDeg ||
            old.folderChildOrderMode != newConfig.folderChildOrderMode ||
            old.folderChildMinGapDp != newConfig.folderChildMinGapDp ||
            old.folderChildSizeScale != newConfig.folderChildSizeScale ||
            old.glyphPadEnabled != newConfig.glyphPadEnabled ||
            old.glyphPadColor != newConfig.glyphPadColor ||
            old.glyphPadMode != newConfig.glyphPadMode ||
            old.glassPreset != newConfig.glassPreset ||
            old.glassRefractIor != newConfig.glassRefractIor ||
            old.glassThickness != newConfig.glassThickness ||
            old.glassSpecular != newConfig.glassSpecular ||
            old.glassMatteAlpha != newConfig.glassMatteAlpha ||
            old.glassBorderLight != newConfig.glassBorderLight ||
            old.glassBackgroundSaturation != newConfig.glassBackgroundSaturation ||
            old.glassBackgroundBrightness != newConfig.glassBackgroundBrightness ||
            old.glassBackgroundBurn != newConfig.glassBackgroundBurn ||
            old.glassMatteWhiteMix != newConfig.glassMatteWhiteMix ||
            old.glassMatteColorMix != newConfig.glassMatteColorMix ||
            old.glassMatteColorPower != newConfig.glassMatteColorPower ||
            old.glassEdgeRange != newConfig.glassEdgeRange ||
            old.glassEdgePower != newConfig.glassEdgePower ||
            old.glassReflectOffset != newConfig.glassReflectOffset ||
            old.shortcuts.size != newConfig.shortcuts.size

        if (tentativeHeaderTopMargin == null && !isEditMode && !hasUnsavedLayoutChanges()) {
            val baseMargin = newConfig.headerTopMargin.coerceIn(24, 360)
            sessionSnapshotHeaderTopMargin = baseMargin
            pristineHeaderTopMargin = baseMargin
        }
        this.config = newConfig
        this.resolvedStyle = HyperOSMaterialFactory.resolveActiveStyle(context, config.materialStyle)
        refreshBackdropMask()
        if (::regionBackdrop.isInitialized) {
            val showRegion = config.showRegionBg && config.layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK
            regionBackdrop.setStyle(resolvedStyle)
            regionBackdrop.setGlassParams(config.glassParamsFor(HyperOpenConfig.COMPONENT_REGION))
            if (showRegion) {
                regionBackdrop.setBlurRadius(stackedBlurDp(HyperOpenConfig.COMPONENT_REGION))
                regionBackdrop.setDimAlpha(config.effectiveDimAlpha(HyperOpenConfig.COMPONENT_REGION))
            } else {
                regionBackdrop.reset()
                regionBackdrop.visibility = View.GONE
            }
            // 扇区分隔线样式（颜色/透明度/虚线规格）热生效
            val liveSpec = ringSectorSpec
            if (liveSpec != null && isRingSectorActive()) {
                sectorOverlay.update(
                    true,
                    liveSpec.count,
                    lastRegionCenterX,
                    lastRegionCenterY,
                    liveSpec.cancelRadius,
                    liveSpec.startAngleDeg,
                    config.sectorLineColor,
                    config.sectorLineAlpha,
                    config.sectorDashLength,
                    config.sectorDashGap,
                    config.sectorLineWidth
                )
            } else {
                sectorOverlay.clear()
            }
        }
        applyHeaderPillStyleAndLayout()
        syncCustomFingerprintIcon()
        refreshFloatingBackButtonBackground()
        val bubbleBlurDp = stackedBlurDp(HyperOpenConfig.COMPONENT_BUBBLE)
        for (b in bubbleViews) {
            // 与真实侧 setupBubbles 复用分支同源，合并中间冗余刷新
            b.setGhostLayer(ghostLayer)
            b.updateConfig(config, bubbleBlurDp, false)
        }
        // 幻影层模糊半径 / 最大倍率热生效（与真机 refreshGhostLayerParams 同源）
        refreshGhostLayerParams()
        if (needRebuild || bubbleViews.isEmpty()) {
            setupLayout()
        } else if (isHoneycombWatchMode()) {
            if (panelVisible && !isTouching && !isEditMode) {
                val iconSizePx = dpToPx(config.iconSize.toFloat())
                val regionRadiusPx = lastRegionDiameterPx / 2f
                val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
                BubblePanelAnimator.applyWatchShownState(
                    bubbleViews, lastFodX, lastRegionCenterY, regionRadiusPx, iconSizePx, influenceRadiusPx, config
                )
            }
        } else {
            cancelWatchFolderTransitions()
            rootPanBounds = null
        }
        if (!isSelectionRingEnabled() && ::watchSelectionRing.isInitialized) {
            watchSelectionRing.clear()
        }
    }

    /** 同步幻影层的模糊半径与最大倍率（配置热更新 / 布局重建时调用，与真机同源） */
    private fun refreshGhostLayerParams() {
        ghostLayer.setMaxScale(maxOf(1f, config.maxScale))
        val blurDp = config.effectiveBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE)
        ghostLayer.setBlurRadiusPx(if (blurDp > 0) dpToPx(blurDp.toFloat()) else 0f)
    }

    /**
     * 重建蜂窝网格布局并绑定气泡
     */
    fun setupLayout(w: Int = width, h: Int = height) {
        val targetW = if (w > 0) w else resources.displayMetrics.widthPixels
        val targetH = if (h > 0) h else resources.displayMetrics.heightPixels
        if (targetW <= 0 || targetH <= 0) return

        // 重建前先结算并暂存未保存的拖拽位置，避免视图重建丢失排版状态
        val hadUnsavedChanges = bubbleViews.isNotEmpty() && hasUnsavedLayoutChanges()
        val prevOrderIds = bubbleViews.map { it.item.id }
        if (hadUnsavedChanges) {
            settleBubblePositionsImmediately()
            flushOffsetsToItems()
        }

        lastLayoutW = targetW
        lastLayoutH = targetH

        dismissFolderSubBubbles(animated = false)
        bubblesContainer.removeAllViews()
        bubbleViews.clear()
        freePlacedBubbles.clear()
        activeShortcuts.clear()
        gridPoints.clear()
        currentSelectedBubble = null
        suppressReexpandFolderBubble = null
        hasLastTouch = false
        resetWatchPanState()

        val fod = calculateFodCoordinates(targetW.toFloat(), targetH.toFloat())
        val fodX = fod.x
        val fodY = fod.y
        val regionCenterY = fodY - dpToPx(config.offsetY.toFloat())
        val regionDiameterPx = dpToPx(config.regionDiameter.toFloat())
        val regionRadiusPx = regionDiameterPx / 2f
        val iconSizePx = dpToPx(config.iconSize.toFloat())

        lastFodX = fodX
        lastFodY = fodY
        lastRegionCenterX = fodX
        lastRegionCenterY = regionCenterY
        lastRegionDiameterPx = regionDiameterPx

        // 筛选有效快捷项（提前：扇区触发模式需按数量决定底衬与命中策略）
        for (item in config.shortcuts) {
            if (item.enabled) activeShortcuts.add(item)
        }
        // 按「图标数量」上限截取排序最前的 N 个启用项（0 = 显示全部）
        if (config.maxIconCount > 0 && activeShortcuts.size > config.maxIconCount) {
            val limited = activeShortcuts.take(config.maxIconCount)
            activeShortcuts.clear()
            activeShortcuts.addAll(limited)
        }
        // 重建时保持上一次的排版顺序（未保存的拖拽排序不因重建而丢失）
        if (prevOrderIds.isNotEmpty() && prevOrderIds.size == activeShortcuts.size &&
            prevOrderIds.toSet() == activeShortcuts.map { it.id }.toSet()
        ) {
            val orderMap = prevOrderIds.mapIndexed { idx, id -> id to idx }.toMap()
            activeShortcuts.sortBy { orderMap[it.id] ?: Int.MAX_VALUE }
        }

        // 空心圆环扇区触发模式：圆环布局 + 开关开启 + 快捷方式少于 6 个时生效
        val sectorMode = config.layoutStyle == HyperOpenConfig.LAYOUT_RING &&
            config.ringSectorMode &&
            activeShortcuts.isNotEmpty() &&
            activeShortcuts.size < RingSectorPacking.MAX_SECTOR_COUNT_EXCLUSIVE

        // 定位底衬：完全跟随「显示圆形区域底衬」开关（系统经典扇形固定以指纹为中心，强制隐藏底衬避免圆心错位）
        val showRegion = config.showRegionBg && config.layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK
        if (showRegion) {
            regionBackdrop.visibility = View.VISIBLE
            regionBackdrop.setSystemBlurEnabled(true)
            regionBackdrop.setStyle(resolvedStyle)
            regionBackdrop.setGlassParams(config.glassParamsFor(HyperOpenConfig.COMPONENT_REGION))
            regionBackdrop.setBlurRadius(stackedBlurDp(HyperOpenConfig.COMPONENT_REGION))
            regionBackdrop.setDimAlpha(config.effectiveDimAlpha(HyperOpenConfig.COMPONENT_REGION))
            regionBackdrop.updateGeometry(regionRadiusPx)
        } else {
            regionBackdrop.reset()
            regionBackdrop.visibility = View.GONE
        }
        val rLp = LayoutParams(regionDiameterPx.toInt(), regionDiameterPx.toInt()).apply {
            leftMargin = (fodX - regionRadiusPx).toInt()
            topMargin = (regionCenterY - regionRadiusPx).toInt()
        }
        regionBackdrop.layoutParams = rLp

        // 确保顶部提示胶囊与悬浮返回按钮样式即时更新
        applyHeaderPillStyleAndLayout()
        syncCustomFingerprintIcon()
        refreshFloatingBackButtonBackground()

        // 计算布局坐标（图标紧凑程度对蜂窝、空心圆环与弧形扇面通用）
        val density = context.resources.displayMetrics.density
        val spacingOffsetPx = dpToPx(config.iconSpacingOffset.toFloat())
        stockSpecs.clear()
        // 每次重建先清空扇区几何，仅扇区模式分支重新赋值（防止切换布局后残留旧判定）
        ringSectorSpec = null
        val points = if (config.layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK) {
            // 系统经典扇形布局：调用 StockFanPacking
            val stockRadius = maxOf(regionRadiusPx * 0.95f, iconSizePx * 1.8f)
            val specs = StockFanPacking.calculate(
                activeShortcuts.size,
                fodX,
                fodY,
                stockRadius,
                iconSizePx
            )
            stockSpecs.addAll(specs)
            specs.map { it.center }
        } else if (config.layoutStyle == HyperOpenConfig.LAYOUT_RING) {
            if (sectorMode) {
                // 扇区触发：图标沿圆周均分排布，圆内取消、圆外按数量均分为扇形
                val spec = RingSectorPacking.calculate(
                    activeShortcuts.size,
                    fodX,
                    regionCenterY,
                    regionRadiusPx,
                    iconSizePx,
                    spacingOffsetPx,
                    density
                )
                ringSectorSpec = spec
                spec?.points ?: emptyList()
            } else {
                // 单圈空心圆环：中心留空，图标沿一圈均匀排布
                ringSectorSpec = null
                HollowRingPacking.calculatePoints(
                    activeShortcuts.size,
                    fodX,
                    regionCenterY,
                    regionRadiusPx,
                    iconSizePx,
                    spacingOffsetPx,
                    density
                )
            }
        } else if (config.layoutStyle == HyperOpenConfig.LAYOUT_ARC) {
            // 弧形扇面：图标沿 150° 弧带排布，单弧放不下自动转双弧
            ArcFanPacking.calculatePoints(
                activeShortcuts.size,
                fodX,
                regionCenterY,
                regionRadiusPx,
                iconSizePx,
                spacingOffsetPx,
                density
            )
        } else if (isHoneycombWatchMode()) {
            CircularHoneycombPacking.calculateUnboundedPoints(
                activeShortcuts.size,
                fodX,
                regionCenterY,
                iconSizePx,
                spacingOffsetPx,
                density
            )
        } else {
            CircularHoneycombPacking.calculatePoints(
                activeShortcuts.size,
                fodX,
                regionCenterY,
                regionRadiusPx,
                iconSizePx,
                spacingOffsetPx,
                density
            )
        }
        // 布局容量不足时截断，保证快捷项与点集一一对应
        if (activeShortcuts.size > points.size) {
            activeShortcuts.subList(points.size, activeShortcuts.size).clear()
        }
        gridPoints.addAll(points)

        // 扇区分隔虚线：全屏覆盖层绘制取消区小圆 + N 条射出屏幕的径向虚线（与底衬解耦）
        val sectorSpecForOverlay = ringSectorSpec
        if (sectorMode && sectorSpecForOverlay != null && sectorSpecForOverlay.count == activeShortcuts.size) {
            sectorOverlay.update(
                true,
                sectorSpecForOverlay.count,
                fodX,
                regionCenterY,
                sectorSpecForOverlay.cancelRadius,
                sectorSpecForOverlay.startAngleDeg,
                config.sectorLineColor,
                config.sectorLineAlpha,
                config.sectorDashLength,
                config.sectorDashGap,
                config.sectorLineWidth
            )
        } else {
            sectorOverlay.clear()
        }

        // 实例化气泡（材质与模糊参数与真机 setupBubbles 同源）
        val bubbleCount = minOf(points.size, activeShortcuts.size)
        for (i in 0 until bubbleCount) {
            val item = activeShortcuts[i]
            val pt = points[i]
            val finalX = pt.x + dpToPx(item.customOffsetX)
            val finalY = pt.y + dpToPx(item.customOffsetY)

            val bubble = CircularBubbleView(
                context, item, resolvedStyle, iconSizePx.toInt(), context.classLoader, config
            )
            bubble.setGhostLayer(ghostLayer)
            bubble.setSystemBlurEnabled(true)
            bubble.setBlurRadius(stackedBlurDp(HyperOpenConfig.COMPONENT_BUBBLE))
            bubble.setIconAlpha(config.iconAlpha)
            bubble.targetX = finalX
            bubble.targetY = finalY

            if (item.customOffsetX != 0f || item.customOffsetY != 0f) {
                freePlacedBubbles.add(bubble)
            }

            val bLp = LayoutParams(iconSizePx.toInt(), iconSizePx.toInt()).apply {
                leftMargin = (finalX - iconSizePx / 2f).toInt()
                topMargin = (finalY - iconSizePx / 2f).toInt()
            }
            bubble.layoutParams = bLp

            bubblesContainer.addView(bubble)
            bubbleViews.add(bubble)
        }

        // 立即同步执行 bubblesContainer 与内部所有气泡及 iconView 的 measure + layout
        val wSpec = MeasureSpec.makeMeasureSpec(targetW, MeasureSpec.EXACTLY)
        val hSpec = MeasureSpec.makeMeasureSpec(targetH, MeasureSpec.EXACTLY)
        bubblesContainer.measure(wSpec, hSpec)
        bubblesContainer.layout(0, 0, targetW, targetH)
        if (showRegion) {
            val rSpec = MeasureSpec.makeMeasureSpec(regionDiameterPx.toInt(), MeasureSpec.EXACTLY)
            regionBackdrop.measure(rSpec, rSpec)
            regionBackdrop.layout(
                rLp.leftMargin,
                rLp.topMargin,
                rLp.leftMargin + regionDiameterPx.toInt(),
                rLp.topMargin + regionDiameterPx.toInt()
            )
        }
        if (::sectorOverlay.isInitialized) {
            sectorOverlay.measure(wSpec, hSpec)
            sectorOverlay.layout(0, 0, targetW, targetH)
        }
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.measure(wSpec, hSpec)
            watchSelectionRing.layout(0, 0, targetW, targetH)
        }

        bubblesContainer.invalidate()
        if (isHoneycombWatchMode()) {
            val spacingPx = CircularHoneycombPacking.spacingPx(iconSizePx, spacingOffsetPx, density)
            recomputeRootPanBounds(regionCenterY, iconSizePx, spacingPx)
        } else {
            rootPanBounds = null
        }
        if (!hadUnsavedChanges) {
            // 首次建立/无待保存修改时捕获会话快照与原始偏移（供返回键「是否保存」判断与「放弃」还原）
            sessionSnapshot = captureLayoutSignature()
            pristineOffsets = activeShortcuts.associate {
                it.id to floatArrayOf(it.customOffsetX, it.customOffsetY)
            }
            val baseMargin = config.headerTopMargin.coerceIn(24, 360)
            sessionSnapshotHeaderTopMargin = baseMargin
            pristineHeaderTopMargin = baseMargin
            tentativeHeaderTopMargin = null
        }

        // 重建后保持当前面板显隐状态，避免参数热更新时面板意外收起
        repositionFingerprintButton()
        if (panelVisible || alwaysShowPanel) {
            panelVisible = true
            isDismissing = false
            dismissGeneration++
            setPanelChromeVisible(true)
            if (isHoneycombWatchMode()) {
                val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
                BubblePanelAnimator.applyWatchShownState(
                    bubbleViews, fodX, regionCenterY, regionRadiusPx, iconSizePx, influenceRadiusPx, config
                )
            } else {
                BubblePanelAnimator.applyShownState(bubbleViews)
            }
        } else {
            isDismissing = false
            dismissGeneration++
            setPanelChromeVisible(false)
            BubblePanelAnimator.applyHiddenState(bubbleViews, fodX, fodY)
        }
        updateFingerprintButtonState()
    }

    private fun isInFingerprintRegion(x: Float, y: Float): Boolean {
        val btn = fingerprintButton ?: return false
        if (btn.visibility != View.VISIBLE) return false
        val slop = dpToPx(12f)
        return x >= btn.left - slop && x <= btn.right + slop &&
            y >= btn.top - slop && y <= btn.bottom + slop
    }

    /** 当前手指实际选中的快捷方式（文件夹子项优先；仅选中文件夹容器本身时不执行） */
    private fun resolveSelectedShortcut(): ShortcutItem? {
        currentSelectedSubBubble?.item?.let { return it }
        val main = currentSelectedBubble?.item ?: return null
        if (ShortcutItem.ACTION_FOLDER == main.actionType) return null
        return main
    }

    /** 展开动画期间仅缓存最后悬停坐标，动画结束后补算鱼眼避免缩放冲突。 */
    private fun handleLiveHover(x: Float, y: Float) {
        if (panelExpandAnimating) {
            pendingHoverX = x
            pendingHoverY = y
            hasPendingHover = true
            return
        }
        handleFingerHover(x, y)
    }

    private fun isInFloatingBackButton(x: Float, y: Float): Boolean {
        val btn = floatingBackButton ?: return false
        if (btn.visibility != View.VISIBLE) return false
        val btnLp = btn.layoutParams as? LayoutParams ?: return false
        val l = btnLp.leftMargin.toFloat()
        val t = btnLp.topMargin.toFloat()
        val r = l + btn.width.coerceAtLeast(dpToPx(48f).toInt())
        val b = t + btn.height.coerceAtLeast(dpToPx(48f).toInt())
        return x >= l && x <= r && y >= t && y <= b
    }

    private fun isInControlPill(btn: View?, x: Float, y: Float, slopPx: Float): Boolean {
        if (btn == null || btn.visibility != View.VISIBLE) return false
        return x >= btn.left - slopPx && x <= btn.right + slopPx &&
            y >= btn.top - slopPx && y <= btn.bottom + slopPx
    }

    private fun isInFloatingControlButtons(x: Float, y: Float): Boolean {
        val slop = dpToPx(6f)
        if (isInFloatingBackButton(x, y)) return true
        if (isInControlPill(snapToggleButton, x, y, slop)) return true
        if (isInControlPill(alwaysShowToggleButton, x, y, slop)) return true
        if (isInControlPill(executeToggleButton, x, y, slop)) return true
        return false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        // 悬浮控制按钮区域（返回 / 吸附 / 面板常驻 / 松手执行）：放行给子 View 处理点击
        if (isInFloatingControlButtons(ev.x, ev.y)) {
            return false
        }
        // 面板隐藏态下从指纹按钮 DOWN 起接管手势，保证展开后 MOVE 仍能连续驱动鱼眼
        if (ev.actionMasked == MotionEvent.ACTION_DOWN &&
            !alwaysShowPanel && !panelVisible && !isEditMode &&
            isInFingerprintRegion(ev.x, ev.y)
        ) {
            return true
        }
        // 面板隐藏态：除上述按钮外一律不拦截，避免手指误触到隐藏的气泡
        if (!panelVisible) return false
        // 其余区域拦截触摸事件以便处理全局滑动动力学与拖拽
        return true
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!sandboxMode && ::headerPill.isInitialized && headerPill.isShown) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                headerHeightGestureActive = isHeaderHeightTouch(event.x, event.y)
            }
            if (headerHeightGestureActive) {
                return handleHeaderHeightTouch(event)
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun isHeaderHeightTouch(x: Float, y: Float): Boolean {
        if (!::topHeaderContainer.isInitialized || !::headerPill.isInitialized) return false
        // 先排除顶部悬浮控制按钮区域，避免返回/右上角胶囊开关被高度拖拽热区截胡
        if (isInFloatingControlButtons(x, y)) return false
        val horizontalInset = dpToPx(16f)
        val verticalInset = dpToPx(12f)
        val left = topHeaderContainer.left + headerPill.left - horizontalInset
        val top = topHeaderContainer.top + headerPill.top - verticalInset
        val right = left + headerPill.width + horizontalInset * 2f
        val bottom = top + headerPill.height + verticalInset * 2f
        return x >= left && x <= right && y >= top && y <= bottom
    }

    private fun handleHeaderHeightTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                headerDragStartRawY = event.rawY
                headerDragStartTopMargin = (tentativeHeaderTopMargin ?: config.headerTopMargin).toFloat()
                removeCallbacks(headerHeightLongPressRunnable)
                if (isEditMode) {
                    headerHeightDragging = true
                    editingHeaderHeight = true
                    headerSubtitle.text = "拖动提示文字调整高度，点击空白完成"
                } else {
                    headerHeightDragging = false
                    postDelayed(headerHeightLongPressRunnable, 450L)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (headerHeightDragging) {
                    val deltaDp = (event.rawY - headerDragStartRawY) / resources.displayMetrics.density
                    val next = (headerDragStartTopMargin + deltaDp).toInt().coerceIn(24, 360)
                    if (next != config.headerTopMargin) {
                        config.headerTopMargin = next
                        tentativeHeaderTopMargin = next
                        applyHeaderPillStyleAndLayout()
                    }
                } else if (Math.abs(event.rawY - headerDragStartRawY) > dpToPx(10f)) {
                    removeCallbacks(headerHeightLongPressRunnable)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(headerHeightLongPressRunnable)
                if (headerHeightDragging) {
                    triggerHaptic()
                }
                headerHeightDragging = false
                headerHeightGestureActive = false
                performClick()
            }
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        if (isDismissing) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                finishPendingDismissNow()
            } else {
                return true
            }
        }
        // 按在指纹按钮上的整段手势由预览容器接管：展开后 MOVE 继续驱动鱼眼，松手统一收场
        if (fingerprintHolding &&
            (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
        ) {
            val isUp = event.actionMasked == MotionEvent.ACTION_UP
            val resolvedShortcut = if (isUp && !isEditMode) resolveSelectedShortcut() else null
            val selectedToRun = if (executeShortcutOnRelease) resolvedShortcut else null
            val popBubble = if (resolvedShortcut != null) currentSelectedBubble else null
            fingerprintHolding = false
            removeCallbacks(expandRunnable)
            removeCallbacks(finishExpandGateRunnable)
            panelExpandAnimating = false
            hasPendingHover = false
            isTouching = false
            if (panelVisible && !alwaysShowPanel) {
                // 与真机一致：退场动画结束后再执行动作（屏蔽 ACTION_FOLDER 的执行与确认震动）
                hidePanel(animated = true, selectedBubble = popBubble) {
                    if (selectedToRun != null) {
                        triggerHaptic()
                        val launchSource = if (sandboxMode) {
                            io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore.SOURCE_SANDBOX_PREVIEW
                        } else {
                            io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore.SOURCE_PREVIEW
                        }
                        selectedToRun.executeAsync(context, launchSource)
                    }
                }
            } else if (selectedToRun != null) {
                triggerHaptic()
                val launchSource = if (sandboxMode) {
                    io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore.SOURCE_SANDBOX_PREVIEW
                } else {
                    io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore.SOURCE_PREVIEW
                }
                selectedToRun.executeAsync(context, launchSource)
            }
            return true
        }
        // 面板隐藏态：只处理「按在指纹按钮上开始长按」，其余触摸不消费
        if (!panelVisible) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                !alwaysShowPanel && !isEditMode && isInFingerprintRegion(x, y)
            ) {
                fingerprintHolding = true
                isTouching = true
                dragTouchStartX = x
                dragTouchStartY = y
                pendingPressBubble = null
                panelExpandAnimating = false
                hasPendingHover = false
                removeCallbacks(expandRunnable)
                removeCallbacks(finishExpandGateRunnable)
                // 预览侧直接使用配置的 showDelayMs 等待后展开
                postDelayed(expandRunnable, Math.max(0, config.showDelayMs).toLong())
                return true
            }
            return fingerprintHolding
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTouching = true
                dragTouchStartX = x
                dragTouchStartY = y
                if (alwaysShowPanel && !isEditMode && isHoneycombWatchMode()) {
                    panAnchorTouchX = x
                    panAnchorTouchY = y
                    hasPanAnchor = true
                    panSelectionActivated = false
                    rootPanX = 0f
                    rootPanY = 0f
                }
                pendingPressBubble = findTouchedBubble(x, y)

                if (pendingPressBubble != null) {
                    if (isEditMode && !sandboxMode) {
                        // 编辑模式下直接抓取拖拽，绝不触发文件夹二级展开
                        removeCallbacks(folderHoverRunnable)
                        cancelFolderCollapseHover()
                        pendingFolderBubble = null
                        suppressReexpandFolderBubble = null
                        dismissFolderSubBubbles()
                        startDragging(pendingPressBubble!!, x, y)
                    } else {
                        // 非沙箱模式下准备长按识别 (450ms 进入自定义排版)，同时立即展现按压鱼眼放大反馈
                        removeCallbacks(longPressRunnable)
                        if (!sandboxMode) {
                            postDelayed(longPressRunnable, 450)
                        }
                        handleFingerHover(x, y)
                    }
                } else if (!isEditMode) {
                    handleFingerHover(x, y)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val distFromDown = Math.hypot((x - dragTouchStartX).toDouble(), (y - dragTouchStartY).toDouble()).toFloat()
                if (distFromDown > dpToPx(12f) && !isDraggingActive) {
                    removeCallbacks(longPressRunnable)
                    pendingPressBubble = null
                }

                if (isDraggingActive && draggingBubble != null) {
                    // 拖拽中：跟随手指自由移动
                    val iconSizePx = dpToPx(config.iconSize.toFloat())
                    val lp = draggingBubble!!.layoutParams as LayoutParams
                    lp.leftMargin = (x - iconSizePx / 2f).toInt()
                    lp.topMargin = (y - iconSizePx / 2f).toInt()
                    draggingBubble!!.layoutParams = lp

                    // 检测碰撞并实时重排其余气泡
                    checkDragReorder(x, y)
                } else if (!isEditMode) {
                    // 普通模拟指纹滑动模式：物理鱼眼动力学（手指停住时保持当前放大状态，绝不失效）
                    handleLiveHover(x, y)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val selected = if (event.actionMasked == MotionEvent.ACTION_UP &&
                    executeShortcutOnRelease && !isEditMode && !isDraggingActive
                ) {
                    resolveSelectedShortcut()
                } else null
                isTouching = false
                removeCallbacks(longPressRunnable)
                removeCallbacks(folderHoverRunnable)
                cancelFolderCollapseHover()
                pendingFolderBubble = null
                suppressReexpandFolderBubble = null

                if (isDraggingActive && draggingBubble != null) {
                    // 结束拖拽：吸附回最终目标槽位
                    finishDragging()
                } else if (!isEditMode) {
                    resetHoverSelection()
                } else if (isEditMode && pendingPressBubble == null) {
                    // 编辑模式下点击空白处退出
                    exitEditMode()
                }
                pendingPressBubble = null
                if (selected != null) {
                    triggerHaptic()
                    val launchSource = if (sandboxMode) {
                        io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore.SOURCE_SANDBOX_PREVIEW
                    } else {
                        io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore.SOURCE_PREVIEW
                    }
                    selected.executeAsync(context, launchSource)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findTouchedBubble(x: Float, y: Float): CircularBubbleView? {
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        val watchHit = isHoneycombWatchMode() && !isEditMode
        val baseThreshold = iconSizePx * 0.75f
        var best: CircularBubbleView? = null
        var minDist = Float.MAX_VALUE
        for (b in bubbleViews) {
            val dist: Float
            val threshold: Float
            if (watchHit) {
                if (b.visibility != View.VISIBLE || b.alpha <= 0.05f) continue
                val cx = b.x + b.width / 2f
                val cy = b.y + b.height / 2f
                dist = Math.hypot((x - cx).toDouble(), (y - cy).toDouble()).toFloat()
                threshold = baseThreshold * maxOf(0.5f, b.scaleX)
            } else {
                dist = Math.hypot((x - b.targetX).toDouble(), (y - b.targetY).toDouble()).toFloat()
                threshold = baseThreshold
            }
            if (dist <= threshold && dist < minDist) {
                minDist = dist
                best = b
            }
        }
        return best
    }

    /** 当前是否处于空心圆环扇区触发模式（该模式禁用图标吸附开关） */
    fun isRingSectorActive(): Boolean = ringSectorSpec != null &&
        config.layoutStyle == HyperOpenConfig.LAYOUT_RING &&
        config.ringSectorMode

    /**
     * 进入自定义排版模式
     */
    fun enterEditMode(initialTarget: CircularBubbleView? = null) {
        if (sandboxMode || isEditMode) return
        removeCallbacks(folderHoverRunnable)
        cancelFolderCollapseHover()
        pendingFolderBubble = null
        suppressReexpandFolderBubble = null
        dismissFolderSubBubbles()
        isEditMode = true
        // 扇区触发模式下强制开启图标吸附，禁止关闭
        if (isRingSectorActive() && !snapEnabled) {
            snapEnabled = true
            persistSnapEnabled()
        }
        triggerHaptic()

        editBanner.visibility = View.VISIBLE
        editBanner.alpha = 0f
        editBanner.animate().alpha(1f).setDuration(200).start()

        snapToggleButton?.let {
            it.animate().cancel()
            it.text = snapToggleText()
            it.alpha = 0f
            it.visibility = View.VISIBLE
            // 扇区模式下视觉禁用吸附按钮，从 alpha=0f 淡入目标透明度
            val targetAlpha = if (isRingSectorActive()) 0.5f else 1f
            it.animate().alpha(targetAlpha).setDuration(200).start()
        }

        HintTextStyler.reset(headerTitle, true, config)
        HintTextStyler.reset(headerSubtitle, false, config)
        headerTitle.text = "自定义排版模式"
        headerTitle.setTextColor(0xFFFF9933.toInt())
        headerSubtitle.text = if (editingHeaderHeight) {
            "拖动提示文字调整高度，点击空白完成"
        } else {
            "长按并拖动图标交换位置，点击空白完成"
        }

        // 所有气泡进入统一排版微放状态，清除单点悬停缩放与球面透镜位移
        resetWatchPanState()
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.clear()
        }
        for (b in bubbleViews) {
            b.cancelExternalAnimationForDirectTransform()
            b.visibility = View.VISIBLE
            b.translationX = 0f
            b.translationY = 0f
            b.alpha = 1f
            b.setSelectedState(false)
            b.setActiveFolderLayer(false)
            b.resetFolderDim()
            b.setIconAlpha(config.iconAlpha)
            b.applyScale(1.05f)
        }

        if (initialTarget != null) {
            startDragging(initialTarget, dragTouchStartX, dragTouchStartY)
        } else {
        }
    }

    /** 退出排版编辑模式（仅 UI 状态复位，不提交保存；保存走 commitLayoutChanges()，由返回键确认弹窗触发） */
    fun exitEditMode() {
        if (!isEditMode) return
        removeCallbacks(folderHoverRunnable)
        cancelFolderCollapseHover()
        pendingFolderBubble = null
        suppressReexpandFolderBubble = null
        dismissFolderSubBubbles()
        isEditMode = false
        editingHeaderHeight = false
        triggerHaptic()

        editBanner.animate().cancel()
        editBanner.animate().alpha(0f).setDuration(150).withEndAction {
            if (!isEditMode) editBanner.visibility = View.GONE
        }.start()

        snapToggleButton?.let { btn ->
            btn.animate().cancel()
            btn.animate().alpha(0f).setDuration(150).withEndAction {
                if (!isEditMode) btn.visibility = View.GONE
            }.start()
        }

        HintTextStyler.reset(headerTitle, true, config)
        HintTextStyler.reset(headerSubtitle, false, config)
        headerTitle.text = defaultHeaderTitle()
        headerSubtitle.text = defaultHeaderSubtitle()

        resetWatchPanState()
        if (isHoneycombWatchMode() && panelVisible) {
            val iconSizePx = dpToPx(config.iconSize.toFloat())
            val regionRadiusPx = lastRegionDiameterPx / 2f
            val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
            for (b in bubbleViews) {
                b.setSelectedState(false)
                b.setActiveFolderLayer(false)
            }
            BubblePanelAnimator.applyWatchShownState(
                bubbleViews, lastFodX, lastRegionCenterY, regionRadiusPx, iconSizePx, influenceRadiusPx, config
            )
        } else {
            for (b in bubbleViews) {
                b.setSelectedState(false)
                b.setActiveFolderLayer(false)
                b.applyScale(1.0f)
            }
        }
    }

    /** 立即结算进行中的让位/吸附动画并写回 LayoutParams，防止提交时读到动画中间值。 */
    private fun settleBubblePositionsImmediately() {
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        for (b in bubbleViews) {
            try {
                b.animate().setListener(null).setUpdateListener(null).cancel()
            } catch (_: Throwable) {}
            val lp = b.layoutParams as? LayoutParams ?: continue
            if (b.targetX != 0f || b.targetY != 0f) {
                lp.leftMargin = (b.targetX - iconSizePx / 2f).toInt()
                lp.topMargin = (b.targetY - iconSizePx / 2f).toInt()
                b.layoutParams = lp
            }
            b.translationX = 0f
            b.translationY = 0f
        }
    }

    /** 把每项当前视觉位置相对蜂窝槽位的偏移写入 ShortcutItem（dp，setupLayout 可精确回环还原） */
    private fun flushOffsetsToItems() {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        val useLogicalTarget = isHoneycombWatchMode() && !isEditMode
        for (i in 0 until bubbleViews.size) {
            val b = bubbleViews[i]
            val pt = if (i < gridPoints.size) gridPoints[i] else PointF(b.targetX, b.targetY)
            val lp = b.layoutParams as? LayoutParams ?: continue
            val curCenterX = if (useLogicalTarget) b.targetX else (lp.leftMargin + iconSizePx / 2f + b.translationX)
            val curCenterY = if (useLogicalTarget) b.targetY else (lp.topMargin + iconSizePx / 2f + b.translationY)
            b.item.customOffsetX = (curCenterX - pt.x) / density
            b.item.customOffsetY = (curCenterY - pt.y) / density
            b.targetX = curCenterX
            b.targetY = curCenterY
        }
    }

    /** 当前布局签名：每项 id + 相对蜂窝槽位的 dp 偏移（含 translation，所见即所得） */
    private fun captureLayoutSignature(): List<LayoutSig> {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        val useLogicalTarget = isHoneycombWatchMode() && !isEditMode
        return bubbleViews.mapIndexed { i, b ->
            val pt = if (i < gridPoints.size) gridPoints[i] else PointF(b.targetX, b.targetY)
            val lp = b.layoutParams as? LayoutParams
            if (useLogicalTarget) {
                LayoutSig(
                    b.item.id,
                    (b.targetX - pt.x) / density,
                    (b.targetY - pt.y) / density
                )
            } else if (lp != null) {
                LayoutSig(
                    b.item.id,
                    (lp.leftMargin + iconSizePx / 2f + b.translationX - pt.x) / density,
                    (lp.topMargin + iconSizePx / 2f + b.translationY - pt.y) / density
                )
            } else {
                LayoutSig(b.item.id, 0f, 0f)
            }
        }
    }

    /** 是否存在未保存的排版修改（顺序变化、偏移差 > 0.6dp 或顶部提示垂直边距变动） */
    fun hasUnsavedLayoutChanges(): Boolean {
        if (sandboxMode) return false
        val curTop = (tentativeHeaderTopMargin ?: config.headerTopMargin).coerceIn(24, 360)
        if (curTop != sessionSnapshotHeaderTopMargin) return true
        if (bubbleViews.isEmpty()) return false
        val cur = captureLayoutSignature()
        if (cur.size != sessionSnapshot.size) return true
        for (i in cur.indices) {
            val a = cur[i]
            val b = sessionSnapshot[i]
            if (a.id != b.id) return true
            if (Math.abs(a.offX - b.offX) > 0.6f || Math.abs(a.offY - b.offY) > 0.6f) return true
        }
        return false
    }

    /** 提交排版修改：结算动画、写回自定义偏移与顶部边距并触发同步回调。 */
    fun commitLayoutChanges() {
        val committedMargin = (tentativeHeaderTopMargin ?: config.headerTopMargin).coerceIn(24, 360)
        config.headerTopMargin = committedMargin
        val headerMarginChanged = committedMargin != sessionSnapshotHeaderTopMargin

        if (bubbleViews.isNotEmpty()) {
            if (isDraggingActive && draggingBubble != null) {
                finishDragging()
            }
            settleBubblePositionsImmediately()
            if (snapEnabled) {
                // 先清零槽位偏移与 translation，避免后续 flushOffsetsToItems 与 captureLayoutSignature 读到未落定中间值
                snapAllBubblesToGrid(animated = false)
            }
            flushOffsetsToItems()
            if (snapEnabled) {
                for (b in bubbleViews) {
                    b.item.customOffsetX = 0f
                    b.item.customOffsetY = 0f
                }
            }
        }
        exitEditMode()
        if (headerMarginChanged) {
            onHeaderTopMarginChanged(committedMargin.toFloat())
        }
        if (bubbleViews.isNotEmpty()) {
            onOrderChanged(bubbleViews.map { it.item })
            sessionSnapshot = captureLayoutSignature()
            pristineOffsets = bubbleViews.associate {
                it.item.id to floatArrayOf(it.item.customOffsetX, it.item.customOffsetY)
            }
        }
        tentativeHeaderTopMargin = null
        sessionSnapshotHeaderTopMargin = committedMargin
        pristineHeaderTopMargin = committedMargin
    }

    /** 放弃排版修改（返回确认弹窗「放弃」）：还原 item 偏移字段与顶部提示垂直边距，并同步回调。 */
    fun discardLayoutChanges() {
        if (isEditMode) {
            isEditMode = false
            editingHeaderHeight = false
            editBanner.animate().cancel()
            editBanner.visibility = View.GONE
            snapToggleButton?.animate()?.cancel()
            snapToggleButton?.visibility = View.GONE
        }
        for (b in bubbleViews) {
            val p = pristineOffsets[b.item.id] ?: continue
            b.item.customOffsetX = p[0]
            b.item.customOffsetY = p[1]
        }
        val revertedMargin = pristineHeaderTopMargin.coerceIn(24, 360)
        val needRevertHeader = tentativeHeaderTopMargin != null || config.headerTopMargin != revertedMargin
        tentativeHeaderTopMargin = null
        config.headerTopMargin = revertedMargin
        if (needRevertHeader) {
            applyHeaderPillStyleAndLayout()
            onHeaderTopMarginChanged(revertedMargin.toFloat())
        }
    }

    private fun startDragging(bubble: CircularBubbleView, touchX: Float, touchY: Float) {
        if (sandboxMode) return
        isDraggingActive = true
        draggingBubble = bubble
        bubble.setSelectedState(false)
        bubble.bringToFront()
        bubble.applyScale(1.22f)
        triggerHaptic()
    }

    private fun checkDragReorder(touchX: Float, touchY: Float) {
        val currentIdx = bubbleViews.indexOf(draggingBubble)
        if (currentIdx < 0) return

        var closestSlot = currentIdx
        var minDistance = Float.MAX_VALUE
        val iconSizePx = dpToPx(config.iconSize.toFloat())

        for (i in 0 until gridPoints.size) {
            val pt = gridPoints[i]
            val dist = Math.hypot((touchX - pt.x).toDouble(), (touchY - pt.y).toDouble()).toFloat()
            if (dist < minDistance) {
                minDistance = dist
                closestSlot = i
            }
        }

        if (closestSlot != currentIdx && minDistance < iconSizePx * 0.75f) {
            // 在内存中重排 View 与 Item
            val movingBubble = bubbleViews.removeAt(currentIdx)
            bubbleViews.add(closestSlot, movingBubble)

            // 平滑将其他气泡过渡位移到新槽位
            for (i in 0 until bubbleViews.size) {
                val b = bubbleViews[i]
                val slotPt = gridPoints[i]
                // 关闭吸附时，被自由摆放的图标保持原位，不参与槽位重排
                if (b != draggingBubble && b in freePlacedBubbles) {
                    continue
                }
                b.targetX = slotPt.x
                b.targetY = slotPt.y

                if (b != draggingBubble) {
                    val lp = b.layoutParams as LayoutParams
                    val targetLeft = (slotPt.x - iconSizePx / 2f).toInt()
                    val targetTop = (slotPt.y - iconSizePx / 2f).toInt()

                    b.animate()
                        .x(targetLeft.toFloat())
                        .y(targetTop.toFloat())
                        .setDuration(220)
                        .setInterpolator(OvershootInterpolator(1.1f))
                        .withEndAction {
                            lp.leftMargin = targetLeft
                            lp.topMargin = targetTop
                            b.layoutParams = lp
                            b.translationX = 0f
                            b.translationY = 0f
                        }
                        .start()
                }
            }
            triggerHaptic()
        }
    }

    private fun finishDragging() {
        val b = draggingBubble ?: return
        isDraggingActive = false
        val idx = bubbleViews.indexOf(b)
        val iconSizePx = dpToPx(config.iconSize.toFloat())

        if (idx >= 0 && idx < gridPoints.size) {
            if (!snapEnabled) {
                // 关闭吸附：保持在放手位置，仅更新点击/悬停判定中心，顺序仍按最近槽位记录
                val lpFree = b.layoutParams as LayoutParams
                b.targetX = lpFree.leftMargin + iconSizePx / 2f
                b.targetY = lpFree.topMargin + iconSizePx / 2f
                freePlacedBubbles.add(b)
                b.applyScale(1.05f)
            } else {
                freePlacedBubbles.remove(b)
                val pt = gridPoints[idx]
                b.targetX = pt.x
                b.targetY = pt.y
                val targetLeft = (pt.x - iconSizePx / 2f).toInt()
                val targetTop = (pt.y - iconSizePx / 2f).toInt()

                b.applyScale(1.05f)

                val lp = b.layoutParams as LayoutParams
                lp.leftMargin = targetLeft
                lp.topMargin = targetTop
                b.layoutParams = lp
                b.translationX = 0f
                b.translationY = 0f
            }
        }
        draggingBubble = null
        triggerHaptic()
    }

    private fun isSectorModeActive(): Boolean {
        if (isRingSectorActive()) return true
        return config.layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK &&
            config.stockSystemRegion &&
            stockSpecs.isNotEmpty()
    }

    private fun showFolderEmptyHeader(folderBubble: CircularBubbleView?) {
        if (!::headerTitle.isInitialized || !::headerSubtitle.isInitialized) return
        HintTextStyler.reset(headerTitle, true, config)
        HintTextStyler.reset(headerSubtitle, false, config)
        val folderTitle = folderBubble?.item?.title?.takeIf { it.isNotEmpty() } ?: "文件夹"
        headerTitle.text = folderTitle
        headerSubtitle.text = if (isHoneycombWatchMode()) "拖动图标至中心选择，回到文件夹或拖远关闭" else "移出或停留文件夹关闭"
    }

    private fun showFolderCollapseHeader(folderBubble: CircularBubbleView?) {
        if (!::headerTitle.isInitialized || !::headerSubtitle.isInitialized) return
        val item = folderBubble?.item
        if (item != null) {
            HintTextStyler.apply(headerTitle, item, true, config)
            HintTextStyler.apply(headerSubtitle, item, false, config)
            if (item.title.isNullOrEmpty()) {
                headerTitle.text = "文件夹"
            }
        } else {
            HintTextStyler.reset(headerTitle, true, config)
            HintTextStyler.reset(headerSubtitle, false, config)
            headerTitle.text = "文件夹"
        }
        headerSubtitle.text = "继续停留收起文件夹"
    }

    private fun cancelFolderCollapseHover() {
        removeCallbacks(folderCollapseRunnable)
        if (activeFolderSelected) {
            activeFolderSelected = false
            activeFolderBubble?.setSelectedState(false)
        }
    }

    private fun collapseActiveFolderByHover() {
        if (isDismissing || activeFolderBubble == null || folderSubBubbles.isEmpty()) {
            return
        }
        val folder = activeFolderBubble
        cancelFolderCollapseHover()
        suppressReexpandFolderBubble = folder
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.clear()
        }
        triggerSlideHaptic()
        val watchMode = isHoneycombWatchMode()
        dismissFolderSubBubbles(animated = true)
        currentSelectedBubble?.setSelectedState(false)
        currentSelectedBubble = null
        HintTextStyler.reset(headerTitle, true, config)
        HintTextStyler.reset(headerSubtitle, false, config)
        headerTitle.text = defaultHeaderTitle()
        headerSubtitle.text = defaultHeaderSubtitle()
        if (!watchMode && hasLastTouch) {
            handleFingerHover(lastTouchX, lastTouchY)
        }
    }

    /**
     * 模拟指纹滑动物理动力学
     */
    private fun handleFingerHover(touchX: Float, touchY: Float) {
        if (isDismissing) return
        lastTouchX = touchX
        lastTouchY = touchY
        hasLastTouch = true

        if (activeFolderBubble != null && folderSubBubbles.isNotEmpty()) {
            if (isHoneycombWatchMode()) {
                handleWatchFolderSubBubbleMove(touchX, touchY)
            } else {
                handleFolderSubBubbleMove(touchX, touchY)
            }
            return
        }

        val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        val hitDistanceThreshold = iconSizePx * 0.95f
        val activeSectorSpec = if (isRingSectorActive()) ringSectorSpec else null

        if (isHoneycombWatchMode()) {
            if (watchFolderAbsorbing) {
                if (Math.hypot((touchX - watchAbsorbStartTouchX).toDouble(), (touchY - watchAbsorbStartTouchY).toDouble()) > iconSizePx * 1.2f) {
                    cancelWatchFolderTransitions()
                } else {
                    return
                }
            }
            if (watchFolderCollapsing) {
                return
            }
            val closest = applyLiveRootWatchPan(touchX, touchY)
            applyRootSelectionChange(closest)
            return
        }

        val closest = BubbleInteractionHelper.evaluateRootHover(
            bubbleViews, touchX, touchY,
            lastFodX, lastFodY, lastRegionCenterY,
            influenceRadiusPx, hitDistanceThreshold,
            config, activeSectorSpec, stockSpecs, sectorOverlay
        )
        applyRootSelectionChange(closest)
    }

    private fun applyLiveRootWatchPan(touchX: Float, touchY: Float): CircularBubbleView? {
        val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        if (!hasPanAnchor) {
            panAnchorTouchX = touchX
            panAnchorTouchY = touchY
            hasPanAnchor = true
        }
        val rawFingerDx = touchX - panAnchorTouchX
        val rawFingerDy = touchY - panAnchorTouchY
        if (!panSelectionActivated &&
            Math.hypot(rawFingerDx.toDouble(), rawFingerDy.toDouble()) >= dpToPx(HoneycombWatchLens.ACTIVATION_SLOP_DP)
        ) {
            panSelectionActivated = true
        }
        val regionRadiusPx = lastRegionDiameterPx / 2f
        val density = context.resources.displayMetrics.density
        val spacingPx = CircularHoneycombPacking.spacingPx(iconSizePx, dpToPx(config.iconSpacingOffset.toFloat()), density)
        val bounds = rootPanBounds ?: run {
            recomputeRootPanBounds(lastRegionCenterY, iconSizePx, spacingPx)
            rootPanBounds!!
        }
        val dampSpan = maxOf(iconSizePx * 0.75f, regionRadiusPx) * HoneycombWatchLens.DAMPING_SPAN_RATIO
        rootPanX = HoneycombWatchLens.softClamp(
            rawFingerDx * HoneycombWatchLens.PAN_GAIN,
            bounds.minPanX, bounds.maxPanX, dampSpan
        )
        rootPanY = HoneycombWatchLens.softClamp(
            rawFingerDy * HoneycombWatchLens.PAN_GAIN,
            bounds.minPanY, bounds.maxPanY, dampSpan
        )
        sectorOverlay.setHighlight(-1, 0, false)
        val hit = BubbleInteractionHelper.applyWatchLens(
            bubbleViews, rootPanX, rootPanY,
            lastFodX, lastRegionCenterY,
            regionRadiusPx, iconSizePx, spacingPx, influenceRadiusPx,
            config, panSelectionActivated, watchPoseTmp,
            rootEmergeProgress, rootEmergeOriginX, rootEmergeOriginY,
            rootEmergeAnchorBubble, rootEmergeAnchorStartScale
        )
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.syncPosition()
        }
        return hit
    }

    private fun applyRootSelectionChange(closest: CircularBubbleView?) {
        if (closest != suppressReexpandFolderBubble) {
            suppressReexpandFolderBubble = null
        }
        if (::watchSelectionRing.isInitialized) {
            if (isSelectionRingEnabled()) {
                watchSelectionRing.setTarget(closest)
            } else {
                watchSelectionRing.clear()
            }
        }
        if (closest != null) {
            if (currentSelectedBubble != closest) {
                currentSelectedBubble?.setSelectedState(false)

                closest.setSelectedState(true)
                closest.bringToFront()
                currentSelectedBubble = closest

                val suppressedReexpand = (closest == suppressReexpandFolderBubble)
                // 文件夹二级菜单检测：若当前选中项是文件夹气泡，且当前非长按排版等待中
                removeCallbacks(folderHoverRunnable)
                if (ShortcutItem.ACTION_FOLDER.equals(closest.item.actionType)
                    && !suppressedReexpand
                    && !isEditMode && !isDraggingActive && pendingPressBubble == null) {
                    pendingFolderBubble = closest
                    val delay = FolderKeepAliveZone.resolveHoverDelayMs(config.folderHoverDelayMs)
                    postDelayed(folderHoverRunnable, delay)
                } else {
                    pendingFolderBubble = null
                }

                // 更新顶部标题（含 hint* 自定义样式：颜色/透明度/投影/描边/字重/字距/显隐）
                HintTextStyler.apply(headerTitle, closest.item, true, config)
                HintTextStyler.apply(headerSubtitle, closest.item, false, config)
                if (!suppressedReexpand) {
                    triggerSlideHaptic()
                }
            } else if (
                ShortcutItem.ACTION_FOLDER.equals(closest.item.actionType) &&
                closest != suppressReexpandFolderBubble &&
                !isEditMode &&
                !isDraggingActive &&
                pendingPressBubble == null &&
                activeFolderBubble == null &&
                pendingFolderBubble != closest
            ) {
                // 常驻模式下长按排版计时取消后，若手指仍停留在同一未展开文件夹上，补投递悬停展开计时器
                pendingFolderBubble = closest
                removeCallbacks(folderHoverRunnable)
                val delay = FolderKeepAliveZone.resolveHoverDelayMs(config.folderHoverDelayMs)
                postDelayed(folderHoverRunnable, delay)
            }
        } else {
            removeCallbacks(folderHoverRunnable)
            pendingFolderBubble = null
            if (currentSelectedBubble != null) {
                currentSelectedBubble?.setSelectedState(false)
                currentSelectedBubble = null
                HintTextStyler.reset(headerTitle, true, config)
                HintTextStyler.reset(headerSubtitle, false, config)
                headerTitle.text = defaultHeaderTitle()
                headerSubtitle.text = defaultHeaderSubtitle()
            }
        }
    }

    private fun resetHoverSelection() {
        removeCallbacks(folderHoverRunnable)
        cancelFolderCollapseHover()
        pendingFolderBubble = null
        suppressReexpandFolderBubble = null
        dismissFolderSubBubbles(animated = false)
        currentSelectedBubble?.setSelectedState(false)
        currentSelectedBubble = null
        hasLastTouch = false
        resetWatchPanState()
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.clear()
        }
        if (isHoneycombWatchMode() && panelVisible && !isEditMode) {
            val iconSizePx = dpToPx(config.iconSize.toFloat())
            val regionRadiusPx = lastRegionDiameterPx / 2f
            val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
            for (b in bubbleViews) {
                b.setActiveFolderLayer(false)
                b.resetFolderDim()
            }
            BubblePanelAnimator.applyWatchShownState(
                bubbleViews, lastFodX, lastRegionCenterY, regionRadiusPx, iconSizePx, influenceRadiusPx, config
            )
        } else {
            for (b in bubbleViews) {
                b.animate().setListener(null).setUpdateListener(null).cancel()
                b.endExternalScaleAnimation()
                b.clearFisheyeTakeover()
                b.setActiveFolderLayer(false)
                b.applyScale(1.0f)
                b.resetFolderDim()
                b.setIconAlpha(config.iconAlpha)
            }
        }
        HintTextStyler.reset(headerTitle, true, config)
        HintTextStyler.reset(headerSubtitle, false, config)
        headerTitle.text = defaultHeaderTitle()
        headerSubtitle.text = defaultHeaderSubtitle()
        sectorOverlay.setHighlight(-1, 0, false)
    }

    private fun expandFolder(folderBubble: CircularBubbleView) {
        if (isDismissing || isEditMode) return
        val children = folderBubble.item?.parseFolderChildren()?.filter { it.enabled }.orEmpty()
        if (children.isEmpty()) return

        pendingFolderBubble = null
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.setTarget(null)
        }
        val watchMode = isHoneycombWatchMode()

        if (watchMode) {
            // 平移模式阶段一：其余根气泡吸入归中的文件夹并隐藏，完成后再弹出子项
            rootEmergeAnimator?.cancel()
            rootEmergeAnimator = null
            rootEmergeProgress = 1f
            rootEmergeAnchorBubble = null
            watchFolderCollapsing = false
            watchFolderChildExpanding = false
            val gen = ++watchFolderTransitionGen
            watchFolderAbsorbing = true
            watchAbsorbStartTouchX = lastTouchX
            watchAbsorbStartTouchY = lastTouchY
            FolderChildAnimator.playWatchRootsAbsorbIntoFolder(
                bubbleViews, folderBubble, lastFodX, lastRegionCenterY, FisheyeScale.peakScale(config.maxScale), config
            ) {
                if (gen != watchFolderTransitionGen || isDismissing || !isTouching || isEditMode ||
                    currentSelectedBubble != folderBubble || activeFolderBubble != null
                ) {
                    if (gen == watchFolderTransitionGen) {
                        watchFolderAbsorbing = false
                    }
                    return@playWatchRootsAbsorbIntoFolder
                }
                watchFolderAbsorbing = false
                performFolderExpansion(folderBubble, children)
            }
            return
        }

        // 先放大文件夹图标至峰值再展开子项，避免起点位置错位
        folderBubble.animate().setListener(null).setUpdateListener(null).cancel()
        folderBubble.animateFolderDim(false, 120L)
        folderBubble.animate()
            .scaleX(config.maxScale)
            .scaleY(config.maxScale)
            .setDuration(120)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .setUpdateListener {
                folderBubble.syncBlurCornerRadiusWithViewScale()
                folderBubble.syncGhost()
            }
            .setListener(object : AnimatorListenerAdapter() {
                private var canceled = false
                private var done = false

                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (done) return
                    done = true
                    folderBubble.animate().setListener(null)
                    // 松手 / 滑离 / 退场 / 状态复位后不再展开（防竞态）
                    if (canceled || isDismissing || !isTouching || isEditMode ||
                        currentSelectedBubble != folderBubble || activeFolderBubble != null
                    ) {
                        return
                    }
                    // 同步 fisheyeScale 字段，保证后续 applyScale 判定基准正确
                    folderBubble.applyScale(config.maxScale)
                    performFolderExpansion(folderBubble, children)
                }
            })
            .start()
    }

    /** 文件夹图标完全放大后的实际展开：其余普通图标恢复原大小（在展开时长内同步渐变变暗），子项从文件夹中心扇形展开 */
    private fun performFolderExpansion(
        folderBubble: CircularBubbleView,
        children: List<ShortcutItem>,
    ) {
        dismissFolderSubBubbles(animated = false)
        suppressReexpandFolderBubble = null
        cancelFolderCollapseHover()
        folderBubble.setSelectedState(false)
        folderBubble.setActiveFolderLayer(true)
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.clear()
        }
        activeFolderBubble = folderBubble
        ghostLayer.setExcludedSource(folderBubble)
        showFolderEmptyHeader(folderBubble)
        triggerSlideHaptic()

        val dimDuration = config.folderChildExpandDurationMs.coerceAtLeast(0).toLong()
        val count = children.size
        val childIconSizePx = dpToPx(config.iconSize.toFloat() * config.folderChildSizeScale)
        val iconSizeInt = childIconSizePx.toInt().coerceAtLeast(1)
        val density = context.resources.displayMetrics.density

        if (isHoneycombWatchMode()) {
            val regionRadiusPx = lastRegionDiameterPx / 2f
            val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
            val parentIconSizePx = dpToPx(config.iconSize.toFloat())

            // 阶段二：其余根气泡已吸入隐藏；文件夹图标不压暗，从阶段一蓄力收缩态弹性回弹至正常球面透镜中心放大倍率
            for (b in bubbleViews) {
                if (b != folderBubble) {
                    b.alpha = 0f
                    b.visibility = View.INVISIBLE
                }
            }
            HoneycombWatchLens.computePose(
                lastFodX, lastRegionCenterY, 0f, 0f,
                lastFodX, lastRegionCenterY,
                regionRadiusPx, parentIconSizePx, influenceRadiusPx, config.maxScale,
                watchPoseTmp
            )
            val folderTargetScale = watchPoseTmp.scale
            folderBubble.cancelExternalAnimationForDirectTransform()
            folderBubble.setSelectedState(false)
            folderBubble.resetFolderDim()
            folderBubble.visibility = View.VISIBLE
            folderBubble.translationX = watchPoseTmp.visualX - folderBubble.targetX
            folderBubble.translationY = watchPoseTmp.visualY - folderBubble.targetY
            folderBubble.alpha = watchPoseTmp.edgeAlpha
            folderBubble.setIconAlpha(config.fisheyeZoomAlpha)

            val packPoints = CircularHoneycombPacking.calculateFolderHoneycombPoints(
                count, lastFodX, lastRegionCenterY, childIconSizePx, dpToPx(config.folderChildMinGapDp.toFloat()), density
            )
            val animOrder = FolderChildPacking.buildOrder(
                packPoints, lastFodX, lastRegionCenterY, -90f, config.folderChildOrderMode
            )
            activeFolderKeepAlive = FolderKeepAliveZone(
                lastFodX, lastRegionCenterY, packPoints,
                parentIconSizePx, childIconSizePx,
                false, false, 0f, 0f
            )
            val extraMargin = maxOf(childIconSizePx * 2.2f, parentIconSizePx * 2.0f)
            val boundsPts = ArrayList<PointF>(packPoints.size + 1).apply {
                add(PointF(lastFodX, lastRegionCenterY))
                addAll(packPoints)
            }
            folderPanBounds = HoneycombWatchLens.computePanBounds(boundsPts, lastFodX, lastRegionCenterY, extraMargin)
            folderPanAnchorTouchX = lastTouchX
            folderPanAnchorTouchY = lastTouchY
            folderPanX = 0f
            folderPanY = 0f

            val take = minOf(count, packPoints.size)
            val createdSubs = ArrayList<CircularBubbleView>(take)
            for (i in 0 until take) {
                val childItem = children[i]
                val target = packPoints[i]
                val sub = CircularBubbleView(
                    context, childItem, resolvedStyle, iconSizeInt, context.classLoader, config
                ).apply {
                    setIsSubBubble(true)
                    setGhostLayer(ghostLayer)
                    setSystemBlurEnabled(true)
                    setBlurRadius(stackedBlurDp(HyperOpenConfig.COMPONENT_BUBBLE))
                    this.targetX = target.x
                    this.targetY = target.y
                }
                val lp = LayoutParams(iconSizeInt, iconSizeInt).apply {
                    leftMargin = (target.x - childIconSizePx / 2f).toInt()
                    topMargin = (target.y - childIconSizePx / 2f).toInt()
                }
                sub.layoutParams = lp
                sub.translationX = lastFodX - target.x
                sub.translationY = lastRegionCenterY - target.y
                sub.scaleX = config.folderChildStartScale.coerceAtLeast(0.05f)
                sub.scaleY = config.folderChildStartScale.coerceAtLeast(0.05f)
                sub.alpha = 0f

                bubblesContainer.addView(sub)
                folderSubBubbles.add(sub)
                createdSubs.add(sub)
                sub.ensureBlurAndRefreshBackground()
            }
            folderBubble.bringToFront()
            watchFolderChildExpanding = true
            val expandGen = watchFolderTransitionGen
            val stage2Remaining = AtomicInteger(2)
            val finishStage2Part = Runnable {
                if (stage2Remaining.decrementAndGet() <= 0 && expandGen == watchFolderTransitionGen) {
                    watchFolderChildExpanding = false
                }
            }
            FolderChildAnimator.playWatchFolderBounceToScale(
                folderBubble, folderTargetScale, config, finishStage2Part
            )
            FolderChildAnimator.playWatchExpand(
                createdSubs, lastFodX, lastRegionCenterY,
                regionRadiusPx, childIconSizePx, influenceRadiusPx,
                config, animOrder, finishStage2Part
            )
            return
        }

        for (b in bubbleViews) {
            if (b != folderBubble) {
                // 其余普通图标：线性恢复原本大小（鱼眼放大收回 1.0），并在子项展开时长内同步渐变弱化
                b.animate().setListener(null).setUpdateListener(null).cancel()
                b.prepareExternalScaleTarget(1.0f, false)
                b.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(140)
                    .setInterpolator(android.view.animation.LinearInterpolator())
                    .setUpdateListener { b.syncBlurCornerRadiusWithViewScale() }
                    .setListener(object : AnimatorListenerAdapter() {
                        private var canceled = false
                        private var done = false

                        override fun onAnimationCancel(animation: Animator) {
                            canceled = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            if (done) return
                            done = true
                            b.animate().setListener(null)
                            b.endExternalScaleAnimation()
                            if (!canceled && !b.isFisheyeScaleActive()) {
                                b.ensureBlurAndRefreshBackground()
                            }
                        }
                    })
                    .start()
                b.animateFolderDim(true, dimDuration) { folderBubble.syncGhost() }
            } else {
                b.animateFolderDim(false, dimDuration)
            }
        }

        val safeBounds = folderSafeBounds()
        val pack = FolderChildPacking.calculate(
            count,
            folderBubble.targetX,
            folderBubble.targetY,
            lastFodX,
            lastFodY,
            safeBounds[0],
            safeBounds[1],
            safeBounds[2],
            safeBounds[3],
            childIconSizePx,
            dpToPx(config.folderChildMinGapDp.toFloat()),
            density,
            config.folderChildDisplayRangeScale,
            config.folderChildDirectionMode,
            config.folderChildDirectionOffsetDeg,
            config.folderChildOrderMode
        )
        val parentIconSizePx = dpToPx(config.iconSize.toFloat())
        activeFolderKeepAlive = FolderKeepAliveZone(
            folderBubble.targetX,
            folderBubble.targetY,
            pack.points,
            parentIconSizePx,
            childIconSizePx,
            isSectorModeActive(),
            hasLastTouch,
            lastTouchX,
            lastTouchY,
        )
        val createdSubs = ArrayList<CircularBubbleView>(count)

        for (i in 0 until count) {
            val childItem = children[i]
            val target = pack.points[i]
            val targetX = target.x
            val targetY = target.y

            val sub = CircularBubbleView(
                context, childItem, resolvedStyle, iconSizeInt, context.classLoader, config
            ).apply {
                setIsSubBubble(true)
                setGhostLayer(ghostLayer)
                setSystemBlurEnabled(true)
                setBlurRadius(stackedBlurDp(HyperOpenConfig.COMPONENT_BUBBLE))
                this.targetX = targetX
                this.targetY = targetY
            }

            val lp = LayoutParams(iconSizeInt, iconSizeInt).apply {
                leftMargin = (targetX - childIconSizePx / 2f).toInt()
                topMargin = (targetY - childIconSizePx / 2f).toInt()
            }
            sub.layoutParams = lp
            sub.translationX = folderBubble.targetX - targetX
            sub.translationY = folderBubble.targetY - targetY
            sub.scaleX = config.folderChildStartScale.coerceAtLeast(0.05f)
            sub.scaleY = config.folderChildStartScale.coerceAtLeast(0.05f)
            sub.alpha = 0f

            bubblesContainer.addView(sub)
            folderSubBubbles.add(sub)
            createdSubs.add(sub)
            sub.ensureBlurAndRefreshBackground()
        }
        folderBubble.bringToFront()
        FolderChildAnimator.playExpand(createdSubs, folderBubble, config, pack.animationOrder)
    }

    /** Apple Watch 平移模式下的文件夹子气泡球面透镜平移与关闭判定。 */
    private fun handleWatchFolderSubBubbleMove(touchX: Float, touchY: Float) {
        if (watchFolderChildExpanding) {
            if (Math.hypot((touchX - folderPanAnchorTouchX).toDouble(), (touchY - folderPanAnchorTouchY).toDouble()) < dpToPx(8f)) {
                return
            }
            watchFolderChildExpanding = false
        }
        val regionRadiusPx = lastRegionDiameterPx / 2f
        val parentIconSizePx = dpToPx(config.iconSize.toFloat())
        val childIconSizePx = dpToPx(config.iconSize.toFloat() * config.folderChildSizeScale)
        val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
        val density = context.resources.displayMetrics.density
        val childSpacingPx = CircularHoneycombPacking.spacingPx(
            childIconSizePx, dpToPx(config.folderChildMinGapDp.toFloat()), density
        )
        val dampSpan = maxOf(childIconSizePx * 0.75f, regionRadiusPx) * HoneycombWatchLens.DAMPING_SPAN_RATIO
        val bounds = folderPanBounds ?: run {
            val subPts = ArrayList<PointF>(folderSubBubbles.size + 1).apply {
                add(PointF(lastFodX, lastRegionCenterY))
                for (sub in folderSubBubbles) {
                    add(PointF(sub.targetX, sub.targetY))
                }
            }
            val extraMargin = maxOf(childIconSizePx * 2.2f, parentIconSizePx * 2.0f)
            HoneycombWatchLens.computePanBounds(subPts, lastFodX, lastRegionCenterY, extraMargin).also {
                folderPanBounds = it
            }
        }
        folderPanX = HoneycombWatchLens.softClamp(
            (touchX - folderPanAnchorTouchX) * HoneycombWatchLens.PAN_GAIN,
            bounds.minPanX, bounds.maxPanX, dampSpan
        )
        folderPanY = HoneycombWatchLens.softClamp(
            (touchY - folderPanAnchorTouchY) * HoneycombWatchLens.PAN_GAIN,
            bounds.minPanY, bounds.maxPanY, dampSpan
        )

        val folder = activeFolderBubble
        val probeX = lastFodX - folderPanX
        val probeY = lastRegionCenterY - folderPanY
        val minSubDistOut = FloatArray(1)
        BubbleInteractionHelper.findNearestBubble(folderSubBubbles, probeX, probeY, minSubDistOut)
        val minSubDist = minSubDistOut[0]
        val folderDist = Math.hypot(folderPanX.toDouble(), folderPanY.toDouble()).toFloat()
        val folderHitThreshold = HoneycombWatchLens.hitThresholdPx(parentIconSizePx, childSpacingPx)
        val hitFolder = (folder != null) &&
            FolderKeepAliveZone.isParentFolderHit(folderDist, folderHitThreshold, minSubDist)

        val hitSub = BubbleInteractionHelper.applyWatchLens(
            folderSubBubbles, folderPanX, folderPanY,
            lastFodX, lastRegionCenterY,
            regionRadiusPx, childIconSizePx, childSpacingPx, influenceRadiusPx,
            config, !hitFolder, watchPoseTmp
        )

        if (folder != null) {
            HoneycombWatchLens.computePose(
                lastFodX, lastRegionCenterY,
                folderPanX, folderPanY,
                lastFodX, lastRegionCenterY,
                regionRadiusPx, parentIconSizePx, influenceRadiusPx, config.maxScale,
                watchPoseTmp
            )
            folder.cancelExternalAnimationForDirectTransform()
            folder.resetFolderDim()
            folder.translationX = watchPoseTmp.visualX - folder.targetX
            folder.translationY = watchPoseTmp.visualY - folder.targetY
            folder.applyScale(watchPoseTmp.scale)
            val folderFocus = FisheyeScale.cosineFactor(folderDist, maxOf(influenceRadiusPx, parentIconSizePx * 0.85f))
            folder.setIconAlpha(config.iconAlpha + (config.fisheyeZoomAlpha - config.iconAlpha) * folderFocus)
            folder.alpha = watchPoseTmp.edgeAlpha
            folder.visibility = if (watchPoseTmp.visible) View.VISIBLE else View.INVISIBLE
        }

        if (hitSub != null) {
            cancelFolderCollapseHover()
            activeFolderKeepAlive?.onSubBubbleHit()
            if (::watchSelectionRing.isInitialized) {
                if (isSelectionRingEnabled()) {
                    watchSelectionRing.setTarget(hitSub)
                    watchSelectionRing.syncPosition()
                } else {
                    watchSelectionRing.clear()
                }
            }
            if (currentSelectedSubBubble != hitSub) {
                currentSelectedSubBubble?.setSelectedState(false)
                hitSub.setSelectedState(true)
                hitSub.bringToFront()
                currentSelectedSubBubble = hitSub
                HintTextStyler.apply(headerTitle, hitSub.item, true, config)
                HintTextStyler.apply(headerSubtitle, hitSub.item, false, config)
                triggerSlideHaptic()
            }
        } else if (hitFolder) {
            if (currentSelectedSubBubble != null) {
                currentSelectedSubBubble?.setSelectedState(false)
                currentSelectedSubBubble = null
            }
            if (activeFolderKeepAlive?.isCollapseArmed == true) {
                if (::watchSelectionRing.isInitialized) {
                    if (isSelectionRingEnabled()) {
                        watchSelectionRing.setTarget(folder)
                        watchSelectionRing.syncPosition()
                    } else {
                        watchSelectionRing.clear()
                    }
                }
                if (!activeFolderSelected) {
                    activeFolderSelected = true
                    folder.setSelectedState(true)
                    folder.bringToFront()
                    showFolderCollapseHeader(folder)
                    triggerSlideHaptic()
                    removeCallbacks(folderCollapseRunnable)
                    postDelayed(folderCollapseRunnable, FolderKeepAliveZone.resolveHoverDelayMs(config.folderHoverDelayMs))
                }
            } else if (::watchSelectionRing.isInitialized) {
                watchSelectionRing.setTarget(null)
            }
        } else {
            activeFolderKeepAlive?.armCollapse()
            val hadSelected = (currentSelectedSubBubble != null) || activeFolderSelected
            cancelFolderCollapseHover()
            if (currentSelectedSubBubble != null) {
                currentSelectedSubBubble?.setSelectedState(false)
                currentSelectedSubBubble = null
            }
            val shouldDismiss = activeFolderKeepAlive?.shouldDismiss(probeX, probeY)
                ?: (folderDist > maxOf(childIconSizePx * 2.0f, parentIconSizePx * 1.8f))
            if (shouldDismiss) {
                if (::watchSelectionRing.isInitialized) {
                    watchSelectionRing.clear()
                }
                dismissFolderSubBubbles(animated = true)
                currentSelectedBubble?.setSelectedState(false)
                currentSelectedBubble = null
                HintTextStyler.reset(headerTitle, true, config)
                HintTextStyler.reset(headerSubtitle, false, config)
                headerTitle.text = defaultHeaderTitle()
                headerSubtitle.text = defaultHeaderSubtitle()
                return
            }
            if (::watchSelectionRing.isInitialized) {
                watchSelectionRing.setTarget(null)
            }
            if (hadSelected) {
                showFolderEmptyHeader(folder)
            }
        }
    }

    /** 文件夹子气泡展开时的滑动命中计算（与一级气泡共用距离鱼眼规则）。 */
    private fun handleFolderSubBubbleMove(touchX: Float, touchY: Float) {
        val iconSizePx = dpToPx(config.iconSize.toFloat())
        val influenceRadiusPx = dpToPx(config.influenceRadius.toFloat())
        // 与一级气泡统一使用 0.95x 命中阈值
        val threshold = iconSizePx * 0.95f
        val minDistOut = FloatArray(1)
        val closestSub = BubbleInteractionHelper.findNearestBubble(folderSubBubbles, touchX, touchY, minDistOut)
        val minDist = minDistOut[0]

        val folder = activeFolderBubble
        val folderDist = if (folder != null) {
            Math.hypot((touchX - folder.targetX).toDouble(), (touchY - folder.targetY).toDouble()).toFloat()
        } else Float.MAX_VALUE
        val hitFolder = (folder != null) &&
            FolderKeepAliveZone.isParentFolderHit(folderDist, threshold, minDist)
        val hitSub = (!hitFolder && closestSub != null && minDist < threshold)

        // 子气泡与一级气泡共用同一份距离型鱼眼缩放与透明度插值
        BubbleInteractionHelper.applyDistanceFisheye(
            folderSubBubbles, touchX, touchY,
            if (hitFolder) null else closestSub,
            if (hitFolder) Float.MAX_VALUE else minDist,
            influenceRadiusPx, threshold, config
        )

        if (hitSub) {
            cancelFolderCollapseHover()
            activeFolderKeepAlive?.onSubBubbleHit()
            if (::watchSelectionRing.isInitialized) {
                if (isSelectionRingEnabled()) {
                    watchSelectionRing.setTarget(closestSub)
                    watchSelectionRing.syncPosition()
                } else {
                    watchSelectionRing.clear()
                }
            }
            if (currentSelectedSubBubble != closestSub) {
                currentSelectedSubBubble?.setSelectedState(false)

                closestSub.setSelectedState(true)
                closestSub.bringToFront()
                currentSelectedSubBubble = closestSub

                HintTextStyler.apply(headerTitle, closestSub.item, true, config)
                HintTextStyler.apply(headerSubtitle, closestSub.item, false, config)
                triggerSlideHaptic()
            }
        } else if (hitFolder) {
            if (currentSelectedSubBubble != null) {
                currentSelectedSubBubble?.setSelectedState(false)
                currentSelectedSubBubble = null
            }
            if (activeFolderKeepAlive?.isCollapseArmed == true) {
                if (::watchSelectionRing.isInitialized) {
                    if (isSelectionRingEnabled()) {
                        watchSelectionRing.setTarget(folder)
                        watchSelectionRing.syncPosition()
                    } else {
                        watchSelectionRing.clear()
                    }
                }
                if (!activeFolderSelected) {
                    activeFolderSelected = true
                    folder.setSelectedState(true)
                    folder.bringToFront()
                    showFolderCollapseHeader(folder)
                    triggerSlideHaptic()
                    removeCallbacks(folderCollapseRunnable)
                    postDelayed(folderCollapseRunnable, FolderKeepAliveZone.resolveHoverDelayMs(config.folderHoverDelayMs))
                }
            } else if (::watchSelectionRing.isInitialized) {
                watchSelectionRing.setTarget(null)
            }
        } else {
            activeFolderKeepAlive?.armCollapse()
            val hadSelected = (currentSelectedSubBubble != null) || activeFolderSelected
            cancelFolderCollapseHover()
            if (currentSelectedSubBubble != null) {
                currentSelectedSubBubble?.setSelectedState(false)
                currentSelectedSubBubble = null
            }
            val shouldDismiss = activeFolderKeepAlive?.shouldDismiss(touchX, touchY)
                ?: (folderDist > iconSizePx * 1.55f)
            if (shouldDismiss) {
                if (::watchSelectionRing.isInitialized) {
                    watchSelectionRing.clear()
                }
                dismissFolderSubBubbles(animated = true)
                currentSelectedBubble?.setSelectedState(false)
                currentSelectedBubble = null
                HintTextStyler.reset(headerTitle, true, config)
                HintTextStyler.reset(headerSubtitle, false, config)
                headerTitle.text = "滑动选择快捷方式"
                headerSubtitle.text = defaultHeaderSubtitle()
                handleFingerHover(touchX, touchY)
                return
            }
            if (::watchSelectionRing.isInitialized) {
                watchSelectionRing.setTarget(null)
            }
            if (hadSelected) {
                showFolderEmptyHeader(folder)
            }
        }
    }

    /** 关闭并移除文件夹子气泡；animated=true 时播放向中心收拢动画。 */
    private fun dismissFolderSubBubbles(animated: Boolean = false) {
        cancelFolderCollapseHover()
        if (!animated && collapsingSubBubbles.isNotEmpty()) {
            val collapsing = ArrayList(collapsingSubBubbles)
            collapsingSubBubbles.clear()
            for (sub in collapsing) {
                sub.animate().setListener(null).setUpdateListener(null).cancel()
                sub.endExternalScaleAnimation()
                sub.resetBlur()
                bubblesContainer.removeView(sub)
            }
        }
        if (folderSubBubbles.isEmpty()) return
        if (::watchSelectionRing.isInitialized) {
            watchSelectionRing.clear()
        }
        val folder = activeFolderBubble
        val subs = ArrayList(folderSubBubbles)
        folderSubBubbles.clear()
        currentSelectedSubBubble = null
        activeFolderBubble = null
        activeFolderKeepAlive = null
        folderPanBounds = null
        folderPanX = 0f
        folderPanY = 0f
        ghostLayer.setExcludedSource(null)
        val watchMode = isHoneycombWatchMode()

        if (watchMode) {
            watchFolderChildExpanding = false
            val gen = ++watchFolderTransitionGen
            if (!animated) {
                for (sub in subs) {
                    sub.animate().setListener(null).setUpdateListener(null).cancel()
                    sub.endExternalScaleAnimation()
                    sub.resetBlur()
                    bubblesContainer.removeView(sub)
                }
                val anim = rootEmergeAnimator
                rootEmergeAnimator = null
                anim?.cancel()
                rootEmergeProgress = 1f
                rootEmergeAnchorBubble = null
                watchFolderCollapsing = false
                folder?.setActiveFolderLayer(false)
                folder?.resetFolderDim()
                return
            }
            collapsingSubBubbles.addAll(subs)
            val collapseX = if (folder != null) (folder.x + folder.width / 2f) else lastFodX
            val collapseY = if (folder != null) (folder.y + folder.height / 2f) else lastRegionCenterY
            watchFolderCollapsing = true
            FolderChildAnimator.playWatchFolderSqueezeOnCollapse(folder, config)
            FolderChildAnimator.playCollapse(subs, collapseX, collapseY, config) {
                for (sub in subs) {
                    sub.animate().setListener(null).setUpdateListener(null).cancel()
                    sub.endExternalScaleAnimation()
                    sub.resetBlur()
                    bubblesContainer.removeView(sub)
                    collapsingSubBubbles.remove(sub)
                }
                folder?.setActiveFolderLayer(false)
                if (gen != watchFolderTransitionGen || isDismissing) {
                    return@playCollapse
                }
                watchFolderCollapsing = false
                startWatchRootEmerge(collapseX, collapseY, folder, gen)
            }
            return
        }

        folder?.setActiveFolderLayer(false)
        if (!animated) {
            for (sub in subs) {
                sub.animate().setListener(null).setUpdateListener(null).cancel()
                sub.endExternalScaleAnimation()
                sub.resetBlur()
                bubblesContainer.removeView(sub)
            }
        } else {
            collapsingSubBubbles.addAll(subs)
            val collapseX = folder?.targetX ?: subs.first().targetX
            val collapseY = folder?.targetY ?: subs.first().targetY
            FolderChildAnimator.playCollapse(subs, collapseX, collapseY, config) {
                for (sub in subs) {
                    sub.animate().setListener(null).setUpdateListener(null).cancel()
                    sub.endExternalScaleAnimation()
                    sub.resetBlur()
                    bubblesContainer.removeView(sub)
                    collapsingSubBubbles.remove(sub)
                }
            }
        }

        val collapseDuration = config.folderChildCollapseDurationMs.coerceAtLeast(0).toLong()
        for (b in bubbleViews) {
            // 收起时同步恢复一级气泡大小与透明度
            b.animate().setListener(null).setUpdateListener(null).cancel()
            if (animated) {
                b.prepareExternalScaleTarget(1.0f, false)
                b.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(collapseDuration)
                    .setInterpolator(android.view.animation.LinearInterpolator())
                    .setUpdateListener {
                        b.syncBlurCornerRadiusWithViewScale()
                        b.clearGhost()
                    }
                    .setListener(object : AnimatorListenerAdapter() {
                        private var canceled = false
                        private var done = false

                        override fun onAnimationCancel(animation: Animator) {
                            canceled = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            if (done) return
                            done = true
                            b.animate().setListener(null)
                            b.endExternalScaleAnimation()
                            if (!canceled && !b.isFisheyeScaleActive()) {
                                b.ensureBlurAndRefreshBackground()
                                b.clearGhost()
                            }
                        }
                    })
                    .start()
                b.animateFolderRestore(config.iconAlpha, collapseDuration)
            } else {
                b.endExternalScaleAnimation()
                b.clearFisheyeTakeover()
                b.applyScale(1.0f)
                b.ensureBlurAndRefreshBackground()
                b.clearGhost()
                b.resetFolderDim()
                b.setIconAlpha(config.iconAlpha)
            }
        }
    }

    /** 反向阶段二：子项收拢完成后，将根气泡从文件夹位置平滑弹出至实时平移的球面透镜位姿。 */
    private fun startWatchRootEmerge(originX: Float, originY: Float, folder: CircularBubbleView?, gen: Int) {
        val targetAlpha = config.iconAlpha
        for (b in bubbleViews) {
            b.setActiveFolderLayer(false)
            if (b == folder) {
                b.animateFolderRestore(targetAlpha, 160L)
            } else {
                b.resetFolderDim()
                b.setIconAlpha(targetAlpha)
            }
        }
        val oldAnim = rootEmergeAnimator
        rootEmergeAnimator = null
        oldAnim?.cancel()
        rootEmergeOriginX = originX
        rootEmergeOriginY = originY
        rootEmergeAnchorBubble = folder
        rootEmergeAnchorStartScale = if (folder != null) maxOf(0.1f, folder.scaleX) else 1f
        rootEmergeProgress = 0f

        val emergeAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = FolderChildAnimator.createWatchSpringInterpolator(0.60f, 1.15f)
            addUpdateListener { anim ->
                if (gen != watchFolderTransitionGen || isDismissing || isEditMode) {
                    anim.cancel()
                    return@addUpdateListener
                }
                rootEmergeProgress = anim.animatedValue as Float
                applyLiveRootWatchPan(lastTouchX, lastTouchY)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (rootEmergeAnimator === this@apply) {
                        rootEmergeAnimator = null
                        rootEmergeProgress = 1f
                        rootEmergeAnchorBubble = null
                        rootEmergeAnchorStartScale = 1f
                        if (gen == watchFolderTransitionGen && !isDismissing && !isEditMode) {
                            val selected = applyLiveRootWatchPan(lastTouchX, lastTouchY)
                            applyRootSelectionChange(selected)
                        }
                    }
                }
            })
        }
        rootEmergeAnimator = emergeAnim
        emergeAnim.start()
    }

    private fun dpToPx(dp: Float): Float {
        return dp * context.resources.displayMetrics.density
    }

    private fun folderSafeBounds(): FloatArray {
        return BubbleInteractionHelper.computeFolderSafeBounds(this, dpToPx(8f))
    }

    /** 组件模糊 + 全屏模糊的高斯近似叠加，与 SystemUI 真机侧同源。 */
    private fun stackedBlurDp(component: Int): Float {
        return config.stackedBlurRadiusDp(
            component,
            context.resources.displayMetrics.density,
            config.approximateFullscreenBlurRadiusPx()
        )
    }
}
