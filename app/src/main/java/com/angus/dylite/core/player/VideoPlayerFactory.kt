package com.angus.dylite.core.player

import android.content.Context
import android.net.Uri
import android.os.Process
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.angus.dylite.core.signer.ABogusSigner
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
object VideoPlayerFactory {
    private const val TAG = "VideoPlayerFactory"
    private const val PRELOAD_BYTES_PRIMARY = 1_024_000L // Pre-buffer first 1 MB of next video (moov + keyframes)
    private const val PRELOAD_BYTES_SECONDARY = 512_000L // Pre-buffer first 512 KB of page+2 for rapid swipes
    private const val VIDEO_CACHE_MAX_BYTES = 20L * 1024L * 1024L // Hard 20 MB LRU cap (preload heads only)
    private const val CACHE_FRAGMENT_BYTES = 1L * 1024L * 1024L   // 1 MB fragment granularity

    private val VIDEO_HEADERS: Map<String, String> = mapOf(
        "User-Agent" to ABogusSigner.DESKTOP_UA,
        "Referer" to "https://www.douyin.com/",
        "Accept" to "*/*",
        "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
        "sec-ch-ua" to """"Not/A)Brand";v="8", "Chromium";v="155", "Google Chrome";v="155"""",
        "sec-ch-ua-mobile" to "?0",
        "sec-ch-ua-platform" to "\"Windows\"",
    )

    // Dedicated OkHttpClient for active video streaming: IPv4-first DNS + tight timeouts for instant failover
    private val mediaHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(Ipv4FirstDns)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .dispatcher(Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 16
            })
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(4500, TimeUnit.MILLISECONDS)
            .writeTimeout(4500, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    // Isolated low-priority client for background next-video pre-caching (hard 6s callTimeout so it never hangs SimpleCache lock)
    private val preloadHttpClient: OkHttpClient by lazy {
        mediaHttpClient.newBuilder()
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var cacheDataSourceFactory: CacheDataSource.Factory? = null

    @Volatile
    private var preloadCacheDataSourceFactory: CacheDataSource.Factory? = null

    @Volatile
    private var mediaSourceFactory: DefaultMediaSourceFactory? = null

    @Volatile
    private var activePlayer: ExoPlayer? = null

    @Volatile
    private var standbyPlayer: ExoPlayer? = null

    @Volatile
    private var standbyPreparedUrl: String? = null

    private val preloadLock = Any()
    private val preloadExecutor = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "dylite-preload").apply { isDaemon = true }
    }
    private var activePreloadUrl: String? = null
    private var activeCacheWriter: CacheWriter? = null

    private fun getCache(context: Context): SimpleCache {
        simpleCache?.let { return it }
        synchronized(this) {
            simpleCache?.let { return it }
            val appCtx = context.applicationContext
            val cacheDir = File(appCtx.cacheDir, "video_lru_cache")
            return SimpleCache(
                cacheDir,
                LeastRecentlyUsedCacheEvictor(VIDEO_CACHE_MAX_BYTES),
                StandaloneDatabaseProvider(appCtx),
            ).also { simpleCache = it }
        }
    }

    private fun getCacheDataSourceFactory(context: Context): CacheDataSource.Factory {
        cacheDataSourceFactory?.let { return it }
        synchronized(this) {
            cacheDataSourceFactory?.let { return it }
            val cache = getCache(context)
            val upstream = FastVideoDataSource.Factory(mediaHttpClient, VIDEO_HEADERS)
            // Read-only cache for active playback: consumes preloaded head chunks from SSD for 0ms start,
            // then streams the remainder directly in RAM without writing full 4K/long videos onto disk.
            return CacheDataSource.Factory()
                .setCache(cache)
                .setCacheWriteDataSinkFactory(null)
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .also { cacheDataSourceFactory = it }
        }
    }

    private fun getPreloadCacheDataSourceFactory(context: Context): CacheDataSource.Factory {
        preloadCacheDataSourceFactory?.let { return it }
        synchronized(this) {
            preloadCacheDataSourceFactory?.let { return it }
            val cache = getCache(context)
            val upstream = FastVideoDataSource.Factory(preloadHttpClient, VIDEO_HEADERS)
            val sinkFactory = CacheDataSink.Factory()
                .setCache(cache)
                .setFragmentSize(CACHE_FRAGMENT_BYTES)
            return CacheDataSource.Factory()
                .setCache(cache)
                .setCacheWriteDataSinkFactory(sinkFactory)
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .also { preloadCacheDataSourceFactory = it }
        }
    }

    private fun getMediaSourceFactory(context: Context): DefaultMediaSourceFactory {
        mediaSourceFactory?.let { return it }
        synchronized(this) {
            mediaSourceFactory?.let { return it }
            return DefaultMediaSourceFactory(getCacheDataSourceFactory(context))
                .also { mediaSourceFactory = it }
        }
    }

    /**
     * Sequentially pre-caches the upcoming 1-2 videos into SimpleCache on a low-priority background thread
     * so swiping down hits local SSD cache immediately (0ms network wait for moov + first keyframes).
     */
    fun preloadQueue(context: Context, targets: List<Pair<String, List<String>>>) {
        val valid = targets.filter { it.first.isNotBlank() }.take(2)
        if (valid.isEmpty()) return
        valid.forEach { (url, mirrors) -> VideoMirrorRegistry.register(url, mirrors) }

        val cache = getCache(context)
        val firstUrl = valid.first().first
        val pending = valid.mapIndexedNotNull { idx, (url, _) ->
            val bytes = if (idx == 0) PRELOAD_BYTES_PRIMARY else PRELOAD_BYTES_SECONDARY
            if (cache.isCached(url, 0L, bytes)) null else (url to bytes)
        }
        if (pending.isEmpty()) return

        synchronized(preloadLock) {
            if (activePreloadUrl == firstUrl) return
            runCatching { activeCacheWriter?.cancel() }
            activePreloadUrl = firstUrl
            val generation = ++preloadGeneration

            preloadExecutor.execute {
                for ((url, bytes) in pending) {
                    if (preloadGeneration != generation) break
                    if (cache.isCached(url, 0L, bytes)) continue
                    val ds = getPreloadCacheDataSourceFactory(context).createDataSourceForDownloading()
                    val spec = DataSpec.Builder()
                        .setUri(Uri.parse(url))
                        .setPosition(0L)
                        .setLength(bytes)
                        .build()
                    val writer = CacheWriter(ds, spec, null, null)
                    synchronized(preloadLock) {
                        if (preloadGeneration != generation) return@execute
                        activePreloadUrl = url
                        activeCacheWriter = writer
                    }
                    runCatching {
                        writer.cache()
                    }.onFailure { err ->
                        Log.d(TAG, "Preload ended for ${url.take(60)}: ${err.message}")
                    }
                }
                synchronized(preloadLock) {
                    if (preloadGeneration == generation) {
                        activeCacheWriter = null
                        activePreloadUrl = null
                    }
                }
            }
        }
    }

    fun preloadNext(context: Context, primaryUrl: String, fallbackUrls: List<String>) {
        preloadQueue(context, listOf(primaryUrl to fallbackUrls))
    }

    @Volatile
    private var preloadGeneration = 0L

    fun cancelPreload(onlyIfUrlMatches: String? = null) {
        synchronized(preloadLock) {
            if (onlyIfUrlMatches != null && activePreloadUrl != onlyIfUrlMatches) return
            preloadGeneration++
            runCatching { activeCacheWriter?.cancel() }
            activeCacheWriter = null
            activePreloadUrl = null
        }
    }

    /**
     * Stops both active and standby players when app goes to background or leaves video feeds,
     * releasing MediaCodec & AudioTrack immediately (0% background CPU/DSP drain).
     */
    fun onAppBackgrounded() {
        cancelPreload()
        synchronized(this) {
            standbyPreparedUrl = null
            listOfNotNull(activePlayer, standbyPlayer).forEach { player ->
                runCatching {
                    player.pause()
                    player.stop()
                    player.clearMediaItems()
                }
            }
        }
        runCatching { mediaHttpClient.connectionPool.evictAll() }
    }

    /**
     * Stops only the standby pre-decoder when leaving the feed tab so idle tabs hold zero extra decoders.
     */
    fun stopStandby() {
        cancelPreload()
        synchronized(this) {
            standbyPreparedUrl = null
            standbyPlayer?.let { p ->
                runCatching {
                    p.pause()
                    p.stop()
                    p.clearMediaItems()
                }
            }
        }
    }

    /**
     * Safely evicts all cached video entries through SimpleCache without deleting open journal handles.
     */
    fun clearVideoCache(context: Context) {
        cancelPreload()
        val cache = simpleCache ?: runCatching { getCache(context) }.getOrNull() ?: return
        runCatching {
            for (key in cache.keys.toList()) {
                runCatching { cache.removeResource(key) }
            }
        }.onFailure { err ->
            Log.w(TAG, "clearVideoCache warning: ${err.message}")
        }
    }

    fun releaseSharedPlayer() {
        cancelPreload()
        synchronized(this) {
            standbyPreparedUrl = null
            activePlayer?.let { runCatching { it.release() } }
            standbyPlayer?.let { runCatching { it.release() } }
            activePlayer = null
            standbyPlayer = null
        }
        runCatching { mediaHttpClient.connectionPool.evictAll() }
    }

    data class AcquiredPlayer(
        val player: ExoPlayer,
        val alreadyPrepared: Boolean,
    )

    /**
     * Single shared ExoPlayer acquisition:
     * Cancels any in-flight CacheWriter preload first so SimpleCache never blocks ExoPlayer on the
     * same URL key, and avoids opening a second concurrent 4K MediaCodec decoder on MediaTek SoCs.
     */
    fun acquirePlayer(
        context: Context,
        primaryUrl: String,
        mirrorUrls: List<String> = emptyList(),
    ): AcquiredPlayer {
        // Cancel preload only if it holds the SimpleCache lock for the exact URL we are about to play
        cancelPreload(onlyIfUrlMatches = primaryUrl.takeIf { it.isNotBlank() })
        if (primaryUrl.isNotBlank()) {
            VideoMirrorRegistry.register(primaryUrl, mirrorUrls)
        }
        synchronized(this) {
            standbyPreparedUrl = null
            standbyPlayer?.let { p ->
                runCatching {
                    p.pause()
                    p.stop()
                    p.clearMediaItems()
                    p.release()
                }
                standbyPlayer = null
            }
            val current = activePlayer ?: createFastPlayer(context, mediaHttpClient).also { activePlayer = it }
            return AcquiredPlayer(player = current, alreadyPrepared = false)
        }
    }

    /**
     * Pre-caches the first 512 KB of the upcoming video into SimpleCache without spawning a second
     * hardware MediaCodec decoder (keeps RAM and decoder slots free on all devices).
     */
    fun prePrepareNext(context: Context, primaryUrl: String, mirrorUrls: List<String>) {
        if (primaryUrl.isBlank()) return
        preloadNext(context, primaryUrl, mirrorUrls)
    }

    fun getSharedPlayer(context: Context): ExoPlayer {
        activePlayer?.let { return it }
        synchronized(this) {
            activePlayer?.let { return it }
            return createFastPlayer(context, mediaHttpClient).also { activePlayer = it }
        }
    }

    fun createFastPlayer(context: Context, @Suppress("UNUSED_PARAMETER") okHttpClient: OkHttpClient): ExoPlayer {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 4000,
                /* maxBufferMs = */ 15000,
                /* bufferForPlaybackMs = */ 80,
                /* bufferForPlaybackAfterRebufferMs = */ 400,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(getMediaSourceFactory(context))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }
}
