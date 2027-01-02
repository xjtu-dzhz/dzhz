package com.xjtu.toolbox.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.community.l10n.CommunityStrings
import com.xjtu.toolbox.community.l10n.CommunityStringsTable
import io.github.dzhz.ui.controls.AppFilterChip
import io.github.dzhz.ui.controls.ButtonPhase
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.NoticeBar
import io.github.dzhz.ui.feedback.NoticeTone
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 反馈后端的 `contact` 一格最长 200 字。 */
private const val CONTACT_MAX = 200
private const val INTRO_MIN = 5

/**
 * 申请的正文。后台「加入申请」页按这几个【标题】拆开显示（`dzhz-server` 的 `join-requests.tsx`），改名要两边一起改；
 * 所以标题固定用中文，不跟界面语言走。没填的不写。
 */
internal fun joinUsContent(dev: Boolean, mod: Boolean, other: Boolean, intro: String, experience: String, github: String): String = listOf(
    "想做什么" to listOfNotNull("开发".takeIf { dev }, "社区管理".takeIf { mod }, "设计、测试与翻译".takeIf { other }).joinToString("、"), // l10n-ignore
    "自我介绍" to intro, // l10n-ignore
    "相关经验" to experience, // l10n-ignore
    "GitHub" to github.trim().removePrefix("@"),
).filter { it.second.isNotBlank() }.joinToString("\n\n") { (title, text) -> "【$title】\n${text.trim()}" }

/**
 * 正在填的申请。只在内存里：退出页面再进来还在，发送中也认得，不会再交出一份；
 * 联系方式不落盘，所以整张表都不存。
 */
internal object JoinUsDraft {
    var dev by mutableStateOf(false)
    var mod by mutableStateOf(false)
    var other by mutableStateOf(false)
    var intro by mutableStateOf("")
    var experience by mutableStateOf("")
    var contact by mutableStateOf("")
    var github by mutableStateOf("")
    var sending by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var sentTicket by mutableStateOf<String?>(null)

    /** 能发就返回 true，不能发的原因放进 [error]。 */
    fun check(strings: CommunityStringsTable): Boolean {
        error = when {
            !dev && !mod && !other -> strings.joinUsNeedTeam
            intro.trim().length < INTRO_MIN -> strings.joinUsNeedIntro
            contact.isBlank() -> strings.joinUsNeedContact
            else -> null
        }
        return error == null
    }

    suspend fun send(source: FeedbackSource) {
        sending = true
        runCatching {
            FeedbackStore.send(source, FeedbackStore.JOIN_US, joinUsContent(dev, mod, other, intro, experience, github), contact = contact.trim())
        }.onSuccess {
            sentTicket = it
            dev = false
            mod = false
            other = false
            intro = ""
            experience = ""
            contact = ""
            github = ""
        }.onFailure { error = CommunityStrings.current.joinUsFailed }
        sending = false
    }
}

/** 设置页的「加入我们」一页；反馈后端没配时为 null，整条不出现。各端外壳只交取数，不写界面。 */
fun joinUsPageOf(source: FeedbackSource): (@Composable () -> Unit)? = if (source.isConfigured) ({ JoinUsForm(source) }) else null

/**
 * 「加入我们」的申请表，外壳、顶栏和滚动由打开它的页面给：设置的「关于」和反馈中心的「提反馈」，填到一半的内容两边通用。
 * 申请当一条工单交给反馈后端，不公开；联系方式单独一格，不写进正文，本机也不留。回复在「我的反馈」里看。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JoinUsForm(source: FeedbackSource) {
    val strings = CommunityStrings.current
    val scope = rememberCoroutineScope()
    val form = JoinUsDraft

    Column(
        Modifier.widthIn(max = 720.dp).fillMaxWidth().imePadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(strings.joinUsNote, style = DzhzTheme.type.small, color = DzhzTheme.colors.muted, modifier = Modifier.padding(horizontal = 4.dp))
        form.sentTicket?.let { NoticeBar(strings.sentReceiptBody(it), title = strings.sentReceiptTitle, tone = NoticeTone.Success) }
        SolidCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Question(strings.joinUsTeams) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppFilterChip(form.dev, { form.dev = !form.dev }, strings.joinUsTeamDev, multi = true)
                        AppFilterChip(form.mod, { form.mod = !form.mod }, strings.joinUsTeamMod, multi = true)
                        AppFilterChip(form.other, { form.other = !form.other }, strings.joinUsTeamOther, multi = true)
                    }
                }
                Answer(strings.joinUsIntro, strings.joinUsIntroHint, form.intro, { form.intro = it }, lines = 4)
                Answer(strings.joinUsExperience, strings.joinUsExperienceHint, form.experience, { form.experience = it }, lines = 3)
                Answer(strings.joinUsContact, strings.joinUsContactHint, form.contact, { form.contact = it.take(CONTACT_MAX) })
                Answer(strings.joinUsGithub, "", form.github, { form.github = it })
            }
        }
        form.error?.let { Text(it, style = DzhzTheme.type.small, color = DzhzTheme.colors.danger, modifier = Modifier.padding(horizontal = 4.dp)) }
        PillButton(
            strings.joinUsSubmit,
            // 请求发出去就收不回：退出页面也等它回来，把工单记下，不然看不到回复
            { if (!form.sending && form.check(strings)) scope.launch { withContext(NonCancellable) { form.send(source) } } },
            Modifier.fillMaxWidth(), primary = true,
            phase = if (form.sending) ButtonPhase.Busy else ButtonPhase.Idle, busyText = strings.sendingShort,
        )
    }
}

@Composable
private fun Question(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(title)
        content()
    }
}

/** 一问一答；[lines] 大于 1 是多行。 */
@Composable
private fun Answer(title: String, hint: String, value: String, onChange: (String) -> Unit, lines: Int = 1) = Question(title) {
    TextField(
        value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = title },
        label = hint, useLabelAsPlaceholder = true, singleLine = lines == 1, minLines = lines,
    )
}
