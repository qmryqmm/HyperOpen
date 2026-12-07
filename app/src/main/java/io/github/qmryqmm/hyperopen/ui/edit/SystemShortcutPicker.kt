package io.github.qmryqmm.hyperopen.ui.edit

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Base64
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.qmryqmm.hyperopen.model.SystemShortcutSpec
import io.github.qmryqmm.hyperopen.ui.components.MiuixBottomSheetHost
import io.github.qmryqmm.hyperopen.ui.components.MiuixLoadingRow
import io.github.qmryqmm.hyperopen.ui.components.toComposeImageBitmap
import io.github.qmryqmm.hyperopen.util.AndroidUserHelper
import io.github.qmryqmm.hyperopen.util.SystemShortcutAbxReader
import io.github.qmryqmm.hyperopen.util.SystemShortcutBridge
import io.github.qmryqmm.hyperopen.view.IconGlyphFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ExpandLess
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayOutputStream

data class SystemShortcutEntry(
    val packageName: String,
    val shortcutId: String,
    val label: String,
    val longLabel: String,
    val appName: String,
    val userId: Int,
    val userLabel: String,
    val kind: String,
    val isPinned: Boolean,
    val isDynamic: Boolean,
    val isManifest: Boolean,
    val rank: Int,
    val iconResId: Int,
    val hasBitmapIcon: Boolean,
    val bitmapPath: String,
) {
    val uniqueKey: String get() = "$userId:$packageName:$shortcutId"

    fun kindTagLabel(): String = when {
        isPinned -> "桌面固定"
        isDynamic -> "动态"
        isManifest -> "静态"
        else -> "快捷方式"
    }

    fun toSpec(): SystemShortcutSpec = SystemShortcutSpec(packageName, shortcutId, label, kind)
}

private data class AppShortcutGroup(
    val key: String,
    val packageName: String,
    val appName: String,
    val userId: Int,
    val userLabel: String,
    val shortcuts: List<SystemShortcutEntry>,
    val pinnedCount: Int,
)

private data class SystemShortcutLoadResult(
    val entries: List<SystemShortcutEntry>,
    val source: String,
    val error: String,
)

/**
 * 进程内系统快捷方式查询与图标缓存仓库：
 * 优先走 SystemUI 代理通道，不可用时自动回退 Root ABX 解析，图标按需懒加载并缓存。
 */
private object SystemShortcutRepository {
    private const val CACHE_TTL_MS = 30_000L
    private const val THUMB_PX = 96
    private const val EXPORT_MAX_PX = 128
    private const val EXPORT_FALLBACK_PX = 96
    private const val MAX_EXPORT_BYTES = 48 * 1024

    private val lock = Any()

    @Volatile
    private var cachedResult: SystemShortcutLoadResult? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    private val shortcutIconCache = object : LruCache<String, ImageBitmap>(180) {}
    private val appIconCache = object : LruCache<String, ImageBitmap>(120) {}

    fun getCachedIfFresh(): SystemShortcutLoadResult? {
        val res = cachedResult ?: return null
        if (System.currentTimeMillis() - cachedAtMs > CACHE_TTL_MS) return null
        return res
    }

    fun loadAllShortcuts(ctx: Context, forceRefresh: Boolean): SystemShortcutLoadResult {
        if (!forceRefresh) {
            getCachedIfFresh()?.let { return it }
        }

        var query = SystemShortcutBridge.queryViaSystemUi(ctx, 2500L)
        if (!query.reachedSystemUi || !query.hasPermission) {
            val users = AndroidUserHelper.loadDeviceUsersWithRootEnrich(ctx)
                .map { it.id }
                .ifEmpty { listOf(0) }
            val rootRes = SystemShortcutAbxReader.queryViaRoot(ctx, users)
            if (rootRes.hasPermission || rootRes.items.isNotEmpty()) {
                query = rootRes
            } else if (!query.reachedSystemUi && rootRes.error.isNotBlank()) {
                query = SystemShortcutBridge.QueryResult(
                    false,
                    false,
                    emptyList(),
                    "未连接到 SystemUI 且 Root 读取失败（${rootRes.error}）",
                    "",
                )
            }
        } else if (query.items.none { it.isPinned }) {
            val users = AndroidUserHelper.loadDeviceUsersWithRootEnrich(ctx)
                .map { it.id }
                .ifEmpty { listOf(0) }
            val rootRes = SystemShortcutAbxReader.queryViaRoot(ctx, users)
            val merged = ArrayList(query.items)
            if (SystemShortcutBridge.mergePinnedShortcuts(merged, rootRes.items)) {
                query = SystemShortcutBridge.QueryResult(true, true, merged, "", "systemui+root")
            }
        }

        val pm = ctx.packageManager
        val appNameCache = HashMap<String, String>()
        val dedup = LinkedHashMap<String, SystemShortcutEntry>()

        for (meta in query.items) {
            val pkg = meta.packageName.trim()
            val sid = meta.shortcutId.trim()
            if (pkg.isEmpty() || sid.isEmpty()) continue
            val uid = meta.userId.coerceAtLeast(0)
            val appKey = "$uid:$pkg"
            val appName = appNameCache.getOrPut(appKey) { resolveAppName(ctx, pm, pkg, uid) }
            val userLabel = when {
                uid == 999 -> "应用双开 999"
                uid > 0 -> "工作资料 $uid"
                else -> ""
            }
            val label = meta.shortLabel.ifBlank { meta.longLabel }.ifBlank { sid }
            val kind = when {
                meta.isPinned -> SystemShortcutSpec.KIND_PINNED
                meta.isDynamic -> SystemShortcutSpec.KIND_DYNAMIC
                meta.isManifest -> SystemShortcutSpec.KIND_MANIFEST
                else -> SystemShortcutSpec.KIND_UNKNOWN
            }

            val entry = SystemShortcutEntry(
                packageName = pkg,
                shortcutId = sid,
                label = label,
                longLabel = meta.longLabel,
                appName = appName,
                userId = uid,
                userLabel = userLabel,
                kind = kind,
                isPinned = meta.isPinned,
                isDynamic = meta.isDynamic,
                isManifest = meta.isManifest,
                rank = meta.rank,
                iconResId = meta.iconResId,
                hasBitmapIcon = meta.hasBitmapIcon,
                bitmapPath = meta.bitmapPath,
            )
            val existing = dedup[entry.uniqueKey]
            if (existing == null || (entry.isPinned && !existing.isPinned)) {
                dedup[entry.uniqueKey] = entry
            }
        }

        val sortedEntries = dedup.values.sortedWith(
            compareBy<SystemShortcutEntry>(
                { !it.isPinned },
                { it.rank },
                { it.label.lowercase() },
                { it.shortcutId },
            )
        )
        val result = SystemShortcutLoadResult(
            entries = sortedEntries,
            source = query.source,
            error = query.error,
        )
        if (sortedEntries.isNotEmpty() || query.hasPermission) {
            synchronized(lock) {
                cachedResult = result
                cachedAtMs = System.currentTimeMillis()
            }
        }
        return result
    }

    fun getCachedShortcutThumb(entry: SystemShortcutEntry): ImageBitmap? {
        synchronized(shortcutIconCache) {
            return shortcutIconCache.get(entry.uniqueKey)
        }
    }

    fun loadShortcutIconThumb(ctx: Context, entry: SystemShortcutEntry): ImageBitmap? {
        getCachedShortcutThumb(entry)?.let { return it }

        val dedicated = loadDedicatedIconBitmap(ctx, entry, THUMB_PX)
        val bmp = dedicated ?: loadAppIconBitmap(ctx, entry.packageName, entry.userId, THUMB_PX)
        if (bmp == null) return null
        val img = bmp.toComposeImageBitmap()
        synchronized(shortcutIconCache) {
            shortcutIconCache.put(entry.uniqueKey, img)
        }
        return img
    }

    fun getCachedAppThumb(packageName: String, userId: Int): ImageBitmap? {
        val key = "$userId:$packageName"
        synchronized(appIconCache) {
            return appIconCache.get(key)
        }
    }

    fun loadAppThumb(ctx: Context, packageName: String, userId: Int): ImageBitmap? {
        getCachedAppThumb(packageName, userId)?.let { return it }
        val bmp = loadAppIconBitmap(ctx, packageName, userId, THUMB_PX) ?: return null
        val img = bmp.toComposeImageBitmap()
        val key = "$userId:$packageName"
        synchronized(appIconCache) {
            appIconCache.put(key, img)
        }
        return img
    }

    /** 仅当系统快捷方式本身拥有专属资源/位图图标时导出为 Base64 PNG，否则返回 null 沿用应用图标。 */
    fun exportDedicatedIconAsBase64(ctx: Context, entry: SystemShortcutEntry): String? {
        if (entry.iconResId == 0 && !entry.hasBitmapIcon) {
            return null
        }
        var bmp = loadDedicatedIconBitmap(ctx, entry, EXPORT_MAX_PX) ?: return null
        return try {
            var png = compressPng(bmp)
            if (png != null && png.size > MAX_EXPORT_BYTES) {
                val smaller = Bitmap.createScaledBitmap(bmp, EXPORT_FALLBACK_PX, EXPORT_FALLBACK_PX, true)
                if (smaller !== bmp) {
                    bmp.recycle()
                    bmp = smaller
                }
                png = compressPng(bmp)
            }
            if (png != null && png.isNotEmpty() && png.size <= MAX_EXPORT_BYTES) {
                IconGlyphFactory.CUSTOM_IMAGE_PREFIX + Base64.encodeToString(png, Base64.NO_WRAP)
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    private fun loadDedicatedIconBitmap(ctx: Context, entry: SystemShortcutEntry, maxEdgePx: Int): Bitmap? {
        if (entry.iconResId != 0) {
            try {
                val res = ctx.packageManager.getResourcesForApplication(entry.packageName)
                val drawable = res.getDrawable(entry.iconResId, null)
                if (drawable != null) {
                    return renderDrawableToBitmap(drawable, maxEdgePx)
                }
            } catch (_: Throwable) {
            }
        }
        if (entry.hasBitmapIcon) {
            val bytes = SystemShortcutBridge.fetchShortcutIconViaSystemUi(
                ctx, entry.packageName, entry.shortcutId, entry.userId, 1500L,
            ) ?: SystemShortcutAbxReader.readBitmapIconViaRoot(entry.bitmapPath)
            if (bytes != null && bytes.isNotEmpty()) {
                val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (raw != null) {
                    return scaleDownIfNeeded(raw, maxEdgePx)
                }
            }
        }
        return null
    }

    private fun loadAppIconBitmap(ctx: Context, packageName: String, userId: Int, sizePx: Int): Bitmap? {
        return try {
            var drawable: Drawable? = null
            if (userId > 0) {
                val handle = AndroidUserHelper.resolveProfileHandle(ctx, userId)
                val la = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                if (handle != null && la != null) {
                    drawable = try {
                        la.getActivityList(packageName, handle)?.firstOrNull()?.getBadgedIcon(0)
                    } catch (_: Throwable) {
                        null
                    }
                }
            }
            if (drawable == null) {
                drawable = ctx.packageManager.getApplicationIcon(packageName)
            }
            renderDrawableToBitmap(drawable, sizePx)
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveAppName(ctx: Context, pm: PackageManager, pkg: String, userId: Int): String {
        try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }
            val label = info.loadLabel(pm).toString().trim()
            if (label.isNotEmpty()) return label
        } catch (_: Throwable) {
        }
        if (userId > 0) {
            try {
                val handle = AndroidUserHelper.resolveProfileHandle(ctx, userId)
                val la = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                if (handle != null && la != null) {
                    val label = la.getActivityList(pkg, handle)?.firstOrNull()?.label?.toString()?.trim()
                    if (!label.isNullOrEmpty()) return label
                }
            } catch (_: Throwable) {
            }
        }
        return pkg
    }

    private fun renderDrawableToBitmap(drawable: Drawable, targetPx: Int): Bitmap? {
        return try {
            if (drawable is BitmapDrawable) {
                val raw = drawable.bitmap
                if (raw != null && !raw.isRecycled && raw.width > 0 && raw.height > 0) {
                    return scaleDownIfNeeded(raw.copy(Bitmap.Config.ARGB_8888, false), targetPx)
                }
            }
            val bmp = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, targetPx, targetPx)
            drawable.draw(canvas)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    private fun scaleDownIfNeeded(raw: Bitmap, maxEdgePx: Int): Bitmap {
        val w = raw.width
        val h = raw.height
        if (w <= maxEdgePx && h <= maxEdgePx) return raw
        val scale = minOf(maxEdgePx.toFloat() / w, maxEdgePx.toFloat() / h)
        val tw = maxOf(1, Math.round(w * scale))
        val th = maxOf(1, Math.round(h * scale))
        val scaled = Bitmap.createScaledBitmap(raw, tw, th, true)
        if (scaled !== raw) raw.recycle()
        return scaled
    }

    private fun compressPng(bmp: Bitmap): ByteArray? {
        return try {
            val bos = ByteArrayOutputStream()
            if (bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)) bos.toByteArray() else null
        } catch (_: Throwable) {
            null
        }
    }
}

@Composable
private fun GroupAppThumb(packageName: String, appName: String, userId: Int) {
    val ctx = LocalContext.current
    var thumb by remember(packageName, userId) {
        mutableStateOf(SystemShortcutRepository.getCachedAppThumb(packageName, userId))
    }
    LaunchedEffect(packageName, userId) {
        if (thumb == null) {
            thumb = withContext(Dispatchers.IO) {
                SystemShortcutRepository.loadAppThumb(ctx, packageName, userId)
            }
        }
    }
    val cur = thumb
    if (cur != null) {
        Image(
            painter = remember(cur) { BitmapPainter(cur) },
            contentDescription = appName,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MiuixTheme.colorScheme.surfaceVariant),
        )
    }
}

@Composable
private fun ShortcutItemThumb(entry: SystemShortcutEntry) {
    val ctx = LocalContext.current
    var thumb by remember(entry.uniqueKey) {
        mutableStateOf(SystemShortcutRepository.getCachedShortcutThumb(entry))
    }
    LaunchedEffect(entry.uniqueKey) {
        if (thumb == null) {
            thumb = withContext(Dispatchers.IO) {
                SystemShortcutRepository.loadShortcutIconThumb(ctx, entry)
            }
        }
    }
    val cur = thumb
    if (cur != null) {
        Image(
            painter = remember(cur) { BitmapPainter(cur) },
            contentDescription = entry.label,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MiuixTheme.colorScheme.surfaceVariant),
        )
    }
}

/**
 * 系统快捷方式选择弹窗：
 * 按应用折叠分组展示全系统已固定与长按快捷方式，支持主空间/双开筛选、搜索与专属图标导入。
 */
@Composable
fun SystemShortcutPickerDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onPick: (entry: SystemShortcutEntry, dedicatedIconBase64: String?) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var loadState by remember { mutableStateOf(SystemShortcutRepository.getCachedIfFresh()) }
    var isLoading by remember { mutableStateOf(loadState == null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var filterTab by remember { mutableIntStateOf(0) } // 0=全部, 1=桌面固定, 2=应用长按, 3=双开/分身
    var importDedicatedIcon by remember { mutableStateOf(true) }
    var pickingKey by remember { mutableStateOf<String?>(null) }
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(show, refreshTick) {
        if (!show) return@LaunchedEffect
        val force = refreshTick > 0
        if (force || loadState == null) {
            isLoading = true
            val res = withContext(Dispatchers.IO) {
                SystemShortcutRepository.loadAllShortcuts(ctx, forceRefresh = force)
            }
            loadState = res
            isLoading = false
        }
    }

    val allEntries = loadState?.entries.orEmpty()
    val pinnedCountTotal = remember(allEntries) { allEntries.count { it.isPinned } }
    val secondaryEntries = remember(allEntries) { allEntries.filter { it.userId > 0 } }
    val hasSecondary = secondaryEntries.isNotEmpty()

    val tabs = remember(allEntries.size, pinnedCountTotal, secondaryEntries.size, hasSecondary) {
        buildList {
            add("全部 (${allEntries.size})")
            add("桌面固定 ($pinnedCountTotal)")
            add("应用长按 (${allEntries.size - pinnedCountTotal})")
            if (hasSecondary) {
                add("双开/分身 (${secondaryEntries.size})")
            }
        }
    }
    val activeTab = filterTab.coerceIn(0, tabs.lastIndex)

    val groupedList = remember(allEntries, activeTab, searchQuery) {
        val tabFiltered = when (activeTab) {
            1 -> allEntries.filter { it.isPinned }
            2 -> allEntries.filter { !it.isPinned }
            3 -> allEntries.filter { it.userId > 0 }
            else -> allEntries
        }
        val q = searchQuery.trim()
        val matched = if (q.isEmpty()) {
            tabFiltered
        } else {
            tabFiltered.filter { e ->
                e.appName.contains(q, ignoreCase = true) ||
                    e.packageName.contains(q, ignoreCase = true) ||
                    e.label.contains(q, ignoreCase = true) ||
                    e.longLabel.contains(q, ignoreCase = true) ||
                    e.shortcutId.contains(q, ignoreCase = true) ||
                    e.userLabel.contains(q, ignoreCase = true)
            }
        }
        val byGroup = LinkedHashMap<String, MutableList<SystemShortcutEntry>>()
        for (e in matched) {
            val gKey = "${e.userId}:${e.packageName}"
            byGroup.getOrPut(gKey) { ArrayList() }.add(e)
        }
        byGroup.entries.map { (gKey, items) ->
            val first = items[0]
            AppShortcutGroup(
                key = gKey,
                packageName = first.packageName,
                appName = first.appName,
                userId = first.userId,
                userLabel = first.userLabel,
                shortcuts = items,
                pinnedCount = items.count { it.isPinned },
            )
        }.sortedWith(
            compareBy<AppShortcutGroup>(
                { it.pinnedCount == 0 },
                { it.appName.lowercase() },
                { it.userId },
                { it.packageName },
            )
        )
    }

    val autoExpandAll = searchQuery.isNotBlank() || (activeTab == 1 && groupedList.size <= 8)

    MiuixBottomSheetHost(
        show = show,
        title = "系统快捷方式",
        endAction = {
            IconButton(
                onClick = {
                    if (!isLoading) refreshTick++
                },
            ) {
                Icon(
                    imageVector = MiuixIcons.Refresh,
                    contentDescription = "刷新系统快捷方式",
                    tint = MiuixTheme.colorScheme.onBackground,
                )
            }
        },
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
        ) {
            val sourceDesc = when (loadState?.source) {
                "systemui" -> "通过 SystemUI 原生通道读取 · 共 ${allEntries.size} 项（${groupedList.size} 个应用）"
                "systemui+root" -> "通过 SystemUI + Root 补充桌面固定读取 · 共 ${allEntries.size} 项（${groupedList.size} 个应用）"
                "root_abx" -> "通过 Root ABX 解析读取 · 共 ${allEntries.size} 项（${groupedList.size} 个应用）"
                else -> "按应用分类浏览系统已固定与长按快捷方式"
            }
            Text(
                text = sourceDesc,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(bottom = 8.dp),
            )

            TabRow(
                tabs = tabs,
                selectedTabIndex = activeTab,
                onTabSelected = { filterTab = it },
                colors = TabRowDefaults.tabRowColors(backgroundColor = Color.Transparent),
                modifier = Modifier.padding(bottom = 10.dp),
            )

            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = "搜索应用名、快捷方式名、包名或 ID...",
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "同时导入快捷方式专属图标",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "存在独立图标时自动保存为高清小图，无独立图标时回退应用图标",
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = importDedicatedIcon,
                    onCheckedChange = { importDedicatedIcon = it },
                )
            }

            Spacer(Modifier.height(6.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MiuixLoadingRow("正在读取系统快捷方式...")
                }
            } else if (groupedList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val hintText = if (allEntries.isEmpty()) {
                            loadState?.error?.takeIf { it.isNotBlank() }?.let {
                                "未读取到系统快捷方式（$it）。\n请先在「设置」中重启系统界面使模块生效，或授予 Root 权限后刷新。"
                            } ?: "未读取到系统快捷方式。\n请先在「设置」中重启系统界面使模块生效，或授予 Root 权限后点击右上角刷新。"
                        } else {
                            "当前筛选或搜索条件下无匹配快捷方式"
                        }
                        Text(
                            text = hintText,
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        if (allEntries.isEmpty()) {
                            TextButton(
                                text = "重新读取",
                                onClick = { refreshTick++ },
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        count = groupedList.size,
                        key = { groupedList[it].key },
                    ) { idx ->
                        val group = groupedList[idx]
                        val isExpanded = autoExpandAll || (expandedGroups[group.key] == true)
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            expandedGroups[group.key] = !isExpanded
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    GroupAppThumb(
                                        packageName = group.packageName,
                                        appName = group.appName,
                                        userId = group.userId,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = group.appName,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MiuixTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (group.userId > 0 && group.userLabel.isNotBlank()) {
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = group.userLabel,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Color(0xFFFF6900),
                                                    modifier = Modifier
                                                        .background(
                                                            Color(0xFFFF6900).copy(alpha = 0.14f),
                                                            RoundedCornerShape(4.dp),
                                                        )
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                            if (group.pinnedCount > 0) {
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = "固定 ${group.pinnedCount}",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MiuixTheme.colorScheme.primary,
                                                    modifier = Modifier
                                                        .background(
                                                            MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                                                            RoundedCornerShape(4.dp),
                                                        )
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = "${group.packageName} · ${group.shortcuts.size} 项",
                                            fontSize = 11.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        imageVector = if (isExpanded) MiuixIcons.ExpandLess else MiuixIcons.ExpandMore,
                                        contentDescription = if (isExpanded) "收起" else "展开",
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }

                                if (isExpanded) {
                                    group.shortcuts.forEach { entry ->
                                        HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp))
                                        val isPickingThis = pickingKey == entry.uniqueKey
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(enabled = pickingKey == null) {
                                                    if (!importDedicatedIcon) {
                                                        onPick(entry, null)
                                                    } else {
                                                        pickingKey = entry.uniqueKey
                                                        scope.launch {
                                                            val b64 = withContext(Dispatchers.IO) {
                                                                SystemShortcutRepository.exportDedicatedIconAsBase64(ctx, entry)
                                                            }
                                                            pickingKey = null
                                                            onPick(entry, b64)
                                                        }
                                                    }
                                                }
                                                .padding(start = 24.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            ShortcutItemThumb(entry)
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        text = entry.label,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MiuixTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    val tagBg = if (entry.isPinned) {
                                                        MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                                                    } else {
                                                        MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                                    }
                                                    val tagColor = if (entry.isPinned) {
                                                        MiuixTheme.colorScheme.primary
                                                    } else {
                                                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                    }
                                                    Text(
                                                        text = entry.kindTagLabel(),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = tagColor,
                                                        modifier = Modifier
                                                            .background(tagBg, RoundedCornerShape(4.dp))
                                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                }
                                                Text(
                                                    text = "ID: ${entry.shortcutId}",
                                                    fontSize = 11.sp,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = if (isPickingThis) "导入中" else "选用",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MiuixTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
