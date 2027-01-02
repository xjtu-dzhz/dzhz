@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.feedback

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.xjtu.toolbox.community.l10n.CommunityStrings
import com.xjtu.toolbox.l10n.AppLocale
import io.github.dzhz.ui.overlay.OverlayHost
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 备注写得再长，两个评价按钮也要留在面板里。 */
class FeedbackPromptSheetTest {
    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun longNoteDoesNotPushTheRatingButtonsOut() = SwingUtilities.invokeAndWait {
        val clock = StandardTestDispatcher()
        val source = object : FeedbackSource {
            override val isConfigured = true
            override suspend fun submit(ticket: String, category: String, content: String, contact: String, anonId: String, version: String?) =
                error("不应提交")
            override suspend fun replies(tickets: List<String>) = emptyMap<String, FeedbackReply>()
            override suspend fun publicQa() = emptyList<FeedbackPublicQa>()
        }
        val owner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        val scene = ImageComposeScene(360, 640, Density(1f), coroutineContext = clock) {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                DzhzTheme(dark = false, applySystemBars = false) {
                    OverlayHost {
                        Box(Modifier.fillMaxSize())
                        FeedbackPromptSheet(source, versionCode = 1, versionName = "6.7.0")
                    }
                }
            }
        }
        fun frames(count: Int) = repeat(count) {
            clock.scheduler.advanceTimeBy(16)
            scene.render(clock.scheduler.currentTime * 1_000_000).close()
            clock.scheduler.runCurrent()
        }
        fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }
        fun nodes() = scene.semanticsOwners.flatMap { it.rootSemanticsNode.all() }
        try {
            frames(60)
            val field = nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
            assertTrue(assertNotNull(field.config[SemanticsActions.SetText].action)(AnnotatedString("很长的备注\n".repeat(40))))
            frames(60)
            val strings = CommunityStrings.of(AppLocale.current)
            for (label in listOf(strings.promptHasIssue, strings.promptWorksWell)) {
                val button = nodes().first { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
                // 被挤掉时高度为 0，或落在屏幕外面
                assertTrue(button.boundsInRoot.height >= 32f && button.boundsInRoot.bottom <= 640f, "「$label」在 ${button.boundsInRoot}")
            }
        } finally {
            scene.close()
        }
    }
}
