package com.xjtu.toolbox.notification

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.xjtu.toolbox.notice.l10n.NoticeStrings
import com.xjtu.toolbox.notice.l10n.localizedName
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.overlay.OverlayHost
import io.github.dzhz.ui.theme.DzhzTheme
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** 来源面板里进出规则页：返回、保存各回到哪里，什么会留下。 */
@OptIn(ExperimentalComposeUiApi::class)
class NoticeSourceSheetTest {
    private val strings get() = NoticeStrings.current
    private val general get() = SourceCategory.GENERAL.localizedName(strings)
    private val added get() = NotificationSource.XSC.localizedName(strings)

    private class Sheet(entry: NoticeSheetPage) {
        var state by mutableStateOf<NoticeSheetState?>(NoticeSheetState(entry, setOf(NotificationSource.JWC), SAVED))
        var rules by mutableStateOf(SAVED)
        var confirmed: Set<NotificationSource>? = null
        var leftPage = 0

        private val dispatcher = NavigationEventDispatcher(onBackCompletedFallback = { leftPage++ })
        private val owner = object : NavigationEventDispatcherOwner { override val navigationEventDispatcher = dispatcher }
        private val input = DirectNavigationEventInput().also(dispatcher::addInput)
        val scene = ImageComposeScene(400, 900, Density(1f)) {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                DzhzTheme(dark = false) {
                    OverlayHost {
                        NoticeSourceSheet(
                            state = state,
                            rules = rules,
                            onDismiss = { state = null },
                            onConfirm = { confirmed = it; state = null },
                            onSaveRules = { rules = it },
                        )
                    }
                }
            }
        }
        private var time = 0L

        fun run() = repeat(70) { scene.render(time).close(); time += 16_000_000 }
        private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        private fun nodes() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        private fun SemanticsNode.says(text: String) =
            config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } ||
                text in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

        fun find(text: String) = nodes().firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null && it.says(text) }
        fun click(text: String) {
            assertNotNull(assertNotNull(find(text), "没有可点的「$text」").config[SemanticsActions.OnClick].action).invoke()
            run()
        }
        /** 规则页上第一个来源的「只看」。 */
        private fun onlyField() = nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
        fun typeOnly(words: String) {
            assertNotNull(onlyField().config[SemanticsActions.SetText].action).invoke(AnnotatedString(words))
            run()
        }
        fun only() = onlyField().config[SemanticsProperties.EditableText].text
        fun back() { input.backCompleted(); run() }
    }

    // 在界面线程上跑：Compose 的延迟布局回调也在这条线程上
    private fun sheet(entry: NoticeSheetPage, check: Sheet.() -> Unit) = SwingUtilities.invokeAndWait {
        val sheet = Sheet(entry)
        try {
            sheet.run()
            sheet.check()
        } finally {
            sheet.scene.close()
        }
    }

    @Test fun backFromRulesKeepsTickedSourcesAndDropsUnsavedRules() = sheet(NoticeSheetPage.SOURCES) {
        click(general)
        click(added)
        click(strings.ruleSheetTitle)
        typeOnly("讲座")
        back()
        assertEquals(NoticeSheetPage.SOURCES, state?.page, "返回应当回到来源页，不关面板")
        assertEquals(SAVED, rules)

        click(strings.ruleSheetTitle)
        assertEquals("", only(), "没保存的规则不保留")
        click(CommonStrings.current.back)

        click(strings.sourceConfirmCount(2))
        assertEquals(setOf(NotificationSource.JWC, NotificationSource.XSC), confirmed)
    }

    @Test fun backFromSourcesClosesWithoutConfirming() = sheet(NoticeSheetPage.SOURCES) {
        click(general)
        click(added)
        back()
        assertNull(state)
        assertNull(confirmed)
        assertEquals(0, leftPage, "只关面板，不离开通知页")
    }

    @Test fun savingRulesReturnsToSources() = sheet(NoticeSheetPage.SOURCES) {
        click(strings.ruleSheetTitle)
        typeOnly("讲座")
        click(CommonStrings.current.save)
        assertEquals(SAVED + (NotificationSource.JWC to NoticeRule(only = "讲座")), rules, "没选的来源规则原样保留")
        assertEquals(NoticeSheetPage.SOURCES, state?.page)
    }

    @Test fun rulesOpenedFromTheListCloseDirectly() {
        sheet(NoticeSheetPage.RULES) {
            assertNull(find(CommonStrings.current.back), "没有上一页，不画返回")
            back()
            assertNull(state)
            assertEquals(0, leftPage)
        }
        sheet(NoticeSheetPage.RULES) {
            typeOnly("讲座")
            click(CommonStrings.current.save)
            assertEquals(NoticeRule(only = "讲座"), rules[NotificationSource.JWC])
            assertNull(state)
        }
    }

    private companion object {
        /** 没勾选的来源早先存下的规则。 */
        val SAVED = mapOf(NotificationSource.GS to NoticeRule(block = "招聘"))
    }
}
