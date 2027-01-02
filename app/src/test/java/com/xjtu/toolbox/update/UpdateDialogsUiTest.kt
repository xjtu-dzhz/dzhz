package com.xjtu.toolbox.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.xjtu.toolbox.app.l10n.AppStrings
import com.xjtu.toolbox.settings.ChangelogDialog
import com.xjtu.toolbox.settings.ChangelogGroup
import com.xjtu.toolbox.settings.ParsedChangelogVersion
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import com.xjtu.toolbox.testing.ComposeTestApplication
import io.github.dzhz.ui.motion.LocalReducedEffects
import io.github.dzhz.ui.overlay.OverlayHost
import io.github.dzhz.ui.theme.DzhzTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 说明很长时：按钮不用滑就看得见，各组和较早的版本点开才显示。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class, qualifiers = "w360dp-h800dp")
class UpdateDialogsUiTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            DzhzTheme { CompositionLocalProvider(LocalReducedEffects provides true) { OverlayHost { content() } } }
        }
        compose.waitForIdle()
    }

    private fun open(title: String, item: String) {
        compose.onNodeWithText(item).assertDoesNotExist()
        compose.onNodeWithText(title).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(item).performScrollTo().assertIsDisplayed()
    }

    @Test fun `更新后的弹窗：重点直接显示，分组和较早的版本折叠，按钮固定`() {
        val newest = ParsedChangelogVersion(
            version = "9.1.0",
            items = List(30) { "🎨" to "重点 $it" },
            groups = listOf(ChangelogGroup("小岱", listOf("🐾" to "组里的一条"))),
        )
        val older = ParsedChangelogVersion("9.0.0", listOf("🔧" to "旧版本的一条"))
        show { ChangelogDialog(listOf(newest, older), show = true, onDismiss = {}) }

        compose.onNodeWithText("重点 0").assertIsDisplayed()
        compose.onNodeWithText("重点 29").assertIsNotDisplayed()
        compose.onNodeWithText(SettingsStrings.current.changelogGotIt).assertIsDisplayed()
        open("小岱", "组里的一条")
        open("v9.0.0", "旧版本的一条")
        compose.onNodeWithText(SettingsStrings.current.changelogGotIt).assertIsDisplayed()
    }

    @Test fun `发现新版本的弹窗：说明再长，下载按钮也不用滑到底`() {
        val info = AppUpdateInfo(
            version = "9.1.0",
            notes = (0 until 80).joinToString("\n") { "- 说明 $it" },
            downloadUrl = "https://example.com/app.apk",
            releaseUrl = "https://example.com",
        )
        show { AutoUpdateDialog(info, onDismiss = {}) }

        compose.onNodeWithText(AppStrings.current.updateDownloadAndInstall).assertIsDisplayed()
        compose.onNodeWithText(AppStrings.current.updateRemindLater).assertIsDisplayed()
    }
}
