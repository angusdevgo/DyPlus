package com.angus.dylite.ui.feed

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angus.dylite.core.auth.AuthRepository
import com.angus.dylite.core.location.CityLocationResolver
import com.angus.dylite.core.location.LocationSource
import com.angus.dylite.core.location.ResolvedCity
import com.angus.dylite.core.model.Author
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.core.player.VideoPlayerFactory
import com.angus.dylite.core.player.VideoUrlResolver
import com.angus.dylite.ui.comments.CommentsSheet
import com.angus.dylite.ui.theme.DyDotLoadingIndicator
import com.angus.dylite.ui.theme.VideoGlassPill
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class FeedTab(val label: String) {
    FOLLOW("关注"),
    NEARBY("同城"),
    RECOMMEND("推荐"),
    FEATURED("精选"),
}

private class FeedTabState {
    var items by mutableStateOf<List<Aweme>>(emptyList())
    var loading by mutableStateOf(false)
    var errorMsg by mutableStateOf<String?>(null)
    var refreshIndex by mutableIntStateOf(0)
    var followCursor by mutableLongStateOf(0L)
    var savedPage by mutableIntStateOf(0)
    var refreshGeneration by mutableIntStateOf(0)
    var totalViewedCount by mutableIntStateOf(0)
}

@Composable
fun FeedScreen(
    api: DouyinWebApi,
    authRepository: AuthRepository,
    isScreenActive: Boolean,
    availableTabs: List<FeedTab> = listOf(FeedTab.RECOMMEND, FeedTab.FOLLOW),
    isMuted: Boolean = true,
    onToggleMute: () -> Unit = {},
    refreshSignal: Int = 0,
    floatingNavClearance: Dp = 0.dp,
    onOpenAuthor: (Author) -> Unit = {},
    onOpenMixPlaylist: (List<Aweme>, Int) -> Unit = { _, _ -> },
    onLikeChanged: () -> Unit = {},
    onOpenSearch: (Aweme?) -> Unit = {},
    onRefreshingChanged: (Boolean) -> Unit = {},
    onNavigateToLogin: () -> Unit,
) {
    val settings by authRepository.settings.collectAsState()
    val isLoggedIn by authRepository.isLoggedIn.collectAsState()
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext

    val initialTabIndex = remember(availableTabs) {
        availableTabs.indexOf(FeedTab.RECOMMEND).takeIf { it >= 0 } ?: 0
    }
    val horizontalPagerState = rememberPagerState(
        initialPage = initialTabIndex,
        pageCount = { availableTabs.size },
    )
    val currentTab = availableTabs.getOrElse(horizontalPagerState.currentPage) { availableTabs.first() }
    var lastObservedLoginState by remember { mutableStateOf(isLoggedIn) }
    var resolvedCity by remember { mutableStateOf(CityLocationResolver.getCachedOrPersistedCity(appContext)) }
    var requestedLocationPerm by remember { mutableStateOf(false) }
    var showCityPicker by remember { mutableStateOf(false) }
    var locatingCity by remember { mutableStateOf(false) }
    val tabStates = remember(availableTabs) { availableTabs.associateWith { FeedTabState() } }
    val currentState = tabStates.getValue(currentTab)
    var activeCommentAwemeId by remember { mutableStateOf<String?>(null) }

    fun prefetchCovers(list: List<Aweme>) {
        val loader = SingletonImageLoader.get(appContext)
        list.take(2).forEach { item ->
            if (item.coverUrl.isNotBlank()) {
                loader.enqueue(ImageRequest.Builder(appContext).data(item.coverUrl).build())
            }
        }
    }

    fun loadFeed(tab: FeedTab, reset: Boolean) {
        val state = tabStates.getValue(tab)
        if (state.loading) return
        scope.launch {
            state.loading = true
            state.errorMsg = null
            val nextIdx = if (tab == FeedTab.RECOMMEND) {
                state.refreshIndex + 1
            } else {
                if (reset) 1 else state.refreshIndex + 1
            }
            val existingIds = if (reset) emptySet() else state.items.map { it.awemeId }.toSet()
            val filterGids = state.items.takeLast(24).joinToString(",") { it.awemeId }

            val result = when (tab) {
                FeedTab.RECOMMEND -> {
                    val prefetched = if (reset && nextIdx == 1) {
                        (appContext as? com.angus.dylite.DyLiteApp)?.consumeStartupRecommendPrefetch()
                    } else null
                    prefetched?.await() ?: api.getRecommendFeed(
                        refreshIndex = nextIdx,
                        count = 12,
                        filterGids = filterGids,
                        viewCount = state.totalViewedCount,
                        forcePullMore = nextIdx > 1,
                    )
                }
                FeedTab.FEATURED -> api.getFeaturedFeed(
                    refreshIndex = nextIdx,
                    count = 12,
                    filterGids = if (reset) "" else filterGids,
                    presentedIds = if (reset) "" else filterGids,
                )
                FeedTab.FOLLOW -> api.getFollowFeed(
                    cursor = if (reset) 0L else state.followCursor,
                    count = 12,
                )
                FeedTab.NEARBY -> {
                    val city = resolvedCity ?: CityLocationResolver.resolveCity(appContext)?.also {
                        resolvedCity = it
                    }
                    api.getNearbyFeed(
                        cityName = city?.cityName.orEmpty(),
                        cityCode = city?.cityCode.orEmpty(),
                        refreshIndex = nextIdx,
                        count = 12,
                        filterGids = if (reset) "" else filterGids,
                    )
                }
            }

            result.onSuccess { resp ->
                var effectiveNextIdx = nextIdx
                val rawPlayable = resp.resolvedAwemes()
                    .filter { it.isPlayableVideo && it.awemeId.isNotBlank() }
                var fresh = if (tab == FeedTab.RECOMMEND) {
                    val strictUnseen = rawPlayable.filter {
                        it.awemeId !in existingIds && !api.isRecommendSeen(it.awemeId)
                    }
                    // If server returned mostly already-seen items, pull one extra page to keep the feed fresh
                    if (strictUnseen.size < 3) {
                        val extraIdx = effectiveNextIdx + 1
                        val extraFilter = (existingIds + rawPlayable.map { it.awemeId })
                            .toList()
                            .takeLast(32)
                            .joinToString(",")
                        val extraRes = api.getRecommendFeed(
                            refreshIndex = extraIdx,
                            count = 12,
                            filterGids = extraFilter,
                            viewCount = state.totalViewedCount,
                            forcePullMore = true,
                        ).getOrNull()
                        val extraPlayable = extraRes?.resolvedAwemes().orEmpty()
                            .filter { it.isPlayableVideo && it.awemeId.isNotBlank() }
                        val extraUnseen = extraPlayable.filter {
                            it.awemeId !in existingIds &&
                                !api.isRecommendSeen(it.awemeId) &&
                                strictUnseen.none { s -> s.awemeId == it.awemeId }
                        }
                        effectiveNextIdx = extraIdx
                        val combined = strictUnseen + extraUnseen
                        combined.ifEmpty { rawPlayable.filter { it.awemeId !in existingIds } }
                    } else {
                        strictUnseen
                    }
                } else {
                    rawPlayable.filter { it.awemeId !in existingIds }
                }

                // Preserve Douyin's official algorithmic ranking order without artificial remixing
                if (tab == FeedTab.RECOMMEND && fresh.isNotEmpty()) {
                    api.recordRecommendSeen(fresh.map { it.awemeId })
                }

                if (reset) {
                    if (fresh.isNotEmpty()) {
                        prefetchCovers(fresh)
                        // Only pre-warm video #0 IP immediately; defer #1+ so 100% bandwidth serves first frame
                        fresh.firstOrNull()?.let { firstItem ->
                            scope.launch {
                                delay(250L)
                                api.resolveVideoLocation(firstItem)
                            }
                        }
                        state.items = fresh
                        state.savedPage = 0
                        state.refreshIndex = effectiveNextIdx
                        state.totalViewedCount += fresh.size
                        state.followCursor = if (resp.cursor > 0) resp.cursor else 0L
                        state.refreshGeneration++
                    } else if (state.items.isEmpty()) {
                        state.errorMsg = if (tab == FeedTab.FOLLOW) {
                            "关注流为空，请先登录"
                        } else {
                            "暂未拉取到可播放视频"
                        }
                    }
                } else {
                    state.items = state.items + fresh
                    state.refreshIndex = effectiveNextIdx
                    state.totalViewedCount += fresh.size
                    if (resp.cursor > 0) state.followCursor = resp.cursor
                }
            }.onFailure { err ->
                if (state.items.isEmpty()) {
                    state.errorMsg = err.message ?: "加载失败"
                }
            }
            state.loading = false
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scope.launch {
                locatingCity = true
                val updated = CityLocationResolver.resolveCity(appContext, forceRefresh = true)
                locatingCity = false
                if (updated != null) {
                    val changed = updated.cityName != resolvedCity?.cityName
                    resolvedCity = updated
                    showCityPicker = false
                    if (currentTab == FeedTab.NEARBY && changed) {
                        loadFeed(FeedTab.NEARBY, reset = true)
                    }
                }
            }
        } else {
            locatingCity = false
        }
    }

    // Only auto-load when switching to a tab that has no cached items yet.
    // Location is strictly on-demand inside Nearby (12h persisted TTL, zero background polling).
    LaunchedEffect(currentTab) {
        if (currentTab == FeedTab.NEARBY) {
            val isManual = resolvedCity?.source == LocationSource.MANUAL
            if (!isManual) {
                if (!requestedLocationPerm && !CityLocationResolver.hasCoarseLocationPermission(appContext)) {
                    requestedLocationPerm = true
                    locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                } else {
                    val updated = CityLocationResolver.resolveCity(appContext, forceRefresh = false)
                    if (updated != null && updated.cityName != resolvedCity?.cityName) {
                        resolvedCity = updated
                    }
                }
            }
        }
        val state = tabStates.getValue(currentTab)
        if (state.items.isEmpty() && !state.loading) {
            loadFeed(currentTab, reset = true)
        }
    }

    // Refresh feed automatically when login state changes so logged-in users immediately get
    // personalized recommendations instead of lingering guest-mode cold-start videos.
    LaunchedEffect(isLoggedIn) {
        if (isLoggedIn != lastObservedLoginState) {
            lastObservedLoginState = isLoggedIn
            tabStates.values.forEach { st ->
                st.items = emptyList()
                st.refreshIndex = 0
                st.followCursor = 0L
                st.savedPage = 0
            }
            loadFeed(currentTab, reset = true)
        }
    }

    // Re-tapping the bottom "首页" tab refreshes the current feed without blanking the screen.
    LaunchedEffect(refreshSignal) {
        if (refreshSignal > 0) {
            loadFeed(currentTab, reset = true)
        }
    }

    val items = currentState.items
    val loading = currentState.loading
    val density = LocalDensity.current

    LaunchedEffect(loading, items.isNotEmpty()) {
        onRefreshingChanged(loading && items.isNotEmpty())
    }

    // Left-swipe overscroll on the rightmost Recommend tab opens the current video's author profile
    val recommendLeftSwipeToAuthor = remember(horizontalPagerState, availableTabs, tabStates, density) {
        val thresholdPx = with(density) { 52.dp.toPx() }
        object : NestedScrollConnection {
            var accumulatedLeftPx = 0f
            var triggered = false

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val isOnRightmostRecommend =
                    horizontalPagerState.currentPage == availableTabs.lastIndex &&
                        availableTabs.lastOrNull() == FeedTab.RECOMMEND
                if (isOnRightmostRecommend && available.x < -1f && kotlin.math.abs(available.x) >= kotlin.math.abs(available.y)) {
                    accumulatedLeftPx += -available.x
                    if (!triggered && accumulatedLeftPx >= thresholdPx) {
                        triggered = true
                        val state = tabStates[FeedTab.RECOMMEND]
                        val aweme = state?.items?.getOrNull(state.savedPage)
                        if (aweme != null && aweme.author.secUid.isNotBlank()) {
                            onOpenAuthor(aweme.author)
                        }
                    }
                } else if (available.x > 0f) {
                    accumulatedLeftPx = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                accumulatedLeftPx = 0f
                triggered = false
                return Velocity.Zero
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = horizontalPagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(recommendLeftSwipeToAuthor),
        ) { tabIndex ->
            val tab = availableTabs[tabIndex]
            val tabState = tabStates.getValue(tab)
            val tabItems = tabState.items
            val tabLoading = tabState.loading
            val tabErrorMsg = tabState.errorMsg
            val isTabActive = isScreenActive && horizontalPagerState.currentPage == tabIndex

            when {
                tabItems.isNotEmpty() -> {
                    val context = LocalContext.current
                    key(tab, tabState.refreshGeneration) {
                        val pagerState = rememberPagerState(
                            initialPage = tabState.savedPage.coerceIn(0, (tabItems.size - 1).coerceAtLeast(0)),
                            pageCount = { tabItems.size },
                        )
                        LaunchedEffect(pagerState.currentPage) {
                            tabState.savedPage = pagerState.currentPage
                        }
                        LaunchedEffect(pagerState.currentPage, tabItems.size) {
                            if (pagerState.currentPage >= tabItems.size - 4 && !tabLoading) {
                                loadFeed(tab, reset = false)
                            }
                        }
                        // Background pre-decode next video on standby ExoPlayer + warm next 2 covers in Coil RAM
                        // so swiping down renders instantaneously with zero pause flicker or flash.
                        LaunchedEffect(pagerState.currentPage, tabItems.size, settings.quality, settings.codec, isTabActive) {
                            if (!isTabActive) {
                                if (!isScreenActive) VideoPlayerFactory.stopStandby()
                                return@LaunchedEffect
                            }
                            val upcoming = listOfNotNull(
                                tabItems.getOrNull(pagerState.currentPage + 1),
                                tabItems.getOrNull(pagerState.currentPage + 2),
                            )
                            prefetchCovers(upcoming)
                            // Short 150ms yield so active video initiates immediately, then pre-cache next 2 videos into SSD
                            delay(150L)
                            val nextAweme = tabItems.getOrNull(pagerState.currentPage + 1) ?: return@LaunchedEffect
                            // Pre-warm upcoming video's IP location into cache so swiping down displays IP immediately
                            launch { api.resolveVideoLocation(nextAweme) }
                            val preloadTargets = listOfNotNull(
                                nextAweme.takeIf { !it.isImagePost }?.let {
                                    VideoUrlResolver.resolve(it, settings.quality, settings.codec)?.let { r -> r.primaryUrl to r.mirrorUrls }
                                },
                                tabItems.getOrNull(pagerState.currentPage + 2)?.takeIf { !it.isImagePost }?.let {
                                    VideoUrlResolver.resolve(it, settings.quality, settings.codec)?.let { r -> r.primaryUrl to r.mirrorUrls }
                                },
                            )
                            if (preloadTargets.isNotEmpty()) {
                                VideoPlayerFactory.preloadQueue(context, preloadTargets)
                            }
                        }
                        VerticalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                            beyondViewportPageCount = 1,
                        ) { page ->
                            val aweme = tabItems[page]
                            VideoPlayerItem(
                                aweme = aweme,
                                isActive = isTabActive && pagerState.currentPage == page,
                                isCommentsOpen = activeCommentAwemeId == aweme.awemeId,
                                isMuted = isMuted,
                                onToggleMute = onToggleMute,
                                api = api,
                                okHttpClient = api.okHttpClient,
                                settings = settings,
                                bottomClearance = floatingNavClearance,
                                onOpenComments = { activeCommentAwemeId = it },
                                onOpenAuthor = onOpenAuthor,
                                onOpenMixPlaylist = onOpenMixPlaylist,
                                onLikeChanged = onLikeChanged,
                                onToggleDanmaku = { enabled ->
                                    authRepository.updateSettings { it.copy(danmakuEnabled = enabled) }
                                },
                                onUpdateSettings = { transform ->
                                    authRepository.updateSettings(transform)
                                },
                                onUpdateQualityCodec = { quality, codec ->
                                    authRepository.updateSettings { it.copy(quality = quality, codec = codec) }
                                },
                                onVideoEnded = {
                                    if (page + 1 < tabItems.size) {
                                        scope.launch { pagerState.animateScrollToPage(page + 1) }
                                    }
                                },
                            )
                        }
                    }
                }
                tabLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        DyDotLoadingIndicator(size = 40.dp)
                    }
                }
                else -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        VideoGlassPill(cornerRadius = 22.dp, modifier = Modifier.padding(24.dp)) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(24.dp),
                            ) {
                                Text(
                                    text = tabErrorMsg ?: "暂无内容",
                                    color = Color.White.copy(alpha = 0.9f),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = { loadFeed(tab, reset = true) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF7AD6AE),
                                            contentColor = Color(0xFF0E1A15),
                                        ),
                                    ) { Text("重试", fontWeight = FontWeight.SemiBold) }
                                    if (tab == FeedTab.FOLLOW) {
                                        Button(onClick = onNavigateToLogin) { Text("去登录") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sleek borderless floating text tabs + slim grass-green underline indicator
        val tabShadow = remember { Shadow(color = Color.Black.copy(alpha = 0.6f), blurRadius = 8f) }
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 6.dp, start = 14.dp, end = 8.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.size(40.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                availableTabs.forEachIndexed { tabIndex, tab ->
                    val selected = tab == currentTab
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                if (horizontalPagerState.currentPage != tabIndex) {
                                    scope.launch { horizontalPagerState.animateScrollToPage(tabIndex) }
                                } else if (tab == FeedTab.NEARBY) {
                                    // Re-tapping the active Nearby tab opens the city picker / relocate sheet.
                                    showCityPicker = true
                                } else {
                                    // Re-tapping other active top tabs triggers a refresh.
                                    loadFeed(tab, reset = true)
                                }
                            }
                            .padding(vertical = 6.dp, horizontal = 2.dp),
                    ) {
                        val displayLabel = if (tab == FeedTab.NEARBY) {
                            resolvedCity?.cityName?.takeIf { it.isNotBlank() } ?: tab.label
                        } else {
                            tab.label
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = displayLabel,
                                style = TextStyle(
                                    fontSize = if (selected) 16.sp else 15.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.62f),
                                    shadow = tabShadow,
                                ),
                            )
                            if (tab == FeedTab.NEARBY && selected) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "切换城市",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(18.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (selected && availableTabs.size > 1) Color(0xFF7AD6AE) else Color.Transparent)
                        )
                    }
                }
            }
            IconButton(
                onClick = { onOpenSearch(items.getOrNull(currentState.savedPage)) }
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "搜索",
                    tint = Color.White.copy(alpha = 0.88f),
                )
            }
        }

        activeCommentAwemeId?.let { id ->
            CommentsSheet(
                awemeId = id,
                api = api,
                onDismiss = { activeCommentAwemeId = null },
            )
        }

        if (showCityPicker) {
            CityPickerSheet(
                currentCity = resolvedCity,
                locating = locatingCity,
                onSelectCity = { entry ->
                    resolvedCity = CityLocationResolver.setManualCity(
                        context = appContext,
                        cityName = entry.name,
                        cityCode = entry.code,
                    )
                    showCityPicker = false
                    loadFeed(FeedTab.NEARBY, reset = true)
                },
                onRelocateAuto = {
                    CityLocationResolver.clearManualCity(appContext)
                    if (!CityLocationResolver.hasCoarseLocationPermission(appContext)) {
                        locatingCity = true
                        locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    } else {
                        scope.launch {
                            locatingCity = true
                            val updated = CityLocationResolver.resolveCity(appContext, forceRefresh = true)
                            locatingCity = false
                            if (updated != null) {
                                resolvedCity = updated
                                showCityPicker = false
                                loadFeed(FeedTab.NEARBY, reset = true)
                            }
                        }
                    }
                },
                onDismiss = { showCityPicker = false },
            )
        }
    }
}
