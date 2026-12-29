package com.angus.dylite.ui.feed

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.ModeComment
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.model.MixInfo
import com.angus.dylite.core.network.DouyinWebApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val MixSheetBg = Color(0xFF141816)
private val MixCardBg = Color(0xFF222724)
private val MixActiveCardBg = Color(0xFF217A4A)
private val MixHeaderIconBg = Color(0xFF2FA366)
private val MixAccent = Color(0xFF7AD6AE)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixCollectionSheet(
    mixInfo: MixInfo,
    currentAwemeId: String,
    api: DouyinWebApi,
    onSelectEpisode: (List<Aweme>, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var episodes by remember(mixInfo.mixId) { mutableStateOf<List<Aweme>>(emptyList()) }
    var cursor by remember(mixInfo.mixId) { mutableLongStateOf(0L) }
    var hasMore by remember(mixInfo.mixId) { mutableStateOf(true) }
    var loading by remember(mixInfo.mixId) { mutableStateOf(false) }
    var errorMsg by remember(mixInfo.mixId) { mutableStateOf<String?>(null) }
    var isMixCollected by remember(mixInfo.mixId) { mutableStateOf(mixInfo.isCollected) }
    var collectingInFlight by remember(mixInfo.mixId) { mutableStateOf(false) }
    var didLocateCurrent by remember(mixInfo.mixId, currentAwemeId) { mutableStateOf(false) }
    var autoLocatePages by remember(mixInfo.mixId, currentAwemeId) { mutableStateOf(0) }

    fun loadEpisodes(reset: Boolean) {
        if (loading) return
        scope.launch {
            loading = true
            errorMsg = null
            val nextCursor = if (reset) 0L else cursor
            api.getMixAwemeList(
                mixId = mixInfo.mixId,
                cursor = nextCursor,
                count = 20,
                refererAwemeId = currentAwemeId,
            ).onSuccess { resp ->
                val incoming = resp.awemeList.orEmpty().filter { it.isPlayableVideo && it.awemeId.isNotBlank() }
                episodes = if (reset) {
                    incoming
                } else {
                    val existingIds = episodes.map { it.awemeId }.toHashSet()
                    episodes + incoming.filter { it.awemeId !in existingIds }
                }
                cursor = resp.cursor
                hasMore = resp.hasMore && incoming.isNotEmpty()
                if (episodes.isEmpty()) {
                    errorMsg = resp.statusMsg.ifBlank { "暂未获取到合集剧集" }
                }
            }.onFailure { err ->
                if (episodes.isEmpty()) {
                    errorMsg = err.message ?: "加载合集失败"
                }
            }
            loading = false
        }
    }

    LaunchedEffect(mixInfo.mixId) {
        loadEpisodes(reset = true)
    }

    // Auto-locate the currently playing episode (even across pages) and scroll it into center view
    LaunchedEffect(episodes.size, loading, hasMore, currentAwemeId) {
        if (didLocateCurrent || loading || episodes.isEmpty()) return@LaunchedEffect
        val idx = episodes.indexOfFirst { it.awemeId == currentAwemeId }
        if (idx >= 0) {
            // Item 0 in LazyColumn is mix_header, so episode `idx` is at item `idx + 1`.
            // Scrolling to `idx` places the previous episode above and centers the active card.
            val targetItem = if (idx == 0) 0 else idx
            runCatching { listState.scrollToItem(targetItem) }
            didLocateCurrent = true
        } else if (hasMore && autoLocatePages < 6) {
            autoLocatePages++
            loadEpisodes(reset = false)
        } else {
            didLocateCurrent = true
        }
    }

    val currentEpisodeNum = remember(episodes, currentAwemeId, mixInfo) {
        val idx = episodes.indexOfFirst { it.awemeId == currentAwemeId }
        val fromItem = episodes.getOrNull(idx)?.mixInfo?.statis?.currentEpisode?.takeIf { it > 0L }
        fromItem
            ?: mixInfo.statis?.currentEpisode?.takeIf { it > 0L }
            ?: if (idx >= 0) (idx + 1L) else 0L
    }
    val totalEpisodes = remember(episodes.size, mixInfo) {
        mixInfo.totalEpisodes.coerceAtLeast(episodes.size.toLong())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MixSheetBg,
        contentColor = Color.White,
        scrimColor = Color.Transparent,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.60f)
                .navigationBarsPadding(),
        ) {
            // Top centered drag pill only — keeps full space for cards when scrolled
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.28f)),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    loading && episodes.isEmpty() -> {
                        CircularProgressIndicator(
                            color = MixAccent,
                            strokeWidth = 2.4.dp,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    episodes.isEmpty() -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = errorMsg ?: "暂无剧集",
                                color = Color.White.copy(alpha = 0.65f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { loadEpisodes(reset = true) }) {
                                Text("重试", color = MixAccent)
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            // Scrollable collection header (scrolls away naturally when viewing deeper episodes)
                            item(key = "mix_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 2.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(MixHeaderIconBg),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Layers,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(21.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(11.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "合集 · ${mixInfo.mixName.ifBlank { "作品合集" }}",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val progressText = buildString {
                                            if (currentEpisodeNum > 0L) append("第 $currentEpisodeNum 集")
                                            if (totalEpisodes > 0L) {
                                                if (isNotEmpty()) append(" / ")
                                                append("共 $totalEpisodes 集")
                                            }
                                        }
                                        if (progressText.isNotBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = progressText,
                                                fontSize = 12.sp,
                                                color = Color.White.copy(alpha = 0.62f),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        IconButton(
                                            onClick = {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                val shareText = "合集 · ${mixInfo.mixName} https://www.douyin.com/collection/${mixInfo.mixId}"
                                                cm.setPrimaryClip(ClipData.newPlainText("douyin_mix", shareText))
                                                Toast.makeText(context, "已复制合集链接", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.1f)),
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.Reply,
                                                contentDescription = "分享合集",
                                                tint = Color.White.copy(alpha = 0.88f),
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .graphicsLayer { scaleX = -1f },
                                            )
                                        }
                                        IconButton(
                                            enabled = !collectingInFlight,
                                            onClick = {
                                                val target = !isMixCollected
                                                val prev = isMixCollected
                                                isMixCollected = target
                                                collectingInFlight = true
                                                scope.launch {
                                                    api.collectMix(mixInfo.mixId, collect = target)
                                                        .onSuccess {
                                                            Toast.makeText(
                                                                context,
                                                                if (target) "已收藏合集" else "已取消收藏合集",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                        .onFailure { err ->
                                                            if (err is CancellationException) return@onFailure
                                                            isMixCollected = prev
                                                            Toast.makeText(
                                                                context.applicationContext,
                                                                err.message ?: "操作失败",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                    collectingInFlight = false
                                                }
                                            },
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isMixCollected) MixHeaderIconBg.copy(alpha = 0.28f)
                                                    else Color.White.copy(alpha = 0.1f)
                                                ),
                                        ) {
                                            Icon(
                                                imageVector = if (isMixCollected) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                                contentDescription = if (isMixCollected) "已收藏合集" else "收藏合集",
                                                tint = if (isMixCollected) Color(0xFFFFCA28) else Color.White.copy(alpha = 0.88f),
                                                modifier = Modifier.size(17.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            itemsIndexed(
                                items = episodes,
                                key = { idx, item -> "${item.awemeId}_$idx" },
                            ) { index, ep ->
                                val isCurrent = ep.awemeId == currentAwemeId
                                val episodeNumber = ep.mixInfo?.statis?.currentEpisode?.takeIf { it > 0L }
                                    ?: (index + 1L)
                                MixEpisodeCard(
                                    ep = ep,
                                    episodeNumber = episodeNumber,
                                    isCurrent = isCurrent,
                                    onClick = { onSelectEpisode(episodes, index) },
                                )
                            }

                            item(key = "mix_footer") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when {
                                        loading -> CircularProgressIndicator(
                                            color = MixAccent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        hasMore -> TextButton(onClick = { loadEpisodes(reset = false) }) {
                                            Text("加载更多剧集", color = MixAccent)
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
                }
            }
        }
    }
}

@Composable
private fun MixEpisodeCard(
    ep: Aweme,
    episodeNumber: Long,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (isCurrent) MixActiveCardBg else MixCardBg)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left portrait cover
        Box(
            modifier = Modifier
                .size(width = 74.dp, height = 104.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1A1D1B)),
        ) {
            if (ep.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = ep.coverUrl,
                    contentDescription = ep.desc,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        // Right metadata stack
        Column(
            modifier = Modifier
                .weight(1f)
                .height(104.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top episode pill
            if (isCurrent) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFFF3FBF6))
                        .padding(horizontal = 10.dp, vertical = 3.5.dp),
                ) {
                    AnimatedAudioWaveBars(
                        color = Color(0xFF165232),
                    )
                    Text(
                        text = "正在播放 · 第 $episodeNumber 集",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF165232),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 3.5.dp),
                ) {
                    Text(
                        text = "第 $episodeNumber 集",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.82f),
                    )
                }
            }

            // 2-line title
            Text(
                text = ep.desc.ifBlank { "第 $episodeNumber 集" },
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = Color.White.copy(alpha = if (isCurrent) 0.99f else 0.92f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // Author + date + duration
            val metaText = buildString {
                val author = ep.author.nickname.trim()
                if (author.isNotBlank()) append("@$author")
                if (ep.createTime > 0L) {
                    if (isNotEmpty()) append("  ")
                    append(formatMixDate(ep.createTime))
                }
                if (ep.video.duration > 0) {
                    if (isNotEmpty()) append(" · ")
                    append(formatMixDuration(ep.video.duration.toLong()))
                }
            }
            if (metaText.isNotBlank()) {
                Text(
                    text = metaText,
                    fontSize = 11.5.sp,
                    color = Color.White.copy(alpha = if (isCurrent) 0.85f else 0.56f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Likes & comments row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = if (isCurrent) 0.9f else 0.56f),
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = formatMixStat(ep.statistics.diggCount),
                        fontSize = 11.5.sp,
                        color = Color.White.copy(alpha = if (isCurrent) 0.92f else 0.64f),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ModeComment,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = if (isCurrent) 0.9f else 0.56f),
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = formatMixStat(ep.statistics.commentCount),
                        fontSize = 11.5.sp,
                        color = Color.White.copy(alpha = if (isCurrent) 0.92f else 0.64f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AnimatedAudioWaveBars(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "mix_audio_wave")
    val bar1 by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar1",
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 0.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar2",
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.42f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar3",
    )
    val bar4 by transition.animateFloat(
        initialValue = 0.78f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 390, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar4",
    )

    val maxHeight = 11.dp
    Row(
        modifier = modifier.height(maxHeight),
        horizontalArrangement = Arrangement.spacedBy(1.6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(bar1, bar2, bar3, bar4).forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(maxHeight * fraction)
                    .clip(RoundedCornerShape(999.dp))
                    .background(color),
            )
        }
    }
}

private fun formatMixStat(count: Long): String = when {
    count >= 100_000_000L -> String.format("%.1f亿", count / 100_000_000.0)
    count >= 10_000L -> String.format("%.1f万", count / 10_000.0)
    count >= 1_000L -> String.format("%.1fk", count / 1_000.0)
    else -> formatCount(count)
}

private fun formatMixDate(createTimeSec: Long): String {
    return runCatching {
        val fmt = SimpleDateFormat("yyyy/MM/dd", Locale.CHINA)
        fmt.format(Date(createTimeSec * 1000L))
    }.getOrDefault("")
}

private fun formatMixDuration(ms: Long): String {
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
