package com.xjtu.toolbox.ui.components

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 面板、对话框里：卡片和面板底、按钮和卡片、输入框和卡片，深浅都要差出看得见的一级。 */
@OptIn(ExperimentalComposeUiApi::class)
class OnSheetTest {
    private class Seen(val sheet: Color, val card: Color, val button: Color, val field: Color)

    private fun colors(mode: String, nested: Boolean = false): Seen {
        var seen: Seen? = null
        val read: @androidx.compose.runtime.Composable () -> Unit = {
            seen = Seen(LayerColors.sheet, LayerColors.card, LayerColors.button, MiuixTheme.colorScheme.secondaryContainer)
        }
        ImageComposeScene(100, 100, Density(1f)) {
            XJTUToolBoxTheme(darkModeOverride = mode) { OnSheet { if (nested) OnSheet(read) else read() } }
        }.apply { render(0L); close() }
        return seen!!
    }

    private fun apart(a: Color, b: Color) = abs(a.green - b.green) * 255f

    @Test fun layersStayApart() {
        for (mode in listOf("light", "dark")) {
            val c = colors(mode)
            assertTrue(apart(c.card, c.sheet) >= 11f, "$mode 卡片和面板底分不开：${c.card} ${c.sheet}")
            assertTrue(apart(c.button, c.sheet) >= 11f, "$mode 按钮和面板底分不开")
            assertTrue(apart(c.button, c.card) >= 11f, "$mode 按钮和卡片分不开")
            assertTrue(apart(c.field, c.card) >= 11f, "$mode 输入框和卡片分不开")
        }
    }

    @Test fun nestedDialogIsNotLiftedTwice() = assertEquals(colors("dark").card, colors("dark", nested = true).card)
}
