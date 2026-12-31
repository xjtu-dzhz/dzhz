package com.xjtu.toolbox.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.platform.showFailure
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.lists.SettingsCard
import io.github.dzhz.ui.lists.SmallTitle
import io.github.dzhz.ui.lists.SwitchPreference
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.launch

/**
 * Pure Xiaoyi Scene (`Intents Kit` / `InsightIntent`) study nudge settings section.
 * Intentionally excludes any generic focus timer or LiveView capsule controls.
 */
@Composable
internal fun KtorStudyXiaoyiSection(platform: KtorMobilePlatform) {
    if (!platform.studyXiaoyiSupported()) return
    val s = DataStrings.current
    val scope = rememberCoroutineScope()
    var enabled by remember(platform) { mutableStateOf(platform.studyXiaoyiEnabled()) }
    var updating by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        SmallTitle(s.ktorStudyXiaoyiTitle)
        SettingsCard {
            SwitchPreference(
                title = s.ktorStudyXiaoyiToggleTitle,
                checked = enabled,
                summary = s.ktorStudyXiaoyiToggleSummary,
                onCheckedChange = { target ->
                    if (updating) return@SwitchPreference
                    updating = true
                    scope.launch {
                        val ok = platform.setStudyXiaoyiEnabled(target)
                        if (ok) {
                            enabled = target
                        } else {
                            showFailure(s.ktorStudyXiaoyiSyncFailed)
                        }
                        updating = false
                    }
                },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(s.ktorStudyXiaoyiGuideTitle, style = DzhzTheme.type.small, color = DzhzTheme.colors.ink)
                Text(s.ktorStudyXiaoyiGuideStep1, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
                Text(s.ktorStudyXiaoyiGuideStep2, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
                Text(s.ktorStudyXiaoyiGuideStep3, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
                Text(
                    s.ktorStudyXiaoyiPrivacyNote,
                    modifier = Modifier.padding(top = 4.dp),
                    style = DzhzTheme.type.note,
                    color = DzhzTheme.colors.muted,
                )
            }
        }
    }
}
