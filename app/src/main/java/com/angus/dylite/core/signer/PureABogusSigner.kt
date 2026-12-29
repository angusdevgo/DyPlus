package com.angus.dylite.core.signer

import java.security.SecureRandom
import java.util.Locale

/**
 * Pure Kotlin a_bogus v14 signer (SM3 + modified RC4 + Chrome/155 2560x1440 window fingerprint).
 * Runs in <2ms with zero native/QuickJS overhead and satisfies strict Douyin endpoints such as
 * /aweme/v1/web/aweme/favorite/ and /aweme/v1/web/aweme/listcollection/.
 */
object PureABogusSigner {
    private data class SiteMeta(val aid: Int, val pageId: Int)
    private data class VersionMeta(val major: Int, val b: Int, val c: Int, val d: Int)

    private val WINDOW_ENV = listOf(2560, 1215, 2560, 1392, 2560, 1392, 2560, 1440)
    private val SITE_DEFAULT = SiteMeta(6383, 11881)
    private val SITE_REPLY = SiteMeta(6383, 6241)
    private val VER_DEFAULT = VersionMeta(14, 0, 0, 0)
    private val VER_REPLY = VersionMeta(8, 3, 3, 3)

    private val FIELD_ORDER = intArrayOf(
        34, 44, 56, 61, 73, 29, 70, 45, 35, 49, 38, 66, 51, 68, 28, 48, 64, 47, 30, 71,
        26, 55, 31, 69, 59, 40, 62, 63, 27, 72, 41, 74, 57, 52, 42, 39, 33, 67, 53, 43,
        65, 46, 36, 24, 60, 32, 79, 80, 84, 85
    )
    private val XOR_FIELDS = intArrayOf(
        24, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 38, 39, 40, 41, 42, 43, 44, 45,
        46, 47, 48, 49, 51, 52, 53, 55, 56, 57, 59, 60, 61, 62, 63, 64, 65, 66, 67, 68,
        69, 70, 71, 72, 73, 74, 79, 80, 84, 85
    )
    private val BROWSER_OFFSETS = mapOf(
        "Chrome" to 0,
        "Firefox" to 40,
        "Safari" to 81,
        "Edge" to 125,
        "Huawei" to 170,
    )
    private val RANDOM = SecureRandom()
    private val RANDOM_PREFIX = intArrayOf(1, 0, 1, 0, 1)
    private val SM3_IV = intArrayOf(
        1937774191, 1226093241, 388252375, -628488704,
        -1452330820, 372324522, -477237683, -1325724082
    )

    private const val UA_B64_TABLE = "ckdp1h4ZKsUB80/Mfvw36XIgR25+WQAlEi7NLboqYTOPuzmFjJnryx9HVGDaStCe"
    private const val OUT_B64_TABLE = "Dkdpgh2ZmsQB80/MfvV36XI1R45-WUAlEixNLwoqYTOPuzKFjJnry79HbGcaStCe"

    private val seqLock = Any()
    @Volatile
    private var seqCounter = 2

    fun sign(
        query: String,
        body: String = "",
        userAgent: String = ABogusSigner.DESKTOP_UA,
        path: String = "",
    ): String {
        val isReply = path.startsWith("/aweme/v1/web/comment/list/reply/")
        val site = if (isReply) SITE_REPLY else SITE_DEFAULT
        val ver = if (isReply) VER_REPLY else VER_DEFAULT
        val browserName = detectBrowser(userAgent)

        val seq = synchronized(seqLock) {
            seqCounter++
            seqCounter
        }

        val fields = HashMap<Int, Int>(96)
        fields[12] = 3
        val now = System.currentTimeMillis()
        fields[14] = (now and 0xFFFFFFFFL).toInt()

        val qHash = sm3(sm3("${query}dhzx".toByteArray(Charsets.UTF_8)))
        val bHash = sm3(sm3("${body}dhzx".toByteArray(Charsets.UTF_8)))
        val uaKey = intArrayOf(0, 1, ver.major % 256)
        val uaChars = userAgent.trim().map { it.code }.toIntArray()
        val uaHash = sm3(customBase64(UA_B64_TABLE, rc4(uaKey, uaChars)).toByteArray(Charsets.UTF_8))

        val prevTs = now - 1L
        fields[24] = 41
        fields[26] = (((((now - 1721836800000L) / 1000L) / 60L) / 60L) / 24L / 14L).toInt()
        fields[27] = when {
            seq > 10745 -> 3
            seq > 1283 -> 4
            seq > 139 -> 5
            else -> 6
        }
        fields[28] = 3
        toLittleEndian(6, now).forEachIndexed { idx, v -> fields[29 + idx] = v }
        toLittleEndian(2, 1L).forEachIndexed { idx, v -> fields[35 + idx] = v }
        fields[38] = ((if (browserName == "Firefox") 32 else 0) or 1) and 255
        fields[39] = 0
        fields[40] = ver.b
        fields[41] = ver.c
        fields[42] = ver.d
        fields[43] = 0
        toLittleEndian(4, ver.major.toLong()).forEachIndexed { idx, v -> fields[44 + idx] = v }

        fields[48] = qHash[9].toInt() and 255
        fields[49] = qHash[18].toInt() and 255
        fields[51] = pickByte(3, 11, 12, qHash)
        fields[52] = bHash[10].toInt() and 255
        fields[53] = bHash[19].toInt() and 255
        fields[55] = pickByte(4, 8, 9, bHash)
        fields[56] = uaHash[11].toInt() and 255
        fields[57] = uaHash[21].toInt() and 255
        fields[59] = pickByte(5, 12, 13, uaHash)

        toLittleEndian(6, prevTs).forEachIndexed { idx, v -> fields[60 + idx] = v }
        fields[66] = fields[12] ?: 3
        toLittleEndian(4, site.pageId.toLong()).forEachIndexed { idx, v -> fields[67 + idx] = v }
        toLittleEndian(4, site.aid.toLong()).forEachIndexed { idx, v -> fields[71 + idx] = v }

        val envStr = (WINDOW_ENV.map { it.toString() } + "Win32").joinToString("|")
        val envBytes = ArrayList<Int>(envStr.length)
        for (ch in envStr) {
            val code = ch.code
            if ((code and 0xFF00) != 0) {
                envBytes.add(code shr 8)
                envBytes.add(code and 255)
            } else {
                envBytes.add(code)
            }
        }
        fields[77] = envBytes.size
        fields[78] = envBytes.size
        toLittleEndian(2, envBytes.size.toLong()).forEachIndexed { idx, v -> fields[79 + idx] = v }

        val tailBytes = "${(now + 3L) and 255L},".toByteArray(Charsets.UTF_8)
        fields[82] = tailBytes.size
        fields[83] = tailBytes.size
        toLittleEndian(2, tailBytes.size.toLong()).forEachIndexed { idx, v -> fields[84 + idx] = v }

        val r1 = (nextDouble() * 65535.0).toInt()
        val header = ArrayList<Int>(8)
        header.addAll(mix4(RANDOM_PREFIX[0], RANDOM_PREFIX[1], r1 and 255, (r1 shr 8) and 255).toList())
        nextDouble()
        var r2 = (nextDouble() * 240.0).toInt()
        if (r2 > 109) r2 = (r2 % 2) + r2 + 1
        header.addAll(mix4(RANDOM_PREFIX[2], RANDOM_PREFIX[3], r2, ((nextDouble() * 255.0).toInt() and 77) or 178).toList())

        var checksum = 0
        for (v in header) checksum = checksum xor v
        for (k in XOR_FIELDS) checksum = checksum xor (fields[k] ?: 0)
        fields[87] = checksum and 255

        val payload = ArrayList<Int>(64 + envBytes.size + tailBytes.size)
        for (k in FIELD_ORDER) payload.add(fields[k] ?: 0)
        payload.addAll(envBytes)
        for (b in tailBytes) payload.add(b.toInt() and 255)
        payload.add(fields[87] ?: 0)

        val r3 = ((nextDouble() * 65535.0).toInt()) and 255
        val r4 = (nextDouble() * 40.0).toInt()
        val browserOff = BROWSER_OFFSETS[browserName] ?: 210
        val outPrefix = mix4(3, 82, r3, r4 + browserOff)

        val obfuscated = ArrayList<Int>(payload.size + payload.size / 3 + 4)
        var idx = 0
        while (idx < payload.size) {
            if (idx + 2 < payload.size) {
                val r = (nextDouble() * 1000.0).toInt()
                val a = payload[idx]
                val b = payload[idx + 1]
                val c = payload[idx + 2]
                obfuscated.add((r and 145) or (a and 110))
                obfuscated.add((r and 66) or (b and 189))
                obfuscated.add((c and 211) or (r and 44))
                obfuscated.add((c and 44) or (a and 145) or (b and 66))
            } else {
                obfuscated.add(payload[idx])
                if (idx + 1 < payload.size && payload[idx + 1] != 0) {
                    obfuscated.add(payload[idx + 1])
                }
            }
            idx += 3
        }

        val combined = IntArray(header.size + obfuscated.size)
        for (i in header.indices) combined[i] = header[i] and 0xFFFF
        for (i in obfuscated.indices) combined[header.size + i] = obfuscated[i] and 0xFFFF

        val encrypted = rc4(intArrayOf(211), combined)
        val finalBytes = IntArray(outPrefix.size + encrypted.size)
        for (i in outPrefix.indices) finalBytes[i] = outPrefix[i]
        for (i in encrypted.indices) finalBytes[outPrefix.size + i] = encrypted[i] and 255

        return customBase64(OUT_B64_TABLE, finalBytes)
    }

    private fun detectBrowser(ua: String): String {
        val lower = ua.lowercase(Locale.ROOT)
        return when {
            lower.contains("huawei") -> "Huawei"
            Regex("chrome/[\\w.]+").containsMatchIn(lower) -> "Chrome"
            Regex("(edg|edge)/[\\w.]+").containsMatchIn(lower) -> "Edge"
            lower.contains("firefox") -> "Firefox"
            Regex("(msie |trident.*rv:)").containsMatchIn(lower) -> "IE"
            Regex("(opera|opr)/[\\w.]+").containsMatchIn(lower) -> "Opera"
            Regex("safari/[\\w.]+").containsMatchIn(lower) -> "Safari"
            else -> "Other"
        }
    }

    private fun customBase64(table: String, data: IntArray): String {
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val rem = minOf(3, data.size - i)
            val n = (data[i] shl 16) or
                ((if (rem > 1) data[i + 1] else 0) shl 8) or
                (if (rem > 2) data[i + 2] else 0)
            sb.append(table[(n shr 18) and 63])
            sb.append(table[(n shr 12) and 63])
            sb.append(if (rem > 1) table[(n shr 6) and 63] else '=')
            sb.append(if (rem > 2) table[n and 63] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun mix4(a: Int, b: Int, c: Int, d: Int): IntArray = intArrayOf(
        (c and 170) or (a and 85),
        (a and 170) or (c and 85),
        (d and 170) or (b and 85),
        (b and 170) or (d and 85),
    )

    private fun pickByte(index: Int, skip: Int, fallback: Int, hash: ByteArray): Int {
        if (index >= hash.size) return fallback
        var v = hash[index].toInt() and 255
        var cur = index
        while (v == skip) {
            cur++
            if (cur >= hash.size) return fallback
            v = hash[cur].toInt() and 255
        }
        return v
    }

    private fun toLittleEndian(len: Int, value: Long): IntArray {
        val out = IntArray(len)
        for (i in 0 until len) out[i] = ((value shr (i * 8)) and 255L).toInt()
        return out
    }

    private fun nextDouble(): Double = RANDOM.nextInt(Int.MAX_VALUE) / 2.147483647E9

    private fun rc4(key: IntArray, data: IntArray): IntArray {
        val s = IntArray(256) { 255 - it }
        var j = 0
        for (i in 0 until 256) {
            val si = s[i]
            j = (((j * si) + j) + key[i % key.size]) % 256
            s[i] = s[j]
            s[j] = si
        }
        val out = IntArray(data.size)
        var i = 0
        j = 0
        for (k in data.indices) {
            i = (i + 1) % 256
            val si = s[i]
            j = (j + si) % 256
            s[i] = s[j]
            s[j] = si
            out[k] = s[(s[i] + si) % 256] xor data[k]
        }
        return out
    }

    private fun rotl(x: Int, n: Int): Int {
        val s = n and 31
        return if (s == 0) x else (x shl s) or (x ushr (32 - s))
    }

    private fun sm3(input: ByteArray): ByteArray {
        val bitLen = input.size.toLong() * 8L
        val paddedLen = ((input.size + 72) / 64) * 64
        val buf = ByteArray(paddedLen)
        System.arraycopy(input, 0, buf, 0, input.size)
        buf[input.size] = 0x80.toByte()
        for (i in 0 until 8) {
            buf[paddedLen - 8 + i] = ((bitLen ushr (56 - i * 8)) and 0xFFL).toByte()
        }

        var v = SM3_IV.copyOf()
        var offset = 0
        while (offset < paddedLen) {
            val w = IntArray(68)
            for (i in 0 until 16) {
                val p = offset + i * 4
                w[i] = ((buf[p].toInt() and 0xFF) shl 24) or
                    ((buf[p + 1].toInt() and 0xFF) shl 16) or
                    ((buf[p + 2].toInt() and 0xFF) shl 8) or
                    (buf[p + 3].toInt() and 0xFF)
            }
            for (i in 16 until 68) {
                val x = w[i - 16] xor w[i - 9] xor rotl(w[i - 3], 15)
                val p1 = x xor rotl(x, 15) xor rotl(x, 23)
                w[i] = p1 xor rotl(w[i - 13], 7) xor w[i - 6]
            }

            var a = v[0]
            var b = v[1]
            var c = v[2]
            var d = v[3]
            var e = v[4]
            var f = v[5]
            var g = v[6]
            var h = v[7]

            for (j in 0 until 64) {
                val tj = if (j < 16) 0x79CC4519 else 0x7A879D8A
                val ss1 = rotl(rotl(a, 12) + e + rotl(tj, j), 7)
                val ss2 = ss1 xor rotl(a, 12)
                val ff = if (j < 16) a xor b xor c else (a and b) or (a and c) or (b and c)
                val gg = if (j < 16) e xor f xor g else (e and f) or (e.inv() and g)
                val wj = w[j]
                val tt1 = ff + d + ss2 + (wj xor w[j + 4])
                val tt2 = gg + h + ss1 + wj
                d = c
                c = rotl(b, 9)
                b = a
                a = tt1
                h = g
                g = rotl(f, 19)
                f = e
                e = tt2 xor rotl(tt2, 9) xor rotl(tt2, 17)
            }

            val next = intArrayOf(a, b, c, d, e, f, g, h)
            for (i in 0 until 8) next[i] = next[i] xor v[i]
            v = next
            offset += 64
        }

        val out = ByteArray(32)
        for (i in 0 until 8) {
            val word = v[i]
            out[i * 4] = (word ushr 24).toByte()
            out[i * 4 + 1] = (word ushr 16).toByte()
            out[i * 4 + 2] = (word ushr 8).toByte()
            out[i * 4 + 3] = word.toByte()
        }
        return out
    }
}
