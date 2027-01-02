package com.xjtu.toolbox.legal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.platform.readBundledText
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import com.xjtu.toolbox.ui.markdown.GithubMarkdown
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.LoadingState
import io.github.dzhz.ui.lists.ArrowPreference
import io.github.dzhz.ui.overlay.RoundSheet
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.CancellationException

/** 用户协议和隐私政策的全文，随包文本，见 `docs/bundled-content.md`。 */
internal enum class LegalDocument(val file: String) {
    TERMS("terms-of-service.md"),
    PRIVACY("privacy-policy.md"),
}

/** 账号要经过服务端登录的端（网页版）给 true：要点里「密码只存在本机」那条换一种说法。 */
val LocalSignsInThroughServer = staticCompositionLocalOf { false }

/** 按一级标题拆开，逐节显示，长文打开时不用一次排完。 */
internal fun legalSections(markdown: String): List<String> =
    markdown.split(Regex("\n(?=# )")).map { it.trim() }.filter { it.isNotEmpty() }

/**
 * 要点和两份全文的入口。首次打开页和「设置 → 关于」共用，用户同意的和之后看到的是同一份。
 *
 * 改正文时同时核对要点。需要老用户重新确认的，递增 `CredentialStore.CURRENT_EULA_VERSION` 和 `SettingsStore.EULA_VERSION`。
 */
@Composable
fun LegalSummary(modifier: Modifier = Modifier) {
    val strings = SettingsStrings.current
    var reading by remember { mutableStateOf<LegalDocument?>(null) }
    val points = listOf(
        strings.eulaPointUnofficialTitle to strings.eulaPointUnofficialBody,
        strings.eulaPointSchoolTitle to strings.eulaPointSchoolBody,
        if (LocalSignsInThroughServer.current) strings.eulaPointServerTitle to strings.eulaPointServerBody
        else strings.eulaPointPasswordTitle to strings.eulaPointPasswordBody,
        strings.eulaPointRulesTitle to strings.eulaPointRulesBody,
        strings.eulaPointPermissionTitle to strings.eulaPointPermissionBody,
        strings.eulaPointAgentTitle to strings.eulaPointAgentBody,
        strings.eulaPointUsageTitle to strings.eulaPointUsageBody,
        strings.eulaPointCrashTitle to strings.eulaPointCrashBody,
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SolidCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                points.forEach { (title, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(title, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold, color = DzhzTheme.colors.ink)
                        Text(body, style = DzhzTheme.type.small, color = DzhzTheme.colors.muted, lineHeight = 20.sp)
                    }
                }
            }
        }
        SolidCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
            Column {
                ArrowPreference(title = strings.eulaTermsTitle, summary = strings.eulaFullText, onClick = { reading = LegalDocument.TERMS })
                ArrowPreference(title = strings.eulaPrivacyTitle, summary = strings.eulaFullText, onClick = { reading = LegalDocument.PRIVACY })
            }
        }
    }
    RoundSheet(
        reading,
        onDismissRequest = { reading = null },
        title = { if (it == LegalDocument.TERMS) strings.eulaTermsTitle else strings.eulaPrivacyTitle },
    ) { LegalText(it) }
}

@Composable
private fun LegalText(document: LegalDocument) {
    var sections by remember(document) { mutableStateOf<List<String>?>(null) }
    var failed by remember(document) { mutableStateOf(false) }
    var attempt by remember(document) { mutableIntStateOf(0) }
    // 网页版要下载，可能失败
    LaunchedEffect(document, attempt) {
        failed = false
        try {
            sections = legalSections(readBundledText(document.file))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val shown = sections
    when {
        shown != null -> LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(shown) { GithubMarkdown(it, textStyle = DzhzTheme.type.small.copy(lineHeight = 21.sp)) }
        }
        failed -> ErrorState(SettingsStrings.current.eulaLoadFailed, onRetry = { attempt++ }, compact = true)
        else -> LoadingState(message = null, compact = true)
    }
}
