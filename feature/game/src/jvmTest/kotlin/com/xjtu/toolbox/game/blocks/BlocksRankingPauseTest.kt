@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.game.blocks

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.xjtu.toolbox.game.board.Leaderboard
import com.xjtu.toolbox.game.board.LeaderboardApi
import io.github.dzhz.ui.overlay.OverlayHost
import io.github.dzhz.ui.theme.DzhzTheme
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 对局中看排行榜：暂停框不挡在榜单前面，关掉榜单后才出来。 */
class BlocksRankingPauseTest {
    @AfterTest fun reset() {
        Leaderboard.dismiss()
        LeaderboardApi.install("")
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun pauseMenuWaitsUntilTheRankingIsClosed() = SwingUtilities.invokeAndWait {
        LeaderboardApi.install("https://example.test/games", MockEngine { respond("""{"rows":[],"total":0}""") })
        val clock = StandardTestDispatcher()
        val owner = object : LifecycleOwner, NavigationEventDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        val scene = ImageComposeScene(400, 800, Density(1f), coroutineContext = clock) {
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalNavigationEventDispatcherOwner provides owner) {
                DzhzTheme(dark = false, applySystemBars = false) { OverlayHost { BlocksScreen(onBack = {}) } }
            }
        }
        fun frames(count: Int) = repeat(count) {
            clock.scheduler.advanceTimeBy(16)
            scene.render(clock.scheduler.currentTime * 1_000_000).close()
            clock.scheduler.runCurrent()
        }
        fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }
        fun SemanticsNode.labels() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        fun nodes() = scene.semanticsOwners.flatMap { it.rootSemanticsNode.all() }
        fun shown(label: String) = nodes().any { label in it.labels() }
        fun click(label: String) {
            val node = nodes().first { label in it.labels() && it.config.getOrNull(SemanticsActions.OnClick) != null }
            assertTrue(assertNotNull(node.config[SemanticsActions.OnClick].action)())
            frames(40)
        }
        try {
            frames(20)
            click(BlocksMode.ULTRA.title)
            click("排行榜")
            assertNotNull(Leaderboard.sheet)
            assertFalse(shown("继续"), "榜单开着时不该有暂停框")
            Leaderboard.dismiss()
            frames(40)
            assertTrue(shown("继续"), "关掉榜单后还停着，要问是否继续")
        } finally {
            scene.close()
        }
    }
}
