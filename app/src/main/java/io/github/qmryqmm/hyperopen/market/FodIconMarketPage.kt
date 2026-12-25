package io.github.qmryqmm.hyperopen.market

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.qmryqmm.hyperopen.ui.components.APP_PULL_TO_REFRESH_TEXTS
import io.github.qmryqmm.hyperopen.ui.components.MiuixLoadingRow
import io.github.qmryqmm.hyperopen.ui.components.rememberAnimatedOverlayTarget
import io.github.qmryqmm.hyperopen.util.GifFrameDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.min

/** 指纹图标市场页面状态持有者。 */
class FodIconMarketState {
    val items = mutableStateListOf<MarketFodIconSummary>()
    var pagination by mutableStateOf<MarketPagination?>(null)
    var searchQuery by mutableStateOf("")
    var appliedQuery by mutableStateOf("")
    var animatedFilter by mutableStateOf<Boolean?>(null)
    var sortOption by mutableStateOf("latest")
    var isLoading by mutableStateOf(false)
    var isLoadingMore by mutableStateOf(false)
    var errorMessage by mutableStateOf<String?>(null)
    var loadMoreError by mutableStateOf<String?>(null)
    var hasLoadedOnce by mutableStateOf(false)
    var handledRefreshTrigger by mutableIntStateOf(0)
    var requestGeneration by mutableIntStateOf(0)
}

@Composable
fun rememberFodIconMarketState(): FodIconMarketState = remember { FodIconMarketState() }

/** 指纹图标市场主页面：双列 OLED 缩略图浏览、筛选搜索、分页加载及详情下载弹窗。 */
@Composable
fun FodIconMarketPage(
    contentPadding: PaddingValues,
    lazyListState: LazyListState,
    marketState: FodIconMarketState,
    refreshTrigger: Int,
    topAppBarScrollBehavior: ScrollBehavior? = null,
    onOpenUpload: () -> Unit,
    onAuthorUpdated: () -> Unit,
    onIconDeleted: () -> Unit,
    onApplyIcon: (
        summary: MarketFodIconSummary,
        bytes: ByteArray,
        target: FodApplyTarget,
        applyRecParams: Boolean,
    ) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var showServerSettings by remember { mutableStateOf(false) }
    var selectedItem by remember { mutableStateOf<MarketFodIconSummary?>(null) }
    val localAuthorId = MarketSettings.getAuthorId(ctx)
    fun isOwnedLocally(item: MarketFodIconSummary): Boolean {
        return (localAuthorId != null && item.authorId == localAuthorId) ||
            MarketSettings.hasManageToken(ctx, MarketSettings.KIND_FOD_ICON, item.id)
    }

    fun loadFirstPage(queryOverride: String = marketState.searchQuery.trim()) {
        val gen = ++marketState.requestGeneration
        marketState.appliedQuery = queryOverride
        marketState.isLoading = true
        marketState.isLoadingMore = false
        marketState.errorMessage = null
        marketState.loadMoreError = null
        scope.launch {
            val res = runCatching {
                MarketApiClient.listFodIcons(
                    ctx = ctx,
                    query = queryOverride,
                    animated = marketState.animatedFilter,
                    sort = marketState.sortOption,
                    page = 1,
                    pageSize = 20,
                )
            }
            if (gen != marketState.requestGeneration) return@launch
            marketState.isLoading = false
            marketState.hasLoadedOnce = true
            res.onSuccess { pageRes ->
                marketState.items.clear()
                marketState.items.addAll(pageRes.items)
                marketState.pagination = pageRes.pagination
                marketState.errorMessage = null
            }.onFailure { err ->
                marketState.errorMessage = err.message ?: "加载指纹图标市场失败"
            }
        }
    }

    fun loadNextPage() {
        val cur = marketState.pagination ?: return
        if (!cur.hasMore || marketState.isLoading || marketState.isLoadingMore) return
        val gen = marketState.requestGeneration
        marketState.isLoadingMore = true
        marketState.loadMoreError = null
        scope.launch {
            val res = runCatching {
                MarketApiClient.listFodIcons(
                    ctx = ctx,
                    query = marketState.appliedQuery,
                    animated = marketState.animatedFilter,
                    sort = marketState.sortOption,
                    page = cur.page + 1,
                    pageSize = cur.pageSize,
                )
            }
            if (gen != marketState.requestGeneration) return@launch
            marketState.isLoadingMore = false
            res.onSuccess { pageRes ->
                val existing = marketState.items.map { it.id }.toHashSet()
                pageRes.items.forEach { if (existing.add(it.id)) marketState.items.add(it) }
                marketState.pagination = pageRes.pagination
            }.onFailure { err ->
                marketState.loadMoreError = err.message ?: "加载更多失败"
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!marketState.hasLoadedOnce && !marketState.isLoading) {
            loadFirstPage()
        }
    }
    LaunchedEffect(refreshTrigger) {
        if (refreshTrigger > marketState.handledRefreshTrigger) {
            marketState.handledRefreshTrigger = refreshTrigger
            loadFirstPage()
        }
    }
    LaunchedEffect(marketState.searchQuery) {
        val trimmed = marketState.searchQuery.trim()
        if (trimmed == marketState.appliedQuery) return@LaunchedEffect
        delay(380L)
        if (trimmed != marketState.appliedQuery) {
            loadFirstPage(trimmed)
        }
    }

    val rows = remember(marketState.items.size, marketState.items.toList()) {
        marketState.items.chunked(2)
    }

    PullToRefresh(
        isRefreshing = marketState.isLoading && marketState.hasLoadedOnce,
        onRefresh = { loadFirstPage() },
        refreshTexts = APP_PULL_TO_REFRESH_TEXTS,
        contentPadding = contentPadding,
    ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical()
                .scrollEndHaptic(),
            contentPadding = PaddingValues(
                top = contentPadding.calculateTopPadding() + 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 18.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "fod_market_notice") {
                MarketTopNoticeCard(
                    onOpenServerSettings = { showServerSettings = true },
                    onOpenUpload = onOpenUpload,
                    uploadLabel = "上传图标",
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }

            item(key = "fod_market_search") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextField(
                        value = marketState.searchQuery,
                        onValueChange = { marketState.searchQuery = it },
                        label = "搜索图标名称、标签或作者",
                        singleLine = true,
                        leadingIcon = {
                            Icon(
                                imageVector = MiuixIcons.Search,
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .padding(start = 10.dp)
                                    .size(18.dp),
                            )
                        },
                        trailingIcon = {
                            if (marketState.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { marketState.searchQuery = "" },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Close,
                                        contentDescription = "清除",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { loadFirstPage() }),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { loadFirstPage() },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Refresh,
                            contentDescription = "刷新",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            item(key = "fod_market_filters") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MarketFilterChip("最新", marketState.sortOption == "latest", {
                        if (marketState.sortOption != "latest") {
                            marketState.sortOption = "latest"
                            loadFirstPage()
                        }
                    })
                    MarketFilterChip("热门", marketState.sortOption == "downloads", {
                        if (marketState.sortOption != "downloads") {
                            marketState.sortOption = "downloads"
                            loadFirstPage()
                        }
                    })
                    MarketFilterChip("全部类型", marketState.animatedFilter == null, {
                        if (marketState.animatedFilter != null) {
                            marketState.animatedFilter = null
                            loadFirstPage()
                        }
                    })
                    MarketFilterChip("静态图", marketState.animatedFilter == false, {
                        if (marketState.animatedFilter != false) {
                            marketState.animatedFilter = false
                            loadFirstPage()
                        }
                    })
                    MarketFilterChip("动图", marketState.animatedFilter == true, {
                        if (marketState.animatedFilter != true) {
                            marketState.animatedFilter = true
                            loadFirstPage()
                        }
                    })
                }
            }

            if (marketState.isLoading && !marketState.hasLoadedOnce) {
                item(key = "fod_loading") {
                    MiuixLoadingRow(
                        text = "正在加载指纹图标市场…",
                        modifier = Modifier.padding(vertical = 36.dp),
                    )
                }
            } else if (marketState.errorMessage != null && marketState.items.isEmpty()) {
                item(key = "fod_error") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MarketBannerBox(marketState.errorMessage!!, MARKET_COLOR_RED, MARKET_COLOR_RED_BG)
                        MarketFilterChip("点击重试", false, { loadFirstPage() })
                    }
                }
            } else if (marketState.items.isEmpty()) {
                item(key = "fod_empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "暂无已上架的指纹图标",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "点击右上角「上传图标」分享你的首个作品",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                items(
                    items = rows,
                    key = { pair -> pair.joinToString("_") { it.id } },
                ) { rowItems ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (item in rowItems) {
                            FodIconMarketGridCard(
                                item = item,
                                onClick = { selectedItem = item },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowItems.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }

                val pag = marketState.pagination
                if (pag != null && pag.hasMore) {
                    item(key = "fod_load_more") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (marketState.isLoadingMore) {
                                MiuixLoadingRow(text = "正在加载更多…")
                            } else {
                                MarketFilterChip(
                                    label = marketState.loadMoreError ?: "加载更多（已显示 ${marketState.items.size}/${pag.total}）",
                                    selected = false,
                                    onClick = { loadNextPage() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showServerSettings) {
        MarketServerSettingsDialog(
            show = true,
            onDismiss = { showServerSettings = false },
            onAuthorUpdated = onAuthorUpdated,
        )
    }

    val (activeDetail, showSheet, finishSheet) = rememberAnimatedOverlayTarget(selectedItem)
    if (activeDetail != null) {
        FodIconMarketDetailSheet(
            show = showSheet,
            item = activeDetail,
            isOwner = isOwnedLocally(activeDetail),
            onDismiss = { selectedItem = null },
            onDismissFinished = finishSheet,
            onApply = { bytes, target, applyRec ->
                onApplyIcon(activeDetail, bytes, target, applyRec)
            },
            onDeleted = {
                onIconDeleted()
                loadFirstPage()
            },
        )
    }
}

@Composable
private fun FodIconMarketGridCard(
    item: MarketFodIconSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    var thumbBitmap by remember(item.id, item.sha256) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.id, item.sha256) {
        val loaded = runCatching {
            val bytes = MarketApiClient.downloadFodIconMedia(ctx, item, download = false)
            withContext(Dispatchers.IO) {
                decodeSingleThumbnail(bytes)
            }
        }.getOrNull()
        val old = thumbBitmap
        thumbBitmap = loaded
        if (old != null && old !== loaded && !old.isRecycled) old.recycle()
    }

    DisposableEffect(item.id, item.sha256) {
        onDispose {
            thumbBitmap?.let { if (!it.isRecycled) it.recycle() }
            thumbBitmap = null
        }
    }

    Card(
        modifier = modifier,
        pressFeedbackType = PressFeedbackType.Sink,
        onClick = onClick,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(56.dp)) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.25f),
                        radius = min(size.width, size.height) / 2f,
                        style = Stroke(
                            width = 1.4.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                        ),
                    )
                }
                val bmp = thumbBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(72.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (item.isAnimated) Color(0xCCFAAD14) else Color(0x99FFFFFF)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (item.isAnimated) "动图" else "静态",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.Black,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MarketAuthorBadgeRow(
                    author = item.author,
                    isOfficial = item.authorIsOfficial,
                    badgeLabel = item.authorBadgeLabel,
                    fontSize = 11.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.formatLabel(),
                        fontSize = 10.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.weight(1f))
                    Icon(
                        imageVector = MiuixIcons.Download,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "${item.downloads}",
                        fontSize = 10.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

/** 列表卡片仅解码首帧缩略图（<=192px），避免滑动时多帧 GIF 解码卡顿。 */
private fun decodeSingleThumbnail(bytes: ByteArray): Bitmap? {
    if (bytes.isEmpty()) return null
    return try {
        if (GifFrameDecoder.isGif(bytes)) {
            val decoded = GifFrameDecoder.decodeBitmaps(bytes, 192, 1, 8, false)
            val first = decoded?.frames?.firstOrNull()
            if (first != null && !first.isRecycled) {
                return first
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val maxEdge = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxEdge / sample > 256) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    } catch (_: Throwable) {
        null
    }
}
