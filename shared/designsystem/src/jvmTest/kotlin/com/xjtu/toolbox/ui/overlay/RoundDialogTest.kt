package com.xjtu.toolbox.ui.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 场景 400×800。 */
class RoundDialogTest {
    private var show by mutableStateOf(true)
    private var deleted = 0

    @Test fun sitsInTheMiddleSlightlyLow() = scene {
        val top = assertNotNull(find("删除待办")).y
        val bottom = assertNotNull(find("删除")).y
        assertTrue((top + bottom) / 2f in 400f..470f, "中心在 ${(top + bottom) / 2f}")
    }

    @Test fun tapOutsideCloses() = scene {
        tap(Offset(200f, 60f))
        assertEquals(false, show)
        assertNull(find("删除待办"))
    }

    @Test fun tapInsideDoesNot() = scene {
        tap(assertNotNull(find("删除待办")))
        assertEquals(true, show)
        tap(assertNotNull(find("删除")))
        assertEquals(1, deleted)
    }

    @Test fun lockedDialogIgnoresOutside() = scene(allowDismiss = false) {
        tap(Offset(200f, 60f))
        assertEquals(true, show)
    }

    private fun InputScene.tap(at: Offset) { touchDown(at); touchUp(at); advance(600) }

    private fun scene(allowDismiss: Boolean = true, test: InputScene.() -> Unit) = InputScene.run(InputProfile.Touch, {
        OverlayHost {
            Box(Modifier.fillMaxSize())
            RoundDialog(show, { show = false }, "删除待办", "删除后无法恢复", allowDismiss) {
                DialogButtons("删除", { deleted++ }, cancel = "取消", onCancel = { show = false }, danger = true)
            }
        }
    }) { advance(600); test() }
}
