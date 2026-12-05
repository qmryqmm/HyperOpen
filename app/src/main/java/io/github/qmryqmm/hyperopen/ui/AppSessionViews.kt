package io.github.qmryqmm.hyperopen.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.factory.HyperOSBlurHelper
import io.github.qmryqmm.hyperopen.market.MarketSandboxFloatingBar
import io.github.qmryqmm.hyperopen.market.MarketSandboxKind
import io.github.qmryqmm.hyperopen.market.MarketSandboxPreview
import io.github.qmryqmm.hyperopen.model.ShortcutItem
import io.github.qmryqmm.hyperopen.ui.edit.ShortcutEditPage
import io.github.qmryqmm.hyperopen.util.LiveWallpaperLoader

/**
 * 整体预览与市场纯内存沙箱预览共用容器（从 HyperOpenApp 拆出避免 Scaffold 方法体超 64KB）。
 * 当 [sandboxPreview] 非空时，使用其纯内存 HyperOpenConfig 并开启 [HyperOpenPreviewView.setSandboxMode](true)，
 * 同时在底部叠加精简 Miuix 悬浮栏，绝不向本地配置写盘或发广播。
 */
@Composable
internal fun PreviewSessionContent(
    sandboxPreview: MarketSandboxPreview?,
    localConfigProvider: () -> HyperOpenConfig,
    shortcuts: SnapshotStateList<ShortcutItem>,
    onBackClick: () -> Unit,
    onPreviewViewRef: (HyperOpenPreviewView?) -> Unit,
    onLocalOrderSaved: () -> Unit,
    onLocalHeaderTopMarginChanged: (Float) -> Unit,
    onSandboxSaveToLibrary: () -> Unit,
    onSandboxApplyDirectly: () -> Unit,
    onSandboxImportShortcutPack: () -> Unit,
) {
    val ctx = LocalContext.current
    val isSandbox = sandboxPreview != null
    val activeConfig = sandboxPreview?.config ?: localConfigProvider()
    var previewPanelVisible by remember(
        sandboxPreview?.id,
        sandboxPreview?.previewingWithLinkedPack,
    ) { mutableStateOf(false) }
    val liveWallpaperBitmap by LiveWallpaperLoader.rememberLiveWallpaper(ctx)

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { viewCtx ->
                WallpaperSurfaceView(viewCtx) {
                    liveWallpaperBitmap?.asAndroidBitmap()
                }
            },
            update = { it.redraw() },
            modifier = Modifier.fillMaxSize(),
        )

        AndroidView(
            factory = { viewCtx -> View(viewCtx) },
            update = { view ->
                val ratio = activeConfig.fullscreenBlurMaskAlpha.coerceIn(0f, 1f)
                val blurPx = if (previewPanelVisible && ratio > 0f) {
                    activeConfig.approximateFullscreenBlurRadiusPx().toInt()
                } else {
                    0
                }
                val prev = view.tag as? Int ?: -1
                if (prev != blurPx) {
                    view.tag = blurPx
                    view.post {
                        if (blurPx > 0) {
                            view.background =
                                HyperOSBlurHelper.createSystemBackdropBlurDrawable(view, 0f, blurPx, 0)
                        } else {
                            view.background = null
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (previewPanelVisible && activeConfig.fullscreenDimAlpha > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = activeConfig.fullscreenDimAlpha.coerceIn(0f, 1f)))
            )
        }

        key(
            sandboxPreview != null,
            sandboxPreview?.id ?: "local",
            sandboxPreview?.previewingWithLinkedPack ?: false,
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewCtx ->
                    HyperOpenPreviewView(
                        context = viewCtx,
                        config = activeConfig,
                        onBackClick = onBackClick,
                        onOrderChanged = { newOrder ->
                            if (!isSandbox) {
                                val reordered = ArrayList<ShortcutItem>()
                                reordered.addAll(newOrder)
                                for (orig in shortcuts) {
                                    if (reordered.none { it.id == orig.id }) {
                                        reordered.add(orig)
                                    }
                                }
                                shortcuts.clear()
                                shortcuts.addAll(reordered)
                                onLocalOrderSaved()
                                Toast.makeText(viewCtx, "已更新并保存快捷方式排版", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onPanelVisibleChanged = { previewPanelVisible = it },
                        onHeaderTopMarginChanged = { nextMargin ->
                            if (!isSandbox) {
                                onLocalHeaderTopMarginChanged(nextMargin)
                            }
                        },
                    ).apply {
                        setSandboxMode(isSandbox)
                        onPreviewViewRef(this)
                    }
                },
                update = { pv ->
                    pv.setSandboxMode(isSandbox)
                    pv.updateConfig(activeConfig)
                },
            )
        }

        if (sandboxPreview != null) {
            val isShortcutPack = sandboxPreview.kind == MarketSandboxKind.SHORTCUT_PACK
            val isSingleShortcutSandbox = isShortcutPack &&
                sandboxPreview.shortcutPackSummary?.isSingleShortcut == true
            MarketSandboxFloatingBar(
                preview = sandboxPreview,
                onExit = onBackClick,
                onSaveToLibrary = if (!isShortcutPack) {
                    onSandboxSaveToLibrary
                } else {
                    null
                },
                onApplyDirectly = if (isShortcutPack) {
                    onSandboxImportShortcutPack
                } else {
                    onSandboxApplyDirectly
                },
                exitLabel = if (isShortcutPack) "退出预览" else "退出",
                primaryLabel = when {
                    isSingleShortcutSandbox -> "添加到本地"
                    isShortcutPack -> "导入整个列表"
                    else -> "直接应用"
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/**
 * 「快捷方式参数设置」编辑会话（从 HyperOpenApp 主体抽出，避免 Scaffold content 方法体超 64KB）。
 * 承载两类会话：
 *  1) 顶层快捷方式 / 聚合文件夹的编辑（childFolder = null）；
 *  2) 聚合文件夹内子快捷方式的编辑（childFolder = 文件夹草稿，currentEdit = 子项）。
 * 会话约定：子项保存时写回文件夹草稿并同步列表（文件夹已在列表时持久化）；
 * 丢弃时子项回滚为最近保存态；exitAfter 后按 returnToEditor 返回文件夹编辑器或快捷项目列表。
 */
@Composable
internal fun ShortcutEditSession(
    contentPadding: PaddingValues,
    shortcuts: SnapshotStateList<ShortcutItem>,
    currentEdit: ShortcutItem,
    isNew: Boolean,
    backTrigger: Int,
    childFolder: ShortcutItem?,
    returnToEditor: Boolean,
    childFolderIsNew: Boolean,
    persist: () -> Unit,
    setEditingItem: (ShortcutItem?) -> Unit,
    setEditingChildFolder: (ShortcutItem?) -> Unit,
    setEditingChildFolderIsNew: (Boolean) -> Unit,
    setReturnToEditor: (Boolean) -> Unit,
    setNew: (Boolean) -> Unit,
    resetBackTrigger: () -> Unit,
    exitToList: () -> Unit,
) {
    val ctx = LocalContext.current
    // key：文件夹编辑 ↔ 子项编辑切换时重建编辑页状态
    //（ShortcutEditPage 内部状态未按 initialItem 加 key，必须在此处兜底）
    key(currentEdit.id, childFolder?.id ?: "") {
        ShortcutEditPage(
            contentPadding = contentPadding,
            initialItem = currentEdit,
            isNew = isNew,
            backTrigger = backTrigger,
            existingShortcuts = shortcuts,
            allowFolderAction = childFolder == null,
            onEditChild = { folderDraft, child ->
                // 从文件夹编辑器进入子项编辑：保留文件夹草稿，切到子项，退出子项时回到文件夹编辑器
                setEditingChildFolderIsNew(isNew)
                setReturnToEditor(true)
                resetBackTrigger()
                setNew(false)
                setEditingChildFolder(folderDraft)
                setEditingItem(child.copy())
            },
            onSave = { updated, exitAfter ->
                if (childFolder != null) {
                    // ── 子快捷方式会话：把 updated 写回文件夹草稿 ──
                    val children = childFolder.parseFolderChildren().toMutableList()
                    val ci = children.indexOfFirst { it.id == updated.id }
                    if (ci >= 0) children[ci] = updated.copy() else children.add(updated.copy())
                    val newFolder = childFolder.copy().apply { setFolderChildren(children) }
                    // 同步草稿（后续丢弃时以最近保存态回滚）
                    setEditingChildFolder(newFolder)
                    setEditingItem(updated.copy())
                    if (!childFolderIsNew) {
                        // 文件夹已在列表中：写回并持久化（「进入子级 = 隐式提交父级草稿」）
                        val fi = shortcuts.indexOfFirst { it.id == newFolder.id }
                        if (fi >= 0) shortcuts[fi] = newFolder.copy()
                        persist()
                    }
                    if (exitAfter) {
                        Toast.makeText(ctx, "已保存子快捷方式: ${updated.title}", Toast.LENGTH_SHORT).show()
                        if (returnToEditor) {
                            // 返回文件夹编辑器
                            setReturnToEditor(false)
                            setNew(childFolderIsNew)
                            setEditingItem(newFolder)
                            setEditingChildFolder(null)
                        } else {
                            exitToList()
                        }
                    } else {
                        // 「保存修改」：留在子项编辑界面
                        Toast.makeText(ctx, "已保存参数设置", Toast.LENGTH_SHORT).show()
                    }
                } else if (isNew) {
                    shortcuts.add(updated)
                    Toast.makeText(ctx, "已添加快捷方式: ${updated.title}", Toast.LENGTH_SHORT).show()
                    persist()
                    if (exitAfter) exitToList()
                } else {
                    val idx = shortcuts.indexOfFirst { it.id == updated.id }
                    if (idx >= 0) {
                        shortcuts[idx] = updated.copy()
                        Toast.makeText(ctx, "已保存参数设置", Toast.LENGTH_SHORT).show()
                    }
                    persist()
                    if (exitAfter) exitToList()
                    // exitAfter = false（「保存修改」）：留在编辑界面，editingItem 保持不变
                }
            },
            onDelete = { toDelete ->
                if (childFolder != null) {
                    // ── 删除文件夹内子项 ──
                    val children = childFolder.parseFolderChildren().toMutableList()
                    children.removeAll { it.id == toDelete.id }
                    val newFolder = childFolder.copy().apply { setFolderChildren(children) }
                    if (!childFolderIsNew) {
                        val fi = shortcuts.indexOfFirst { it.id == newFolder.id }
                        if (fi >= 0) shortcuts[fi] = newFolder.copy()
                        persist()
                    }
                    Toast.makeText(ctx, "已删除子快捷方式", Toast.LENGTH_SHORT).show()
                    if (returnToEditor) {
                        setReturnToEditor(false)
                        setNew(childFolderIsNew)
                        setEditingItem(newFolder)
                        setEditingChildFolder(null)
                    } else {
                        exitToList()
                    }
                } else {
                    shortcuts.removeAll { it.id == toDelete.id }
                    persist()
                    Toast.makeText(ctx, "已删除快捷方式", Toast.LENGTH_SHORT).show()
                    exitToList()
                }
            },
            onExitWithoutSave = {
                if (childFolder != null) {
                    // ── 丢弃子项改动：子项回滚为最近保存态（currentEdit）──
                    val children = childFolder.parseFolderChildren().toMutableList()
                    val ci = children.indexOfFirst { it.id == currentEdit.id }
                    if (ci >= 0) children[ci] = currentEdit.copy()
                    val newFolder = childFolder.copy().apply { setFolderChildren(children) }
                    if (returnToEditor) {
                        if (!childFolderIsNew) {
                            val fi = shortcuts.indexOfFirst { it.id == newFolder.id }
                            if (fi >= 0) shortcuts[fi] = newFolder.copy()
                            persist()
                        }
                        setReturnToEditor(false)
                        setNew(childFolderIsNew)
                        setEditingItem(newFolder)
                        setEditingChildFolder(null)
                    } else {
                        exitToList()
                    }
                } else {
                    exitToList()
                }
            },
        )
    }
}

/**
 * 壁纸 SurfaceView：Surface 位于窗口后方（setZOrderOnTop(false) 默认行为），
 * BackgroundBlurDrawable 模糊的「窗口后方内容」正是它——与真实锁屏壁纸被硬件模糊的机制同构。
 */
internal class WallpaperSurfaceView(
    context: Context,
    private val bitmapProvider: () -> Bitmap?,
) : SurfaceView(context), SurfaceHolder.Callback {

    private var lastDrawn: Bitmap? = null

    init {
        holder.addCallback(this)
    }

    /** 仅在位图引用变化时重绘，避免每次重组都触发 lockCanvas。 */
    fun redraw() {
        val bmp = bitmapProvider()
        if (bmp !== lastDrawn) {
            lastDrawn = bmp
            drawWallpaper(holder)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        drawWallpaper(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        drawWallpaper(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {}

    private fun drawWallpaper(holder: SurfaceHolder) {
        val bmp = bitmapProvider()
        val canvas = holder.lockCanvas() ?: return
        try {
            canvas.drawColor(AndroidColor.BLACK)
            if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                val scale = maxOf(
                    canvas.width.toFloat() / bmp.width,
                    canvas.height.toFloat() / bmp.height
                )
                val dx = (canvas.width - bmp.width * scale) / 2f
                val dy = (canvas.height - bmp.height * scale) / 2f
                val matrix = Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(dx, dy)
                }
                canvas.drawBitmap(bmp, matrix, null)
            }
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }
}
