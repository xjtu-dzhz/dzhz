package com.xjtu.toolbox.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.home.HomeCard
import com.xjtu.toolbox.home.HomeCardGroupScreen
import com.xjtu.toolbox.home.HomeHost
import com.xjtu.toolbox.home.HomeLayoutStore
import com.xjtu.toolbox.home.HomeQuickRoutes
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class HomeCardDragJvmTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun idleDragDoesNotSaveFittedTiles() {
        val host = object : HomeHost {
            override val honoredCards = setOf(HomeCard.SERVICE_GRID, HomeCard.QUICK_ACTIONS)
            override val audience = AccountType.UNDERGRADUATE
            override val greetingName = ""
            override val dateLabel = ""
            override val weekNumber = 1
            override val openableRouteIds = DESKTOP_OPENABLE_ROUTE_IDS
            override val fitCardGroups = true
            override val quickRoutes = HomeQuickRoutes.resolve(HomeQuickRoutes.defaults(openableRouteIds), audience)
        }
        val previousRoot = keyValueStoreRootOverride
        keyValueStoreRootOverride = temp.root
        try {
            val store = HomeLayoutStore()
            val before = store.load(host.audience, host.quickRoutes, openableRouteIds = host.openableRouteIds)
            SwingUtilities.invokeAndWait {
                val clock = StandardTestDispatcher()
                var timeout = 0L
                val scene = ImageComposeScene(820, 1650, Density(1f), coroutineContext = clock) {
                    XJTUToolBoxTheme {
                        timeout = LocalViewConfiguration.current.longPressTimeoutMillis
                        HomeCardGroupScreen(host)
                    }
                }
                fun frame() {
                    clock.scheduler.runCurrent()
                    scene.render(System.nanoTime())
                    clock.scheduler.runCurrent()
                }
                fun SemanticsNode.library(): SemanticsNode? =
                    if (config.getOrNull(SemanticsActions.OnClick) != null &&
                        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "图书馆" }
                    ) this else children.firstNotNullOfOrNull { it.library() }
                try {
                    repeat(8) { frame() }
                    val start = requireNotNull(scene.semanticsOwners.first().rootSemanticsNode.library()).boundsInRoot.center
                    val end = start + Offset(12f, 0f)
                    scene.sendPointerEvent(PointerEventType.Press, start, type = PointerType.Touch)
                    frame()
                    clock.scheduler.advanceTimeBy(timeout + 100L)
                    frame()
                    scene.sendPointerEvent(PointerEventType.Move, end, type = PointerType.Touch)
                    frame()
                    scene.sendPointerEvent(PointerEventType.Release, end, type = PointerType.Touch)
                    frame()
                } finally {
                    scene.close()
                }
            }
            val saved = assertNotNull(store.saved)
            for (group in before.groups) {
                for (tile in group.tiles) assertEquals(tile, saved.tile(tile.id), tile.id)
            }
        } finally {
            keyValueStoreRootOverride = previousRoot
        }
    }
}
