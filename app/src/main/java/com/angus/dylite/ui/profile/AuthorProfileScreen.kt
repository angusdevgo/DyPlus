package com.angus.dylite.ui.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.angus.dylite.core.model.Author
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.ui.theme.DyDotLoadingIndicator
import com.angus.dylite.ui.theme.LocalBloomTokens
import com.angus.dylite.ui.theme.ScallopedCookieShape
import kotlinx.coroutines.launch

@Composable
fun AuthorProfileScreen(
    initialAuthor: Author,
    api: DouyinWebApi,
    onBack: () -> Unit,
    onPlayVideos: (List<Aweme>, Int) -> Unit,
) {
    val tokens = LocalBloomTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()

    var author by remember(initialAuthor.secUid, initialAuthor.uid) { mutableStateOf(initialAuthor) }
    var expandBio by remember(initialAuthor.secUid) { mutableStateOf(false) }
    var videos by remember(initialAuthor.secUid) { mutableStateOf<List<Aweme>>(emptyList()) }
    var nextCursor by remember(initialAuthor.secUid) { mutableLongStateOf(0L) }
    var hasMore by remember(initialAuthor.secUid) { mutableStateOf(false) }
    var loading by remember(initialAuthor.secUid) { mutableStateOf(true) }
    var errorMsg by remember(initialAuthor.secUid) { mutableStateOf<String?>(null) }

    fun loadWorks(reset: Boolean) {
        if (author.secUid.isBlank()) {
            loading = false
            errorMsg = "缺少作者标识"
            return
        }
        scope.launch {
            loading = true
            errorMsg = null
            val cursor = if (reset) 0L else nextCursor
            api.getUserPosts(secUid = author.secUid, maxCursor = cursor, count = 21)
                .onSuccess { resp ->
                    val fresh = resp.awemeList.orEmpty().filter { it.isPlayableVideo && it.awemeId.isNotBlank() }
                    val existing = if (reset) emptySet() else videos.map { it.awemeId }.toSet()
                    videos = if (reset) fresh else videos + fresh.filter { it.awemeId !in existing }
                    nextCursor = resp.maxCursor
                    hasMore = resp.hasMore && fresh.isNotEmpty()
                    if (videos.isEmpty()) errorMsg = "暂无公开作品"
                }
                .onFailure { err ->
                    if (reset) errorMsg = err.message ?: "加载作品失败"
                }
            loading = false
        }
    }

    LaunchedEffect(initialAuthor.secUid) {
        if (initialAuthor.secUid.isNotBlank()) {
            launch {
                api.getOtherUserProfile(initialAuthor.secUid).onSuccess { resp ->
                    resp.user?.let { full ->
                        author = full.copy(
                            nickname = full.nickname.ifBlank { author.nickname },
                            signature = full.signature.ifBlank { author.signature },
                            secUid = full.secUid.ifBlank { author.secUid },
                            uid = full.uid.ifBlank { author.uid },
                        )
                    }
                }
            }
        }
        loadWorks(reset = true)
    }

    // Auto-load next page when scrolling close to the bottom
    val shouldLoadMore by remember {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible >= total - 6
        }
    }
    LaunchedEffect(shouldLoadMore, hasMore, loading) {
        if (shouldLoadMore && hasMore && !loading) {
            loadWorks(reset = false)
        }
    }

    val accent = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.bgBase)
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(1.5.dp),
            verticalArrangement = Arrangement.spacedBy(1.5.dp),
        ) {
            // Full-bleed header banner + author profile info
            item(key = "author_header", span = { GridItemSpan(3) }) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Subtle bloom-grass dark gradient top banner
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        accent.copy(alpha = 0.22f),
                                        tokens.bgLayer1.copy(alpha = 0.72f),
                                        tokens.bgBase,
                                    )
                                )
                            )
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Top navigation row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(tokens.bgLayer2.copy(alpha = 0.75f))
                                        .clickable { onBack() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "返回",
                                        tint = tokens.textPrimary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (author.secUid.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(tokens.bgLayer2.copy(alpha = 0.75f))
                                                .clickable {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    cm.setPrimaryClip(
                                                        ClipData.newPlainText("douyin_user", "https://www.douyin.com/user/${author.secUid}")
                                                    )
                                                    Toast.makeText(context, "已复制主页链接", Toast.LENGTH_SHORT).show()
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Link,
                                                contentDescription = "复制主页链接",
                                                tint = tokens.textPrimary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(tokens.bgLayer2.copy(alpha = 0.75f))
                                            .clickable { loadWorks(reset = true) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "刷新",
                                            tint = tokens.textPrimary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            // Centered Expressive Scalloped Avatar + Big Nickname + Centered Bio + 4-column Stats (Reference Image 3)
                            val avatarShape = remember { ScallopedCookieShape(lobes = 10, amplitudeFraction = 0.055f) }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AsyncImage(
                                    model = author.avatarLargeUrl.ifBlank { author.avatarUrl },
                                    contentDescription = author.nickname,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(104.dp)
                                        .clip(avatarShape)
                                        .background(tokens.bgLayer2),
                                )
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    text = author.nickname.ifBlank { "抖音用户" },
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )

                                val metaParts = buildList {
                                    if (author.displayId.isNotBlank()) add("抖音号：${author.displayId}")
                                    if (author.ipLocation.isNotBlank()) add(author.ipLocation)
                                }
                                if (metaParts.isNotEmpty()) {
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = metaParts.joinToString(" · "),
                                        fontSize = 12.sp,
                                        color = Color.White.copy(alpha = 0.52f),
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (author.signature.isNotBlank()) {
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = author.signature.trim(),
                                        fontSize = 13.5.sp,
                                        color = Color.White.copy(alpha = 0.78f),
                                        lineHeight = 20.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = if (expandBio) 12 else 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { expandBio = !expandBio },
                                    )
                                }

                                Spacer(Modifier.height(20.dp))

                                // Clean borderless centered 4-column stats: 作品 / 关注 / 粉丝 / 获赞
                                val worksCount = if (author.awemeCount > 0) author.awemeCount.toLong() else videos.size.toLong()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AuthorStatItem(
                                        value = formatAuthorCount(worksCount),
                                        label = "作品",
                                    )
                                    AuthorStatItem(
                                        value = formatAuthorCount(author.followingCount),
                                        label = "关注",
                                    )
                                    AuthorStatItem(
                                        value = formatAuthorCount(author.followerCount),
                                        label = "粉丝",
                                    )
                                    AuthorStatItem(
                                        value = formatAuthorCount(author.totalFavorited),
                                        label = "获赞",
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }

                    // Works section tab bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val countText = when {
                                author.awemeCount > 0 -> "作品 ${author.awemeCount}"
                                videos.isNotEmpty() -> "作品 ${videos.size}${if (hasMore) "+" else ""}"
                                else -> "作品"
                            }
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(26.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(accent)
                            )
                        }
                    }
                    HorizontalDivider(color = tokens.morandi.copy(alpha = 0.14f))
                    Spacer(Modifier.height(1.5.dp))
                }
            }

            when {
                loading && videos.isEmpty() -> {
                    item(key = "loading_state", span = { GridItemSpan(3) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            DyDotLoadingIndicator(size = 44.dp)
                        }
                    }
                }
                videos.isEmpty() -> {
                    item(key = "empty_state", span = { GridItemSpan(3) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = errorMsg ?: "暂无公开作品",
                                    color = tokens.textSecondary,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(12.dp))
                                FilledTonalButton(onClick = { loadWorks(reset = true) }) {
                                    Text("重试")
                                }
                            }
                        }
                    }
                }
                else -> {
                    itemsIndexed(videos, key = { _, item -> item.awemeId }) { idx, item ->
                        CompactWorkTile(
                            aweme = item,
                            onClick = { onPlayVideos(videos, idx) },
                        )
                    }

                    if (hasMore || loading) {
                        item(key = "footer_loader", span = { GridItemSpan(3) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = accent,
                                )
                            }
                        }
                    } else {
                        item(key = "footer_end", span = { GridItemSpan(3) }) {
                            Text(
                                text = "已加载全部作品",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textSecondary.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorStatItem(value: String, label: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = value,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Text(
            text = label,
            fontSize = 12.sp,
            color = Color.White.copy(alpha = 0.56f),
        )
    }
}

@Composable
private fun CompactWorkTile(
    aweme: Aweme,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.75f)
            .background(Color(0xFF141816))
            .clickable { onClick() }
    ) {
        AsyncImage(
            model = aweme.coverUrl,
            contentDescription = aweme.desc,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Bottom legibility gradient
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(44.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f))
                    )
                )
        )
        // Bottom-left like count
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Default.FavoriteBorder,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = formatAuthorCount(aweme.statistics.diggCount),
                color = Color.White.copy(alpha = 0.94f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        // Bottom-right duration
        val sec = aweme.video.duration / 1000L
        if (sec > 0L) {
            val durText = if (sec >= 3600L) {
                "%d:%02d:%02d".format(sec / 3600L, (sec % 3600L) / 60L, sec % 60L)
            } else {
                "%02d:%02d".format(sec / 60L, sec % 60L)
            }
            Text(
                text = durText,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 6.dp),
            )
        }
    }
}

private fun formatAuthorCount(n: Long): String = when {
    n >= 100_000_000L -> String.format("%.1f亿", n / 100_000_000.0)
    n >= 10_000L -> String.format("%.1f万", n / 10_000.0)
    n >= 1_000L -> String.format("%.1fk", n / 1_000.0)
    else -> n.toString()
}
