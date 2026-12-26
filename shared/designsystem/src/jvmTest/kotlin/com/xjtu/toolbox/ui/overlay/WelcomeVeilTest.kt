package com.xjtu.toolbox.ui.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.xjtu.toolbox.ui.glass.coui.DesktopGraphics
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WelcomeVeilTest {
    private var show by mutableStateOf(true)
    private var entered = 0

    @AfterTest fun off() { DesktopGraphics.accelerated = false }

    /** 刚打开就点也能进，不用等动画。 */
    @Test fun tapEntersRightAway() = scene {
        advance(200)
        tap()
        advance(1500)
        assertEquals(1, entered)
        assertNull(find("7.0"))
    }

    @Test fun entersByItself() = scene {
        advance(3000)
        assertNotNull(find("7.0"))
        assertEquals(0, entered)
        advance(4000)
        assertEquals(1, entered)
    }

    /** 目标卡片滚出屏幕：原地淡掉，不会卡住。 */
    @Test fun noCardStillEnters() = scene(into = { Rect(0f, 900f, 200f, 1000f) }) {
        advance(500)
        tap(); tap()
        advance(1500)
        assertEquals(1, entered)
    }

    private fun InputScene.tap() { touchDown(Offset(200f, 400f)); touchUp(Offset(200f, 400f)) }

    private fun scene(into: () -> Rect? = { Rect(210f, 150f, 390f, 300f) }, test: InputScene.() -> Unit) {
        DesktopGraphics.accelerated = true
        InputScene.run(InputProfile.Touch, {
            OverlayHost {
                Box(Modifier.fillMaxSize())
                WelcomeVeil(show, "7.0", listOf("一", "二"), { entered++; show = false }, into)
            }
        }, test)
    }
}
