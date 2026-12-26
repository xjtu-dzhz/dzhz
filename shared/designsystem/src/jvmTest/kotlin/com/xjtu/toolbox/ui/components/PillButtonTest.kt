package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.glass.coui.DesktopGraphics
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.MiuixTheme

class PillButtonTest {
    private var clicks = 0

    @AfterTest fun off() { DesktopGraphics.accelerated = false }

    /** 光只在上沿：上沿比中间亮，侧面中段和下沿没有亮边。按住再松手，表面恢复原样，点击照常。 */
    @Test fun lightSitsOnTheTopOnly() {
        DesktopGraphics.accelerated = true
        InputScene.run(InputProfile.Touch, {
            Column {
                Buttons()
                XJTUToolBoxTheme(darkModeOverride = "dark") { Buttons() }
            }
        }) {
            shot("buttons")
            val at = assertNotNull(find("确定"))
            val middle = luminance(110, at.y.toInt())
            assertTrue(luminance(200, (at.y - 25f).toInt()) > middle + 0.03f, "上沿要有光")
            assertTrue(luminance(200, (at.y + 25f).toInt()) < middle + 0.02f, "下沿不该有亮边")
            touchDown(Offset(110f, at.y))
            advance(60)
            shot("buttons-touch")
            advance(500)
            shot("buttons-held")
            touchUp(Offset(110f, at.y))
            advance(1200)
            assertTrue(abs(luminance(110, at.y.toInt()) - middle) < 0.01f)
            assertEquals(1, clicks)
        }
    }

    @androidx.compose.runtime.Composable
    private fun Buttons() = Column(
        Modifier.background(MiuixTheme.colorScheme.surfaceContainer).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PillButton("确定", { clicks++ }, Modifier.fillMaxWidth(), primary = true)
        PillButton("取消", {}, Modifier.fillMaxWidth())
        PillButton("删除", {}, Modifier.fillMaxWidth(), danger = true)
    }
}
