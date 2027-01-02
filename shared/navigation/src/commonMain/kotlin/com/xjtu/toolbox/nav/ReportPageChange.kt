package com.xjtu.toolbox.nav

import androidx.compose.runtime.staticCompositionLocalOf
import com.xjtu.toolbox.error.SchoolPage

/** 壳接的「反馈这个页面可能已改版」口子：把功能和步骤填进反馈页再过去；第二个参数补充是哪几个来源。没接的端读到 null。 */
val LocalReportPageChange = staticCompositionLocalOf<((SchoolPage, String) -> Unit)?> { null }
