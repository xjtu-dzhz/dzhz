package com.xjtu.toolbox.agent

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import io.github.dzhz.ui.glass.GlassWindow
import io.github.dzhz.ui.theme.DzhzTheme
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/** 再点开小岱时接哪段对话。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class ResumeChatTest {
    private val originalRoot = keyValueStoreRootOverride

    @BeforeTest fun setUp() {
        keyValueStoreRootOverride = Files.createTempDirectory("pidai-resume").toFile()
        // 记录存在单例里，各条测试从「没收起过」开始
        AgentPageSessions.closed(null, 0)
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest fun tearDown() {
        awaitAgentDisk()
        Dispatchers.resetMain()
        AgentPendingPrompt.consume()
        keyValueStoreRootOverride = originalRoot
    }

    private val minute = 60_000L
    private val base = 1_000 * minute
    private fun chat(id: String, at: Long) = AgentSession(id, id, updatedAt = at)

    @Test fun onlyAChatFromTheLastTenMinutesIsResumed() {
        val chats = listOf(chat("a", base))
        assertEquals("a", AgentPageSessions.resumable(chats, base + 9 * minute))
        assertNull(AgentPageSessions.resumable(chats, base + 11 * minute))
        // 看了很久才收起的，从收起算
        AgentPageSessions.closed("a", base + 30 * minute)
        assertEquals("a", AgentPageSessions.resumable(chats, base + 39 * minute))
        assertNull(AgentPageSessions.resumable(chats, base + 41 * minute))
    }

    @Test fun closingDecidesWhichChatUnlessAnotherOneMovedOn() {
        AgentPageSessions.closed("old", base)
        assertEquals("old", AgentPageSessions.resumable(listOf(chat("new", base - minute), chat("old", 0)), base + minute))
        // 收起后别的对话又有了新消息
        assertEquals("new", AgentPageSessions.resumable(listOf(chat("new", base + minute), chat("old", 0)), base + 2 * minute))
        // 收起时停在新对话上，或者那段已经删了
        AgentPageSessions.closed(null, base)
        assertNull(AgentPageSessions.resumable(listOf(chat("new", base - minute)), base + minute))
        AgentPageSessions.closed("gone", base)
        assertNull(AgentPageSessions.resumable(listOf(chat("new", base - minute)), base + minute))
    }

    @Test fun pushLogAndEmptyChatsAreNeverResumed() {
        val chats = listOf(chat(AgentPushFocus.SESSION_ID, base), chat("empty", base).copy(empty = true))
        assertNull(AgentPageSessions.latest(chats))
        assertNull(AgentPageSessions.resumable(chats, base))
    }

    private object Saved : AgentSessionPersistence by AgentSessionPersistence.None {
        override fun pinned() = this
        override fun list() = listOf(AgentSession("a", "周末安排"))
        override fun load(id: String) = StoredConversation(listOf(StoredMessage("user", "周末有什么安排"), StoredMessage("assistant", "周六上午有实验")))
    }

    private class Card {
        val host = object : AgentHost {
            override fun sessions() = Saved
            // 不填 Key：带进来的话只进输入框，不真的发
            override fun loadConfig() = AgentConfig()
        }
        val vm = AgentViewModel(host)
        var expanded = false
        val panel = AgentPanelState().apply { expand = { expanded = true } }
        private val scene = ImageComposeScene(400, 900, Density(1f)) {
            CompositionLocalProvider(LocalAgentPanel provides panel) {
                DzhzTheme(dark = false) { GlassWindow(glass = false) { AgentScreen(host, session = vm) } }
            }
        }
        private var time = 0L

        fun run() { awaitAgentDisk(); repeat(60) { scene.render(time).close(); time += 16_000_000 } }
        fun button(text: String): SemanticsNode? {
            fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
            return scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }.firstOrNull { n ->
                n.config.getOrNull(SemanticsActions.OnClick) != null && n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text in it.text }
            }
        }
        fun close() = scene.close()
    }

    private fun onCard(block: Card.() -> Unit) = SwingUtilities.invokeAndWait {
        val card = Card()
        try { card.block() } finally { card.close() }
    }

    @Test fun aRecentChatOpensExpanded() = onCard {
        panel.opening = PanelOpening("a")
        run()
        assertEquals("a", vm.currentSessionId)
        assertTrue(expanded, "对话还藏在输入栏后面")
    }

    @Test fun anOlderChatIsOneTapAway() = onCard {
        // 上次的对话还留在内存里，隔久了再打开应当是新对话
        vm.bind(Saved)
        vm.switchSession("a")
        panel.opening = PanelOpening(null)
        run()
        assertTrue(vm.messages.isEmpty())
        assertFalse(expanded)
        assertNotNull(button("周末安排"), "输入栏上方没有「接着聊」").config[SemanticsActions.OnClick].action!!.invoke()
        run()
        assertEquals("a", vm.currentSessionId)
        assertTrue(expanded)
    }

    @Test fun closingRemembersTheChatRightAway() = onCard {
        panel.opening = PanelOpening("a")
        run()
        // 收起动画还没播完就再点开，也要接着这段
        assertNotNull(panel.recordClose).invoke()
        assertEquals("a", AgentPageSessions.resumable(vm.sessions, System.currentTimeMillis()))
    }

    @Test fun aChatContinuedInAnotherWindowIsReadAgain() {
        var saved = StoredConversation(listOf(StoredMessage("user", "第一句", timestamp = 1)))
        val store = object : AgentSessionPersistence by AgentSessionPersistence.None {
            override fun pinned() = this
            override fun list() = listOf(AgentSession("a", "a"))
            override fun load(id: String) = saved
        }
        val vm = AgentViewModel(AgentHost.None)
        vm.bind(store)
        vm.switchSession("a")
        saved = saved.copy(messages = saved.messages + StoredMessage("assistant", "另一个窗口里的回答", timestamp = 2))
        vm.switchSession("a")
        assertEquals(listOf("第一句", "另一个窗口里的回答"), vm.messages.map { it.content })
    }

    @Test fun speakingInsideAChatStaysInIt() = onCard {
        panel.opening = PanelOpening("a")
        run()
        AgentPendingPrompt.offer(AgentPendingPrompt.Pending("那周日呢", followUp = true))
        run()
        assertEquals("a", vm.currentSessionId)
        // 别处带着话来的仍然另开一段
        AgentPendingPrompt.set("看看这条通知")
        run()
        assertNull(vm.currentSessionId)
    }
}
