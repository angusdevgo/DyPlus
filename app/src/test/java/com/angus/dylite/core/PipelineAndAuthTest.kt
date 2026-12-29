package com.angus.dylite.core

import com.angus.dylite.core.auth.CookieHelper
import com.angus.dylite.core.player.CdnHealthTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PipelineAndAuthTest {
    @Before
    fun setUp() {
        CdnHealthTracker.clear()
    }

    @Test
    fun cdnHealthTrackerDemotesSlowHostAndPromotesFastHost() {
        val slow = "https://v1-slow.douyinvod.com/video.mp4"
        val fast = "https://v2-fast.douyinvod.com/video.mp4"
        val now = 1_000_000L

        CdnHealthTracker.recordSlowOrFailure(slow, nowMs = now)
        CdnHealthTracker.recordSuccess(fast, bytesRead = 1_048_576L, elapsedMs = 200L, nowMs = now)

        val ranked = CdnHealthTracker.rankMirrors(listOf(slow, fast), nowMs = now + 1000L)
        assertEquals(listOf(fast, slow), ranked)

        // After 3-minute cooldown expires, slow host is eligible again (still behind faster host)
        val afterCooldown = CdnHealthTracker.rankMirrors(listOf(slow, fast), nowMs = now + 4L * 60_000L)
        assertEquals(fast, afterCooldown.first())
    }

    @Test
    fun cookieHelperRejectsDeletedOrShortSessionAndIgnoresExpiredSetCookie() {
        assertFalse(CookieHelper.hasLoginSession("sessionid=deleted; sid_tt=abc"))
        assertFalse(CookieHelper.hasLoginSession("sessionid=short; sid_guard=12345"))
        assertTrue(CookieHelper.hasLoginSession("sessionid=0123456789abcdef0123456789abcdef; ttwid=xyz"))

        assertNull(CookieHelper.extractSetCookiePair("sessionid=; Max-Age=0; Path=/"))
        assertNull(CookieHelper.extractSetCookiePair("sessionid=deleted; Expires=Thu, 01 Jan 1970 00:00:00 GMT"))
        val valid = CookieHelper.extractSetCookiePair("msToken=abcdef1234567890; Path=/; HttpOnly")
        assertEquals("msToken" to "abcdef1234567890", valid)
    }

    @Test
    fun filterSafeResponseCookiesNeverOverwritesActiveProtectedSessionKeys() {
        val existing = mapOf(
            "sessionid" to "0123456789abcdef0123456789abcdef",
            "sid_guard" to "active_guard_token_1234567890",
            "msToken" to "old_ms_token",
        )
        val incoming = mapOf(
            "sessionid" to "rogue_guest_or_rotated_session_id",
            "sid_guard" to "rogue_guard",
            "odin_tt" to "first_time_odin_allowed",
            "msToken" to "fresh_ms_token",
            "ttwid" to "fresh_ttwid",
        )

        val safe = CookieHelper.filterSafeResponseCookies(existing, incoming)
        assertFalse(safe.containsKey("sessionid"))
        assertFalse(safe.containsKey("sid_guard"))
        assertEquals("first_time_odin_allowed", safe["odin_tt"])
        assertEquals("fresh_ms_token", safe["msToken"])
        assertEquals("fresh_ttwid", safe["ttwid"])
    }
}
