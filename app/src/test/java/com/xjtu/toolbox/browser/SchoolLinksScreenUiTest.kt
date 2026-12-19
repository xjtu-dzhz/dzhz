package com.xjtu.toolbox.browser

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.xjtu.toolbox.platform.BriefMessages
import com.xjtu.toolbox.testing.ComposeTestApplication
import com.xjtu.toolbox.ui.components.LocalReducedEffects
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「学校链接」功能页（#1056）的界面行为：一个输入框 + 说明 tip；粘贴链接直接打开，未授权时轻提示；
 * 状态卡与占用指引；去系统设置。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class, qualifiers = "w360dp-h800dp")
@LooperMode(LooperMode.Mode.PAUSED)
class SchoolLinksScreenUiTest {
    @get:Rule val compose = createComposeRule()

    private val briefs = mutableListOf<String>()

    @Before fun captureBriefs() { BriefMessages.sink = { briefs += it } }
    @After fun releaseBriefs() { BriefMessages.sink = null }

    private fun setScreen(
        summary: SchoolLinksSummary,
        onOpen: (String) -> Unit = {},
        onSettings: () -> Unit = {},
    ) {
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalReducedEffects provides true) {
                    SchoolLinksScreen(
                        onBack = {},
                        onOpen = onOpen,
                        stateReader = { summary },
                        settingsOpener = { onSettings(); true },
                    )
                }
            }
        }
    }

    private fun typeLink(text: String) {
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput(text)
    }

    @Test fun invalidInputShowsInlineErrorAndDoesNotOpen() {
        val opened = mutableListOf<String>()
        setScreen(SchoolLinksSummary(SchoolLinksStatus.INACTIVE, 0, 2), onOpen = { opened += it })
        compose.onNodeWithText("粘贴链接，直接打开").assertIsDisplayed()
        typeLink("https://example.com/")
        compose.onNodeWithText("打开链接").performScrollTo().performClick()
        compose.onNodeWithText("只支持 xjtu.edu.cn 的学校链接（含子域名）").assertIsDisplayed()
        assertTrue(opened.isEmpty())
        assertTrue(briefs.isEmpty())
    }

    @Test fun validSchoolLinkOpensAndUndelegatedStateGivesBriefHint() {
        val opened = mutableListOf<String>()
        setScreen(SchoolLinksSummary(SchoolLinksStatus.INACTIVE, 0, 2), onOpen = { opened += it })
        typeLink("jwxt.xjtu.edu.cn/cjcx?xq=1")
        compose.onNodeWithText("打开链接").performScrollTo().performClick()
        assertEquals(listOf("https://jwxt.xjtu.edu.cn/cjcx?xq=1"), opened)
        // 未授权：轻提示去哪儿开，但不拦着打开
        assertEquals(1, briefs.size)
        assertTrue(briefs.single().contains("去系统设置"))
    }

    @Test fun httpSchoolLinkIsUpgradedToHttpsWhenOpenedFromInput() {
        val opened = mutableListOf<String>()
        setScreen(SchoolLinksSummary(SchoolLinksStatus.ACTIVE, 2, 2), onOpen = { opened += it })
        typeLink("http://jwxt.xjtu.edu.cn/cjcx?xq=1")
        compose.onNodeWithText("打开链接").performScrollTo().performClick()
        // http 的学校链接也接受，但交给内置浏览器的已是 https 地址
        assertEquals(listOf("https://jwxt.xjtu.edu.cn/cjcx?xq=1"), opened)
    }

    @Test fun activeStateOpensWithoutHint() {
        val opened = mutableListOf<String>()
        setScreen(SchoolLinksSummary(SchoolLinksStatus.ACTIVE, 2, 2), onOpen = { opened += it })
        compose.onNodeWithText("已设为默认打开方式").assertIsDisplayed()
        typeLink("https://ywtb.xjtu.edu.cn/")
        compose.onNodeWithText("打开链接").performScrollTo().performClick()
        assertEquals(listOf("https://ywtb.xjtu.edu.cn/"), opened)
        assertTrue(briefs.isEmpty())
    }

    @Test fun inactiveStateExplainsDomainOccupationInsteadOfOnlyGreySwitch() {
        var settings = 0
        setScreen(SchoolLinksSummary(SchoolLinksStatus.INACTIVE, 0, 2), onSettings = { settings++ })
        compose.onNodeWithText("还没设为默认打开").assertExists()
        // 明确文案：先关闭其他应用的『打开支持的链接』，再回来启用本应用
        compose.onNodeWithText(SCHOOL_LINKS_OCCUPIED_HINT + "。").assertExists()
        compose.onNodeWithText("去系统设置开启").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, settings) }
    }

    @Test fun tipsExplainDefaultOpenAndVendorDifferences() {
        setScreen(SchoolLinksSummary(SchoolLinksStatus.ACTIVE, 2, 2))
        compose.onNodeWithText("开启后会怎样").assertExists()
        // 说明里不能再说「只对 https 链接生效」：http 学校链接也接并升级成 https
        compose.onNodeWithText("只对 xjtu.edu.cn 和它的子域名", substring = true).assertExists()
        compose.onNodeWithText("带 https:// 或 http:// 的学校链接都接", substring = true).assertExists()
        // 旧说法不能残留：原文案「…的 https 链接生效；其它网站、http 链接照旧由原来的应用打开」不能再出现
        compose.onAllNodesWithText("https 链接生效", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("http 链接照旧", substring = true).assertCountEquals(0)
        compose.onNodeWithText("怎么开启").performScrollTo().assertExists()
        compose.onNodeWithText("不同手机，入口和叫法不一样").performScrollTo().assertExists()
        listOf("三星（One UI）", "小米 / 红米", "华为", "OPPO / 一加 / realme", "vivo / iQOO").forEach {
            compose.onNodeWithText(it).performScrollTo().assertExists()
        }
    }

    @Test fun enableStepsRequireApprovingTheSchoolDomainsNotJustTheMasterSwitch() {
        setScreen(SchoolLinksSummary(SchoolLinksStatus.INACTIVE, 0, 2))
        // 只开总开关不会生效：必须把 xjtu.edu.cn 与 *.xjtu.edu.cn 逐条批准，状态才可能变成「已设为默认打开方式」
        compose.onNodeWithText("xjtu.edu.cn 和 *.xjtu.edu.cn 都加进来", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("只打开它还不够", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("两个域名都批准后才会显示「已设为默认打开方式」", substring = true).performScrollTo().assertExists()
        // 厂商差异说明里不能再出现「只有总开关，打开它即可」这种把总开关说成充分的说法
        compose.onNodeWithText("只开总开关不会生效", substring = true).performScrollTo().assertExists()
    }
}
