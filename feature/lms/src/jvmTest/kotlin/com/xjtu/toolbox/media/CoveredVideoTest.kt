@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import io.github.dzhz.ui.page.LocalPageVisible
import io.github.dzhz.ui.page.PageSignal
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CoveredVideoTest {
    private class Lane : VideoLane {
        var playing = false
        var released = false
        override val positionMs = 2000L
        override val durationMs = 8000L
        override fun observe(listener: (VideoLaneEvent) -> Unit) = Unit
        override fun prepare(url: String, mimeType: String?, positionMs: Long?) = Unit
        override fun applyOutput(video: Boolean, audio: Boolean, volume: Float, focus: Boolean, play: Boolean) {
            check(!released) { "已经释放的播放器不能再用" }
            playing = play
        }
        override fun speed(value: Float) = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun release() { released = true }
        @Composable override fun Surface(modifier: Modifier) = Unit
    }

    private class Backend : MobileVideoBackend {
        val lanes = mutableListOf<Lane>()
        var fullscreen = false
        override fun create(headers: Map<String, String>) = Lane().also { lanes += it }

        @Composable
        override fun Fullscreen(showControls: Boolean, wantsLandscape: Boolean, content: @Composable (landscape: Boolean) -> Unit) {
            DisposableEffect(Unit) { fullscreen = true; onDispose { fullscreen = false } }
            content(wantsLandscape)
        }
    }

    @Test
    fun `被别的页盖住时暂停并退出全屏，露出来接着播，还是原来那个播放器`() = SwingUtilities.invokeAndWait {
        val backend = Backend()
        var visible by mutableStateOf(true)
        val signal = PageSignal { visible }
        val navigation = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        val request = VideoPlayRequest("回放", instructorUrl = null, encoderUrl = "https://example.com/a.mp4", isLive = false)
        val scene = ImageComposeScene(800, 400, Density(1f)) {
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides navigation, LocalLifecycleOwner provides owner, LocalPageVisible provides signal,
            ) {
                XJTUToolBoxTheme(darkModeOverride = "light") { MobileVideoPlayer(request, backend) {} }
            }
        }
        var time = 0L
        fun frames() = repeat(5) {
            Snapshot.sendApplyNotifications()
            time += 16_000_000L
            scene.render(time).close()
        }
        try {
            frames()
            val lane = backend.lanes.single()
            assertTrue(lane.playing && backend.fullscreen)

            visible = false
            frames()
            assertFalse(lane.playing || backend.fullscreen)

            visible = true
            frames()
            assertTrue(lane.playing && backend.fullscreen)
            assertEquals(listOf(lane), backend.lanes)
            assertFalse(lane.released)
        } finally {
            scene.close()
        }
    }
}
