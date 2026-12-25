package io.github.qmryqmm.hyperopen.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.qmryqmm.hyperopen.config.ConfigBackup
import io.github.qmryqmm.hyperopen.config.ConfigProfile
import io.github.qmryqmm.hyperopen.config.ConfigProfileStore
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.factory.HyperOSMaterialFactory
import io.github.qmryqmm.hyperopen.market.ConfigMarketImportDialog
import io.github.qmryqmm.hyperopen.market.ConfigMarketImportMode
import io.github.qmryqmm.hyperopen.market.ConfigMarketImportRequest
import io.github.qmryqmm.hyperopen.market.ConfigMarketPage
import io.github.qmryqmm.hyperopen.market.ConfigMarketUploadDialog
import io.github.qmryqmm.hyperopen.market.FodApplyTarget
import io.github.qmryqmm.hyperopen.market.FodIconMarketPage
import io.github.qmryqmm.hyperopen.market.FodIconMarketUploadDialog
import io.github.qmryqmm.hyperopen.market.MarketApiClient
import io.github.qmryqmm.hyperopen.market.MarketConfigSummary
import io.github.qmryqmm.hyperopen.market.MarketFodIconSummary
import io.github.qmryqmm.hyperopen.market.MarketSandboxKind
import io.github.qmryqmm.hyperopen.market.MarketSandboxPreview
import io.github.qmryqmm.hyperopen.market.MarketShortcutPackDetail
import io.github.qmryqmm.hyperopen.market.MarketShortcutPackSummary
import io.github.qmryqmm.hyperopen.market.ShortcutMarketPage
import io.github.qmryqmm.hyperopen.market.ShortcutMarketUploadDialog
import io.github.qmryqmm.hyperopen.market.ShortcutPackImportAllDialog
import io.github.qmryqmm.hyperopen.market.cloneShortcutForImport
import io.github.qmryqmm.hyperopen.market.deduplicateShortcutsForUpload
import io.github.qmryqmm.hyperopen.market.hasDuplicateTargetInLocal
import io.github.qmryqmm.hyperopen.market.rememberConfigMarketState
import io.github.qmryqmm.hyperopen.market.rememberFodIconMarketState
import io.github.qmryqmm.hyperopen.market.rememberShortcutMarketState
import io.github.qmryqmm.hyperopen.model.ShortcutItem
import io.github.qmryqmm.hyperopen.util.FodIconStore
import io.github.qmryqmm.hyperopen.ui.components.BackNavigationIcon
import io.github.qmryqmm.hyperopen.ui.components.rememberAnimatedOverlayTarget
import io.github.qmryqmm.hyperopen.ui.components.rememberBarBlurModifier
import io.github.qmryqmm.hyperopen.ui.edit.PresetActionPickerDialog
import io.github.qmryqmm.hyperopen.ui.edit.SystemShortcutPickerDialog
import io.github.qmryqmm.hyperopen.ui.pages.BlurMaterialSettingsPage
import io.github.qmryqmm.hyperopen.ui.pages.ConfigProfilesPage
import io.github.qmryqmm.hyperopen.ui.pages.FodIconSettingsPage
import io.github.qmryqmm.hyperopen.ui.pages.ParamsPage
import io.github.qmryqmm.hyperopen.ui.pages.PermissionCheckPage
import io.github.qmryqmm.hyperopen.ui.pages.SettingsPage
import io.github.qmryqmm.hyperopen.ui.pages.ShortcutLaunchLogPage
import io.github.qmryqmm.hyperopen.ui.pages.ShortcutsManagementPage
import io.github.qmryqmm.hyperopen.ui.pages.SoftGlassSettingsPage
import io.github.qmryqmm.hyperopen.ui.pages.ThemeSettingsPage
import io.github.qmryqmm.hyperopen.ui.pages.rememberConfigProfileSelectionState
import io.github.qmryqmm.hyperopen.ui.pages.rememberShortcutsTreeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Copy
import top.yukonga.miuix.kmp.icon.extended.ListView
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.icon.extended.ScreenMirroring
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.UUID

/** 持久化防抖与待写快捷项目标记跟踪器。 */
private class PersistTracker {
    var debounceJob: kotlinx.coroutines.Job? = null
    var hasPending: Boolean = false
    var pendingWriteShortcuts: Boolean = false
}

/**
 * HyperOpen 设置界面顶层组合容器。
 * 负责主界面状态调度、底栏导航、子页面路由、配置档案与市场交互及全局弹窗。
 */
@Composable
fun HyperOpenApp(
    activity: MainActivity? = null,
    initialConfig: HyperOpenConfig,
) {
    val ctx = LocalContext.current

    // 配置镜像状态容器
    val softGlassSupported = remember {
        HyperOSMaterialFactory.isSoftGlassSupported()
    }
    val state = rememberHyperOpenConfigState(initialConfig, softGlassSupported)
    val shortcuts = state.shortcuts
    var safetyTick by remember { mutableStateOf(0) }
    var page by remember { mutableStateOf(0) }
    var showResetDefaultsDialog by remember { mutableStateOf(false) }
    var showResetShortcutsDialog by remember { mutableStateOf(false) }
    val configProfiles = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateListOf<ConfigProfile>()
    }
    val configProfileSelectionState = rememberConfigProfileSelectionState()
    var activeConfigProfileId by remember { mutableStateOf("") }
    var configRevision by remember { mutableIntStateOf(0) }
    var activeSyncStatus by remember { mutableStateOf(ConfigProfileStore.ProfileSyncStatus.CLEAN) }
    var pendingImportPreview by remember { mutableStateOf<ConfigProfileStore.ImportPreview?>(null) }
    var pendingExportTargetIdsCsv by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportIncludeShortcuts by rememberSaveable { mutableStateOf(true) }
    var pendingExportCurrentLive by rememberSaveable { mutableStateOf(false) }

    // 配置导入/导出：SAF 选文件后在 IO 线程读写解析
    val configScope = rememberCoroutineScope()
    val persistTracker = remember { PersistTracker() }

    fun persist(writeShortcuts: Boolean = true) {
        persistTracker.debounceJob?.cancel()
        persistTracker.debounceJob = null
        val needShortcuts = writeShortcuts || persistTracker.pendingWriteShortcuts
        persistTracker.hasPending = false
        persistTracker.pendingWriteShortcuts = false

        val c = HyperOpenConfig.loadFromApp(ctx, needShortcuts)
        state.writeParamsTo(c)
        state.writeAppUiPrefsTo(c)
        if (needShortcuts) {
            c.shortcuts = ArrayList(shortcuts)
        }
        c.save(ctx, needShortcuts)
        configRevision++
    }

    /** 离散开关/模式点击：取消待执行防抖并以 writeShortcuts=false 立即落盘（跳过快捷项 JSON 重序列化） */
    fun persistParamsImmediate() {
        persist(writeShortcuts = false)
    }

    /** 高频滑块拖动：180ms 防抖合并落盘，且跳过未变 shortcuts_json 重序列化 */
    fun persistParamsDebounced() {
        persistTracker.hasPending = true
        persistTracker.debounceJob?.cancel()
        persistTracker.debounceJob = configScope.launch {
            kotlinx.coroutines.delay(180L)
            if (persistTracker.hasPending) {
                persist(writeShortcuts = false)
            }
        }
    }

    /** 立即冲刷尚未触发的防抖持久化任务（页面切换、生命周期暂停、配置档案读写前调用） */
    fun flushPendingPersist() {
        if (persistTracker.hasPending) {
            persist(writeShortcuts = persistTracker.pendingWriteShortcuts)
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE ||
                event == androidx.lifecycle.Lifecycle.Event.ON_STOP
            ) {
                flushPendingPersist()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            flushPendingPersist()
        }
    }

    val exportProfilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            flushPendingPersist()
            val targetIds = pendingExportTargetIdsCsv
                ?.split("|")
                ?.filter { it.isNotEmpty() }
                ?.toSet()
            val includeShortcuts = pendingExportIncludeShortcuts
            val exportCurrentLive = pendingExportCurrentLive
            val wasFromSelection = targetIds != null &&
                configProfileSelectionState.multiSelect &&
                targetIds == configProfileSelectionState.selectedIds.toSet()
            val snapshotProfiles = when {
                exportCurrentLive -> emptyList()
                targetIds == null -> configProfiles.toList()
                else -> configProfiles.filter { it.id in targetIds }
            }
            if (!exportCurrentLive && snapshotProfiles.isEmpty()) {
                Toast.makeText(ctx, "导出失败：没有可导出的配置", Toast.LENGTH_LONG).show()
                return@rememberLauncherForActivityResult
            }
            configScope.launch(Dispatchers.IO) {
                val result = runCatching {
                    val json = if (exportCurrentLive) {
                        ConfigBackup.buildExportJson(ctx, includeShortcuts, true)
                    } else {
                        ConfigProfileStore.buildExportJson(snapshotProfiles, includeShortcuts)
                    }
                    ConfigBackup.writeTo(ctx, uri, json)
                    if (exportCurrentLive) {
                        "已导出当前生效配置" + if (includeShortcuts) "（包含快捷项目）" else "（仅配置参数）"
                    } else {
                        "已导出 ${snapshotProfiles.size} 份配置" + if (includeShortcuts) "（包含快捷项目）" else "（仅配置参数）"
                    }
                }
                withContext(Dispatchers.Main) {
                    if (result.isSuccess && wasFromSelection) {
                        configProfileSelectionState.clear()
                    }
                    val msg = result.getOrElse { "导出失败：${it.message ?: it.javaClass.simpleName}" }
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val importProfilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            flushPendingPersist()
            configScope.launch(Dispatchers.IO) {
                val preview = runCatching {
                    val text = ConfigBackup.readFrom(ctx, uri)
                    val suggestedName = ConfigBackup.queryDisplayName(ctx, uri)
                    ConfigProfileStore.previewImport(ctx, text, suggestedName)
                }.getOrElse {
                    ConfigProfileStore.ImportPreview.fail("读取失败：${it.message ?: it.javaClass.simpleName}")
                }
                withContext(Dispatchers.Main) {
                    if (preview.ok) {
                        pendingImportPreview = preview
                    } else {
                        Toast.makeText(ctx, preview.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val state = withContext(Dispatchers.IO) {
            ConfigProfileStore.loadState(ctx)
        }
        configProfiles.clear()
        configProfiles.addAll(state.profiles)
        activeConfigProfileId = state.activeId
        configRevision++
    }

    LaunchedEffect(activeConfigProfileId, configRevision) {
        val activeProfile = configProfiles.firstOrNull { it.id == activeConfigProfileId }
        if (activeProfile == null) {
            activeSyncStatus = ConfigProfileStore.ProfileSyncStatus.CLEAN
        } else {
            val status = withContext(Dispatchers.IO) {
                ConfigProfileStore.inspectSyncStatus(ctx, activeProfile)
            }
            activeSyncStatus = status
        }
    }

    // 各页面及参数分页独立记忆滚动位置，跨导航切换不重置
    val paramsListStates = listOf(
        rememberLazyListState(),
        rememberLazyListState(),
        rememberLazyListState(),
        rememberLazyListState(),
        rememberLazyListState(),
    )
    var paramsTab by remember { mutableIntStateOf(0) }
    var shortcutsTab by remember { mutableIntStateOf(0) }
    var profilesTab by remember { mutableIntStateOf(0) }
    var fodIconsTab by remember { mutableIntStateOf(0) }
    val shortcutsListState = rememberLazyListState()
    val shortcutMarketListState = rememberLazyListState()
    val shortcutMarketState = rememberShortcutMarketState()
    val configProfilesListState = rememberLazyListState()
    val configMarketListState = rememberLazyListState()
    val configMarketState = rememberConfigMarketState()
    val fodIconListState = rememberLazyListState()
    val fodIconMarketListState = rememberLazyListState()
    val fodIconMarketState = rememberFodIconMarketState()
    val settingsListState = rememberLazyListState()
    val themeListState = rememberLazyListState()
    val softGlassListState = rememberLazyListState()
    val blurMaterialListState = rememberLazyListState()
    val permissionListState = rememberLazyListState()
    val launchLogListState = rememberLazyListState()

    // 导航路由：0=主界面, 1=主题设置页, 2=快捷方式编辑页, 3=整体预览页, 4=权限检测页, 5=柔光玻璃设置页, 6=全局模糊材质, 7=快捷方式启动日志
    var subPage by remember { mutableStateOf(0) }
    LaunchedEffect(subPage, page) {
        if (subPage == 0 && page == 4) {
            safetyTick++
        }
    }
    var editingItem by remember { mutableStateOf<ShortcutItem?>(null) }
    var isNewShortcut by remember { mutableStateOf(false) }
    var requestEditBackTrigger by remember { mutableIntStateOf(0) }
    var requestEditSaveTrigger by remember { mutableIntStateOf(0) }
    var requestEditTestTrigger by remember { mutableIntStateOf(0) }
    var showNewShortcutPresetDialog by remember { mutableStateOf(false) }
    var showSystemShortcutPicker by remember { mutableStateOf(false) }
    // 聚合文件夹子项编辑会话状态（editingChildFolder 非空时表示正在编辑其子项）
    var editingChildFolder by remember { mutableStateOf<ShortcutItem?>(null) }
    /** 子项编辑结束后是否返回文件夹编辑器（false = 返回快捷项目列表） */
    var editingChildReturnToEditor by remember { mutableStateOf(false) }
    /** 该文件夹是否尚未加入快捷项目列表（新建流程，保存仍为「确认添加」） */
    var editingChildFolderIsNew by remember { mutableStateOf(false) }

    // 布局容量联动：按当前几何参数计算图标数量上限（弧形扇面无几何上限恒为 15）
    val density = ctx.resources.displayMetrics.density
    val iconCapacity = state.computeLayoutCapacity(density)
    val enabledShortcutsCount = shortcuts.count { it.enabled }

    // 排版预览视图引用与返回保存确认弹窗状态
    var previewViewRef by remember { mutableStateOf<HyperOpenPreviewView?>(null) }
    var showLayoutSaveDialog by remember { mutableStateOf(false) }
    // 配置/快捷市场：纯内存沙箱预览会话 & 上传/应用弹窗状态
    var marketSandboxPreview by remember { mutableStateOf<MarketSandboxPreview?>(null) }
    var showMarketUploadDialog by remember { mutableStateOf(false) }
    var marketUploadInitialProfileId by remember { mutableStateOf<String?>(null) }
    var marketRefreshTrigger by remember { mutableIntStateOf(0) }
    var pendingSandboxImportRequest by remember { mutableStateOf<ConfigMarketImportRequest?>(null) }
    var showShortcutMarketUploadDialog by remember { mutableStateOf(false) }
    var shortcutUploadSourceItems by remember { mutableStateOf<List<ShortcutItem>>(emptyList()) }
    var shortcutUploadFromMultiSelect by remember { mutableStateOf(false) }
    var shortcutMarketRefreshTrigger by remember { mutableIntStateOf(0) }
    var fodIconMarketRefreshTrigger by remember { mutableIntStateOf(0) }
    var fodLibraryRevision by remember { mutableIntStateOf(0) }
    var showFodIconUploadDialog by remember { mutableStateOf(false) }
    var fodIconUploadInitialSlotIsAod by remember { mutableStateOf<Boolean?>(null) }
    var fodIconUploadInitialAssetId by remember { mutableStateOf<String?>(null) }
    var fodIconUploadInitialAssetName by remember { mutableStateOf("") }
    var pendingSandboxShortcutImport by remember {
        mutableStateOf<Pair<MarketShortcutPackSummary, List<ShortcutItem>>?>(null)
    }

    /** 排版/沙箱预览页的统一返回出口：沙箱态只置空预览会话（绝不落盘）；本地排版态有修改时弹保存确认 */
    fun requestPreviewExit() {
        if (marketSandboxPreview != null) {
            pendingSandboxImportRequest = null
            pendingSandboxShortcutImport = null
            marketSandboxPreview = null
            subPage = 0
            return
        }
        val pv = previewViewRef
        // 排版模式本身即表示处于编辑流程，退出时统一触发保存确认
        if (pv != null && (pv.isEditMode || pv.hasUnsavedLayoutChanges())) {
            showLayoutSaveDialog = true
        } else {
            pv?.discardLayoutChanges()
            subPage = 0
        }
    }

    // 预览页进入全屏沉浸模式，与真实锁屏物理坐标 1:1 对齐
    DisposableEffect(activity, subPage) {
        val isPreview = (subPage == 3)
        val window = activity?.window
        val savedWindowBg = if (isPreview) window?.decorView?.background else null
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (isPreview) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
                // 启用窗口后方模糊并设为透明，让下层壁纸 SurfaceView 可见
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setBackgroundDrawableResource(android.R.color.transparent)
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = activity?.window
            if (w != null) {
                WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())
                w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                if (isPreview && savedWindowBg != null) {
                    w.setBackgroundDrawable(savedWindowBg)
                }
            }
            if (isPreview) {
                previewViewRef = null
                pendingSandboxImportRequest = null
                pendingSandboxShortcutImport = null
                marketSandboxPreview = null
            }
        }
    }

    // 切换页面或子页前冲刷待执行的防抖持久化，避免丢失最后一次调整
    DisposableEffect(page, subPage) {
        onDispose {
            flushPendingPersist()
        }
    }

    val shortcutsTreeState = rememberShortcutsTreeState(shortcuts = shortcuts, onShortcutsChanged = { persist() })

    // 启动时校准一次图标数量上限，避免旧配置超出当前几何容量
    LaunchedEffect(Unit) {
        val cap = state.computeLayoutCapacity(density)
        if (state.maxIconCount > cap) {
            state.maxIconCount = cap.toFloat()
            persistParamsImmediate()
        }
    }

    fun applyConfigToState(
        config: HyperOpenConfig,
        applyShortcuts: Boolean,
        applyAppUiPrefs: Boolean,
        applyParams: Boolean = true,
    ) {
        state.applyFrom(
            config = config,
            applyShortcuts = applyShortcuts,
            applyAppUiPrefs = applyAppUiPrefs,
            applyParams = applyParams,
            onShortcutsReplaced = { shortcutsTreeState.interactionState.clearSelection() },
        )
    }

    // 本地配置档案操作
    fun createConfigProfile(name: String) {
        flushPendingPersist()
        persist()
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                val profile = ConfigProfileStore.createFromCurrent(ctx, name)
                val storeState = ConfigProfileStore.add(ctx, profile, true)
                Pair(profile, storeState)
            }
            withContext(Dispatchers.Main) {
                outcome.onSuccess { (profile, storeState) ->
                    configProfiles.clear()
                    configProfiles.addAll(storeState.profiles)
                    activeConfigProfileId = storeState.activeId
                    activeSyncStatus = ConfigProfileStore.ProfileSyncStatus.CLEAN
                    configRevision++
                    Toast.makeText(ctx, "已从当前配置创建「${profile.name}」", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "创建失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    fun applyConfigProfile(
        profile: ConfigProfile,
        applyParams: Boolean,
        applyShortcuts: Boolean,
        backupCurrentFirst: Boolean,
    ) {
        val activeSnapshotName = configProfiles.firstOrNull { it.id == activeConfigProfileId }?.name
        flushPendingPersist()
        if (backupCurrentFirst) {
            persist()
        }
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                var backupProfile: ConfigProfile? = null
                if (backupCurrentFirst) {
                    val stamp = java.text.SimpleDateFormat("MMdd-HHmm", java.util.Locale.US).format(java.util.Date())
                    val prefix = activeSnapshotName?.take(18)?.trim().orEmpty()
                    val backupName = if (prefix.isNotEmpty()) "${prefix}_备份_$stamp" else "切换前备份_$stamp"
                    val created = ConfigProfileStore.createFromCurrent(ctx, backupName)
                    ConfigProfileStore.add(ctx, created, false)
                    backupProfile = created
                }
                val finalApplyShortcuts = applyShortcuts && profile.hasShortcuts
                val applyResult = ConfigBackup.apply(ctx, profile.backupJson, applyParams, finalApplyShortcuts)
                if (applyResult.ok) {
                    if (applyParams) {
                        ConfigProfileStore.setActive(ctx, profile.id)
                    }
                    val storeState = ConfigProfileStore.loadState(ctx)
                    val reloaded = HyperOpenConfig.loadFromApp(ctx)
                    val targetActiveProfile = if (applyParams) {
                        profile
                    } else {
                        storeState.profiles.firstOrNull { it.id == storeState.activeId }
                    }
                    val syncedStatus = if (targetActiveProfile != null) {
                        ConfigProfileStore.inspectSyncStatus(ctx, targetActiveProfile)
                    } else {
                        ConfigProfileStore.ProfileSyncStatus.CLEAN
                    }
                    Pair(Pair(applyResult, reloaded), Triple(backupProfile, storeState, syncedStatus))
                } else {
                    val storeState = if (backupProfile != null) ConfigProfileStore.loadState(ctx) else null
                    Pair(Pair(applyResult, null), Triple(backupProfile, storeState, null))
                }
            }
            withContext(Dispatchers.Main) {
                outcome.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "应用失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }.onSuccess { (resultPair, extra) ->
                    val (applyResult, reloaded) = resultPair
                    val (backupProfile, storeState, syncedStatus) = extra
                    if (storeState != null) {
                        configProfiles.clear()
                        configProfiles.addAll(storeState.profiles)
                        activeConfigProfileId = storeState.activeId
                    }
                    if (applyResult.ok && reloaded != null) {
                        val finalApplyShortcuts = applyShortcuts && profile.hasShortcuts
                        applyConfigToState(
                            config = reloaded,
                            applyShortcuts = finalApplyShortcuts,
                            applyAppUiPrefs = false,
                            applyParams = applyParams,
                        )
                        val clamped = if (applyParams) {
                            val cap = state.computeLayoutCapacity(density)
                            if (state.maxIconCount > cap) {
                                state.maxIconCount = cap.toFloat()
                                persistParamsImmediate()
                                true
                            } else {
                                false
                            }
                        } else {
                            false
                        }
                        if (!clamped) {
                            if (syncedStatus != null) {
                                activeSyncStatus = syncedStatus
                            }
                            configRevision++
                        }
                        val requestedSoftGlass = applyParams &&
                            profile.materialStyle == HyperOpenConfig.MATERIAL_SOFT_GLASS && !softGlassSupported
                        val msg = buildString {
                            when {
                                applyParams && finalApplyShortcuts ->
                                    append("已应用「${profile.name}」及快捷项目")
                                applyParams ->
                                    append("已应用「${profile.name}」参数")
                                else ->
                                    append("已单独应用「${profile.name}」的 ${applyResult.shortcutCount} 个快捷项目")
                            }
                            if (backupProfile != null) {
                                append("（已备份为「${backupProfile.name}」）")
                            }
                            if (requestedSoftGlass) {
                                append("；当前设备不支持柔光玻璃，已自动转为高斯模糊并补偿模糊半径")
                            }
                        }
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(ctx, applyResult.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    fun syncConfigProfile(
        profile: ConfigProfile,
        syncParams: Boolean,
        syncShortcuts: Boolean,
        preserveSoftGlassMetadata: Boolean,
    ) {
        val isTargetActive = profile.id == activeConfigProfileId
        flushPendingPersist()
        persist()
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                val synced = ConfigProfileStore.syncFromCurrent(
                    ctx,
                    profile.id,
                    syncParams,
                    syncShortcuts,
                    preserveSoftGlassMetadata,
                )
                val syncedStatus = if (synced != null && isTargetActive) {
                    ConfigProfileStore.inspectSyncStatus(ctx, synced)
                } else {
                    null
                }
                Pair(synced, syncedStatus)
            }
            withContext(Dispatchers.Main) {
                outcome.onSuccess { (synced, syncedStatus) ->
                    if (synced != null) {
                        val index = configProfiles.indexOfFirst { it.id == synced.id }
                        if (index >= 0) configProfiles[index] = synced
                        if (syncedStatus != null) {
                            activeSyncStatus = syncedStatus
                        }
                        configRevision++
                        val preservedNote = if (
                            preserveSoftGlassMetadata &&
                            syncParams &&
                            !softGlassSupported &&
                            profile.materialStyle == HyperOpenConfig.MATERIAL_SOFT_GLASS
                        ) {
                            "（已保留柔光玻璃标记）"
                        } else {
                            ""
                        }
                        val msg = when {
                            syncParams && syncShortcuts ->
                                "已将当前参数与快捷项目更新到「${synced.name}」$preservedNote"
                            syncParams ->
                                "已将 ${synced.keyCount} 项当前参数更新到「${synced.name}」$preservedNote"
                            else ->
                                "已将 ${synced.shortcutCount} 个快捷项目更新到「${synced.name}」"
                        }
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, "更新失败：配置不存在", Toast.LENGTH_LONG).show()
                    }
                }.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "更新失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    fun commitPendingImport(
        preview: ConfigProfileStore.ImportPreview,
        singleNameOverride: String,
        includeShortcuts: Boolean,
        applyImmediately: Boolean,
        backupCurrentFirst: Boolean = false,
    ) {
        pendingImportPreview = null
        configScope.launch(Dispatchers.IO) {
            val result = runCatching {
                ConfigProfileStore.commitImport(ctx, preview, singleNameOverride, includeShortcuts)
            }.getOrElse {
                ConfigProfileStore.ImportCommitResult.fail("导入失败：${it.message ?: it.javaClass.simpleName}")
            }
            withContext(Dispatchers.Main) {
                if (result.ok) {
                    configProfiles.clear()
                    configProfiles.addAll(result.allProfiles)
                    configRevision++
                    val firstImported = result.importedProfiles.singleOrNull()
                    if (applyImmediately && firstImported != null) {
                        applyConfigProfile(
                            profile = firstImported,
                            applyParams = true,
                            applyShortcuts = includeShortcuts && firstImported.hasShortcuts,
                            backupCurrentFirst = backupCurrentFirst,
                        )
                    } else {
                        val msg = buildString {
                            append("已导入 ${result.importedProfiles.size} 份配置")
                            if (includeShortcuts && result.shortcutCount > 0) {
                                append("、${result.shortcutCount} 个快捷项目")
                            } else if (!includeShortcuts) {
                                append("（仅参数）")
                            }
                            if (result.skippedCorruptCount > 0) {
                                append("，跳过 ${result.skippedCorruptCount} 份损坏项")
                            }
                        }
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(ctx, result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun requestExportProfiles(
        targetIds: List<String>?,
        includeShortcuts: Boolean,
        exportCurrentIfEmpty: Boolean,
    ) {
        flushPendingPersist()
        pendingExportTargetIdsCsv = targetIds?.joinToString("|")
        pendingExportIncludeShortcuts = includeShortcuts
        pendingExportCurrentLive = exportCurrentIfEmpty
        val suggestedName = if (exportCurrentIfEmpty) {
            ConfigBackup.suggestedFileName(ctx)
        } else {
            val targets = if (targetIds == null) {
                configProfiles.toList()
            } else {
                configProfiles.filter { it.id in targetIds }
            }
            ConfigProfileStore.suggestedFileName(targets)
        }
        exportProfilesLauncher.launch(suggestedName)
    }

    fun copyConfigProfiles(ids: Set<String>) {
        val targetIds = ids.toSet()
        if (targetIds.isEmpty()) return
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching { ConfigProfileStore.duplicate(ctx, targetIds) }
            withContext(Dispatchers.Main) {
                outcome.onSuccess { dupResult ->
                    configProfiles.clear()
                    configProfiles.addAll(dupResult.allProfiles)
                    configProfileSelectionState.clear()
                    Toast.makeText(ctx, "已复制 ${dupResult.copies.size} 份配置", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "复制失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    fun copySelectedConfigProfiles() {
        copyConfigProfiles(configProfileSelectionState.selectedIds.toSet())
    }

    fun deleteConfigProfiles(ids: Set<String>) {
        val targetIds = ids.toSet()
        if (targetIds.isEmpty()) return
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching { ConfigProfileStore.delete(ctx, targetIds) }
            withContext(Dispatchers.Main) {
                outcome.onSuccess { delResult ->
                    configProfiles.clear()
                    configProfiles.addAll(delResult.remainingProfiles)
                    activeConfigProfileId = delResult.activeId
                    configProfileSelectionState.clear()
                    configRevision++
                    Toast.makeText(ctx, "已删除 ${delResult.deletedCount} 份配置", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "删除失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    fun renameConfigProfile(id: String, name: String) {
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching { ConfigProfileStore.rename(ctx, id, name) }
            withContext(Dispatchers.Main) {
                outcome.onSuccess { renamed ->
                    if (renamed != null) {
                        val index = configProfiles.indexOfFirst { it.id == id }
                        if (index >= 0) configProfiles[index] = renamed
                        Toast.makeText(ctx, "已重命名为「${renamed.name}」", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, "重命名失败：名称无效或配置不存在", Toast.LENGTH_LONG).show()
                    }
                    configProfileSelectionState.clear()
                }.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "重命名失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    fun moveConfigProfile(id: String, targetIndex: Int) {
        val fromIndex = configProfiles.indexOfFirst { it.id == id }
        if (fromIndex < 0) return
        val profile = configProfiles.removeAt(fromIndex)
        val destination = targetIndex.coerceIn(0, configProfiles.size)
        configProfiles.add(destination, profile)
    }

    // 市场配置与快捷包操作
    fun openMarketUpload(targetProfileId: String?) {
        flushPendingPersist()
        if (targetProfileId == null) {
            val sp = io.github.qmryqmm.hyperopen.util.DePrefs.get(ctx, HyperOpenConfig.PREF_NAME)
            val hasPanelKeys = sp.all.keys.any {
                ConfigBackup.isAllowedKey(it) && !ConfigBackup.isSkipped(it) && it != "shortcuts_json"
            }
            if (!hasPanelKeys) {
                persist()
            }
        }
        marketUploadInitialProfileId = targetProfileId
        showMarketUploadDialog = true
    }

    fun saveMarketConfigToLibrary(
        summary: MarketConfigSummary,
        rawConfigJson: String,
        profileName: String,
        includeShortcuts: Boolean,
        keepLocalOffsetY: Boolean,
        applyImmediately: Boolean,
        backupCurrentFirst: Boolean,
        shouldRecordDownload: Boolean = false,
        exitSandboxOnApply: Boolean = false,
        linkedShortcuts: List<ShortcutItem>? = null,
        linkedShortcutPackId: String? = null,
    ) {
        val localOffset = state.offsetY.toInt()
        val hasOverrideShortcuts = includeShortcuts && !linkedShortcuts.isNullOrEmpty()
        if (applyImmediately) {
            flushPendingPersist()
            if (backupCurrentFirst) {
                persist()
            }
        }
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                if (shouldRecordDownload) {
                    runCatching { MarketApiClient.getConfigDetail(ctx, summary.id, download = true) }
                }
                val clonedLinkedShortcuts = if (hasOverrideShortcuts) {
                    linkedShortcuts.map(::cloneShortcutForImport)
                } else {
                    null
                }
                if (hasOverrideShortcuts && !linkedShortcutPackId.isNullOrBlank()) {
                    runCatching { MarketApiClient.getShortcutDetail(ctx, linkedShortcutPackId, download = true) }
                }
                val preparedJson = ConfigBackup.prepareBackupJsonForImport(
                    rawConfigJson,
                    if (keepLocalOffsetY) localOffset else null,
                    hasOverrideShortcuts,
                    clonedLinkedShortcuts,
                )
                val preview = ConfigProfileStore.previewImport(ctx, preparedJson, profileName)
                if (!preview.ok) {
                    throw IllegalStateException(preview.message)
                }
                val commitRes = ConfigProfileStore.commitImport(ctx, preview, profileName, hasOverrideShortcuts)
                if (!commitRes.ok) {
                    throw IllegalStateException(commitRes.message)
                }
                commitRes
            }
            withContext(Dispatchers.Main) {
                outcome.onSuccess { res ->
                    configProfiles.clear()
                    configProfiles.addAll(res.allProfiles)
                    configRevision++
                    val imported = res.importedProfiles.singleOrNull()
                    if (applyImmediately && imported != null) {
                        if (exitSandboxOnApply) {
                            pendingSandboxImportRequest = null
                            marketSandboxPreview = null
                            subPage = 0
                        }
                        applyConfigProfile(
                            profile = imported,
                            applyParams = true,
                            applyShortcuts = hasOverrideShortcuts && imported.hasShortcuts,
                            backupCurrentFirst = backupCurrentFirst,
                        )
                    } else {
                        val shortcutNote = if (imported?.hasShortcuts == true) {
                            "（含 ${imported.shortcutCount} 个快捷项）"
                        } else {
                            ""
                        }
                        Toast.makeText(
                            ctx,
                            "已将「${imported?.name ?: profileName}」保存到本地配置库$shortcutNote",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "保存失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    fun applyMarketConfigDirectly(
        summary: MarketConfigSummary,
        rawConfigJson: String,
        includeShortcuts: Boolean,
        keepLocalOffsetY: Boolean,
        backupCurrentFirst: Boolean,
        shouldRecordDownload: Boolean = false,
        linkedShortcuts: List<ShortcutItem>? = null,
        linkedShortcutPackId: String? = null,
        onApplied: () -> Unit = {},
    ) {
        val activeSnapshotName = configProfiles.firstOrNull { it.id == activeConfigProfileId }?.name
        val localOffset = state.offsetY.toInt()
        val hasOverrideShortcuts = includeShortcuts && !linkedShortcuts.isNullOrEmpty()
        flushPendingPersist()
        if (backupCurrentFirst) {
            persist()
        }
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                if (shouldRecordDownload) {
                    runCatching { MarketApiClient.getConfigDetail(ctx, summary.id, download = true) }
                }
                val clonedLinkedShortcuts = if (hasOverrideShortcuts) {
                    linkedShortcuts.map(::cloneShortcutForImport)
                } else {
                    null
                }
                if (hasOverrideShortcuts && !linkedShortcutPackId.isNullOrBlank()) {
                    runCatching { MarketApiClient.getShortcutDetail(ctx, linkedShortcutPackId, download = true) }
                }
                var backupProfile: ConfigProfile? = null
                if (backupCurrentFirst) {
                    val stamp = java.text.SimpleDateFormat("MMdd-HHmm", java.util.Locale.US)
                        .format(java.util.Date())
                    val prefix = activeSnapshotName?.take(18)?.trim().orEmpty()
                    val backupName = if (prefix.isNotEmpty()) "${prefix}_备份_$stamp" else "切换前备份_$stamp"
                    val created = ConfigProfileStore.createFromCurrent(ctx, backupName)
                    ConfigProfileStore.add(ctx, created, false)
                    backupProfile = created
                }
                val preparedJson = ConfigBackup.prepareBackupJsonForImport(
                    rawConfigJson,
                    if (keepLocalOffsetY) localOffset else null,
                    hasOverrideShortcuts,
                    clonedLinkedShortcuts,
                )
                val pre = ConfigBackup.preview(preparedJson)
                if (!pre.ok) {
                    throw IllegalStateException(pre.message)
                }
                val finalApplyShortcuts = hasOverrideShortcuts && pre.hasShortcuts
                val applyResult = ConfigBackup.apply(ctx, preparedJson, true, finalApplyShortcuts)
                if (!applyResult.ok) {
                    throw IllegalStateException(applyResult.message)
                }
                ConfigProfileStore.setActive(ctx, "")
                val storeState = ConfigProfileStore.loadState(ctx)
                val reloaded = HyperOpenConfig.loadFromApp(ctx)
                Pair(Pair(applyResult, reloaded), Triple(backupProfile, storeState, finalApplyShortcuts))
            }
            withContext(Dispatchers.Main) {
                outcome.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "应用失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }.onSuccess { (resultPair, extra) ->
                    val (applyResult, reloaded) = resultPair
                    val (backupProfile, storeState, finalApplyShortcuts) = extra
                    configProfiles.clear()
                    configProfiles.addAll(storeState.profiles)
                    activeConfigProfileId = storeState.activeId
                    applyConfigToState(
                        config = reloaded,
                        applyShortcuts = finalApplyShortcuts,
                        applyAppUiPrefs = false,
                        applyParams = true,
                    )
                    val cap = state.computeLayoutCapacity(density)
                    if (state.maxIconCount > cap) {
                        state.maxIconCount = cap.toFloat()
                        persistParamsImmediate()
                    } else {
                        activeSyncStatus = ConfigProfileStore.ProfileSyncStatus.CLEAN
                        configRevision++
                    }
                    val requestedSoftGlass =
                        summary.materialStyle == HyperOpenConfig.MATERIAL_SOFT_GLASS && !softGlassSupported
                    val msg = buildString {
                        append("已应用市场配置「${summary.name}」")
                        if (finalApplyShortcuts) {
                            append("（含 ${applyResult.shortcutCount} 个快捷项）")
                        }
                        if (backupProfile != null) {
                            append("；已备份原配置为「${backupProfile.name}」")
                        }
                        if (requestedSoftGlass) {
                            append("；当前设备不支持柔光玻璃，已自动转为高斯模糊")
                        }
                    }
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    onApplied()
                }
            }
        }
    }

    fun persistConfigProfileOrder(orderedIds: List<String>) {
        val snapshot = orderedIds.toList()
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching { ConfigProfileStore.reorder(ctx, snapshot) }
            if (outcome.isFailure) {
                val err = outcome.exceptionOrNull()
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        ctx,
                        "保存排序失败：${err?.message ?: err?.javaClass?.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    fun buildLivePreviewConfig(overrideShortcuts: List<ShortcutItem>? = null): HyperOpenConfig {
        return state.buildLivePreviewConfig(ctx, overrideShortcuts)
    }

    fun refreshAllMarkets() {
        marketRefreshTrigger++
        shortcutMarketRefreshTrigger++
        fodIconMarketRefreshTrigger++
    }

    fun applyMarketFodIcon(
        summary: MarketFodIconSummary,
        bytes: ByteArray,
        target: FodApplyTarget,
        applyRecParams: Boolean,
    ) {
        flushPendingPersist()
        configScope.launch(Dispatchers.IO) {
            val libRes = FodIconStore.importToLibrary(ctx, bytes, summary.name)
            withContext(Dispatchers.Main) {
                if (libRes.ok) {
                    if (target == FodApplyTarget.AOD || target == FodApplyTarget.BOTH) {
                        state.fodIconAodAssetId = libRes.assetId
                        state.fodIconAodIsAnimated = libRes.isAnimated
                        state.fodIconAodEnabled = true
                        if (applyRecParams) {
                            state.fodIconAodScale = summary.recScale.coerceIn(0.50f, 2.50f)
                            state.fodIconAodAlpha = summary.recAlpha.coerceIn(0.10f, 1.00f)
                            state.fodIconAodCropShape = summary.recCropShape.coerceIn(0, 1)
                            state.fodIconAodGifPlayMode = summary.recGifPlayMode.coerceIn(0, 1)
                            state.fodIconAodGifSpeed = summary.recGifSpeed.coerceIn(0.50f, 2.00f)
                            state.fodIconAodGifMaxFps = summary.recGifMaxFps.coerceIn(8, 30).toFloat()
                            state.fodIconAodOffsetX = 0f
                            state.fodIconAodOffsetY = 0f
                            state.fodIconAodCropZoom = 1.0f
                        }
                    }
                    if (target == FodApplyTarget.LOCK || target == FodApplyTarget.BOTH) {
                        state.fodIconLockAssetId = libRes.assetId
                        state.fodIconLockIsAnimated = libRes.isAnimated
                        state.fodIconLockEnabled = true
                        if (applyRecParams) {
                            state.fodIconLockScale = summary.recScale.coerceIn(0.50f, 2.50f)
                            state.fodIconLockAlpha = summary.recAlpha.coerceIn(0.10f, 1.00f)
                            state.fodIconLockCropShape = summary.recCropShape.coerceIn(0, 1)
                            state.fodIconLockGifPlayMode = summary.recGifPlayMode.coerceIn(0, 1)
                            state.fodIconLockGifSpeed = summary.recGifSpeed.coerceIn(0.50f, 2.00f)
                            state.fodIconLockGifMaxFps = summary.recGifMaxFps.coerceIn(8, 30).toFloat()
                            state.fodIconLockOffsetX = 0f
                            state.fodIconLockOffsetY = 0f
                            state.fodIconLockCropZoom = 1.0f
                        }
                    }
                    fodLibraryRevision++
                    persistParamsImmediate()
                    val label = when (target) {
                        FodApplyTarget.AOD -> "息屏 (AOD)"
                        FodApplyTarget.LOCK -> "亮屏锁屏"
                        FodApplyTarget.BOTH -> "息屏与亮屏锁屏"
                    }
                    Toast.makeText(ctx, "已将「${summary.name}」应用到$label", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(ctx, libRes.message ?: "应用失败", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun enterShortcutPackSandboxPreview(
        detail: MarketShortcutPackDetail,
        parsedItems: List<ShortcutItem>,
    ) {
        flushPendingPersist()
        val previewItems = parsedItems.map(::cloneShortcutForImport)
        val previewCfg = buildLivePreviewConfig(overrideShortcuts = previewItems)
        marketSandboxPreview = MarketSandboxPreview(
            kind = MarketSandboxKind.SHORTCUT_PACK,
            id = detail.item.id,
            title = detail.item.name,
            author = detail.item.author,
            authorIsOfficial = detail.item.authorIsOfficial,
            authorBadgeLabel = detail.item.authorBadgeLabel,
            config = previewCfg,
            hasShortcuts = previewItems.isNotEmpty(),
            shortcutCount = previewItems.size,
            shortcutList = previewItems,
            minAppVersionCode = detail.item.minAppVersionCode,
            appVersion = detail.item.appVersion,
            hasRootRisk = detail.item.hasRootRisk,
            riskSummary = detail.item.riskSummary,
            shortcutPackSummary = detail.item,
        )
        subPage = 3
    }

    fun openShortcutMarketUpload(items: List<ShortcutItem>, fromMultiSelect: Boolean) {
        val clean = deduplicateShortcutsForUpload(items)
        if (clean.isEmpty()) {
            Toast.makeText(ctx, "请先至少添加一个快捷方式再分享", Toast.LENGTH_SHORT).show()
            return
        }
        flushPendingPersist()
        shortcutUploadSourceItems = clean
        shortcutUploadFromMultiSelect = fromMultiSelect
        showShortcutMarketUploadDialog = true
    }

    fun appendMarketShortcuts(
        summary: MarketShortcutPackSummary,
        rawItems: List<ShortcutItem>,
        shouldRecordDownload: Boolean,
    ) {
        if (rawItems.isEmpty()) return
        val existingSnapshot = shortcuts.toList()
        var duplicateCount = 0
        val clonedList = ArrayList<ShortcutItem>(rawItems.size)
        for (raw in rawItems) {
            if (hasDuplicateTargetInLocal(raw, existingSnapshot)) {
                duplicateCount++
            }
            clonedList.add(cloneShortcutForImport(raw))
        }
        shortcuts.addAll(clonedList)
        shortcutsTreeState.version++
        persist(writeShortcuts = true)
        if (shouldRecordDownload) {
            configScope.launch(Dispatchers.IO) {
                runCatching { MarketApiClient.getShortcutDetail(ctx, summary.id, download = true) }
            }
        }
        val msg = if (clonedList.size == 1) {
            val title = clonedList.first().title.orEmpty().ifBlank { "快捷方式" }
            if (duplicateCount > 0) "已追加「$title」（本机已有相同目标条目）"
            else "已添加「$title」到本地快捷列表"
        } else {
            if (duplicateCount > 0) "已追加 ${clonedList.size} 项（其中 $duplicateCount 项本机已有相同目标条目）"
            else "已追加 ${clonedList.size} 个快捷项到本地快捷列表"
        }
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }

    fun importMarketShortcutPackAll(
        summary: MarketShortcutPackSummary,
        rawItems: List<ShortcutItem>,
        replaceExisting: Boolean,
        backupCurrentFirst: Boolean,
        shouldRecordDownload: Boolean,
        onCompleted: () -> Unit = {},
    ) {
        if (rawItems.isEmpty()) return
        if (!replaceExisting) {
            val existingSnapshot = shortcuts.toList()
            var duplicateCount = 0
            val clonedList = ArrayList<ShortcutItem>(rawItems.size)
            for (raw in rawItems) {
                if (hasDuplicateTargetInLocal(raw, existingSnapshot)) {
                    duplicateCount++
                }
                clonedList.add(cloneShortcutForImport(raw))
            }
            shortcuts.addAll(clonedList)
            shortcutsTreeState.version++
            persist(writeShortcuts = true)
            if (shouldRecordDownload) {
                configScope.launch(Dispatchers.IO) {
                    runCatching { MarketApiClient.getShortcutDetail(ctx, summary.id, download = true) }
                }
            }
            val dupNote = if (duplicateCount > 0) "（其中 $duplicateCount 项本机已有相同目标条目）" else ""
            Toast.makeText(
                ctx,
                "已将「${summary.name}」的 ${clonedList.size} 个快捷项追加到当前列表$dupNote",
                Toast.LENGTH_LONG,
            ).show()
            onCompleted()
            return
        }

        val activeSnapshotName = configProfiles.firstOrNull { it.id == activeConfigProfileId }?.name
        flushPendingPersist()
        if (backupCurrentFirst) {
            persist(writeShortcuts = true)
        }
        configScope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                if (shouldRecordDownload) {
                    runCatching { MarketApiClient.getShortcutDetail(ctx, summary.id, download = true) }
                }
                var backupProfile: ConfigProfile? = null
                var storeState: ConfigProfileStore.StoreState? = null
                if (backupCurrentFirst) {
                    val stamp = java.text.SimpleDateFormat("MMdd-HHmm", java.util.Locale.US)
                        .format(java.util.Date())
                    val prefix = activeSnapshotName?.take(18)?.trim().orEmpty()
                    val backupName = if (prefix.isNotEmpty()) "${prefix}_备份_$stamp" else "替换快捷前备份_$stamp"
                    val created = ConfigProfileStore.createFromCurrent(ctx, backupName)
                    storeState = ConfigProfileStore.add(ctx, created, false)
                    backupProfile = created
                }
                val clonedList = rawItems.map(::cloneShortcutForImport)
                Triple(clonedList, backupProfile, storeState)
            }
            withContext(Dispatchers.Main) {
                outcome.onSuccess { (clonedList, backupProfile, storeState) ->
                    if (storeState != null) {
                        configProfiles.clear()
                        configProfiles.addAll(storeState.profiles)
                    }
                    shortcuts.clear()
                    shortcuts.addAll(clonedList)
                    shortcutsTreeState.interactionState.clearSelection()
                    shortcutsTreeState.collapsedFolders = emptySet()
                    shortcutsTreeState.version++
                    persist(writeShortcuts = true)
                    val backupNote = if (backupProfile != null) "（已备份原配置为「${backupProfile.name}」）" else ""
                    Toast.makeText(
                        ctx,
                        "已替换为「${summary.name}」的 ${clonedList.size} 个快捷项$backupNote",
                        Toast.LENGTH_LONG,
                    ).show()
                    onCompleted()
                }.onFailure { err ->
                    Toast.makeText(
                        ctx,
                        "导入失败：${err.message ?: err.javaClass.simpleName}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    /** 恢复面板参数为出厂默认值（保留快捷项目与 App 界面偏好）。 */
    fun resetDefaults() {
        applyConfigToState(
            config = HyperOpenConfig(),
            applyShortcuts = false,
            applyAppUiPrefs = false,
        )
        persistParamsImmediate()
    }

    // 拦截系统返回键与手势返回，交由子页与多选模式统一处理
    BackHandler(
        enabled = subPage != 0 ||
            (page == 1 && shortcutsTreeState.multiSelect) ||
            (page == 2 && configProfileSelectionState.multiSelect),
    ) {
        if (subPage == 0 && page == 1 && shortcutsTreeState.multiSelect) {
            shortcutsTreeState.interactionState.clearSelection()
        } else if (subPage == 0 && page == 2 && configProfileSelectionState.multiSelect) {
            configProfileSelectionState.clear()
        } else {
            when (subPage) {
                2 -> requestEditBackTrigger++
                3 -> requestPreviewExit()
                else -> {
                    subPage = 0
                    editingItem = null
                    editingChildFolder = null
                    editingChildReturnToEditor = false
                    editingChildFolderIsNew = false
                }
            }
        }
    }

    val currentLiveConfig = state.rememberBubblePreviewConfig(ctx)

    HyperOpenTheme(
        themeMode = state.themeMode,
        monet = state.monetColors,
    ) {
        CompositionLocalProvider(
            LocalHyperOpenConfig provides currentLiveConfig
        ) {
            val topAppBarScrollBehavior = MiuixScrollBehavior()
            LaunchedEffect(page, subPage) {
                topAppBarScrollBehavior.state.heightOffset = 0f
                topAppBarScrollBehavior.state.contentOffset = 0f
            }
        val title = when (subPage) {
            1 -> "主题设置"
            2 -> when {
                editingChildFolder != null -> "子快捷方式参数设置"
                isNewShortcut && editingItem?.actionType == ShortcutItem.ACTION_FOLDER -> "新建聚合文件夹"
                isNewShortcut -> "新建快捷方式"
                else -> "快捷方式参数设置"
            }
            3 -> "指纹快捷整体预览"
            4 -> "权限检测"
            5 -> "柔光玻璃设置"
            6 -> "全局模糊材质"
            7 -> "快捷方式启动日志"
            else -> when (page) {
                0 -> "参数配置"
                1 -> if (shortcutsTreeState.multiSelect) "已选择 ${shortcutsTreeState.selectedCount} 项" else "快捷项目"
                2 -> if (configProfileSelectionState.multiSelect) {
                    "已选择 ${configProfileSelectionState.selectedIds.size} 份配置"
                } else {
                    "配置管理"
                }
                3 -> "指纹图标"
                else -> "软件设置"
            }
        }

        val navItems = remember {
            listOf(
                NavigationItem("参数配置", MiuixIcons.Tune),
                NavigationItem("快捷项目", MiuixIcons.ListView),
                NavigationItem("配置管理", MiuixIcons.Copy),
                NavigationItem("指纹图标", FingerprintDockIcon),
                NavigationItem("软件设置", MiuixIcons.Settings),
            )
        }

        val blurEnabled = remember { isRuntimeShaderSupported() }
        val surfaceColor = MiuixTheme.colorScheme.surface
        val backdrop = if (blurEnabled) {
            rememberLayerBackdrop(
                onDraw = {
                    drawRect(surfaceColor)
                    drawContent()
                },
            )
        } else {
            null
        }
        val activeTopBackdrop = if (subPage != 3) backdrop else null

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                Column(
                    modifier = rememberBarBlurModifier(
                        backdrop = activeTopBackdrop,
                        shape = RectangleShape,
                        tintColor = surfaceColor,
                    ),
                ) {
                    if (subPage != 3) {
                        TopAppBar(
                            title = title,
                            color = if (activeTopBackdrop != null) Color.Transparent else MiuixTheme.colorScheme.surface,
                            scrollBehavior = topAppBarScrollBehavior,
                            navigationIcon = {
                                if (subPage != 0) {
                                    BackNavigationIcon(onClick = {
                                        if (subPage == 2) {
                                            requestEditBackTrigger++
                                        } else {
                                            subPage = 0
                                            editingItem = null
                                            editingChildFolder = null
                                            editingChildReturnToEditor = false
                                            editingChildFolderIsNew = false
                                        }
                                    })
                                } else if (page == 1 && shortcutsTreeState.multiSelect) {
                                    BackNavigationIcon(onClick = {
                                        shortcutsTreeState.interactionState.clearSelection()
                                    })
                                } else if (page == 2 && configProfileSelectionState.multiSelect) {
                                    BackNavigationIcon(onClick = {
                                        configProfileSelectionState.clear()
                                    })
                                }
                            },
                            actions = {
                                if (subPage == 0 && (page == 0 || page == 3)) {
                                    IconButton(
                                        onClick = {
                                            flushPendingPersist()
                                            subPage = 3
                                        },
                                    ) {
                                        Icon(
                                            imageVector = MiuixIcons.ScreenMirroring,
                                            contentDescription = "整体预览",
                                            tint = MiuixTheme.colorScheme.onBackground,
                                        )
                                    }
                                } else if (subPage == 2 && editingItem != null) {
                                    IconButton(
                                        onClick = { requestEditTestTrigger++ },
                                    ) {
                                        Icon(
                                            imageVector = MiuixIcons.Play,
                                            contentDescription = "启动测试",
                                            tint = MiuixTheme.colorScheme.onBackground,
                                        )
                                    }
                                    IconButton(
                                        onClick = { requestEditSaveTrigger++ },
                                    ) {
                                        Icon(
                                            imageVector = MiuixIcons.Ok,
                                            contentDescription = if (isNewShortcut) "确认添加" else "保存修改",
                                            tint = MiuixTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            },
                        )
                    }
                    // 顶栏分段切换条：随顶栏一同折叠，外层透明融入顶栏模糊容器
                    if (subPage == 0 && page == 0) {
                        ParamsTabBar(
                            selectedIndex = paramsTab,
                            transparentBackground = activeTopBackdrop != null,
                            onSelected = {
                                flushPendingPersist()
                                paramsTab = it
                            },
                        )
                    } else if (subPage == 0 && page == 1 && !shortcutsTreeState.multiSelect) {
                        SegmentedTopTabBar(
                            labels = listOf("本地快捷项", "快捷市场"),
                            selectedIndex = shortcutsTab,
                            transparentBackground = activeTopBackdrop != null,
                            onSelected = {
                                flushPendingPersist()
                                shortcutsTab = it
                            },
                        )
                    } else if (subPage == 0 && page == 2 && !configProfileSelectionState.multiSelect) {
                        SegmentedTopTabBar(
                            labels = listOf("本地配置", "配置市场"),
                            selectedIndex = profilesTab,
                            transparentBackground = activeTopBackdrop != null,
                            onSelected = {
                                flushPendingPersist()
                                profilesTab = it
                            },
                        )
                    } else if (subPage == 0 && page == 3) {
                        SegmentedTopTabBar(
                            labels = listOf("本地图标", "图标市场"),
                            selectedIndex = fodIconsTab,
                            transparentBackground = activeTopBackdrop != null,
                            onSelected = {
                                flushPendingPersist()
                                fodIconsTab = it
                            },
                        )
                    }
                }
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = subPage == 0,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    AppBottomBarOrMultiSelect(
                        items = navItems,
                        selectedPage = page,
                        floating = state.floatingNavBar,
                        backdrop = if (subPage == 0) backdrop else null,
                        shortcutsTreeState = shortcutsTreeState,
                        configProfiles = configProfiles,
                        configProfileSelectionState = configProfileSelectionState,
                        onPageSelect = {
                            flushPendingPersist()
                            page = it
                        },
                        onShortcutShare = {
                            openShortcutMarketUpload(
                                shortcutsTreeState.collectSelectedShortcutsForShare(),
                                fromMultiSelect = true,
                            )
                        },
                        onConfigProfileCopy = ::copySelectedConfigProfiles,
                    )
                }
            },
        ) { innerPadding ->
            val pagePadding = if (subPage == 3) PaddingValues(0.dp) else innerPadding
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null && subPage != 3) Modifier.layerBackdrop(backdrop) else Modifier)
                    .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection),
            ) {
                when (subPage) {
                    1 -> {
                        ThemeSettingsPage(
                            contentPadding = pagePadding,
                            lazyListState = themeListState,
                            themeMode = state.themeMode,
                            onThemeMode = { state.themeMode = it; persistParamsImmediate() },
                            monet = state.monetColors,
                            onMonet = { state.monetColors = it; persistParamsImmediate() },
                            floatingNavBar = state.floatingNavBar,
                            onFloatingNavBar = { state.floatingNavBar = it; persistParamsImmediate() },
                        )
                    }
                    2 -> {
                        editingItem?.let { currentEdit ->
                            // 拆分为独立组合函数以控制单方法体大小
                            ShortcutEditSession(
                                contentPadding = pagePadding,
                                shortcuts = shortcuts,
                                currentEdit = currentEdit,
                                isNew = isNewShortcut,
                                backTrigger = requestEditBackTrigger,
                                saveTrigger = requestEditSaveTrigger,
                                testTrigger = requestEditTestTrigger,
                                childFolder = editingChildFolder,
                                returnToEditor = editingChildReturnToEditor,
                                childFolderIsNew = editingChildFolderIsNew,
                                persist = { persist() },
                                setEditingItem = { editingItem = it },
                                setEditingChildFolder = { editingChildFolder = it },
                                setEditingChildFolderIsNew = { editingChildFolderIsNew = it },
                                setReturnToEditor = { editingChildReturnToEditor = it },
                                setNew = { isNewShortcut = it },
                                resetBackTrigger = {
                                    requestEditBackTrigger = 0
                                    requestEditSaveTrigger = 0
                                    requestEditTestTrigger = 0
                                },
                                exitToList = {
                                    subPage = 0
                                    editingItem = null
                                    editingChildFolder = null
                                    editingChildReturnToEditor = false
                                    editingChildFolderIsNew = false
                                },
                            )
                        }
                    }
                    3 -> {
                        // 拆分为独立组合函数以控制单方法体大小，同时承载本地排版与市场沙箱预览
                        PreviewSessionContent(
                            sandboxPreview = marketSandboxPreview,
                            localConfigProvider = { buildLivePreviewConfig() },
                            shortcuts = shortcuts,
                            onBackClick = { requestPreviewExit() },
                            onPreviewViewRef = { previewViewRef = it },
                            onLocalOrderSaved = { persist() },
                            onLocalHeaderTopMarginChanged = {
                                state.headerTopMargin = it
                                persistParamsImmediate()
                            },
                            onSandboxSaveToLibrary = {
                                val sb = marketSandboxPreview
                                val summary = sb?.summary
                                val rawJson = sb?.rawConfigJson
                                if (summary != null && !rawJson.isNullOrBlank()) {
                                    val withLinked = sb.previewingWithLinkedPack && sb.shortcutList.isNotEmpty()
                                    pendingSandboxImportRequest = ConfigMarketImportRequest(
                                        mode = ConfigMarketImportMode.SAVE_TO_LIBRARY,
                                        summary = summary,
                                        rawConfigJson = rawJson,
                                        fromSandbox = true,
                                        defaultIncludeLinkedPack = withLinked,
                                        preloadedLinkedPackSummary = if (withLinked) sb.shortcutPackSummary else null,
                                        preloadedLinkedShortcuts = if (withLinked) sb.shortcutList else null,
                                    )
                                }
                            },
                            onSandboxApplyDirectly = {
                                val sb = marketSandboxPreview
                                val summary = sb?.summary
                                val rawJson = sb?.rawConfigJson
                                if (summary != null && !rawJson.isNullOrBlank()) {
                                    val withLinked = sb.previewingWithLinkedPack && sb.shortcutList.isNotEmpty()
                                    pendingSandboxImportRequest = ConfigMarketImportRequest(
                                        mode = ConfigMarketImportMode.APPLY_DIRECTLY,
                                        summary = summary,
                                        rawConfigJson = rawJson,
                                        fromSandbox = true,
                                        defaultIncludeLinkedPack = withLinked,
                                        preloadedLinkedPackSummary = if (withLinked) sb.shortcutPackSummary else null,
                                        preloadedLinkedShortcuts = if (withLinked) sb.shortcutList else null,
                                    )
                                }
                            },
                            onSandboxImportShortcutPack = {
                                val sb = marketSandboxPreview
                                val packSummary = sb?.shortcutPackSummary
                                if (packSummary != null && sb.shortcutList.isNotEmpty()) {
                                    if (packSummary.isSingleShortcut) {
                                        appendMarketShortcuts(
                                            summary = packSummary,
                                            rawItems = listOf(sb.shortcutList.first()),
                                            shouldRecordDownload = true,
                                        )
                                        marketSandboxPreview = null
                                        subPage = 0
                                    } else {
                                        pendingSandboxShortcutImport = packSummary to sb.shortcutList
                                    }
                                }
                            },
                        )
                    }
                    4 -> {
                        PermissionCheckPage(
                            contentPadding = pagePadding,
                            lazyListState = permissionListState,
                            topAppBarScrollBehavior = topAppBarScrollBehavior,
                        )
                    }
                    5 -> {
                        SoftGlassSettingsPage(
                            contentPadding = pagePadding,
                            lazyListState = softGlassListState,
                            glassPreset = state.glassPreset,
                            onGlassPreset = { state.glassPreset = it; persistParamsImmediate() },
                            glassRefractIor = state.glassRefractIor,
                            onGlassRefractIor = { state.glassRefractIor = it; persistParamsDebounced() },
                            glassThickness = state.glassThickness,
                            onGlassThickness = { state.glassThickness = it; persistParamsDebounced() },
                            glassSpecular = state.glassSpecular,
                            onGlassSpecular = { state.glassSpecular = it; persistParamsDebounced() },
                            glassMatteAlpha = state.glassMatteAlpha,
                            onGlassMatteAlpha = { state.glassMatteAlpha = it; persistParamsDebounced() },
                            glassBorderLight = state.glassBorderLight,
                            onGlassBorderLight = { state.glassBorderLight = it; persistParamsDebounced() },
                            glassBackgroundSaturation = state.glassBackgroundSaturation,
                            onGlassBackgroundSaturation = { state.glassBackgroundSaturation = it; persistParamsDebounced() },
                            glassBackgroundBrightness = state.glassBackgroundBrightness,
                            onGlassBackgroundBrightness = { state.glassBackgroundBrightness = it; persistParamsDebounced() },
                            glassBackgroundBurn = state.glassBackgroundBurn,
                            onGlassBackgroundBurn = { state.glassBackgroundBurn = it; persistParamsDebounced() },
                            glassMatteWhiteMix = state.glassMatteWhiteMix,
                            onGlassMatteWhiteMix = { state.glassMatteWhiteMix = it; persistParamsDebounced() },
                            glassMatteColorMix = state.glassMatteColorMix,
                            onGlassMatteColorMix = { state.glassMatteColorMix = it; persistParamsDebounced() },
                            glassMatteColorPower = state.glassMatteColorPower,
                            onGlassMatteColorPower = { state.glassMatteColorPower = it; persistParamsDebounced() },
                            glassEdgeRange = state.glassEdgeRange,
                            onGlassEdgeRange = { state.glassEdgeRange = it; persistParamsDebounced() },
                            glassEdgePower = state.glassEdgePower,
                            onGlassEdgePower = { state.glassEdgePower = it; persistParamsDebounced() },
                            glassReflectOffset = state.glassReflectOffset,
                            onGlassReflectOffset = { state.glassReflectOffset = it; persistParamsDebounced() },
                            onResetToDefaultPreset = {
                                state.resetSoftGlassToDefaultPreset()
                                persistParamsImmediate()
                            },
                        )
                    }
                    6 -> {
                        BlurMaterialSettingsPage(
                            contentPadding = pagePadding,
                            lazyListState = blurMaterialListState,
                            globalBlurRadius = state.globalBlurRadius,
                            onGlobalBlurRadius = { state.globalBlurRadius = it; persistParamsDebounced() },
                            globalDimAlpha = state.globalDimAlpha,
                            onGlobalDimAlpha = { state.globalDimAlpha = it; persistParamsDebounced() },
                            onResetToDefaults = {
                                state.resetBlurMaterialToDefaults()
                                persistParamsImmediate()
                            },
                        )
                    }
                    7 -> {
                        ShortcutLaunchLogPage(
                            contentPadding = pagePadding,
                            lazyListState = launchLogListState,
                            topAppBarScrollBehavior = topAppBarScrollBehavior,
                        )
                    }
                    else -> {
                        // 拆分为局部组合 lambda 以控制单方法体大小
                        val paramsPageContent: @Composable () -> Unit = {
                            ParamsPage(
                                contentPadding = innerPadding,
                                lazyListState = paramsListStates[paramsTab.coerceIn(0, paramsListStates.lastIndex)],
                                selectedTab = paramsTab,
                                panelMotion = state.buildPanelMotionSettings(
                                    onDebounced = ::persistParamsDebounced,
                                    onImmediate = ::persistParamsImmediate,
                                ),
                                folderLayout = state.buildFolderLayoutSettings(
                                    density = density,
                                    onDebounced = ::persistParamsDebounced,
                                    onImmediate = ::persistParamsImmediate,
                                ),
                                folderMotion = state.buildFolderMotionSettings(
                                    onDebounced = ::persistParamsDebounced,
                                    onImmediate = ::persistParamsImmediate,
                                ),
                                materialSurface = state.buildMaterialSurfaceSettings(
                                    ctx = ctx,
                                    onDebounced = ::persistParamsDebounced,
                                    onImmediate = ::persistParamsImmediate,
                                    onOpenSoftGlassPage = { flushPendingPersist(); subPage = 5 },
                                    onOpenBlurMaterialPage = { flushPendingPersist(); subPage = 6 },
                                ),
                                headerHint = state.buildHeaderHintSettings(
                                    onDebounced = ::persistParamsDebounced,
                                    onImmediate = ::persistParamsImmediate,
                                ),
                                haptic = state.buildHapticSettings(
                                    onDebounced = ::persistParamsDebounced,
                                    onImmediate = ::persistParamsImmediate,
                                ),
                                offsetY = state.offsetY,
                                onOffsetY = { state.offsetY = it; persistParamsDebounced() },
                                regionDiameter = state.regionDiameter,
                                onRegionDiameter = { state.regionDiameter = it; state.clampIconCountToCapacity(density); persistParamsDebounced() },
                                iconSpacingOffset = state.iconSpacingOffset,
                                onIconSpacingOffset = { state.iconSpacingOffset = it; state.clampIconCountToCapacity(density); persistParamsDebounced() },
                                showRegionBg = state.showRegionBg,
                                onShowRegionBg = { state.showRegionBg = it; persistParamsImmediate() },
                                maxIconCount = state.maxIconCount,
                                onMaxIconCount = { state.maxIconCount = it; persistParamsDebounced() },
                                iconCapacity = iconCapacity,
                                enabledShortcutsCount = enabledShortcutsCount,
                                layoutStyle = state.layoutStyle,
                                onLayoutStyle = { state.layoutStyle = it; state.clampIconCountToCapacity(density); persistParamsImmediate() },
                                honeycombPanMode = state.honeycombPanMode,
                                onHoneycombPanMode = { state.honeycombPanMode = it; state.clampIconCountToCapacity(density); persistParamsImmediate() },
                                selectedIconRingEnabled = state.selectedIconRingEnabled,
                                onSelectedIconRingEnabled = { state.selectedIconRingEnabled = it; persistParamsImmediate() },
                                stockSystemRegion = state.stockSystemRegion,
                                onStockSystemRegion = { state.stockSystemRegion = it; persistParamsImmediate() },
                                ringSectorMode = state.ringSectorMode,
                                onRingSectorMode = { state.ringSectorMode = it; persistParamsImmediate() },
                                sectorLineColor = state.sectorLineColor,
                                onSectorLineColor = { state.sectorLineColor = it; persistParamsImmediate() },
                                sectorLineAlpha = state.sectorLineAlpha,
                                onSectorLineAlpha = { state.sectorLineAlpha = it; persistParamsDebounced() },
                                sectorDashLength = state.sectorDashLength,
                                onSectorDashLength = { state.sectorDashLength = it; persistParamsDebounced() },
                                sectorDashGap = state.sectorDashGap,
                                onSectorDashGap = { state.sectorDashGap = it; persistParamsDebounced() },
                                sectorLineWidth = state.sectorLineWidth,
                                onSectorLineWidth = { state.sectorLineWidth = it; persistParamsDebounced() },
                                sectorHighlightEnabled = state.sectorHighlightEnabled,
                                onSectorHighlightEnabled = { state.sectorHighlightEnabled = it; persistParamsImmediate() },
                                maxScale = state.maxScale,
                                onMaxScale = { state.maxScale = it; persistParamsDebounced() },
                                influenceRadius = state.influenceRadius,
                                onInfluenceRadius = { state.influenceRadius = it; persistParamsDebounced() },
                                iconAlpha = state.iconAlpha,
                                onIconAlpha = { state.iconAlpha = it; persistParamsDebounced() },
                                fisheyeZoomAlpha = state.fisheyeZoomAlpha,
                                onFisheyeZoomAlpha = { state.fisheyeZoomAlpha = it; persistParamsDebounced() },
                                fisheyeOtherAlpha = state.fisheyeOtherAlpha,
                                onFisheyeOtherAlpha = { state.fisheyeOtherAlpha = it; persistParamsDebounced() },
                                iconCornerRadius = state.iconCornerRadius,
                                onIconCornerRadius = { state.iconCornerRadius = it; persistParamsDebounced() },
                                showDelayMs = state.showDelayMs,
                                onShowDelayMs = { state.showDelayMs = it; persistParamsDebounced() },
                                disableSystemEnterAnim = state.disableSystemEnterAnim,
                                onDisableSystemEnterAnim = { state.disableSystemEnterAnim = it; persistParamsImmediate() },
                                faceUnlockQuickOpen = state.faceUnlockQuickOpen,
                                onFaceUnlockQuickOpen = { state.faceUnlockQuickOpen = it; persistParamsImmediate() },
                                bleUnlockQuickOpen = state.bleUnlockQuickOpen,
                                onBleUnlockQuickOpen = { state.bleUnlockQuickOpen = it; persistParamsImmediate() },
                                disableBleUnlockToast = state.disableBleUnlockToast,
                                onDisableBleUnlockToast = { state.disableBleUnlockToast = it; persistParamsImmediate() },
                                fingerprintUnlockAppLock = state.fingerprintUnlockAppLock,
                                onFingerprintUnlockAppLock = { state.fingerprintUnlockAppLock = it; persistParamsImmediate() },
                                faceUnlockAppLock = state.faceUnlockAppLock,
                                onFaceUnlockAppLock = { state.faceUnlockAppLock = it; persistParamsImmediate() },
                                bleUnlockAppLock = state.bleUnlockAppLock,
                                onBleUnlockAppLock = { state.bleUnlockAppLock = it; persistParamsImmediate() },
                            )
                        }
                        val pagesContent: @Composable () -> Unit = {
                        when (page) {
                            0 -> paramsPageContent()
                            1 -> {
                                val activeShortcutsTab = if (shortcutsTreeState.multiSelect) 0 else shortcutsTab
                                if (activeShortcutsTab == 0) {
                                    ShortcutsManagementPage(
                                        contentPadding = innerPadding,
                                        lazyListState = shortcutsListState,
                                        shortcuts = shortcuts,
                                        treeState = shortcutsTreeState,
                                        onOpenPreview = {
                                            subPage = 3
                                        },
                                        onShortcutToggle = { item, enabled ->
                                            val i = shortcuts.indexOfFirst { it.id == item.id }
                                            if (i >= 0) {
                                                val updated = item.copy().apply { this.enabled = enabled }
                                                shortcuts[i] = updated
                                            }
                                            persist()
                                        },
                                        onShortcutClick = { item ->
                                            requestEditBackTrigger = 0
                                            requestEditSaveTrigger = 0
                                            requestEditTestTrigger = 0
                                            editingItem = item.copy()
                                            isNewShortcut = false
                                            editingChildFolder = null
                                            editingChildReturnToEditor = false
                                            editingChildFolderIsNew = false
                                            subPage = 2
                                        },
                                        onChildClick = { parent, child ->
                                            // 从列表树形直接进入文件夹子项编辑（结束后返回列表）
                                            requestEditBackTrigger = 0
                                            requestEditSaveTrigger = 0
                                            requestEditTestTrigger = 0
                                            editingChildFolderIsNew = false
                                            editingChildReturnToEditor = false
                                            editingChildFolder = parent.copy()
                                            editingItem = child.copy()
                                            isNewShortcut = false
                                            subPage = 2
                                        },
                                        onAddShortcut = {
                                            showNewShortcutPresetDialog = true
                                        },
                                        onAddFromSystemShortcut = {
                                            showSystemShortcutPicker = true
                                        },
                                        onCreateFolder = {
                                            // 空白聚合文件夹 payload 必须为 "[]"，空串会被解析为默认项
                                            val folder = ShortcutItem(
                                                java.util.UUID.randomUUID().toString(),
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
                                            requestEditBackTrigger = 0
                                            requestEditSaveTrigger = 0
                                            requestEditTestTrigger = 0
                                            isNewShortcut = true
                                            editingChildFolder = null
                                            editingChildReturnToEditor = false
                                            editingChildFolderIsNew = false
                                            editingItem = folder
                                            subPage = 2
                                        },
                                        onShareToMarket = {
                                            openShortcutMarketUpload(
                                                shortcuts.map { it.copy() },
                                                fromMultiSelect = false,
                                            )
                                        },
                                        onShortcutsChanged = {
                                            persist()
                                        },
                                    )
                                } else {
                                    val needsBackupSuggestion =
                                        activeConfigProfileId.isEmpty() || activeSyncStatus.isModified()
                                    ShortcutMarketPage(
                                        contentPadding = innerPadding,
                                        lazyListState = shortcutMarketListState,
                                        marketState = shortcutMarketState,
                                        refreshTrigger = shortcutMarketRefreshTrigger,
                                        currentShortcutCount = shortcuts.size,
                                        needsBackupSuggestion = needsBackupSuggestion,
                                        topAppBarScrollBehavior = topAppBarScrollBehavior,
                                        onOpenUpload = {
                                            openShortcutMarketUpload(
                                                shortcuts.map { it.copy() },
                                                fromMultiSelect = false,
                                            )
                                        },
                                        onAuthorUpdated = ::refreshAllMarkets,
                                        onShortcutPackDeleted = ::refreshAllMarkets,
                                        onEnterSandboxPreview = ::enterShortcutPackSandboxPreview,
                                        onAppendItems = { summary, pickedItems, recordDownload ->
                                            appendMarketShortcuts(summary, pickedItems, recordDownload)
                                        },
                                        onImportAll = { summary, allItems, replaceExisting, backupCurrentFirst, recordDownload ->
                                            importMarketShortcutPackAll(
                                                summary = summary,
                                                rawItems = allItems,
                                                replaceExisting = replaceExisting,
                                                backupCurrentFirst = backupCurrentFirst,
                                                shouldRecordDownload = recordDownload,
                                            )
                                        },
                                    )
                                }
                            }
                            2 -> {
                                val currentLayoutLabel = state.currentLayoutLabel()
                                val currentMaterialLabel = state.currentMaterialLabel()
                                val activeProfilesTab = if (configProfileSelectionState.multiSelect) 0 else profilesTab
                                if (activeProfilesTab == 0) {
                                    ConfigProfilesPage(
                                        contentPadding = innerPadding,
                                        lazyListState = configProfilesListState,
                                        profiles = configProfiles,
                                        selectionState = configProfileSelectionState,
                                        activeProfileId = activeConfigProfileId,
                                        activeSyncStatus = activeSyncStatus,
                                        softGlassSupported = softGlassSupported,
                                        currentLayoutLabel = currentLayoutLabel,
                                        currentMaterialLabel = currentMaterialLabel,
                                        currentShortcutCount = shortcuts.size,
                                        pendingImportPreview = pendingImportPreview,
                                        onDismissImportPreview = { pendingImportPreview = null },
                                        onCreateProfile = ::createConfigProfile,
                                        onApplyProfile = ::applyConfigProfile,
                                        onSyncProfile = ::syncConfigProfile,
                                        onRequestPickImportFile = {
                                            flushPendingPersist()
                                            importProfilesLauncher.launch(
                                                arrayOf(
                                                    "application/json",
                                                    "text/plain",
                                                    "application/octet-stream",
                                                )
                                            )
                                        },
                                        onCommitImport = ::commitPendingImport,
                                        onRequestExport = ::requestExportProfiles,
                                        onMoveProfile = ::moveConfigProfile,
                                        onPersistProfileOrder = ::persistConfigProfileOrder,
                                        onCopyProfiles = ::copyConfigProfiles,
                                        onDeleteProfiles = ::deleteConfigProfiles,
                                        onRenameProfile = ::renameConfigProfile,
                                        onUploadToMarket = { profile -> openMarketUpload(profile?.id) },
                                    )
                                } else {
                                    val needsBackupSuggestion =
                                        activeConfigProfileId.isEmpty() || activeSyncStatus.isModified()
                                    ConfigMarketPage(
                                        contentPadding = innerPadding,
                                        lazyListState = configMarketListState,
                                        marketState = configMarketState,
                                        refreshTrigger = marketRefreshTrigger,
                                        softGlassSupported = softGlassSupported,
                                        topAppBarScrollBehavior = topAppBarScrollBehavior,
                                        currentShortcuts = shortcuts.toList(),
                                        existingProfileNames = configProfiles.map { it.name }.toSet(),
                                        localOffsetY = state.offsetY.toInt(),
                                        needsBackupSuggestion = needsBackupSuggestion,
                                        onOpenUpload = { openMarketUpload(null) },
                                        onAuthorUpdated = ::refreshAllMarkets,
                                        onShortcutPackDeleted = ::refreshAllMarkets,
                                        onEnterSandboxPreview = { preview ->
                                            flushPendingPersist()
                                            marketSandboxPreview = preview
                                            subPage = 3
                                        },
                                        onEnterShortcutSandboxPreview = ::enterShortcutPackSandboxPreview,
                                        onAppendShortcutItems = { summary, pickedItems, recordDownload ->
                                            appendMarketShortcuts(summary, pickedItems, recordDownload)
                                        },
                                        onImportAllShortcuts = { summary, allItems, replaceExisting, backupCurrentFirst, recordDownload ->
                                            importMarketShortcutPackAll(
                                                summary = summary,
                                                rawItems = allItems,
                                                replaceExisting = replaceExisting,
                                                backupCurrentFirst = backupCurrentFirst,
                                                shouldRecordDownload = recordDownload,
                                            )
                                        },
                                        onSaveToLibrary = { summary, rawJson, profileName, keepLocalOffsetY, applyImmediately, backupCurrentFirst, linkedShortcuts, linkedPackId ->
                                            saveMarketConfigToLibrary(
                                                summary = summary,
                                                rawConfigJson = rawJson,
                                                profileName = profileName,
                                                includeShortcuts = !linkedShortcuts.isNullOrEmpty(),
                                                keepLocalOffsetY = keepLocalOffsetY,
                                                applyImmediately = applyImmediately,
                                                backupCurrentFirst = backupCurrentFirst,
                                                shouldRecordDownload = false,
                                                exitSandboxOnApply = false,
                                                linkedShortcuts = linkedShortcuts,
                                                linkedShortcutPackId = linkedPackId,
                                            )
                                        },
                                        onApplyDirectly = { summary, rawJson, keepLocalOffsetY, backupCurrentFirst, linkedShortcuts, linkedPackId ->
                                            applyMarketConfigDirectly(
                                                summary = summary,
                                                rawConfigJson = rawJson,
                                                includeShortcuts = !linkedShortcuts.isNullOrEmpty(),
                                                keepLocalOffsetY = keepLocalOffsetY,
                                                backupCurrentFirst = backupCurrentFirst,
                                                shouldRecordDownload = false,
                                                linkedShortcuts = linkedShortcuts,
                                                linkedShortcutPackId = linkedPackId,
                                            )
                                        },
                                    )
                                }
                            }
                            3 -> {
                                if (fodIconsTab == 0) {
                                    FodIconSettingsPage(
                                        contentPadding = innerPadding,
                                        lazyListState = fodIconListState,
                                        state = state,
                                        onPersistImmediate = ::persistParamsImmediate,
                                        onPersistDebounced = ::persistParamsDebounced,
                                        libraryRevision = fodLibraryRevision,
                                        onShareAssetToMarket = { shareAssetId, shareLabel, slotIsAod ->
                                            flushPendingPersist()
                                            fodIconUploadInitialAssetId = shareAssetId
                                            fodIconUploadInitialAssetName = shareLabel
                                            fodIconUploadInitialSlotIsAod = slotIsAod
                                            showFodIconUploadDialog = true
                                        },
                                    )
                                } else {
                                    FodIconMarketPage(
                                        contentPadding = innerPadding,
                                        lazyListState = fodIconMarketListState,
                                        marketState = fodIconMarketState,
                                        refreshTrigger = fodIconMarketRefreshTrigger,
                                        topAppBarScrollBehavior = topAppBarScrollBehavior,
                                        onOpenUpload = {
                                            flushPendingPersist()
                                            fodIconUploadInitialAssetId = null
                                            fodIconUploadInitialAssetName = ""
                                            fodIconUploadInitialSlotIsAod = null
                                            showFodIconUploadDialog = true
                                        },
                                        onAuthorUpdated = ::refreshAllMarkets,
                                        onIconDeleted = { fodIconMarketRefreshTrigger++ },
                                        onApplyIcon = ::applyMarketFodIcon,
                                    )
                                }
                            }
                            else -> {
                                SettingsPage(
                                    contentPadding = innerPadding,
                                    lazyListState = settingsListState,
                                    safetyTick = safetyTick,
                                    onSafetyRefresh = { safetyTick++ },
                                    onOpenThemePage = { subPage = 1 },
                                    onOpenPermissionPage = { subPage = 4 },
                                    onOpenLaunchLogPage = { subPage = 7 },
                                    onResetDefaults = { showResetDefaultsDialog = true },
                                    onResetShortcuts = { showResetShortcutsDialog = true },
                                )
                            }
                        }
                        }
                        pagesContent()
                    }
                }
            }
        }

        PresetActionPickerDialog(
            show = showNewShortcutPresetDialog,
            onDismiss = { showNewShortcutPresetDialog = false },
            onSelect = { preset ->
                showNewShortcutPresetDialog = false
                requestEditBackTrigger = 0
                requestEditSaveTrigger = 0
                requestEditTestTrigger = 0
                editingItem = ShortcutItem(
                    UUID.randomUUID().toString(),
                    preset.title,
                    preset.subtitle,
                    preset.actionType,
                    preset.actionPayload,
                    preset.iconPackage,
                    preset.iconGlyph,
                    preset.tintColor,
                    true,
                    preset.glyphPadEnabled,
                    preset.glyphPadColor,
                    preset.glyphPadAlpha,
                ).apply {
                    userId = preset.userId
                    shellUseRoot = preset.shellUseRoot
                    if (this.actionType == ShortcutItem.ACTION_INTENT_URI) {
                        // 预设 payload 同步写入用户标记以兼容旧版 SystemUI
                        this.actionPayload = ShortcutItem.syncUserMarker(this.actionPayload, preset.userId)
                    }
                }
                editingChildFolder = null
                editingChildReturnToEditor = false
                editingChildFolderIsNew = false
                isNewShortcut = true
                subPage = 2
            },
        )

        SystemShortcutPickerDialog(
            show = showSystemShortcutPicker,
            onDismiss = { showSystemShortcutPicker = false },
            onPick = { entry, dedicatedIconBase64 ->
                showSystemShortcutPicker = false
                requestEditBackTrigger = 0
                requestEditSaveTrigger = 0
                requestEditTestTrigger = 0
                val spec = entry.toSpec()
                editingItem = ShortcutItem(
                    UUID.randomUUID().toString(),
                    entry.label,
                    entry.appName,
                    ShortcutItem.ACTION_SHORTCUT,
                    spec.toJson(),
                    dedicatedIconBase64 ?: entry.packageName,
                    "",
                    0xFFFFFFFF.toInt(),
                    true,
                    false,
                    0xFF2A82E4.toInt(),
                    ShortcutItem.DEFAULT_GLYPH_PAD_ALPHA,
                ).apply {
                    userId = entry.userId
                }
                editingChildFolder = null
                editingChildReturnToEditor = false
                editingChildFolderIsNew = false
                isNewShortcut = true
                subPage = 2
            },
        )

        // 恢复默认参数确认弹窗（置于 HyperOpenTheme 内以跟随深浅色）
        AppConfirmDialog(
            show = showResetDefaultsDialog,
            title = "恢复默认参数？",
            message = "将重置全部外观、几何、物理、震动与等待时间等参数为出厂默认值，但保留当前配置的快捷项目。确定继续吗？",
            dismissText = "取消",
            confirmText = "恢复默认",
            onDismiss = { showResetDefaultsDialog = false },
            onConfirm = {
                showResetDefaultsDialog = false
                resetDefaults()
                Toast.makeText(ctx, "已恢复默认参数", Toast.LENGTH_SHORT).show()
            },
        )

        // 恢复预设快捷项目确认弹窗
        AppConfirmDialog(
            show = showResetShortcutsDialog,
            title = "恢复预设快捷项目？",
            message = "将重置快捷项目列表为系统初始预设，您自定义添加或修改的快捷方式将被替换。其他外观与物理参数保持不变。此操作不可撤销，确定继续吗？",
            dismissText = "取消",
            confirmText = "恢复预设",
            onDismiss = { showResetShortcutsDialog = false },
            onConfirm = {
                showResetShortcutsDialog = false
                shortcuts.clear()
                shortcuts.addAll(HyperOpenConfig.getDefaultShortcuts())
                shortcutsTreeState.interactionState.clearSelection()
                persist()
                Toast.makeText(ctx, "已恢复预设快捷项目", Toast.LENGTH_SHORT).show()
            },
        )

        // 退出排版预览保存确认弹窗
        AppConfirmDialog(
            show = showLayoutSaveDialog,
            title = "保存排版修改？",
            message = "当前图标的排版（位置与顺序）尚未保存，退出前是否保存？",
            dismissText = "放弃修改",
            confirmText = "保存并退出",
            onDismiss = { showLayoutSaveDialog = false },
            onDismissButtonClick = {
                showLayoutSaveDialog = false
                previewViewRef?.discardLayoutChanges()
                subPage = 0
            },
            onConfirm = {
                showLayoutSaveDialog = false
                previewViewRef?.commitLayoutChanges()
                subPage = 0
            },
        )

        ConfigMarketUploadDialog(
            show = showMarketUploadDialog,
            profiles = configProfiles,
            initialTargetProfileId = marketUploadInitialProfileId,
            onDismiss = { showMarketUploadDialog = false },
            onShortcutPackSideUploaded = { shortcutMarketRefreshTrigger++ },
            onUploaded = { outcome ->
                showMarketUploadDialog = false
                marketRefreshTrigger++
                if (outcome.linkedShortcutPackId != null || outcome.authorUpdated) {
                    shortcutMarketRefreshTrigger++
                }
                val msg = when {
                    outcome.linkedShortcutPackId == null ->
                        "上传成功，外观配置已直接上架配置市场"
                    outcome.linkedShortcutPackReused ->
                        "外观配置已直接上架；已自动复用快捷市场中的相同快捷包并关联"
                    outcome.linkedShortcutPackStatus == "pending" ->
                        "外观配置已直接上架；配套快捷包已提交审核，过审后配置详情将亮出关联入口"
                    else ->
                        "外观配置与配套快捷包均已直接上架并关联"
                }
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            },
        )

        val (activeSandboxImportReq, showSandboxImportDialog, finishSandboxImportDialog) =
            rememberAnimatedOverlayTarget(pendingSandboxImportRequest)
        activeSandboxImportReq?.let { req ->
            val needsBackupSuggestion = activeConfigProfileId.isEmpty() || activeSyncStatus.isModified()
            ConfigMarketImportDialog(
                show = showSandboxImportDialog,
                request = req,
                existingProfileNames = configProfiles.map { it.name }.toSet(),
                localOffsetY = state.offsetY.toInt(),
                softGlassSupported = softGlassSupported,
                needsBackupSuggestion = needsBackupSuggestion,
                onDismiss = { pendingSandboxImportRequest = null },
                onDismissFinished = finishSandboxImportDialog,
                onLinkedPackUnavailable = ::refreshAllMarkets,
                onConfirmSaveToLibrary = { profileName, keepLocalOffsetY, applyImmediately, backupCurrentFirst, linkedShortcuts, linkedPackId ->
                    pendingSandboxImportRequest = null
                    saveMarketConfigToLibrary(
                        summary = req.summary,
                        rawConfigJson = req.rawConfigJson,
                        profileName = profileName,
                        includeShortcuts = !linkedShortcuts.isNullOrEmpty(),
                        keepLocalOffsetY = keepLocalOffsetY,
                        applyImmediately = applyImmediately,
                        backupCurrentFirst = backupCurrentFirst,
                        shouldRecordDownload = true,
                        exitSandboxOnApply = true,
                        linkedShortcuts = linkedShortcuts,
                        linkedShortcutPackId = linkedPackId,
                    )
                },
                onConfirmApplyDirectly = { keepLocalOffsetY, backupCurrentFirst, linkedShortcuts, linkedPackId ->
                    pendingSandboxImportRequest = null
                    applyMarketConfigDirectly(
                        summary = req.summary,
                        rawConfigJson = req.rawConfigJson,
                        includeShortcuts = !linkedShortcuts.isNullOrEmpty(),
                        keepLocalOffsetY = keepLocalOffsetY,
                        backupCurrentFirst = backupCurrentFirst,
                        shouldRecordDownload = true,
                        linkedShortcuts = linkedShortcuts,
                        linkedShortcutPackId = linkedPackId,
                        onApplied = {
                            marketSandboxPreview = null
                            subPage = 0
                        },
                    )
                },
            )
        }

        ShortcutMarketUploadDialog(
            show = showShortcutMarketUploadDialog,
            sourceShortcuts = shortcutUploadSourceItems,
            allLocalShortcuts = shortcuts.map { it.copy() },
            isSelectionMode = shortcutUploadFromMultiSelect,
            onDismiss = { showShortcutMarketUploadDialog = false },
            onUploaded = { result, authorUpdated ->
                showShortcutMarketUploadDialog = false
                shortcutMarketRefreshTrigger++
                if (authorUpdated) {
                    marketRefreshTrigger++
                }
                if (shortcutUploadFromMultiSelect) {
                    shortcutsTreeState.interactionState.clearSelection()
                }
                val targetNoun = if (result.shortcutPackItem?.isSingleShortcut == true) {
                    "单个快捷方式"
                } else {
                    "快捷包"
                }
                val msg = if (result.isPendingReview) {
                    "${targetNoun}已提交审核（含高危动作或自定义图片），审核通过后将自动上架快捷市场"
                } else {
                    "${targetNoun}上传成功，已直接上架快捷市场"
                }
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            },
        )

        val (activeSandboxShortcutImport, showSandboxShortcutImportDialog, finishSandboxShortcutImportDialog) =
            rememberAnimatedOverlayTarget(pendingSandboxShortcutImport)
        activeSandboxShortcutImport?.let { (packSummary, packItems) ->
            val needsBackupSuggestion = activeConfigProfileId.isEmpty() || activeSyncStatus.isModified()
            ShortcutPackImportAllDialog(
                show = showSandboxShortcutImportDialog,
                summary = packSummary,
                items = packItems,
                currentShortcutCount = shortcuts.size,
                needsBackupSuggestion = needsBackupSuggestion,
                onDismiss = { pendingSandboxShortcutImport = null },
                onDismissFinished = finishSandboxShortcutImportDialog,
                onConfirm = { replaceExisting, backupCurrentFirst ->
                    pendingSandboxShortcutImport = null
                    importMarketShortcutPackAll(
                        summary = packSummary,
                        rawItems = packItems,
                        replaceExisting = replaceExisting,
                        backupCurrentFirst = backupCurrentFirst,
                        shouldRecordDownload = true,
                        onCompleted = {
                            marketSandboxPreview = null
                            subPage = 0
                        },
                    )
                },
            )
        }

        FodIconMarketUploadDialog(
            show = showFodIconUploadDialog,
            state = state,
            initialSlotIsAod = fodIconUploadInitialSlotIsAod,
            initialAssetId = fodIconUploadInitialAssetId,
            initialAssetName = fodIconUploadInitialAssetName,
            onDismiss = { showFodIconUploadDialog = false },
            onUploaded = { fodIconMarketRefreshTrigger++ },
        )

    }
}
}
