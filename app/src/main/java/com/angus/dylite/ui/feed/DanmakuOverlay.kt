package com.angus.dylite.ui.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import android.graphics.Paint
import android.graphics.Typeface
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import com.angus.dylite.core.auth.UserSettings
import com.angus.dylite.core.model.DanmakuItem
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.ui.theme.LocalBloomTokens
import kotlinx.coroutines.isActive
import kotlin.math.abs

private const val BASE_SCROLL_DURATION_MS = 6800L
private const val SEGMENT_SIZE_MS = 60_000L
private const val MAX_ACTIVE_ITEMS = 32
private val DanmakuGrassAccent = Color(0xFF7AD6AE)

private data class ActiveDanmaku(
    val id: String,
    val danmakuId: String,
    val text: String,
    val lane: Int,
    val spawnVideoMs: Long,
    val durationMs: Long,
    val estWidthPx: Float,
    val isLocal: Boolean,
    val diggCount: Int = 0,
)

/**
 * Lightweight 60fps scrolling danmaku layer synchronized with ExoPlayer position.
 * - On-demand 60s segment fetching supports full-length long videos with minimal initial requests.
 * - Live opacity, font size, display lanes, and speed scaling without restarting video playback.
 */
@Composable
fun DanmakuOverlay(
    awemeId: String,
    videoDurationMs: Long,
    exoPlayer: ExoPlayer?,
    isActive: Boolean,
    isPlaying: Boolean,
    settings: UserSettings,
    api: DouyinWebApi,
    localInjected: List<DanmakuItem>,
    modifier: Modifier = Modifier,
) {
    val enabled = settings.danmakuEnabled
    if (!enabled || !isActive || exoPlayer == null) return

    val maxLanes = settings.danmakuMaxLanes.coerceIn(2, 6)
    val fontSizeSp = (settings.danmakuFontSizeSp.coerceIn(13, 22) + 1)
    val opacity = settings.danmakuOpacity.coerceIn(0.4f, 1.0f)
    val scrollDurationMs = (BASE_SCROLL_DURATION_MS / settings.danmakuSpeedScale.coerceIn(0.6f, 1.5f)).toLong()
    val laneHeightDp = (fontSizeSp + 16).dp
    val regionHeightDp = laneHeightDp * maxLanes + 10.dp

    var fetchedList by remember(awemeId) { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    val fetchedSegments = remember(awemeId) { HashSet<Int>() }
    var targetSegmentIdx by remember(awemeId) { mutableStateOf(0) }
    val activeItems = remember(awemeId) { mutableStateListOf<ActiveDanmaku>() }
    var currentVideoMs by remember(awemeId) { mutableLongStateOf(0L) }
    val emittedIds = remember(awemeId) { HashSet<String>() }
    val likedMap = remember(awemeId) { mutableStateMapOf<String, Boolean>() }
    var selectedDanmakuId by remember(awemeId) { mutableStateOf<String?>(null) }
    var selectedFrozenX by remember(awemeId) { mutableStateOf(0f) }
    var selectedFrozenY by remember(awemeId) { mutableStateOf(0f) }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Auto-dismiss selected danmaku heart pill after 4 seconds of inactivity
    LaunchedEffect(selectedDanmakuId) {
        if (selectedDanmakuId != null) {
            kotlinx.coroutines.delay(4_000L)
            selectedDanmakuId = null
        }
    }

    // On-demand segment fetcher: debounces segment 0 by 600ms so fast-swiping emits 0 requests,
    // then fetches next 60s chunks only as playback progresses or seeks
    LaunchedEffect(awemeId, enabled, targetSegmentIdx) {
        if (!enabled || awemeId.isBlank()) return@LaunchedEffect
        val segIdx = targetSegmentIdx
        if (segIdx == 0) {
            kotlinx.coroutines.delay(600L)
        }
        if (!fetchedSegments.add(segIdx)) return@LaunchedEffect
        val totalMs = videoDurationMs.coerceAtLeast(30_000L)
        val start = segIdx * SEGMENT_SIZE_MS
        if (start >= totalMs && segIdx > 0) return@LaunchedEffect
        val end = minOf(start + SEGMENT_SIZE_MS, totalMs)
        api.getDanmaku(awemeId, startTimeMs = start, endTimeMs = end, durationMs = totalMs)
            .onSuccess { resp ->
                val incoming = resp.danmakuList?.filter { it.text.isNotBlank() }.orEmpty()
                if (incoming.isNotEmpty()) {
                    fetchedList = (fetchedList + incoming)
                        .distinctBy { it.danmakuId.ifBlank { "${it.offsetTime}_${it.text}" } }
                        .sortedBy { it.offsetTime }
                }
            }
            .onFailure {
                // Allow retry if segment fetch failed
                fetchedSegments.remove(segIdx)
            }
    }

    val allDanmaku = remember(fetchedList, localInjected) {
        if (localInjected.isEmpty()) fetchedList
        else (fetchedList + localInjected).sortedBy { it.offsetTime }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(regionHeightDp)
            .clipToBounds()
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val minGapPx = with(density) { 38.dp.toPx() }
        val extraPadPx = with(density) { 28.dp.toPx() }
        val localExtraPadPx = with(density) { 40.dp.toPx() }
        val speedPxPerMs = ((widthPx + 220f) / scrollDurationMs.toFloat()).coerceAtLeast(0.08f)
        val textPaint = remember(fontSizeSp, density) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = with(density) { fontSizeSp.sp.toPx() }
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
        }

        // Immediately push newly sent local danmaku onto screen
        LaunchedEffect(localInjected.size) {
            val latest = localInjected.lastOrNull() ?: return@LaunchedEffect
            val key = latest.danmakuId.ifBlank { "local_${latest.offsetTime}_${latest.text}" }
            if (emittedIds.add(key)) {
                val nowPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val lane = findFreeLane(
                    activeItems = activeItems,
                    selectedId = selectedDanmakuId,
                    maxLanes = maxLanes,
                    nowMs = nowPos,
                    widthPx = widthPx,
                    minGapPx = minGapPx,
                ).takeIf { it >= 0 } ?: pickLeastOccupiedLane(
                    activeItems = activeItems,
                    selectedId = selectedDanmakuId,
                    maxLanes = maxLanes,
                    nowMs = nowPos,
                    widthPx = widthPx,
                )
                val measuredW = measureDanmakuWidthPx(latest.text, textPaint, localExtraPadPx)
                    .coerceAtLeast(with(density) { 64.dp.toPx() })
                val itemDurMs = ((widthPx + measuredW + 48f) / speedPxPerMs).toLong().coerceAtLeast(1800L)
                activeItems.add(
                    ActiveDanmaku(
                        id = key,
                        danmakuId = latest.danmakuId,
                        text = latest.text,
                        lane = lane,
                        spawnVideoMs = nowPos,
                        durationMs = itemDurMs,
                        estWidthPx = measuredW,
                        isLocal = true,
                        diggCount = latest.diggCount,
                    )
                )
            }
        }

        // Zero-idle frame clock: runs only while actively playing
        LaunchedEffect(exoPlayer, allDanmaku, widthPx, isPlaying, scrollDurationMs, maxLanes, fontSizeSp) {
            if (!isPlaying) return@LaunchedEffect
            var lastVideoMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            while (coroutineContext.isActive) {
                withFrameNanos {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    // Trigger on-demand segment fetch 15s before crossing into next 60s chunk (or on seek)
                    val neededSeg = ((pos + 15_000L) / SEGMENT_SIZE_MS).toInt().coerceAtLeast(0)
                    if (neededSeg !in fetchedSegments && neededSeg != targetSegmentIdx) {
                        targetSegmentIdx = neededSeg
                    }
                    val currentSeg = (pos / SEGMENT_SIZE_MS).toInt().coerceAtLeast(0)
                    if (currentSeg !in fetchedSegments && currentSeg != targetSegmentIdx) {
                        targetSegmentIdx = currentSeg
                    }

                    // Detect seek or loop restart -> reset emitted pool cleanly
                    if (abs(pos - lastVideoMs) > 2200L) {
                        activeItems.clear()
                        emittedIds.clear()
                    }
                    lastVideoMs = pos
                    currentVideoMs = pos

                    // Prune finished items (keep currently selected item pinned until dismissed)
                    activeItems.removeAll { item ->
                        if (item.id == selectedDanmakuId) return@removeAll false
                        val elapsed = pos - item.spawnVideoMs
                        elapsed < -500L || elapsed > item.durationMs + 300L
                    }

                    // Spawn items whose offsetTime falls within [pos - 350ms, pos + 120ms]
                    if (activeItems.size < MAX_ACTIVE_ITEMS && allDanmaku.isNotEmpty()) {
                        for (dm in allDanmaku) {
                            if (dm.offsetTime < pos - 350L) continue
                            if (dm.offsetTime > pos + 120L) break
                            val key = dm.danmakuId.ifBlank { "${dm.offsetTime}_${dm.text}" }
                            if (key in emittedIds) continue
                            val lane = findFreeLane(
                                activeItems = activeItems,
                                selectedId = selectedDanmakuId,
                                maxLanes = maxLanes,
                                nowMs = pos,
                                widthPx = widthPx,
                                minGapPx = minGapPx,
                            )
                            if (lane < 0 && !dm.isLocal) continue
                            val resolvedLane = if (lane >= 0) lane else pickLeastOccupiedLane(
                                activeItems = activeItems,
                                selectedId = selectedDanmakuId,
                                maxLanes = maxLanes,
                                nowMs = pos,
                                widthPx = widthPx,
                            )
                            emittedIds.add(key)
                            val measuredW = measureDanmakuWidthPx(dm.text, textPaint, extraPadPx)
                                .coerceAtLeast(with(density) { 52.dp.toPx() })
                            val itemDurMs = ((widthPx + measuredW + 48f) / speedPxPerMs).toLong().coerceAtLeast(1800L)
                            activeItems.add(
                                ActiveDanmaku(
                                    id = key,
                                    danmakuId = dm.danmakuId,
                                    text = dm.text,
                                    lane = resolvedLane,
                                    spawnVideoMs = pos,
                                    durationMs = itemDurMs,
                                    estWidthPx = measuredW,
                                    isLocal = dm.isLocal,
                                    diggCount = dm.diggCount,
                                )
                            )
                            if (activeItems.size >= MAX_ACTIVE_ITEMS) break
                        }
                    }
                }
            }
        }

        val textShadow = remember {
            Shadow(
                color = Color.Black.copy(alpha = 0.85f),
                blurRadius = 4f,
            )
        }

        val laneHeightPx = with(density) { laneHeightDp.toPx() }
        val touchSlopPx = with(density) { 12.dp.toPx() }
        val heartPillWidthPx = with(density) { 64.dp.toPx() }

        fun toggleLikeFor(item: ActiveDanmaku) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            val targetLike = likedMap[item.id] != true
            likedMap[item.id] = targetLike
            if (item.danmakuId.isNotBlank()) {
                scope.launch {
                    api.diggDanmaku(awemeId, item.danmakuId, like = targetLike)
                        .onFailure { err ->
                            if (err is CancellationException) return@onFailure
                            likedMap[item.id] = !targetLike
                            Toast.makeText(
                                context.applicationContext,
                                err.message ?: "弹幕点赞失败",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                }
            }
            scope.launch {
                kotlinx.coroutines.delay(900L)
                if (selectedDanmakuId == item.id) {
                    selectedDanmakuId = null
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(regionHeightDp)
                .pointerInput(awemeId, widthPx, scrollDurationMs, maxLanes, laneHeightPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downX = down.position.x
                        val downY = down.position.y
                        val nowMs = currentVideoMs

                        // 1) If a danmaku is already selected, check if user tapped its heart pill or body
                        val currentSelected = selectedDanmakuId?.let { selId ->
                            activeItems.firstOrNull { it.id == selId }
                        }
                        if (currentSelected != null) {
                            val inSelectedBounds =
                                downX in (selectedFrozenX - 16f)..(selectedFrozenX + currentSelected.estWidthPx + heartPillWidthPx + 24f) &&
                                    downY in (selectedFrozenY - 10f)..(selectedFrozenY + laneHeightPx + 14f)
                            if (inSelectedBounds) {
                                val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                                if ((up.position - down.position).getDistance() > touchSlopPx) return@awaitEachGesture
                                up.consume()
                                toggleLikeFor(currentSelected)
                                return@awaitEachGesture
                            } else {
                                // Tapped elsewhere: dismiss selection without consuming video gesture
                                selectedDanmakuId = null
                            }
                        }

                        // 2) Otherwise find moving danmaku whose live translated bounds contain the tap point
                        val hit = activeItems.lastOrNull { item ->
                            val safeLane = item.lane.coerceAtMost(maxLanes - 1)
                            val yPx = laneHeightPx * safeLane
                            val progress = ((nowMs - item.spawnVideoMs).toFloat() / item.durationMs.toFloat())
                                .coerceIn(0f, 1.05f)
                            val xPx = widthPx - progress * (widthPx + item.estWidthPx + 48f)
                            downX in (xPx - 12f)..(xPx + item.estWidthPx + 32f) &&
                                downY in (yPx - 6f)..(yPx + laneHeightPx + 6f)
                        } ?: return@awaitEachGesture // Miss: consume nothing so video gestures pass through 100%

                        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                        if ((up.position - down.position).getDistance() > touchSlopPx) return@awaitEachGesture
                        up.consume()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val safeLane = hit.lane.coerceAtMost(maxLanes - 1)
                        val progress = ((currentVideoMs - hit.spawnVideoMs).toFloat() / hit.durationMs.toFloat())
                            .coerceIn(0f, 1.0f)
                        val rawX = widthPx - progress * (widthPx + hit.estWidthPx + 48f)
                        selectedFrozenX = rawX.coerceIn(12f, (widthPx - hit.estWidthPx - heartPillWidthPx - 12f).coerceAtLeast(12f))
                        selectedFrozenY = laneHeightPx * safeLane
                        selectedDanmakuId = hit.id
                    }
                },
        ) {
            activeItems.forEach { item ->
                key(item.id) {
                    val safeLane = item.lane.coerceAtMost(maxLanes - 1)
                    val yPx = laneHeightPx * safeLane
                    val isSelected = selectedDanmakuId == item.id
                    val isLiked = likedMap[item.id] == true
                    val showCount = (item.diggCount + if (isLiked) 1 else 0)
                    val itemMod = Modifier
                        .graphicsLayer {
                            if (isSelected) {
                                translationX = selectedFrozenX
                                translationY = selectedFrozenY
                            } else {
                                val progress = ((currentVideoMs - item.spawnVideoMs).toFloat() / item.durationMs.toFloat())
                                    .coerceIn(0f, 1.05f)
                                translationX = widthPx - progress * (widthPx + item.estWidthPx + 48f)
                                translationY = yPx
                            }
                        }
                        .let { base ->
                            when {
                                isSelected -> base
                                    .background(Color(0xCC161B18), RoundedCornerShape(16.dp))
                                    .border(1.dp, Color(0xFFFF5C77).copy(alpha = 0.9f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                isLiked -> base
                                    .background(Color(0x881A1014), RoundedCornerShape(12.dp))
                                    .border(1.dp, Color(0xFFFF5C77).copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                item.isLocal -> base
                                    .background(Color.Black.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                                    .border(1.dp, DanmakuGrassAccent.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                else -> base
                            }
                        }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = itemMod,
                    ) {
                        Text(
                            text = item.text,
                            maxLines = 1,
                            softWrap = false,
                            style = TextStyle(
                                fontSize = fontSizeSp.sp,
                                fontWeight = if (item.isLocal || isLiked || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = when {
                                    isLiked -> Color(0xFFFFB2C0)
                                    isSelected -> Color.White
                                    item.isLocal -> DanmakuGrassAccent
                                    else -> Color.White.copy(alpha = opacity)
                                },
                                shadow = textShadow,
                            ),
                        )
                        if (isSelected) {
                            // Prominent clickable heart pill: tap to like/unlike this danmaku
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isLiked) Color(0x33FF5C77) else Color(0x33FFFFFF))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Icon(
                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isLiked) "取消点赞" else "点赞弹幕",
                                    tint = if (isLiked) Color(0xFFFF5C77) else Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (showCount > 0) "$showCount" else "赞",
                                    maxLines = 1,
                                    softWrap = false,
                                    style = TextStyle(
                                        fontSize = (fontSizeSp - 2).coerceAtLeast(10).sp,
                                        color = if (isLiked) Color(0xFFFFB2C0) else Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                        } else if (isLiked) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = Color(0xFFFF5C77),
                                modifier = Modifier.size(12.dp),
                            )
                            if (showCount > 0) {
                                Text(
                                    text = "$showCount",
                                    maxLines = 1,
                                    softWrap = false,
                                    style = TextStyle(
                                        fontSize = (fontSizeSp - 2).coerceAtLeast(10).sp,
                                        color = Color(0xFFFFB2C0),
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun measureDanmakuWidthPx(text: String, paint: Paint, extraPx: Float): Float {
    return paint.measureText(text) + extraPx
}

/**
 * Returns the first lane whose active items are all clear of the right entry edge by [minGapPx]
 * and has no frozen selected item. Because all danmaku travel at identical pixel speed,
 * clearing the entry edge guarantees zero catch-up overlap across the entire screen.
 */
private fun findFreeLane(
    activeItems: List<ActiveDanmaku>,
    selectedId: String?,
    maxLanes: Int,
    nowMs: Long,
    widthPx: Float,
    minGapPx: Float,
): Int {
    for (lane in 0 until maxLanes) {
        var clear = true
        for (item in activeItems) {
            if (item.lane != lane) continue
            if (item.id == selectedId) {
                clear = false
                break
            }
            val progress = ((nowMs - item.spawnVideoMs).toFloat() / item.durationMs.toFloat())
                .coerceIn(0f, 1.05f)
            val xPx = widthPx - progress * (widthPx + item.estWidthPx + 48f)
            val rightX = xPx + item.estWidthPx
            if (rightX > widthPx - minGapPx) {
                clear = false
                break
            }
        }
        if (clear) return lane
    }
    return -1
}

private fun pickLeastOccupiedLane(
    activeItems: List<ActiveDanmaku>,
    selectedId: String?,
    maxLanes: Int,
    nowMs: Long,
    widthPx: Float,
): Int {
    var bestLane = 0
    var minMaxRightX = Float.MAX_VALUE
    for (lane in 0 until maxLanes) {
        var maxRightX = -Float.MAX_VALUE
        for (item in activeItems) {
            if (item.lane != lane) continue
            if (item.id == selectedId) {
                maxRightX = Float.MAX_VALUE / 2f
                break
            }
            val progress = ((nowMs - item.spawnVideoMs).toFloat() / item.durationMs.toFloat())
                .coerceIn(0f, 1.05f)
            val xPx = widthPx - progress * (widthPx + item.estWidthPx + 48f)
            val rightX = xPx + item.estWidthPx
            if (rightX > maxRightX) maxRightX = rightX
        }
        if (maxRightX < minMaxRightX) {
            minMaxRightX = maxRightX
            bestLane = lane
        }
    }
    return bestLane
}

private val QUICK_DANMAKU_PHRASES = listOf("哈哈哈哈", "666", "前方高能", "太强了", "学到了", "泪目")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendDanmakuSheet(
    settings: UserSettings,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    sending: Boolean,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
) {
    val tokens = LocalBloomTokens.current
    var text by remember { mutableStateOf("") }
    var showStylePanel by remember { mutableStateOf(false) }
    val maxLen = 50

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = tokens.bgLayer2,
        contentColor = tokens.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "弹幕",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                    Switch(
                        checked = settings.danmakuEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(danmakuEnabled = enabled) }
                        },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(onClick = { showStylePanel = !showStylePanel }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (showStylePanel) "收起样式" else "显示样式")
                    }
                    Text(
                        text = "${text.length}/$maxLen",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                    )
                }
            }

            AnimatedVisibility(visible = showStylePanel) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = tokens.morandi.copy(alpha = 0.14f))
                    DanmakuSettingRow(
                        label = "透明度",
                        options = listOf(0.55f to "55%", 0.75f to "75%", 0.88f to "88%", 1.0f to "100%"),
                        selected = settings.danmakuOpacity,
                        isSelected = { a, b -> abs(a - b) < 0.04f },
                        onSelect = { v -> onUpdateSettings { it.copy(danmakuOpacity = v) } },
                    )
                    DanmakuSettingRow(
                        label = "字号",
                        options = listOf(14 to "小", 16 to "标准", 18 to "大", 20 to "超大"),
                        selected = settings.danmakuFontSizeSp,
                        isSelected = { a, b -> a == b },
                        onSelect = { v -> onUpdateSettings { it.copy(danmakuFontSizeSp = v) } },
                    )
                    DanmakuSettingRow(
                        label = "显示行数",
                        options = listOf(2 to "顶部 2 行", 4 to "常规 4 行", 6 to "半屏 6 行"),
                        selected = settings.danmakuMaxLanes,
                        isSelected = { a, b -> a == b },
                        onSelect = { v -> onUpdateSettings { it.copy(danmakuMaxLanes = v) } },
                    )
                    DanmakuSettingRow(
                        label = "滚动速度",
                        options = listOf(0.75f to "慢速", 1.0f to "适中", 1.3f to "较快"),
                        selected = settings.danmakuSpeedScale,
                        isSelected = { a, b -> abs(a - b) < 0.04f },
                        onSelect = { v -> onUpdateSettings { it.copy(danmakuSpeedScale = v) } },
                    )
                    HorizontalDivider(color = tokens.morandi.copy(alpha = 0.14f))
                }
            }

            Spacer(Modifier.height(6.dp))

            // Quick phrase pills for 1-tap danmaku input
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QUICK_DANMAKU_PHRASES.forEach { phrase ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(tokens.bgLayer1.copy(alpha = 0.75f))
                            .border(0.6.dp, tokens.morandi.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                            .clickable {
                                val next = if (text.isBlank()) phrase else "$text $phrase"
                                text = next.take(maxLen)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = phrase,
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textPrimary.copy(alpha = 0.9f),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= maxLen) text = it },
                    placeholder = {
                        Text(
                            "发一条友善的弹幕…",
                            color = tokens.textSecondary.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DanmakuGrassAccent,
                        unfocusedBorderColor = tokens.morandi.copy(alpha = 0.25f),
                        focusedTextColor = tokens.textPrimary,
                        unfocusedTextColor = tokens.textPrimary,
                        cursorColor = DanmakuGrassAccent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (text.isNotBlank() && !sending) {
                                onSend(text.trim())
                            }
                        }
                    ),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        if (text.isNotBlank() && !sending) {
                            onSend(text.trim())
                        }
                    },
                    enabled = text.isNotBlank() && !sending,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DanmakuGrassAccent,
                        contentColor = Color(0xFF0E1A15),
                    ),
                    modifier = Modifier.height(52.dp),
                ) {
                    if (sending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF0E1A15),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "发送",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> DanmakuSettingRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    isSelected: (T, T) -> Boolean,
    onSelect: (T) -> Unit,
) {
    val tokens = LocalBloomTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textSecondary,
            modifier = Modifier.width(56.dp),
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (value, title) ->
                FilterChip(
                    selected = isSelected(value, selected),
                    onClick = { onSelect(value) },
                    label = { Text(title, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
    }
}
