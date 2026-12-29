package com.angus.dylite.core.player

import com.angus.dylite.core.auth.CodecPreference
import com.angus.dylite.core.auth.QualityPreference
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.model.BitRate
import com.angus.dylite.core.model.PlayAddr
import com.angus.dylite.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class VideoUrlResolverTest {
    private val sampleAweme = Aweme(
        awemeId = "10001",
        video = Video(
            bitRate = listOf(
                BitRate(
                    gearName = "normal_720_0",
                    bitRate = 900_000,
                    isH265 = 0,
                    playAddr = PlayAddr(
                        urlList = listOf("http://cdn1.example.com/720_h264.mp4"),
                        width = 720,
                        height = 1280,
                    ),
                ),
                BitRate(
                    gearName = "normal_1080_0",
                    bitRate = 2_200_000,
                    isH265 = 0,
                    playAddr = PlayAddr(
                        urlList = listOf("http://cdn1.example.com/1080_h264.mp4"),
                        width = 1080,
                        height = 1920,
                    ),
                ),
                BitRate(
                    gearName = "adapt_1080_hevc",
                    bitRate = 1_800_000,
                    isH265 = 1,
                    playAddr = PlayAddr(
                        urlList = listOf("https://cdn1.example.com/1080_h265.mp4", "https://cdn2.example.com/1080_h265.mp4"),
                        width = 1080,
                        height = 1920,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun prefersHighestResolutionAndHevcWhenCapable() {
        val resolved = VideoUrlResolver.resolve(
            aweme = sampleAweme,
            quality = QualityPreference.MAX,
            codec = CodecPreference.AUTO,
            hevcCapable = true,
        )
        assertNotNull(resolved)
        assertEquals("https://cdn1.example.com/1080_h265.mp4", resolved!!.primaryUrl)
        assertEquals("1080P", resolved.qualityLabel)
        assertEquals("H.265", resolved.codecLabel)
        assertEquals(3, resolved.fallbackUrls.size)
    }

    @Test
    fun respectsH264OnlyPreference() {
        val resolved = VideoUrlResolver.resolve(
            aweme = sampleAweme,
            quality = QualityPreference.MAX,
            codec = CodecPreference.H264,
            hevcCapable = true,
        )
        assertNotNull(resolved)
        assertEquals("https://cdn1.example.com/1080_h264.mp4", resolved!!.primaryUrl)
        assertEquals("H.264", resolved.codecLabel)
    }

    @Test
    fun respects720pQualityCap() {
        val resolved = VideoUrlResolver.resolve(
            aweme = sampleAweme,
            quality = QualityPreference.P720,
            codec = CodecPreference.AUTO,
            hevcCapable = true,
        )
        assertNotNull(resolved)
        assertEquals("https://cdn1.example.com/720_h264.mp4", resolved!!.primaryUrl)
        assertEquals("720P", resolved.qualityLabel)
    }
}
