@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.agent

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.ui.PrivateThings
import io.github.dzhz.ui.theme.DzhzTheme
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime

/** 对话首屏的「饭卡」跟随「隐藏余额和成绩」：先遮住，点金额只揭开，点别处照常提问。 */
class WelcomeBalancePrivacyTest {
    @AfterTest fun restore() { PrivateThings.hidesAmounts = false }

    @Test fun balanceIsCoveredUntilTappedWithoutAskingPidai() = SwingUtilities.invokeAndWait {
        PrivateThings.hidesAmounts = true
        val asked = mutableListOf<String>()
        val brief = buildBrief(WelcomeFacts(balance = 50.2f, todaySpend = 8.5f), LocalDateTime(2027, 1, 4, 9, 0))
        val scene = ImageComposeScene(400, 300, Density(1f)) {
            DzhzTheme(dark = false, applySystemBars = false) { BriefCard(brief) { asked += it } }
        }
        var time = 0L
        fun frames(count: Int) = repeat(count) { scene.render(time).close(); time += 16_000_000L }
        fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }
        fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        // 读屏看到的是合并后的语义；找位置要用没合并的
        fun shown(amount: String) = scene.semanticsOwners.flatMap { it.rootSemanticsNode.all() }.any { node -> node.texts().any { amount in it } }
        fun nodes() = scene.semanticsOwners.flatMap { it.unmergedRootSemanticsNode.all() }
        fun tap(at: Offset) {
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = time / 1_000_000, type = PointerType.Touch)
            frames(2)
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = time / 1_000_000, type = PointerType.Touch)
            frames(60)
        }
        try {
            frames(60)
            assertFalse(shown("50.20") || shown("8.50"))
            tap(nodes().first { "饭卡，已隐藏" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }.boundsInRoot.center)
            assertTrue(shown("50.20") && shown("8.50"))
            assertEquals(emptyList(), asked)
            tap(nodes().first { "饭卡" in it.texts() }.boundsInRoot.center)
            assertEquals(1, asked.size)
        } finally {
            scene.close()
        }
    }
}
