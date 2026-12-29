package com.angus.dylite.core.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.angus.dylite.core.auth.AuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

enum class UpdateMirror(
    val id: String,
    val label: String,
    val shortLabel: String,
    val prefix: String,
    val description: String,
) {
    AUTO(
        id = "auto",
        label = "智能自动（优选加速节点）",
        shortLabel = "智能自动",
        prefix = "",
        description = "按速度优先自动尝试多条国内加速节点与官方直连",
    ),
    V6_GH_PROXY(
        id = "v6_gh_proxy",
        label = "加速节点 1 · v6.gh-proxy.org",
        shortLabel = "节点 1 (优选)",
        prefix = "https://v6.gh-proxy.org/",
        description = "实测低延迟主干加速节点",
    ),
    GH_PROXY_ORG(
        id = "gh_proxy_org",
        label = "加速节点 2 · gh-proxy.org",
        shortLabel = "gh-proxy.org",
        prefix = "https://gh-proxy.org/",
        description = "高速稳定国内镜像",
    ),
    GH_PROXY(
        id = "gh_proxy",
        label = "加速节点 3 · gh-proxy.com",
        shortLabel = "gh-proxy.com",
        prefix = "https://gh-proxy.com/",
        description = "通用国内加速镜像",
    ),
    HK_GH_PROXY(
        id = "hk_gh_proxy",
        label = "加速节点 4 · hk.gh-proxy.com",
        shortLabel = "HK 节点",
        prefix = "https://hk.gh-proxy.com/",
        description = "香港边缘加速节点",
    ),
    DIRECT(
        id = "direct",
        label = "GitHub 官方直连",
        shortLabel = "官方直连",
        prefix = "",
        description = "直连 github.com（适合海外或代理网络）",
    );

    fun wrapUrl(rawUrl: String): String {
        if (prefix.isBlank()) return rawUrl
        return prefix + rawUrl
    }

    companion object {
        fun fromId(id: String): UpdateMirror = entries.firstOrNull { it.id == id } ?: AUTO

        val concreteMirrors: List<UpdateMirror> = listOf(
            V6_GH_PROXY,
            GH_PROXY_ORG,
            GH_PROXY,
            HK_GH_PROXY,
            DIRECT,
        )
    }
}

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val body: String,
    val changelogItems: List<String>,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String,
    val publishedAt: String,
)

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long,
        val mirrorLabel: String,
    ) : UpdateDownloadState

    data class ReadyToInstall(
        val apkFile: File,
        val mirrorLabel: String,
    ) : UpdateDownloadState

    data class Error(val message: String) : UpdateDownloadState
}

data class AppUpdateUiState(
    val currentVersion: String,
    val isChecking: Boolean = false,
    val availableRelease: ReleaseInfo? = null,
    val showDialog: Boolean = false,
    val downloadState: UpdateDownloadState = UpdateDownloadState.Idle,
    val selectedMirror: UpdateMirror = UpdateMirror.AUTO,
)

class AppUpdater(
    private val appContext: Context,
    private val authRepository: AuthRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private var downloadJob: Job? = null

    val currentVersionName: String = runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "0.0.3" }

    private val _uiState = MutableStateFlow(
        AppUpdateUiState(
            currentVersion = currentVersionName,
            selectedMirror = UpdateMirror.fromId(authRepository.getUpdateMirrorId()),
        )
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    fun selectMirror(mirror: UpdateMirror) {
        authRepository.setUpdateMirrorId(mirror.id)
        _uiState.update { it.copy(selectedMirror = mirror) }
    }

    fun hideDialogKeepDownloading() {
        _uiState.update { it.copy(showDialog = false) }
    }

    fun dismissDialog(ignoreThisVersion: Boolean = false) {
        val state = _uiState.value
        if (ignoreThisVersion && state.availableRelease != null && state.downloadState !is UpdateDownloadState.Downloading) {
            authRepository.setIgnoredUpdateTag(state.availableRelease.tagName)
        }
        _uiState.update { it.copy(showDialog = false) }
    }

    fun reopenDialogIfAvailable(): Boolean {
        val release = _uiState.value.availableRelease ?: return false
        _uiState.update { it.copy(showDialog = true, availableRelease = release) }
        return true
    }

    fun checkForUpdate(
        manual: Boolean,
        onResult: ((String) -> Unit)? = null,
    ) {
        if (_uiState.value.isChecking) return
        _uiState.update { it.copy(isChecking = true) }

        scope.launch {
            val result = runCatching { fetchLatestRelease(_uiState.value.selectedMirror) }
            result.onSuccess { release ->
                if (release == null) {
                    _uiState.update { it.copy(isChecking = false) }
                    if (manual) {
                        withContext(Dispatchers.Main) {
                            onResult?.invoke("当前暂无已发布的 GitHub Release")
                        }
                    }
                    return@onSuccess
                }

                val hasNewer = isNewerVersion(release.versionName, currentVersionName)
                if (!hasNewer) {
                    _uiState.update { it.copy(isChecking = false, availableRelease = null) }
                    if (manual) {
                        withContext(Dispatchers.Main) {
                            onResult?.invoke("当前已是最新版本 v$currentVersionName")
                        }
                    }
                    return@onSuccess
                }

                val ignoredTag = authRepository.getIgnoredUpdateTag()
                val shouldShow = manual || ignoredTag != release.tagName
                val cachedApk = findCachedValidApk(release.versionName)
                val initialDownloadState = if (cachedApk != null) {
                    UpdateDownloadState.ReadyToInstall(cachedApk, "本地缓存")
                } else {
                    val existing = _uiState.value.downloadState
                    if (existing is UpdateDownloadState.Downloading) existing else UpdateDownloadState.Idle
                }

                _uiState.update {
                    it.copy(
                        isChecking = false,
                        availableRelease = release,
                        showDialog = shouldShow,
                        downloadState = initialDownloadState,
                    )
                }
                if (manual) {
                    withContext(Dispatchers.Main) {
                        onResult?.invoke("发现新版本 v${release.versionName}")
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "checkForUpdate failed: ${err.message}")
                _uiState.update { it.copy(isChecking = false) }
                if (manual) {
                    withContext(Dispatchers.Main) {
                        onResult?.invoke("检查更新失败，请切换加速节点或稍后重试")
                    }
                }
            }
        }
    }

    fun startDownloadAndInstall(release: ReleaseInfo) {
        if (_uiState.value.downloadState is UpdateDownloadState.Downloading) return

        // If already downloaded & verified, trigger install immediately
        findCachedValidApk(release.versionName)?.let { cached ->
            _uiState.update {
                it.copy(downloadState = UpdateDownloadState.ReadyToInstall(cached, "本地缓存"))
            }
            scope.launch(Dispatchers.Main) { installApk(appContext, cached) }
            return
        }

        if (release.apkUrl.isBlank()) {
            _uiState.update {
                it.copy(downloadState = UpdateDownloadState.Error("该版本未附带 APK 安装包，请前往 GitHub 查看"))
            }
            return
        }

        downloadJob?.cancel()
        downloadJob = scope.launch {
            val selected = _uiState.value.selectedMirror
            val candidates = if (selected == UpdateMirror.AUTO) {
                UpdateMirror.concreteMirrors
            } else {
                listOf(selected)
            }

            val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val tempFile = File(updatesDir, "DyPlus-${release.versionName}.apk.tmp")
            val finalFile = File(updatesDir, "DyPlus-${release.versionName}.apk")

            var lastError = "下载失败"
            for (mirror in candidates) {
                val targetUrl = mirror.wrapUrl(release.apkUrl)
                Log.i(TAG, "Trying APK download via ${mirror.shortLabel}: $targetUrl")
                _uiState.update {
                    it.copy(
                        downloadState = UpdateDownloadState.Downloading(
                            downloadedBytes = 0L,
                            totalBytes = release.apkSizeBytes.coerceAtLeast(0L),
                            speedBytesPerSec = 0L,
                            mirrorLabel = mirror.shortLabel,
                        )
                    )
                }

                val attempt = runCatching {
                    downloadApkFile(
                        url = targetUrl,
                        tempFile = tempFile,
                        fallbackTotalBytes = release.apkSizeBytes,
                        mirrorLabel = mirror.shortLabel,
                    )
                }

                if (attempt.isSuccess) {
                    if (isValidApkFile(tempFile)) {
                        // Clean stale APKs before moving new one in place
                        updatesDir.listFiles()?.forEach { f ->
                            if (f.name != tempFile.name && f.name.endsWith(".apk")) {
                                runCatching { f.delete() }
                            }
                        }
                        if (finalFile.exists()) finalFile.delete()
                        if (!tempFile.renameTo(finalFile)) {
                            tempFile.copyTo(finalFile, overwrite = true)
                            tempFile.delete()
                        }
                        _uiState.update {
                            it.copy(
                                downloadState = UpdateDownloadState.ReadyToInstall(
                                    apkFile = finalFile,
                                    mirrorLabel = mirror.shortLabel,
                                )
                            )
                        }
                        withContext(Dispatchers.Main) {
                            installApk(appContext, finalFile)
                        }
                        return@launch
                    } else {
                        runCatching { tempFile.delete() }
                        lastError = "${mirror.shortLabel} 返回文件校验失败"
                        Log.w(TAG, lastError)
                    }
                } else {
                    val err = attempt.exceptionOrNull()
                    if (err is CancellationException) throw err
                    runCatching { tempFile.delete() }
                    lastError = "${mirror.shortLabel} 连接失败：${err?.message ?: "网络异常"}"
                    Log.w(TAG, lastError)
                }
            }

            _uiState.update {
                it.copy(
                    downloadState = UpdateDownloadState.Error(
                        if (selected == UpdateMirror.AUTO) {
                            "所有线路均下载失败，请检查网络后重试"
                        } else {
                            "$lastError，建议切换其他加速节点重试"
                        }
                    )
                )
            }
        }
    }

    fun triggerInstall(context: Context): Boolean {
        val ready = _uiState.value.downloadState as? UpdateDownloadState.ReadyToInstall ?: return false
        return installApk(context, ready.apkFile)
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || !isValidApkFile(apkFile)) {
            Toast.makeText(context, "安装包已失效，请重新下载", Toast.LENGTH_SHORT).show()
            _uiState.update { it.copy(downloadState = UpdateDownloadState.Idle) }
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(context, "请允许 DyPlus 安装应用，授权后返回点击立即安装", Toast.LENGTH_LONG).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
            return false
        }

        return runCatching {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.onFailure { err ->
            Log.e(TAG, "installApk failed", err)
            Toast.makeText(context, "调起安装器失败：${err.message}", Toast.LENGTH_SHORT).show()
        }.getOrDefault(false)
    }

    private fun downloadApkFile(
        url: String,
        tempFile: File,
        fallbackTotalBytes: Long,
        mirrorLabel: String,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()

        downloadClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            val body = response.body ?: throw IllegalStateException("Empty response body")
            val contentLength = body.contentLength().let { if (it > 0L) it else fallbackTotalBytes }

            tempFile.parentFile?.mkdirs()
            if (tempFile.exists()) tempFile.delete()

            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var totalRead = 0L
                    var lastReportTime = System.currentTimeMillis()
                    var lastReportBytes = 0L

                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        totalRead += read

                        val now = System.currentTimeMillis()
                        val elapsed = now - lastReportTime
                        if (elapsed >= 180L) {
                            val deltaBytes = totalRead - lastReportBytes
                            val speed = (deltaBytes * 1000L) / elapsed.coerceAtLeast(1L)
                            lastReportTime = now
                            lastReportBytes = totalRead
                            _uiState.update {
                                it.copy(
                                    downloadState = UpdateDownloadState.Downloading(
                                        downloadedBytes = totalRead,
                                        totalBytes = contentLength.coerceAtLeast(totalRead),
                                        speedBytesPerSec = speed,
                                        mirrorLabel = mirrorLabel,
                                    )
                                )
                            }
                        }
                    }
                    output.flush()
                }
            }
        }
    }

    private fun fetchLatestRelease(preferredMirror: UpdateMirror): ReleaseInfo? {
        val apiUrl = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
        val urlsToTry = buildList {
            if (preferredMirror == UpdateMirror.DIRECT) {
                add(apiUrl)
            } else {
                // Direct GitHub API is fast and authoritative when reachable; add mirror fallbacks if blocked
                add(apiUrl)
                if (preferredMirror != UpdateMirror.AUTO) {
                    add(preferredMirror.wrapUrl(apiUrl))
                } else {
                    UpdateMirror.concreteMirrors
                        .filter { it.prefix.isNotBlank() }
                        .forEach { add(it.wrapUrl(apiUrl)) }
                }
            }
        }.distinct()

        var sawNotFound = false
        var lastException: Exception? = null

        for (url in urlsToTry) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", USER_AGENT)
                    .build()

                apiClient.newCall(request).execute().use { resp ->
                    if (resp.code == 404) {
                        sawNotFound = true
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        lastException = IllegalStateException("HTTP ${resp.code}")
                        return@use
                    }
                    val raw = resp.body?.string().orEmpty()
                    if (!raw.trimStart().startsWith("{")) {
                        lastException = IllegalStateException("Invalid JSON response")
                        return@use
                    }
                    val parsed = parseGitHubReleaseJson(raw)
                    if (parsed != null) return parsed
                }
            } catch (e: Exception) {
                lastException = e
            }
        }

        // Fallback: try parsing GitHub releases/latest redirect HTML via mirror if API was blocked/rate-limited
        val htmlFallback = fetchReleaseFromHtmlFallback(preferredMirror)
        if (htmlFallback != null) return htmlFallback

        if (sawNotFound) return null
        throw lastException ?: IllegalStateException("Unable to fetch latest release")
    }

    private fun fetchReleaseFromHtmlFallback(preferredMirror: UpdateMirror): ReleaseInfo? {
        val rawLatestUrl = "$GITHUB_REPO_URL/releases/latest"
        val mirrors = if (preferredMirror == UpdateMirror.AUTO || preferredMirror == UpdateMirror.DIRECT) {
            listOf(UpdateMirror.V6_GH_PROXY, UpdateMirror.GH_PROXY_ORG, UpdateMirror.GH_PROXY)
        } else {
            listOf(preferredMirror)
        }
        val tagRegex = Regex("""/$GITHUB_OWNER/$GITHUB_REPO/releases/tag/([^"'?#<\s]+)""")
        val apkRegex = Regex("""/$GITHUB_OWNER/$GITHUB_REPO/releases/download/([^"'<\s]+\.apk)""")

        for (mirror in mirrors) {
            runCatching {
                val req = Request.Builder()
                    .url(mirror.wrapUrl(rawLatestUrl))
                    .header("User-Agent", USER_AGENT)
                    .build()
                apiClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string().orEmpty()
                    val tag = tagRegex.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    if (tag.isBlank()) return@use
                    val apkPath = apkRegex.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    val apkUrl = if (apkPath.isNotBlank()) {
                        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/download/$apkPath"
                    } else {
                        ""
                    }
                    val version = normalizeVersion(tag)
                    return ReleaseInfo(
                        tagName = tag,
                        versionName = version,
                        title = "DyPlus v$version",
                        body = "点击立即更新下载安装最新正式版本。",
                        changelogItems = listOf("点击立即更新下载安装最新正式版本"),
                        apkUrl = apkUrl,
                        apkName = apkPath.substringAfterLast('/').ifBlank { "DyPlus-$version.apk" },
                        apkSizeBytes = 0L,
                        htmlUrl = "$GITHUB_REPO_URL/releases/tag/$tag",
                        publishedAt = "",
                    )
                }
            }
        }
        return null
    }

    private fun parseGitHubReleaseJson(raw: String): ReleaseInfo? {
        val root: JsonObject = json.parseToJsonElement(raw).jsonObject
        val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (tagName.isBlank()) return null

        val versionName = normalizeVersion(tagName)
        val title = root["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "DyPlus v$versionName" }
        val body = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifBlank { "$GITHUB_REPO_URL/releases/tag/$tagName" }
        val publishedAt = root["published_at"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        val assets: JsonArray = root["assets"]?.jsonArray ?: JsonArray(emptyList())
        val apkAssets = assets.mapNotNull { el ->
            val obj = el.jsonObject
            val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                Triple(name, url, size)
            } else {
                null
            }
        }
        val preferredApk = apkAssets.firstOrNull { it.first.contains("arm64", ignoreCase = true) }
            ?: apkAssets.firstOrNull { it.first.contains("release", ignoreCase = true) }
            ?: apkAssets.firstOrNull()

        return ReleaseInfo(
            tagName = tagName,
            versionName = versionName,
            title = title,
            body = body,
            changelogItems = parseChangelogItems(body),
            apkUrl = preferredApk?.second.orEmpty(),
            apkName = preferredApk?.first.orEmpty(),
            apkSizeBytes = preferredApk?.third ?: 0L,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
        )
    }

    private fun findCachedValidApk(versionName: String): File? {
        val file = File(File(appContext.cacheDir, "updates"), "DyPlus-$versionName.apk")
        return if (file.exists() && isValidApkFile(file)) file else null
    }

    private fun isValidApkFile(file: File): Boolean {
        if (!file.exists() || file.length() < 128 * 1024L) return false
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(2)
                input.read(header) == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
            }
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "AppUpdater"
        private const val USER_AGENT = "DyPlus-Android-Updater"
        const val GITHUB_OWNER = "angusdevgo"
        const val GITHUB_REPO = "DyPlus"
        const val GITHUB_REPO_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"
        const val GITHUB_RELEASES_URL = "$GITHUB_REPO_URL/releases"

        fun normalizeVersion(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')

        fun isNewerVersion(remote: String, current: String): Boolean {
            val rParts = normalizeVersion(remote).split('.').map { it.toIntOrNull() ?: 0 }
            val cParts = normalizeVersion(current).split('.').map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        fun parseChangelogItems(body: String): List<String> {
            if (body.isBlank()) return listOf("包含功能优化与体验改进")
            val cleaned = body.lines()
                .map { it.trim() }
                .filter { line ->
                    line.isNotBlank() &&
                        !line.startsWith("#") &&
                        !line.startsWith("---") &&
                        !line.startsWith(">") &&
                        !line.startsWith("```")
                }
                .map { line ->
                    line.removePrefix("- ")
                        .removePrefix("* ")
                        .removePrefix("• ")
                        .replace(Regex("""^\d+\.\s+"""), "")
                        .replace("**", "")
                        .replace("`", "")
                        .trim()
                }
                .filter { it.isNotBlank() }
            return if (cleaned.isNotEmpty()) cleaned else listOf(body.trim())
        }
    }
}
