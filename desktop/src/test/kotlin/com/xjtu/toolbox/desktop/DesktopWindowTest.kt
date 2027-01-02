package com.xjtu.toolbox.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopWindowTest {
    @Test
    fun `默认横着打开，小屏不超出可用区域`() {
        assertEquals(DpSize(1080.dp, 760.dp), initialWindowSize(Rectangle(0, 0, 1920, 1040)))
        assertEquals(DpSize(1008.dp, 712.dp), initialWindowSize(Rectangle(0, 0, 1024, 728)))
        assertEquals(DpSize(1080.dp, 760.dp), initialWindowSize(null))
    }

    @Test
    fun `只在不套标题栏的桌面上改窗口参数`() {
        assertTrue(isFramelessLinuxDesktop(mapOf("XDG_CURRENT_DESKTOP" to "sway:wlroots")))
        assertTrue(isFramelessLinuxDesktop(mapOf("HYPRLAND_INSTANCE_SIGNATURE" to "abc")))
        assertFalse(isFramelessLinuxDesktop(mapOf("XDG_CURRENT_DESKTOP" to "ubuntu:GNOME")))
        assertFalse(isFramelessLinuxDesktop(mapOf("XDG_CURRENT_DESKTOP" to "KDE")))
        assertFalse(isFramelessLinuxDesktop(emptyMap()))
    }
}
