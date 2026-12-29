package com.angus.dylite

import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angus.dylite.core.auth.CodecPreference
import com.angus.dylite.core.auth.QualityPreference
import com.angus.dylite.core.model.Author
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.player.VideoPlayerFactory
import com.angus.dylite.ui.comments.CommentsSheet
import com.angus.dylite.ui.featured.FeaturedScreen
import com.angus.dylite.ui.feed.FeedScreen
import com.angus.dylite.ui.feed.FeedTab
import com.angus.dylite.ui.feed.VideoPlayerItem
import com.angus.dylite.ui.login.WebLoginScreen
import com.angus.dylite.ui.onboarding.UserAgreementScreen
import com.angus.dylite.ui.profile.AuthorProfileScreen
import com.angus.dylite.ui.profile.ProfileScreen
import com.angus.dylite.ui.search.SearchScreen
import com.angus.dylite.ui.settings.SettingsScreen
import com.angus.dylite.ui.theme.DyLiteTheme
import com.angus.dylite.ui.theme.LocalBloomTokens
import com.angus.dylite.ui.theme.Md3Motion
import com.angus.dylite.ui.theme.VideoGlassPill
import com.angus.dylite.ui.updater.UpdateDialog
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var isInForeground by mutableStateOf(true)
    private var volumeUnmuteSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        enableEdgeToEdge()
        val app = application as DyLiteApp
        setContent {
            val settings by app.authRepository.settings.collectAsState()
            DyLiteTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
            ) {
                DyLiteRoot(
                    app = app,
                    isInForeground = isInForeground,
                    volumeUnmuteSignal = volumeUnmuteSignal,
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            volumeUnmuteSignal++
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        isInForeground = true
    }

    override fun onStop() {
        isInForeground = false
        com.angus.dylite.core.player.KeepScreenOnController.releaseAll(this)
        VideoPlayerFactory.onAppBackgrounded()
        val app = application as DyLiteApp
        app.ticketGuardSigner.release()
        app.scheduleCachePrune()
        runCatching { app.api.okHttpClient.connectionPool.evictAll() }
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) {
            VideoPlayerFactory.releaseSharedPlayer()
        }
        super.onDestroy()
    }
}

private enum class BottomTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME("首页", Icons.Filled.Home, Icons.Outlined.Home),
    FEATURED("精选", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome),
    PROFILE("我的", Icons.Filled.Person, Icons.Outlined.Person),
}

@Composable
private fun DyLiteRoot(
    app: DyLiteApp,
    isInForeground: Boolean,
    volumeUnmuteSignal: Int,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var visitedTabs by remember { mutableStateOf(setOf(0)) }
    var homeRefreshSignal by remember { mutableIntStateOf(0) }
    var featuredRefreshSignal by remember { mutableIntStateOf(0) }
    var isHomeRefreshing by remember { mutableStateOf(false) }
    var isFeaturedRefreshing by remember { mutableStateOf(false) }
    var likeVersion by remember { mutableIntStateOf(0) }
    var isMuted by remember { mutableStateOf(app.authRepository.settings.value.startMuted) }

    LaunchedEffect(volumeUnmuteSignal) {
        if (volumeUnmuteSignal > 0 && isMuted) {
            isMuted = false
        }
    }
    var showWebLogin by remember { mutableStateOf(false) }
    var agreementAccepted by remember { mutableStateOf(app.authRepository.hasAcceptedAgreement()) }
    var showSplash by remember { mutableStateOf(agreementAccepted) }
    var showSearch by remember { mutableStateOf(false) }
    var searchContextAweme by remember { mutableStateOf<Aweme?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var activeAuthor by remember { mutableStateOf<Author?>(null) }
    var overlayPlaylist by remember { mutableStateOf<Pair<List<Aweme>, Int>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val settings by app.authRepository.settings.collectAsState()
    val isLoggedIn by app.authRepository.isLoggedIn.collectAsState()
    val updateState by app.appUpdater.uiState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val tokens = LocalBloomTokens.current

    // Quietly check GitHub Release once after entering main UI
    LaunchedEffect(agreementAccepted) {
        if (agreementAccepted) {
            kotlinx.coroutines.delay(2500L)
            app.appUpdater.checkForUpdate(manual = false)
        }
    }

    // Brief Douyin-style black splash screen on returning launches while initial feed prefetches
    LaunchedEffect(showSplash) {
        if (showSplash) {
            kotlinx.coroutines.delay(750L)
            showSplash = false
        }
    }

    // Quietly pre-warm self profile & write bridge once after startup so tapping "我的" or first like is instant
    LaunchedEffect(isLoggedIn) {
        if (isLoggedIn) {
            if (app.api.getCachedSelfProfile() == null) {
                kotlinx.coroutines.delay(1500L)
                app.api.getSelfProfile()
            }
            kotlinx.coroutines.delay(1200L)
            app.ticketGuardSigner.prewarmIfLoggedIn()
        }
    }

    val isFeed = selectedTab == BottomTab.HOME.ordinal
    val noModalOpen = isInForeground && agreementAccepted && !showWebLogin && !showSearch && !showSettings && overlayPlaylist == null && activeAuthor == null
    val isHomeActive = noModalOpen && selectedTab == BottomTab.HOME.ordinal
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomBarClearance = 54.dp + navBarInset

    Box(modifier = Modifier.fillMaxSize()) {
        // Main tabbed shell stays mounted so switching tabs or opening overlays never destroys Feed/Profile state.
        // Home & Featured feeds render edge-to-edge behind the transparent bottom bar; other tabs reserve bottomBarClearance.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isFeed) Color.Black else tokens.bgBase)
        ) {
            BottomTab.entries.forEachIndexed { idx, tab ->
                if (idx in visitedTabs) {
                    val isSelected = selectedTab == idx
                    val isFeedTab = tab == BottomTab.HOME
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (!isFeedTab) Modifier.padding(bottom = bottomBarClearance)
                                else Modifier
                            )
                            .zIndex(if (isSelected) 1f else 0f)
                            .graphicsLayer {
                                alpha = if (isSelected) 1f else 0f
                                translationX = if (isSelected) 0f else 100_000f
                            }
                    ) {
                        when (tab) {
                            BottomTab.HOME -> FeedScreen(
                                api = app.api,
                                authRepository = app.authRepository,
                                isScreenActive = isHomeActive,
                                availableTabs = listOf(FeedTab.FOLLOW, FeedTab.NEARBY, FeedTab.RECOMMEND),
                                isMuted = isMuted,
                                onToggleMute = { isMuted = !isMuted },
                                refreshSignal = homeRefreshSignal,
                                floatingNavClearance = bottomBarClearance,
                                onOpenAuthor = { author ->
                                    if (author.secUid.isNotBlank()) activeAuthor = author
                                },
                                onOpenMixPlaylist = { list, startIdx -> overlayPlaylist = list to startIdx },
                                onLikeChanged = { likeVersion++ },
                                onOpenSearch = { aweme ->
                                    searchContextAweme = aweme
                                    showSearch = true
                                },
                                onRefreshingChanged = { isHomeRefreshing = it },
                                onNavigateToLogin = { showWebLogin = true },
                            )
                            BottomTab.FEATURED -> FeaturedScreen(
                                api = app.api,
                                refreshSignal = featuredRefreshSignal,
                                onPlayVideos = { list, startIdx -> overlayPlaylist = list to startIdx },
                                onOpenSearch = {
                                    searchContextAweme = null
                                    showSearch = true
                                },
                                onRefreshingChanged = { isFeaturedRefreshing = it },
                            )
                            BottomTab.PROFILE -> ProfileScreen(
                                api = app.api,
                                authRepository = app.authRepository,
                                likeVersion = likeVersion,
                                onOpenWebLogin = { showWebLogin = true },
                                onOpenSettings = { showSettings = true },
                                onOpenAuthor = { author ->
                                    if (author.secUid.isNotBlank()) activeAuthor = author
                                },
                                onPlayVideos = { list, startIdx -> overlayPlaylist = list to startIdx },
                            )
                        }
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(3f)
                    .padding(bottom = bottomBarClearance + 12.dp, start = 16.dp, end = 16.dp),
            )

            SlimBottomNavBar(
                selectedTab = selectedTab,
                isFeed = isFeed,
                isHomeRefreshing = isHomeRefreshing,
                isFeaturedRefreshing = isFeaturedRefreshing,
                onSelectTab = { idx ->
                    when {
                        selectedTab == BottomTab.HOME.ordinal && idx == BottomTab.HOME.ordinal -> {
                            homeRefreshSignal++
                        }
                        selectedTab == BottomTab.FEATURED.ordinal && idx == BottomTab.FEATURED.ordinal -> {
                            featuredRefreshSignal++
                        }
                        else -> {
                            visitedTabs = visitedTabs + idx
                            selectedTab = idx
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f),
            )
        }

        // Full-screen Settings overlay (opened from Profile top-right gear icon)
        AnimatedVisibility(
            visible = showSettings,
            enter = Md3Motion.sheetSlideEnter(),
            exit = Md3Motion.sheetSlideExit(),
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.bgBase)
                .zIndex(6f),
        ) {
            BackHandler(enabled = !showWebLogin) {
                showSettings = false
            }
            SettingsScreen(
                authRepository = app.authRepository,
                appUpdater = app.appUpdater,
                onOpenWebLogin = { showWebLogin = true },
                onBack = { showSettings = false },
            )
        }

        // Full-screen Search overlay with MD3 Shared Axis transition
        AnimatedVisibility(
            visible = showSearch,
            enter = Md3Motion.sheetSlideEnter(),
            exit = Md3Motion.sheetSlideExit(),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(5f),
        ) {
            BackHandler(enabled = overlayPlaylist == null && activeAuthor == null && !showWebLogin) {
                showSearch = false
            }
            SearchScreen(
                api = app.api,
                contextAweme = searchContextAweme,
                onPlayVideos = { list, startIdx -> overlayPlaylist = list to startIdx },
                onBack = { showSearch = false },
            )
        }

        // Full-screen author profile overlay with MD3 Shared Axis transition
        var lastAuthor by remember { mutableStateOf<Author?>(null) }
        if (activeAuthor != null) lastAuthor = activeAuthor
        AnimatedVisibility(
            visible = activeAuthor != null,
            enter = Md3Motion.sheetSlideEnter(),
            exit = Md3Motion.sheetSlideExit(),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(6f),
        ) {
            lastAuthor?.let { author ->
                BackHandler(enabled = overlayPlaylist == null && !showWebLogin) { activeAuthor = null }
                AuthorProfileScreen(
                    initialAuthor = author,
                    api = app.api,
                    onBack = { activeAuthor = null },
                    onPlayVideos = { list, startIdx -> overlayPlaylist = list to startIdx },
                )
            }
        }

        // Full-screen video playlist overlay with MD3 Fade-Through transition
        var lastPlaylist by remember { mutableStateOf<Pair<List<Aweme>, Int>?>(null) }
        if (overlayPlaylist != null) lastPlaylist = overlayPlaylist
        AnimatedVisibility(
            visible = overlayPlaylist != null,
            enter = Md3Motion.fadeThroughEnter(),
            exit = Md3Motion.fadeThroughExit(),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(10f),
        ) {
            lastPlaylist?.let { (list, startIndex) ->
                BackHandler { overlayPlaylist = null }
                var commentAwemeId by remember { mutableStateOf<String?>(null) }
                val pagerState = rememberPagerState(
                    initialPage = startIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0))
                ) {
                    list.size
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    VerticalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        beyondViewportPageCount = 1,
                    ) { page ->
                        VideoPlayerItem(
                            aweme = list[page],
                            isActive = isInForeground && !showWebLogin && overlayPlaylist != null && pagerState.currentPage == page,
                            isCommentsOpen = commentAwemeId == list[page].awemeId,
                            isMuted = isMuted,
                            onToggleMute = { isMuted = !isMuted },
                            api = app.api,
                            okHttpClient = app.api.okHttpClient,
                            settings = settings,
                            onOpenComments = { commentAwemeId = it },
                            onOpenAuthor = { author ->
                            if (author.secUid.isNotBlank()) {
                                overlayPlaylist = null
                                activeAuthor = author
                            }
                        },
                        onOpenMixPlaylist = { mixList, mixIdx ->
                            overlayPlaylist = mixList to mixIdx
                        },
                        onLikeChanged = { likeVersion++ },
                        onToggleDanmaku = { enabled ->
                            app.authRepository.updateSettings { it.copy(danmakuEnabled = enabled) }
                        },
                        onUpdateSettings = { transform ->
                            app.authRepository.updateSettings(transform)
                        },
                        onUpdateQualityCodec = { quality, codec ->
                            app.authRepository.updateSettings { it.copy(quality = quality, codec = codec) }
                        },
                        onVideoEnded = {
                            if (page + 1 < list.size) {
                                scope.launch { pagerState.animateScrollToPage(page + 1) }
                            }
                        },
                    )
                }
                IconButton(
                    onClick = { overlayPlaylist = null },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 6.dp, top = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                commentAwemeId?.let { id ->
                    CommentsSheet(
                        awemeId = id,
                        api = app.api,
                        onDismiss = { commentAwemeId = null },
                    )
                }
            }
        }
        }

        // Full-screen web login overlay
        if (showWebLogin) {
            BackHandler { showWebLogin = false }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f)
            ) {
                var capturedSelfProfileJson by remember { mutableStateOf("") }
                var capturedTicketGuardJson by remember { mutableStateOf("") }
                WebLoginScreen(
                    onLoginSuccess = { cookie ->
                        // Replace with fresh login cookie cleanly so stale expired tokens never linger
                        app.authRepository.saveCookie(cookie)
                        if (capturedTicketGuardJson.isNotBlank()) {
                            app.authRepository.saveTicketGuardJson(capturedTicketGuardJson)
                        }
                        app.api.invalidateSelfProfileCache(capturedSelfProfileJson)
                        app.authRepository.exportCookieToDownloads(app)
                        app.ticketGuardSigner.release()
                        showWebLogin = false
                        scope.launch { snackbarHostState.showSnackbar("登录成功，已验活并自动备份凭证到手机") }
                    },
                    onBack = { showWebLogin = false },
                    verifySession = { candidate -> app.api.verifySessionWithCookie(candidate) },
                    onSelfProfileCaptured = { profileJson ->
                        capturedSelfProfileJson = profileJson
                    },
                    onTicketGuardCaptured = { ticketJson ->
                        capturedTicketGuardJson = ticketJson
                    },
                )
            }
        }

        // First-launch myDV-style User License Agreement onboarding screen
        val activity = context as? ComponentActivity
        AnimatedVisibility(
            visible = !agreementAccepted,
            exit = fadeOut(tween(260)),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(28f),
        ) {
            UserAgreementScreen(
                onAgree = {
                    app.authRepository.setAgreementAccepted(true)
                    agreementAccepted = true
                },
                onDecline = {
                    activity?.finishAndRemoveTask()
                },
            )
        }

        // In-app GitHub Release update dialog
        val pendingRelease = updateState.availableRelease
        if (updateState.showDialog && pendingRelease != null && agreementAccepted && !showSplash) {
            UpdateDialog(
                state = updateState,
                release = pendingRelease,
                onSelectMirror = { app.appUpdater.selectMirror(it) },
                onStartUpdate = { app.appUpdater.startDownloadAndInstall(pendingRelease) },
                onInstallReady = { app.appUpdater.triggerInstall(context) },
                onDismissLater = { app.appUpdater.dismissDialog(ignoreThisVersion = true) },
                onHideKeepDownloading = {
                    app.appUpdater.hideDialogKeepDownloading()
                    scope.launch { snackbarHostState.showSnackbar("正在后台下载更新，完成后自动提示安装") }
                },
            )
        }

        // Douyin-style pure black splash screen (app icon + DyPlus name + subtle bottom tagline)
        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(tween(260)),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(30f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            ) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = "DyPlus",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(104.dp)
                            .clip(RoundedCornerShape(26.dp)),
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "DyPlus",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        letterSpacing = 1.sp,
                    )
                }
                Text(
                    text = "纯净轻量 · 畅享高清",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.34f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 36.dp),
                )
            }
        }
    }
}

@Composable
private fun SlimBottomNavBar(
    selectedTab: Int,
    isFeed: Boolean,
    isHomeRefreshing: Boolean = false,
    isFeaturedRefreshing: Boolean = false,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalBloomTokens.current
    val selectedColor = if (isFeed) Color(0xFF7AD6AE) else MaterialTheme.colorScheme.primary
    val unselectedColor = if (isFeed) Color.White.copy(alpha = 0.72f) else tokens.textSecondary
    val anyRefreshing = isHomeRefreshing || isFeaturedRefreshing
    val spinAngle = if (anyRefreshing) {
        val transition = rememberInfiniteTransition(label = "tabRefreshSpin")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 750, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "spinAngle",
        ).value
    } else {
        0f
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isFeed) {
                    Modifier.background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.22f),
                            )
                        )
                    )
                } else {
                    Modifier.background(tokens.bgSidebar.copy(alpha = 0.96f))
                }
            )
            .navigationBarsPadding(),
    ) {
        if (!isFeed) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(tokens.morandi.copy(alpha = 0.14f))
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BottomTab.entries.forEachIndexed { idx, tab ->
                val selected = selectedTab == idx
                val showRefreshIcon = selected && (
                    (tab == BottomTab.HOME && isHomeRefreshing) ||
                        (tab == BottomTab.FEATURED && isFeaturedRefreshing)
                    )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelectTab(idx) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = when {
                            showRefreshIcon -> Icons.Filled.Refresh
                            selected -> tab.selectedIcon
                            else -> tab.unselectedIcon
                        },
                        contentDescription = if (showRefreshIcon) "刷新中" else tab.label,
                        tint = if (selected) selectedColor else unselectedColor,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                rotationZ = if (showRefreshIcon) spinAngle else 0f
                            },
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        fontSize = 10.5.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) selectedColor else unselectedColor,
                    )
                }
            }
        }
    }
}
