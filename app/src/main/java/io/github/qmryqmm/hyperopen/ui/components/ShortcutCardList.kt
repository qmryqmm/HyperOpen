package io.github.qmryqmm.hyperopen.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.runtime.key
import androidx.compose.ui.viewinterop.AndroidView
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.factory.HyperOSMaterialFactory
import io.github.qmryqmm.hyperopen.model.ShortcutItem
import io.github.qmryqmm.hyperopen.ui.LocalHyperOpenConfig
import io.github.qmryqmm.hyperopen.ui.MiuixIconRegistry
import io.github.qmryqmm.hyperopen.ui.RemixIconRegistry
import io.github.qmryqmm.hyperopen.view.CircularBubbleView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 快捷方式卡片列表共享交互组件，供快捷项目列表与聚合文件夹子项列表复用。
 * 支持轻触编辑、长按不动多选，以及长按拖拽排序和跨文件夹移入/移出。
 */

/** 树形/卡片列表中的可视化行：key 用于拖拽与多选定位，scopeId 是「排序作用域」（同域才可交换位置）。 */
data class ShortcutRowNode(
    val key: String,
    val scopeId: String,
    val item: ShortcutItem,
    /** 0 = 顶层；1 = 文件夹子项 */
    val depth: Int,
    /** 子项所属文件夹 id（顶层行为 null） */
    val parentFolderId: String? = null,
)

/** 拖拽排序 + 长按多选的共享状态机。 */
class ShortcutListInteractionState {
    var draggingKey: String? by mutableStateOf(null)

    /** 手指从长按被拖起那一刻开始累加的总垂直拖动物理距离（绝对物理输入） */
    var totalDragY: Float by mutableFloatStateOf(0f)

    /** 拖拽开始时被拖拽项的窗口 Y 坐标（随内容收缩与滚动钳制同步变化）。 */
    var dragOriginWindowY: Float by mutableFloatStateOf(0f)

    val rowHeights = HashMap<String, Float>()
    /** 各行收缩前的完整实测高度（px），用于叠起期间零滞后折算当前行高。 */
    val fullRowHeights = HashMap<String, Float>()
    val rowBounds = HashMap<String, Pair<Float, Float>>() // key -> (topY, height)
    /** 各行在窗口坐标系下的顶部 Y 值，用于消除内容收缩与滚动钳制引起的锚点漂移。 */
    val rowWindowY = HashMap<String, Float>()

    /** 内容原点窗口 Y 提供器（优先由宿主通过 layoutInfo 计算，未设置时回退为 rowWindowY 最小值）。 */
    var anchorOriginWindowYProvider: (() -> Float?)? = null

    /** 相邻行之间的间距（density 感知像素值，由 shortcutRowGestures 在组合期写入）。 */
    var rowSpacingPx: Float by mutableFloatStateOf(10f)
    var selection: Set<String> by mutableStateOf(emptySet())
    var targetFolderKey: String? by mutableStateOf(null)
    var isDraggingOutOfFolder: Boolean by mutableStateOf(false)

    // 多选组合拖拽（叠起/散开）状态
    /** 组合拖拽进行中：其余选中卡片被“拾起”叠放到主卡下方随行 */
    var groupDragActive: Boolean by mutableStateOf(false)

    /** 松手散开阶段（叠放锚点已冻结到 groupScatterAnchorY） */
    var groupScattering: Boolean by mutableStateOf(false)

    /** 散开动画起始时冻结的叠放锚点 Y（主卡松手瞬间的视觉顶部） */
    var groupScatterAnchorY: Float by mutableFloatStateOf(0f)

    /** 被携带的行 key（不含主卡）。散开阶段会临时并入主卡，用于主卡的散开位移。 */
    var carriedKeys: Set<String> by mutableStateOf(emptySet())

    /** 行高被收缩的携带行 key 集合（不含主卡，避免散开瞬间主卡行高塌缩）。 */
    var shrunkKeys: Set<String> by mutableStateOf(emptySet())

    /** 携带行 → 叠放序号（1 起，决定下沉偏移与渲染层级） */
    val stackIndices = mutableStateMapOf<String, Int>()

    /** 拾起瞬间冻结的携带卡基准叠放偏移。 */
    val stackBaseOffsets = mutableStateMapOf<String, Float>()

    /** 松手瞬间冻结的散开起始偏移（= 基准偏移 + totalDragY，与拖拽段末值无缝衔接）。 */
    val stackScatterOffsets = mutableStateMapOf<String, Float>()

    /** 叠放进度：0=各行在自身槽位，1=完全叠到主卡下（叠起与散开共用同一进度，保证丝滑衔接） */
    val stackProgress = Animatable(0f)

    /** 相邻叠层露出高度（density 像素，shortcutRowGestures 组合期写入）——形成重叠阶梯感 */
    var stackGapPx: Float by mutableFloatStateOf(0f)

    /** 携带卡横向扇形错位（px/层），用于露出下层卡片边缘。 */
    var stackFanPx: Float by mutableFloatStateOf(0f)

    /** 叠起/散开动画的驱动协程（并发于手势循环之后，不阻塞手势收尾） */
    var stackAnimJob: Job? = null

    /** 组合拖拽世代令牌：新一轮 groupDrag 递增，用于取消上一轮尚未收敛的散开动画 */
    var stackGeneration: Int by mutableIntStateOf(0)

    val multiSelect: Boolean get() = selection.isNotEmpty()

    /** 主卡当前视觉顶部（窗口坐标 = 拾起窗口锚点 + 手指累计位移）。 */
    fun mainVisualTopY(): Float =
        dragOriginWindowY + totalDragY

    fun toggleSelection(key: String) {
        selection = if (key in selection) selection - key else selection + key
    }

    fun clearSelection() {
        selection = emptySet()
    }

    /** 计算行当前实际布局高度；携带行在叠起/散开期间按 stackProgress 实时折算。 */
    fun rowHeightNow(key: String): Float {
        val measured = rowHeights[key] ?: return 180f
        if ((groupDragActive || groupScattering) && key in shrunkKeys) {
            val full = fullRowHeights[key] ?: measured
            return full * (1f - stackProgress.value)
        }
        return measured
    }

    /** 锚定坐标系用行高：非携带行采用实测值以与 LazyColumn 补位动画同步。 */
    fun anchorRowHeight(key: String): Float {
        val measured = rowHeights[key] ?: return 180f
        if ((groupDragActive || groupScattering) && key in shrunkKeys) {
            val full = fullRowHeights[key] ?: measured
            return full * (1f - stackProgress.value)
        }
        return measured
    }

    /** 按槽位序号直接累加物理 Y（与 getNodeTopY 同规则：行高 + 行距）。 */
    fun topYOfSlot(slot: Int, nodes: List<ShortcutRowNode>): Float {
        var acc = 0f
        val end = slot.coerceIn(0, nodes.size)
        for (i in 0 until end) {
            acc += anchorRowHeight(nodes[i].key) + rowSpacingPx
        }
        return acc
    }

    /** 叠起末段（progress > 0.9）层距压缩系数，松手冻结与实时偏移共用以防跳变。 */
    fun stackGapComp(): Float =
        if (stackProgress.value > 0.9f) 0.85f + 0.15f * (1f - stackProgress.value) / 0.1f else 1f

    /** 长按手势触发后置位，用于抑制抬起时行内 clickable 误触发点击。 */
    var suppressClick: Boolean = false

    /** true = 正处于误触抑制窗口，点击处理端应忽略本次点击（非破坏性检查，可多端共用）。 */
    fun clickSuppressed(): Boolean = suppressClick

    /** 计算指定 key 在当前列表中的内容坐标顶部 Y。 */
    fun getNodeTopY(targetKey: String, nodes: List<ShortcutRowNode>): Float {
        var acc = 0f
        for (n in nodes) {
            if (n.key == targetKey) return acc
            acc += anchorRowHeight(n.key) + rowSpacingPx
        }
        return acc
    }

    /**
     * 计算节点当前窗口坐标 Y（内容原点窗口 Y + 内容坐标偏移），
     * 将滚动钳制与同步槽位交换解耦，避免拖拽闪烁。
     */
    fun windowTopOf(key: String, nodes: List<ShortcutRowNode>): Float {
        val minWin = anchorOriginWindowYProvider?.invoke()
            ?: rowWindowY.values.minOrNull()
            ?: 0f
        return minWin + getNodeTopY(key, nodes)
    }

    /** 根据拖拽增量检测移入/移出文件夹及同级中心线穿透交换。 */
    fun onDragDelta(
        dy: Float,
        nodes: List<ShortcutRowNode>,
        move: (node: ShortcutRowNode, dir: Int) -> Unit,
        canDropIntoFolder: Boolean = false,
        onHapticTick: (() -> Unit)? = null,
    ) {
        val dk = draggingKey ?: return
        // totalDragY 已在手势循环内统一累加，此处不重复累加

        val curIdx = nodes.indexOfFirst { it.key == dk }
        if (curIdx < 0) return
        val draggedNode = nodes[curIdx]

        // 被拖拽卡片当前的绝对视觉顶部和中心坐标（严格跟随手指输入，与底层重绘彻底解耦）
        val currentVisualTopY = mainVisualTopY()
        val dragH = rowHeights[dk] ?: 180f
        val dragCenterY = currentVisualTopY + dragH / 2f

        // 场景 1：拖拽子项（depth == 1）时的移出文件夹检测
        if (canDropIntoFolder && draggedNode.depth == 1) {
            val parentFolderId = draggedNode.parentFolderId
            if (parentFolderId != null) {
                val pTop = windowTopOf("top:$parentFolderId", nodes)
                val allChildNodes = nodes.filter { it.parentFolderId == parentFolderId }
                val pBottom = if (allChildNodes.isNotEmpty()) {
                    val lastChild = allChildNodes.last()
                    windowTopOf(lastChild.key, nodes) + (rowHeights[lastChild.key] ?: 180f)
                } else {
                    pTop + (rowHeights["top:$parentFolderId"] ?: 180f)
                }

                // 向上拖出父文件夹头部或向下拖出最末子项底部
                if (dragCenterY < pTop || dragCenterY > pBottom + 20f) {
                    isDraggingOutOfFolder = true
                    targetFolderKey = null
                    return // 处于准备移出到根列表状态，暂不触发内部子项交换
                } else {
                    isDraggingOutOfFolder = false
                }
            }
        } else {
            isDraggingOutOfFolder = false
        }

        // 场景 2：拖拽顶层非文件夹卡片时的移入文件夹检测
        if (canDropIntoFolder && draggedNode.depth == 0 && draggedNode.item.actionType != ShortcutItem.ACTION_FOLDER) {
            var foundFolderKey: String? = null
            for (node in nodes) {
                if (node.depth == 0 && node.item.actionType == ShortcutItem.ACTION_FOLDER && node.key != dk) {
                    val fTop = windowTopOf(node.key, nodes)
                    val childNodes = nodes.filter { it.parentFolderId == node.item.id }
                    val fBottom = if (childNodes.isNotEmpty()) {
                        val last = childNodes.last()
                        windowTopOf(last.key, nodes) + (rowHeights[last.key] ?: 180f)
                    } else {
                        fTop + (rowHeights[node.key] ?: 180f)
                    }

                    // 落在展开文件夹的整块区域内（含头部与子项区域）
                    if (dragCenterY in fTop..fBottom) {
                        foundFolderKey = node.key
                        break
                    }
                }
            }
            targetFolderKey = foundFolderKey
        } else {
            targetFolderKey = null
        }

        // 悬停在目标文件夹上准备移入时，暂不触发上下交换，方便平稳松手
        if (targetFolderKey != null) return

        // 场景 3：同级卡片中心线穿透交换（组合拖拽时跳过携带行）
        val dir = if (dy >= 0f) 1 else -1

        // 视觉方向上最近的同作用域行 = 作用域内相邻行
        var j = -1
        var k = curIdx + dir
        while (k in nodes.indices) {
            val candidate = nodes[k]
            if (candidate.scopeId == nodes[curIdx].scopeId &&
                candidate.key !in carriedKeys
            ) {
                j = k
                break
            }
            k += dir
        }
        if (j < 0) return

        val targetTopY = windowTopOf(nodes[j].key, nodes)
        val targetH = rowHeights[nodes[j].key] ?: 180f
        val targetCenterY = targetTopY + targetH / 2f

        // 当手指拖拽的中心线越过相邻卡片的中心线时，触发交换！
        val shouldSwap = if (dir > 0) {
            dragCenterY >= targetCenterY
        } else {
            dragCenterY <= targetCenterY
        }

        if (shouldSwap) {
            // 交换后槽位与偏移同步抵消，dragOriginWindowY 保持拾起值不变
            move(nodes[curIdx], dir)
            onHapticTick?.invoke()
        }
    }
}

@Composable
fun rememberShortcutListInteractionState(): ShortcutListInteractionState =
    remember { ShortcutListInteractionState() }

/**
 * 卡片行长按手势：长按拖拽排序 + 长按不动多选。
 * 抬起/滑动前不消费事件，轻触仍由卡片 onClick 处理、快速滑动仍由列表滚动处理。
 */
@Composable
fun Modifier.shortcutRowGestures(
    state: ShortcutListInteractionState,
    nodeKey: String,
    getNodes: () -> List<ShortcutRowNode>,
    move: (node: ShortcutRowNode, dir: Int) -> Unit,
    onLongPressNoMove: () -> Unit,
    canDropIntoFolder: Boolean = false,
    onDragStart: (() -> Unit)? = null,
    onDragSettled: () -> Unit = {},
    /** 组合拖拽松手时把整叠新顺序写回数据层（主卡 key + 携带卡按叠中顺序）。 */
    onGroupReorder: ((mainKey: String, carriedKeys: List<String>) -> Unit)? = null,
    /** 组合拖拽叠起开始时收起选中集内的展开态文件夹（散开完成后由 onGroupExpand 恢复）。 */
    onGroupCollapse: (() -> Unit)? = null,
    /** 组合拖拽散开完成后恢复叠起时被自动收起的文件夹。 */
    onGroupExpand: () -> Unit = {},
    rowSpacing: Dp = 10.dp,
): Modifier {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    state.rowSpacingPx = with(density) { rowSpacing.toPx() }
    return this.pointerInput(nodeKey) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // 新手势按下 → 清除上一次长按留下的误触抑制
            state.suppressClick = false
            // 阶段一：等待长按超时；提前滑动交给列表滚动，提前抬起交给卡片点击
            val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "cancel"
                    if (ch.changedToUpIgnoreConsumed()) return@withTimeoutOrNull "up"
                    val net = ch.position - down.position
                    if (abs(net.x) > viewConfiguration.touchSlop || abs(net.y) > viewConfiguration.touchSlop) {
                        return@withTimeoutOrNull "scroll"
                    }
                }
                "unreachable"
            } ?: "timeout"
            if (outcome != "timeout") return@awaitEachGesture
            // 阶段二：长按已触发，独占手势并记录窗口坐标拾起锚点
            state.suppressClick = true
            state.draggingKey = nodeKey
            val initialNodes = getNodes()
            // 窗口锚点吸收滚动钳制，内容偏移同步反映槽位交换
            state.dragOriginWindowY = state.windowTopOf(nodeKey, initialNodes)
            state.totalDragY = 0f
            state.targetFolderKey = null
            state.isDraggingOutOfFolder = false
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

            // 多选组合拖拽：仅当选中集与长按行同属一个排序作用域时启用叠起
            val pressedNode = initialNodes.firstOrNull { it.key == nodeKey }
            val groupDrag = state.multiSelect && nodeKey in state.selection && pressedNode != null &&
                initialNodes.filter { it.key in state.selection }.all { it.scopeId == pressedNode.scopeId }
            // 判断当前多选堆叠中是否包含文件夹
            val groupContainsFolder = groupDrag && initialNodes.any {
                it.key in state.selection && it.item.actionType == ShortcutItem.ACTION_FOLDER
            }
            if (groupDrag) {
                // 上一轮散开动画若未收敛，立即取消并冻结当前进度，作为本轮叠起起点（丝滑续接）
                state.stackAnimJob?.cancel()
                state.stackAnimJob = null
                state.stackGeneration++
                state.stackIndices.clear()
                state.stackBaseOffsets.clear()
                state.stackScatterOffsets.clear()
                state.carriedKeys = state.selection - nodeKey
                state.shrunkKeys = state.carriedKeys
                state.stackGapPx = with(density) { 16.dp.toPx() }
                // 每层右错 6dp 露出边缘条带，按视觉槽位顺序分配叠放序号
                state.stackFanPx = with(density) { 6.dp.toPx() }
                val orderedCarried = state.carriedKeys.sortedBy { key -> state.getNodeTopY(key, initialNodes) }
                var idx = 1
                orderedCarried.forEach { key ->
                    state.stackIndices[key] = idx
                    // 冻结拾起瞬间自身槽位 Y，使携带卡路径与后续补位解耦
                    state.stackBaseOffsets[key] = state.getNodeTopY(key, initialNodes)
                    idx++
                }
                state.groupScattering = false
                state.groupDragActive = true
                // 叠起含文件夹时先收起展开态文件夹（散开后恢复），不重取 dragOriginWindowY 以保持锚点稳定
                onGroupCollapse?.invoke()
                // 拾起即启动叠起弹簧动画，与手势循环并发运行
                state.stackAnimJob = scope.launch {
                    state.stackProgress.animateTo(
                        1f,
                        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                    )
                }
            }

            var dragDist = 0f
            var dragStarted = false
            var settledCalled = false
            try {
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id }
                    ev.changes.forEach { it.consume() }
                    if (ch == null || ch.changedToUpIgnoreConsumed()) {
                        if (dragDist <= viewConfiguration.touchSlop) {
                            onLongPressNoMove()
                            // 未拖动的长按：不进入散开动画，取消动画协程并复位叠放状态
                            if (groupDrag) {
                                state.stackAnimJob?.cancel()
                                state.stackAnimJob = null
                                state.groupDragActive = false
                                state.groupScattering = false
                                state.carriedKeys = emptySet()
                                state.shrunkKeys = emptySet()
                                state.stackIndices.clear()
                                state.stackBaseOffsets.clear()
                                state.stackScatterOffsets.clear()
                                onGroupExpand()
                                scope.launch { state.stackProgress.snapTo(0f) }
                            }
                        } else {
                            val droppingIntoFolder = state.targetFolderKey != null
                            val droppingOutOfFolder = state.isDraggingOutOfFolder
                            if (groupDrag) {
                                if (!droppingIntoFolder && !droppingOutOfFolder) {
                                    // 松手时写回新顺序并冻结散开起始偏移（与实时偏移共用 stackGapComp）
                                    onGroupReorder?.invoke(nodeKey, state.carriedKeys.toList())
                                    val settledNodes = getNodes()
                                    val mainVisualTopY = state.mainVisualTopY()
                                    state.carriedKeys.forEach { key ->
                                        val idx = state.stackIndices[key] ?: 0
                                        state.stackScatterOffsets[key] =
                                            (mainVisualTopY - state.windowTopOf(key, settledNodes)) +
                                                idx * state.stackGapPx * state.stackGapComp()
                                    }
                                    state.stackScatterOffsets[nodeKey] = mainVisualTopY -
                                        state.windowTopOf(nodeKey, settledNodes)
                                    // 主卡并入携带集参与散开位移，但 shrunkKeys 不含主卡以防行高塌缩
                                    state.carriedKeys = state.carriedKeys + nodeKey
                                    state.groupScattering = true
                                    state.groupScatterAnchorY = mainVisualTopY
                                } else {
                                    // 移入或移出文件夹场景：无需执行顺序重排与散开动画，立即复位叠放状态
                                    state.stackAnimJob?.cancel()
                                    state.stackAnimJob = null
                                    state.groupDragActive = false
                                    state.groupScattering = false
                                    state.carriedKeys = emptySet()
                                    state.shrunkKeys = emptySet()
                                    state.stackIndices.clear()
                                    state.stackBaseOffsets.clear()
                                    state.stackScatterOffsets.clear()
                                    onGroupExpand()
                                    scope.launch { state.stackProgress.snapTo(0f) }
                                }
                            }
                            if (dragStarted) {
                                settledCalled = true
                                onDragSettled()
                            }
                        }
                        break
                    }
                    val dp = ch.positionChangeIgnoreConsumed()
                    dragDist += abs(dp.x) + abs(dp.y)
                    if (dragDist > viewConfiguration.touchSlop && !dragStarted) {
                        dragStarted = true
                        // 组合拖拽不收起文件夹，避免选中的子项从节点树消失
                        if (!groupDrag) onDragStart?.invoke()
                    }
                    if (dp != Offset.Zero) {
                        state.totalDragY += dp.y
                        // 组合拖拽触发主卡重排；含文件夹时禁止拖入其他文件夹
                        state.onDragDelta(
                            dy = dp.y,
                            nodes = getNodes(),
                            move = move,
                            canDropIntoFolder = canDropIntoFolder && (!groupDrag || !groupContainsFolder),
                            onHapticTick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            },
                        )
                    }
                }
            } finally {
                if (dragStarted && !settledCalled) {
                    settledCalled = true
                    onDragSettled()
                }
                state.draggingKey = null
                state.totalDragY = 0f
                state.targetFolderKey = null
                state.isDraggingOutOfFolder = false
            }
            if (groupDrag && dragStarted) {
                // 独立协程驱动散开动画，使卡片弹回重排后的新槽位
                val gen = state.stackGeneration
                state.stackAnimJob?.cancel()
                state.stackAnimJob = scope.launch {
                    try {
                        state.stackProgress.animateTo(
                            0f,
                            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
                        )
                    } finally {
                        if (gen == state.stackGeneration) {
                            state.groupDragActive = false
                            state.groupScattering = false
                            state.carriedKeys = emptySet()
                            state.shrunkKeys = emptySet()
                            state.stackIndices.clear()
                            state.stackBaseOffsets.clear()
                            state.stackScatterOffsets.clear()
                            // 散开完成：恢复叠起时被自动收起的文件夹
                            onGroupExpand()
                        }
                    }
                }
            } else if (groupDrag) {
                state.groupDragActive = false
                state.groupScattering = false
                state.carriedKeys = emptySet()
                state.shrunkKeys = emptySet()
                state.stackIndices.clear()
                state.stackBaseOffsets.clear()
                state.stackScatterOffsets.clear()
                onGroupExpand()
            }
        }
    }
}

/**
 * 拖拽中的行视觉反馈：整块随手势平移并伴随主卡抬起缩放。
 * @param enableSwapAnimation 非 Lazy 列表（如普通 Column）开启槽位补位动画
 */
@Composable
fun Modifier.dragRowVisuals(
    state: ShortcutListInteractionState,
    node: ShortcutRowNode,
    nodes: List<ShortcutRowNode>,
    enableSwapAnimation: Boolean = false,
): Modifier {
    val dragKey = state.draggingKey
    val draggedFolderId = if (dragKey != null) {
        nodes.firstOrNull { it.key == dragKey }?.let { if (it.depth == 0) it.item.id else null }
    } else null
    // 跨层多选不触发组合叠起，拖拽文件夹时整块子项随行
    val inDragBlock = dragKey == node.key || (draggedFolderId != null && node.parentFolderId == draggedFolderId)
    val isMain = dragKey == node.key

    // 拖拽中主卡走 inDragBlock 跟随手指，其余选中行走 carried 分支；散开时主卡并入 carried
    val carried = state.groupDragActive && !inDragBlock && node.key in state.carriedKeys
    val stackIdx = if (carried) (state.stackIndices[node.key] ?: 0) else 0

    // 仅拖拽中的关联行在绘制阶段读取窗口坐标偏移，避免正常滑动触发可见行全量重组
    val anchorKey = if (inDragBlock) {
        if (draggedFolderId != null && node.parentFolderId == draggedFolderId) dragKey else node.key
    } else null
    val latestNodes = rememberUpdatedState(nodes)

    // 槽位补位动画：仅非 Lazy 列表启用，组合期同步写入增量偏移并从该偏移弹簧归零
    val swapOffset = if (enableSwapAnimation) {
        val slotIndex = nodes.indexOfFirst { it.key == node.key }
        val offsetState = remember(node.key) { mutableFloatStateOf(0f) }
        val slotMemo = remember(node.key) { intArrayOf(-1) }
        val animVersion = remember(node.key) { mutableIntStateOf(0) }

        val prevSlot = slotMemo[0]
        if (slotIndex >= 0 && prevSlot != slotIndex) {
            slotMemo[0] = slotIndex
            if (prevSlot >= 0 && state.draggingKey != node.key) {
                // 非拖拽主行的槽位变化：立即叠加补位偏移（动画进行中再次交换则从剩余偏移继续）
                val delta = state.topYOfSlot(prevSlot, nodes) - state.topYOfSlot(slotIndex, nodes)
                if (abs(delta) > 0.5f) {
                    offsetState.floatValue += delta
                    animVersion.intValue++
                }
            }
        }

        LaunchedEffect(animVersion.intValue) {
            if (animVersion.intValue == 0) return@LaunchedEffect
            val start = offsetState.floatValue
            if (abs(start) < 0.5f) return@LaunchedEffect
            animate(
                initialValue = start,
                targetValue = 0f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            ) { v, _ -> offsetState.floatValue = v }
        }
        offsetState
    } else null

    return this
        .graphicsLayer {
            if (carried) {
                // 按叠放序号下沉、右错、微缩并递增阴影，形成扇形卡叠层次
                val currentNodes = latestNodes.value
                val p = state.stackProgress.value
                val base = if (state.groupScattering) {
                    state.stackScatterOffsets[node.key] ?: 0f
                } else {
                    // 实时修正自身槽位到主卡下方阶梯的窗口坐标差值
                    val mainVisualTopY = state.mainVisualTopY()
                    val ownSlotY = state.windowTopOf(node.key, currentNodes)
                    (mainVisualTopY - ownSlotY) + stackIdx * state.stackGapPx * state.stackGapComp()
                }
                translationY = base * p
                translationX = state.stackFanPx * stackIdx * p
                val scale = 1f - 0.005f * stackIdx * p
                scaleX = scale
                scaleY = scale
                shadowElevation = 10f * p + stackIdx * 2f * p
                shape = RoundedCornerShape(16.dp)
                clip = false
                alpha = 1f
            } else if (inDragBlock && anchorKey != null) {
                val anchorSlotY = state.windowTopOf(anchorKey, latestNodes.value)
                translationY = state.mainVisualTopY() - anchorSlotY
            } else if (swapOffset != null && swapOffset.floatValue != 0f) {
                translationY = swapOffset.floatValue
            }
            if (isMain) {
                scaleX = 1.02f
                scaleY = 1.02f
                shadowElevation = 14f
                shape = RoundedCornerShape(16.dp)
                clip = false
            }
        }
        .then(
            if (carried && node.key in state.shrunkKeys) {
                // 携带行随叠起进度收缩行高以闭合原空位（主卡不参与收缩），
                // 并记录完整实测高度供 rowHeightNow 零滞后折算
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    state.fullRowHeights[node.key] = placeable.height.toFloat()
                    val shrink = placeable.height * (1f - state.stackProgress.value)
                    val h = shrink.roundToInt().coerceIn(0, placeable.height)
                    layout(placeable.width, h) {
                        placeable.placeRelative(0, 0)
                    }
                }
            } else {
                Modifier
            },
        )
        .zIndex(
            if (carried) 0.9f - stackIdx * 0.01f
            else if (isMain) 1f
            else if (inDragBlock) 0.5f
            else 0f,
        )
}

/**
 * 快捷方式卡片（图标 + 标题 + 副标题 + 可选右侧控件）。
 * 选中时卡片外圈显示主题色高亮光晕；作为拖入目标或准备移出时显示呼吸边框与提示。
 */
@Composable
fun ShortcutCard(
    item: ShortcutItem,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    isDropTarget: Boolean = false,
    isDraggingOut: Boolean = false,
    summaryOverride: String? = null,
    endActions: (@Composable () -> Unit)? = null,
    onClick: () -> Unit = {},
) {
    val primary = MiuixTheme.colorScheme.primary
    Card(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                if (isDropTarget || isDraggingOut) {
                    val grow = 3.dp.toPx()
                    drawRoundRect(
                        color = primary,
                        topLeft = Offset(-grow, -grow),
                        size = Size(size.width + 2 * grow, size.height + 2 * grow),
                        cornerRadius = CornerRadius(18.dp.toPx()),
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                    drawRoundRect(
                        color = primary.copy(alpha = 0.14f),
                        topLeft = Offset(-grow, -grow),
                        size = Size(size.width + 2 * grow, size.height + 2 * grow),
                        cornerRadius = CornerRadius(18.dp.toPx()),
                    )
                } else if (selected) {
                    val grow = 3.dp.toPx()
                    drawRoundRect(
                        color = primary.copy(alpha = 0.18f),
                        topLeft = Offset(-grow, -grow),
                        size = Size(size.width + 2 * grow, size.height + 2 * grow),
                        cornerRadius = CornerRadius(18.dp.toPx()),
                    )
                }
            },
    ) {
        BasicComponent(
            title = item.title,
            summary = when {
                isDropTarget -> "松手直接放入此文件夹"
                isDraggingOut -> "松手移出到快捷列表"
                summaryOverride != null -> summaryOverride
                else -> item.subtitle.ifBlank { "点击编辑快捷方式参数" }
            },
            startAction = { ShortcutIconBox(item) },
            endActions = { endActions?.invoke() },
            onClick = onClick,
        )
    }
}

/** 38dp 快捷方式卡片图标：与实际唤出的悬浮球气泡 (CircularBubbleView) 同源渲染。 */
@Composable
fun ShortcutIconBox(item: ShortcutItem) {
    ShortcutBubbleIcon(
        item = item,
        size = 38.dp,
    )
}

/** 将可能包含大段 Base64 或长 JSON 的字段折叠为「长度:哈希」摘要，减少 viewKey 拼接开销。 */
private fun compactKeyToken(value: String?): String {
    if (value.isNullOrEmpty()) return "0:0"
    return "${value.length}:${value.hashCode()}"
}

/**
 * 快捷方式气泡图标：直接复用 [CircularBubbleView]，
 * 确保列表卡片与真实锁屏、预览页的材质光学和裁切渲染完全一致。
 */
@Composable
fun ShortcutBubbleIcon(
    item: ShortcutItem,
    size: Dp,
    modifier: Modifier = Modifier,
    config: HyperOpenConfig? = null,
    isSelected: Boolean = false,
    enableSystemBlur: Boolean = false,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val liveConfig = LocalHyperOpenConfig.current
    val cfg = config ?: liveConfig ?: remember(ctx) { HyperOpenConfig.loadFromApp(ctx, false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val sizePx = with(density) { size.roundToPx() }
    val resolvedStyle = HyperOSMaterialFactory.resolveActiveStyle(ctx, cfg.materialStyle)

    // 图标相关配置变化时整体重建视图，其余参数通过 update 实时热同步
    val viewKey = listOf(
        item.id,
        compactKeyToken(item.iconPackage),
        compactKeyToken(item.iconGlyph),
        item.actionType,
        compactKeyToken(item.actionPayload),
        item.appIconCropMode, item.glyphPadEnabled, item.glyphPadColor, item.glyphPadAlpha,
        item.tintColor, sizePx, resolvedStyle,
        cfg.appIconCropMode, cfg.glyphPadEnabled, cfg.glyphPadColor, cfg.glyphPadMode,
    ).joinToString("|")

    key(viewKey) {
        AndroidView(
            factory = { viewCtx ->
                CircularBubbleView(viewCtx, item, resolvedStyle, sizePx, viewCtx.classLoader, cfg, enableSystemBlur)
            },
            modifier = modifier.size(size),
            update = { v ->
                v.setSystemBlurEnabled(enableSystemBlur)
                v.updateConfig(cfg)
                v.setSelectedState(isSelected)
            },
        )
    }
}

/** 复制快捷方式：新 UUID、标题加「副本」；文件夹深拷贝（子项全部换新 id）。 */
fun duplicateShortcut(item: ShortcutItem): ShortcutItem {
    val copy = item.copy()
    copy.id = UUID.randomUUID().toString()
    copy.title = item.title + " 副本"
    if (copy.actionType == ShortcutItem.ACTION_FOLDER) {
        val children = copy.parseFolderChildren().map { c ->
            c.copy().also { it.id = UUID.randomUUID().toString() }
        }
        copy.setFolderChildren(children)
    }
    return copy
}

/** 新建空白子快捷方式（聚合文件夹子项默认模板）。 */
fun newBlankChildShortcut(): ShortcutItem = ShortcutItem(
    UUID.randomUUID().toString(),
    "新子快捷方式",
    "",
    ShortcutItem.ACTION_APP,
    "",
    "",
    "remix:sparkling-fill",
    0xFFFFFFFF.toInt(),
    true,
    true,
    0xFF2A82E4.toInt(),
    ShortcutItem.DEFAULT_GLYPH_PAD_ALPHA,
)
