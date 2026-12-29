package com.angus.dylite.core.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Zero-barrier streaming DataSource for ultra-fast Douyin video startup and stall-free playback:
 * 1. Continuous streaming directly from `Response.byteStream()` (no 512KB whole-chunk barriers).
 * 2. 700ms hedged mirror race on `open()`: if the primary CDN node hasn't returned headers in 700ms,
 *    races the 2nd healthy mirror in parallel and takes whichever responds first.
 * 3. Live mid-stream stall & trickle-throttling recovery: if a CDN node stalls or drops below
 *    150 KB/s over 3.5s, transparently reconnects at the exact `currentPosition` on the next healthy
 *    CDN mirror without surfacing a playback error to ExoPlayer.
 */
@OptIn(UnstableApi::class)
class FastVideoDataSource(
    private val mediaClient: OkHttpClient,
    private val defaultHeaders: Map<String, String>,
) : BaseDataSource(/* isNetwork = */ true) {

    class Factory(
        private val mediaClient: OkHttpClient,
        private val defaultHeaders: Map<String, String>,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = FastVideoDataSource(mediaClient, defaultHeaders)
    }

    private var currentDataSpec: DataSpec? = null
    private var rankedMirrors: List<String> = emptyList()
    private var currentMirrorIdx: Int = 0
    private var openedUri: Uri? = null
    private var responseHeaders: Map<String, List<String>> = emptyMap()

    private var activeCall: Call? = null
    private var activeResponse: Response? = null
    private var activeStream: InputStream? = null

    private var currentPosition: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    // Mid-stream throughput window measured ONLY by actual blocking stream.read() IO time
    // (excludes idle gaps when ExoPlayer pauses reading while its buffer is full).
    private var windowIoMs: Long = 0L
    private var windowBytes: Long = 0L
    private var failoverCount: Int = 0

    override fun open(dataSpec: DataSpec): Long {
        if (opened || activeResponse != null) {
            close()
        }
        currentDataSpec = dataSpec
        openedUri = dataSpec.uri
        responseHeaders = emptyMap()
        failoverCount = 0

        if (dataSpec.position < 0L) {
            throw HttpDataSource.HttpDataSourceException(
                "Negative position",
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        if (dataSpec.length == 0L) {
            transferInitializing(dataSpec)
            opened = true
            bytesRemaining = 0L
            transferStarted(dataSpec)
            return 0L
        }

        transferInitializing(dataSpec)
        val primaryUrl = dataSpec.uri.toString()
        rankedMirrors = CdnHealthTracker.rankMirrors(VideoMirrorRegistry.getMirrors(primaryUrl))
        currentPosition = dataSpec.position

        val openResult = openWithMirrorRace(dataSpec, rankedMirrors, currentPosition, dataSpec.length)
        bindOpenResult(openResult)
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        while (true) {
            val stream = activeStream ?: return C.RESULT_END_OF_INPUT
            val readLen = if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
                minOf(length.toLong(), bytesRemaining).toInt()
            } else {
                length
            }
            if (readLen <= 0) return C.RESULT_END_OF_INPUT

            try {
                val readStartMs = System.currentTimeMillis()
                val n = stream.read(buffer, offset, readLen)
                val readElapsedMs = (System.currentTimeMillis() - readStartMs).coerceAtLeast(0L)
                if (n == -1) {
                    if (bytesRemaining != C.LENGTH_UNSET.toLong() && bytesRemaining > 0L) {
                        // Premature EOF from CDN: transparently resume on next mirror
                        if (tryMidStreamFailover("Premature EOF", keepExistingOnFailure = false)) continue
                        throw HttpDataSource.HttpDataSourceException(
                            IOException("Premature EOF with $bytesRemaining bytes remaining"),
                            currentDataSpec!!,
                            HttpDataSource.HttpDataSourceException.TYPE_READ,
                        )
                    }
                    return C.RESULT_END_OF_INPUT
                }
                if (n > 0) {
                    currentPosition += n
                    if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
                        bytesRemaining = (bytesRemaining - n).coerceAtLeast(0L)
                    }
                    bytesTransferred(n)

                    windowBytes += n
                    windowIoMs += readElapsedMs
                    if (windowIoMs >= THROUGHPUT_WINDOW_MS) {
                        val now = System.currentTimeMillis()
                        val curUrl = rankedMirrors.getOrNull(currentMirrorIdx).orEmpty()
                        val kbps = (windowBytes.toDouble() / 1024.0) / (windowIoMs.toDouble() / 1000.0)
                        if (curUrl.isNotBlank()) {
                            CdnHealthTracker.recordSuccess(curUrl, windowBytes, windowIoMs, now)
                        }
                        windowIoMs = 0L
                        windowBytes = 0L
                        // Only switch if actual network IO speed dropped below 150 KB/s; keep existing stream if switch fails!
                        if (kbps < TRICKLE_FAILOVER_KBPS && rankedMirrors.size > 1 && failoverCount < MAX_MIDSTREAM_FAILOVERS) {
                            Log.w(TAG, "Slow CDN (${kbps.toInt()} KB/s) on ${curUrl.take(55)}, rotating mirror at pos=$currentPosition")
                            CdnHealthTracker.recordSlowOrFailure(curUrl, now)
                            tryMidStreamFailover("Slow CDN ${kbps.toInt()} KB/s", keepExistingOnFailure = true)
                        }
                    }
                }
                return n
            } catch (io: IOException) {
                val curUrl = rankedMirrors.getOrNull(currentMirrorIdx).orEmpty()
                if (curUrl.isNotBlank()) CdnHealthTracker.recordSlowOrFailure(curUrl)
                if (tryMidStreamFailover(io.message ?: "IO error", keepExistingOnFailure = false)) {
                    continue
                }
                throw HttpDataSource.HttpDataSourceException(
                    io,
                    currentDataSpec!!,
                    HttpDataSource.HttpDataSourceException.TYPE_READ,
                )
            }
        }
    }

    override fun getUri(): Uri? = openedUri ?: currentDataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = responseHeaders

    override fun close() {
        closeActiveStream()
        if (opened) {
            opened = false
            transferEnded()
        }
        currentDataSpec = null
    }

    private fun tryMidStreamFailover(reason: String, keepExistingOnFailure: Boolean): Boolean {
        val spec = currentDataSpec ?: return false
        if (rankedMirrors.size <= 1 || failoverCount >= MAX_MIDSTREAM_FAILOVERS) return false
        val remaining = bytesRemaining
        if (remaining == 0L) return false

        failoverCount++
        if (!keepExistingOnFailure) {
            closeActiveStream()
        }
        val nextMirrors = buildList {
            for (i in 1 until rankedMirrors.size) {
                add(rankedMirrors[(currentMirrorIdx + i) % rankedMirrors.size])
            }
        }
        return runCatching {
            val res = openSequential(spec, nextMirrors, currentPosition, remaining)
            val newIdx = rankedMirrors.indexOf(res.url).takeIf { it >= 0 } ?: ((currentMirrorIdx + 1) % rankedMirrors.size)
            if (keepExistingOnFailure) {
                closeActiveStream()
            }
            bindOpenResult(res.copy(mirrorIndex = newIdx))
            Log.i(TAG, "Mid-stream failover succeeded ($reason) -> ${res.url.take(55)} at pos=$currentPosition")
            true
        }.getOrElse { err ->
            Log.w(TAG, "Mid-stream failover failed ($reason, keepExisting=$keepExistingOnFailure): ${err.message}")
            false
        }
    }

    private data class OpenResult(
        val url: String,
        val mirrorIndex: Int,
        val call: Call,
        val response: Response,
        val stream: InputStream,
        val contentLength: Long,
        val headers: Map<String, List<String>>,
    )

    private fun bindOpenResult(res: OpenResult) {
        activeCall = res.call
        activeResponse = res.response
        activeStream = res.stream
        currentMirrorIdx = res.mirrorIndex
        openedUri = Uri.parse(res.url)
        responseHeaders = res.headers
        bytesRemaining = res.contentLength
        windowIoMs = 0L
        windowBytes = 0L
    }

    private fun closeActiveStream() {
        runCatching { activeCall?.cancel() }
        runCatching { activeStream?.close() }
        runCatching { activeResponse?.close() }
        activeCall = null
        activeStream = null
        activeResponse = null
    }

    /**
     * Opens the primary mirror immediately. If headers do not arrive within 700ms and a 2nd
     * mirror exists, launches a hedged race against mirror #2 and accepts whichever succeeds first.
     */
    private fun openWithMirrorRace(
        dataSpec: DataSpec,
        mirrors: List<String>,
        position: Long,
        length: Long,
    ): OpenResult {
        if (mirrors.size < 2) {
            return openSequential(dataSpec, mirrors, position, length)
        }

        val winner = AtomicReference<OpenResult?>(null)
        val firstError = AtomicReference<IOException?>(null)
        val winnerReady = CountDownLatch(1)
        val firstDone = CountDownLatch(1)
        val raceAborted = AtomicBoolean(false)

        val call0 = mediaClient.newCall(buildRequest(dataSpec, mirrors[0], position, length))
        var call1: Call? = null

        raceExecutor.execute {
            val t0 = System.currentTimeMillis()
            val res = executeSingleOpen(call0, mirrors[0], 0, position, length)
            if (res != null) {
                if (winner.compareAndSet(null, res)) {
                    winnerReady.countDown()
                    raceAborted.set(true)
                    runCatching { call1?.cancel() }
                } else {
                    runCatching { res.response.close() }
                }
            } else {
                CdnHealthTracker.recordSlowOrFailure(mirrors[0])
                firstError.compareAndSet(null, IOException("Primary mirror failed after ${System.currentTimeMillis() - t0}ms"))
            }
            firstDone.countDown()
        }

        // Wait up to 700ms for primary mirror headers before launching hedged mirror #2
        val gotPrimaryFast = winnerReady.await(HEDGE_DELAY_MS, TimeUnit.MILLISECONDS)
        if (!gotPrimaryFast && winner.get() == null) {
            val secondCall = mediaClient.newCall(buildRequest(dataSpec, mirrors[1], position, length))
            call1 = secondCall
            val secondDone = CountDownLatch(1)
            raceExecutor.execute {
                val res = executeSingleOpen(secondCall, mirrors[1], 1, position, length)
                if (res != null) {
                    if (winner.compareAndSet(null, res)) {
                        winnerReady.countDown()
                        CdnHealthTracker.recordSlowOrFailure(mirrors[0])
                        runCatching { call0.cancel() }
                    } else {
                        runCatching { res.response.close() }
                    }
                } else {
                    CdnHealthTracker.recordSlowOrFailure(mirrors[1])
                }
                secondDone.countDown()
            }

            // Wait for either mirror to win or both to finish
            val deadline = System.currentTimeMillis() + RACE_MAX_WAIT_MS
            while (winner.get() == null && System.currentTimeMillis() < deadline) {
                if (winnerReady.await(120L, TimeUnit.MILLISECONDS)) break
                if (firstDone.count == 0L && secondDone.count == 0L) break
            }
        }

        winner.get()?.let { return it }

        // Both primary & hedged failed: cancel both and try remaining mirrors sequentially if any
        runCatching { call0.cancel() }
        runCatching { call1?.cancel() }
        val rest = mirrors.drop(2)
        if (rest.isNotEmpty()) {
            return openSequential(dataSpec, rest, position, length)
        }
        throw HttpDataSource.HttpDataSourceException(
            firstError.get() ?: IOException("All CDN mirrors failed"),
            dataSpec,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN,
        )
    }

    private fun openSequential(
        dataSpec: DataSpec,
        mirrors: List<String>,
        position: Long,
        length: Long,
    ): OpenResult {
        var lastErr: IOException? = null
        for ((idx, url) in mirrors.withIndex()) {
            val call = mediaClient.newCall(buildRequest(dataSpec, url, position, length))
            try {
                val res = executeSingleOpen(call, url, idx, position, length)
                if (res != null) return res
                CdnHealthTracker.recordSlowOrFailure(url)
                lastErr = IOException("Unexpected response from ${url.take(55)}")
            } catch (io: IOException) {
                CdnHealthTracker.recordSlowOrFailure(url)
                lastErr = io
            }
        }
        throw HttpDataSource.HttpDataSourceException(
            lastErr ?: IOException("Failed to open video stream"),
            dataSpec,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN,
        )
    }

    private fun executeSingleOpen(
        call: Call,
        url: String,
        mirrorIdx: Int,
        position: Long,
        length: Long,
    ): OpenResult? {
        var resp: Response? = null
        try {
            resp = call.execute()
            val code = resp.code
            if (code == 416 && position > 0L) {
                resp.close()
                return null
            }
            if (code !in 200..299) {
                resp.close()
                return null
            }
            val body = resp.body
            val stream = body?.byteStream()
            if (body == null || stream == null) {
                resp.close()
                return null
            }

            // If server ignored Range and returned 200 for a non-zero offset, skip manually or reject
            if (code == 200 && position > 0L) {
                var toSkip = position
                while (toSkip > 0L) {
                    val skipped = stream.skip(toSkip)
                    if (skipped <= 0L) break
                    toSkip -= skipped
                }
                if (toSkip > 0L) {
                    resp.close()
                    return null
                }
            }

            val rawLen = body.contentLength()
            val resolvedLen = when {
                length != C.LENGTH_UNSET.toLong() -> length
                rawLen >= 0L -> if (code == 200 && position > 0L) (rawLen - position).coerceAtLeast(0L) else rawLen
                else -> C.LENGTH_UNSET.toLong()
            }
            return OpenResult(
                url = url,
                mirrorIndex = mirrorIdx,
                call = call,
                response = resp,
                stream = stream,
                contentLength = resolvedLen,
                headers = resp.headers.toMultimap(),
            )
        } catch (_: IOException) {
            runCatching { resp?.close() }
            return null
        }
    }

    private fun buildRequest(dataSpec: DataSpec, url: String, position: Long, length: Long): Request {
        val builder = Request.Builder().url(url)
        val merged = LinkedHashMap<String, String>(defaultHeaders.size + dataSpec.httpRequestHeaders.size)
        merged.putAll(defaultHeaders)
        merged.putAll(dataSpec.httpRequestHeaders)
        for ((k, v) in merged) {
            builder.header(k, v)
        }
        if (position > 0L || length != C.LENGTH_UNSET.toLong()) {
            val range = if (length != C.LENGTH_UNSET.toLong()) {
                "bytes=$position-${position + length - 1L}"
            } else {
                "bytes=$position-"
            }
            builder.header("Range", range)
        }
        if (!dataSpec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)) {
            builder.header("Accept-Encoding", "identity")
        }
        return builder.get().build()
    }

    companion object {
        private const val TAG = "FastVideoDataSource"
        private const val HEDGE_DELAY_MS = 350L
        private const val RACE_MAX_WAIT_MS = 5500L
        private const val THROUGHPUT_WINDOW_MS = 3500L
        private const val TRICKLE_FAILOVER_KBPS = 150.0
        private const val MAX_MIDSTREAM_FAILOVERS = 3
        private val raceExecutor = Executors.newCachedThreadPool { r ->
            Thread(r, "dyplus-cdn-race").apply { isDaemon = true }
        }
    }
}
