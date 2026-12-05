package com.xjtu.toolbox.sports

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.xjtu.toolbox.fitness.*
import com.xjtu.toolbox.testing.ComposeTestApplication
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class, qualifiers = "w360dp-h800dp")
@LooperMode(LooperMode.Mode.PAUSED)
class SportsReviewUiTest {
    @get:Rule val compose = createComposeRule()
    private val recent = FitnessYear("2025", "2025 学年", true)
    private val older = FitnessYear("2024", "2024 学年", false)
    private fun score(year: String) = FitnessScore("", "", "80", "良好", "", "", "", "",
        listOf(FitnessItem("肺活量", "$year 成绩", "良好", "green")))

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun damagedJournalRecoveryRequiresSchoolReviewAndExplicitRiskAcceptance() {
        val source = CampusSportsViewModelTest.FakeSource()
        val journal = SportsWriteJournal().apply { write("synthetic damaged journal") }
        val vm = CampusSportsViewModel(source, SportsWriteStore(journal))
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(com.xjtu.toolbox.ui.components.LocalReducedEffects provides true) {
                    SportsPageScaffold(vm, vm.destination, {})
                }
            }
        }
        compose.onNodeWithText("恢复损坏日志").performScrollTo().performClick()
        compose.onNodeWithText("解除本机限制").assertIsNotEnabled()
        compose.onAllNodes(isToggleable())[0].performScrollTo().performClick()
        compose.onNodeWithText("解除本机限制").assertIsNotEnabled()
        compose.onAllNodes(isToggleable())[1].performScrollTo().performClick()
        val screenshot = compose.onNodeWithText("解除本机办理限制？").onParent().captureToImage().asAndroidBitmap()
        val image = java.io.File("build/reports/issue-804/local-write-release.png")
        requireNotNull(image.parentFile).mkdirs()
        image.outputStream().use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        compose.onNodeWithText("解除本机限制").assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle {
            org.junit.Assert.assertFalse(vm.writeUncertain)
            org.junit.Assert.assertNull(SportsWriteStore(journal).read())
            assertEquals(0, source.writes)
        }
    }

    @Test fun switchingAccountsDiscardsTheOldRecoveryDialogAndConsent() {
        val firstStore = SportsWriteStore(SportsWriteJournal().apply { write("same corrupt bytes") })
        val secondStore = SportsWriteStore(SportsWriteJournal().apply { write("same corrupt bytes") })
        val first = CampusSportsViewModel(CampusSportsViewModelTest.FakeSource(), firstStore)
        val second = CampusSportsViewModel(CampusSportsViewModelTest.FakeSource(), secondStore)
        var current by mutableStateOf(first)
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(com.xjtu.toolbox.ui.components.LocalReducedEffects provides true) {
                    SportsPageScaffold(current, current.destination, {})
                }
            }
        }
        compose.onNodeWithText("恢复损坏日志").performClick()
        compose.onAllNodes(isToggleable())[0].performScrollTo().performClick()
        compose.runOnIdle { current = second }
        compose.onNodeWithText("解除本机办理限制？").assertDoesNotExist()
        compose.onNodeWithText("恢复损坏日志").performClick()
        compose.onAllNodes(isToggleable())[0].assertIsOff()
        compose.onAllNodes(isToggleable())[1].assertIsOff()
        compose.onNodeWithText("解除本机限制").assertIsNotEnabled()
        compose.runOnIdle {
            org.junit.Assert.assertNotNull(firstStore.read())
            org.junit.Assert.assertNotNull(secondStore.read())
        }
    }

    @Test fun exemptionRecordsRemainAccessibleWhenTheApplicationFormFails() {
        val source = object : CampusSportsSource by CampusSportsViewModelTest.FakeSource() {
            override suspend fun exemptionForm(): SportsExemptionForm = error("测试：学年接口不可用")
        }
        val vm = CampusSportsViewModel(source)
        compose.runOnIdle { vm.open(SportsDestination.ExemptionForm) }
        compose.setContent { MiuixTheme { SportsPageScaffold(vm, vm.destination, {}) } }
        compose.waitUntil { vm.state.error != null }
        compose.onNodeWithText("申请记录").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(SportsDestination.Exemptions, vm.destination) }
    }

    @Test fun exemptionDraftSurvivesRecordsNavigationWithoutSavingImageDataInTheBundle() {
        val vm = CampusSportsViewModel(CampusSportsViewModelTest.FakeSource())
        var form by mutableStateOf(SportsExemptionForm("2026", false, true, false))
        var records by mutableStateOf(false)
        val materials = vm.exemptionMaterials(form)
        compose.setContent {
            MiuixTheme {
                val saved = rememberSaveableStateHolder()
                if (records) TextButton("返回申请", { records = false })
                else saved.SaveableStateProvider("form") {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        TextButton("申请记录", { records = true })
                        SportsExemptionForm(form, vm)
                    }
                }
            }
        }
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("合成申请草稿")
        compose.onAllNodes(isToggleable()).onFirst().performScrollTo().performClick()
        compose.runOnIdle { materials.photos = listOf("synthetic-base64-image-kept-only-in-viewmodel") }
        compose.onNodeWithText("已选 1 / 3 张").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("申请记录").performScrollTo().performClick()
        compose.onNodeWithText("返回申请").performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().assertTextContains("合成申请草稿")
        compose.onAllNodes(isToggleable()).onFirst().assertIsOn()
        compose.onNodeWithText("已选 1 / 3 张").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("申请记录").performScrollTo().performClick()
        compose.runOnIdle { form = form.copy(year = "2025") }
        compose.onNodeWithText("返回申请").performClick()
        compose.onAllNodesWithText("合成申请草稿").assertCountEquals(0)
        compose.onAllNodes(isToggleable()).onFirst().assertIsOff()
        compose.onNodeWithText("已选 0 / 3 张").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(emptyList<String>(), vm.exemptionMaterials(form.copy(year = "2025")).photos)
            assertEquals(emptyList<String>(), CampusSportsViewModel(CampusSportsViewModelTest.FakeSource()).exemptionMaterials(form).photos)
            vm.enter(SportsDestination.ExemptionForm)
            assertEquals(emptyList<String>(), vm.exemptionMaterials(form).photos)
        }
    }

    @Test fun customBookingDateIsSelectedInsteadOfTheAllDatesTab() {
        val vm = CampusSportsViewModel(CampusSportsViewModelTest.FakeSource())
        val target = SportsDestination.Slots("plan", "location", "2026-12-08")
        compose.setContent {
            MiuixTheme {
                androidx.compose.foundation.lazy.LazyColumn {
                    sportsSlotFilters(listOf("2026-12-05"), target, vm)
                }
            }
        }
        compose.onNodeWithText("2026-12-08").assertIsSelected()
        compose.onNodeWithText("全部可预约日期").assertIsNotSelected()
    }

    @Test fun customBookingDateKeepsAllDatesEntryWhenTheSchoolReturnsNoDates() {
        val vm = CampusSportsViewModel(CampusSportsViewModelTest.FakeSource())
        val target = SportsDestination.Slots("plan", "location", "2026-12-08")
        compose.setContent {
            MiuixTheme {
                androidx.compose.foundation.lazy.LazyColumn {
                    sportsSlotFilters(emptyList(), target, vm)
                }
            }
        }
        compose.onNodeWithText("全部可预约日期").assertExists().assertIsNotSelected()
        compose.onNodeWithText("2026-12-08").assertIsSelected()
    }

    @Test fun returningFromAnItemRestoresTheSelectedAcademicYear() {
        val source = object : FitnessSource {
            override suspend fun years() = listOf(recent, older)
            override suspend fun score(yearNum: String) = this@SportsReviewUiTest.score(yearNum)
        }
        var detail by mutableStateOf(false)
        compose.setContent {
            MiuixTheme {
                val saved = rememberSaveableStateHolder()
                if (detail) TextButton("返回成绩", { detail = false })
                else saved.SaveableStateProvider("fitness") {
                    FitnessScreen(source, {}, onItemClick = { year, _ ->
                        assertEquals(older, year)
                        detail = true
                    })
                }
            }
        }
        compose.onNodeWithText("2025 成绩").assertExists()
        compose.onNodeWithContentDescription("切换学年").performClick()
        compose.onNodeWithText(older.name).performClick()
        compose.onNodeWithText("2024 成绩").assertExists()
        compose.onNodeWithText("肺活量").performClick()
        compose.onNodeWithText("返回成绩").performClick()
        compose.onNodeWithText("2024 成绩").assertExists()
        compose.onNodeWithText("2025 成绩").assertDoesNotExist()
    }

    @Test fun oldItemsCannotOpenNewYearDetailsWhileTheNewScoreIsLoading() {
        val wait = CompletableDeferred<Unit>()
        val source = object : FitnessSource {
            override suspend fun years() = listOf(recent, older)
            override suspend fun score(yearNum: String): FitnessScore {
                if (yearNum == older.yearNum) wait.await()
                return this@SportsReviewUiTest.score(yearNum)
            }
        }
        var opened = 0
        compose.setContent { MiuixTheme { FitnessScreen(source, {}, onItemClick = { _, _ -> opened++ }) } }
        compose.onNodeWithText("2025 成绩").assertExists()
        compose.onNodeWithContentDescription("切换学年").performClick()
        compose.onNodeWithText(older.name).performClick()
        compose.onNodeWithText("肺活量").assertIsNotEnabled().performClick()
        compose.runOnIdle { assertEquals(0, opened); wait.complete(Unit) }
        compose.onNodeWithText("2024 成绩").assertExists()
        compose.onNodeWithText("肺活量").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }
}
