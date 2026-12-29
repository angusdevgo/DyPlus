package com.angus.dylite.ui.feed

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import com.angus.dylite.R
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.angus.dylite.core.auth.CodecPreference
import com.angus.dylite.core.auth.DoubleTapAction
import com.angus.dylite.core.auth.QualityPreference
import com.angus.dylite.core.auth.UserSettings
import com.angus.dylite.core.model.Author
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.model.DanmakuItem
import com.angus.dylite.core.model.PublishLocationResolver
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.core.player.KeepScreenOnController
import com.angus.dylite.core.player.ResolvedStream
import com.angus.dylite.core.player.VideoMirrorRegistry
import com.angus.dylite.core.player.VideoPlayerFactory
import com.angus.dylite.core.player.VideoUrlResolver
import com.angus.dylite.core.signer.ABogusSigner
import com.angus.dylite.ui.theme.DyDotLoadingIndicator
import com.angus.dylite.ui.theme.LocalBloomTokens
import com.angus.dylite.ui.theme.Md3Motion
import com.angus.dylite.ui.theme.VideoBufferingBar
import com.angus.dylite.ui.theme.VideoGlassPill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.roundToInt

private val GrassAccent = Color(0xFF7AD6AE)
private val ActionWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerItem(
    aweme: Aweme,
    isActive: Boolean,
    isCommentsOpen: Boolean = false,
    isMuted: Boolean = true,
    onToggleMute: () -> Unit = {},
    api: DouyinWebApi,
    okHttpClient: OkHttpClient,
    settings: UserSettings,
    bottomClearance: Dp = 0.dp,
    onOpenComments: (String) -> Unit,
    onOpenAuthor: (Author) -> Unit = {},
    onOpenMixPlaylist: (List<Aweme>, Int) -> Unit = { _, _ -> },
    onLikeChanged: () -> Unit = {},
    onToggleDanmaku: (Boolean) -> Unit = {},
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit = {},
    onUpdateQualityCodec: (QualityPreference, CodecPreference) -> Unit = { _, _ -> },
    onVideoEnded: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val tokens = LocalBloomTokens.current
    val scope = rememberCoroutineScope()

    val defaultResolved = remember(aweme.awemeId, settings.quality, settings.codec) {
        VideoUrlResolver.resolve(aweme, settings.quality, settings.codec)
    }
    val allStreams = remember(aweme.awemeId) {
        VideoUrlResolver.resolveAllStreams(aweme)
    }
    var manualStream by remember(aweme.awemeId, settings.quality, settings.codec) {
        mutableStateOf<ResolvedStream?>(null)
    }
    val resolved = manualStream ?: defaultResolved

    var isPlaying by remember(aweme.awemeId) { mutableStateOf(true) }
    var userPaused by remember(aweme.awemeId) { mutableStateOf(false) }
    var isBuffering by remember(aweme.awemeId) { mutableStateOf(true) }
    var showSpinner by remember(aweme.awemeId) { mutableStateOf(false) }
    var playbackError by remember(aweme.awemeId) { mutableStateOf<String?>(null) }
    var pureMode by remember { mutableStateOf(false) }
    val isPortraitVideo = remember(aweme.awemeId, resolved?.width, resolved?.height) {
        val w = resolved?.width?.takeIf { it > 0 } ?: aweme.video.width
        val h = resolved?.height?.takeIf { it > 0 } ?: aweme.video.height
        w == 0 || h == 0 || h >= w
    }
    var fillScreen by remember(aweme.awemeId, settings.defaultFillScreen, isPortraitVideo) {
        mutableStateOf(settings.defaultFillScreen || isPortraitVideo)
    }
    var expandDesc by remember(aweme.awemeId) { mutableStateOf(false) }
    var showQuickSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showMixSheet by remember { mutableStateOf(false) }
    val mixInfo = aweme.mixInfo?.takeIf { it.mixId.isNotBlank() && it.mixName.isNotBlank() }
    var showSendDanmaku by remember { mutableStateOf(false) }
    var sendingDanmaku by remember { mutableStateOf(false) }
    var localDanmaku by remember(aweme.awemeId) { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    var resolvedDurationMs by remember(aweme.awemeId) { mutableLongStateOf(aweme.video.duration.toLong()) }
    var longVideoReminded by remember(aweme.awemeId) { mutableStateOf(false) }
    var longVideoBannerText by remember(aweme.awemeId) { mutableStateOf<String?>(null) }

    val initialLiked = aweme.userDigged == 1
    var isLikedLocal by remember(aweme.awemeId) { mutableStateOf(initialLiked) }
    var desiredLiked by remember(aweme.awemeId) { mutableStateOf(initialLiked) }
    var syncedLiked by remember(aweme.awemeId) { mutableStateOf(initialLiked) }
    var likeSyncRunning by remember(aweme.awemeId) { mutableStateOf(false) }
    val initialCollected = aweme.isCollected
    var isCollectedLocal by remember(aweme.awemeId) { mutableStateOf(initialCollected) }
    var desiredCollected by remember(aweme.awemeId) { mutableStateOf(initialCollected) }
    var syncedCollected by remember(aweme.awemeId) { mutableStateOf(initialCollected) }
    var collectSyncRunning by remember(aweme.awemeId) { mutableStateOf(false) }
    var heartBurstPos by remember { mutableStateOf<Offset?>(null) }
    var isFastForwarding by remember(aweme.awemeId) { mutableStateOf(false) }
    var isSpeedLocked by remember(aweme.awemeId) { mutableStateOf(false) }
    var speedToastText by remember(aweme.awemeId) { mutableStateOf<String?>(null) }

    fun submitLike(targetLike: Boolean) {
        if (isLikedLocal == targetLike) return
        // Optimistic instant toggle — never drop user clicks while a previous request is in flight
        isLikedLocal = targetLike
        desiredLiked = targetLike
        if (likeSyncRunning) return
        likeSyncRunning = true
        ActionWriteScope.launch {
            try {
                while (syncedLiked != desiredLiked) {
                    val target = desiredLiked
                    val res = api.diggItem(aweme.awemeId, like = target)
                    if (res.isSuccess) {
                        syncedLiked = target
                        if (target) api.recordRecommendLiked(aweme.awemeId)
                        onLikeChanged()
                    } else {
                        val err = res.exceptionOrNull()
                        if (err is CancellationException) break
                        // Only rollback UI if user has not toggled again since this request started
                        if (desiredLiked == target) {
                            isLikedLocal = syncedLiked
                            desiredLiked = syncedLiked
                        }
                        Toast.makeText(
                            context.applicationContext,
                            err?.message ?: if (target) "点赞失败" else "取消点赞失败",
                            Toast.LENGTH_SHORT,
                        ).show()
                        break
                    }
                }
            } finally {
                likeSyncRunning = false
            }
        }
    }

    fun submitCollect(targetCollect: Boolean) {
        if (isCollectedLocal == targetCollect) return
        isCollectedLocal = targetCollect
        desiredCollected = targetCollect
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (collectSyncRunning) return
        collectSyncRunning = true
        ActionWriteScope.launch {
            try {
                while (syncedCollected != desiredCollected) {
                    val target = desiredCollected
                    val res = api.collectItem(aweme.awemeId, collect = target)
                    if (res.isSuccess) {
                        syncedCollected = target
                        onLikeChanged()
                    } else {
                        val err = res.exceptionOrNull()
                        if (err is CancellationException) break
                        if (desiredCollected == target) {
                            isCollectedLocal = syncedCollected
                            desiredCollected = syncedCollected
                        }
                        Toast.makeText(
                            context.applicationContext,
                            err?.message ?: if (target) "收藏失败" else "取消收藏失败",
                            Toast.LENGTH_SHORT,
                        ).show()
                        break
                    }
                }
            } finally {
                collectSyncRunning = false
            }
        }
    }

    val speeds = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    var speedIndex by remember { mutableIntStateOf(1) }
    var fallbackIdx by remember(aweme.awemeId) { mutableIntStateOf(0) }
    var isSeeking by remember { mutableStateOf(false) }
    var savedPositionMs by remember(aweme.awemeId) { mutableLongStateOf(0L) }
    var hasFirstFrame by remember(aweme.awemeId) { mutableStateOf(false) }

    val imageUrls = remember(aweme.awemeId) { aweme.imageUrls }
    val isImagePost = aweme.isImagePost && imageUrls.isNotEmpty()
    val photoPagerState = rememberPagerState(pageCount = { imageUrls.size.coerceAtLeast(1) })

    // Auto-advance photo carousel every 3.2s while active, playing, and user is not dragging
    LaunchedEffect(
        isImagePost,
        isActive,
        userPaused,
        isCommentsOpen,
        photoPagerState.currentPage,
        photoPagerState.isScrollInProgress,
    ) {
        if (isImagePost && isActive && !userPaused && !isCommentsOpen && !photoPagerState.isScrollInProgress && imageUrls.size > 1) {
            delay(3200L)
            val next = (photoPagerState.currentPage + 1) % imageUrls.size
            photoPagerState.animateScrollToPage(next)
        }
    }

    // Borrow the single shared ExoPlayer only while this settled page is active.
    // Off-screen & mid-fling pages hold zero decoders and render purely via GPU cover image (120fps).
    var exoPlayer by remember(aweme.awemeId) { mutableStateOf<ExoPlayer?>(null) }

    fun playUrl(player: ExoPlayer, url: String, resumePositionMs: Long = 0L) {
        playbackError = null
        isBuffering = true
        hasFirstFrame = false
        resolved?.let { VideoMirrorRegistry.register(url, it.mirrorUrls) }
        player.setMediaItem(MediaItem.fromUri(url))
        if (resumePositionMs > 0L) {
            player.seekTo(resumePositionMs)
        }
        player.prepare()
        player.playWhenReady = true
    }

    DisposableEffect(isActive, aweme.awemeId, resolved?.primaryUrl, isImagePost) {
        if (!isActive) {
            exoPlayer = null
            isPlaying = false
            userPaused = false
            isBuffering = false
            hasFirstFrame = false
            onDispose { }
        } else {
            val primaryUrl = if (isImagePost) aweme.bgmAudioUrl else resolved?.primaryUrl.orEmpty()
            val mirrors = if (isImagePost) emptyList() else resolved?.mirrorUrls.orEmpty()
            val acquired = VideoPlayerFactory.acquirePlayer(context, primaryUrl, mirrors)
            val player = acquired.player
            userPaused = false
            playbackError = null
            hasFirstFrame = isImagePost
            var endedNaturally = false

            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    hasFirstFrame = true
                    isBuffering = false
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    isBuffering = !isImagePost && playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_READY) {
                        playbackError = null
                        if (resolvedDurationMs <= 0L && player.duration > 0L) {
                            resolvedDurationMs = player.duration
                        }
                    } else if (playbackState == Player.STATE_ENDED && isActive) {
                        endedNaturally = true
                        savedPositionMs = 0L
                        api.recordRecommendFinished(aweme.awemeId)
                        if (settings.autoPlayNext && !isImagePost) {
                            onVideoEnded()
                        }
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (isImagePost) {
                        // Image carousel still works seamlessly even if BGM audio stream fails
                        isBuffering = false
                        return
                    }
                    val resumePos = player.currentPosition.takeIf { it > 0L } ?: savedPositionMs
                    val fallbacks = resolved?.fallbackUrls.orEmpty()
                    if (fallbackIdx < fallbacks.size) {
                        val nextUrl = fallbacks[fallbackIdx]
                        fallbackIdx++
                        playUrl(player, nextUrl, resumePositionMs = resumePos)
                    } else {
                        isBuffering = false
                        playbackError = "视频流加载失败"
                    }
                }
            }
            player.addListener(listener)
            player.repeatMode = if (isImagePost || !settings.autoPlayNext) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.volume = if (isMuted) 0f else 1f
            player.setPlaybackSpeed(if (isFastForwarding || isSpeedLocked) settings.longPressSpeed else speeds[speedIndex])
            exoPlayer = player

            if (acquired.alreadyPrepared && savedPositionMs == 0L) {
                // Standby player already demuxed & pre-decoded this video: just start immediately!
                isBuffering = !isImagePost && player.playbackState == Player.STATE_BUFFERING
                player.playWhenReady = true
            } else {
                // Avoid stop()+clearMediaItems() on every swipe so MediaCodec hardware decoder is flushed & reused (~300-600ms faster)
                if (primaryUrl.isNotBlank()) {
                    playUrl(player, primaryUrl, resumePositionMs = savedPositionMs)
                } else if (isImagePost) {
                    player.pause()
                    isBuffering = false
                }
            }

            onDispose {
                val pos = player.currentPosition
                val dur = player.duration
                savedPositionMs = when {
                    endedNaturally -> 0L
                    dur > 0L && pos >= dur - 1200L -> 0L
                    pos > 0L -> pos
                    else -> 0L
                }
                player.removeListener(listener)
                player.pause()
                if (exoPlayer === player) {
                    exoPlayer = null
                }
            }
        }
    }

    LaunchedEffect(exoPlayer, settings.autoPlayNext) {
        exoPlayer?.repeatMode = if (settings.autoPlayNext) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
    }

    // Token-based window FLAG_KEEP_SCREEN_ON: prevents multi-page VerticalPager disposal races
    // from clearing keepScreenOn while the active video is playing or buffering.
    val screenOnToken = remember(aweme.awemeId) { "player_${aweme.awemeId}_${System.identityHashCode(aweme)}" }
    val shouldKeepScreenOn = isActive && (isPlaying || isBuffering)
    DisposableEffect(shouldKeepScreenOn, screenOnToken) {
        if (shouldKeepScreenOn) {
            KeepScreenOnController.acquire(context, screenOnToken)
        } else {
            KeepScreenOnController.release(context, screenOnToken)
        }
        onDispose {
            KeepScreenOnController.release(context, screenOnToken)
        }
    }

    // Local watch-duration feedback for Douyin's personalized recommendation engine.
    // NOTE: server-side /history/write/ reporting is intentionally disabled — authenticated
    // writes must go through TicketGuard same-origin bridge, never raw OkHttp POST.
    LaunchedEffect(isActive, isPlaying, aweme.awemeId) {
        if (!isActive || !isPlaying) return@LaunchedEffect
        var elapsedSec = 0
        while (isActive && isPlaying) {
            delay(1000L)
            elapsedSec++
            if (elapsedSec == 30 || elapsedSec == 60) {
                api.recordRecommendWatchDuration(aweme.awemeId, elapsedSec * 1000L)
            }
        }
    }

    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(lifecycleOwner, exoPlayer, isActive) {
        val player = exoPlayer
        if (player == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> player.pause()
                    Lifecycle.Event.ON_RESUME -> if (isActive && !userPaused && playbackError == null) player.play()
                    else -> {}
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer?.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(exoPlayer, speedIndex, isFastForwarding, isSpeedLocked, settings.longPressSpeed) {
        exoPlayer?.setPlaybackSpeed(
            if (isFastForwarding || isSpeedLocked) settings.longPressSpeed else speeds[speedIndex]
        )
    }

    LaunchedEffect(speedToastText) {
        if (speedToastText != null) {
            delay(1200L)
            speedToastText = null
        }
    }

    // Long-video duration reminder: once per active video exceeding 10 minutes
    LaunchedEffect(isActive, isImagePost, resolvedDurationMs) {
        if (isActive && !isImagePost && !longVideoReminded && resolvedDurationMs > 10L * 60L * 1000L) {
            longVideoReminded = true
            val totalSec = resolvedDurationMs / 1000L
            val mins = totalSec / 60L
            val secs = totalSec % 60L
            longVideoBannerText = "请注意，本条视频时长${mins}分${secs}秒！"
            delay(3200L)
            longVideoBannerText = null
        } else if (!isActive) {
            longVideoBannerText = null
        }
    }

    LaunchedEffect(isBuffering, isActive) {
        if (isBuffering && isActive) {
            delay(280L)
            showSpinner = true
        } else {
            showSpinner = false
        }
    }

    LaunchedEffect(heartBurstPos) {
        if (heartBurstPos != null) {
            delay(620L)
            heartBurstPos = null
        }
    }

    var showPauseBadge by remember(aweme.awemeId) { mutableStateOf(false) }
    LaunchedEffect(userPaused) {
        if (userPaused) {
            showPauseBadge = true
            delay(900L)
            showPauseBadge = false
        } else {
            showPauseBadge = false
        }
    }

    val overlayAlpha by animateFloatAsState(
        targetValue = if (pureMode || isSeeking || isCommentsOpen || isFastForwarding) 0f else 1f,
        animationSpec = tween(140),
        label = "overlayAlpha",
    )

    val videoViewportFraction by animateFloatAsState(
        targetValue = if (isCommentsOpen) 0.44f else 1f,
        animationSpec = tween(durationMillis = 260, easing = Md3Motion.Emphasized),
        label = "videoViewportFraction",
    )

    val latestExoPlayer by rememberUpdatedState(exoPlayer)
    val latestIsSpeedLocked by rememberUpdatedState(isSpeedLocked)
    val latestSettings by rememberUpdatedState(settings)
    val lockThresholdPx = with(density) { 56.dp.toPx() }
    val touchSlopPx = with(density) { 12.dp.toPx() }
    val doubleTapSlopPx = with(density) { 42.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(aweme.awemeId, settings.longPressSpeed) {
                var pendingSingleTapJob: kotlinx.coroutines.Job? = null
                var lastTapUpTimeMs = 0L
                var lastTapPos = Offset.Zero

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val downId = down.id
                    val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
                    val doubleTapTimeoutMs = viewConfiguration.doubleTapTimeoutMillis

                    // Phase 1: Wait until pointer lifts, drags past slop (let VerticalPager scroll), or hits longPressTimeout
                    var phase1Result = 0 // 0=longPress, 1=up(tap), 2=moved/cancelled
                    var upPos: Offset? = null
                    withTimeoutOrNull(longPressTimeoutMs) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == downId } ?: break
                            if (change.changedToUp()) {
                                phase1Result = 1
                                upPos = change.position
                                break
                            }
                            if (change.isConsumed || (change.position - downPos).getDistance() > touchSlopPx) {
                                phase1Result = 2
                                break
                            }
                        }
                    }

                    val tapPosition = upPos
                    if (phase1Result == 1 && tapPosition != null) {
                        // Quick tap -> distinguish single tap vs double tap
                        val now = System.currentTimeMillis()
                        val isDoubleTap = (now - lastTapUpTimeMs) <= doubleTapTimeoutMs &&
                            (tapPosition - lastTapPos).getDistance() <= doubleTapSlopPx
                        if (isDoubleTap) {
                            pendingSingleTapJob?.cancel()
                            pendingSingleTapJob = null
                            lastTapUpTimeMs = 0L
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (tapPosition.y < size.height / 2f) {
                                val nextAutoPlay = !latestSettings.autoPlayNext
                                onUpdateSettings { it.copy(autoPlayNext = nextAutoPlay) }
                                Toast.makeText(
                                    context,
                                    if (nextAutoPlay) "已开启连播" else "已关闭连播",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                onOpenComments(aweme.awemeId)
                            }
                        } else {
                            lastTapUpTimeMs = now
                            lastTapPos = tapPosition
                            pendingSingleTapJob?.cancel()
                            pendingSingleTapJob = scope.launch {
                                delay(doubleTapTimeoutMs)
                                val p = latestExoPlayer
                                if (isImagePost) {
                                    val nextPaused = !userPaused
                                    userPaused = nextPaused
                                    if (nextPaused) p?.pause() else p?.play()
                                } else if (p != null) {
                                    if (p.isPlaying || p.playWhenReady) {
                                        userPaused = true
                                        p.pause()
                                    } else {
                                        userPaused = false
                                        p.play()
                                    }
                                }
                            }
                        }
                    } else if (phase1Result == 0) {
                        // Long press triggered!
                        pendingSingleTapJob?.cancel()
                        pendingSingleTapJob = null
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                        if (downPos.x >= size.width * 0.5f) {
                            // Right-half long press: speed boost + swipe-down lock / swipe-up unlock
                            var unlockedInThisGesture = false
                            isFastForwarding = true
                            val anchorY = downPos.y

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == downId } ?: break
                                if (change.changedToUp()) {
                                    change.consume()
                                    break
                                }
                                if (change.positionChanged()) {
                                    // Consume drag so VerticalPager does NOT scroll while locking/unlocking speed
                                    change.consume()
                                    val dy = change.position.y - anchorY
                                    if (dy >= lockThresholdPx && !isSpeedLocked) {
                                        isSpeedLocked = true
                                        unlockedInThisGesture = false
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    } else if (dy <= -lockThresholdPx && (isSpeedLocked || !unlockedInThisGesture)) {
                                        isSpeedLocked = false
                                        speedIndex = 1 // Restore default 1.0x
                                        isFastForwarding = false
                                        unlockedInThisGesture = true
                                        speedToastText = "已解锁 · 恢复默认 1.0x"
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                            isFastForwarding = false
                        } else {
                            // Left-half long press: open quick action sheet
                            showQuickSheet = true
                            waitForUpOrCancellation()
                        }
                    }
                }
            }
    ) {
        // Video / Photo-carousel container smoothly shrinks into top 44% viewport while comments sheet is open
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(videoViewportFraction)
                .align(Alignment.TopCenter),
        ) {
            if (isImagePost) {
                HorizontalPager(
                    state = photoPagerState,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { photoIndex ->
                    AsyncImage(
                        model = imageUrls[photoIndex],
                        contentDescription = "图文第 ${photoIndex + 1} 张",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                    )
                }
            } else {
                if (exoPlayer != null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(R.layout.view_texture_player, null) as PlayerView).apply {
                                player = exoPlayer
                                useController = false
                                keepScreenOn = shouldKeepScreenOn
                                resizeMode = if (fillScreen && !isCommentsOpen) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else AspectRatioFrameLayout.RESIZE_MODE_FIT
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                            }
                        },
                        update = { pv ->
                            if (pv.player !== exoPlayer) {
                                pv.player = exoPlayer
                            }
                            if (pv.keepScreenOn != shouldKeepScreenOn) {
                                pv.keepScreenOn = shouldKeepScreenOn
                            }
                            pv.resizeMode = if (fillScreen && !isCommentsOpen) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            else AspectRatioFrameLayout.RESIZE_MODE_FIT
                        },
                        onRelease = { pv ->
                            pv.keepScreenOn = false
                            pv.player = null
                        },
                    )
                }

                // Smoothly cross-fade cover out only after the first video frame is painted on TextureView
                val coverAlpha by animateFloatAsState(
                    targetValue = if (isActive && hasFirstFrame) 0f else 1f,
                    animationSpec = tween(durationMillis = 90),
                    label = "coverAlpha",
                )
                if (aweme.coverUrl.isNotBlank() && coverAlpha > 0.01f) {
                    AsyncImage(
                        model = aweme.coverUrl,
                        contentDescription = null,
                        contentScale = if (fillScreen && !isCommentsOpen) ContentScale.Crop else ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(coverAlpha),
                    )
                }
            }
        }

        // Scrolling Danmaku Overlay (mounted only on the active video to avoid off-screen overhead)
        if (isActive && settings.danmakuEnabled) {
            DanmakuOverlay(
                awemeId = aweme.awemeId,
                videoDurationMs = aweme.video.duration.toLong().coerceAtLeast(30_000L),
                exoPlayer = exoPlayer,
                isActive = isActive,
                isPlaying = isPlaying,
                settings = settings,
                api = api,
                localInjected = localDanmaku,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 56.dp)
                    .alpha(overlayAlpha),
            )
        }

        // Subtle bottom scrim for caption legibility (Brush remembered to avoid per-recomposition allocation)
        if (!pureMode) {
            val bottomScrim = remember {
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f))
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(210.dp)
                    .alpha(overlayAlpha)
                    .background(bottomScrim)
            )
        }

        // Right-half long-press / transient feedback pill (hidden once speed lock is released so it never obscures video)
        val showSpeedPill = isFastForwarding || speedToastText != null
        AnimatedVisibility(
            visible = showSpeedPill,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 62.dp),
        ) {
            val pillLabel = when {
                speedToastText != null -> speedToastText!!
                isFastForwarding && isSpeedLocked -> "已锁定 ${formatSpeed(settings.longPressSpeed)} · 松手保持"
                isFastForwarding -> "${formatSpeed(settings.longPressSpeed)} 快进中 · 下滑锁定"
                isSpeedLocked -> "${formatSpeed(settings.longPressSpeed)} 已锁定 · 长按上滑解锁"
                else -> ""
            }
            VideoGlassPill(
                selected = isFastForwarding || isSpeedLocked,
                cornerRadius = 20.dp,
                onClick = if (isSpeedLocked && !isFastForwarding) {
                    {
                        isSpeedLocked = false
                        speedIndex = 1
                        speedToastText = "已解锁 · 恢复默认 1.0x"
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                } else null,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (isSpeedLocked) Icons.Default.Lock else Icons.Default.FastForward,
                        contentDescription = null,
                        tint = if (speedToastText != null) Color.White.copy(alpha = 0.85f) else GrassAccent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = pillLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Double-tap heart feedback
        heartBurstPos?.let { pos ->
            val halfPx = with(density) { 40.dp.toPx() }
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                tint = Color(0xFFFF5C77),
                modifier = Modifier
                    .offset {
                        IntOffset((pos.x - halfPx).roundToInt(), (pos.y - halfPx).roundToInt())
                    }
                    .size(80.dp),
            )
        }

        // Error / Buffering / Paused center state
        when {
            playbackError != null -> {
                VideoGlassPill(
                    cornerRadius = 20.dp,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(playbackError.orEmpty(), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                fallbackIdx = 0
                                val p = exoPlayer
                                val url = resolved?.primaryUrl
                                if (p != null && url != null) playUrl(p, url)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GrassAccent,
                                contentColor = Color(0xFF0E1A15),
                            ),
                        ) { Text("重试", fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            showSpinner && isActive -> {
                DyDotLoadingIndicator(
                    size = 56.dp,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }

        // Long-video (>10 min) centered duration reminder banner
        AnimatedVisibility(
            visible = longVideoBannerText != null && isActive,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.76f))
                    .padding(horizontal = 18.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = longVideoBannerText.orEmpty(),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                )
            }
        }

        // Beautified frosted-glass rounded play icon — briefly shown for 0.9s on pause then fades out cleanly
        AnimatedVisibility(
            visible = showPauseBadge && isActive && playbackError == null,
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.84f, animationSpec = tween(170)),
            exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.92f, animationSpec = tween(180)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            BeautifiedPauseBadge()
        }

        // Bottom progress bar: segmented photo-carousel indicator for image posts, scrub bar for videos
        if (!pureMode && isImagePost && imageUrls.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = bottomClearance + 10.dp)
                    .fillMaxWidth()
                    .alpha(overlayAlpha),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (idx in imageUrls.indices) {
                    val isCurrent = idx == photoPagerState.currentPage
                    val isPassed = idx < photoPagerState.currentPage
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(if (isCurrent) 3.dp else 2.2.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                when {
                                    isCurrent -> GrassAccent
                                    isPassed -> Color.White.copy(alpha = 0.68f)
                                    else -> Color.White.copy(alpha = 0.24f)
                                }
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                scope.launch { photoPagerState.animateScrollToPage(idx) }
                            }
                    )
                }
            }
        } else if (!pureMode && !isImagePost && exoPlayer != null) {
            IsolatedProgressSection(
                exoPlayer = exoPlayer!!,
                isActive = isActive,
                isPlaying = isPlaying,
                onSeekingChanged = { isSeeking = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomClearance)
                    .fillMaxWidth(),
            )
        }

        val mixBarExtraBottom = if (!pureMode && mixInfo != null) 56.dp else 0.dp

        // Right action rail: solid Douyin-style rounded icons + user-customizable opacity
        if (!pureMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 13.dp, bottom = bottomClearance + 32.dp + mixBarExtraBottom)
                    .alpha(overlayAlpha * settings.rightRailOpacity.coerceIn(0.25f, 1.0f)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                var isFollowedLocal by remember(aweme.awemeId, aweme.author.followStatus) {
                    mutableStateOf(aweme.author.isFollowed)
                }
                var showFollowJustSucceeded by remember(aweme.awemeId) { mutableStateOf(false) }
                var followInFlight by remember(aweme.awemeId) { mutableStateOf(false) }

                Box(
                    modifier = Modifier.height(55.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    AsyncImage(
                        model = aweme.author.avatarUrl,
                        contentDescription = aweme.author.nickname,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, Color.White.copy(alpha = 0.92f), CircleShape)
                            .background(Color(0xFF1C201E))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onOpenAuthor(aweme.author) },
                    )
                    val canFollow = (aweme.author.uid.isNotBlank() || aweme.author.secUid.isNotBlank()) &&
                        (!isFollowedLocal || showFollowJustSucceeded)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = canFollow,
                        enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.7f, animationSpec = tween(180)),
                        exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.6f, animationSpec = tween(180)),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(if (showFollowJustSucceeded) GrassAccent else Color(0xFFFF3B5C))
                                .border(1.2.dp, Color.White.copy(alpha = 0.9f), CircleShape)
                                .clickable(
                                    enabled = !followInFlight && !isFollowedLocal,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    followInFlight = true
                                    isFollowedLocal = true
                                    showFollowJustSucceeded = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ActionWriteScope.launch {
                                        api.followUser(
                                            uid = aweme.author.uid,
                                            secUid = aweme.author.secUid,
                                            follow = true,
                                        ).onSuccess {
                                            delay(700L)
                                            showFollowJustSucceeded = false
                                        }.onFailure { err ->
                                            if (err is CancellationException) return@onFailure
                                            isFollowedLocal = false
                                            showFollowJustSucceeded = false
                                            Toast.makeText(
                                                context.applicationContext,
                                                err.message ?: "关注失败",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                        followInFlight = false
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (showFollowJustSucceeded) Icons.Rounded.Check else Icons.Rounded.Add,
                                contentDescription = if (showFollowJustSucceeded) "已关注" else "关注作者",
                                tint = if (showFollowJustSucceeded) Color(0xFF0E1A15) else Color.White,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }

                val displayDiggCount = (aweme.statistics.diggCount + (if (isLikedLocal) 1 else 0) - (if (initialLiked) 1 else 0))
                    .coerceAtLeast(0L)
                CleanRailAction(
                    icon = Icons.Rounded.Favorite,
                    tint = if (isLikedLocal) Color(0xFFFF5C77) else Color.White.copy(alpha = 0.92f),
                    label = formatCount(displayDiggCount),
                    iconSize = 33.dp,
                    onClick = { submitLike(!isLikedLocal) },
                )

                CleanRailAction(
                    icon = Icons.Rounded.Sms,
                    tint = Color.White.copy(alpha = 0.92f),
                    label = formatCount(aweme.statistics.commentCount),
                    iconSize = 31.dp,
                    onClick = { onOpenComments(aweme.awemeId) },
                )

                if (settings.showCollectButton) {
                    val displayCollectCount = (
                        aweme.statistics.collectCount +
                            (if (isCollectedLocal) 1 else 0) -
                            (if (initialCollected) 1 else 0)
                        ).coerceAtLeast(0L)
                    CleanRailAction(
                        icon = Icons.Rounded.Star,
                        tint = if (isCollectedLocal) Color(0xFFFFCA28) else Color.White.copy(alpha = 0.92f),
                        label = if (displayCollectCount > 0L) formatCount(displayCollectCount) else "收藏",
                        iconSize = 33.dp,
                        onClick = { submitCollect(!isCollectedLocal) },
                    )
                }

                CleanRailAction(
                    icon = Icons.Rounded.MoreHoriz,
                    tint = Color.White.copy(alpha = 0.92f),
                    label = when {
                        isSpeedLocked -> "${formatSpeed(settings.longPressSpeed)}"
                        speeds[speedIndex] != 1.0f -> "${speeds[speedIndex]}x"
                        else -> "更多"
                    },
                    iconSize = 30.dp,
                    onClick = { showQuickSheet = true },
                )

                VideoGlassPill(
                    cornerRadius = 19.dp,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleMute()
                    },
                    modifier = Modifier
                        .size(38.dp)
                        .then(
                            if (isMuted) {
                                Modifier.border(1.dp, GrassAccent.copy(alpha = 0.65f), CircleShape)
                            } else {
                                Modifier
                            }
                        ),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (isMuted) "点击取消静音" else "点击静音",
                            tint = if (isMuted) GrassAccent else Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        } else {
            VideoGlassPill(
                cornerRadius = 20.dp,
                onClick = { pureMode = false },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 26.dp)
                    .size(38.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = "退出清屏",
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Bottom-left metadata: restrained quality micro-tag + expandable 2-line caption
        if (!pureMode) {
            val textShadow = remember { Shadow(color = Color.Black.copy(alpha = 0.55f), blurRadius = 6f) }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 76.dp, bottom = bottomClearance + 28.dp + mixBarExtraBottom)
                    .alpha(overlayAlpha),
            ) {
                // Douyin-style circular danmaku icon above POI & author row
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0x7A242628))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { showSendDanmaku = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_danmaku_edit),
                        contentDescription = if (settings.danmakuEnabled) "发弹幕" else "弹幕已关，点击编辑",
                        tint = if (settings.danmakuEnabled) Color.White.copy(alpha = 0.86f) else Color.White.copy(alpha = 0.44f),
                        modifier = Modifier.size(22.dp),
                    )
                }

                // Video POI location pill (shown whenever the author tagged a location)
                val poiParts = remember(aweme.awemeId, aweme.poiInfo) { aweme.poiInfo?.displayParts() }
                if (poiParts != null) {
                    Spacer(Modifier.height(7.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x8A151719))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = "定位",
                            tint = Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = poiParts.first,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (poiParts.second.isNotBlank()) {
                            Text(
                                text = " | ",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.42f),
                            )
                            Text(
                                text = poiParts.second,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "@${aweme.author.nickname.ifBlank { "抖音作者" }}",
                        style = TextStyle(
                            fontSize = MaterialTheme.typography.titleMedium.fontSize,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            shadow = textShadow,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onOpenAuthor(aweme.author) },
                    )
                    if (isImagePost) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0x62121614))
                                .border(0.6.dp, GrassAccent.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    if (imageUrls.size > 1) {
                                        scope.launch {
                                            photoPagerState.animateScrollToPage((photoPagerState.currentPage + 1) % imageUrls.size)
                                        }
                                    }
                                }
                                .padding(horizontal = 7.dp, vertical = 2.5.dp),
                        ) {
                            Text(
                                text = "图文 · ${photoPagerState.currentPage + 1}/${imageUrls.size}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = GrassAccent,
                            )
                        }
                    } else if (resolved != null) {
                        val isUltra = resolved.qualityLabel == "4K" || resolved.qualityLabel == "2K"
                        val isFullHd = resolved.qualityLabel == "1080P"
                        val pillTextColor = when {
                            isUltra -> Color(0xFFF6D58E)
                            isFullHd -> Color(0xFFF3F7F5)
                            else -> Color(0xFFD5DDD9)
                        }
                        val pillBorderColor = when {
                            isUltra -> Color(0x58F6D58E)
                            isFullHd -> Color(0x3DFFFFFF)
                            else -> Color(0x28FFFFFF)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0x62121614))
                                .border(0.6.dp, pillBorderColor, RoundedCornerShape(7.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { showQualitySheet = true }
                                .padding(horizontal = 7.dp, vertical = 2.5.dp),
                        ) {
                            Text(
                                text = "${resolved.qualityLabel} · ${if (resolved.codecLabel == "H.265") "HEVC" else "AVC"}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isUltra) FontWeight.SemiBold else FontWeight.Medium,
                                color = pillTextColor,
                            )
                        }
                    }
                }
                if (aweme.desc.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = aweme.desc,
                        style = TextStyle(
                            fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                            lineHeight = MaterialTheme.typography.bodyMedium.lineHeight,
                            color = Color.White.copy(alpha = 0.9f),
                            shadow = textShadow,
                        ),
                        maxLines = if (expandDesc) 8 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { expandDesc = !expandDesc },
                    )
                }
                var resolvedLocation by remember(aweme.awemeId) {
                    mutableStateOf(
                        aweme.resolvedPublishLocation()
                            .ifBlank { PublishLocationResolver.getCached(aweme.awemeId, aweme.author.secUid).orEmpty() },
                    )
                }
                LaunchedEffect(isActive, isResumed, aweme.awemeId) {
                    if (isActive && isResumed && resolvedLocation.isBlank()) {
                        // Instant check of pre-warmed cache first (0ms), otherwise tiny 60ms fling-guard before fetch
                        PublishLocationResolver.getCached(aweme.awemeId, aweme.author.secUid)
                            ?.takeIf { it.isNotBlank() }
                            ?.let {
                                resolvedLocation = it
                                return@LaunchedEffect
                            }
                        delay(60)
                        val loc = api.resolveVideoLocation(aweme)
                        if (loc.isNotBlank()) {
                            resolvedLocation = loc
                        }
                    }
                }
                val metaLine = remember(aweme.awemeId, aweme.createTime, resolvedLocation) {
                    val timeText = formatPublishTime(aweme.createTime)
                    buildString {
                        if (timeText.isNotBlank()) append(timeText)
                        if (resolvedLocation.isNotBlank()) {
                            if (isNotEmpty()) append("   ")
                            append("IP：$resolvedLocation")
                        }
                    }
                }
                if (metaLine.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = metaLine,
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            fontFeatureSettings = "tnum",
                            color = Color.White.copy(alpha = 0.56f),
                            shadow = textShadow,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Bottom collection (合集) bar sitting cleanly above the progress bar
        if (!pureMode && mixInfo != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = bottomClearance + 34.dp)
                    .alpha(overlayAlpha)
                    .background(Color(0xB8111315))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { showMixSheet = true }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = GrassAccent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = "合集 · ${mixInfo.mixName}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.94f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val curEp = mixInfo.statis?.currentEpisode ?: 0L
                val totalEp = mixInfo.totalEpisodes
                val epLabel = when {
                    curEp > 0L && totalEp > 0L -> "第${curEp}集 / 共${totalEp}集"
                    totalEp > 0L -> "共${totalEp}集"
                    else -> ""
                }
                if (epLabel.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = epLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "查看合集",
                    tint = Color.White.copy(alpha = 0.68f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }

    if (showMixSheet && mixInfo != null) {
        MixCollectionSheet(
            mixInfo = mixInfo,
            currentAwemeId = aweme.awemeId,
            api = api,
            onSelectEpisode = { episodes, idx ->
                showMixSheet = false
                onOpenMixPlaylist(episodes, idx)
            },
            onDismiss = { showMixSheet = false },
        )
    }

    // Compact Quick Action Sheet (triggered by left-half long-press or "More" three-dot icon)
    if (showQuickSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQuickSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = tokens.bgLayer2,
            contentColor = tokens.textPrimary,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 4.dp)
                        .width(34.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(tokens.morandi.copy(alpha = 0.28f))
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 16.dp),
            ) {
                // Header row: title + clickable current stream quality badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "播放控制",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                    if (resolved != null) {
                        val codecTag = if (resolved.codecLabel.contains("265")) "HEVC" else "H.264"
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    showQuickSheet = false
                                    showQualitySheet = true
                                },
                        ) {
                            Text(
                                text = "${resolved.qualityLabel} · $codecTag" +
                                    if (resolved.bitRate > 0) " · ${resolved.bitRate / 1000}k" else "",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Compact playback speed strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "倍速",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                        modifier = Modifier.padding(end = 2.dp),
                    )
                    speeds.forEachIndexed { idx, sp ->
                        val active = !isSpeedLocked && speedIndex == idx
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    else tokens.bgLayer1.copy(alpha = 0.72f)
                                )
                                .border(
                                    width = if (active) 1.dp else 0.5.dp,
                                    color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                    else tokens.morandi.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable {
                                    isSpeedLocked = false
                                    speedIndex = idx
                                },
                        ) {
                            Text(
                                text = "${sp}x",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.primary else tokens.textPrimary,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = tokens.morandi.copy(alpha = 0.12f))
                Spacer(Modifier.height(12.dp))

                // 2x4 compact action grid (replaces tall 7-row list, cuts sheet height by ~50%)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickGridTile(
                        icon = Icons.Default.Edit,
                        label = "发弹幕",
                        active = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            showQuickSheet = false
                            showSendDanmaku = true
                        },
                    )
                    QuickGridTile(
                        icon = Icons.Default.Subtitles,
                        label = if (settings.danmakuEnabled) "弹幕已开" else "弹幕已关",
                        active = settings.danmakuEnabled,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onToggleDanmaku(!settings.danmakuEnabled)
                            showQuickSheet = false
                        },
                    )
                    QuickGridTile(
                        icon = if (pureMode) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        label = if (pureMode) "退出清屏" else "清屏观看",
                        active = pureMode,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            pureMode = !pureMode
                            showQuickSheet = false
                        },
                    )
                    QuickGridTile(
                        icon = Icons.Default.AspectRatio,
                        label = if (fillScreen) "画面满屏" else "画面适应",
                        active = fillScreen,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            fillScreen = !fillScreen
                            showQuickSheet = false
                        },
                    )
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickGridTile(
                        icon = Icons.Default.HighQuality,
                        label = "清晰度",
                        active = manualStream != null,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            showQuickSheet = false
                            showQualitySheet = true
                        },
                    )
                    QuickGridTile(
                        icon = Icons.Default.PlayArrow,
                        label = if (settings.autoPlayNext) "连播已开" else "自动连播",
                        active = settings.autoPlayNext,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onUpdateSettings { it.copy(autoPlayNext = !it.autoPlayNext) }
                            showQuickSheet = false
                        },
                    )
                    QuickGridTile(
                        icon = Icons.Default.Link,
                        label = "复制链接",
                        active = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("douyin", "https://www.douyin.com/video/${aweme.awemeId}"))
                            Toast.makeText(context, "已复制视频链接", Toast.LENGTH_SHORT).show()
                            showQuickSheet = false
                        },
                    )
                    QuickGridTile(
                        icon = Icons.Default.OpenInBrowser,
                        label = "浏览器开",
                        active = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.douyin.com/video/${aweme.awemeId}"))
                                )
                            }
                            showQuickSheet = false
                        },
                    )
                }
            }
        }
    }

    if (showQualitySheet) {
        ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = tokens.bgLayer2,
            contentColor = tokens.textPrimary,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "清晰度与编码格式",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                )
                Spacer(Modifier.height(12.dp))

                Text(
                    text = "当前视频可用流（点击立即切换）",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary,
                )
                Spacer(Modifier.height(8.dp))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    allStreams.forEach { stream ->
                        val isSelected = resolved?.primaryUrl == stream.primaryUrl
                        val codecTag = if (stream.codecLabel.contains("265")) "HEVC" else "H.264"
                        val resDetail = buildList {
                            if (stream.width > 0 && stream.height > 0) add("${stream.width}×${stream.height}")
                            if (stream.bitRate > 0) add("${stream.bitRate / 1000} kbps")
                        }.joinToString(" · ")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    else tokens.bgLayer1.copy(alpha = 0.65f)
                                )
                                .border(
                                    width = if (isSelected) 1.dp else 0.5.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                    else tokens.morandi.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    manualStream = stream
                                    fallbackIdx = 0
                                    showQualitySheet = false
                                    Toast.makeText(
                                        context,
                                        "已切换：${stream.qualityLabel} · $codecTag",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = "${stream.qualityLabel} · $codecTag",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else tokens.textPrimary,
                                )
                                if (resDetail.isNotBlank()) {
                                    Text(
                                        text = resDetail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.textSecondary,
                                    )
                                }
                            }
                            if (isSelected) {
                                Text(
                                    text = "当前",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = tokens.morandi.copy(alpha = 0.14f))
                Spacer(Modifier.height(12.dp))

                Text(
                    text = "全局默认分辨率",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        QualityPreference.MAX to "最高画质",
                        QualityPreference.P1080 to "1080P",
                        QualityPreference.P720 to "720P",
                    ).forEach { (pref, shortLabel) ->
                        FilterChip(
                            selected = settings.quality == pref,
                            onClick = {
                                manualStream = null
                                fallbackIdx = 0
                                onUpdateQualityCodec(pref, settings.codec)
                            },
                            label = { Text(shortLabel) },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "全局默认编码格式",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        CodecPreference.AUTO to "自动",
                        CodecPreference.H265 to "HEVC",
                        CodecPreference.H264 to "H.264",
                    ).forEach { (pref, shortLabel) ->
                        FilterChip(
                            selected = settings.codec == pref,
                            onClick = {
                                manualStream = null
                                fallbackIdx = 0
                                onUpdateQualityCodec(settings.quality, pref)
                            },
                            label = { Text(shortLabel) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showSendDanmaku) {
        SendDanmakuSheet(
            settings = settings,
            onUpdateSettings = onUpdateSettings,
            sending = sendingDanmaku,
            onDismiss = { if (!sendingDanmaku) showSendDanmaku = false },
            onSend = { text ->
                if (sendingDanmaku) return@SendDanmakuSheet
                val offsetMs = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
                sendingDanmaku = true
                scope.launch {
                    val res = api.sendDanmaku(aweme.awemeId, text, offsetMs)
                    sendingDanmaku = false
                    res.onSuccess { resp ->
                        if (!settings.danmakuEnabled) {
                            onToggleDanmaku(true)
                        }
                        localDanmaku = localDanmaku + DanmakuItem(
                            danmakuId = resp.danmakuId.ifBlank { "local_${System.currentTimeMillis()}" },
                            itemId = aweme.awemeId,
                            offsetTime = offsetMs,
                            text = text,
                            isLocal = true,
                        )
                        showSendDanmaku = false
                        Toast.makeText(context, "弹幕已发送", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "弹幕发送失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }
}

@Composable
private fun IsolatedProgressSection(
    exoPlayer: ExoPlayer,
    isActive: Boolean,
    isPlaying: Boolean,
    onSeekingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var currentPos by remember(exoPlayer) { mutableLongStateOf(0L) }
    var duration by remember(exoPlayer) { mutableLongStateOf(0L) }
    var seeking by remember(exoPlayer) { mutableStateOf(false) }
    var seekFraction by remember(exoPlayer) { mutableFloatStateOf(0f) }

    // Zero-idle polling: sync once when activated, only poll while actively playing.
    LaunchedEffect(isActive, isPlaying, exoPlayer) {
        if (!isActive) return@LaunchedEffect
        currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        duration = exoPlayer.duration.coerceAtLeast(0L)
        while (isActive && isPlaying) {
            delay(350L)
            if (!seeking) {
                currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                duration = exoPlayer.duration.coerceAtLeast(0L)
            }
        }
    }

    if (duration <= 0L) return

    val progress = if (seeking) seekFraction else (currentPos.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = seeking,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.padding(bottom = 26.dp),
        ) {
            VideoGlassPill(cornerRadius = 16.dp) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatTime((seekFraction * duration).toLong()),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = " / ${formatTime(duration)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.58f),
                    )
                }
            }
        }

        SlimVideoProgressBar(
            progress = progress,
            currentTimeMs = if (seeking) (seekFraction * duration).toLong() else currentPos,
            durationMs = duration,
            isSeeking = seeking,
            onSeekStart = { frac ->
                seeking = true
                seekFraction = frac
                onSeekingChanged(true)
            },
            onSeekChange = { frac ->
                seekFraction = frac
            },
            onSeekEnd = { frac ->
                exoPlayer.seekTo((frac * duration).toLong())
                currentPos = (frac * duration).toLong()
                seeking = false
                onSeekingChanged(false)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Refined frosted-glass pause indicator:
 * - 68dp translucent circle with dark radial sheen & subtle top-lit border
 * - Optically centered (+2dp right), softly rounded play triangle drawn via Canvas
 */
@Composable
private fun BeautifiedPauseBadge(modifier: Modifier = Modifier) {
    val circleFill = remember {
        Brush.radialGradient(
            colors = listOf(
                Color(0x9A161D19),
                Color(0x700B0F0D),
            )
        )
    }
    val borderBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.34f),
                Color.White.copy(alpha = 0.09f),
            )
        )
    }
    Box(
        modifier = modifier
            .size(68.dp)
            .clip(CircleShape)
            .background(circleFill)
            .border(width = 0.9.dp, brush = borderBrush, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(30.dp)) {
            val w = size.width
            val h = size.height
            // Optically shift triangle slightly right so visual centroid matches the circle center
            val shiftX = w * 0.08f
            val path = Path().apply {
                moveTo(w * 0.24f + shiftX, h * 0.16f)
                lineTo(w * 0.84f + shiftX, h * 0.50f)
                lineTo(w * 0.24f + shiftX, h * 0.84f)
                close()
            }
            val cornerEffect = PathEffect.cornerPathEffect(w * 0.14f)
            // Soft shadow layer
            drawPath(
                path = path,
                color = Color.Black.copy(alpha = 0.28f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = cornerEffect),
            )
            // Main crisp white rounded play glyph
            drawPath(
                path = path,
                color = Color.White.copy(alpha = 0.94f),
                style = Fill,
            )
            drawPath(
                path = path,
                color = Color.White.copy(alpha = 0.94f),
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = cornerEffect),
            )
        }
    }
}

/**
 * Ultra-slim bottom progress bar with inline tabular timestamps (currentTime / duration):
 * - Left: current time (e.g. 00:18), Center: hairline track (2dp resting -> 5dp scrubbing), Right: total duration (e.g. 01:45).
 * - Relative horizontal scrubbing: always starts from current playback position, never jumps to touch point.
 */
@Composable
private fun SlimVideoProgressBar(
    progress: Float,
    currentTimeMs: Long,
    durationMs: Long,
    isSeeking: Boolean,
    onSeekStart: (Float) -> Unit,
    onSeekChange: (Float) -> Unit,
    onSeekEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackHeight by animateDpAsState(
        targetValue = if (isSeeking) 5.dp else 2.dp,
        animationSpec = tween(130),
        label = "trackHeight",
    )
    val latestProgress by rememberUpdatedState(progress)
    var dragFraction by remember { mutableFloatStateOf(progress) }
    val timeShadow = remember { Shadow(color = Color.Black.copy(alpha = 0.65f), blurRadius = 5f) }
    val timeStyle = remember(isSeeking) {
        TextStyle(
            fontSize = 10.sp,
            fontWeight = if (isSeeking) FontWeight.SemiBold else FontWeight.Medium,
            fontFeatureSettings = "tnum",
            color = if (isSeeking) GrassAccent else Color.White.copy(alpha = 0.78f),
            shadow = timeShadow,
        )
    }

    Row(
        modifier = modifier
            .height(28.dp)
            .padding(horizontal = 12.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        // Relative scrubbing: always start from current playback progress, never jump to touch point
                        dragFraction = latestProgress.coerceIn(0f, 1f)
                        onSeekStart(dragFraction)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val delta = dragAmount / size.width.coerceAtLeast(1).toFloat()
                        dragFraction = (dragFraction + delta).coerceIn(0f, 1f)
                        onSeekChange(dragFraction)
                    },
                    onDragEnd = { onSeekEnd(dragFraction) },
                    onDragCancel = { onSeekEnd(dragFraction) },
                )
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = formatTime(currentTimeMs),
            style = timeStyle,
            maxLines = 1,
        )
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(14.dp)
        ) {
            val barH = trackHeight.toPx()
            val y = (size.height - barH) / 2f
            val radius = CornerRadius(barH / 2f, barH / 2f)
            // Track background
            drawRoundRect(
                color = Color.White.copy(alpha = if (isSeeking) 0.28f else 0.18f),
                topLeft = Offset(0f, y),
                size = Size(size.width, barH),
                cornerRadius = radius,
            )
            // Active fill
            val activeW = (size.width * progress.coerceIn(0f, 1f)).coerceAtLeast(0f)
            drawRoundRect(
                color = if (isSeeking) GrassAccent else Color.White.copy(alpha = 0.88f),
                topLeft = Offset(0f, y),
                size = Size(activeW, barH),
                cornerRadius = radius,
            )
            // Subtle dot only while actively scrubbing
            if (isSeeking) {
                drawCircle(
                    color = Color.White,
                    radius = 5.5.dp.toPx(),
                    center = Offset(activeW.coerceIn(6f, size.width - 6f), y + barH / 2f),
                )
            }
        }
        Text(
            text = formatTime(durationMs),
            style = timeStyle.copy(
                color = Color.White.copy(alpha = if (isSeeking) 0.86f else 0.62f),
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun CleanRailAction(
    icon: ImageVector,
    tint: Color,
    label: String,
    iconSize: Dp = 30.dp,
    onClick: () -> Unit,
) {
    val shadow = remember { Shadow(color = Color.Black.copy(alpha = 0.55f), blurRadius = 8f) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = TextStyle(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.92f),
                shadow = shadow,
            ),
        )
    }
}

@Composable
private fun QuickGridTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalBloomTokens.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else tokens.bgLayer1.copy(alpha = 0.68f)
            )
            .border(
                width = if (active) 1.dp else 0.5.dp,
                color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                else tokens.morandi.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) MaterialTheme.colorScheme.primary else tokens.textPrimary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) MaterialTheme.colorScheme.primary else tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

fun formatSpeed(speed: Float): String {
    return if (speed % 1f == 0f) "${speed.toInt()}.0x" else "${speed}x"
}

fun formatCount(value: Long): String = when {
    value >= 100_000_000L -> String.format("%.1f亿", value / 100_000_000.0)
    value >= 10_000L -> String.format("%.1f万", value / 10_000.0)
    else -> value.toString()
}

fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%02d:%02d", min, sec)
}

fun formatPublishTime(createTimeSec: Long): String {
    if (createTimeSec <= 0L) return ""
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = createTimeSec * 1000L
    return String.format(
        "%04d-%02d-%02d %02d:%02d:%02d",
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH) + 1,
        cal.get(java.util.Calendar.DAY_OF_MONTH),
        cal.get(java.util.Calendar.HOUR_OF_DAY),
        cal.get(java.util.Calendar.MINUTE),
        cal.get(java.util.Calendar.SECOND),
    )
}
