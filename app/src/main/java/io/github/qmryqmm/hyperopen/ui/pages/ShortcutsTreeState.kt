package io.github.qmryqmm.hyperopen.ui.pages

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import io.github.qmryqmm.hyperopen.model.ShortcutItem
import io.github.qmryqmm.hyperopen.ui.components.ShortcutListInteractionState
import io.github.qmryqmm.hyperopen.ui.components.ShortcutRowNode
import io.github.qmryqmm.hyperopen.ui.components.duplicateShortcut
import io.github.qmryqmm.hyperopen.ui.components.rememberBarBlurModifier
import io.github.qmryqmm.hyperopen.ui.components.rememberShortcutListInteractionState
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Copy
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.MoveFile
import top.yukonga.miuix.kmp.icon.extended.SelectAll
import top.yukonga.miuix.kmp.icon.extended.Share
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.UUID

/**
 * 快捷方式树形列表的状态与批量操作管理器。
 * 供主界面列表与底部多选操作栏（替代常规底栏）共享状态。
 */
class ShortcutsTreeState(
    val shortcuts: SnapshotStateList<ShortcutItem>,
    val interactionState: ShortcutListInteractionState,
    val onShortcutsChanged: () -> Unit,
    val context: Context,
) {
    var version by mutableIntStateOf(0)
    var collapsedFolders by mutableStateOf<Set<String>>(emptySet())
    var showMoveDialog by mutableStateOf(false)
    var showDeleteDialog by mutableStateOf(false)

    val multiSelect: Boolean
        get() = interactionState.multiSelect

    val selectedCount: Int
        get() = interactionState.selection.size

    val isAllSelected: Boolean
        get() {
            val nodes = buildNodes()
            return nodes.isNotEmpty() && nodes.all { it.key in interactionState.selection }
        }

    private data class TreeSnapshot(
        val nodes: List<ShortcutRowNode>,
        val folderChildCounts: Map<String, Int>,
    )

    private val treeSnapshot: TreeSnapshot by derivedStateOf { computeTreeSnapshot() }

    private fun computeTreeSnapshot(): TreeSnapshot {
        @Suppress("UNUSED_VARIABLE")
        val v = version // 订阅 version 触发重组，确保子项变动时立即刷新
        val nodes = ArrayList<ShortcutRowNode>(shortcuts.size + 8)
        val counts = HashMap<String, Int>()
        val seenKeys = HashSet<String>()

        fun uniqueKey(baseKey: String): String {
            if (seenKeys.add(baseKey)) return baseKey
            var count = 2
            while (true) {
                val candidate = "$baseKey#$count"
                if (seenKeys.add(candidate)) return candidate
                count++
            }
        }

        for (item in shortcuts) {
            val topKey = uniqueKey("top:${item.id}")
            nodes.add(ShortcutRowNode(topKey, "root", item, 0, null))
            if (item.actionType == ShortcutItem.ACTION_FOLDER) {
                val children = item.parseFolderChildren()
                counts[item.id] = children.size
                if (item.id !in collapsedFolders) {
                    for (child in children) {
                        val childKey = uniqueKey("child:${item.id}:${child.id}")
                        nodes.add(ShortcutRowNode(childKey, "folder:${item.id}", child, 1, item.id))
                    }
                }
            }
        }
        return TreeSnapshot(nodes, counts)
    }

    fun buildNodes(): List<ShortcutRowNode> = treeSnapshot.nodes

    /** 返回聚合文件夹的当前子项数量（复用树快照缓存，避免列表中重复解析 JSON）。 */
    fun folderChildCount(folderId: String): Int = treeSnapshot.folderChildCounts[folderId] ?: 0

    fun toggleFolderCollapsed(folderId: String) {
        collapsedFolders = if (folderId in collapsedFolders) {
            collapsedFolders - folderId
        } else {
            collapsedFolders + folderId
        }
    }

    fun isFolderCollapsed(folderId: String): Boolean = folderId in collapsedFolders

    /** 拖拽期间被自动收起的文件夹 id（松手后恢复其拖拽前的展开状态）。 */
    var dragCollapsedFolderId: String? = null

    /** 拖拽文件夹开始时收起其子项（子项位于下方，不影响自身 topY 与拖拽锚点）。 */
    fun autoCollapseDraggedFolder(folderId: String) {
        if (dragCollapsedFolderId != null) return
        if (folderId in collapsedFolders) return // 本来就是收起态，无需记录
        dragCollapsedFolderId = folderId
        collapsedFolders = collapsedFolders + folderId
    }

    /** 组合拖拽（多选叠起）期间被自动收起的文件夹 id 集合（松手后恢复原展开状态）。 */
    var groupDragCollapsedFolderIds: Set<String> = emptySet()

    /** 多选叠起时收起选中集内的展开文件夹（同层校验保证不会移除携带行，且不影响自身 topY）。 */
    fun autoCollapseFoldersForGroupDrag(folderIds: Collection<String>) {
        val newlyCollapsed = folderIds.filter { it !in collapsedFolders }
        if (newlyCollapsed.isEmpty()) return
        groupDragCollapsedFolderIds = newlyCollapsed.toSet()
        collapsedFolders = collapsedFolders + newlyCollapsed.toSet()
    }

    /** 组合拖拽结束（散开完成）恢复叠起时被自动收起的文件夹。 */
    fun restoreFoldersExpandedAfterGroupDrag() {
        if (groupDragCollapsedFolderIds.isEmpty()) return
        collapsedFolders = collapsedFolders - groupDragCollapsedFolderIds
        groupDragCollapsedFolderIds = emptySet()
    }

    /** 拖拽结束（松手/取消）恢复被拖文件夹拖拽前的展开状态。 */
    fun restoreDraggedFolderExpanded() {
        dragCollapsedFolderId?.let { collapsedFolders = collapsedFolders - it }
        dragCollapsedFolderId = null
    }

    /** 切换文件夹子项开关（子项存在父文件夹 payload 内，必须写回父文件夹而非顶层列表）。 */
    fun toggleChildEnabled(node: ShortcutRowNode, enabled: Boolean) {
        val fid = node.parentFolderId ?: return
        val fi = shortcuts.indexOfFirst { it.id == fid }
        if (fi < 0) return
        val folder = shortcuts[fi]
        val children = folder.parseFolderChildren().map { c ->
            if (c.id == node.item.id) c.copy().apply { this.enabled = enabled } else c
        }
        shortcuts[fi] = folder.copy().apply { setFolderChildren(children) }
        version++
        onShortcutsChanged()
    }

    fun selectAllOrNone() {
        val allKeys = buildNodes().map { it.key }.toSet()
        if (allKeys.isNotEmpty() && interactionState.selection.containsAll(allKeys)) {
            interactionState.clearSelection()
        } else {
            interactionState.selection = allKeys
        }
    }

    fun selectedNodes(): List<ShortcutRowNode> {
        val sel = interactionState.selection
        val all = buildNodes()
        val selectedFolderIds = all
            .filter { it.depth == 0 && it.item.actionType == ShortcutItem.ACTION_FOLDER && it.key in sel }
            .map { it.item.id }
            .toSet()
        return all.filter { node ->
            node.key in sel && !(
                node.depth == 1 && (
                    "top:${node.parentFolderId}" in sel ||
                    (node.parentFolderId != null && node.parentFolderId in selectedFolderIds)
                )
            )
        }
    }

    /** 提取多选状态下的待分享条目：已选文件夹完整保留，剔除同时被选中的父文件夹子项，仅保留孤立子项。 */
    fun collectSelectedShortcutsForShare(): List<ShortcutItem> {
        val sel = interactionState.selection
        if (sel.isEmpty()) return emptyList()
        val nodes = buildNodes()
        val selectedFolderIds = nodes
            .filter { it.depth == 0 && it.item.actionType == ShortcutItem.ACTION_FOLDER && it.key in sel }
            .map { it.item.id }
            .toSet()
        val result = ArrayList<ShortcutItem>()
        for (node in nodes) {
            if (node.key !in sel) continue
            if (node.depth == 1 && (
                    "top:${node.parentFolderId}" in sel ||
                    (node.parentFolderId != null && node.parentFolderId in selectedFolderIds)
                )
            ) {
                continue
            }
            result.add(node.item.copy())
        }
        return result
    }

    fun moveNode(node: ShortcutRowNode, dir: Int) {
        if (node.depth == 0) {
            val i = shortcuts.indexOfFirst { it.id == node.item.id }
            val j = i + dir
            if (i < 0 || j < 0 || j >= shortcuts.size) return
            val tmp = shortcuts[i]
            shortcuts[i] = shortcuts[j]
            shortcuts[j] = tmp
        } else {
            val fi = shortcuts.indexOfFirst { it.id == node.parentFolderId }
            if (fi < 0) return
            val folder = shortcuts[fi]
            val children = folder.parseFolderChildren().toMutableList()
            val i = children.indexOfFirst { it.id == node.item.id }
            val j = i + dir
            if (i < 0 || j < 0 || j >= children.size) return
            val tmp = children[i]
            children[i] = children[j]
            children[j] = tmp
            // 采用深拷贝新对象替换，确保 SnapshotStateList 派发重组
            shortcuts[fi] = folder.copy().apply { setFolderChildren(children) }
        }
        version++
        onShortcutsChanged()
    }

    /** 组合拖拽松手后写回同层排序：将携带卡按相对顺序紧随主卡插入。 */
    fun reorderGroup(mainKey: String, carriedKeys: List<String>) {
        val nodes = buildNodes()
        val mainNode = nodes.firstOrNull { it.key == mainKey } ?: return
        val carriedNodes = carriedKeys.mapNotNull { key -> nodes.firstOrNull { it.key == key } }
        if (carriedNodes.isEmpty()) return
        if (mainNode.depth == 0) {
            // 顶层：主卡位置之后依次放携带卡，其余保持相对顺序
            val carriedIds = carriedNodes.map { it.item.id }.toSet()
            val rest = shortcuts.filter { it.id !in carriedIds }
            val insertAt = rest.indexOfFirst { it.id == mainNode.item.id } + 1
            if (insertAt <= 0) return
            val newOrder = rest.toMutableList()
            newOrder.addAll(insertAt, carriedNodes.map { it.item })
            shortcuts.clear()
            shortcuts.addAll(newOrder)
        } else {
            // 文件夹子项：同层重排子项列表
            val fi = shortcuts.indexOfFirst { it.id == mainNode.parentFolderId }
            if (fi < 0) return
            val folder = shortcuts[fi]
            val children = folder.parseFolderChildren().toMutableList()
            val carriedIds = carriedNodes.map { it.item.id }.toSet()
            val rest = children.filter { it.id !in carriedIds }
            val insertAt = rest.indexOfFirst { it.id == mainNode.item.id } + 1
            val newChildren = rest.toMutableList()
            newChildren.addAll(insertAt, carriedNodes.map { it.item })
            shortcuts[fi] = folder.copy().apply { setFolderChildren(newChildren) }
        }
        version++
        onShortcutsChanged()
    }

    /** 组合拖拽换位：以主卡跳过中间携带卡直接与目标卡交换，松手后再由 reorderGroup 落位整叠。 */
    fun moveGroupNode(node: ShortcutRowNode, dir: Int) {
        val nodes = buildNodes()
        val carriedIds = nodes.filter { it.key in interactionState.carriedKeys }.map { it.item.id }.toSet()
        if (node.depth == 0) {
            val i = shortcuts.indexOfFirst { it.id == node.item.id }
            if (i < 0) return
            var j = i + dir
            while (j in shortcuts.indices && shortcuts[j].id in carriedIds) j += dir
            if (j !in shortcuts.indices) return
            val main = shortcuts.removeAt(i)
            shortcuts.add(j, main) // dir>0 时目标已前移一位，add(j) 恰好落在目标之后；dir<0 时落在目标之前
        } else {
            val fi = shortcuts.indexOfFirst { it.id == node.parentFolderId }
            if (fi < 0) return
            val folder = shortcuts[fi]
            val children = folder.parseFolderChildren().toMutableList()
            val i = children.indexOfFirst { it.id == node.item.id }
            if (i < 0) return
            var j = i + dir
            while (j in children.indices && children[j].id in carriedIds) j += dir
            if (j !in children.indices) return
            val main = children.removeAt(i)
            children.add(j, main)
            shortcuts[fi] = folder.copy().apply { setFolderChildren(children) }
        }
        version++
        onShortcutsChanged()
    }

    /** 将拖拽的卡片直接移入目标聚合文件夹。 */
    fun dropIntoFolder(draggedKey: String, targetFolderKey: String) {
        val nodes = buildNodes()
        val draggedNode = nodes.firstOrNull { it.key == draggedKey } ?: return
        val targetNode = nodes.firstOrNull { it.key == targetFolderKey } ?: return
        val draggedItem = draggedNode.item
        val targetFolder = targetNode.item
        if (targetFolder.actionType != ShortcutItem.ACTION_FOLDER) return
        if (draggedItem.id == targetFolder.id) return

        // 1) 从来源移除
        if (draggedNode.depth == 0) {
            shortcuts.removeAll { it.id == draggedItem.id }
        } else {
            val fromFolderId = draggedNode.parentFolderId ?: return
            val fromFi = shortcuts.indexOfFirst { it.id == fromFolderId }
            if (fromFi >= 0) {
                val fromFolder = shortcuts[fromFi]
                val fromChildren = fromFolder.parseFolderChildren().filter { it.id != draggedItem.id }
                shortcuts[fromFi] = fromFolder.copy().apply { setFolderChildren(fromChildren) }
            }
        }

        // 2) 移入目标文件夹（若 id 冲突则分配新 UUID，防止 Compose key 碰撞）
        val toFi = shortcuts.indexOfFirst { it.id == targetFolder.id }
        if (toFi >= 0) {
            val toFolder = shortcuts[toFi]
            val toChildren = toFolder.parseFolderChildren().toMutableList()
            val finalItem = if (toChildren.any { it.id == draggedItem.id }) {
                draggedItem.copy().also { it.id = UUID.randomUUID().toString() }
            } else {
                draggedItem
            }
            toChildren.add(finalItem)
            shortcuts[toFi] = toFolder.copy().apply { setFolderChildren(toChildren) }
            // 确保该目标文件夹展开，让用户直接看到移入效果
            collapsedFolders = collapsedFolders - targetFolder.id
        }

        interactionState.clearSelection()

        version++
        onShortcutsChanged()
        interactionState.targetFolderKey = null
        interactionState.draggingKey = null
        interactionState.totalDragY = 0f
        Toast.makeText(context, "已将「${draggedItem.title}」放入「${targetFolder.title}」", Toast.LENGTH_SHORT).show()
    }

    /** 将多个卡片批量移入目标聚合文件夹。 */
    fun dropGroupIntoFolder(keys: List<String>, targetFolderKey: String) {
        val nodes = buildNodes()
        val targetNode = nodes.firstOrNull { it.key == targetFolderKey } ?: return
        val targetFolder = targetNode.item
        if (targetFolder.actionType != ShortcutItem.ACTION_FOLDER) return

        val keySet = keys.toSet()
        val selectedFolderIds = nodes
            .filter { it.depth == 0 && it.item.actionType == ShortcutItem.ACTION_FOLDER && it.key in keySet }
            .map { it.item.id }
            .toSet()

        // 收集待移入的节点（排除文件夹本身、目标文件夹本身、父文件夹已在选集内的子项以及已属于目标文件夹的子项）
        val targetNodes = keys.mapNotNull { k -> nodes.firstOrNull { it.key == k } }
            .filter { node ->
                node.item.actionType != ShortcutItem.ACTION_FOLDER &&
                    node.item.id != targetFolder.id &&
                    !(node.depth == 1 && (
                        "top:${node.parentFolderId}" in keySet ||
                        (node.parentFolderId != null && node.parentFolderId in selectedFolderIds) ||
                        node.parentFolderId == targetFolder.id
                    ))
            }
        if (targetNodes.isEmpty()) return

        // 1) 从来源移除
        val rootIdsToRemove = targetNodes.filter { it.depth == 0 }.map { it.item.id }.toSet()
        if (rootIdsToRemove.isNotEmpty()) {
            shortcuts.removeAll { it.id in rootIdsToRemove }
        }

        val childNodesByFolder = targetNodes.filter { it.depth != 0 && it.parentFolderId != null }
            .groupBy { it.parentFolderId!! }
        for ((fromFolderId, childGroup) in childNodesByFolder) {
            val fromFi = shortcuts.indexOfFirst { it.id == fromFolderId }
            if (fromFi >= 0) {
                val fromFolder = shortcuts[fromFi]
                val groupIds = childGroup.map { it.item.id }.toSet()
                val fromChildren = fromFolder.parseFolderChildren().filter { it.id !in groupIds }
                shortcuts[fromFi] = fromFolder.copy().apply { setFolderChildren(fromChildren) }
            }
        }

        // 2) 移入目标文件夹
        val toFi = shortcuts.indexOfFirst { it.id == targetFolder.id }
        if (toFi >= 0) {
            val toFolder = shortcuts[toFi]
            val toChildren = toFolder.parseFolderChildren().toMutableList()
            for (node in targetNodes) {
                val item = node.item
                val finalItem = if (toChildren.any { it.id == item.id }) {
                    item.copy().also { it.id = UUID.randomUUID().toString() }
                } else {
                    item
                }
                toChildren.add(finalItem)
            }
            shortcuts[toFi] = toFolder.copy().apply { setFolderChildren(toChildren) }
            collapsedFolders = collapsedFolders - targetFolder.id
        }

        // 清理多选状态
        interactionState.clearSelection()

        version++
        onShortcutsChanged()
        interactionState.targetFolderKey = null
        interactionState.draggingKey = null
        interactionState.totalDragY = 0f
        Toast.makeText(context, "已将 ${targetNodes.size} 个快捷方式放入「${targetFolder.title}」", Toast.LENGTH_SHORT).show()
    }

    /** 将拖拽的子快捷方式移出文件夹，插入到根目录列表中。 */
    fun dropOutOfFolder(draggedKey: String) {
        val nodes = buildNodes()
        val draggedNode = nodes.firstOrNull { it.key == draggedKey } ?: return
        if (draggedNode.depth != 1) return
        val draggedItem = draggedNode.item
        val fromFolderId = draggedNode.parentFolderId ?: return
        val fromFi = shortcuts.indexOfFirst { it.id == fromFolderId }
        if (fromFi < 0) return

        // 1) 从原文件夹中移除该子项
        val fromFolder = shortcuts[fromFi]
        val fromChildren = fromFolder.parseFolderChildren().filter { it.id != draggedItem.id }
        shortcuts[fromFi] = fromFolder.copy().apply { setFolderChildren(fromChildren) }

        // 2) 插入到根目录（插在该父文件夹后面；若根目录已有相同 id 则分配新 UUID）
        val finalOutItem = if (shortcuts.any { it.id == draggedItem.id }) {
            draggedItem.copy().also { it.id = UUID.randomUUID().toString() }
        } else {
            draggedItem
        }
        shortcuts.add(fromFi + 1, finalOutItem)

        // 清理多选状态
        interactionState.clearSelection()

        version++
        onShortcutsChanged()
        interactionState.draggingKey = null
        interactionState.totalDragY = 0f
        interactionState.isDraggingOutOfFolder = false
        Toast.makeText(context, "已将「${draggedItem.title}」移出到快捷列表", Toast.LENGTH_SHORT).show()
    }

    /** 将多个选中的子快捷方式批量移出文件夹，插入到根目录列表中。 */
    fun dropGroupOutOfFolder(keys: List<String>) {
        val nodes = buildNodes()
        val keySet = keys.toSet()
        val selectedFolderIds = nodes
            .filter { it.depth == 0 && it.item.actionType == ShortcutItem.ACTION_FOLDER && it.key in keySet }
            .map { it.item.id }
            .toSet()
        val targetNodes = keys.mapNotNull { k -> nodes.firstOrNull { it.key == k } }
            .filter { node ->
                node.depth == 1 && node.parentFolderId != null &&
                    "top:${node.parentFolderId}" !in keySet &&
                    node.parentFolderId !in selectedFolderIds
            }
        if (targetNodes.isEmpty()) return

        // 统一按原文件夹分组处理移除
        val byFolder = targetNodes.groupBy { it.parentFolderId!! }
        for ((fromFolderId, childGroup) in byFolder) {
            val fromFi = shortcuts.indexOfFirst { it.id == fromFolderId }
            if (fromFi < 0) continue

            // 1) 从原文件夹中移除这批子项
            val fromFolder = shortcuts[fromFi]
            val removeIds = childGroup.map { it.item.id }.toSet()
            val fromChildren = fromFolder.parseFolderChildren().filter { it.id !in removeIds }
            shortcuts[fromFi] = fromFolder.copy().apply { setFolderChildren(fromChildren) }

            // 2) 依次插入到根目录父文件夹后面
            var insertIndex = fromFi + 1
            for (node in childGroup) {
                val item = node.item
                val finalOutItem = if (shortcuts.any { it.id == item.id }) {
                    item.copy().also { it.id = UUID.randomUUID().toString() }
                } else {
                    item
                }
                shortcuts.add(insertIndex, finalOutItem)
                insertIndex++
            }
        }

        // 清理多选状态
        interactionState.clearSelection()

        version++
        onShortcutsChanged()
        interactionState.draggingKey = null
        interactionState.totalDragY = 0f
        interactionState.isDraggingOutOfFolder = false
        Toast.makeText(context, "已将 ${targetNodes.size} 个快捷方式移出到快捷列表", Toast.LENGTH_SHORT).show()
    }

    /** 复制选中项（保持视觉顺序，逐个插到原位之后；文件夹深拷贝子项换新 id）。 */
    fun copySelected() {
        val nodes = selectedNodes()
        for (node in nodes.asReversed()) {
            val dup = duplicateShortcut(node.item)
            if (node.depth == 0) {
                val i = shortcuts.indexOfFirst { it.id == node.item.id }
                if (i >= 0) shortcuts.add(i + 1, dup)
            } else {
                val fi = shortcuts.indexOfFirst { it.id == node.parentFolderId }
                if (fi >= 0) {
                    val folder = shortcuts[fi]
                    val children = folder.parseFolderChildren().toMutableList()
                    val ci = children.indexOfFirst { it.id == node.item.id }
                    if (ci >= 0) {
                        children.add(ci + 1, dup)
                        shortcuts[fi] = folder.copy().apply { setFolderChildren(children) }
                    }
                }
            }
        }
        version++
        onShortcutsChanged()
        interactionState.clearSelection()
        Toast.makeText(context, "已复制 ${nodes.size} 个快捷方式", Toast.LENGTH_SHORT).show()
    }

    /** 删除选中项（弹窗确认后执行）。 */
    fun deleteSelected() {
        val nodes = selectedNodes()
        val topIds = nodes.filter { it.depth == 0 }.map { it.item.id }.toSet()
        shortcuts.removeAll { it.id in topIds }
        nodes.filter { it.depth == 1 }.groupBy { it.parentFolderId }.forEach { (fid, list) ->
            val fi = shortcuts.indexOfFirst { it.id == fid }
            if (fi >= 0) {
                val folder = shortcuts[fi]
                val ids = list.map { it.item.id }.toSet()
                val children = folder.parseFolderChildren().filter { it.id !in ids }
                shortcuts[fi] = folder.copy().apply { setFolderChildren(children) }
            }
        }
        version++
        onShortcutsChanged()
        interactionState.clearSelection()
        Toast.makeText(context, "已删除 ${nodes.size} 个快捷方式", Toast.LENGTH_SHORT).show()
    }

    /**
     * 移动选中项到新建文件夹（"__new__"）、根目录（"__root__"）或指定文件夹，跳过顶层文件夹以防嵌套。
     */
    fun moveSelected(targetId: String) {
        val nodes = selectedNodes()
        val nonFolderNodes = nodes.filterNot { it.depth == 0 && it.item.actionType == ShortcutItem.ACTION_FOLDER }
        val skipped = nodes.size - nonFolderNodes.size
        val movable = when (targetId) {
            "__root__" -> nonFolderNodes.filter { it.depth == 1 }
            "__new__" -> nonFolderNodes
            else -> nonFolderNodes.filterNot { it.depth == 1 && it.parentFolderId == targetId }
        }
        if (movable.isEmpty()) {
            interactionState.clearSelection()
            if (skipped > 0) Toast.makeText(context, "文件夹不支持嵌套移动", Toast.LENGTH_SHORT).show()
            return
        }
        val movedItems = movable.map { it.item }
        val firstTopIdx = movable.firstOrNull { it.depth == 0 }
            ?.let { n -> shortcuts.indexOfFirst { it.id == n.item.id } } ?: -1

        // 1) 从来源移除
        val topMoveIds = movable.filter { it.depth == 0 }.map { it.item.id }.toSet()
        shortcuts.removeAll { it.id in topMoveIds }
        movable.filter { it.depth == 1 }.groupBy { it.parentFolderId }.forEach { (fid, list) ->
            val fi = shortcuts.indexOfFirst { it.id == fid }
            if (fi >= 0) {
                val folder = shortcuts[fi]
                val ids = list.map { it.item.id }.toSet()
                val children = folder.parseFolderChildren().filter { it.id !in ids }
                shortcuts[fi] = folder.copy().apply { setFolderChildren(children) }
            }
        }

        // 2) 加入目标
        when (targetId) {
            "__new__" -> {
                val newFolder = ShortcutItem(
                    UUID.randomUUID().toString(),
                    "新聚合文件夹",
                    "点击编辑子快捷方式与样式",
                    ShortcutItem.ACTION_FOLDER,
                    "[]",
                    "",
                    "remix:folder-2-fill",
                    0xFFFFFFFF.toInt(),
                    true,
                    true,
                    0xFF2A82E4.toInt(),
                    ShortcutItem.DEFAULT_GLYPH_PAD_ALPHA,
                )
                newFolder.setFolderChildren(movedItems)
                if (firstTopIdx in 0..shortcuts.size) shortcuts.add(firstTopIdx, newFolder) else shortcuts.add(newFolder)
                Toast.makeText(context, "已移入新建聚合文件夹", Toast.LENGTH_SHORT).show()
            }
            "__root__" -> {
                for (item in movedItems) {
                    val finalItem = if (shortcuts.any { it.id == item.id }) {
                        item.copy().also { it.id = UUID.randomUUID().toString() }
                    } else {
                        item
                    }
                    shortcuts.add(finalItem)
                }
                Toast.makeText(context, "已将 ${movedItems.size} 个快捷方式移到根目录", Toast.LENGTH_SHORT).show()
            }
            else -> {
                val fi = shortcuts.indexOfFirst { it.id == targetId }
                if (fi >= 0) {
                    val folder = shortcuts[fi]
                    val children = folder.parseFolderChildren().toMutableList()
                    for (item in movedItems) {
                        val finalItem = if (children.any { it.id == item.id }) {
                            item.copy().also { it.id = UUID.randomUUID().toString() }
                        } else {
                            item
                        }
                        children.add(finalItem)
                    }
                    shortcuts[fi] = folder.copy().apply { setFolderChildren(children) }
                    Toast.makeText(context, "已移入「${folder.title}」", Toast.LENGTH_SHORT).show()
                }
            }
        }
        version++
        onShortcutsChanged()
        interactionState.clearSelection()
    }
}

@Composable
fun rememberShortcutsTreeState(
    shortcuts: SnapshotStateList<ShortcutItem>,
    onShortcutsChanged: () -> Unit,
): ShortcutsTreeState {
    val ctx = LocalContext.current
    val interactionState = rememberShortcutListInteractionState()
    return remember(shortcuts) {
        ShortcutsTreeState(shortcuts, interactionState, onShortcutsChanged, ctx)
    }
}

/** 多选操作底栏：暂时替代主界面底栏（自动适配悬浮底栏与常规底栏样式）。 */
@Composable
fun ShortcutMultiSelectBottomBar(
    floating: Boolean,
    backdrop: LayerBackdrop? = null,
    isAllSelected: Boolean,
    hasSelection: Boolean,
    onSelectAll: () -> Unit,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    if (floating) {
        val barColor = if (backdrop != null) Color.Transparent else MiuixTheme.colorScheme.surfaceContainer
        FloatingNavigationBar(
            modifier = rememberBarBlurModifier(
                backdrop = backdrop,
                shape = RoundedCornerShape(FloatingToolbarDefaults.CornerRadius),
                tintColor = MiuixTheme.colorScheme.surfaceContainer,
            ),
            color = barColor,
            showDivider = true,
        ) {
            FloatingNavigationBarItem(
                selected = false,
                onClick = onSelectAll,
                icon = MiuixIcons.SelectAll,
                label = if (isAllSelected) "取消全选" else "全选",
            )
            FloatingNavigationBarItem(
                selected = false,
                enabled = hasSelection,
                onClick = onMove,
                icon = MiuixIcons.MoveFile,
                label = "移动",
            )
            FloatingNavigationBarItem(
                selected = false,
                enabled = hasSelection,
                onClick = onCopy,
                icon = MiuixIcons.Copy,
                label = "复制",
            )
            FloatingNavigationBarItem(
                selected = false,
                enabled = hasSelection,
                onClick = onShare,
                icon = MiuixIcons.Share,
                label = "分享",
            )
            FloatingNavigationBarItem(
                selected = false,
                enabled = hasSelection,
                onClick = onDelete,
                icon = MiuixIcons.Delete,
                label = "删除",
            )
            FloatingNavigationBarItem(
                selected = false,
                onClick = onCancel,
                icon = MiuixIcons.Close,
                label = "取消",
            )
        }
    } else {
        val barColor = if (backdrop != null) Color.Transparent else MiuixTheme.colorScheme.surface
        NavigationBar(
            modifier = rememberBarBlurModifier(
                backdrop = backdrop,
                shape = RectangleShape,
                tintColor = MiuixTheme.colorScheme.surface,
            ),
            color = barColor,
            showDivider = true,
        ) {
            NavigationBarItem(
                selected = false,
                onClick = onSelectAll,
                icon = MiuixIcons.SelectAll,
                label = if (isAllSelected) "取消全选" else "全选",
            )
            NavigationBarItem(
                selected = false,
                enabled = hasSelection,
                onClick = onMove,
                icon = MiuixIcons.MoveFile,
                label = "移动",
            )
            NavigationBarItem(
                selected = false,
                enabled = hasSelection,
                onClick = onCopy,
                icon = MiuixIcons.Copy,
                label = "复制",
            )
            NavigationBarItem(
                selected = false,
                enabled = hasSelection,
                onClick = onShare,
                icon = MiuixIcons.Share,
                label = "分享",
            )
            NavigationBarItem(
                selected = false,
                enabled = hasSelection,
                onClick = onDelete,
                icon = MiuixIcons.Delete,
                label = "删除",
            )
            NavigationBarItem(
                selected = false,
                onClick = onCancel,
                icon = MiuixIcons.Close,
                label = "取消",
            )
        }
    }
}
