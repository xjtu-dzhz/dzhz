package com.xjtu.toolbox.officialservices

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/** 从首页搜索带着服务名进来。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class OfficialServicesFindTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val opened = mutableListOf<String>()
    private val fetched = CompletableDeferred<String>()
    private val offCampus = CompletableDeferred<Boolean?>()

    @BeforeTest fun start() = Dispatchers.setMain(dispatcher)

    @AfterTest fun stop() = Dispatchers.resetMain()

    private fun directory(vararg services: Pair<String, String>, clicks: Int = 0) = services.joinToString(",", """{"code":0,"data":[{"label":"目录","services":[""", "]}]}") { (name, url) ->
        """{"serviceName":"$name","serviceUrl":"$url","needLocalNetWork":true,"clickNum":$clicks}"""
    }

    private fun page(find: String, cached: String, steps: (settle: () -> Unit) -> Unit) = SwingUtilities.invokeAndWait {
        val source = object : OfficialServicesSource {
            override fun accountSnapshot() = OfficialServicesAccountSnapshot(1, "A", "_A")
            override fun readCache(accountId: String?) = cached
            override suspend fun fetchRaw(accountEpoch: Long) = fetched.await()
            override fun <T> withAccountLock(block: () -> T): T = block()
        }
        val vm = OfficialServicesDirectoryViewModel(source, dispatcher)
        val owner = object : LifecycleOwner, NavigationEventDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        val scene = ImageComposeScene(360, 740, Density(1f)) {
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalNavigationEventDispatcherOwner provides owner) {
                XJTUToolBoxTheme(darkModeOverride = "light") {
                    OfficialServicesDirectoryScreen(
                        vm, onBack = {}, onOpen = { opened += it }, find = find, toVpnUrl = { it }, cleartextAllowed = { true },
                        showMessage = {}, resolveOffCampus = { offCampus.await() },
                    )
                }
            }
        }
        var time = 0L
        try {
            steps { repeat(20) { time += 16_000_000L; scene.render(time).close() } }
        } finally {
            scene.close()
        }
    }

    @Test fun opensOnceEvenIfTheDirectoryRefreshesWhileCheckingTheNetwork() {
        val services = arrayOf("本科生选课" to "https://a.example/", "选课手册" to "https://b.example/")
        page("本科生选课", directory(*services)) { settle ->
            settle()
            assertEquals(emptyList(), opened)
            // 缓存先到，校内外还没判断完，刷新后的目录就换上来了
            fetched.complete(directory(*services, clicks = 7))
            settle()
            offCampus.complete(false)
            settle()
            assertEquals(listOf("https://a.example/"), opened)
        }
    }

    @Test fun sameNamedServicesAreLeftForTheUserToPick() {
        offCampus.complete(false)
        page("选课", directory("选课" to "https://a.example/", "选课" to "https://b.example/")) { settle ->
            settle()
            assertEquals(emptyList(), opened)
        }
    }
}
