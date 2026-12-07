package com.xjtu.toolbox.termreport

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.jwapp.ScoreItem
import com.xjtu.toolbox.jwapp.StoreJwappScoreCache
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.initAndroidPlatform
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.testing.ComposeTestApplication
import com.xjtu.toolbox.util.AppJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.nav.transition.navGraphicsTransition
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class, qualifiers = "w360dp-h800dp")
@LooperMode(LooperMode.Mode.PAUSED)
class TermReportNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun returningBeforeScoresAreCachedRefreshesTheViewerAndPreservesTheArchive() {
        val context = RuntimeEnvironment.getApplication()
        initAndroidPlatform(context)
        val account = AccountContext.activeAccountId
        val env = AndroidTermReportEnv(context)
        val term = KnownTerm("2018-2019-1", "测试学期", "2018-09-03", "2019-01-06", 18)
        val later = KnownTerm("2018-2019-2", "后续学期", "2019-02-25", "2019-06-30", 18)
        keyValueStore("term_report_terms").putString("terms", AppJson.encodeToString(listOf(term, later)))
        val originalHtml = "<html>旧报告中的校园卡流水</html>"
        val originalSnapshot = "旧报告中的校园卡流水"
        val originalMeta = TermReportMeta("旧报告", "¥200")
        TermReportStore.save(env, term.code, originalHtml, originalSnapshot, originalMeta)
        val stack = navBackStackOf(AppRoute.TermReport)
        val goBack = { stack.removeAt(stack.lastIndex); Unit }

        compose.setContent {
            MiuixTheme {
                NavDisplay(backStack = stack, onBack = goBack, transition = navGraphicsTransition(opaqueDepth = 0.75f) {}) {
                    entry<AppRoute.TermReport> {
                        TermReportScreen(onBack = {}, onAskAgent = {}, onNavigate = { stack.add(it) })
                    }
                    entry<AppRoute.JwappScore> {
                        BasicText("返回学期总结", Modifier.clickable(onClick = goBack))
                    }
                }
            }
        }

        compose.onNodeWithText(termLabel(term.code)).performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("去加载成绩").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("去加载成绩").performClick()
        compose.onNodeWithText("返回学期总结").assertExists()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("按最新数据刷新").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("返回学期总结").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("去加载成绩").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("按最新数据刷新").assertIsNotEnabled()
        runBlocking {
            StoreJwappScoreCache(env.cache(account)).write(listOf(
                TermScore(term.code, scoreList = listOf(
                    ScoreItem(courseName = "回填成绩", score = "95", scoreValue = 95.0, coursePoint = 3.0),
                )),
            ))
        }

        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("去加载成绩").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("正在刷新报告…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithContentDescription("按最新数据刷新").assertIsEnabled()
        compose.onNodeWithText("往期回顾（支持随时刷新补全）").assertDoesNotExist()
        assertEquals(originalHtml, TermReportStore.load(env, term.code))
        assertEquals(originalSnapshot, TermReportStore.agentSnapshot(env, term.code))
        assertEquals(originalMeta, TermReportStore.meta(env, term.code))
    }

    @Test
    fun fillDialogShowsOverallProgressAndKeepsCancelAvailableAfterSkipping() {
        val skipping = mutableStateOf(false)
        var cancelled = false
        compose.setContent {
            MiuixTheme {
                FillOverlay(
                    steps = listOf(FillStep("grades", "成绩", FillState.DONE), FillStep("fitness", "体测", FillState.RUNNING)),
                    skipping = skipping.value,
                    onSkip = { skipping.value = true },
                    onCancel = { cancelled = true },
                )
            }
        }
        compose.onNodeWithText("正在读取体测…  1/2").assertExists()
        compose.onNodeWithText("跳过补齐").performClick()
        compose.onNodeWithText("正在整理报告…  1/2").assertExists()
        compose.onNodeWithText("跳过补齐").assertIsNotEnabled()
        compose.onNodeWithText("取消").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(true, cancelled) }
    }
}
