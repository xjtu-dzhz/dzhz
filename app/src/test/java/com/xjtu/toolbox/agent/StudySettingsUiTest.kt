package com.xjtu.toolbox.agent

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.xjtu.toolbox.testing.ComposeTestApplication
import com.xjtu.toolbox.ui.overlay.OverlayHost
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class, qualifiers = "w360dp-h800dp")
@LooperMode(LooperMode.Mode.PAUSED)
class StudySettingsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun experimentalChoiceIsConfirmedAndEndsWithSettingsPage() {
        compose.setContent { MiuixTheme { OverlayHost { PidaiPushPreferences() } } }
        val toggle = compose.onNodeWithContentDescription("无障碍检测（实验性），高敏感权限")
        compose.onNodeWithText("未开启").assertExists()
        toggle.assertDoesNotExist()
        compose.onNodeWithText("小岱督学").performClick()
        compose.onNodeWithText("选择应用").assertExists()
        compose.onNodeWithText("实验性").assertExists()
        compose.onNodeWithText("高敏感权限，停止督学后需手动撤销").assertExists()
        compose.onNodeWithText("说好的只看一眼呢？").performClick()
        compose.onNodeWithText("小岱探头，学习进度如何？").assertExists()
        toggle.assertIsOff().performClick()
        compose.onNodeWithText("取消").performClick()
        toggle.assertIsOff().performClick()
        compose.onNodeWithText("同意并切换").performClick()
        toggle.assertIsOn()
        compose.runOnIdle { assertFalse(StudyReminderService.running) }
        compose.onNodeWithContentDescription("返回").performClick()
        toggle.assertDoesNotExist()
        compose.onNodeWithText("小岱督学").performClick()
        toggle.assertIsOff()
    }
}
