package com.angus.dylite.ui.comments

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.rounded.ModeComment
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.angus.dylite.core.model.Author
import com.angus.dylite.core.model.Comment
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.ui.feed.formatCount
import com.angus.dylite.ui.theme.LocalBloomTokens
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ReplyState(
    val items: List<Comment> = emptyList(),
    val cursor: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val expanded: Boolean = true,
)

private data class ReplyTarget(
    val rootCid: String,
    val replyToCid: String,
    val nickname: String,
)

private data class CommentMediaItem(
    val thumbUrl: String,
    val fullUrl: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    awemeId: String,
    api: DouyinWebApi,
    onDismiss: () -> Unit,
) {
    val tokens = LocalBloomTokens.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var comments by remember(awemeId) { mutableStateOf<List<Comment>>(emptyList()) }
    var cursor by remember(awemeId) { mutableIntStateOf(0) }
    var hasMore by remember(awemeId) { mutableStateOf(false) }
    var total by remember(awemeId) { mutableIntStateOf(0) }
    var loading by remember(awemeId) { mutableStateOf(true) }
    var errorMsg by remember(awemeId) { mutableStateOf<String?>(null) }

    var inputText by remember(awemeId) { mutableStateOf("") }
    var sending by remember(awemeId) { mutableStateOf(false) }
    var replyTarget by remember(awemeId) { mutableStateOf<ReplyTarget?>(null) }
    var previewImageUrl by remember(awemeId) { mutableStateOf<String?>(null) }

    val likedMap = remember(awemeId) { mutableStateMapOf<String, Boolean>() }
    val repliesMap = remember(awemeId) { mutableStateMapOf<String, ReplyState>() }

    fun loadPage(nextCursor: Int) {
        scope.launch {
            loading = true
            errorMsg = null
            api.getComments(awemeId, cursor = nextCursor, count = 20)
                .onSuccess { resp ->
                    val list = resp.comments.orEmpty()
                    comments = if (nextCursor == 0) list else {
                        val existing = comments.map { it.cid }.toSet()
                        comments + list.filter { it.cid !in existing }
                    }
                    cursor = resp.cursor
                    hasMore = resp.hasMore && list.isNotEmpty()
                    if (resp.total > 0) total = resp.total
                }
                .onFailure { errorMsg = it.message ?: "评论加载失败" }
            loading = false
        }
    }

    fun loadReplies(commentId: String, forceFetchMore: Boolean = false) {
        val prev = repliesMap[commentId] ?: ReplyState()
        if (prev.loading) return
        // If already fetched and currently collapsed, re-expand instantly without re-fetching
        if (!forceFetchMore && prev.items.isNotEmpty() && !prev.expanded) {
            repliesMap[commentId] = prev.copy(expanded = true)
            return
        }
        repliesMap[commentId] = prev.copy(loading = true, expanded = true)
        scope.launch {
            api.getCommentReplies(awemeId, commentId, cursor = prev.cursor, count = 10)
                .onSuccess { resp ->
                    val fresh = resp.comments.orEmpty()
                    val existing = prev.items.map { it.cid }.toSet()
                    repliesMap[commentId] = ReplyState(
                        items = prev.items + fresh.filter { it.cid !in existing },
                        cursor = resp.cursor,
                        hasMore = resp.hasMore && fresh.isNotEmpty(),
                        loading = false,
                        expanded = true,
                    )
                    if (fresh.isEmpty() && prev.items.isEmpty()) {
                        Toast.makeText(context, "暂无更多回复", Toast.LENGTH_SHORT).show()
                    }
                }
                .onFailure { err ->
                    repliesMap[commentId] = prev.copy(loading = false)
                    Toast.makeText(context, err.message ?: "回复加载失败", Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun collapseReplies(commentId: String) {
        val prev = repliesMap[commentId] ?: return
        repliesMap[commentId] = prev.copy(expanded = false)
    }

    fun toggleCommentLike(cid: String) {
        val targetLike = likedMap[cid] != true
        likedMap[cid] = targetLike
        scope.launch {
            api.diggComment(awemeId, cid, like = targetLike)
                .onFailure { err ->
                    likedMap[cid] = !targetLike
                    Toast.makeText(context, err.message ?: "点赞失败", Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun sendComment() {
        val text = inputText.trim()
        if (text.isBlank() || sending) return
        val target = replyTarget
        sending = true
        scope.launch {
            api.publishComment(
                awemeId = awemeId,
                text = text,
                replyId = target?.rootCid.orEmpty(),
                replyToReplyId = if (target != null && target.replyToCid != target.rootCid) target.replyToCid else "",
            ).onSuccess { resp ->
                val created = resp.comment ?: Comment(
                    cid = "local_${System.currentTimeMillis()}",
                    text = text,
                    createTime = System.currentTimeMillis() / 1000L,
                    user = Author(nickname = "我"),
                    replyToUsername = if (target != null && target.replyToCid != target.rootCid) target.nickname else "",
                )
                if (target != null) {
                    val prev = repliesMap[target.rootCid] ?: ReplyState()
                    repliesMap[target.rootCid] = prev.copy(items = listOf(created) + prev.items)
                    comments = comments.map { c ->
                        if (c.cid == target.rootCid) c.copy(replyCount = c.replyCount + 1) else c
                    }
                } else {
                    comments = listOf(created) + comments
                }
                total += 1
                inputText = ""
                replyTarget = null
                Toast.makeText(context, if (target != null) "回复已发送" else "评论已发送", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "发送失败", Toast.LENGTH_SHORT).show()
            }
            sending = false
        }
    }

    LaunchedEffect(awemeId) { loadPage(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        scrimColor = Color.Transparent,
        containerColor = Color(0xFF171819),
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.28f))
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.64f)
                .imePadding()
        ) {
            // Reference-style left-aligned header: [comment icon] 评论 879
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ModeComment,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.62f),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "评论",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                if (total > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatCount(total.toLong()),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.56f),
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "关闭",
                        tint = Color.White.copy(alpha = 0.58f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            when {
                loading && comments.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                errorMsg != null && comments.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = errorMsg.orEmpty(),
                                color = tokens.textSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(12.dp))
                            FilledTonalButton(onClick = { loadPage(0) }) { Text("重试") }
                        }
                    }
                }
                comments.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无评论，抢个沙发吧",
                            color = tokens.textSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(comments, key = { it.cid.ifBlank { it.hashCode().toString() } }) { item ->
                            val isLiked = likedMap[item.cid] == true
                            val replyState = repliesMap[item.cid]
                            CommentRow(
                                comment = item,
                                isLiked = isLiked,
                                onToggleLike = { toggleCommentLike(item.cid) },
                                onReplyClick = { rootCid, targetCid, nickname ->
                                    replyTarget = ReplyTarget(rootCid, targetCid, nickname)
                                },
                                onPreviewMedia = { url -> previewImageUrl = url },
                                replyState = replyState,
                                onExpandReplies = { forceMore -> loadReplies(item.cid, forceMore) },
                                onCollapseReplies = { collapseReplies(item.cid) },
                                likedMap = likedMap,
                                onToggleReplyLike = { cid -> toggleCommentLike(cid) },
                            )
                        }
                        if (hasMore) {
                            item(key = "load_more_comments") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    } else {
                                        TextButton(onClick = { loadPage(cursor) }) {
                                            Text("加载更多评论", color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom reply/comment input bar
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF171819))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (replyTarget != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "回复 @${replyTarget!!.nickname}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "取消",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textSecondary,
                            modifier = Modifier
                                .clickable { replyTarget = null }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { if (it.length <= 200) inputText = it },
                        placeholder = {
                            Text(
                                text = replyTarget?.let { "回复 @${it.nickname}…" } ?: "善语结善缘，恶言伤人心…",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary.copy(alpha = 0.7f),
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = tokens.bgLayer1,
                            unfocusedContainerColor = tokens.bgLayer1,
                            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            unfocusedBorderColor = tokens.morandi.copy(alpha = 0.18f),
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendComment() }),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { sendComment() },
                        enabled = inputText.isNotBlank() && !sending,
                    ) {
                        if (sending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "发送",
                                tint = if (inputText.isNotBlank()) MaterialTheme.colorScheme.primary else tokens.textSecondary.copy(alpha = 0.45f),
                            )
                        }
                    }
                }
            }
        }
    }

    // Fullscreen image / sticker preview dialog
    if (previewImageUrl != null) {
        Dialog(
            onDismissRequest = { previewImageUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .clickable { previewImageUrl = null },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = previewImageUrl,
                    contentDescription = "评论图片预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                )
                IconButton(
                    onClick = { previewImageUrl = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 36.dp, end = 16.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "关闭预览",
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentRow(
    comment: Comment,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onReplyClick: (rootCid: String, targetCid: String, nickname: String) -> Unit,
    onPreviewMedia: (String) -> Unit,
    replyState: ReplyState?,
    onExpandReplies: (forceMore: Boolean) -> Unit,
    onCollapseReplies: () -> Unit,
    likedMap: MutableMap<String, Boolean>,
    onToggleReplyLike: (String) -> Unit,
) {
    val nickname = comment.user.nickname.ifBlank { "抖音用户" }
    val renderedText = remember(comment.cid, comment.text) { renderDouyinEmojiText(comment.text) }
    val mediaItems = remember(comment.cid) { extractMediaItems(comment) }
    val relTime = remember(comment.createTime) { formatRelativeTime(comment.createTime) }
    val totalLikes = comment.diggCount + if (isLiked) 1 else 0
    val hasReplies = comment.replyCount > 0 || (replyState != null && replyState.items.isNotEmpty())
    val repliesExpanded = replyState != null && replyState.items.isNotEmpty() && replyState.expanded

    Row(modifier = Modifier.fillMaxWidth()) {
        AsyncImage(
            model = comment.user.avatarUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0xFF26282A)),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            // Author · Relative time
            val headerLine = if (relTime.isNotBlank()) "$nickname · $relTime" else nickname
            Text(
                text = headerLine,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.56f),
                maxLines = 1,
            )

            if (renderedText.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = renderedText,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp,
                    ),
                    color = Color.White.copy(alpha = 0.94f),
                    modifier = Modifier.clickable { onReplyClick(comment.cid, comment.cid, nickname) },
                )
            }

            if (mediaItems.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    mediaItems.take(3).forEach { media ->
                        AsyncImage(
                            model = media.thumbUrl,
                            contentDescription = "点击查看大图",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF242628))
                                .clickable { onPreviewMedia(media.fullUrl) },
                        )
                    }
                }
            }

            // Bottom inline bar: IP · ♡ Likes · X 条回复 ⌄ / 收起回复 ⌃ · 回复
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (comment.ipLabel.isNotBlank()) {
                    Text(
                        text = comment.ipLabel,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.5f),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onToggleLike() }
                        .padding(vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "点赞",
                        tint = if (isLiked) Color(0xFFFF5C77) else Color.White.copy(alpha = 0.62f),
                        modifier = Modifier.size(15.dp),
                    )
                    if (totalLikes > 0) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = formatCommentStat(totalLikes.toLong()),
                            fontSize = 12.sp,
                            color = if (isLiked) Color(0xFFFF5C77) else Color.White.copy(alpha = 0.65f),
                        )
                    }
                }
                if (hasReplies) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = replyState?.loading != true) {
                                if (repliesExpanded) onCollapseReplies() else onExpandReplies(false)
                            }
                            .padding(vertical = 2.dp),
                    ) {
                        if (replyState?.loading == true && !repliesExpanded) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "加载中…",
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.62f),
                            )
                        } else {
                            Text(
                                text = if (repliesExpanded) "收起回复" else "${comment.replyCount} 条回复",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                            Icon(
                                imageVector = if (repliesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                Text(
                    text = "回复",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.56f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onReplyClick(comment.cid, comment.cid, nickname) }
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                )
            }

            // Individual rounded sub-reply cards (reference image 2 style)
            if (repliesExpanded && replyState != null) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    replyState.items.forEach { reply ->
                        val rLiked = likedMap[reply.cid] == true
                        SubReplyRow(
                            reply = reply,
                            isLiked = rLiked,
                            onToggleLike = { onToggleReplyLike(reply.cid) },
                            onReplyClick = {
                                onReplyClick(
                                    comment.cid,
                                    reply.cid,
                                    reply.user.nickname.ifBlank { "抖音用户" },
                                )
                            },
                            onPreviewMedia = onPreviewMedia,
                        )
                    }
                    if (replyState.hasMore || replyState.loading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = !replyState.loading) { onExpandReplies(true) }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        ) {
                            if (replyState.loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 1.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "加载中…",
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.6f),
                                )
                            } else {
                                Text(
                                    "展开更多回复",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubReplyRow(
    reply: Comment,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onReplyClick: () -> Unit,
    onPreviewMedia: (String) -> Unit,
) {
    val renderedText = remember(reply.cid, reply.text) { renderDouyinEmojiText(reply.text) }
    val mediaItems = remember(reply.cid) { extractMediaItems(reply) }
    val relTime = remember(reply.createTime) { formatRelativeTime(reply.createTime) }
    val likes = reply.diggCount + if (isLiked) 1 else 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF232527))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        AsyncImage(
            model = reply.user.avatarUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0xFF2F3235)),
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            val title = buildString {
                append(reply.user.nickname.ifBlank { "抖音用户" })
                if (reply.replyToUsername.isNotBlank()) {
                    append(" ▸ ")
                    append(reply.replyToUsername)
                }
                if (relTime.isNotBlank()) {
                    append(" · ")
                    append(relTime)
                }
            }
            Text(
                text = title,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.56f),
                maxLines = 1,
            )
            if (renderedText.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = renderedText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                    ),
                    color = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.clickable { onReplyClick() },
                )
            }
            if (mediaItems.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    mediaItems.take(3).forEach { media ->
                        AsyncImage(
                            model = media.thumbUrl,
                            contentDescription = "点击查看大图",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF2C2F32))
                                .clickable { onPreviewMedia(media.fullUrl) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onToggleLike() }
                        .padding(vertical = 1.dp),
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = null,
                        tint = if (isLiked) Color(0xFFFF5C77) else Color.White.copy(alpha = 0.58f),
                        modifier = Modifier.size(14.dp),
                    )
                    if (likes > 0) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = formatCommentStat(likes.toLong()),
                            fontSize = 11.5.sp,
                            color = if (isLiked) Color(0xFFFF5C77) else Color.White.copy(alpha = 0.62f),
                        )
                    }
                }
                if (reply.ipLabel.isNotBlank()) {
                    Text(
                        text = reply.ipLabel,
                        fontSize = 11.5.sp,
                        color = Color.White.copy(alpha = 0.48f),
                    )
                }
                Text(
                    text = "回复",
                    fontSize = 11.5.sp,
                    color = Color.White.copy(alpha = 0.56f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onReplyClick() }
                        .padding(horizontal = 3.dp, vertical = 1.dp),
                )
            }
        }
    }
}

private fun formatCommentStat(count: Long): String = when {
    count >= 100_000_000L -> String.format("%.1f亿", count / 100_000_000.0)
    count >= 10_000L -> String.format("%.1f万", count / 10_000.0)
    count >= 1_000L -> String.format("%.1fk", count / 1_000.0)
    else -> count.toString()
}

private fun extractMediaItems(comment: Comment): List<CommentMediaItem> = buildList {
    comment.imageList?.forEach { img ->
        val thumb = img.bestUrl
        if (thumb.isNotBlank()) {
            add(CommentMediaItem(thumbUrl = thumb, fullUrl = img.fullUrl.ifBlank { thumb }))
        }
    }
    comment.sticker?.let { st ->
        val thumb = st.bestUrl
        if (thumb.isNotBlank()) {
            add(CommentMediaItem(thumbUrl = thumb, fullUrl = st.fullUrl.ifBlank { thumb }))
        }
    }
}

private val DOUYIN_EMOJI_MAP = mapOf(
    "[微笑]" to "🙂", "[色]" to "😍", "[发呆]" to "😳", "[酷拽]" to "😎", "[酷]" to "😎",
    "[抠鼻]" to "🤏", "[流泪]" to "😢", "[捂脸]" to "🤦", "[呲牙]" to "😁", "[龇牙]" to "😁",
    "[一起加油]" to "💪", "[加油]" to "💪", "[加油加油]" to "💪", "[笑哭]" to "😂", "[破涕为笑]" to "😂",
    "[大笑]" to "😆", "[憨笑]" to "😄", "[偷笑]" to "🤭", "[坏笑]" to "😈", "[奸笑]" to "😏",
    "[得意]" to "😏", "[害羞]" to "😊", "[调皮]" to "😜", "[吐舌]" to "😛", "[可爱]" to "🥰",
    "[亲亲]" to "😘", "[飞吻]" to "😘", "[抱抱]" to "🤗", "[拥抱]" to "🤗", "[比心]" to "🫰",
    "[爱心]" to "❤️", "[送心]" to "💝", "[心碎]" to "💔", "[玫瑰]" to "🌹", "[凋谢]" to "🥀",
    "[大哭]" to "😭", "[泪奔]" to "😭", "[泣不成声]" to "😭", "[快哭了]" to "🥹", "[委屈]" to "🥺",
    "[可怜]" to "🥺", "[苦涩]" to "🥲", "[难过]" to "😞", "[衰]" to "😩", "[抓狂]" to "😫",
    "[惊讶]" to "😲", "[惊呆]" to "🤯", "[惊恐]" to "😱", "[天啊]" to "😱", "[裂开]" to "🤯",
    "[发怒]" to "😡", "[咒骂]" to "🤬", "[吐]" to "🤮", "[晕]" to "😵", "[困]" to "😴",
    "[哈欠]" to "🥱", "[闭嘴]" to "🤐", "[嘘]" to "🤫", "[思考]" to "🤔", "[疑问]" to "❓",
    "[翻白眼]" to "🙄", "[白眼]" to "🙄", "[无语]" to "😑", "[鄙视]" to "😒", "[傲慢]" to "😤",
    "[左哼哼]" to "😤", "[右哼哼]" to "😤", "[擦汗]" to "😅", "[汗]" to "😓", "[叹气]" to "😮‍💨",
    "[打脸]" to "🤦", "[敲打]" to "🔨", "[再见]" to "👋", "[鼓掌]" to "👏", "[握手]" to "🤝",
    "[抱拳]" to "🙏", "[合十]" to "🙏", "[赞]" to "👍", "[强]" to "👍", "[赞同]" to "👍",
    "[弱]" to "👎", "[胜利]" to "✌️", "[耶]" to "✌️", "[比耶]" to "✌️", "[OK]" to "👌",
    "[好的]" to "👌", "[拳头]" to "✊", "[勾引]" to "🤙", "[666]" to "🔥", "[火]" to "🔥",
    "[狗头]" to "🐶", "[旺柴]" to "🐕", "[猪头]" to "🐷", "[吃瓜]" to "🍉", "[西瓜]" to "🍉",
    "[咖啡]" to "☕", "[啤酒]" to "🍺", "[蛋糕]" to "🎂", "[菜刀]" to "🔪", "[炸弹]" to "💣",
    "[闪电]" to "⚡", "[便便]" to "💩", "[太阳]" to "☀️", "[月亮]" to "🌙", "[机智]" to "🤓",
    "[灵机一动]" to "💡", "[来看我]" to "👀", "[让我看看]" to "🫣", "[石化]" to "🗿", "[黑脸]" to "🌚",
    "[哇]" to "🤩", "[社会社会]" to "😎", "[Emm]" to "🤔", "[emm]" to "🤔", "[奋斗]" to "💪",
    "[饥饿]" to "🤤", "[嘴唇]" to "💋", "[笑]" to "😄", "[泣]" to "😭", "[呆无辜]" to "🥺",
)

private val EMOJI_TOKEN_REGEX = Regex("""\[[^\[\]]{1,8}\]""")

internal fun renderDouyinEmojiText(raw: String): String {
    if (raw.isBlank() || !raw.contains('[')) return raw
    return EMOJI_TOKEN_REGEX.replace(raw) { match ->
        DOUYIN_EMOJI_MAP[match.value] ?: match.value
    }
}

private fun formatRelativeTime(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return ""
    val nowSec = System.currentTimeMillis() / 1000L
    val diff = (nowSec - epochSeconds).coerceAtLeast(0L)
    return when {
        diff < 60L -> "刚刚"
        diff < 3600L -> "${diff / 60L}分钟前"
        diff < 86400L -> "${diff / 3600L}小时前"
        diff < 86400L * 7L -> "${diff / 86400L}天前"
        else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(epochSeconds * 1000L))
    }
}
