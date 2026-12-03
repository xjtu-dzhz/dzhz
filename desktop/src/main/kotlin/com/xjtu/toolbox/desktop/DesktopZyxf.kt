package com.xjtu.toolbox.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.desktop.media.openWithSystemProgram
import com.xjtu.toolbox.platform.decodeImageFull
import com.xjtu.toolbox.zyxf.DOWNLOADING
import com.xjtu.toolbox.zyxf.ZyxfApi
import com.xjtu.toolbox.zyxf.ZyxfBrowseHost
import com.xjtu.toolbox.zyxf.ZyxfBrowseScreen
import com.xjtu.toolbox.zyxf.ZyxfBrowseViewModel
import com.xjtu.toolbox.zyxf.ZyxfPreviewHost
import com.xjtu.toolbox.zyxf.ZyxfSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 学辅资料落进 `~/Downloads`（下载管理那一页直接扫这个目录）；同名不覆盖，往后加 ` (1)`。 */
internal class DesktopZyxfSaver(
    private val dir: () -> File = { File(System.getProperty("user.home") ?: ".", "Downloads") },
) : ZyxfSaver {

    override fun save(fileName: String, mimeType: String, write: (OutputStream) -> Long): String? = runCatching {
        val root = dir().apply { mkdirs() }
        // 先独占占住目标文件名：两个同名下载可能同时开工，只靠「存在性检查」会挑中同一个名字，
        // 后完成的一次把先完成的覆盖掉
        val target = reserveUniqueFile(root, fileName)
        // 占位文件也可能要在临时文件建不出来时清掉（空间 / inode 用尽时 createTempFile 会直接抛）
        var part: File? = null
        try {
            // 先写临时文件再改名：下载中断不会留下一个残缺的同名文件。
            // 临时名由 createTempFile 独占创建 —— 不能沿用 `<目标>.part`，那个名字可能已经是别人的下载
            part = File.createTempFile(".xjtu-download-", ".part", root)
            part.outputStream().use { write(it) }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            // 失败时把占位文件也带走，别留一个 0 字节的同名文件
            target.delete()
            throw e
        } finally {
            part?.delete()
        }
        target.absolutePath
    }.getOrNull()
}

/**
 * 独占创建一个不重名的目标文件：`a.pdf` 已存在就试 `a (1).pdf`、`a (2).pdf`……
 * 用 `createNewFile()` 占位（原子），并发保存也不会挑中同一个名字。
 */
internal fun reserveUniqueFile(dir: File, fileName: String): File {
    val name = fileName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "download" }
    val first = File(dir, name)
    if (first.createNewFile()) return first
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var n = 1
    while (true) {
        val candidate = File(dir, "$base ($n)$ext")
        if (candidate.createNewFile()) return candidate
        n++
    }
}

/** [dir] 下不重名的路径：`a.pdf` 已有就试 `a (1).pdf`、`a (2).pdf`……。 */
internal fun uniqueFile(dir: File, fileName: String): File {
    val name = fileName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "download" }
    var candidate = File(dir, name)
    if (!candidate.exists()) return candidate
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var n = 1
    while (candidate.exists()) candidate = File(dir, "$base ($n)$ext").also { n++ }
    return candidate
}

private object DesktopZyxfHost : ZyxfBrowseHost {
    override val saver: ZyxfSaver = DesktopZyxfSaver()

    /** 桌面没有系统分享面板：长按菜单不画「分享」，要发给别人就从下载目录里拿文件。 */
    override val share: ((ZyxfApi.Entry, String) -> Unit)? = null
}

/** 桌面的学辅页（dock 的「学辅」那一格）。 */
@Composable
internal fun DesktopZyxfPage(auth: DesktopAuth, bottomPadding: Dp) {
    val vm: ZyxfBrowseViewModel = viewModel(key = "zyxf") { ZyxfBrowseViewModel(DesktopZyxfHost) }
    ZyxfBrowseScreen(
        vm = vm,
        preview = DesktopZyxfPreview,
        cache = remember(auth.activeAccountId) { desktopAccountCache(auth.activeAccountId) },
        contentPadding = PaddingValues(bottom = bottomPadding),
    )
}

private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "gif", "bmp", "webp")

/** 图片读成图、纯文本读成字，其余（PDF、Office、压缩包）下载后交给系统程序——桌面没有 WebView 渲染 WebOffice。 */
internal object DesktopZyxfPreview : ZyxfPreviewHost {

    override fun canPreview(entry: ZyxfApi.Entry): Boolean = true

    @Composable
    override fun Sheet(
        file: ZyxfApi.Entry?,
        onDismiss: () -> Unit,
        onDownload: (ZyxfApi.Entry) -> Unit,
        downloadState: (ZyxfApi.Entry) -> String?,
        locateDownload: (ZyxfApi.Entry) -> (() -> Unit)?,
    ) {
        // 收起动画期间 file 已是 null，内容仍画刚才那份
        var last by remember { mutableStateOf<ZyxfApi.Entry?>(null) }
        if (file != null) last = file
        val shown = last
        OverlayBottomSheet(show = file != null, title = shown?.name.orEmpty(), onDismissRequest = onDismiss) {
            if (shown != null) {
                Box(Modifier.heightIn(max = 560.dp)) {
                    Pane(shown, onDismiss, { onDownload(shown) }, downloadState(shown), locateDownload(shown))
                }
            }
        }
    }

    @Composable
    override fun Pane(
        file: ZyxfApi.Entry,
        onBack: () -> Unit,
        onDownload: () -> Unit,
        downloadState: String?,
        onLocateDownload: (() -> Unit)?,
    ) {
        val ext = file.extNormalized
        val body by produceState<PreviewBody>(PreviewBody.Loading, file.id) {
            value = withContext(Dispatchers.IO) { loadBody(file, ext) }
        }
        val scope = rememberCoroutineScope()
        var opening by remember(file.id) { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(file.name, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
            Box(Modifier.weight(1f, fill = true).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when (val b = body) {
                    PreviewBody.Loading -> CircularProgressIndicator()
                    is PreviewBody.Picture -> Image(b.image, file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    is PreviewBody.Words -> SelectionContainer {
                        Text(
                            b.text,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        )
                    }
                    PreviewBody.External -> Text(
                        "这类文件要用本机的程序打开：点「下载并打开」，文件会存进下载目录。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    PreviewBody.Failed -> Text("没读出来，可以直接下载。", color = MiuixTheme.colorScheme.error)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(
                    text = if (downloadState == DOWNLOADING) "下载中…" else downloadState ?: "下载",
                    onClick = onDownload,
                    enabled = downloadState == null,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = if (opening) "打开中…" else "下载并打开",
                    onClick = {
                        opening = true
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                runCatching { ZyxfApi.download(DesktopZyxfSaver(), file.id) }.getOrNull()
                            }
                            opening = false
                            if (saved != null) openWithSystemProgram(saved.ref)
                            else com.xjtu.toolbox.platform.showBriefMessage("下载失败")
                        }
                    },
                    enabled = !opening,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }

    private sealed interface PreviewBody {
        data object Loading : PreviewBody
        data object External : PreviewBody
        data object Failed : PreviewBody
        class Picture(val image: ImageBitmap) : PreviewBody
        class Words(val text: String) : PreviewBody
    }

    private fun loadBody(file: ZyxfApi.Entry, ext: String): PreviewBody = when {
        ext in IMAGE_EXTS -> ZyxfApi.readBytes(file.id)?.second?.let(::decodeImageFull)
            ?.let { PreviewBody.Picture(it) } ?: PreviewBody.Failed
        file.readable -> ZyxfApi.readText(file)?.let { PreviewBody.Words(it) } ?: PreviewBody.Failed
        else -> PreviewBody.External
    }
}
