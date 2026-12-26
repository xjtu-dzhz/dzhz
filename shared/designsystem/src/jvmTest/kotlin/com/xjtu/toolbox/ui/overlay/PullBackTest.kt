package com.xjtu.toolbox.ui.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 返回手势松手确认以后：调用方关了就停在原处交给收起，没关就弹回，反悔也弹回。 */
class PullBackTest {
    private var open by mutableStateOf(true)
    private val back = PullBack()

    private fun scene(test: InputScene.() -> Unit) = InputScene.run(InputProfile.Touch, { back.Answer(open); Box(Modifier.size(10.dp)) }) { advance(50); test() }

    private fun InputScene.pull() {
        back.onStarted()
        for (i in 1..6) { back.onProgress(i / 10f); frame() }
        assertEquals(0.6f, back.amount)
    }

    @Test fun staysWhenTheCallerCloses() = scene {
        pull()
        back.onCommitted(2f)
        open = false
        advance(400)
        // 收起由浮层自己接着走，这里不能偷偷弹回去
        assertEquals(0.6f, back.amount)
    }

    @Test fun springsBackWhenTheCallerRefuses() = scene {
        repeat(2) {
            pull()
            back.onCommitted(2f)
            advance(700)
            assertEquals(0f, back.amount, 0.001f)
        }
    }

    @Test fun springsBackWhenCancelled() = scene {
        pull()
        back.onCancelled()
        frame(); frame()
        assertTrue(back.amount < 0.6f)
        advance(700)
        assertEquals(0f, back.amount, 0.001f)
    }
}
