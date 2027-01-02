package com.xjtu.toolbox.sports

import androidx.compose.ui.geometry.Rect

/** 运动打卡内嵌页与宿主之间的主题颜色快照。 */
data class SportsRunThemeColors(
    val bgArgb: Int,
    val fgArgb: Int,
    val primaryArgb: Int,
    val dark: Boolean,
)

/** 运动打卡内嵌页控制器契约（由宿主实现）。 */
interface MobileSportsRunController {
    val running: Boolean
    val failure: String?
    val pendingLeave: (() -> Unit)?
    val attempt: Int
    var bounds: Rect
    var darkCover: Boolean
    var bgLocationBridge: Boolean

    suspend fun show(): Boolean
    /** 正在跑，或暂停了还没结束；[running] 只说明开着跑步那一页。 */
    suspend fun ongoing(): Boolean
    fun updateArea(dark: Boolean)
    fun syncPageScript()
    fun guardedBack()
    fun retry()
    fun dismissLeave()
    fun confirmLeave()
    fun leave()
}
