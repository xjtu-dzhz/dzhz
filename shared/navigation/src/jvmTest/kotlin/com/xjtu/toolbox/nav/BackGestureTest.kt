@file:OptIn(ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.navBackStackOf

/** 从卡片打开的页用返回手势退回：按住时整页只缩一截，松手收成卡片，反悔弹回全屏。场景 400×800。 */
class BackGestureTest {
    @AfterTest fun reset() = ExpandOrigins.clear()

    private val small = Rect(210f, 120f, 384f, 220f)
    private val wide = Rect(16f, 260f, 384f, 350f)

    @Test fun pageShrinksUnderTheFingerInsteadOfReopening() = listOf(small, wide).forEach { card ->
        play(card) {
            pull(0.6f, 10)
            windows.forEach { assertTrue(it.width > 400 * 0.85f, "按住时整页变成了 $it") }
            assertTrue(windows.last().width < 385f, "没有跟着手指缩小")
            windows.zipWithNext { a, b -> assertTrue(b.width <= a.width + 0.5f, "缩到一半又变大：$a → $b") }
        }
    }

    @Test fun lettingGoLandsOnTheCardWithoutAGap() = listOf(small, wide).forEach { card ->
        for (steps in listOf(3, 12)) play(card) {
            pull(0.5f, steps)
            input.backCompleted()
            var landed = false
            repeat(50) {
                frame()
                val t = ExpandOrigins.contentTransition.value
                if (t == null || t.ending) { landed = true; return@repeat }
                // 页面还没被卡面接住之前，导航库那边不能已经把页面撤了
                if (CardZoom.pageAlpha(t.grown, true) > 0f && CardZoom.veilAlpha(t.grown, true) < 0.5f) {
                    assertTrue(t.progress > 0.01f, "页面撤早了，窗口还有 ${t.window}")
                }
            }
            assertTrue(landed)
            assertEquals(1, stackSize())
        }
    }

    @Test fun cancellingReturnsToFullScreen() = play(small) {
        pull(0.5f, 8)
        input.backCancelled()
        repeat(50) { frame() }
        assertEquals(2, stackSize())
        assertTrue(windows.last().width > 399f)
    }

    /** 从圆钮打开的页和卡片一样跟手：按住就缩，松手马上收回按钮，不停在原地。 */
    @Test fun buttonPageFollowsTheFingerToo() = play(Rect(340f, 40f, 380f, 80f), round = true) {
        pull(0.5f, 8)
        assertTrue(windows[4].width < 397f, "刚拉时没有跟着缩：${windows[4]}")
        assertTrue(windows.last().width < 385f, "没有跟着手指缩小：${windows.last()}")
        input.backCompleted()
        val grown = List(22) {
            frame()
            ExpandOrigins.contentTransition.value?.grown ?: 0f
        }
        assertTrue(grown.last() < 0.1f, "松手后收得太慢：$grown")
        repeat(40) { frame() }
        assertEquals(1, stackSize())
    }

    /** 页面里有自己的上一级时，右滑先退那一级，不把整页退掉。 */
    @Test fun swipeGoesBackOneLevelAtATime() {
        val dispatcher = NavigationEventDispatcher()
        val owner = object : NavigationEventDispatcherOwner { override val navigationEventDispatcher = dispatcher }
        val stack = navBackStackOf(AppRoute.Main, AppRoute.Settings)
        var inner by mutableStateOf(true)
        val scene = ImageComposeScene(400, 800, Density(1f)) {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                Box(Modifier.fillMaxSize().swipeBack { stack.size > 1 }) {
                    NavDisplay(backStack = stack, onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }) {
                        entry<AppRoute.Main> { Box(Modifier.fillMaxSize()) }
                        entry<AppRoute.Settings> {
                            BackHandler(enabled = inner) { inner = false }
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        val stage = Stage(scene, DirectNavigationEventInput().also(dispatcher::addInput)) { stack.size }
        fun swipe() {
            fun touch(type: PointerEventType, x: Float) = scene.sendPointerEvent(type, Offset(x, 400f), type = PointerType.Touch)
            touch(PointerEventType.Press, 100f)
            for (x in 110..360 step 25) { touch(PointerEventType.Move, x.toFloat()); stage.frame() }
            touch(PointerEventType.Release, 360f)
            repeat(60) { stage.frame() }
        }
        try {
            repeat(5) { stage.frame() }
            swipe()
            assertEquals(false to 2, inner to stack.size, "先退页内那一级")
            swipe()
            assertEquals(1, stack.size, "再退整页")
        } finally {
            scene.close()
        }
    }

    /** 只剩一页时导航不拦返回：首页上「再按一次退出」的第二次靠它落到系统手里。 */
    @Test fun lastPageLeavesBackToTheSystem() {
        var left = 0
        val dispatcher = NavigationEventDispatcher(onBackCompletedFallback = { left++ })
        val owner = object : NavigationEventDispatcherOwner { override val navigationEventDispatcher = dispatcher }
        val stack = navBackStackOf(AppRoute.Main, AppRoute.Library)
        val scene = ImageComposeScene(400, 800, Density(1f)) {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                NavDisplay(backStack = stack, onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }) {
                    entry<AppRoute.Main> { Box(Modifier.fillMaxSize()) }
                    entry<AppRoute.Library> { Box(Modifier.fillMaxSize()) }
                }
            }
        }
        val stage = Stage(scene, DirectNavigationEventInput().also(dispatcher::addInput)) { stack.size }
        fun back() {
            stage.input.backStarted(NavigationEvent())
            stage.input.backCompleted()
            repeat(60) { stage.frame() }
        }
        try {
            repeat(5) { stage.frame() }
            back()
            assertEquals(1 to 0, stack.size to left, "有上一页时归导航")
            back()
            assertEquals(1 to 1, stack.size to left, "只剩一页时归系统")
        } finally {
            scene.close()
        }
    }

    private class Stage(val scene: ImageComposeScene, val input: DirectNavigationEventInput, val stackSize: () -> Int) {
        val windows = mutableListOf<Rect>()
        private var now = 0L

        fun frame() {
            now += 16_000_000L
            scene.render(now)
            ExpandOrigins.contentTransition.value?.takeIf { it.popping && it.held }?.let { windows += it.window }
        }

        fun pull(to: Float, steps: Int) {
            input.backStarted(NavigationEvent(progress = 0f, touchY = 400f))
            for (i in 1..steps) {
                input.backProgressed(NavigationEvent(progress = to * i / steps, touchY = 400f))
                frame()
            }
            repeat(6) { frame() }
            assertTrue(windows.isNotEmpty(), "手势没有被当成返回")
        }
    }

    private fun play(card: Rect, round: Boolean = false, test: Stage.() -> Unit) {
        ExpandOrigins.clear()
        val dispatcher = NavigationEventDispatcher()
        val owner = object : NavigationEventDispatcherOwner { override val navigationEventDispatcher = dispatcher }
        val stack = navBackStackOf(AppRoute.Main)
        val transition = expandFromOrigin(AppRoute.Library::class, 40f)
        var open: (() -> Unit)? = null
        val scene = ImageComposeScene(400, 800, Density(1f)) {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                NavDisplay(backStack = stack, onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }) {
                    entry<AppRoute.Main> {
                        Box(Modifier.fillMaxSize()) {
                            val origin = rememberZoomOrigin(RoundedCornerShape(24.dp), round = round)
                            open = { origin.open(AppRoute.Library) { ExpandOrigins.onPush(AppRoute.Library, true); stack.add(AppRoute.Library) } }
                            Box(Modifier.offset(card.left.dp, card.top.dp).size(card.width.dp, card.height.dp).zoomOrigin(origin).background(Color.Blue))
                        }
                    }
                    entry<AppRoute.Library>(transition = transition) { Box(Modifier.fillMaxSize().background(Color.White)) }
                }
                OriginContentOverlay(40f, Color.Gray)
            }
        }
        val stage = Stage(scene, DirectNavigationEventInput().also(dispatcher::addInput)) { stack.size }
        try {
            repeat(5) { stage.frame() }
            assertNotNull(open)()
            repeat(55) { stage.frame() }
            stage.windows.clear()
            stage.test()
        } finally {
            scene.close()
        }
    }
}
