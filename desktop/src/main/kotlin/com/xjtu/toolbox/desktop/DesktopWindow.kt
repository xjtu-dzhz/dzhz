package com.xjtu.toolbox.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.sun.jna.Function
import com.xjtu.toolbox.platform.Log
import java.awt.GraphicsEnvironment
import java.awt.Rectangle

internal const val MIN_WINDOW_WIDTH = 360
internal const val MIN_WINDOW_HEIGHT = 520

/** 屏幕除去任务栏、菜单栏后的可用区域。 */
internal fun usableScreen(): Rectangle? =
    runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()

/** 默认横着打开，宽度够用侧边导航的宽屏布局；不超过屏幕可用区域（768p、高缩放的屏上会把底部挤出屏幕）。 */
internal fun initialWindowSize(usable: Rectangle?): DpSize {
    val width = usable?.width?.minus(16)?.coerceIn(MIN_WINDOW_WIDTH, 1080) ?: 1080
    val height = usable?.height?.minus(16)?.coerceIn(MIN_WINDOW_HEIGHT, 760) ?: 760
    return DpSize(width.dp, height.dp)
}

/**
 * 当前是不是 Hyprland、sway 这类不给窗口套标题栏的 Linux 桌面。
 *
 * AWT 会等窗口管理器套上标题栏再认窗口的新大小。这些桌面从不套，内容就一直停在刚打开时的尺寸，多出来的地方是黑的。
 */
internal fun isFramelessLinuxDesktop(env: Map<String, String>): Boolean {
    if (listOf("HYPRLAND_INSTANCE_SIGNATURE", "SWAYSOCK", "NIRI_SOCKET").any { !env[it].isNullOrEmpty() }) return true
    val names = env["XDG_CURRENT_DESKTOP"].orEmpty().lowercase().split(':')
    return names.any { it in FRAMELESS_DESKTOPS }
}

private val FRAMELESS_DESKTOPS = setOf("hyprland", "sway", "niri", "river", "dwm", "dwl", "bspwm", "xmonad", "awesome", "qtile")

/** 告诉 AWT 这个桌面不套标题栏。AWT 直接读进程的环境变量，只能在它初始化之前改。 */
internal fun prepareLinuxWindowing() {
    if (!System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true)) return
    if (!isFramelessLinuxDesktop(System.getenv())) return
    runCatching { Function.getFunction("c", "setenv").invokeInt(arrayOf<Any>("_JAVA_AWT_WM_NONREPARENTING", "1", 0)) }
        .onFailure { Log.w("DesktopWindow", "没能设置平铺桌面的窗口参数", it) } // l10n-ignore
}
