package com.angus.dylite.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieHelperTest {
    @Test
    fun mergeCookiesOverwritesAndDeduplicates() {
        val existing = "ttwid=old_t; s_v_web_id=verify_123"
        val incoming = "ttwid=new_t; sessionid=0123456789abcdef0123456789abcdef"
        val merged = CookieHelper.mergeCookies(existing, incoming, overwrite = true)
        val parsed = CookieHelper.parseCookieString(merged)
        assertEquals("new_t", parsed["ttwid"])
        assertEquals("verify_123", parsed["s_v_web_id"])
        assertEquals("0123456789abcdef0123456789abcdef", parsed["sessionid"])
        assertTrue(CookieHelper.hasLoginSession(merged))
    }

    @Test
    fun guestCookieIsNotLoggedIn() {
        val guest = "ttwid=123; s_v_web_id=verify_abc; msToken=xyz"
        assertFalse(CookieHelper.hasLoginSession(guest))
    }

    @Test
    fun extractSetCookiePairHandlesAttributes() {
        val pair = CookieHelper.extractSetCookiePair("ttwid=1%7Cabc; Path=/; Domain=.douyin.com; HttpOnly")
        assertEquals("ttwid" to "1%7Cabc", pair)
    }

    @Test
    fun backupPayloadRoundTripPreservesCookieAndTickets() {
        val cookie = "sessionid=0123456789abcdef0123456789abcdef; ttwid=abc"
        val ticketJson = """{"security-sdk/s_sdk_sign_data_key/web_protect":"{\"data\":\"{\\\"ticket\\\":\\\"t1\\\"}\"}"}"""
        val encoded = CookieHelper.encodeBackupPayload(cookie, webId = "7312345678901234567", ticketGuardJson = ticketJson)
        val parsed = CookieHelper.parseBackupPayload(encoded)
        assertEquals(cookie, parsed.cookie)
        assertEquals(ticketJson, parsed.ticketGuardJson)
    }

    @Test
    fun backupPayloadParsesLegacyCookieOnlyFormat() {
        val legacy = "# DyLite Cookie Backup\n# web_id=7312345678901234567\nsessionid=0123456789abcdef0123456789abcdef; ttwid=xyz"
        val parsed = CookieHelper.parseBackupPayload(legacy)
        assertEquals("sessionid=0123456789abcdef0123456789abcdef; ttwid=xyz", parsed.cookie)
        assertEquals("", parsed.ticketGuardJson)
    }
}
