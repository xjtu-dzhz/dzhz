package com.xjtu.toolbox.sports

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.xjtu.toolbox.fitness.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h800dp")
@LooperMode(LooperMode.Mode.PAUSED)
class SportsReviewUiTest {
    @get:Rule val compose = createComposeRule()
    private val recent = FitnessYear("2025", "2025 学年", true)
    private val older = FitnessYear("2024", "2024 学年", false)
    private fun score(year: String) = FitnessScore("", "", "80", "良好", "", "", "", "",
        listOf(FitnessItem("肺活量", "$year 成绩", "良好", "green")))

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
