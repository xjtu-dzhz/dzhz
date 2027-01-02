package com.xjtu.toolbox.update

import io.github.dzhz.ui.controls.ButtonPhase
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.dzhz.ui.controls.PillButton
import com.xjtu.toolbox.ui.markdown.GithubMarkdown
import com.xjtu.toolbox.app.l10n.AppStrings
import com.xjtu.toolbox.settings.UpdateSheet

// ══════════════════════════════════════════
//  自动更新弹窗（启动时后台检查到新版本时弹出）
// ══════════════════════════════════════════

@Composable
fun AutoUpdateDialog(
    updateInfo: AppUpdateInfo,
    onDismiss: () -> Unit,
    /** 不给就按「发现新版本 / 预览版」；主应用里安装 Dev 应用时换成自己的标题。 */
    title: String? = null,
    dismissText: String = AppStrings.current.updateRemindLater,
) {
    val version = updateInfo.version
    val body = updateInfo.notes
    val downloadUrl = updateInfo.downloadUrl
    val releaseUrl = updateInfo.releaseUrl
    val channelLabel = updateInfo.channelLabel
    val isPreview = updateInfo.isPreview

    val show = remember { mutableStateOf(true) }
    val context = LocalContext.current
    // 下载不归弹窗管（见 [UpdateDownloads]）：收起后继续下，再打开看到的是当前进度
    val download = UpdateDownloads.state.collectAsState().value?.takeIf { it.info.samePackage(updateInfo) }
    val running = (download as? UpdateDownloads.State.Running)?.takeUnless { it.quiet }
    // 在这里等着下完、已经弹出安装的，弹窗跟着收起；没有安装权限时留着，回来还能点
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(running != null, download is UpdateDownloads.State.Ready) {
        if (running != null) waited = true
        else if (waited && download is UpdateDownloads.State.Ready && AppUpdater.canInstallPackages(context)) show.value = false
    }

    // 关掉统一是 show = false：演完滑出才调 onDismiss（调用方一收到就把这一层移出组合）。
    // 返回键、跟手返回、下拉、点外部都走这里
    UpdateSheet(
        show = show.value,
        onDismissRequest = { show.value = false },
        onClosed = onDismiss,
        title = title ?: when {
            updateInfo.prNumber > 0 -> AppStrings.current.updateFoundBuild(version)
            isPreview -> AppStrings.current.updateFoundPreview(version)
            else -> AppStrings.current.updateFoundVersion(version)
        },
        actions = {
            // PR 测试包要登录 GitHub 才能直接下；没登录就交给浏览器
            val isPr = updateInfo.prNumber > 0
            // 只有 PR 包才去读 GitHub 登录：普通更新不碰那份加密存储
            val github = if (isPr) com.xjtu.toolbox.community.SecureGithubSession.get().login.collectAsState().value else null
            if (isPr && github == null) {
                PillButton(
                    text = AppStrings.current.updateDownloadInBrowser,
                    onClick = {
                        com.xjtu.toolbox.update.PrBuild.open(context, releaseUrl)
                        show.value = false
                    },
                    primary = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    AppStrings.current.updateGithubBrowserHint,
                    style = DzhzTheme.type.note,
                    color = DzhzTheme.colors.muted,
                    modifier = Modifier.padding(top = 8.dp),
                )
            } else if (downloadUrl.isNotEmpty()) {
                if (running != null) {
                    PillButton(
                        AppStrings.current.updateDownloadingBtn, { }, Modifier.fillMaxWidth(), primary = true, phase = ButtonPhase.Busy, progress = { running.percent / 100f }, busyText = AppStrings.current.updateDownloadingPercent(running.percent),
                    )
                } else {
                    if (download is UpdateDownloads.State.Failed) {
                        Text(
                            download.message,
                            style = DzhzTheme.type.note,
                            color = DzhzTheme.colors.danger,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    PillButton(
                        // 已经下好的（含 Wi-Fi 下提前下好的）直接弹安装
                        onClick = { UpdateDownloads.start(context, updateInfo) },
                        primary = true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Download, null, Modifier.size(16.dp), tint = DzhzTheme.colors.onAccent)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when (download) {
                                is UpdateDownloads.State.Ready -> AppStrings.current.updateInstallNow
                                is UpdateDownloads.State.Failed -> AppStrings.current.updateResumeDownload
                                else -> AppStrings.current.updateDownloadAndInstall
                            },
                            color = DzhzTheme.colors.onAccent,
                        )
                    }
                }
            }

            // 直接下载被 GitHub 拒掉时还有一条路
            if (isPr && github != null && running == null) {
                Spacer(Modifier.height(8.dp))
                PillButton(
                    text = AppStrings.current.updateDownloadInBrowser,
                    onClick = {
                        com.xjtu.toolbox.update.PrBuild.open(context, releaseUrl)
                        show.value = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(8.dp))
            // 开始下载后这一行分成左右两颗，行数不变，弹窗不会跳
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                if (running != null) PillButton(
                    text = AppStrings.current.updateCancelDownload,
                    onClick = { waited = false; UpdateDownloads.cancel() },
                    modifier = Modifier.weight(1f),
                )
                PillButton(
                    text = if (running != null) AppStrings.current.updateDownloadInBg else dismissText,
                    onClick = { show.value = false },
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) {
        val published = updateInfo.publishedAtMillis.takeIf { it > 0 }?.let {
            java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        }
        val meta = listOfNotNull(
            channelLabel.takeIf { it.isNotBlank() }?.let { AppStrings.current.updateSource(it) },
            published?.let { AppStrings.current.updatePublishedAt(it) },
        )
        if (meta.isNotEmpty()) {
            Text(
                meta.joinToString(" · "),
                style = DzhzTheme.type.small,
                color = DzhzTheme.colors.muted
            )
            Spacer(Modifier.height(8.dp))
        }
        if (body.isNotBlank()) {
            GithubMarkdown(body, textStyle = DzhzTheme.type.small)
        }
    }
}
