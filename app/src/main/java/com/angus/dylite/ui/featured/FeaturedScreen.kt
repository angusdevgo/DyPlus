package com.angus.dylite.ui.featured

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.ui.feed.formatCount
import com.angus.dylite.ui.theme.DyDotLoadingIndicator
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val FeaturedBg = Color(0xFF101213)
private val FeaturedCardBg = Color(0xFF1B1D1F)
private val FeaturedAccent = Color(0xFF7AD6AE)

private enum class FeaturedCategory(
    val label: String,
    val tagId: String,
    val fallbackKeyword: String,
) {
    ALL("全部", "", "精选热门"),
    COURSE("公开课", "300203", "公开课 科普知识"),
    GAME("游戏", "300205", "游戏 精彩实况"),
    ACG("二次元", "300206", "二次元 动漫"),
    MUSIC("音乐", "300209", "音乐 现场"),
    MOVIE("影视", "300204", "影视解说 电影"),
}

private class CategoryFeedState {
    var items by mutableStateOf<List<Aweme>>(emptyList())
    var loading by mutableStateOf(false)
    var errorMsg by mutableStateOf<String?>(null)
    var refreshIndex by mutableIntStateOf(0)
    var hasMore by mutableStateOf(true)
}

@Composable
fun FeaturedScreen(
    api: DouyinWebApi,
    refreshSignal: Int = 0,
    onPlayVideos: (List<Aweme>, Int) -> Unit,
    onOpenSearch: () -> Unit = {},
    onRefreshingChanged: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val categories = FeaturedCategory.entries
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { categories.size })
    val tabRowState = rememberLazyListState()
    val selectedCategory = categories[pagerState.currentPage]
    val categoryStates = remember { categories.associateWith { CategoryFeedState() } }
    val currentState = categoryStates.getValue(selectedCategory)

    fun loadCategory(category: FeaturedCategory, reset: Boolean) {
        val state = categoryStates.getValue(category)
        if (state.loading) return
        scope.launch {
            state.loading = true
            state.errorMsg = null
            val nextIdx = if (reset) 1 else state.refreshIndex + 1
            val existingIds = if (reset) emptySet() else state.items.map { it.awemeId }.toHashSet()
            val filterGids = if (reset) "" else state.items.takeLast(24).joinToString(",") { it.awemeId }
            api.getChannelFeed(
                tagId = category.tagId,
                fallbackKeyword = category.fallbackKeyword,
                refreshIndex = nextIdx,
                count = 16,
                filterGids = filterGids,
                presentedIds = filterGids,
            ).onSuccess { resp ->
                val fresh = resp.resolvedAwemes()
                    .filter { it.isPlayableVideo && it.awemeId.isNotBlank() && it.awemeId !in existingIds }
                if (reset) {
                    state.items = fresh
                    state.refreshIndex = nextIdx
                    state.hasMore = fresh.isNotEmpty()
                    if (fresh.isEmpty()) state.errorMsg = "暂未获取到精选视频"
                } else {
                    state.items = state.items + fresh
                    state.refreshIndex = nextIdx
                    state.hasMore = fresh.isNotEmpty()
                }
            }.onFailure { err ->
                if (state.items.isEmpty()) {
                    state.errorMsg = err.message ?: "加载失败"
                }
            }
            state.loading = false
        }
    }

    LaunchedEffect(selectedCategory) {
        val state = categoryStates.getValue(selectedCategory)
        if (state.items.isEmpty() && !state.loading) {
            loadCategory(selectedCategory, reset = true)
        }
        runCatching { tabRowState.animateScrollToItem(pagerState.currentPage) }
    }

    LaunchedEffect(refreshSignal) {
        if (refreshSignal > 0) {
            loadCategory(selectedCategory, reset = true)
        }
    }

    LaunchedEffect(currentState.loading, currentState.items.isNotEmpty()) {
        onRefreshingChanged(currentState.loading && currentState.items.isNotEmpty())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FeaturedBg)
            .statusBarsPadding(),
    ) {
        // Title Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "精选",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            IconButton(onClick = onOpenSearch) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "搜索",
                    tint = Color.White.copy(alpha = 0.85f),
                )
            }
        }

        // Category Tab Row
        LazyRow(
            state = tabRowState,
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
        ) {
            itemsIndexed(categories, key = { _, it -> it.name }) { catIndex, category ->
                val isSelected = pagerState.currentPage == catIndex
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            if (pagerState.currentPage == catIndex) {
                                loadCategory(category, reset = true)
                            } else {
                                scope.launch { pagerState.animateScrollToPage(catIndex) }
                            }
                        }
                        .padding(vertical = 4.dp),
                ) {
                    Text(
                        text = category.label,
                        fontSize = 15.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.62f),
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (isSelected) FeaturedAccent else Color.Transparent),
                    )
                }
            }
        }

        // Swipeable 2-column Card Grid per Category
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { pageIdx ->
            val pageCategory = categories[pageIdx]
            val pageState = categoryStates.getValue(pageCategory)
            val pageGridState = rememberLazyGridState()

            LaunchedEffect(pageGridState, pageCategory) {
                snapshotFlow {
                    val layout = pageGridState.layoutInfo
                    val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
                    val total = layout.totalItemsCount
                    total > 0 && lastVisible >= total - 4
                }.distinctUntilChanged().collect { nearEnd ->
                    if (nearEnd && pageState.items.isNotEmpty() && pageState.hasMore && !pageState.loading) {
                        loadCategory(pageCategory, reset = false)
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    pageState.items.isNotEmpty() -> {
                        LazyVerticalGrid(
                            state = pageGridState,
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(
                                items = pageState.items,
                                key = { idx, item -> "${pageCategory.name}_${item.awemeId}_$idx" },
                            ) { index, aweme ->
                                FeaturedVideoCard(
                                    aweme = aweme,
                                    onClick = { onPlayVideos(pageState.items, index) },
                                )
                            }
                            item(
                                key = "featured_footer_${pageCategory.name}",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when {
                                        pageState.loading -> CircularProgressIndicator(
                                            color = FeaturedAccent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        pageState.hasMore -> TextButton(
                                            onClick = { loadCategory(pageCategory, reset = false) },
                                        ) {
                                            Text("加载更多", color = FeaturedAccent)
                                        }
                                        else -> Text(
                                            text = "已经到底啦",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White.copy(alpha = 0.4f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    pageState.loading -> {
                        DyDotLoadingIndicator(
                            size = 38.dp,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    else -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = pageState.errorMsg ?: "暂无内容",
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = { loadCategory(pageCategory, reset = true) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = FeaturedAccent,
                                    contentColor = Color(0xFF0E1A15),
                                ),
                            ) {
                                Text("重试", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedVideoCard(
    aweme: Aweme,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FeaturedCardBg)
            .clickable(onClick = onClick)
            .padding(9.dp),
    ) {
        // 16:10 rounded cover with bottom-right heart count pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(11.dp))
                .background(Color(0xFF26292C)),
        ) {
            if (aweme.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = aweme.coverUrl,
                    contentDescription = aweme.desc,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xB3121416))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(11.dp),
                )
                Text(
                    text = formatCompactStat(aweme.statistics.diggCount),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 2-line title
        Text(
            text = aweme.desc.ifBlank { "精彩精选视频" },
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.94f),
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(8.dp))

        // Bottom row: avatar + author nickname + duration
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2E3236)),
            ) {
                val avatarUrl = aweme.author.avatarUrl
                if (avatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = aweme.author.nickname,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = aweme.author.nickname.ifBlank { "抖音作者" },
                fontSize = 11.5.sp,
                color = Color.White.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (aweme.video.duration > 0) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatCardDuration(aweme.video.duration.toLong()),
                    fontSize = 11.5.sp,
                    color = Color.White.copy(alpha = 0.52f),
                )
            }
        }
    }
}

private fun formatCompactStat(count: Long): String = when {
    count >= 100_000_000L -> String.format("%.1f亿", count / 100_000_000.0)
    count >= 10_000L -> String.format("%.1f万", count / 10_000.0)
    count >= 1_000L -> String.format("%.1fk", count / 1_000.0)
    else -> formatCount(count)
}

private fun formatCardDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format("%d:%02d:%02d", h, m, s)
    } else {
        String.format("%d:%02d", m, s)
    }
}
