package com.angus.dylite.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angus.dylite.R
import com.angus.dylite.core.auth.AuthRepository
import com.angus.dylite.core.auth.CodecPreference
import com.angus.dylite.core.auth.DoubleTapAction
import com.angus.dylite.core.auth.QualityPreference
import com.angus.dylite.core.auth.ThemeMode
import com.angus.dylite.core.auth.UserSettings
import com.angus.dylite.core.updater.AppUpdater
import com.angus.dylite.core.updater.UpdateDownloadState
import com.angus.dylite.ui.feed.formatSpeed
import com.angus.dylite.ui.theme.GlassCard
import com.angus.dylite.ui.theme.LocalBloomTokens
import com.angus.dylite.ui.theme.Md3Motion
import com.angus.dylite.ui.updater.MirrorPickerDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class SettingsPage(val title: String) {
    ROOT("设置"),
    PLAYBACK("播放与画质"),
    APPEARANCE("外观与显示"),
    ACCOUNT("账号与凭证"),
    ABOUT("关于 DyPlus"),
}

@Composable
fun SettingsScreen(
    authRepository: AuthRepository,
    appUpdater: AppUpdater,
    onOpenWebLogin: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val settings by authRepository.settings.collectAsState()
    val isLoggedIn by authRepository.isLoggedIn.collectAsState()
    val cookie by authRepository.cookie.collectAsState()
    val updateState by appUpdater.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentPage by remember { mutableStateOf(SettingsPage.ROOT) }
    var cacheSizeBytes by remember { mutableLongStateOf(0L) }
    var clearingCache by remember { mutableStateOf(false) }

    fun refreshCacheSize() {
        scope.launch {
            cacheSizeBytes = withContext(Dispatchers.IO) { computeTotalCacheSize(context) }
        }
    }

    LaunchedEffect(currentPage) {
        if (currentPage == SettingsPage.ROOT) {
            refreshCacheSize()
        }
    }

    BackHandler(enabled = currentPage != SettingsPage.ROOT) {
        currentPage = SettingsPage.ROOT
    }

    AnimatedContent(
        targetState = currentPage,
        transitionSpec = { Md3Motion.sharedAxisX(forward = targetState != SettingsPage.ROOT) },
        label = "settings_nav",
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        when (page) {
            SettingsPage.ROOT -> SettingsRootPage(
                settings = settings,
                isLoggedIn = isLoggedIn,
                cacheSizeBytes = cacheSizeBytes,
                clearingCache = clearingCache,
                aboutSubtitle = updateState.availableRelease?.let { "发现新版本 v${it.versionName} · 点击查看更新" }
                    ?: "v${updateState.currentVersion} · 开源仓库与版本更新",
                onClearCache = {
                    if (!clearingCache) {
                        clearingCache = true
                        scope.launch {
                            withContext(Dispatchers.IO) { clearAppCache(context) }
                            cacheSizeBytes = withContext(Dispatchers.IO) { computeTotalCacheSize(context) }
                            clearingCache = false
                            Toast.makeText(context, "已清理视频与图片缓存", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onNavigate = { currentPage = it },
                onOpenWebLogin = onOpenWebLogin,
                onBack = onBack,
            )
            SettingsPage.PLAYBACK -> PlaybackSettingsSubPage(
                settings = settings,
                authRepository = authRepository,
                onBack = { currentPage = SettingsPage.ROOT },
            )
            SettingsPage.APPEARANCE -> AppearanceSettingsSubPage(
                settings = settings,
                authRepository = authRepository,
                onBack = { currentPage = SettingsPage.ROOT },
            )
            SettingsPage.ACCOUNT -> AccountSettingsSubPage(
                isLoggedIn = isLoggedIn,
                cookie = cookie,
                authRepository = authRepository,
                onOpenWebLogin = onOpenWebLogin,
                onBack = { currentPage = SettingsPage.ROOT },
            )
            SettingsPage.ABOUT -> AboutSettingsSubPage(
                appUpdater = appUpdater,
                onBack = { currentPage = SettingsPage.ROOT },
            )
        }
    }
}

@Composable
private fun SettingsRootPage(
    settings: UserSettings,
    isLoggedIn: Boolean,
    cacheSizeBytes: Long,
    clearingCache: Boolean,
    aboutSubtitle: String,
    onClearCache: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
    onOpenWebLogin: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val tokens = LocalBloomTokens.current
    val accent = MaterialTheme.colorScheme.primary

    val qualityShort = when (settings.quality) {
        QualityPreference.MAX -> "最高画质"
        QualityPreference.P1080 -> "1080P"
        QualityPreference.P720 -> "720P"
    }
    val codecShort = when (settings.codec) {
        CodecPreference.AUTO -> "自动"
        CodecPreference.H265 -> "HEVC"
        CodecPreference.H264 -> "H.264"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = tokens.textPrimary,
                    )
                }
            }
            Text(
                text = "设置",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = tokens.textPrimary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        // Compact account status summary card
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (isLoggedIn) onNavigate(SettingsPage.ACCOUNT) else onOpenWebLogin()
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isLoggedIn) "账号已登录" else "访客模式",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (isLoggedIn) "桌面高清线路生效中 · 点击管理凭证与备份" else "点击登录解锁喜欢、作品、关注与弹幕",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = tokens.textSecondary.copy(alpha = 0.7f),
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("常用偏好")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                SettingsEntryRow(
                    icon = Icons.Default.PlayCircleOutline,
                    title = "播放与画质",
                    subtitle = "$qualityShort · $codecShort · 长按 ${formatSpeed(settings.longPressSpeed)}",
                    onClick = { onNavigate(SettingsPage.PLAYBACK) },
                )
                GlassDivider()
                SettingsEntryRow(
                    icon = Icons.Default.Palette,
                    title = "外观与显示",
                    subtitle = "${settings.themeMode.label} · 控件透明度 ${(settings.rightRailOpacity * 100).toInt()}%",
                    onClick = { onNavigate(SettingsPage.APPEARANCE) },
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("数据与系统")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                SettingsEntryRow(
                    icon = Icons.Default.Key,
                    title = "账号与凭证",
                    subtitle = if (isLoggedIn) "凭证复制、本地备份、导入与切换账号" else "网页登录、粘贴导入或从备份恢复",
                    onClick = { onNavigate(SettingsPage.ACCOUNT) },
                )
                GlassDivider()
                SettingsEntryRow(
                    icon = Icons.Default.CleaningServices,
                    title = "清理缓存",
                    subtitle = if (clearingCache) "正在清理视频与图片缓存…" else "当前占用 ${formatBytes(cacheSizeBytes)}，点击立即清理",
                    onClick = onClearCache,
                )
                GlassDivider()
                SettingsEntryRow(
                    icon = Icons.Default.Info,
                    title = "关于 DyPlus",
                    subtitle = aboutSubtitle,
                    onClick = { onNavigate(SettingsPage.ABOUT) },
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PlaybackSettingsSubPage(
    settings: UserSettings,
    authRepository: AuthRepository,
    onBack: () -> Unit,
) {
    var showQualityDialog by remember { mutableStateOf(false) }
    var showCodecDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }

    SubPageScaffold(title = "播放与画质", onBack = onBack) {
        SectionHeader("画质与解码")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("默认画质") },
                    supportingContent = { Text(settings.quality.label) },
                    trailingContent = { TrailingChevron() },
                    modifier = Modifier.clickable { showQualityDialog = true },
                )
                GlassDivider()
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("视频编码") },
                    supportingContent = { Text(settings.codec.label) },
                    trailingContent = { TrailingChevron() },
                    modifier = Modifier.clickable { showCodecDialog = true },
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("播放操控")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("长按右侧加速倍数") },
                    supportingContent = { Text("当前 ${formatSpeed(settings.longPressSpeed)}（长按屏幕右半边触发）") },
                    trailingContent = { TrailingChevron() },
                    modifier = Modifier.clickable { showSpeedDialog = true },
                )
                GlassDivider()
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("启动进首页默认静音") },
                    supportingContent = { Text("开启后冷启动默认静音，点右下角图标恢复声音") },
                    trailingContent = {
                        Switch(
                            checked = settings.startMuted,
                            onCheckedChange = { enabled ->
                                authRepository.updateSettings { it.copy(startMuted = enabled) }
                            },
                        )
                    },
                )
                GlassDivider()
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("播完自动连播下一条") },
                    supportingContent = { Text("关闭时单条视频循环播放") },
                    trailingContent = {
                        Switch(
                            checked = settings.autoPlayNext,
                            onCheckedChange = { enabled ->
                                authRepository.updateSettings { it.copy(autoPlayNext = enabled) }
                            },
                        )
                    },
                )
            }
        }
    }

    if (showQualityDialog) {
        SingleChoiceDialog(
            title = "默认画质",
            options = QualityPreference.entries.map { it to it.label },
            selected = settings.quality,
            onSelect = { q ->
                authRepository.updateSettings { it.copy(quality = q) }
                showQualityDialog = false
            },
            onDismiss = { showQualityDialog = false },
        )
    }
    if (showCodecDialog) {
        SingleChoiceDialog(
            title = "视频编码",
            options = CodecPreference.entries.map { it to it.label },
            selected = settings.codec,
            onSelect = { c ->
                authRepository.updateSettings { it.copy(codec = c) }
                showCodecDialog = false
            },
            onDismiss = { showCodecDialog = false },
        )
    }
    if (showSpeedDialog) {
        SingleChoiceDialog(
            title = "长按右侧加速倍数",
            options = listOf(1.5f to "1.5x", 2.0f to "2.0x（推荐）", 2.5f to "2.5x", 3.0f to "3.0x"),
            selected = settings.longPressSpeed,
            onSelect = { sp ->
                authRepository.updateSettings { it.copy(longPressSpeed = sp) }
                showSpeedDialog = false
            },
            onDismiss = { showSpeedDialog = false },
        )
    }
}

@Composable
private fun AppearanceSettingsSubPage(
    settings: UserSettings,
    authRepository: AuthRepository,
    onBack: () -> Unit,
) {
    var showThemeDialog by remember { mutableStateOf(false) }

    SubPageScaffold(title = "外观与显示", onBack = onBack) {
        SectionHeader("主题")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("主题模式") },
                supportingContent = { Text(settings.themeMode.label) },
                trailingContent = { TrailingChevron() },
                modifier = Modifier.clickable { showThemeDialog = true },
            )
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("播放界面控件")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            val tokens = LocalBloomTokens.current
            val percent = (settings.rightRailOpacity * 100).toInt()
            Column {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("显示右侧收藏按钮") },
                    supportingContent = { Text("关闭后隐藏播放页右侧栏的收藏图标") },
                    trailingContent = {
                        Switch(
                            checked = settings.showCollectButton,
                            onCheckedChange = { enabled ->
                                authRepository.updateSettings { it.copy(showCollectButton = enabled) }
                            },
                        )
                    },
                )
                GlassDivider()
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "右侧控制栏透明度",
                            style = MaterialTheme.typography.bodyLarge,
                            color = tokens.textPrimary,
                        )
                        Text(
                            text = "$percent%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "调节右侧头像、点赞、评论、收藏与静音按钮的整体不透明度",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Slider(
                        value = settings.rightRailOpacity,
                        onValueChange = { v ->
                            authRepository.updateSettings { it.copy(rightRailOpacity = v.coerceIn(0.25f, 1.0f)) }
                        },
                        valueRange = 0.25f..1.0f,
                    )
                }
            }
        }
    }

    if (showThemeDialog) {
        SingleChoiceDialog(
            title = "主题模式",
            options = ThemeMode.entries.map { it to it.label },
            selected = settings.themeMode,
            onSelect = { t ->
                authRepository.updateSettings { it.copy(themeMode = t) }
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false },
        )
    }
}

@Composable
private fun AccountSettingsSubPage(
    isLoggedIn: Boolean,
    cookie: String,
    authRepository: AuthRepository,
    onOpenWebLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var hasLocalBackup by remember { mutableStateOf(authRepository.hasDownloadsBackup(context)) }

    SubPageScaffold(title = "账号与凭证", onBack = onBack) {
        SectionHeader("账号状态")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(if (isLoggedIn) "账号已登录" else "未登录（访客模式）") },
                    supportingContent = {
                        Text(
                            if (isLoggedIn) "桌面高清线路生效中，支持同步喜欢、作品与关注"
                            else "访客可看推荐流，登录后同步个人数据"
                        )
                    },
                    trailingContent = {
                        TextButton(onClick = onOpenWebLogin) {
                            Text(if (isLoggedIn) "切换账号" else "立即登录")
                        }
                    },
                )
                if (isLoggedIn) {
                    GlassDivider()
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text("退出登录", color = MaterialTheme.colorScheme.error)
                        },
                        supportingContent = { Text("清除本地登录凭证，切换为访客浏览") },
                        modifier = Modifier.clickable { showLogoutConfirm = true },
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("凭证管理")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                if (isLoggedIn && cookie.isNotBlank()) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("复制登录凭证") },
                        supportingContent = { Text("复制 Cookie 到剪贴板，便于跨设备使用") },
                        modifier = Modifier.clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("dylite_cookie", cookie))
                            Toast.makeText(context, "已复制登录凭证到剪贴板", Toast.LENGTH_SHORT).show()
                        },
                    )
                    GlassDivider()
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("备份凭证到手机") },
                        supportingContent = {
                            Text(
                                if (hasLocalBackup) "已存在本地备份，点击覆盖更新"
                                else "保存至下载目录，重装应用后可一键恢复"
                            )
                        },
                        modifier = Modifier.clickable {
                            authRepository.exportCookieToDownloads(context)
                                .onSuccess {
                                    hasLocalBackup = true
                                    Toast.makeText(context, "已备份至 Download/DyLite", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, err.message ?: "备份失败", Toast.LENGTH_SHORT).show()
                                }
                        },
                    )
                    GlassDivider()
                }
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("粘贴导入凭证") },
                    supportingContent = { Text("手动粘贴 Cookie 字符串，立即覆盖并生效") },
                    modifier = Modifier.clickable {
                        importText = ""
                        showImportDialog = true
                    },
                )
                GlassDivider()
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("从本地备份恢复") },
                    supportingContent = {
                        Text(
                            if (hasLocalBackup) "检测到手机备份，点击一键恢复登录状态"
                            else "尚未在手机下载目录检测到备份文件"
                        )
                    },
                    modifier = Modifier.clickable {
                        authRepository.importCookieFromDownloads(context)
                            .onSuccess { hasLogin ->
                                hasLocalBackup = true
                                Toast.makeText(
                                    context,
                                    if (hasLogin) "已从本地备份恢复登录" else "已导入备份（未包含有效登录态）",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            .onFailure { err ->
                                hasLocalBackup = authRepository.hasDownloadsBackup(context)
                                Toast.makeText(context, err.message ?: "恢复失败", Toast.LENGTH_SHORT).show()
                            }
                    },
                )
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("粘贴导入凭证") },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    placeholder = { Text("粘贴完整 Cookie 内容…") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = importText.trim()
                    if (trimmed.isNotEmpty()) {
                        authRepository.mergeCookieString(trimmed, overwrite = true)
                        Toast.makeText(context, "凭证已导入并生效", Toast.LENGTH_SHORT).show()
                    }
                    showImportDialog = false
                }) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("取消") }
            },
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("确认退出登录？") },
            text = { Text("退出后将切换为访客模式；如已备份凭证到手机，后续可随时一键恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    authRepository.logout()
                    showLogoutConfirm = false
                    Toast.makeText(context, "已退出登录", Toast.LENGTH_SHORT).show()
                }) {
                    Text("退出", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun AboutSettingsSubPage(
    appUpdater: AppUpdater,
    onBack: () -> Unit,
) {
    val tokens = LocalBloomTokens.current
    val accent = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val updateState by appUpdater.uiState.collectAsState()
    var showMirrorPicker by remember { mutableStateOf(false) }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "无法打开链接：$url", Toast.LENGTH_SHORT).show()
        }
    }

    val versionName = updateState.currentVersion
    val updateStatusLabel = when {
        updateState.isChecking -> "正在检查…"
        updateState.downloadState is UpdateDownloadState.Downloading -> {
            val d = updateState.downloadState as UpdateDownloadState.Downloading
            val pct = if (d.totalBytes > 0L) ((d.downloadedBytes * 100L) / d.totalBytes).coerceIn(0L, 100L) else 0L
            "下载中 $pct%"
        }
        updateState.downloadState is UpdateDownloadState.ReadyToInstall -> "已下载 · 点击安装"
        updateState.availableRelease != null -> "发现新版本 v${updateState.availableRelease!!.versionName}"
        else -> "当前 v$versionName"
    }

    SubPageScaffold(title = "关于", onBack = onBack) {
        Spacer(Modifier.height(18.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                contentDescription = "DyPlus",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .border(0.8.dp, tokens.morandi.copy(alpha = 0.22f), RoundedCornerShape(22.dp)),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "DyPlus",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "v$versionName",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "纯净轻量的第三方抖音客户端",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary,
            )
        }

        Spacer(Modifier.height(26.dp))
        SectionHeader("版本与更新")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                AboutClickableRow(
                    label = "检查更新",
                    value = updateStatusLabel,
                    highlightValue = updateState.availableRelease != null,
                    showExternalIcon = false,
                    onClick = {
                        if (updateState.availableRelease != null && !updateState.isChecking) {
                            appUpdater.reopenDialogIfAvailable()
                        } else {
                            appUpdater.checkForUpdate(manual = true) { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
                GlassDivider()
                AboutClickableRow(
                    label = "下载加速节点",
                    value = updateState.selectedMirror.shortLabel,
                    highlightValue = false,
                    showExternalIcon = false,
                    onClick = { showMirrorPicker = true },
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("开源仓库")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                AboutClickableRow(
                    label = "GitHub 仓库",
                    value = "${AppUpdater.GITHUB_OWNER}/${AppUpdater.GITHUB_REPO}",
                    highlightValue = true,
                    showExternalIcon = true,
                    onClick = { openExternalUrl(AppUpdater.GITHUB_REPO_URL) },
                )
                GlassDivider()
                AboutClickableRow(
                    label = "版本发布",
                    value = "GitHub Releases",
                    highlightValue = false,
                    showExternalIcon = true,
                    onClick = { openExternalUrl(AppUpdater.GITHUB_RELEASES_URL) },
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("技术架构")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                AboutSpecRow("开发语言", "Kotlin")
                GlassDivider()
                AboutSpecRow("界面框架", "Jetpack Compose · Material 3")
                GlassDivider()
                AboutSpecRow("播放引擎", "Media3 ExoPlayer")
                GlassDivider()
                AboutSpecRow("接口对接", "Douyin Web API")
                GlassDivider()
                AboutSpecRow("画质支持", "4K / 1080P · HEVC / H.264")
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("应用信息")
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                AboutSpecRow("作者", "Angus")
                GlassDivider()
                AboutSpecRow("设计体系", "Bloom Grass × Apple Glass")
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = "仅作客户端体验与技术研究，所有内容均来自抖音网页端。",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textSecondary.copy(alpha = 0.65f),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
        )
        Spacer(Modifier.height(24.dp))
    }

    if (showMirrorPicker) {
        MirrorPickerDialog(
            selected = updateState.selectedMirror,
            onSelect = { mirror ->
                appUpdater.selectMirror(mirror)
                showMirrorPicker = false
                Toast.makeText(context, "已切换为 ${mirror.shortLabel}", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showMirrorPicker = false },
        )
    }
}

@Composable
private fun AboutClickableRow(
    label: String,
    value: String,
    highlightValue: Boolean,
    showExternalIcon: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalBloomTokens.current
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textSecondary,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (highlightValue) accent else tokens.textPrimary,
            )
            Icon(
                imageVector = if (showExternalIcon) Icons.AutoMirrored.Filled.OpenInNew else Icons.Default.ChevronRight,
                contentDescription = null,
                tint = tokens.textSecondary.copy(alpha = 0.65f),
                modifier = Modifier.size(if (showExternalIcon) 15.dp else 18.dp),
            )
        }
    }
}

@Composable
private fun AboutSpecRow(label: String, value: String) {
    val tokens = LocalBloomTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = tokens.textPrimary,
        )
    }
}

@Composable
private fun SubPageScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val tokens = LocalBloomTokens.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = tokens.textPrimary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tokens.textPrimary,
            )
        }
        Spacer(Modifier.height(4.dp))
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsEntryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val tokens = LocalBloomTokens.current
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(19.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = tokens.textPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TrailingChevron()
    }
}

@Composable
private fun TrailingChevron() {
    val tokens = LocalBloomTokens.current
    Icon(
        imageVector = Icons.Default.ChevronRight,
        contentDescription = null,
        tint = tokens.textSecondary.copy(alpha = 0.65f),
        modifier = Modifier.size(20.dp),
    )
}

@Composable
private fun GlassDivider() {
    val tokens = LocalBloomTokens.current
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = tokens.morandi.copy(alpha = 0.14f),
    )
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
    )
}

@Composable
private fun <T> SingleChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(label) },
                        leadingContent = {
                            RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

private fun computeTotalCacheSize(context: Context): Long {
    return computeDirSize(context.cacheDir) +
        computeDirSize(context.codeCacheDir) +
        computeDirSize(context.externalCacheDir)
}

private fun computeDirSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    val stack = ArrayDeque<File>()
    stack.add(dir)
    while (stack.isNotEmpty()) {
        val current = stack.removeLast()
        val children = current.listFiles() ?: continue
        for (f in children) {
            if (f.isDirectory) stack.add(f) else total += f.length()
        }
    }
    return total
}

private fun clearAppCache(context: Context) {
    com.angus.dylite.core.player.VideoPlayerFactory.clearVideoCache(context)
    runCatching {
        coil3.SingletonImageLoader.get(context).diskCache?.clear()
        coil3.SingletonImageLoader.get(context).memoryCache?.clear()
    }
    context.cacheDir?.listFiles()?.forEach { child ->
        // Keep SimpleCache's live journal dir intact; evict all other temp/WebView caches cleanly
        if (child.name != "video_lru_cache" && child.name != "image_cache") {
            runCatching { child.deleteRecursively() }
        }
    }
    context.codeCacheDir?.listFiles()?.forEach { child ->
        runCatching { child.deleteRecursively() }
    }
    context.externalCacheDir?.listFiles()?.forEach { child ->
        runCatching { child.deleteRecursively() }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format("%.0f KB", bytes / 1024.0)
    else -> "0 KB"
}
