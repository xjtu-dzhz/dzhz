package com.xjtu.toolbox.zyxf

import androidx.compose.runtime.Composable

/** 学辅资料的预览在各端怎么做：手机在 WebView 里渲染，桌面应用内看图与文本、其余交给系统程序。 */
interface ZyxfPreviewHost {

    /** 点这个文件走预览（true）还是直接下载（false）。 */
    fun canPreview(entry: ZyxfApi.Entry): Boolean

    /** 窄屏的预览弹层；[file] 为 null 时收起。 */
    @Composable
    fun Sheet(
        file: ZyxfApi.Entry?,
        onDismiss: () -> Unit,
        onDownload: (ZyxfApi.Entry) -> Unit,
        downloadState: (ZyxfApi.Entry) -> String?,
        locateDownload: (ZyxfApi.Entry) -> (() -> Unit)?,
    )

    /** 宽屏右栏里直接嵌着的预览。 */
    @Composable
    fun Pane(
        file: ZyxfApi.Entry,
        onBack: () -> Unit,
        onDownload: () -> Unit,
        downloadState: String?,
        onLocateDownload: (() -> Unit)?,
    )
}
