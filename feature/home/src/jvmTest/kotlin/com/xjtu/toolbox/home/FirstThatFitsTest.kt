@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

class FirstThatFitsTest {
    /** 宽 100、60、30 三种写法，[width] 宽的地方画出来的是哪几种。 */
    private fun shownIn(width: Int): List<Int> {
        val shown = mutableListOf<Int>()
        SwingUtilities.invokeAndWait {
            val scene = ImageComposeScene(200, 50, Density(1f)) {
                FirstThatFits(Modifier.width(width.dp)) {
                    for (size in listOf(100, 60, 30)) Box(Modifier.size(size.dp, 10.dp).onPlaced { if (size !in shown) shown += size })
                }
            }
            try {
                scene.render(0L).close()
            } finally {
                scene.close()
            }
        }
        return shown
    }

    @Test
    fun `只画放得下的最长那种，都放不下画最短的`() {
        assertEquals(listOf(100), shownIn(100))
        assertEquals(listOf(60), shownIn(99))
        assertEquals(listOf(30), shownIn(40))
        assertEquals(listOf(30), shownIn(20))
    }
}
