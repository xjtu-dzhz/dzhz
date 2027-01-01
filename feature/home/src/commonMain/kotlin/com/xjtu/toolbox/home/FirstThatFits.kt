package com.xjtu.toolbox.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout

/** 同一行字的几种写法，[content] 里从长到短排，画第一种放得下的；都放不下就画最短的那种。 */
@Composable
internal fun FirstThatFits(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { options, constraints ->
    val chosen = options.firstOrNull { it.maxIntrinsicWidth(constraints.maxHeight) <= constraints.maxWidth } ?: options.last()
    val placeable = chosen.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}
