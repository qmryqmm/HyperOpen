package io.github.qmryqmm.hyperopen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.qmryqmm.hyperopen.config.ConfigProfile
import io.github.qmryqmm.hyperopen.ui.pages.ConfigProfileMultiSelectBottomBar
import io.github.qmryqmm.hyperopen.ui.pages.ConfigProfileSelectionState
import io.github.qmryqmm.hyperopen.ui.pages.ShortcutMultiSelectBottomBar
import io.github.qmryqmm.hyperopen.ui.pages.ShortcutsTreeState
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

// ─────────────────────────────────────────────────────────────────────
// 主框架底部导航栏 / 顶栏分段切换 / 通用二次确认弹窗（遵循 Miuix 视觉规范）
// ─────────────────────────────────────────────────────────────────────

@Composable
internal fun AppBottomBar(
    items: List<NavigationItem>,
    selectedPage: Int,
    floating: Boolean,
    onPageSelect: (Int) -> Unit,
) {
    if (floating) {
        FloatingNavigationBar(
            showDivider = true,
        ) {
            items.forEachIndexed { index, item ->
                FloatingNavigationBarItem(
                    selected = selectedPage == index,
                    onClick = { onPageSelect(index) },
                    icon = item.icon,
                    label = item.label,
                )
            }
        }
    } else {
        NavigationBar(
            showDivider = true,
        ) {
            items.forEachIndexed { index, item ->
                NavigationBarItem(
                    selected = selectedPage == index,
                    onClick = { onPageSelect(index) },
                    icon = item.icon,
                    label = item.label,
                )
            }
        }
    }
}

/**
 * 底部操作栏控制器：在快捷项目页处于多选状态时，
 * 暂时替代常规底部导航栏（自动适配悬浮胶囊底栏与贴底底栏样式）。
 */
@Composable
internal fun AppBottomBarOrMultiSelect(
    items: List<NavigationItem>,
    selectedPage: Int,
    floating: Boolean,
    shortcutsTreeState: ShortcutsTreeState,
    configProfiles: List<ConfigProfile>,
    configProfileSelectionState: ConfigProfileSelectionState,
    onPageSelect: (Int) -> Unit,
    onShortcutShare: () -> Unit,
    onConfigProfileCopy: () -> Unit,
) {
    if (selectedPage == 1 && shortcutsTreeState.multiSelect) {
        ShortcutMultiSelectBottomBar(
            floating = floating,
            isAllSelected = shortcutsTreeState.isAllSelected,
            hasSelection = shortcutsTreeState.selectedCount > 0,
            onSelectAll = { shortcutsTreeState.selectAllOrNone() },
            onMove = { shortcutsTreeState.showMoveDialog = true },
            onCopy = { shortcutsTreeState.copySelected() },
            onShare = onShortcutShare,
            onDelete = { shortcutsTreeState.showDeleteDialog = true },
            onCancel = { shortcutsTreeState.interactionState.clearSelection() },
        )
    } else if (selectedPage == 2 && configProfileSelectionState.multiSelect) {
        ConfigProfileMultiSelectBottomBar(
            floating = floating,
            profiles = configProfiles,
            selectionState = configProfileSelectionState,
            onCopy = onConfigProfileCopy,
            onDelete = { configProfileSelectionState.showDeleteRequest = true },
            onRename = { configProfileSelectionState.showRenameRequest = true },
        )
    } else {
        AppBottomBar(
            items = items,
            selectedPage = selectedPage,
            floating = floating,
            onPageSelect = onPageSelect,
        )
    }
}

/**
 * 顶栏分段切换控件（参数页 5 分页与配置管理页「本地配置 | 配置市场」共用）。
 *
 * 刻意不用 Miuix 的 TabRow：它的 `backgroundColor` 是按 Tab 逐项求值（带 selected 参数）
 * 的药丸底色，整条容器底色无法覆盖，会和折叠后的标题栏拼出一条深浅不一的白带。
 * 这里自绘：页面底色（与标题栏同色）铺底 + 白色圆角轨道 + 主色浅底选中块，
 * 与应用里「白色卡片落在浅灰页面上」的整体风格一致。
 */
@Composable
internal fun SegmentedTopTabBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.surface)
            // 左右留 12dp，与下方 Card 的 horizontal padding 对齐，避免轨道比卡片窄一圈
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (active) MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                        else Color.Transparent
                    )
                    .clickable { onSelected(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    color = if (active) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
internal fun ParamsTabBar(
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
) {
    SegmentedTopTabBar(
        labels = listOf("布局", "动效", "外观", "图标", "震动"),
        selectedIndex = selectedIndex,
        onSelected = onSelected,
    )
}

/**
 * 跟随 [HyperOpenTheme] 深浅色的通用 Miuix 二次确认弹窗，
 * 统一承载「恢复默认参数」「恢复预设快捷项目」「保存排版修改」等确认交互。
 */
@Composable
internal fun AppConfirmDialog(
    title: String,
    message: String,
    dismissText: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onDismissButtonClick: () -> Unit = onDismiss,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .padding(vertical = 16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
            ) {
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        text = dismissText,
                        onClick = onDismissButtonClick,
                    )
                    Spacer(Modifier.width(10.dp))
                    TextButton(
                        text = confirmText,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = onConfirm,
                    )
                }
            }
        }
    }
}
