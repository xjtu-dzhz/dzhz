@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.home

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.card.Transaction
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.PrivateThings
import io.github.dzhz.ui.theme.DzhzTheme
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 首页的余额和最近消费跟随「隐藏余额和成绩」。 */
class HomeAmountPrivacyTest {
    private val spent = listOf(Transaction(merchant = "食堂", amount = -8.5))

    private class Host(override val stats: Map<String, HomeStat>, override val glances: List<HomeGlanceItem> = emptyList()) : HomeHost {
        val opened = mutableListOf<AppRoute>()
        override val audience = AccountType.UNDERGRADUATE
        override val honoredCards = setOf(HomeCard.SERVICE_GRID, HomeCard.CATEGORY_STATS, HomeCard.GLANCE)
        override val openableRouteIds = setOf(AppRoute.CampusCard.id, AppRoute.JwappScore.id)
        override val greetingName = ""
        override val dateLabel = ""
        override val weekNumber = 0
        override fun onRoute(route: AppRoute) { opened += route }
    }

    private fun host(balance: Double) = Host(mapOf(AppRoute.CampusCard.id to MobileHomeSummary.cardStat(balance, spent)))

    @AfterTest fun restore() { PrivateThings.hidesAmounts = false }

    private fun face(host: HomeHost, route: AppRoute = AppRoute.CampusCard) = AppServices.homeFor(host.audience).let { catalog ->
        buildFaces(host, catalog, emptyMap(), host.honoredCards, catalog.associate { it.route.id to TileClicks.of(host, it) })
            .getValue(route.id)
    }

    @Test fun cardsMarkEveryAmountAndNothingElse() {
        val card = face(host(50.2))
        assertNotNull(card.statVeil)
        assertNotNull(card.detailVeil)
        assertTrue(card.lines.isNotEmpty() && card.lines.all { it.veil != null })
        // 余额低时说明是一句提醒，不是金额
        assertNull(face(host(5.0)).detailVeil)
        // 等短信验证：余额仍是金额，说明换成了提示
        val waiting = face(Host(mapOf(AppRoute.CampusCard.id to verificationHomeStat(MobileHomeSummary.cardStat(50.2, spent)))))
        assertNotNull(waiting.statVeil)
        assertNull(waiting.detailVeil)
        // 只有速览格的端
        val glance = face(Host(emptyMap(), MobileHomeSummary.glances(true, 50.2f, -1f, emptyMap())))
        assertEquals("¥50.20", glance.stat)
        assertNotNull(glance.statVeil)
    }

    /** 读屏念的名字按卡片来：校园卡的明细是消费，成绩卡的是成绩。 */
    @Test fun coveredLinesAreNamedAfterTheirCard() {
        val scores = Host(mapOf(AppRoute.JwappScore.id to HomeStat("1 门", lines = listOf(HomeLine("高等数学  91", sensitive = true)))))
        assertEquals("最近成绩", face(scores, AppRoute.JwappScore).lines.single().veil?.label)
        assertNull(face(scores, AppRoute.JwappScore).statVeil)
        assertEquals("最近消费", face(host(50.2)).lines.single().veil?.label)
    }

    @Test fun classicHomeCoversAmountsUntilTappedWithoutOpeningTheCard() = SwingUtilities.invokeAndWait {
        val host = host(50.2)
        PrivateThings.hidesAmounts = true
        val scene = ImageComposeScene(400, 1600, Density(1f)) {
            DzhzTheme(dark = false, applySystemBars = false) { HomeClassicScreen(host) }
        }
        var time = 0L
        fun frames(count: Int) = repeat(count) { scene.render(time).close(); time += 16_000_000L }
        fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }
        // 读屏看到的是合并后的语义；找位置要用没合并的，那里连遮住的原文也在
        fun nodes() = scene.semanticsOwners.flatMap { it.unmergedRootSemanticsNode.all() }
        fun shown(amount: String) = scene.semanticsOwners.flatMap { it.rootSemanticsNode.all() }.any { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { amount in it.text } }
        fun tap(at: Offset) {
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = time / 1_000_000, type = PointerType.Touch)
            frames(2)
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = time / 1_000_000, type = PointerType.Touch)
            frames(60)
        }
        try {
            frames(60)
            assertTrue(!shown("50.20") && !shown("8.50"))
            val covered = nodes().first { "校园卡余额，已隐藏" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
            tap(covered.boundsInRoot.center)
            assertTrue(shown("50.20") && shown("8.50"))
            assertEquals(emptyList(), host.opened)
            val title = nodes().first { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "校园卡" } }
            tap(title.boundsInRoot.center)
            assertEquals(listOf<AppRoute>(AppRoute.CampusCard), host.opened)
        } finally {
            scene.close()
        }
    }
}
