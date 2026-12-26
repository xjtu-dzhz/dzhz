package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import com.xjtu.toolbox.ui.glass.coui.DesktopGraphics
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import com.xjtu.toolbox.ui.overlay.OverlayHost
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.datetime.LocalDate

class AppDatePickerDialogTest {
    private var picked: LocalDate? = null

    @AfterTest fun off() { DesktopGraphics.accelerated = false }

    @Test fun tapADayThenConfirm() = scene {
        shot("calendar")
        tap("12月24日 周四")
        tap("确定")
        assertEquals(LocalDate(2026, 12, 24), picked)
    }

    @Test fun arrowsOnlyBrowse() = scene {
        tap("下个月")
        assertNotNull(find("2027年1月"))
        tap("确定")
        assertEquals(LocalDate(2026, 12, 17), picked)
    }

    /** 退远挑月份也只是看，不改已经选的那天。 */
    @Test fun monthGridOnlyBrowses() = scene {
        tap("选择年月")
        tap("下一年")
        shot("calendar-months")
        tap("2027年3月")
        assertNotNull(find("2027年3月"))
        assertNotNull(find("3月31日 周三"))
        tap("确定")
        assertEquals(LocalDate(2026, 12, 17), picked)
    }

    @Test fun keyboardMovesTheDay() = scene {
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        tap("确定")
        assertEquals(LocalDate(2026, 12, 23), picked)
    }

    private fun InputScene.tap(label: String) {
        val at = assertNotNull(find(label), label)
        touchDown(at); touchUp(at); advance(800)
    }

    private fun scene(test: InputScene.() -> Unit) {
        DesktopGraphics.accelerated = true
        InputScene.run(InputProfile.Touch, {
            OverlayHost {
                Box(Modifier.fillMaxSize())
                AppDatePickerDialog(
                    true, "截止日期", LocalDate(2026, 12, 17), LocalDate(2026, 1, 1), LocalDate(2028, 12, 31), {}, { picked = it },
                )
            }
        }, { advance(600); test() })
    }
}
