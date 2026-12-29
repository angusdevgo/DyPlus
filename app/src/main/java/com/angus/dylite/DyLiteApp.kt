package com.angus.dylite

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import com.angus.dylite.core.auth.AuthRepository
import com.angus.dylite.core.model.FeedResponse
import com.angus.dylite.core.network.DouyinWebApi
import com.angus.dylite.core.signer.ABogusSigner
import com.angus.dylite.core.signer.TicketGuardSigner
import com.angus.dylite.core.updater.AppUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath
import java.io.File

class DyLiteApp : Application(), SingletonImageLoader.Factory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var authRepository: AuthRepository
        private set
    lateinit var signer: ABogusSigner
        private set
    lateinit var ticketGuardSigner: TicketGuardSigner
        private set
    lateinit var api: DouyinWebApi
        private set
    lateinit var appUpdater: AppUpdater
        private set

    @Volatile
    private var startupRecommendPrefetch: Deferred<Result<FeedResponse>>? = null

    override fun onCreate() {
        super.onCreate()
        authRepository = AuthRepository(this)
        signer = ABogusSigner(this)
        ticketGuardSigner = TicketGuardSigner(this, authRepository)
        api = DouyinWebApi(authRepository, signer, ticketGuardSigner)
        appUpdater = AppUpdater(this, authRepository)
        // Start fetching the initial recommend feed in parallel with Activity + Compose startup
        startupRecommendPrefetch = appScope.async {
            api.getRecommendFeed(refreshIndex = 1, count = 12)
        }
        // Keep Chromium WebView HTTP/Code disk cache & external temp cache strictly bounded
        // (never touches app_webview cookies/localStorage)
        scheduleCachePrune()
    }

    fun scheduleCachePrune() {
        appScope.launch {
            pruneDirIfOversized(File(cacheDir, "WebView"), maxBytes = 16L * 1024L * 1024L)
            pruneDirIfOversized(codeCacheDir, maxBytes = 16L * 1024L * 1024L)
            externalCacheDir?.let { pruneDirIfOversized(it, maxBytes = 8L * 1024L * 1024L) }
        }
    }

    private fun pruneDirIfOversized(dir: File, maxBytes: Long) {
        runCatching {
            if (!dir.exists()) return
            var total = 0L
            dir.walkTopDown().forEach { f -> if (f.isFile) total += f.length() }
            if (total > maxBytes) {
                dir.listFiles()?.forEach { child -> runCatching { child.deleteRecursively() } }
            }
        }
    }

    fun consumeStartupRecommendPrefetch(): Deferred<Result<FeedResponse>>? {
        val job = startupRecommendPrefetch
        startupRecommendPrefetch = null
        return job
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val imageCacheDir = File(cacheDir, "image_cache")
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(imageCacheDir.toOkioPath())
                    .maxSizeBytes(12L * 1024L * 1024L) // Strict 12 MB image disk cache cap
                    .build()
            }
            .build()
    }

    override fun onTerminate() {
        super.onTerminate()
        ticketGuardSigner.release()
        signer.close()
    }
}
