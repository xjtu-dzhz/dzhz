package com.xjtu.toolbox.profile

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.l10n.AccountStrings
import com.xjtu.toolbox.hello.HelloProfile
import com.xjtu.toolbox.platform.rememberCopyText
import com.xjtu.toolbox.platform.rememberPhoneDialer
import com.xjtu.toolbox.ui.PrivateThings
import com.xjtu.toolbox.util.toDialableTels
import com.xjtu.toolbox.util.withXianAreaCode
import io.github.dzhz.ui.adaptive.AdaptiveTwoColumns
import io.github.dzhz.ui.controls.Avatar
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Tag
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.LoadingState
import io.github.dzhz.ui.feedback.overScrollVertical
import io.github.dzhz.ui.glass.GlassTopAppBar
import io.github.dzhz.ui.glass.glassSource
import io.github.dzhz.ui.glass.glassTop
import io.github.dzhz.ui.glass.rememberGlassTopAppBarScrollBehavior
import io.github.dzhz.ui.glass.rememberPageGlass
import io.github.dzhz.ui.glass.rememberReportedScrollState
import io.github.dzhz.ui.input.copyOnLongPress
import io.github.dzhz.ui.lists.FieldRow
import io.github.dzhz.ui.motion.enterOnce
import io.github.dzhz.ui.nav.RecedingBody
import io.github.dzhz.ui.overlay.MenuMorph
import io.github.dzhz.ui.overlay.AppDropdownMenu
import io.github.dzhz.ui.page.AppPageScaffold
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 学工档案取数失败原因分类，用于展示对应提示。
 */
enum class StudentInfoError {
    VERIFICATION_REQUIRED,
    AUTH_EXPIRED,
    UNAVAILABLE,
}

/**
 * 个人档案页（#857）。两个来源合成一份：hello.xjtu.edu.cn 给身份与老师，学工系统「基本信息」给其余字段（#721）。
 * 同一个值两边都有时以 hello 为准，学工那条不再重复列出。
 *
 * 学工字段分两级：公开直接显示；个人打码、点开看全。不收的栏目见 [StudentInfoPrivacy]。
 * 落盘的只有公开级（打开先显示、没网也能看），个人级每次现取、只活在内存里。
 */
@Composable
fun StudentInfoScreen(
    accountId: String,
    initialProfile: HelloProfile?,
    loadProfile: suspend () -> HelloProfile?,
    cachedDoc: () -> StudentInfoDoc?,
    fetchDoc: suspend (interactive: Boolean) -> StudentInfoDoc?,
    savePublicDoc: (StudentInfoDoc) -> Unit,
    onBack: () -> Unit,
    io: CoroutineDispatcher = Dispatchers.Default,
    classifyError: (Exception) -> StudentInfoError = { StudentInfoError.UNAVAILABLE },
    retryProfile: (suspend () -> HelloProfile?)? = null,
    onReportSnapshot: (@Composable (HelloProfile?, List<Pair<String, String>>) -> Unit)? = null,
) {
    val strings = AccountStrings.current
    var profile by remember(accountId) { mutableStateOf(initialProfile) }
    var profileChecked by remember(accountId) { mutableStateOf(false) }
    LaunchedEffect(accountId) {
        val loaded = loadProfile()
        ensureActive()
        if (loaded != null) profile = loaded
        profileChecked = true
    }
    val p = profile?.takeIf { it.hasContent() }
    val ss = rememberStudentInfo(
        accountId = accountId,
        cachedDoc = cachedDoc,
        fetchDoc = fetchDoc,
        savePublicDoc = savePublicDoc,
        io = io,
        classifyError = classifyError,
    )
    // hello 已经展示的值：学工档案里值相同的那条不再重复
    val shown = remember(p) { p?.shownValues().orEmpty() }
    val sections = remember(ss.doc, shown, p?.cardId, strings) {
        ss.doc?.let { StudentInfoSections.of(it, shown, p?.cardId?.ifBlank { null }?.let { card -> strings.profileCampusCardNo to card }) }
    }

    onReportSnapshot?.invoke(p, sections?.public.orEmpty())

    val glass = rememberPageGlass()
    val scroll = rememberGlassTopAppBarScrollBehavior()
    AppPageScaffold(
        topBar = {
            GlassTopAppBar(
                strings.profileStudentInfoTitle,
                glass = glass,
                scrollBehavior = scroll,
                onBack = onBack,
            )
        },
        recedeBody = false,
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .nestedScroll(scroll.nestedScrollConnection)
                .overScrollVertical()
                .glassSource(glass),
        ) {
            RecedingBody {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberReportedScrollState(scroll))
                        .padding(horizontal = 16.dp)
                        .padding(
                            top = padding.glassTop(glass) + 12.dp,
                            bottom = padding.calculateBottomPadding() + 24.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val profileRetryScope = key(accountId) { rememberCoroutineScope() }
                    val currentRetryProfile by rememberUpdatedState(retryProfile)
                    var profileRetrying by remember(accountId) { mutableStateOf(false) }
                    val onRetryProfile: () -> Unit = {
                        val retry = currentRetryProfile
                        if (!profileRetrying && retry != null) {
                            profileRetrying = true
                            profileRetryScope.launch {
                                try {
                                    val loaded = retry()
                                    ensureActive()
                                    if (loaded != null) profile = loaded
                                } finally {
                                    profileRetrying = false
                                }
                            }
                        }
                    }
                    val hasPrimary = p != null || (profileChecked && retryProfile != null)
                    val hasSecondary = sections?.let {
                        it.public.isNotEmpty() || it.personal.isNotEmpty()
                    } == true || ss.loading || ss.error != null
                    val primaryColumn: @Composable ColumnScope.() -> Unit = {
                        if (p != null) {
                            IdentityCard(p, Modifier.enterOnce())
                            if (p.hasMentor()) MentorCard(p, Modifier.enterOnce())
                        } else if (profileChecked && retryProfile != null) {
                            ProfileRetryCard(retrying = profileRetrying, onRetry = onRetryProfile)
                        }
                    }
                    val secondaryColumn: @Composable ColumnScope.() -> Unit = {
                        if (sections != null) {
                            if (sections.public.isNotEmpty()) {
                                InfoCard(strings.profileEnrollmentSection, Modifier.enterOnce()) {
                                    FieldGrid(sections.public)
                                }
                            }
                            if (sections.personal.isNotEmpty()) {
                                InfoCard(strings.profileContactSection, Modifier.enterOnce()) {
                                    sections.personal.forEach { MaskedLine(it) }
                                }
                            }
                        }
                        // 只有公开缓存时，完整档案的加载提示和重试入口仍然可见。
                        when {
                            ss.loading -> InfoCard(null) { LoadingState(strings.profileLoadingStudentInfo, compact = true) }
                            ss.error != null -> InfoCard(null) {
                                ErrorState(ss.error.orEmpty(), onRetry = { ss.load(interactive = true) }, compact = true)
                            }
                        }
                    }
                    if (hasPrimary && hasSecondary) {
                        AdaptiveTwoColumns(
                            first = primaryColumn,
                            second = secondaryColumn,
                            modifier = Modifier.fillMaxWidth(),
                            spacing = 12.dp,
                            verticalSpacing = 12.dp,
                        )
                    } else if (hasPrimary) {
                        primaryColumn()
                    } else {
                        secondaryColumn()
                    }
                }
            }
        }
    }
}

/** 仅此按钮可触发个人信息系统的交互认证，学工重试不联动。 */
@Composable
private fun ProfileRetryCard(retrying: Boolean, onRetry: () -> Unit) {
    InfoCard(null) {
        ErrorState(
            title = AccountStrings.current.profileStudentInfoTitle,
            message = AccountStrings.current.profileFetchFailed,
            onRetry = onRetry,
            retrying = retrying,
            compact = true,
        )
    }
}

/** hello 上已经展示的原始值，用来给学工档案去重。 */
private fun HelloProfile.shownValues(): Set<String> = listOf(
    name, sno, departmentName, professionName, className, academyName, campusName, cardId,
    grade.takeIf { it > 0 }?.toString().orEmpty(), schoolingLen.takeIf { it > 0 }?.toString().orEmpty(),
).filter(String::isNotBlank).toSet()

private fun HelloProfile.gradeLine(): String = buildList {
    val strings = AccountStrings.current
    if (grade > 0) add(strings.profileGradeFmt(grade))
    if (schoolingLen > 0) add(strings.profileSchoolingLen(schoolingLen))
}.joinToString(" · ")

// ── 卡片 ────────────────────────────────────────────────────────────────

/** 身份卡：主题色渐变铺底，大字姓名、学号，学院专业一行，其余做成小胶囊。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdentityCard(p: HelloProfile, modifier: Modifier) {
    val cs = DzhzTheme.colors
    SolidCard(modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(p.name.ifBlank { "?" }, size = 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    if (p.name.isNotBlank()) {
                        Text(p.name, style = DzhzTheme.type.large, fontWeight = FontWeight.Bold, color = cs.ink)
                    }
                    if (p.sno.isNotBlank()) {
                        Text(p.sno, style = DzhzTheme.type.small, color = cs.muted)
                    }
                }
            }
            val major = listOf(p.departmentName, p.professionName).filter(String::isNotBlank).joinToString(" · ")
            if (major.isNotBlank()) {
                Text(major, style = DzhzTheme.type.body, fontWeight = FontWeight.Medium, color = cs.ink)
            }
            val chips = listOf(p.gradeLine(), p.className, p.academyName, p.campusName).filter(String::isNotBlank)
            if (chips.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    chips.forEach { chip -> Tag(chip) }
                }
            }
        }
    }
}

@Composable
private fun MentorCard(p: HelloProfile, modifier: Modifier) {
    val strings = AccountStrings.current
    InfoCard(strings.profileMyMentors, modifier) {
        if (p.counselorName.isNotBlank()) {
            MentorRow(strings.profileCounselor, p.counselorName, p.counselorOffice, p.counselorPhone)
        }
        if (p.classTeacherName.isNotBlank()) {
            MentorRow(strings.profileClassTeacher, p.classTeacherName, "", p.classTeacherPhone)
        }
    }
}

/** 圆角卡片：可选的小标题，内容按 12dp 间距排；内容高度变化时平滑过渡。 */
@Composable
private fun InfoCard(
    title: String?,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    SolidCard(
        modifier.fillMaxWidth().animateContentSize(),
        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = DzhzTheme.type.note,
                        fontWeight = FontWeight.Medium,
                        color = DzhzTheme.colors.muted,
                        modifier = Modifier.weight(1f),
                    )
                    trailing?.invoke()
                }
            }
            content()
        }
    }
}

/**
 * 字段排成格子：栏目名小字在上、值在下。短值两两并排，长值独占一行（纯排版，不按名字判断）。
 */
@Composable
private fun FieldGrid(fields: List<Pair<String, String>>) {
    val rows = remember(fields) {
        buildList<List<Pair<String, String>>> {
            var pending: Pair<String, String>? = null
            fields.forEach { f ->
                val short = f.second.length <= SHORT_VALUE && f.first.length <= SHORT_CAPTION
                when {
                    !short -> {
                        pending?.let { add(listOf(it)) }
                        pending = null
                        add(listOf(f))
                    }
                    pending == null -> pending = f
                    else -> {
                        add(listOf(pending, f))
                        pending = null
                    }
                }
            }
            pending?.let { add(listOf(it)) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { FieldCell(it, Modifier.weight(1f)) }
                if (row.size == 1 && row[0].second.length <= SHORT_VALUE) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private const val SHORT_VALUE = 10
private const val SHORT_CAPTION = 6

@Composable
private fun FieldCell(field: Pair<String, String>, modifier: Modifier) = FieldRow(
    field.first,
    field.second,
    modifier,
    stacked = true,
    copy = rememberCopyText(),
)

/** 个人级一行：默认打码，点一下看全（淡入淡出切换），再点收起。 */
@Composable
private fun MaskedLine(field: StudentInfoField) = FieldRow(
    field.caption,
    field.value,
    Modifier.fillMaxWidth(),
    stacked = true,
    // 设置里开了「隐藏手机号和证件号」时整个值用颗粒遮住，不露头尾几位
    veil = PrivateThings.Identity,
    masked = StudentInfoPrivacy.maskValue(field.value),
)

/**
 * 老师一行：身份小字、姓名，下面办公室和号码；有能拨的号码时右边一颗拨号钮（多个号码先选）。
 * 号码长按复制原文（保留分机号）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MentorRow(role: String, name: String, office: String, phone: String) {
    val strings = AccountStrings.current
    val cs = DzhzTheme.colors
    val dial = rememberPhoneDialer()
    val copy = rememberCopyText()
    val numbers = remember(phone) { phone.toDialableTels() }
    val shownPhone = remember(phone) { phone.withXianAreaCode() }
    var choosing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(role, style = DzhzTheme.type.note, color = cs.muted)
            Text(
                name,
                style = DzhzTheme.type.body,
                fontWeight = FontWeight.SemiBold,
                color = cs.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.copyOnLongPress(name, copy),
            )
            val sub = listOf(office, shownPhone).filter(String::isNotBlank).joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    style = DzhzTheme.type.note,
                    color = cs.muted,
                    modifier = Modifier.copyOnLongPress(shownPhone.ifBlank { office }, copy),
                )
            }
        }
        if (numbers.isNotEmpty()) {
            Box {
                PillButton(
                    strings.profileDial,
                    { if (numbers.size == 1) dial(numbers[0]) else choosing = true },
                    small = true,
                    tonal = true,
                    icon = Icons.Default.Call,
                    onLongClick = { copy(shownPhone) },
                )
                AppDropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }, morph = MenuMorph.FromTab) {
                    numbers.forEach { number ->
                        option(strings.profileDialNumber(number)) { dial(number) }
                    }
                }
            }
        }
    }
}

// ── 数据 ────────────────────────────────────────────────────────────────

/**
 * 学工档案在页面上的状态：先读公开级缓存，再现取整份。
 * 状态绑账号：切换账号时整个重建，旧账号的资料不会带过来。
 */
@Stable
internal class StudentInfoState(
    private val scope: CoroutineScope,
    private val fetch: suspend (interactive: Boolean) -> StudentInfoDoc?,
    private val save: (StudentInfoDoc) -> Unit,
    private val io: CoroutineDispatcher,
    private val classifyError: (Exception) -> StudentInfoError,
    cached: StudentInfoDoc?,
) {
    var doc by mutableStateOf(cached)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var pending: Job? = null
    private var generation = 0L

    /** 只有最新一次请求的结果算数。 */
    fun load(interactive: Boolean = false) {
        val requestId = ++generation
        pending?.cancel()
        loading = true
        error = null
        pending = scope.launch {
            try {
                val fresh = fetch(interactive)
                ensureActive()
                if (fresh == null) {
                    error = AccountStrings.current.profileStudentInfoUnavailable
                } else {
                    doc = fresh
                    withContext(io) { save(fresh) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                error = studentInfoErrorText(classifyError(e))
            } finally {
                if (generation == requestId) loading = false
            }
        }
    }
}

private fun studentInfoErrorText(kind: StudentInfoError): String = when (kind) {
    StudentInfoError.VERIFICATION_REQUIRED -> AccountStrings.current.profileStudentInfoVerificationRequired
    StudentInfoError.AUTH_EXPIRED -> AccountStrings.current.profileStudentInfoUnavailableAuth
    StudentInfoError.UNAVAILABLE -> AccountStrings.current.profileStudentInfoUnavailable
}

@Composable
private fun rememberStudentInfo(
    accountId: String,
    cachedDoc: () -> StudentInfoDoc?,
    fetchDoc: suspend (interactive: Boolean) -> StudentInfoDoc?,
    savePublicDoc: (StudentInfoDoc) -> Unit,
    io: CoroutineDispatcher,
    classifyError: (Exception) -> StudentInfoError,
): StudentInfoState {
    return key(accountId, io) {
        val scope = rememberCoroutineScope()
        val fetch by rememberUpdatedState(fetchDoc)
        val save by rememberUpdatedState(savePublicDoc)
        val classify by rememberUpdatedState(classifyError)
        val state = remember {
            StudentInfoState(
                scope = scope,
                fetch = { fetch(it) },
                save = { save(it) },
                io = io,
                classifyError = { classify(it) },
                cached = cachedDoc(),
            )
        }
        LaunchedEffect(state) { state.load() }
        state
    }
}

/** 页面上的分组：公开（含 hello 补的校园卡号）、个人。 */
private class StudentInfoSections(
    /** 栏目名到值。 */
    val public: List<Pair<String, String>>,
    val personal: List<StudentInfoField>,
) {
    companion object {
        /** 按值去重：hello 已展示的、或前面出现过的同值字段只留第一条。 */
        fun of(doc: StudentInfoDoc, shown: Set<String>, card: Pair<String, String>?): StudentInfoSections {
            val seen = shown.toMutableSet()
            val (public, personal) = doc.fields.filter { seen.add(it.value) }
                .partition { it.level == StudentFieldLevel.PUBLIC }
            return StudentInfoSections(public.map { it.caption to it.value } + listOfNotNull(card), personal)
        }
    }
}
