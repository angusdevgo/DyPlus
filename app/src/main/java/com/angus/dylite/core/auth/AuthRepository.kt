package com.angus.dylite.core.auth

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.WebStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

enum class QualityPreference(val label: String, val maxShortSide: Int) {
    MAX("最高画质（4K/1080P）", Int.MAX_VALUE),
    P1080("1080P 优先", 1080),
    P720("720P 省流", 720),
}

enum class CodecPreference(val label: String) {
    AUTO("自动（硬件优先 H.265）"),
    H265("优先 H.265 / ByteVC1"),
    H264("仅 H.264 / AVC"),
}

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    DARK("深色模式"),
    LIGHT("浅色模式"),
}

enum class DoubleTapAction(val label: String) {
    OPEN_COMMENTS("打开评论区"),
    LIKE_VIDEO("点赞视频"),
}

data class UserSettings(
    val quality: QualityPreference = QualityPreference.MAX,
    val codec: CodecPreference = CodecPreference.AUTO,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = false,
    val longPressSpeed: Float = 2.0f,
    val autoPlayNext: Boolean = false,
    val defaultFillScreen: Boolean = false,
    val danmakuEnabled: Boolean = true,
    val danmakuOpacity: Float = 0.88f,
    val danmakuFontSizeSp: Int = 16,
    val danmakuMaxLanes: Int = 4,
    val danmakuSpeedScale: Float = 1.0f,
    val rightRailOpacity: Float = 0.85f,
    val showCollectButton: Boolean = true,
    val startMuted: Boolean = true,
    val doubleTapAction: DoubleTapAction = DoubleTapAction.OPEN_COMMENTS,
)

object CookieHelper {
    private val LOGIN_KEYS = setOf("sessionid", "sessionid_ss", "sid_guard", "sid_tt")

    fun parseCookieString(raw: String): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        raw.split(';').forEach { part ->
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq > 0) {
                val key = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    result[key] = value
                }
            }
        }
        return result
    }

    fun formatCookieMap(map: Map<String, String>): String {
        return map.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun mergeCookies(existing: String, incoming: String, overwrite: Boolean = true): String {
        val base = parseCookieString(existing)
        val delta = parseCookieString(incoming)
        for ((k, v) in delta) {
            if (overwrite || base[k].isNullOrBlank()) {
                base[k] = v
            }
        }
        return formatCookieMap(base)
    }

    private val PRIMARY_SESSION_KEYS = setOf("sessionid", "sessionid_ss")
    private val SECONDARY_SESSION_KEYS = setOf("sid_guard", "sid_tt")
    private val INVALID_COOKIE_VALUES = setOf("deleted", "null", "none", "undefined", "\"\"")

    /**
     * Core authenticated session cookies that ordinary non-login API `Set-Cookie` headers
     * must NEVER overwrite once a valid login session is active.
     */
    val PROTECTED_SESSION_KEYS = setOf(
        "sessionid",
        "sessionid_ss",
        "sid_guard",
        "sid_tt",
        "uid_tt",
        "uid_tt_ss",
        "passport_auth_status",
        "passport_auth_status_ss",
        "odin_tt",
        "sid_ucp_v1",
        "ssid_ucp_v1",
        "session_tlb_tag",
    )

    fun filterSafeResponseCookies(
        existing: Map<String, String>,
        incomingUpdates: Map<String, String>,
    ): LinkedHashMap<String, String> {
        val safe = LinkedHashMap<String, String>()
        for ((k, v) in incomingUpdates) {
            if (k.isBlank() || v.isBlank() || v.lowercase() in INVALID_COOKIE_VALUES) continue
            if (k in PROTECTED_SESSION_KEYS && !existing[k].isNullOrBlank()) {
                // Never allow ordinary API responses to overwrite active login credentials
                continue
            }
            safe[k] = v
        }
        return safe
    }

    fun isValidSessionValue(value: String?): Boolean {
        val v = value?.trim().orEmpty()
        if (v.length < 16) return false
        return v.lowercase() !in INVALID_COOKIE_VALUES
    }

    fun hasLoginSession(raw: String): Boolean {
        val map = parseCookieString(raw)
        if (PRIMARY_SESSION_KEYS.any { isValidSessionValue(map[it]) }) return true
        return SECONDARY_SESSION_KEYS.all { isValidSessionValue(map[it]) }
    }

    fun extractSetCookiePair(setCookieHeader: String): Pair<String, String>? {
        val lower = setCookieHeader.lowercase()
        // Ignore deletion/expiry Set-Cookie headers so transient responses never wipe valid login cookies
        if (lower.contains("max-age=0") || lower.contains("1970")) return null
        val firstPart = setCookieHeader.substringBefore(';').trim()
        val eq = firstPart.indexOf('=')
        if (eq <= 0) return null
        val key = firstPart.substring(0, eq).trim()
        val value = firstPart.substring(eq + 1).trim()
        if (key.isEmpty() || value.isEmpty() || value.lowercase() in INVALID_COOKIE_VALUES) return null
        return key to value
    }

    /**
     * Completely clears Chromium WebView cookies (including `HttpOnly` & `Secure` attributes)
     * AND `localStorage` (`security-sdk/` ticket keys) so a fresh login never mixes stale keys.
     */
    fun clearWebViewAllSessionData() {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        runCatching {
            WebStorage.getInstance().deleteAllData()
        }
    }

    fun clearWebViewLoginCookies() {
        clearWebViewAllSessionData()
    }

    /**
     * Suspend variant that actually waits for `CookieManager.removeAllCookies` async callback
     * before clearing WebStorage and flushing, preventing stale-session race during login.
     */
    suspend fun clearWebViewAllSessionDataAwait() {
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                val cm = CookieManager.getInstance()
                val done = CompletableDeferred<Unit>()
                cm.removeAllCookies { if (!done.isCompleted) done.complete(Unit) }
                withTimeoutOrNull(3_000L) { done.await() }
                cm.flush()
            }
            runCatching { WebStorage.getInstance().deleteAllData() }
        }
    }

    private val LOGIN_ONLY_CLEAR_KEYS = listOf(
        "sessionid",
        "sessionid_ss",
        "sid_guard",
        "sid_tt",
        "uid_tt",
        "uid_tt_ss",
        "passport_auth_status",
        "passport_auth_status_ss",
        "sid_ucp_v1",
        "ssid_ucp_v1",
        "d_ticket",
        "session_tlb_tag",
        "login_time",
    )

    private val LOGIN_COOKIE_ORIGINS = listOf(
        "https://www.douyin.com",
        "https://douyin.com",
        "https://m.douyin.com",
        "https://sso.douyin.com",
    )

    /**
     * Expires ONLY authenticated session cookies in Chromium WebView while preserving trusted
     * anonymous device-fingerprint cookies (`ttwid`, `s_v_web_id`, `MONITOR_WEB_ID`, `__ac_*`, etc.)
     * and `localStorage` device state, avoiding high-risk "brand-new device" face-verify escalation.
     */
    fun clearWebViewLoginSessionOnly() {
        runCatching {
            val cm = CookieManager.getInstance()
            for (origin in LOGIN_COOKIE_ORIGINS) {
                for (key in LOGIN_ONLY_CLEAR_KEYS) {
                    cm.setCookie(origin, "$key=; Domain=.douyin.com; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure")
                    cm.setCookie(origin, "$key=; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure")
                }
            }
            cm.flush()
        }
    }

    suspend fun clearWebViewLoginSessionOnlyAwait() {
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                val cm = CookieManager.getInstance()
                val done = CompletableDeferred<Unit>()
                val lastOriginIdx = LOGIN_COOKIE_ORIGINS.lastIndex
                val lastKeyIdx = LOGIN_ONLY_CLEAR_KEYS.lastIndex
                LOGIN_COOKIE_ORIGINS.forEachIndexed { oIdx, origin ->
                    LOGIN_ONLY_CLEAR_KEYS.forEachIndexed { kIdx, key ->
                        cm.setCookie(origin, "$key=; Domain=.douyin.com; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure")
                        if (oIdx == lastOriginIdx && kIdx == lastKeyIdx) {
                            cm.setCookie(origin, "$key=; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure") {
                                if (!done.isCompleted) done.complete(Unit)
                            }
                        } else {
                            cm.setCookie(origin, "$key=; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure")
                        }
                    }
                }
                withTimeoutOrNull(2_000L) { done.await() }
                cm.flush()
            }
        }
    }

    data class BackupPayload(
        val cookie: String,
        val ticketGuardJson: String = "",
    )

    fun encodeBackupPayload(
        cookie: String,
        webId: String = "",
        ticketGuardJson: String = "",
    ): String = buildString {
        appendLine("# DyLite Cookie Backup")
        if (webId.isNotBlank()) appendLine("# web_id=$webId")
        val trimmedTg = ticketGuardJson.trim()
        if (trimmedTg.isNotBlank()) {
            val encoded = java.util.Base64.getEncoder().encodeToString(trimmedTg.toByteArray(Charsets.UTF_8))
            appendLine("# ticket_guard_b64=$encoded")
        }
        append(cookie.trim())
    }

    fun parseBackupPayload(rawText: String): BackupPayload {
        var ticketGuardJson = ""
        val cookieLines = mutableListOf<String>()
        rawText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("# ticket_guard_b64=")) {
                val b64 = line.removePrefix("# ticket_guard_b64=").trim()
                if (b64.isNotBlank()) {
                    ticketGuardJson = runCatching {
                        String(java.util.Base64.getDecoder().decode(b64), Charsets.UTF_8)
                    }.getOrDefault("")
                }
            } else if (!line.startsWith("#")) {
                cookieLines.add(line)
            }
        }
        return BackupPayload(
            cookie = cookieLines.joinToString("; "),
            ticketGuardJson = ticketGuardJson,
        )
    }

    /**
     * Extract the real 19-digit webid (user_unique_id) from Douyin's `web_sign_token` JWT payload,
     * falling back to `MONITOR_WEB_ID`. Mirrors myDV `k05.w()`.
     */
    fun extractWebId(cookieMap: Map<String, String>): String {
        val token = cookieMap["web_sign_token"].orEmpty()
        if (token.isNotBlank()) {
            val parts = token.split('.')
            if (parts.size >= 2) {
                val decoded = runCatching {
                    val payload = parts[1]
                    val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
                    val bytes = java.util.Base64.getUrlDecoder().decode(padded)
                    String(bytes, Charsets.UTF_8)
                }.getOrDefault("")
                val id = Regex(""""id"\s*:\s*"(\d+)"""").find(decoded)?.groupValues?.getOrNull(1).orEmpty()
                if (id.isNotBlank()) return id
            }
        }
        val monitorId = cookieMap["MONITOR_WEB_ID"].orEmpty()
        if (monitorId.isNotBlank() && monitorId.all { it.isDigit() }) {
            return monitorId
        }
        return ""
    }
}

class AuthRepository(context: Context) {
    private val prefs = context.getSharedPreferences("dylite_prefs", Context.MODE_PRIVATE)

    private val _cookie = MutableStateFlow(prefs.getString(KEY_COOKIE, "").orEmpty())
    val cookie: StateFlow<String> = _cookie.asStateFlow()

    private val _isLoggedIn = MutableStateFlow(CookieHelper.hasLoginSession(_cookie.value))
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    @Volatile
    var webId: String = prefs.getString(KEY_WEB_ID, "").orEmpty()
        private set

    init {
        // If local prefs lost login state (e.g. reinstall/data reset) but phone backup exists, silently restore once.
        // Never resurrect old backup after an explicit user logout (manual_logout flag).
        if (!_isLoggedIn.value && !isManualLogout() && hasDownloadsBackup(context)) {
            runCatching { importCookieFromDownloads(context) }
        }
    }

    private fun isManualLogout(): Boolean = prefs.getBoolean(KEY_MANUAL_LOGOUT, false)

    private fun setManualLogout(value: Boolean) {
        prefs.edit().putBoolean(KEY_MANUAL_LOGOUT, value).commit()
    }

    fun getCookieMap(): LinkedHashMap<String, String> = CookieHelper.parseCookieString(_cookie.value)

    fun saveCookie(raw: String) {
        val normalized = CookieHelper.formatCookieMap(CookieHelper.parseCookieString(raw))
        val loggedIn = CookieHelper.hasLoginSession(normalized)
        // Synchronous commit() guarantees login cookies survive immediate process kill / overwrite install
        val editor = prefs.edit().putString(KEY_COOKIE, normalized)
        if (loggedIn) editor.putBoolean(KEY_MANUAL_LOGOUT, false)
        editor.commit()
        _cookie.value = normalized
        _isLoggedIn.value = loggedIn
    }

    fun mergeCookieMap(incoming: Map<String, String>, overwrite: Boolean = true) {
        val current = getCookieMap()
        var changed = false
        for ((k, v) in incoming) {
            if (k.isBlank() || v.isBlank()) continue
            if (overwrite || current[k].isNullOrBlank()) {
                if (current[k] != v) {
                    current[k] = v
                    changed = true
                }
            }
        }
        if (changed) {
            val formatted = CookieHelper.formatCookieMap(current)
            val loggedIn = CookieHelper.hasLoginSession(formatted)
            val editor = prefs.edit().putString(KEY_COOKIE, formatted)
            if (loggedIn) editor.putBoolean(KEY_MANUAL_LOGOUT, false)
            editor.commit()
            _cookie.value = formatted
            _isLoggedIn.value = loggedIn
        }
    }

    fun mergeCookieString(incoming: String, overwrite: Boolean = true) {
        mergeCookieMap(CookieHelper.parseCookieString(incoming), overwrite)
    }

    fun resolveWebId(): String {
        val fromCookie = CookieHelper.extractWebId(getCookieMap())
        if (fromCookie.isNotBlank()) {
            if (webId != fromCookie) {
                updateWebId(fromCookie)
            }
            return fromCookie
        }
        return webId.takeIf { it.length >= 18 && it.all { ch -> ch.isDigit() } }.orEmpty()
    }

    fun updateWebId(id: String) {
        if (id.isNotBlank() && id.all { it.isDigit() }) {
            webId = id
            prefs.edit().putString(KEY_WEB_ID, id).apply()
        }
    }

    /**
     * Permanently saves the current Cookie into the public `Download/DyLite/dylite_cookie_backup.txt`
     * so it survives app uninstalls or data clears. Uses MediaStore on Android 10+ (zero permissions required).
     */
    fun exportCookieToDownloads(context: Context): Result<String> = runCatching {
        val raw = _cookie.value.trim()
        if (raw.isBlank()) throw IllegalStateException("当前没有可保存的 Cookie")
        val content = CookieHelper.encodeBackupPayload(
            cookie = raw,
            webId = resolveWebId(),
            ticketGuardJson = loadTicketGuardJson(),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val relPath = "${Environment.DIRECTORY_DOWNLOADS}/DyLite/"
            // Remove existing backup with same name so we overwrite cleanly without (1)/(2) duplicates
            val existingUri = findDownloadsBackupUri(context)
            if (existingUri != null) {
                runCatching { resolver.delete(existingUri, null, null) }
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, BACKUP_FILE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法创建下载目录备份文件")
            resolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("无法写入备份文件")
            "Download/DyLite/$BACKUP_FILE_NAME"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DyLite")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, BACKUP_FILE_NAME)
            file.writeText(content, Charsets.UTF_8)
            file.absolutePath
        }
    }

    /**
     * Restores Cookie from `Download/DyLite/dylite_cookie_backup.txt` if present.
     */
    fun importCookieFromDownloads(context: Context): Result<Boolean> = runCatching {
        val rawText: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uri = findDownloadsBackupUri(context)
                ?: throw IllegalStateException("未找到手机备份文件（Download/DyLite/$BACKUP_FILE_NAME）")
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalStateException("无法读取备份文件")
        } else {
            @Suppress("DEPRECATION")
            val file = File(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DyLite"),
                BACKUP_FILE_NAME,
            )
            if (!file.exists()) throw IllegalStateException("未找到手机备份文件（Download/DyLite/$BACKUP_FILE_NAME）")
            file.readText(Charsets.UTF_8)
        }
        val parsed = CookieHelper.parseBackupPayload(rawText)
        if (parsed.cookie.isBlank()) throw IllegalStateException("备份文件为空")
        mergeCookieString(parsed.cookie, overwrite = true)
        if (parsed.ticketGuardJson.isNotBlank()) {
            saveTicketGuardJson(parsed.ticketGuardJson)
        }
        val loggedIn = CookieHelper.hasLoginSession(_cookie.value)
        if (loggedIn) setManualLogout(false)
        loggedIn
    }

    fun hasDownloadsBackup(context: Context): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                findDownloadsBackupUri(context) != null
            } else {
                @Suppress("DEPRECATION")
                File(
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DyLite"),
                    BACKUP_FILE_NAME,
                ).exists()
            }
        }.getOrDefault(false)
    }

    private fun findDownloadsBackupUri(context: Context): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ?"
        val args = arrayOf(BACKUP_FILE_NAME)
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            "${MediaStore.Downloads.DATE_MODIFIED} DESC",
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
            }
        }
        return null
    }

    fun logout() {
        val current = getCookieMap()
        // Keep anonymous device cookies so guest feed keeps working smoothly
        val keepKeys = setOf("s_v_web_id", "ttwid", "__ac_nonce", "__ac_signature", "msToken", "dy_swidth", "dy_sheight", "device_web_cpu_core", "device_web_memory_size")
        val kept = LinkedHashMap<String, String>()
        for (k in keepKeys) {
            current[k]?.let { kept[k] = it }
        }
        val formatted = CookieHelper.formatCookieMap(kept)
        prefs.edit()
            .putString(KEY_COOKIE, formatted)
            .putBoolean(KEY_MANUAL_LOGOUT, true)
            .remove(KEY_WEB_ID)
            .remove(KEY_SELF_PROFILE_JSON)
            .remove(KEY_TICKET_GUARD_JSON)
            .commit()
        CookieHelper.clearWebViewLoginSessionOnly()
        webId = ""
        _cookie.value = formatted
        _isLoggedIn.value = false
    }

    fun saveSelfProfileJson(rawJson: String) {
        prefs.edit().putString(KEY_SELF_PROFILE_JSON, rawJson).apply()
    }

    fun loadSelfProfileJson(): String = prefs.getString(KEY_SELF_PROFILE_JSON, "").orEmpty()

    fun saveTicketGuardJson(rawJson: String) {
        prefs.edit().putString(KEY_TICKET_GUARD_JSON, rawJson).apply()
    }

    fun loadTicketGuardJson(): String = prefs.getString(KEY_TICKET_GUARD_JSON, "").orEmpty()

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs.edit()
            .putString(KEY_QUALITY, updated.quality.name)
            .putString(KEY_CODEC, updated.codec.name)
            .putString(KEY_THEME, updated.themeMode.name)
            .putBoolean(KEY_DYNAMIC_COLOR, updated.dynamicColor)
            .putFloat(KEY_LONG_PRESS_SPEED, updated.longPressSpeed)
            .putBoolean(KEY_AUTO_PLAY_NEXT, updated.autoPlayNext)
            .putBoolean(KEY_DEFAULT_FILL, updated.defaultFillScreen)
            .putBoolean(KEY_DANMAKU_ENABLED, updated.danmakuEnabled)
            .putFloat(KEY_DANMAKU_OPACITY, updated.danmakuOpacity)
            .putInt(KEY_DANMAKU_FONT_SIZE, updated.danmakuFontSizeSp)
            .putInt(KEY_DANMAKU_MAX_LANES, updated.danmakuMaxLanes)
            .putFloat(KEY_DANMAKU_SPEED_SCALE, updated.danmakuSpeedScale)
            .putFloat(KEY_RIGHT_RAIL_OPACITY, updated.rightRailOpacity)
            .putBoolean(KEY_SHOW_COLLECT_BUTTON, updated.showCollectButton)
            .putBoolean(KEY_START_MUTED, updated.startMuted)
            .putString(KEY_DOUBLE_TAP_ACTION, updated.doubleTapAction.name)
            .apply()
    }

    fun resetSettings() {
        updateSettings { UserSettings() }
    }

    private fun loadSettings(): UserSettings {
        val quality = runCatching {
            QualityPreference.valueOf(prefs.getString(KEY_QUALITY, QualityPreference.MAX.name)!!)
        }.getOrDefault(QualityPreference.MAX)
        val codec = runCatching {
            CodecPreference.valueOf(prefs.getString(KEY_CODEC, CodecPreference.AUTO.name)!!)
        }.getOrDefault(CodecPreference.AUTO)
        val theme = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.DARK.name)!!)
        }.getOrDefault(ThemeMode.DARK)
        val dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        val longPressSpeed = prefs.getFloat(KEY_LONG_PRESS_SPEED, 2.0f).coerceIn(1.5f, 3.0f)
        val autoPlayNext = prefs.getBoolean(KEY_AUTO_PLAY_NEXT, false)
        val defaultFillScreen = prefs.getBoolean(KEY_DEFAULT_FILL, false)
        val danmakuEnabled = prefs.getBoolean(KEY_DANMAKU_ENABLED, true)
        val danmakuOpacity = prefs.getFloat(KEY_DANMAKU_OPACITY, 0.88f).coerceIn(0.4f, 1.0f)
        val danmakuFontSizeSp = prefs.getInt(KEY_DANMAKU_FONT_SIZE, 16).coerceIn(13, 22)
        val danmakuMaxLanes = prefs.getInt(KEY_DANMAKU_MAX_LANES, 4).coerceIn(2, 6)
        val danmakuSpeedScale = prefs.getFloat(KEY_DANMAKU_SPEED_SCALE, 1.0f).coerceIn(0.6f, 1.5f)
        val rightRailOpacity = prefs.getFloat(KEY_RIGHT_RAIL_OPACITY, 0.85f).coerceIn(0.25f, 1.0f)
        val showCollectButton = prefs.getBoolean(KEY_SHOW_COLLECT_BUTTON, true)
        val startMuted = prefs.getBoolean(KEY_START_MUTED, true)
        val doubleTapAction = runCatching {
            DoubleTapAction.valueOf(prefs.getString(KEY_DOUBLE_TAP_ACTION, DoubleTapAction.OPEN_COMMENTS.name)!!)
        }.getOrDefault(DoubleTapAction.OPEN_COMMENTS)
        return UserSettings(
            quality = quality,
            codec = codec,
            themeMode = theme,
            dynamicColor = dynamicColor,
            longPressSpeed = longPressSpeed,
            autoPlayNext = autoPlayNext,
            defaultFillScreen = defaultFillScreen,
            danmakuEnabled = danmakuEnabled,
            danmakuOpacity = danmakuOpacity,
            danmakuFontSizeSp = danmakuFontSizeSp,
            danmakuMaxLanes = danmakuMaxLanes,
            danmakuSpeedScale = danmakuSpeedScale,
            rightRailOpacity = rightRailOpacity,
            showCollectButton = showCollectButton,
            startMuted = startMuted,
            doubleTapAction = doubleTapAction,
        )
    }

    fun hasAcceptedAgreement(): Boolean = prefs.getBoolean(KEY_AGREEMENT_ACCEPTED, false)

    fun setAgreementAccepted(accepted: Boolean) {
        prefs.edit().putBoolean(KEY_AGREEMENT_ACCEPTED, accepted).apply()
    }

    fun getUpdateMirrorId(): String = prefs.getString(KEY_UPDATE_MIRROR, "auto").orEmpty().ifBlank { "auto" }

    fun setUpdateMirrorId(mirrorId: String) {
        prefs.edit().putString(KEY_UPDATE_MIRROR, mirrorId).apply()
    }

    fun getIgnoredUpdateTag(): String = prefs.getString(KEY_IGNORED_UPDATE_TAG, "").orEmpty()

    fun setIgnoredUpdateTag(tag: String) {
        prefs.edit().putString(KEY_IGNORED_UPDATE_TAG, tag).apply()
    }

    fun loadRecommendIdRing(name: String): List<String> {
        val raw = prefs.getString("rec_ring_$name", "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(',').map { it.trim() }.filter { it.isNotBlank() }
    }

    fun saveRecommendIdRing(name: String, ids: Collection<String>) {
        prefs.edit().putString("rec_ring_$name", ids.joinToString(",")).apply()
    }

    companion object {
        private const val KEY_COOKIE = "cookie"
        private const val KEY_WEB_ID = "web_id"
        private const val KEY_QUALITY = "quality"
        private const val KEY_CODEC = "codec"
        private const val KEY_THEME = "theme"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_LONG_PRESS_SPEED = "long_press_speed"
        private const val KEY_AUTO_PLAY_NEXT = "auto_play_next"
        private const val KEY_DEFAULT_FILL = "default_fill_screen"
        private const val KEY_DANMAKU_ENABLED = "danmaku_enabled"
        private const val KEY_DANMAKU_OPACITY = "danmaku_opacity"
        private const val KEY_DANMAKU_FONT_SIZE = "danmaku_font_size"
        private const val KEY_DANMAKU_MAX_LANES = "danmaku_max_lanes"
        private const val KEY_DANMAKU_SPEED_SCALE = "danmaku_speed_scale"
        private const val KEY_RIGHT_RAIL_OPACITY = "right_rail_opacity"
        private const val KEY_SHOW_COLLECT_BUTTON = "show_collect_button"
        private const val KEY_START_MUTED = "start_muted"
        private const val KEY_DOUBLE_TAP_ACTION = "double_tap_action"
        private const val KEY_SELF_PROFILE_JSON = "self_profile_json"
        private const val KEY_TICKET_GUARD_JSON = "ticket_guard_json"
        private const val KEY_MANUAL_LOGOUT = "manual_logout"
        private const val KEY_AGREEMENT_ACCEPTED = "agreement_accepted_v1"
        private const val KEY_UPDATE_MIRROR = "update_mirror_id"
        private const val KEY_IGNORED_UPDATE_TAG = "ignored_update_tag"
        private const val BACKUP_FILE_NAME = "dylite_cookie_backup.txt"
    }
}
