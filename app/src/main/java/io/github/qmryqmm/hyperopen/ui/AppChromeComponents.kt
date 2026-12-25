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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.qmryqmm.hyperopen.config.ConfigProfile
import io.github.qmryqmm.hyperopen.ui.components.MiuixDialogHost
import io.github.qmryqmm.hyperopen.ui.components.rememberBarBlurModifier
import io.github.qmryqmm.hyperopen.ui.pages.ConfigProfileMultiSelectBottomBar
import io.github.qmryqmm.hyperopen.ui.pages.ConfigProfileSelectionState
import io.github.qmryqmm.hyperopen.ui.pages.ShortcutMultiSelectBottomBar
import io.github.qmryqmm.hyperopen.ui.pages.ShortcutsTreeState
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 主框架公共导航与弹窗组件：底部导航栏、顶栏分段切换与通用二次确认弹窗。 */

/** 底部 Dock 栏「指纹图标」自定义矢量图标（24dp 视口、1.6dp 描边对齐 Miuix 风格）。 */
internal val FingerprintDockIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "FingerprintDockIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.6f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(6.3f, 8.6f)
            curveTo(7.4f, 5.7f, 9.5f, 4.0f, 12.0f, 4.0f)
            curveTo(15.6f, 4.0f, 18.6f, 7.0f, 18.6f, 10.8f)
            lineTo(18.6f, 12.6f)
            moveTo(5.4f, 12.4f)
            curveTo(5.4f, 15.8f, 6.2f, 18.2f, 7.6f, 20.0f)
            moveTo(8.5f, 11.4f)
            curveTo(8.5f, 9.2f, 10.0f, 7.4f, 12.0f, 7.4f)
            curveTo(14.0f, 7.4f, 15.5f, 9.2f, 15.5f, 11.4f)
            curveTo(15.5f, 14.8f, 14.9f, 17.6f, 13.7f, 20.2f)
            moveTo(8.8f, 14.2f)
            curveTo(8.8f, 16.4f, 9.4f, 18.4f, 10.4f, 20.1f)
            moveTo(12.0f, 11.1f)
            curveTo(12.0f, 13.8f, 11.7f, 16.4f, 11.2f, 18.6f)
            moveTo(18.2f, 15.8f)
            curveTo(17.9f, 17.2f, 17.4f, 18.6f, 16.7f, 19.8f)
        }
    }.build()
}

/** 主界面底部导航栏（支持悬浮胶囊与贴底两种样式）。 */
@Composable
internal fun AppBottomBar(
    items: List<NavigationItem>,
    selectedPage: Int,
    floating: Boolean,
    backdrop: LayerBackdrop? = null,
    onPageSelect: (Int) -> Unit,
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

/** 底部导航栏调度器：快捷项目或配置管理处于多选态时切换为对应操作栏。 */
@Composable
internal fun AppBottomBarOrMultiSelect(
    items: List<NavigationItem>,
    selectedPage: Int,
    floating: Boolean,
    backdrop: LayerBackdrop? = null,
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
            backdrop = backdrop,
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
            backdrop = backdrop,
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
            backdrop = backdrop,
            onPageSelect = onPageSelect,
        )
    }
}

/**
 * 顶栏分段切换控件，供参数页与配置/快捷管理页共用。
 * 采用 Miuix 原生 [TabRowWithContour]，外层以页面底色铺底保持与折叠标题栏衔接一致。
 */
@Composable
internal fun SegmentedTopTabBar(
    labels: List<String>,
    selectedIndex: Int,
    transparentBackground: Boolean = false,
    onSelected: (Int) -> Unit,
) {
    TabRowWithContour(
        tabs = labels,
        selectedTabIndex = selectedIndex,
        onTabSelected = onSelected,
        modifier = Modifier
            .fillMaxWidth()
            .background(if (transparentBackground) Color.Transparent else MiuixTheme.colorScheme.surface)
            // 左右留 12dp 与下方卡片水平内边距对齐
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
        colors = TabRowDefaults.tabRowColors(
            backgroundColor = MiuixTheme.colorScheme.surfaceContainer,
            contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            selectedBackgroundColor = MiuixTheme.colorScheme.surface,
            selectedContentColor = MiuixTheme.colorScheme.onSurface,
        ),
    )
}

/** 参数配置页 5 分页切换栏。 */
@Composable
internal fun ParamsTabBar(
    selectedIndex: Int,
    transparentBackground: Boolean = false,
    onSelected: (Int) -> Unit,
) {
    SegmentedTopTabBar(
        labels = listOf("布局", "动效", "外观", "图标", "震动"),
        selectedIndex = selectedIndex,
        transparentBackground = transparentBackground,
        onSelected = onSelected,
    )
}

/**
 * 跟随 [HyperOpenTheme] 深浅色的通用 Miuix 二次确认弹窗，
 * 统一承载「恢复默认参数」「恢复预设快捷项目」「保存排版修改」等确认交互。
 */
@Composable
internal fun AppConfirmDialog(
    show: Boolean = true,
    title: String,
    message: String,
    dismissText: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onDismissButtonClick: () -> Unit = onDismiss,
) {
    MiuixDialogHost(
        show = show,
        title = title,
        summary = message,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(
                text = dismissText,
                onClick = onDismissButtonClick,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = confirmText,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
