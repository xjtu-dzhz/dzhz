package com.xjtu.toolbox.home

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.home.l10n.HomeStrings
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.effect.BlurRevealText
import io.github.dzhz.ui.theme.Editorial
import io.github.dzhz.ui.theme.TextSizes

/** 问好大字。一行放不下先缩一档，还放不下就把名字另起，名字再长也写全，不用省略号。 */
@Composable
internal fun GreetingText(greeting: String, name: String, ink: Color, modifier: Modifier = Modifier, drawn: Boolean = true) {
    val strings = HomeStrings.current
    val line: @Composable (String, TextUnit, TextUnit) -> Unit = { text, size, height ->
        val style = Editorial.masthead.copy(fontSize = size, lineHeight = height)
        if (drawn) BlurRevealText(text, style = style, color = ink) else Text(text, style = style, color = ink)
    }
    val whole = if (name.isBlank()) greeting else strings.greetingWithName(greeting, name)
    FirstThatFits(modifier) {
        line(whole, TextSizes.Large, 38.sp)
        line(whole, TextSizes.Title, 28.sp)
        if (name.isNotBlank()) Column {
            line(strings.greetingLine(greeting), TextSizes.Title, 28.sp)
            line(name, TextSizes.Title, 28.sp)
        }
    }
}

/** 同一行字的几种写法，[content] 里从长到短排，画第一种不用折行就放得下的；都放不下画最后一种。 */
@Composable
internal fun FirstThatFits(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { options, constraints ->
    val chosen = options.firstOrNull { it.maxIntrinsicWidth(constraints.maxHeight) <= constraints.maxWidth } ?: options.last()
    val placeable = chosen.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}
