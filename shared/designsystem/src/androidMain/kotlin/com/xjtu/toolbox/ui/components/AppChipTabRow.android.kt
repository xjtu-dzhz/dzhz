package com.xjtu.toolbox.ui.components

import com.xjtu.toolbox.ui.glass.androidBackdrop
import com.xjtu.toolbox.ui.glass.coui.couiEffectsSupported
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.xjtu.toolbox.ui.glass.coui.ChipTabRow
import com.xjtu.toolbox.ui.glass.coui.CouiChipTabItem
import com.xjtu.toolbox.ui.glass.coui.LocalCouiToolbarBackdrop
import com.xjtu.toolbox.ui.glass.coui.couiBackdrop
import com.xjtu.toolbox.ui.glass.coui.rememberCouiBackdrop
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme

@Composable
internal actual fun <K : Any> PlatformChipTabRow(
    options: List<K>,
    selected: K,
    onSelect: (K) -> Unit,
    label: (K) -> String,
    containerColor: Color,
    modifier: Modifier,
    reselectable: Boolean,
    multi: Set<K>?,
) {
    if (!couiEffectsSupported) return FilterChipRow(options, selected, onSelect, label, modifier, multi)
    val labels = options.map(label)
    val items = remember(options, labels) { options.zip(labels) { key, text -> CouiChipTabItem(key, text) } }
    // 顶栏里采顶栏那层模糊；页面里自己垫一条底色——不采整页，页面采样源里也录着这排胶囊自己。
    // 有壁纸时底色是透明的（#847，不再挡住全局背景），玻璃要盖住的底由壁纸采样源当父源垫进来，
    // 不然透明的采样层盖不住底下的正文，字会清清楚楚透上来
    val toolbar = LocalCouiToolbarBackdrop.current
    val wallpaper = LocalWallpaperBackdrop.current
    val own = if (toolbar == null) rememberCouiBackdrop(parent = wallpaper.androidBackdrop()) else null
    Box(modifier) {
        if (own != null) Box(Modifier.matchParentSize().couiBackdrop(own).background(containerColor))
        ChipTabRow(
            modifier = Modifier.fillMaxWidth(),
            items = items,
            selectedKey = selected,
            onSelectedKeyChange = { key -> options.firstOrNull { it == key }?.let(onSelect) },
            backdrop = toolbar ?: own!!,
            dark = LocalIsDarkTheme.current,
            reselectable = reselectable,
            selectedKeys = multi,
        )
    }
}
