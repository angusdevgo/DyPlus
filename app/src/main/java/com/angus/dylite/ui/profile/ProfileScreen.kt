package com.angus.dylite.ui.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.angus.dylite.core.auth.AuthRepository
import com.angus.dylite.core.auth.CookieHelper
import com.angus.dylite.core.model.Author
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.ui.feed.formatCount
import com.angus.dylite.ui.login.LanCookieServer
import com.angus.dylite.ui.theme.ScallopedCookieShape
import com.angus.dylite.ui.search.VideoGridCard
import com.angus.dylite.ui.theme.GlassCard
import com.angus.dylite.ui.theme.LocalBloomTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    api: DouyinWebApi,
    authRepository: AuthRepository,
    likeVersion: Int = 0,
    onOpenWebLogin: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAuthor: (Author) -> Unit,
    onPlayVideos: (List<Aweme>, Int) -> Unit,
) {
    val isLoggedIn by authRepository.isLoggedIn.collectAsState()
    val tokens = LocalBloomTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showCookieDialog by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }
    var loginTab by remember { mutableIntStateOf(0) }
    var lanRunning by remember { mutableStateOf(false) }
    var lanStatusMsg by remember { mutableStateOf<String?>(null) }

    var showLogoutConfirm by remember { mutableStateOf(false) }

    val lanServer = remember {
        LanCookieServer(port = 9978) { received, ticketGuardJson ->
            authRepository.mergeCookieString(received, overwrite = true)
            if (ticketGuardJson.isNotBlank()) {
                authRepository.saveTicketGuardJson(ticketGuardJson)
            }
            if (CookieHelper.hasLoginSession(received)) {
                authRepository.exportCookieToDownloads(context)
            }
            scope.launch(Dispatchers.Main) {
                lanStatusMsg = if (CookieHelper.hasLoginSession(received)) {
                    if (ticketGuardJson.isNotBlank()) {
                        "已通过局域网收到登录 Cookie 与风控票据"
                    } else {
                        "已通过局域网收到登录 Cookie"
                    }
                } else {
                    "已收到 Cookie（未检测到 sessionid）"
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { lanServer.stop() }
    }

    if (!isLoggedIn) {
        // De-slopped Bloom Grass x Apple Glass login card: no icon tiles, concise copy
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "设置",
                    tint = tokens.textSecondary,
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "登录 DyPlus",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "同步关注、喜欢、收藏与历史记录",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                )
                Spacer(Modifier.height(22.dp))

                GlassCard(cornerRadius = 14.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(4.dp)) {
                        listOf("手机号登录", "Cookie 导入").forEachIndexed { idx, label ->
                            val selected = loginTab == idx
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                onClick = { loginTab = idx },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else tokens.textSecondary,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 10.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                GlassCard(cornerRadius = 22.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (loginTab == 0) {
                            Text(
                                text = "网页端验证码通道",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "原生手机号输入，支持滑块与前置相机 H5 人脸验证。",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(18.dp))
                            Button(
                                onClick = onOpenWebLogin,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                            ) {
                                Text("手机号验证码登录", fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Text(
                                text = "局域网推送 / 粘贴 Cookie",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "兼容 myDV 浏览器插件（9978 端口），电脑已登录可 1 秒同步。",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(18.dp))
                            Button(
                                onClick = {
                                    if (lanRunning) {
                                        lanServer.stop()
                                        lanRunning = false
                                        lanStatusMsg = null
                                    } else {
                                        val ok = lanServer.start()
                                        lanRunning = ok
                                        lanStatusMsg = if (ok) {
                                            "http://${LanCookieServer.getLocalIpAddress()}:9978/submit"
                                        } else {
                                            "9978 端口启动失败"
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                            ) {
                                Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (lanRunning) "关闭局域网接收 (:9978)" else "开启局域网接收 (:9978)", fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(10.dp))
                            FilledTonalButton(
                                onClick = { showCookieDialog = true },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("手动粘贴 Cookie")
                            }
                            Spacer(Modifier.height(8.dp))
                            TextButton(
                                onClick = {
                                    authRepository.importCookieFromDownloads(context)
                                        .onSuccess { hasLogin ->
                                            lanStatusMsg = if (hasLogin) "已从手机备份恢复登录" else "已导入备份（未检测到 sessionid）"
                                        }
                                        .onFailure { err ->
                                            lanStatusMsg = err.message ?: "未找到手机备份文件"
                                        }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("从手机永久备份恢复（Download/DyLite）")
                            }
                            lanStatusMsg?.let { msg ->
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    } else {
        LoggedInProfileContent(
            api = api,
            likeVersion = likeVersion,
            onOpenSettings = onOpenSettings,
            onOpenAuthor = onOpenAuthor,
            onPlayVideos = onPlayVideos,
            onLogoutClick = { showLogoutConfirm = true },
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("确认退出登录？") },
            text = { Text("退出后将切换为访客模式；如已备份凭证到手机，后续可在设置中一键恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    authRepository.logout()
                    showLogoutConfirm = false
                    Toast.makeText(context, "已退出登录", Toast.LENGTH_SHORT).show()
                }) {
                    Text("退出", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
            },
        )
    }

    if (showCookieDialog) {
        AlertDialog(
            onDismissRequest = { showCookieDialog = false },
            title = { Text("手动导入 Cookie") },
            text = {
                OutlinedTextField(
                    value = cookieInput,
                    onValueChange = { cookieInput = it },
                    placeholder = { Text("粘贴包含 sessionid 的 douyin.com Cookie") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (cookieInput.isNotBlank()) {
                        authRepository.mergeCookieString(cookieInput, overwrite = true)
                    }
                    cookieInput = ""
                    showCookieDialog = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showCookieDialog = false }) { Text("取消") }
            },
        )
    }
}

private class ProfileTabState {
    var videos by mutableStateOf<List<Aweme>>(emptyList())
    var nextCursor by mutableStateOf(0L)
    var hasMore by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var loadedOnce by mutableStateOf(false)
    var errorMsg by mutableStateOf<String?>(null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoggedInProfileContent(
    api: DouyinWebApi,
    likeVersion: Int,
    onOpenSettings: () -> Unit,
    onOpenAuthor: (Author) -> Unit,
    onPlayVideos: (List<Aweme>, Int) -> Unit,
    onLogoutClick: () -> Unit,
) {
    val tokens = LocalBloomTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var profile by remember { mutableStateOf(api.getCachedSelfProfile()) }
    var expandBio by remember { mutableStateOf(false) }
    val tabs = remember { listOf("作品", "喜欢", "收藏", "历史") }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val selectedTab = pagerState.currentPage
    val tabStates = remember { List(4) { ProfileTabState() } }
    var isRefreshing by remember { mutableStateOf(false) }
    // null = closed, 0 = following list, 1 = follower list
    var relationSheetTab by remember { mutableStateOf<Int?>(null) }

    fun loadTab(tabIdx: Int, reset: Boolean) {
        val state = tabStates[tabIdx]
        val secUid = profile?.secUid.orEmpty()
        if (state.loading) return
        scope.launch {
            state.loading = true
            state.errorMsg = null
            val cursor = if (reset) 0L else state.nextCursor
            val res = when (tabIdx) {
                0 -> if (secUid.isNotBlank()) api.getUserPosts(secUid, maxCursor = cursor)
                else Result.failure(IllegalStateException("正在获取用户信息…"))
                1 -> if (secUid.isNotBlank()) api.getFavoriteList(secUid, maxCursor = cursor)
                else Result.failure(IllegalStateException("正在获取用户信息…"))
                2 -> api.getCollectList(cursor = cursor)
                else -> api.getHistoryList(maxCursor = cursor)
            }
            res.onSuccess { resp ->
                val fresh = resp.awemeList.orEmpty().filter { it.isPlayableVideo }
                val existing = if (reset) emptySet() else state.videos.map { it.awemeId }.toSet()
                state.videos = if (reset) fresh else state.videos + fresh.filter { it.awemeId !in existing }
                state.nextCursor = if (resp.maxCursor > 0L) resp.maxCursor else resp.cursor
                state.hasMore = resp.hasMore && fresh.isNotEmpty()
                state.loadedOnce = true
                if (state.videos.isEmpty()) {
                    state.errorMsg = when (tabIdx) {
                        0 -> "还没有发布过作品"
                        1 -> "还没有点赞过的视频"
                        2 -> "还没有收藏的视频"
                        else -> "暂无观看历史"
                    }
                }
            }.onFailure { err ->
                state.errorMsg = err.message ?: "加载失败"
                if (reset && state.videos.isEmpty()) {
                    state.videos = emptyList()
                }
            }
            state.loading = false
            if (tabIdx == selectedTab) {
                isRefreshing = false
            }
        }
    }

    fun pullRefresh() {
        if (isRefreshing) return
        isRefreshing = true
        // Refresh profile header and active tab concurrently instead of sequential waterfall
        scope.launch {
            api.getSelfProfile().onSuccess { resp ->
                resp.user?.let { profile = it }
            }
        }
        loadTab(selectedTab, reset = true)
    }

    LaunchedEffect(Unit) {
        api.getSelfProfile().onSuccess { resp ->
            profile = resp.user
        }
    }

    // Load a tab only once when first visited (or when secUid becomes available for Posts/Likes)
    LaunchedEffect(selectedTab, profile?.secUid) {
        val state = tabStates[selectedTab]
        val needsSecUid = selectedTab == 0 || selectedTab == 1
        if (!state.loadedOnce && !state.loading && (!needsSecUid || !profile?.secUid.isNullOrBlank())) {
            loadTab(selectedTab, reset = true)
        }
    }

    // Auto-refresh the "喜欢" tab whenever the user likes/unlikes a video in the feed.
    LaunchedEffect(likeVersion) {
        if (likeVersion > 0 && !profile?.secUid.isNullOrBlank()) {
            tabStates[1].loadedOnce = false
            if (selectedTab == 1) {
                loadTab(1, reset = true)
            }
        }
    }

    val statusBarHeightPx = WindowInsets.statusBars.getTop(LocalDensity.current)
    var maxCollapsePx by remember { mutableFloatStateOf(0f) }
    var headerOffsetPx by remember { mutableFloatStateOf(0f) }
    val collapsingConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy < 0f && maxCollapsePx > 0f && headerOffsetPx > -maxCollapsePx) {
                    val newOffset = (headerOffsetPx + dy).coerceIn(-maxCollapsePx, 0f)
                    val consumed = newOffset - headerOffsetPx
                    headerOffsetPx = newOffset
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                val dy = available.y
                if (dy > 0f && maxCollapsePx > 0f && headerOffsetPx < 0f) {
                    val newOffset = (headerOffsetPx + dy).coerceIn(-maxCollapsePx, 0f)
                    val consumedY = newOffset - headerOffsetPx
                    headerOffsetPx = newOffset
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        val accent = MaterialTheme.colorScheme.primary
        val avatarShape = remember { ScallopedCookieShape(lobes = 10, amplitudeFraction = 0.055f) }
        val headerAlpha = if (maxCollapsePx > 0f) {
            (1f + headerOffsetPx / maxCollapsePx).coerceIn(0f, 1f)
        } else 1f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            accent.copy(alpha = 0.20f * headerAlpha),
                            tokens.bgLayer1.copy(alpha = 0.65f * headerAlpha),
                            tokens.bgBase,
                        )
                    )
                )
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val fullH = placeable.height
                    val minH = statusBarHeightPx.coerceAtMost(fullH)
                    val collapseRange = (fullH - minH).coerceAtLeast(0).toFloat()
                    maxCollapsePx = collapseRange
                    if (headerOffsetPx < -collapseRange) headerOffsetPx = -collapseRange
                    val visibleH = (fullH + headerOffsetPx.roundToInt()).coerceIn(minH, fullH)
                    layout(placeable.width, visibleH) {
                        placeable.placeRelative(0, headerOffsetPx.roundToInt())
                    }
                }
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .graphicsLayer { alpha = headerAlpha },
        ) {
            // Top-right action icons: Logout & Settings
            Row(
                modifier = Modifier.align(Alignment.TopEnd),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(tokens.bgLayer2.copy(alpha = 0.72f))
                        .clickable(onClick = onLogoutClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = "退出登录",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(tokens.bgLayer2.copy(alpha = 0.72f))
                        .clickable(onClick = onOpenSettings),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "设置",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Centered Expressive Scalloped Avatar + Big Nickname + Bio + 4-column Stats
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp, bottom = 8.dp, start = 12.dp, end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AsyncImage(
                    model = profile?.avatarLargeUrl?.takeIf { it.isNotBlank() } ?: profile?.avatarUrl.orEmpty(),
                    contentDescription = profile?.nickname,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(96.dp)
                        .clip(avatarShape)
                        .background(tokens.bgLayer2),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = profile?.nickname?.ifBlank { "抖音用户" } ?: "抖音用户",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val displayId = profile?.displayId.orEmpty()
                val ipLoc = profile?.ipLocation.orEmpty()
                if (displayId.isNotBlank() || ipLoc.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (displayId.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("douyin_id", displayId))
                                        Toast.makeText(context, "已复制抖音号：$displayId", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "抖音号：$displayId",
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary.copy(alpha = 0.85f),
                                    maxLines = 1,
                                )
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "复制抖音号",
                                    tint = tokens.textSecondary.copy(alpha = 0.7f),
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }
                        if (ipLoc.isNotBlank()) {
                            Text(
                                text = ipLoc,
                                fontSize = 12.sp,
                                color = tokens.textSecondary.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (!profile?.signature.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = profile?.signature?.trim().orEmpty(),
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        color = tokens.textPrimary.copy(alpha = 0.76f),
                        textAlign = TextAlign.Center,
                        maxLines = if (expandBio) 8 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { expandBio = !expandBio },
                    )
                }

                Spacer(Modifier.height(18.dp))

                // Borderless 4-column centered stats: 作品 / 关注 / 粉丝 / 获赞
                val worksCount = (profile?.awemeCount ?: 0).takeIf { it > 0 }?.toLong()
                    ?: tabStates[0].videos.size.toLong()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatCell(
                        label = "作品",
                        value = formatProfileStat(worksCount),
                        onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                    )
                    StatCell(
                        label = "关注",
                        value = formatProfileStat(profile?.followingCount ?: 0L),
                        onClick = { if (profile != null) relationSheetTab = 0 },
                    )
                    StatCell(
                        label = "粉丝",
                        value = formatProfileStat(profile?.followerCount ?: 0L),
                        onClick = { if (profile != null) relationSheetTab = 1 },
                    )
                    StatCell(
                        label = "获赞",
                        value = formatProfileStat(profile?.totalFavorited ?: 0L),
                    )
                }
            }
        }

        // Sleek 4-tab bar: 作品 / 喜欢 / 收藏 / 历史
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { idx, title ->
                val selected = selectedTab == idx
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { scope.launch { pagerState.animateScrollToPage(idx) } }
                        .padding(vertical = 8.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) tokens.textPrimary else tokens.textSecondary,
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .width(22.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    )
                }
            }
        }
        HorizontalDivider(color = tokens.morandi.copy(alpha = 0.10f))

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { pullRefresh() },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(collapsingConnection),
            ) { pageTab ->
                val pageState = tabStates[pageTab]
                val videos = pageState.videos
                val loading = pageState.loading
                val hasMore = pageState.hasMore
                val errorMsg = pageState.errorMsg

                when {
                    loading && videos.isEmpty() && !isRefreshing -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 2.5.dp)
                        }
                    }
                    videos.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = errorMsg ?: "暂无内容",
                                    color = tokens.textSecondary,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(12.dp))
                                FilledTonalButton(onClick = { loadTab(pageTab, reset = true) }) {
                                    Text("刷新重试")
                                }
                            }
                        }
                    }
                    else -> {
                        val gridState = rememberLazyGridState()
                        val shouldLoadMore by remember(pageTab, videos.size, hasMore, loading) {
                            derivedStateOf {
                                val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                                hasMore && !loading && videos.isNotEmpty() && lastVisible >= videos.size - 4
                            }
                        }
                        LaunchedEffect(shouldLoadMore) {
                            if (shouldLoadMore) {
                                loadTab(pageTab, reset = false)
                            }
                        }

                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(videos, key = { idx, item -> "${pageTab}_${item.awemeId}_$idx" }) { index, item ->
                                VideoGridCard(aweme = item, onClick = { onPlayVideos(videos, index) })
                            }
                            item(span = { GridItemSpan(2) }, key = "footer_$pageTab") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when {
                                        loading -> CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        hasMore -> TextButton(onClick = { loadTab(pageTab, reset = false) }) {
                                            Text("加载更多")
                                        }
                                        else -> Text(
                                            text = "已加载全部（共 ${videos.size} 条）",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.textSecondary.copy(alpha = 0.65f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    relationSheetTab?.let { initialTab ->
        val me = profile
        if (me != null) {
            UserRelationsSheet(
                uid = me.uid,
                secUid = me.secUid,
                initialTab = initialTab,
                api = api,
                onDismiss = { relationSheetTab = null },
                onSelectAuthor = { author ->
                    relationSheetTab = null
                    onOpenAuthor(author)
                },
            )
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
) {
    val tokens = LocalBloomTokens.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .let { base -> if (onClick != null) base.clickable { onClick() } else base }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = value,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            color = tokens.textPrimary,
        )
        Text(
            text = label,
            fontSize = 12.sp,
            color = tokens.textSecondary.copy(alpha = 0.8f),
        )
    }
}

private fun formatProfileStat(n: Long): String = when {
    n >= 100_000_000L -> String.format("%.1f亿", n / 100_000_000.0)
    n >= 10_000L -> String.format("%.1f万", n / 10_000.0)
    n >= 1_000L -> String.format("%.1fk", n / 1_000.0)
    else -> n.toString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UserRelationsSheet(
    uid: String,
    secUid: String,
    initialTab: Int,
    api: DouyinWebApi,
    onDismiss: () -> Unit,
    onSelectAuthor: (Author) -> Unit,
) {
    val tokens = LocalBloomTokens.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(initialTab) }
    var users by remember { mutableStateOf<List<Author>>(emptyList()) }
    var nextMinTime by remember { mutableStateOf(0L) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun load(reset: Boolean) {
        scope.launch {
            loading = true
            errorMsg = null
            val cursorTime = if (reset) 0L else nextMinTime
            val res = if (activeTab == 0) {
                api.getFollowingList(uid = uid, secUid = secUid, maxTime = cursorTime, count = 20)
            } else {
                api.getFollowerList(uid = uid, secUid = secUid, maxTime = cursorTime, count = 20)
            }
            res.onSuccess { resp ->
                val fresh = if (activeTab == 0) resp.followings.orEmpty() else resp.followers.orEmpty()
                val existing = if (reset) emptySet() else users.map { it.uid.ifBlank { it.secUid } }.toSet()
                users = if (reset) fresh else users + fresh.filter { it.uid.ifBlank { it.secUid } !in existing }
                nextMinTime = resp.minTime
                hasMore = resp.hasMore && fresh.isNotEmpty()
                if (users.isEmpty()) errorMsg = if (activeTab == 0) "暂无关注" else "暂无粉丝"
            }.onFailure { err ->
                errorMsg = err.message ?: "加载失败"
                if (reset) users = emptyList()
            }
            loading = false
        }
    }

    LaunchedEffect(activeTab) {
        users = emptyList()
        nextMinTime = 0L
        hasMore = false
        load(reset = true)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = tokens.bgLayer2,
        contentColor = tokens.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    listOf("关注", "粉丝").forEachIndexed { idx, label ->
                        val sel = activeTab == idx
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clickable { if (activeTab != idx) activeTab = idx }
                                .padding(vertical = 6.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) tokens.textPrimary else tokens.textSecondary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .width(20.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                            )
                        }
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = tokens.textSecondary)
                }
            }
            HorizontalDivider(color = tokens.morandi.copy(alpha = 0.12f))

            when {
                loading && users.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 2.5.dp)
                    }
                }
                users.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(errorMsg ?: "暂无内容", color = tokens.textSecondary, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(12.dp))
                            FilledTonalButton(onClick = { load(reset = true) }) { Text("重试") }
                        }
                    }
                }
                else -> {
                    val listState = rememberLazyListState()
                    val shouldLoadMoreUsers by remember(users.size, hasMore, loading) {
                        derivedStateOf {
                            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            hasMore && !loading && users.isNotEmpty() && lastVisible >= users.size - 4
                        }
                    }
                    LaunchedEffect(shouldLoadMoreUsers) {
                        if (shouldLoadMoreUsers) {
                            load(reset = false)
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(users, key = { it.uid.ifBlank { it.secUid.ifBlank { it.hashCode().toString() } } }) { u ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(tokens.bgLayer1.copy(alpha = 0.65f))
                                    .clickable { onSelectAuthor(u) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    model = u.avatarUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(tokens.bgLayer2)
                                        .border(1.dp, tokens.morandi.copy(alpha = 0.2f), CircleShape),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = u.nickname.ifBlank { "抖音用户" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                    )
                                    val sub = u.signature.ifBlank {
                                        if (u.followerCount > 0) "粉丝 ${formatCount(u.followerCount)}" else "点击查看 TA 的作品"
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = tokens.textSecondary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (hasMore) {
                            item(key = "load_more_users") {
                                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    if (loading) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    } else {
                                        TextButton(onClick = { load(reset = false) }) { Text("加载更多") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
