package com.xjtu.toolbox.ui.glass

import com.xjtu.toolbox.settings.SettingsStore
import io.github.dzhz.ui.glass.glassBarSupported

/** 界面风格设置（`SettingsStore.navBarStyle`）是不是玻璃。认不出的值、画不出玻璃的平台（没有显卡加速）都按经典。 */
fun isGlassStyle(navBarStyle: String): Boolean = navBarStyle == SettingsStore.NAV_STYLE_FLOATING && glassBarSupported
