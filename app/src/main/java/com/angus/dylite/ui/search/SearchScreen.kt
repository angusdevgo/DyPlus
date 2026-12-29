package com.angus.dylite.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.model.HotWord
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.ui.feed.formatCount
import com.angus.dylite.ui.feed.formatTime
import com.angus.dylite.ui.theme.GlassCard
import com.angus.dylite.ui.theme.LocalBloomTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SearchSortType(val label: String, val apiValue: String) {
    GENERAL("综合", "0"),
    MOST_LIKED("最多点赞", "1"),
    LATEST("最新发布", "2"),
}

private enum class SearchPublishTime(val label: String, val apiValue: String) {
    ALL("不限", "0"),
    ONE_DAY("一天内", "1"),
    ONE_WEEK("一周内", "7"),
    HALF_YEAR("半年内", "180"),
}

private enum class SearchDuration(val label: String, val apiValue: String) {
    ALL("不限", ""),
    UNDER_1M("1分钟以下", "0-1"),
    BETWEEN_1_5M("1-5分钟", "1-5"),
    OVER_5M("5分钟以上", "5-10000"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    api: DouyinWebApi,
    contextAweme: Aweme? = null,
    onPlayVideos: (List<Aweme>, Int) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val tokens = LocalBloomTokens.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var activeKeyword by remember { mutableStateOf("") }
    var hasSearched by remember { mutableStateOf(false) }
    var hotWords by remember { mutableStateOf<List<HotWord>>(emptyList()) }
    var contextSuggestions by remember(contextAweme?.awemeId) {
        mutableStateOf(contextAweme?.extractSuggestKeywords(8).orEmpty())
    }
    var liveSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var results by remember { mutableStateOf<List<Aweme>>(emptyList()) }
    var searchId by remember { mutableStateOf("") }
    var offset by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var sortType by remember { mutableStateOf(SearchSortType.GENERAL) }
    var publishTime by remember { mutableStateOf(SearchPublishTime.ALL) }
    var duration by remember { mutableStateOf(SearchDuration.ALL) }
    var showFilterPanel by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    val hasExtraFilter = publishTime != SearchPublishTime.ALL || duration != SearchDuration.ALL
    val hasAnyFilter = sortType != SearchSortType.GENERAL || hasExtraFilter

    fun performSearch(
        keyword: String,
        reset: Boolean,
        nextSort: SearchSortType = sortType,
        nextTime: SearchPublishTime = publishTime,
        nextDuration: SearchDuration = duration,
    ) {
        val kw = keyword.trim()
        if (kw.isBlank()) return
        if (!reset && loading) return
        searchJob?.cancel()
        activeKeyword = kw
        hasSearched = true
        searchJob = scope.launch {
            loading = true
            errorMsg = null
            if (reset) {
                results = emptyList()
                offset = 0
                searchId = ""
            }
            val nextOffset = if (reset) 0 else offset
            api.searchVideos(
                keyword = kw,
                offset = nextOffset,
                count = 15,
                searchId = if (reset) "" else searchId,
                sortType = nextSort.apiValue,
                publishTime = nextTime.apiValue,
                filterDuration = nextDuration.apiValue,
            ).onSuccess { resp ->
                val fresh = resp.resolvedAwemes().filter { it.isPlayableVideo }
                results = if (reset) fresh else results + fresh
                offset = resp.cursor
                hasMore = resp.hasMore && fresh.isNotEmpty()
                if (resp.logPb?.imprId?.isNotBlank() == true) {
                    searchId = resp.logPb.imprId
                }
                if (results.isEmpty()) errorMsg = "当前筛选条件下未找到相关视频"
            }.onFailure { errorMsg = it.message ?: "搜索失败" }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        api.getHotSearch().onSuccess { resp ->
            hotWords = resp.data?.wordList.orEmpty().take(20)
        }
    }

    // Enrich contextual search suggestions for the currently playing video
    LaunchedEffect(contextAweme?.awemeId) {
        val base = contextAweme?.extractSuggestKeywords(8).orEmpty()
        contextSuggestions = base
        if (contextAweme != null && base.size < 4) {
            val seed = base.firstOrNull()
                ?: contextAweme.author.nickname.trim().takeIf { it.length >= 2 }
                ?: return@LaunchedEffect
            api.getSearchSuggestions(seed).onSuccess { extra ->
                contextSuggestions = (base + extra).distinct().take(8)
            }
        }
    }

    // Live typing autocomplete suggestions
    LaunchedEffect(query, hasSearched) {
        val kw = query.trim()
        if (hasSearched || kw.isEmpty()) {
            liveSuggestions = emptyList()
            return@LaunchedEffect
        }
        delay(220L)
        api.getSearchSuggestions(kw).onSuccess { list ->
            liveSuggestions = list.take(10)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.bgBase)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = tokens.textPrimary,
                    )
                }
            }
            val placeholderHint = contextSuggestions.firstOrNull()?.let { "猜你想搜：$it" } ?: "搜索视频"
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    if (it.isBlank()) hasSearched = false
                },
                placeholder = {
                    Text(
                        text = placeholderHint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = tokens.bgLayer1,
                    unfocusedContainerColor = tokens.bgLayer1,
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    unfocusedBorderColor = tokens.morandi.copy(alpha = 0.16f),
                ),
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = {
                            searchJob?.cancel()
                            query = ""
                            activeKeyword = ""
                            hasSearched = false
                            liveSuggestions = emptyList()
                            results = emptyList()
                            errorMsg = null
                            showFilterPanel = false
                            sortType = SearchSortType.GENERAL
                            publishTime = SearchPublishTime.ALL
                            duration = SearchDuration.ALL
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "清除")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    val target = query.trim().ifBlank { contextSuggestions.firstOrNull().orEmpty() }
                    if (target.isNotBlank()) {
                        query = target
                        performSearch(target, reset = true)
                    }
                }),
                modifier = Modifier.weight(1f),
            )
        }

        // Filter bar: visible once a search has been triggered
        if (hasSearched) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchSortType.entries.forEach { option ->
                    FilterChip(
                        selected = sortType == option,
                        onClick = {
                            if (sortType != option) {
                                sortType = option
                                performSearch(activeKeyword.ifBlank { query }, reset = true, nextSort = option)
                            }
                        },
                        label = { Text(option.label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
                FilterChip(
                    selected = showFilterPanel || hasExtraFilter,
                    onClick = { showFilterPanel = !showFilterPanel },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    },
                    label = {
                        val badge = buildList {
                            if (publishTime != SearchPublishTime.ALL) add(publishTime.label)
                            if (duration != SearchDuration.ALL) add(duration.label)
                        }
                        Text(
                            text = if (badge.isEmpty()) "筛选" else "筛选(${badge.size})",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }

            AnimatedVisibility(visible = showFilterPanel) {
                GlassCard(
                    cornerRadius = 16.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SearchFilterOptionRow(
                            title = "发布时间",
                            options = SearchPublishTime.entries.map { it to it.label },
                            selected = publishTime,
                            onSelect = { next ->
                                if (publishTime != next) {
                                    publishTime = next
                                    performSearch(activeKeyword.ifBlank { query }, reset = true, nextTime = next)
                                }
                            },
                        )
                        SearchFilterOptionRow(
                            title = "视频时长",
                            options = SearchDuration.entries.map { it to it.label },
                            selected = duration,
                            onSelect = { next ->
                                if (duration != next) {
                                    duration = next
                                    performSearch(activeKeyword.ifBlank { query }, reset = true, nextDuration = next)
                                }
                            },
                        )
                        if (hasAnyFilter) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(
                                    onClick = {
                                        sortType = SearchSortType.GENERAL
                                        publishTime = SearchPublishTime.ALL
                                        duration = SearchDuration.ALL
                                        performSearch(
                                            activeKeyword.ifBlank { query },
                                            reset = true,
                                            nextSort = SearchSortType.GENERAL,
                                            nextTime = SearchPublishTime.ALL,
                                            nextDuration = SearchDuration.ALL,
                                        )
                                    }
                                ) {
                                    Text("重置筛选", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (!hasSearched && results.isEmpty() && !loading) {
            if (query.isNotBlank() && liveSuggestions.isNotEmpty()) {
                GlassCard(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth()) {
                    LazyColumn(contentPadding = PaddingValues(vertical = 6.dp)) {
                        itemsIndexed(liveSuggestions) { index, sug ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        query = sug
                                        performSearch(sug, reset = true)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = tokens.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = sug,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (index < liveSuggestions.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = tokens.morandi.copy(alpha = 0.12f),
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (contextSuggestions.isNotEmpty()) {
                        item(key = "context_suggestions") {
                            GlassCard(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Text(
                                        text = "猜你想搜",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = tokens.textSecondary,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        contextSuggestions.forEach { word ->
                                            AssistChip(
                                                onClick = {
                                                    query = word
                                                    performSearch(word, reset = true)
                                                },
                                                label = {
                                                    Text(
                                                        text = word,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (hotWords.isNotEmpty()) {
                        item(key = "hot_words_card") {
                            GlassCard(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                    Text(
                                        text = "热搜榜",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = tokens.textSecondary,
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                                    )
                                    hotWords.forEachIndexed { index, hw ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    query = hw.word
                                                    performSearch(hw.word, reset = true)
                                                }
                                                .padding(horizontal = 18.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "${index + 1}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (index < 3) MaterialTheme.colorScheme.primary else tokens.textSecondary,
                                                modifier = Modifier.width(28.dp),
                                            )
                                            Text(
                                                text = hw.word,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = tokens.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (hw.hotValue > 0L) {
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = formatCount(hw.hotValue),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = tokens.textSecondary,
                                                )
                                            }
                                        }
                                        if (index < hotWords.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 18.dp),
                                                color = tokens.morandi.copy(alpha = 0.12f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (loading && results.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 2.5.dp)
            }
        } else if (results.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = errorMsg ?: "未找到相关视频",
                        color = tokens.textSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (hasAnyFilter) {
                        Spacer(Modifier.height(10.dp))
                        TextButton(
                            onClick = {
                                sortType = SearchSortType.GENERAL
                                publishTime = SearchPublishTime.ALL
                                duration = SearchDuration.ALL
                                performSearch(
                                    activeKeyword.ifBlank { query },
                                    reset = true,
                                    nextSort = SearchSortType.GENERAL,
                                    nextTime = SearchPublishTime.ALL,
                                    nextDuration = SearchDuration.ALL,
                                )
                            }
                        ) {
                            Text("清空筛选条件重试")
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(results, key = { idx, item -> "${item.awemeId}_$idx" }) { index, item ->
                    VideoGridCard(
                        aweme = item,
                        onClick = { onPlayVideos(results, index) },
                    )
                }
                if (hasMore) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            } else {
                                TextButton(onClick = { performSearch(activeKeyword.ifBlank { query }, reset = false) }) {
                                    Text("加载更多")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> SearchFilterOptionRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val tokens = LocalBloomTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textSecondary,
            modifier = Modifier.width(52.dp),
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (value, label) ->
                FilterChip(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
    }
}

@Composable
fun VideoGridCard(
    aweme: Aweme,
    onClick: () -> Unit,
) {
    val tokens = LocalBloomTokens.current
    GlassCard(
        cornerRadius = 16.dp,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .background(tokens.bgLayer2),
            ) {
                AsyncImage(
                    model = aweme.coverUrl,
                    contentDescription = aweme.desc,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f)))
                        )
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.FavoriteBorder,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            text = formatCount(aweme.statistics.diggCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                    if (aweme.video.duration > 0) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color.Black.copy(alpha = 0.52f),
                        ) {
                            Text(
                                text = formatTime(aweme.video.duration.toLong()),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = aweme.desc.ifBlank { "无标题视频" },
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = aweme.author.nickname.ifBlank { "抖音用户" },
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
