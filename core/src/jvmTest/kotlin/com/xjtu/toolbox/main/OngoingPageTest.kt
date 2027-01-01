@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.platform.BriefMessages
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class OngoingPageTest {
    @Test
    fun `进行中的页面结束后才打开外面来的跳转，平时不等`() = runTest(UnconfinedTestDispatcher()) {
        var running by mutableStateOf(true)
        val said = mutableListOf<String>()
        val previous = BriefMessages.sink
        BriefMessages.sink = { said += it.text }
        var shown by mutableStateOf(true)
        val scene = ImageComposeScene(10, 10, Density(1f)) { if (shown) OngoingPage { running } }
        fun frame() {
            Snapshot.sendApplyNotifications()
            scene.render().close()
            Snapshot.sendApplyNotifications()
        }
        try {
            frame()
            var opened = false
            val launch = launch { awaitOngoingPage(); opened = true }
            assertFalse(opened)
            assertEquals(1, said.size)

            // 跑完了，页还开着
            running = false
            launch.join()
            assertTrue(opened)
            awaitOngoingPage()
            assertEquals(1, said.size)

            // 正在跑时直接离开这一页
            running = true
            val left = launch { awaitOngoingPage() }
            assertFalse(left.isCompleted)
            shown = false
            frame()
            left.join()
            assertEquals(2, said.size)
        } finally {
            scene.close()
            BriefMessages.sink = previous
        }
    }
}
