package com.angus.dylite.core.signer

import org.junit.Assert.assertTrue
import org.junit.Test

class PureABogusSignerTest {
    @Test
    fun generatesValidABogusToken() {
        val token = PureABogusSigner.sign(
            query = "device_platform=webapp&aid=6383&count=18&max_cursor=0",
            body = "",
            userAgent = ABogusSigner.DESKTOP_UA,
            path = "/aweme/v1/web/aweme/favorite/",
        )
        assertTrue("Expected non-empty a_bogus token, got '$token'", token.length >= 120)
        assertTrue(
            "Unexpected chars in a_bogus: $token",
            token.all { it in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789/=-" }
        )
    }
}
