package com.xjtu.toolbox.ui.glass

import com.xjtu.toolbox.settings.SettingsStore
import io.github.dzhz.ui.glass.glassBarSupported
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class NavBarStyleTest {
    @Test
    fun `玻璃只在画得出来的平台上生效`() {
        assertEquals(glassBarSupported, isGlassStyle(SettingsStore.NAV_STYLE_FLOATING))
        assertFalse(isGlassStyle(SettingsStore.NAV_STYLE_CLASSIC))
    }

    @Test
    fun `认不出的值按经典`() {
        assertFalse(isGlassStyle(""))
        assertFalse(isGlassStyle("浮空"))
    }
}
