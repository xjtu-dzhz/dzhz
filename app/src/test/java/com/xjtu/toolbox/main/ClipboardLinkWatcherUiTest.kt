package com.xjtu.toolbox.main

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.xjtu.toolbox.agent.ProactiveBubbleHost
import com.xjtu.toolbox.agent.ProactiveMessage
import com.xjtu.toolbox.browser.CLIPBOARD_LINK_BUBBLE_TEXT
import com.xjtu.toolbox.browser.ClipboardSchoolLink
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.testing.ComposeTestApplication
import com.xjtu.toolbox.ui.components.LocalReducedEffects
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 剪贴板里的校园链接 → 小岱冒泡（[ClipboardLinkWatcher]）：
 * 开关默认关不冒；打开后回前台读一次就冒；同一条不再冒；被别的气泡挡着先记着、位置空出来才冒；小岱页 / 子页不冒。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class, qualifiers = "w360dp-h800dp")
@LooperMode(LooperMode.Mode.PAUSED)
class ClipboardLinkWatcherUiTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val clipboard: ClipboardManager get() = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val link = "https://jwxt.xjtu.edu.cn/cjcx?xq=1"

    @Before fun reset() {
        ProactiveBubbleHost.clear()
        ProactiveBubbleHost.autoSuppressed = false
        ClipboardSchoolLink.setEnabled(app, false)
        app.getSharedPreferences("school_link_clipboard", Context.MODE_PRIVATE).edit().clear().commit()
        ClipboardSchoolLink.load(app)
        clipboard.setPrimaryClip(ClipData.newPlainText("test", link))
    }

    @After fun cleanup() {
        ProactiveBubbleHost.clear()
        ProactiveBubbleHost.autoSuppressed = false
    }

    private fun host(enabled: Boolean, focused: Boolean = true, canShow: Boolean = true) {
        ClipboardSchoolLink.setEnabled(app, enabled)
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalReducedEffects provides true) {
                    ClipboardLinkWatcher(canShow = canShow, focused = focused)
                }
            }
        }
    }

    private fun waitForClipboardBubble() {
        pumpUntil {
            ProactiveBubbleHost.message?.id == ClipboardSchoolLink.MESSAGE_ID
        }
    }

    /**
     * 推进测试时钟并等主线程空闲，直到 [condition] 成立或真实时间超时。
     * 读剪贴板在 IO 线程上、结果回主线程是 posted message：Robolectric 的 PAUSED looper 下
     * 光靠 `waitUntil` 推帧不一定把那条消息跑掉，所以这里每轮都 `waitForIdle` 并让出真实时间。
     */
    private fun pumpUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            if (condition()) return
            Thread.sleep(15)
        }
        assertTrue("等待超时：${ProactiveBubbleHost.message}", condition())
    }

    @Test fun switchOffByDefaultNeverBubblesEvenWhenClipboardHasACampusLink() {
        host(enabled = false)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertNull("开关关着不该冒泡", ProactiveBubbleHost.message)
        assertEquals(link, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test fun enabledBubblesOnceForTheCampusLinkAndClickOpensTheBuiltInBrowser() {
        host(enabled = true)
        waitForClipboardBubble()
        val msg = ProactiveBubbleHost.message!!
        assertEquals(CLIPBOARD_LINK_BUBBLE_TEXT, msg.text)
        assertEquals(AppRoute.Browser(link, external = true), msg.openRoute)
        assertEquals("点气泡直接进浏览器，不进小岱对话", "", msg.prompt)
        // 真冒上去那一刻才记「已提醒」
        assertEquals(setOf(link), ClipboardSchoolLink.bubbled(app))
    }

    @Test fun sameLinkStaysQuietOnReturningToForeground() {
        var focused by mutableStateOf(true)
        ClipboardSchoolLink.setEnabled(app, true)
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalReducedEffects provides true) {
                    ClipboardLinkWatcher(canShow = true, focused = focused)
                }
            }
        }
        waitForClipboardBubble()
        // 冒完收起（用户点开 / 划掉 / 超时），同一条链接还在剪贴板里
        compose.runOnIdle { ProactiveBubbleHost.clear() }
        // 切到后台再回前台：失焦 → 重新聚焦，重新读一次剪贴板
        compose.runOnIdle { focused = false }
        pumpFrames()
        compose.runOnIdle { focused = true }
        pumpFrames(rounds = 20)
        assertNull("同一条链接回前台不再冒", ProactiveBubbleHost.message)

        // 剪贴板换成另一条校园链接，再回前台：冒新的
        val other = "https://ywtb.xjtu.edu.cn/main.html"
        clipboard.setPrimaryClip(ClipData.newPlainText("test", other))
        compose.runOnIdle { focused = false }
        pumpFrames()
        compose.runOnIdle { focused = true }
        pumpUntil {
            ProactiveBubbleHost.message?.openRoute == AppRoute.Browser(other, external = true)
        }
    }

    /** 推几帧并让真实时间走一点：给 IO 上的读剪贴板与回主线程的消息留出余地。 */
    private fun pumpFrames(rounds: Int = 6) {
        repeat(rounds) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            Thread.sleep(15)
        }
    }

    @Test fun waitsWhileAnotherBubbleIsShowingAndWhilePidaiPageIsOpen() {
        var canShow by mutableStateOf(false)
        ClipboardSchoolLink.setEnabled(app, true)
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalReducedEffects provides true) {
                    ClipboardLinkWatcher(canShow = canShow, focused = true)
                }
            }
        }
        // 小岱页 / 子页 / 大半屏开着：先不冒
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertNull(ProactiveBubbleHost.message)
        // 回到主界面，但已有别的气泡在冒：让它先冒完，不抢位置
        compose.runOnIdle {
            ProactiveBubbleHost.message = ProactiveMessage(id = "other", text = "别的提醒")
            canShow = true
        }
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        assertEquals("other", ProactiveBubbleHost.message?.id)
        assertEquals("被挡下的那次不算提醒过", emptySet<String>(), ClipboardSchoolLink.bubbled(app))
        // 位置空出来：立刻冒剪贴板这条
        compose.runOnIdle { ProactiveBubbleHost.clear() }
        waitForClipboardBubble()
        assertEquals(setOf(link), ClipboardSchoolLink.bubbled(app))
    }

    @Test fun unfocusedWindowDoesNotReadTheClipboard() {
        host(enabled = true, focused = false)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertNull("窗口没焦点时不读剪贴板、不冒泡", ProactiveBubbleHost.message)
    }
}
