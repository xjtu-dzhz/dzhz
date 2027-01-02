package com.xjtu.toolbox.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.xjtu.toolbox.nav.AppNavigator
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.LocalAppNavBack
import com.xjtu.toolbox.nav.MobilePageHost
import com.xjtu.toolbox.nav.mobilePage
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import io.github.dzhz.ui.nav.ExpandOrigins
import io.github.dzhz.ui.nav.PageHost
import io.github.dzhz.ui.nav.pageStackOf
import io.github.dzhz.ui.nav.rootPage
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher

@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class ReopenAfterExitTest {
    private val pageHost = object : MobilePageHost {
        override val login: SiteLoginHost get() = error("演示账号不登录")
        override val isDemo = true
        override fun isOnline(): Boolean? = true
    }

    @AfterTest
    fun reset() = ExpandOrigins.clear()

    @Test
    fun `退回后重新打开的是一份新页面，不是还在退场的那一份`() = SwingUtilities.invokeAndWait {
        val owner = object : LifecycleOwner, ViewModelStoreOwner, NavigationEventDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val viewModelStore = ViewModelStore()
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        val stack = pageStackOf(AppRoute.Main)
        val navigator = AppNavigator(stack)
        var pending by mutableStateOf<AppRoute?>(null)
        var opened = 0
        val clock = StandardTestDispatcher()
        val scene = ImageComposeScene(360, 740, Density(1f), coroutineContext = clock) {
            CompositionLocalProvider(
                LocalLifecycleOwner provides owner,
                LocalViewModelStoreOwner provides owner,
                LocalNavigationEventDispatcherOwner provides owner,
                LocalAppNavBack provides {},
            ) {
                XJTUToolBoxTheme(darkModeOverride = "light") {
                    ReopenAfterExit(pending) {
                        pending = null
                        navigator.navigate(it)
                    }
                    PageHost(stack, {}) { expand ->
                        rootPage<AppRoute.Main>(stack) { Box(Modifier.fillMaxSize()) }
                        mobilePage<AppRoute.Tips>(pageHost, expand(AppRoute.Tips::class)) {
                            remember { ++opened }
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        var time = 0L
        fun frames(count: Int) = repeat(count) {
            clock.scheduler.advanceTimeBy(16L)
            time += 16_000_000L
            scene.render(time).close()
            clock.scheduler.runCurrent()
        }
        try {
            frames(10)
            navigator.navigate(AppRoute.Tips)
            frames(60)
            assertEquals(1, opened)

            // 和 handleAuthExpired 同一个顺序：先记下要重开，再退回
            pending = AppRoute.Tips
            navigator.popBackStack()
            frames(120)

            assertNull(pending)
            assertEquals(listOf<Any>(AppRoute.Main, AppRoute.Tips), stack.toList())
            assertEquals(2, opened, "重新打开的仍是退场的那一份")
        } finally {
            scene.close()
            owner.viewModelStore.clear()
        }
    }
}
