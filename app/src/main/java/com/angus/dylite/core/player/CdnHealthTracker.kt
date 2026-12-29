package com.angus.dylite.core.player

import android.net.Uri
import okhttp3.Dns
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * IPv4-preferred DNS resolver that sorts A (IPv4) records ahead of AAAA (IPv6) records,
 * eliminating multi-second IPv6 blackhole stalls on China Wi-Fi / cellular networks while
 * still preserving IPv6 fallback on IPv6-only networks.
 */
object Ipv4FirstDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val all = Dns.SYSTEM.lookup(hostname)
        if (all.size <= 1) return all
        val v4 = ArrayList<InetAddress>(all.size)
        val v6 = ArrayList<InetAddress>(all.size)
        for (addr in all) {
            if (addr is Inet4Address) v4.add(addr) else v6.add(addr)
        }
        return if (v4.isEmpty()) all else v4 + v6
    }
}

/**
 * Keeps a bounded LRU map of primary video URL -> all candidate same-file CDN mirrors
 * so FastVideoDataSource can race and fail over transparently.
 */
object VideoMirrorRegistry {
    private val mirrors = Collections.synchronizedMap(
        object : LinkedHashMap<String, List<String>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean = size > 128
        }
    )

    fun register(primaryUrl: String, fallbackUrls: List<String>) {
        if (primaryUrl.isBlank()) return
        val all = (listOf(primaryUrl) + fallbackUrls).filter { it.isNotBlank() }.distinct()
        mirrors[primaryUrl] = all
    }

    fun getMirrors(url: String): List<String> {
        val list = mirrors[url]
        return if (list.isNullOrEmpty()) listOf(url) else list
    }
}

/**
 * Lightweight in-memory CDN host health & throughput tracker (bounded to 64 hosts, 0 disk I/O).
 * Automatically promotes fast CDN hosts and demotes throttled/failing hosts for 3 minutes.
 */
object CdnHealthTracker {
    private const val MAX_HOSTS = 64
    private const val DEMOTE_COOLDOWN_MS = 3L * 60_000L
    private const val SLOW_THROUGHPUT_KBPS = 250.0

    internal data class HostStats(
        val ewmaKbps: Double = 2000.0,
        val demotedUntilMs: Long = 0L,
        val lastUpdatedMs: Long = 0L,
    )

    private val stats = ConcurrentHashMap<String, HostStats>()

    fun recordSuccess(url: String, bytesRead: Long, elapsedMs: Long, nowMs: Long = System.currentTimeMillis()) {
        val host = extractHost(url) ?: return
        if (bytesRead < 16_384L || elapsedMs <= 0L) return
        val sampleKbps = (bytesRead.toDouble() / 1024.0) / (elapsedMs.toDouble() / 1000.0)
        trimIfNeeded()
        stats.compute(host) { _, prev ->
            val blended = if (prev == null) sampleKbps else prev.ewmaKbps * 0.6 + sampleKbps * 0.4
            val demotedUntil = if (sampleKbps < SLOW_THROUGHPUT_KBPS) nowMs + DEMOTE_COOLDOWN_MS else 0L
            HostStats(ewmaKbps = blended, demotedUntilMs = demotedUntil, lastUpdatedMs = nowMs)
        }
    }

    fun recordSlowOrFailure(url: String, nowMs: Long = System.currentTimeMillis()) {
        val host = extractHost(url) ?: return
        trimIfNeeded()
        stats.compute(host) { _, prev ->
            val lowered = ((prev?.ewmaKbps ?: 1200.0) * 0.35).coerceAtLeast(50.0)
            HostStats(
                ewmaKbps = lowered,
                demotedUntilMs = nowMs + DEMOTE_COOLDOWN_MS,
                lastUpdatedMs = nowMs,
            )
        }
    }

    fun rankMirrors(urls: List<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (urls.size <= 1) return urls
        return urls.sortedWith(
            compareBy<String>(
                { url ->
                    val st = extractHost(url)?.let { stats[it] }
                    if (st != null && st.demotedUntilMs > nowMs) 1 else 0
                },
                { url ->
                    val st = extractHost(url)?.let { stats[it] }
                    -(st?.ewmaKbps ?: 2000.0)
                },
            )
        )
    }

    fun clear() {
        stats.clear()
    }

    private fun extractHost(url: String): String? {
        return runCatching {
            Uri.parse(url).host?.lowercase()?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: runCatching {
            java.net.URI(url).host?.lowercase()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun trimIfNeeded() {
        if (stats.size > MAX_HOSTS) {
            val oldest = stats.entries.minByOrNull { it.value.lastUpdatedMs }?.key
            if (oldest != null) stats.remove(oldest)
        }
    }
}
