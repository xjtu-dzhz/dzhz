package com.xjtu.toolbox.ui.glass.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 底栏的选中块：按住变暗、压扁，松手复原。栏 232×56，选中块在第一格，上沿 y=8。 */
class NavigationPillTest {
    private var at by mutableIntStateOf(0)

    @Test fun pressDarkensAndSquashes() = InputScene.run(InputProfile.Touch, {
        Box(Modifier.fillMaxSize().background(Color.Gray)) {
            Box(Modifier.width(232.dp).height(56.dp)) {
                NavigationItems(4, at, false, { _, _ -> }, { at = it }, { false })
            }
        }
    }) {
        val bare = luminance(200, 300)
        val middle = luminance(33, 28)
        val rim = luminance(33, 8)
        assertTrue(middle < bare && abs(rim - middle) < 0.01f, "平时：比底色深一点，上沿也是它")
        touchDown(Offset(33f, 28f))
        advance(500)
        assertTrue(luminance(33, 28) < middle - 0.01f, "按住变暗")
        assertTrue(abs(luminance(33, 8) - bare) < 0.01f, "压扁后上沿露出底色")
        touchUp(Offset(33f, 28f))
        advance(1200)
        assertTrue(abs(luminance(33, 28) - middle) < 0.01f && abs(luminance(33, 8) - rim) < 0.01f, "松手复原")
        assertEquals(0, at)
    }
}
