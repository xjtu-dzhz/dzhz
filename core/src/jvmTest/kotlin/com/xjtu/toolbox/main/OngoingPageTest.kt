@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.platform.BriefMessages
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class OngoingPageTest {
    private val said = mutableListOf<String>()
    private val previous = BriefMessages.sink
    private var running by mutableStateOf(true)
    private var shown by mutableStateOf(true)
    private val scene = ImageComposeScene(10, 10, Density(1f)) { if (shown) OngoingPage { running } }

    /** 要在测试挂起等待之前调：之后测试体跑在 Unconfined 的循环里，画面不会当场重组。 */
    private fun frame() {
        Snapshot.sendApplyNotifications()
        scene.render().close()
        Snapshot.sendApplyNotifications()
    }

    @BeforeTest
    fun setUp() {
        BriefMessages.sink = { said += it.text }
        frame()
    }

    @AfterTest
    fun tearDown() {
        scene.close()
        BriefMessages.sink = previous
    }

    @Test
    fun `事情做完了，页还开着也接着打开外面来的跳转，平时不等`() = runTest(UnconfinedTestDispatcher()) {
        val launch = launch { awaitOngoingPage() }
        assertFalse(launch.isCompleted)
        assertEquals(1, said.size)

        running = false
        launch.join()
        awaitOngoingPage()
        assertEquals(1, said.size)
    }

    @Test
    fun `正在进行时离开那一页，接着打开外面来的跳转`() = runTest(UnconfinedTestDispatcher()) {
        val launch = launch { awaitOngoingPage() }
        assertFalse(launch.isCompleted)

        shown = false
        frame()
        launch.join()
        assertEquals(1, said.size)
    }
}
