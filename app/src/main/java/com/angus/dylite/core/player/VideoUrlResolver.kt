package com.angus.dylite.core.player

import android.media.MediaCodecList
import com.angus.dylite.core.auth.CodecPreference
import com.angus.dylite.core.auth.QualityPreference
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.model.BitRate

data class ResolvedStream(
    val primaryUrl: String,
    /** Same-file CDN mirror URLs (identical byte stream) safe for chunk-level failover. */
    val mirrorUrls: List<String> = emptyList(),
    /** All fallback URLs (mirrors + other bitrates) used when retrying the whole MediaItem. */
    val fallbackUrls: List<String>,
    val qualityLabel: String,
    val codecLabel: String,
    val bitRate: Int,
    val width: Int = 0,
    val height: Int = 0,
)

object VideoUrlResolver {
    private val hardwareHevcSupported: Boolean by lazy {
        runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            list.codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) }
            }
        }.getOrDefault(true)
    }

    fun resolve(
        aweme: Aweme,
        quality: QualityPreference = QualityPreference.MAX,
        codec: CodecPreference = CodecPreference.AUTO,
        hevcCapable: Boolean = hardwareHevcSupported,
    ): ResolvedStream? {
        val allowHevc = when (codec) {
            CodecPreference.H264 -> false
            CodecPreference.H265 -> true
            CodecPreference.AUTO -> hevcCapable
        }

        val candidates = aweme.video.bitRate
            .filter { it.playAddr.urlList.isNotEmpty() }
            .filter { allowHevc || it.isH265 == 0 }

        val effectiveList = candidates.ifEmpty {
            aweme.video.bitRate.filter { it.playAddr.urlList.isNotEmpty() }
        }

        if (effectiveList.isNotEmpty()) {
            val withinCap = effectiveList.filter { shortSide(it) <= quality.maxShortSide }
            val pool = withinCap.ifEmpty { effectiveList }

            val best = pool.maxWithOrNull(
                compareBy<BitRate>(
                    { shortSide(it) },
                    { if (codec == CodecPreference.H265 && it.isH265 == 1) 1 else if (codec == CodecPreference.AUTO && allowHevc && it.isH265 == 1) 1 else 0 },
                    { it.bitRate },
                )
            )
            if (best != null) {
                val urls = sanitizeUrls(best.playAddr.urlList)
                if (urls.isNotEmpty()) {
                    val s = shortSide(best)
                    val qLabel = when {
                        s >= 2160 -> "4K"
                        s >= 1440 -> "2K"
                        s >= 1080 -> "1080P"
                        s >= 720 -> "720P"
                        s > 0 -> "${s}P"
                        else -> best.gearName.ifBlank { "高清" }
                    }
                    val cLabel = if (best.isH265 == 1) "H.265" else "H.264"
                    val fallbackPool = effectiveList
                        .filter { it !== best }
                        .flatMap { sanitizeUrls(it.playAddr.urlList) }
                    return ResolvedStream(
                        primaryUrl = urls.first(),
                        mirrorUrls = urls.drop(1),
                        fallbackUrls = (urls.drop(1) + fallbackPool).distinct(),
                        qualityLabel = qLabel,
                        codecLabel = cLabel,
                        bitRate = best.bitRate,
                        width = best.playAddr.width,
                        height = best.playAddr.height,
                    )
                }
            }
        }

        val h265Urls = if (allowHevc) sanitizeUrls(aweme.video.playAddr265.urlList) else emptyList()
        val h264Urls = sanitizeUrls(aweme.video.playAddr.urlList)
        val merged = (h265Urls + h264Urls).distinct()
        if (merged.isEmpty()) return null

        val primaryMirrors = if (h265Urls.isNotEmpty()) h265Urls.drop(1) else h264Urls.drop(1)
        val fallbackShort = if (aweme.video.width > 0 && aweme.video.height > 0) {
            minOf(aweme.video.width, aweme.video.height)
        } else 0
        val fallbackLabel = when {
            fallbackShort >= 2160 -> "4K"
            fallbackShort >= 1440 -> "2K"
            fallbackShort >= 1080 -> "1080P"
            fallbackShort >= 720 -> "720P"
            fallbackShort > 0 -> "${fallbackShort}P"
            else -> aweme.video.ratio.ifBlank { "高清" }
        }
        return ResolvedStream(
            primaryUrl = merged.first(),
            mirrorUrls = primaryMirrors,
            fallbackUrls = merged.drop(1),
            qualityLabel = fallbackLabel,
            codecLabel = if (h265Urls.isNotEmpty()) "H.265" else "H.264",
            bitRate = 0,
            width = aweme.video.width,
            height = aweme.video.height,
        )
    }

    fun resolveAllStreams(aweme: Aweme): List<ResolvedStream> {
        val valid = aweme.video.bitRate.filter { it.playAddr.urlList.isNotEmpty() }
        if (valid.isEmpty()) {
            return listOfNotNull(resolve(aweme))
        }
        val sorted = valid.sortedWith(
            compareByDescending<BitRate> { shortSide(it) }
                .thenByDescending { it.isH265 }
                .thenByDescending { it.bitRate }
        )
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<ResolvedStream>()
        for (br in sorted) {
            val urls = sanitizeUrls(br.playAddr.urlList)
            if (urls.isEmpty()) continue
            val s = shortSide(br)
            val qLabel = when {
                s >= 2160 -> "4K"
                s >= 1440 -> "2K"
                s >= 1080 -> "1080P"
                s >= 720 -> "720P"
                s > 0 -> "${s}P"
                else -> br.gearName.ifBlank { "高清" }
            }
            val cLabel = if (br.isH265 == 1) "H.265" else "H.264"
            val dedupKey = "$qLabel|$cLabel"
            if (!seen.add(dedupKey)) continue
            val fallbacks = urls.drop(1) + sorted
                .filter { it !== br }
                .flatMap { sanitizeUrls(it.playAddr.urlList) }
            result.add(
                ResolvedStream(
                    primaryUrl = urls.first(),
                    mirrorUrls = urls.drop(1),
                    fallbackUrls = fallbacks.distinct(),
                    qualityLabel = qLabel,
                    codecLabel = cLabel,
                    bitRate = br.bitRate,
                    width = br.playAddr.width,
                    height = br.playAddr.height,
                )
            )
        }
        return result.ifEmpty { listOfNotNull(resolve(aweme)) }
    }

    private fun shortSide(bitRate: BitRate): Int {
        val w = bitRate.playAddr.width
        val h = bitRate.playAddr.height
        if (w > 0 && h > 0) return minOf(w, h)
        // Fallback: infer resolution from gear_name (e.g. "normal_1080_0", "adapt_lowest_720_1")
        val gear = bitRate.gearName
        return when {
            gear.contains("2160") || gear.contains("4k", ignoreCase = true) -> 2160
            gear.contains("1440") || gear.contains("2k", ignoreCase = true) -> 1440
            gear.contains("1080") -> 1080
            gear.contains("720") -> 720
            gear.contains("540") -> 540
            gear.contains("480") -> 480
            gear.contains("360") -> 360
            bitRate.qualityType in 1..15 -> 1080
            bitRate.qualityType in 16..25 -> 720
            bitRate.qualityType in 26..35 -> 540
            else -> 0
        }
    }

    private fun sanitizeUrls(urls: List<String>): List<String> {
        return urls
            .map { it.trim() }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
            .map { it.replace("http://", "https://") }
            .distinct()
            // Prefer direct CDN nodes (douyinvod/zjcdn/bytecdn) over 302 redirect endpoints (/aweme/v1/play/)
            .sortedBy { url ->
                when {
                    url.contains("douyinvod.com", ignoreCase = true) -> 0
                    url.contains("zjcdn.com", ignoreCase = true) || url.contains("bytecdn", ignoreCase = true) -> 1
                    url.contains("/aweme/v1/play/", ignoreCase = true) -> 3
                    else -> 2
                }
            }
    }
}
