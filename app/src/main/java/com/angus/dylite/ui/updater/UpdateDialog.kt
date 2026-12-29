package com.angus.dylite.ui.updater

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.angus.dylite.core.updater.AppUpdateUiState
import com.angus.dylite.core.updater.ReleaseInfo
import com.angus.dylite.core.updater.UpdateDownloadState
import com.angus.dylite.core.updater.UpdateMirror
import com.angus.dylite.ui.theme.ScallopedCookieShape

private val DialogCardBg = Color(0xFF242122)
private val DialogSurfaceBg = Color(0xFF312E2F)
private val DialogSecondaryBtnBg = Color(0xFF3A3637)
private val DialogBadgeBg = Color(0xFF2A4A3A)
private val DialogAccentSoft = Color(0xFF81E6B2)
private val DialogActionBg = Color(0xFF1E7E53)

@Composable
fun UpdateDialog(
    state: AppUpdateUiState,
    release: ReleaseInfo,
    onSelectMirror: (UpdateMirror) -> Unit,
    onStartUpdate: () -> Unit,
    onInstallReady: () -> Unit,
    onDismissLater: () -> Unit,
    onHideKeepDownloading: () -> Unit,
) {
    var showMirrorPicker by remember { mutableStateOf(false) }
    val downloadState = state.downloadState
    val isDownloading = downloadState is UpdateDownloadState.Downloading
    val isReady = downloadState is UpdateDownloadState.ReadyToInstall

    Dialog(
        onDismissRequest = {
            if (isDownloading) onHideKeepDownloading() else onDismissLater()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = !isDownloading,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .clip(RoundedCornerShape(28.dp))
                .background(DialogCardBg)
                .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(28.dp))
                .padding(horizontal = 22.dp, vertical = 22.dp),
        ) {
            // Header: Scalloped cookie badge + "发现新版本"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(ScallopedCookieShape(lobes = 10, amplitudeFraction = 0.085f))
                        .background(DialogBadgeBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Update,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(23.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    text = "发现新版本",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Spacer(Modifier.height(18.dp))

            // Version comparison pill: old (strikethrough) -> new (accent)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(DialogSurfaceBg)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "v${state.currentVersion}",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 15.sp,
                    textDecoration = TextDecoration.LineThrough,
                )
                Spacer(Modifier.width(12.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "V${release.versionName}",
                    color = DialogAccentSoft,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (release.apkSizeBytes > 0L) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = formatFileSize(release.apkSizeBytes),
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 12.sp,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Scrollable bulleted changelog list
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                release.changelogItems.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(DialogAccentSoft),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = item,
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 14.5.sp,
                            lineHeight = 21.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Compact mirror selector row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DialogSurfaceBg.copy(alpha = 0.75f))
                    .clickable(enabled = !isDownloading) { showMirrorPicker = true }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = DialogAccentSoft,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "加速节点",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.5.sp,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = state.selectedMirror.shortLabel,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isDownloading) {
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // Live download status / error banner
            when (downloadState) {
                is UpdateDownloadState.Downloading -> {
                    Spacer(Modifier.height(12.dp))
                    val progress = if (downloadState.totalBytes > 0L) {
                        (downloadState.downloadedBytes.toFloat() / downloadState.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    if (downloadState.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = DialogAccentSoft,
                            trackColor = Color.White.copy(alpha = 0.12f),
                            strokeCap = StrokeCap.Round,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = DialogAccentSoft,
                            trackColor = Color.White.copy(alpha = 0.12f),
                            strokeCap = StrokeCap.Round,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${downloadState.mirrorLabel} · ${formatFileSize(downloadState.downloadedBytes)}" +
                                if (downloadState.totalBytes > 0L) " / ${formatFileSize(downloadState.totalBytes)}" else "",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 11.5.sp,
                        )
                        if (downloadState.speedBytesPerSec > 0L) {
                            Text(
                                text = "${formatFileSize(downloadState.speedBytesPerSec)}/s",
                                color = DialogAccentSoft,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                is UpdateDownloadState.ReadyToInstall -> {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "安装包已就绪（${downloadState.mirrorLabel}），点击下方立即安装",
                        color = DialogAccentSoft,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                is UpdateDownloadState.Error -> {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = downloadState.message,
                        color = Color(0xFFFF8A80),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
                UpdateDownloadState.Idle -> Unit
            }

            Spacer(Modifier.height(12.dp))

            // Footer helper hint (matching reference screenshot)
            Text(
                text = "下载期间可以继续使用应用，完成后系统可能弹出安装确认，请点击继续",
                color = Color.White.copy(alpha = 0.56f),
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )

            Spacer(Modifier.height(18.dp))

            // Bottom right-aligned action buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        if (isDownloading) onHideKeepDownloading() else onDismissLater()
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DialogSecondaryBtnBg,
                        contentColor = Color.White.copy(alpha = 0.88f),
                    ),
                    modifier = Modifier.height(44.dp),
                ) {
                    Text(
                        text = if (isDownloading) "后台下载" else "暂不更新",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                Spacer(Modifier.width(12.dp))

                val primaryLabel = when (downloadState) {
                    is UpdateDownloadState.Downloading -> {
                        val pct = if (downloadState.totalBytes > 0L) {
                            ((downloadState.downloadedBytes * 100L) / downloadState.totalBytes).coerceIn(0L, 100L)
                        } else {
                            0L
                        }
                        if (pct > 0L) "下载中 $pct%" else "连接中…"
                    }
                    is UpdateDownloadState.ReadyToInstall -> "立即安装"
                    is UpdateDownloadState.Error -> "重试更新"
                    UpdateDownloadState.Idle -> "立即更新"
                }

                Button(
                    onClick = {
                        when {
                            isReady -> onInstallReady()
                            !isDownloading -> onStartUpdate()
                        }
                    },
                    enabled = !isDownloading,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DialogActionBg,
                        contentColor = Color.White,
                        disabledContainerColor = DialogActionBg.copy(alpha = 0.55f),
                        disabledContentColor = Color.White.copy(alpha = 0.85f),
                    ),
                    modifier = Modifier.height(44.dp),
                ) {
                    Text(
                        text = primaryLabel,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    if (showMirrorPicker) {
        MirrorPickerDialog(
            selected = state.selectedMirror,
            onSelect = { mirror ->
                onSelectMirror(mirror)
                showMirrorPicker = false
            },
            onDismiss = { showMirrorPicker = false },
        )
    }
}

@Composable
fun MirrorPickerDialog(
    selected: UpdateMirror,
    onSelect: (UpdateMirror) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择更新加速节点") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                UpdateMirror.entries.forEach { mirror ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(mirror) }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = mirror == selected,
                            onClick = { onSelect(mirror) },
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mirror.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = mirror.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format("%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format("%.1f MB", mb)
}
