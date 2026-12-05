package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.lazy.rememberLazyListState
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal class GrowthBusinessViewModel(private val manager: SessionManager, val type: GrowthBusinessType) : GrowthPageViewModel("学校业务暂不可用") {
    private var api: GrowthBusinessApi? = null
    var tabs by mutableStateOf(listOf(type.title)); private set
    var tab by mutableStateOf(""); private set
    var page by mutableStateOf<GrowthBusinessPage?>(null); private set
    var loading by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)
    var uncertain by mutableStateOf(false); private set
    var ready by mutableStateOf(false); private set
    private var pageNumber = 0
    private val examAttempts = mutableMapOf<String, String>()
    fun examApi(): GrowthExamApi? = api?.takeIf { type == GrowthBusinessType.EXAM }?.let { GrowthExamApi(it, examAttempts) }
    fun surveyApi(): GrowthQuestionnaireApi? = api?.takeIf { type == GrowthBusinessType.SURVEY }?.let(::GrowthQuestionnaireApi)
    fun profileApi(): GrowthProfileApi? = api?.takeIf { type == GrowthBusinessType.PROFILE }?.let(::GrowthProfileApi)
    fun psychometricApi(): GrowthPsychometricApi? = api?.takeIf { type == GrowthBusinessType.PSYCHOMETRIC }?.let(::GrowthPsychometricApi)
    fun evaluationApi(): GrowthEvaluationApi? = api?.takeIf { type == GrowthBusinessType.COUNSELOR }?.let(::GrowthEvaluationApi)
    fun learningApi(): GrowthLearningApi? = api?.takeIf { type == GrowthBusinessType.CLASSROOM }?.let(::GrowthLearningApi)
    fun creditApi(): GrowthCreditApi? = api?.takeIf { type == GrowthBusinessType.CREDIT }?.let(::GrowthCreditApi)
    fun awardApi(): GrowthAwardApi? = api?.takeIf { type in setOf(GrowthBusinessType.SCHOLARSHIP, GrowthBusinessType.GRANT, GrowthBusinessType.HONOR) }?.let(::GrowthAwardApi)
    fun loanApi(): GrowthLoanApi? = api?.takeIf { type == GrowthBusinessType.LOAN }?.let(::GrowthLoanApi)
    fun footprintApi(): GrowthFootprintApi? = api?.takeIf { type == GrowthBusinessType.FOOTPRINT }?.let(::GrowthFootprintApi)
    fun greenApi(): GrowthGreenApi? = api?.takeIf { type == GrowthBusinessType.GREEN }?.let(::GrowthGreenApi)
    fun jobApi(): GrowthJobApi? = api?.takeIf { type == GrowthBusinessType.JOB }?.let(::GrowthJobApi)
    fun hardshipApi(): GrowthHardshipApi? = api?.takeIf { type == GrowthBusinessType.HARDSHIP }?.let(::GrowthHardshipApi)
    fun povertyApi(): GrowthPovertyApi? = api?.takeIf { type == GrowthBusinessType.POVERTY }?.let(::GrowthPovertyApi)
    fun counselingApi(): GrowthCounselingApi? = api?.takeIf { type == GrowthBusinessType.COUNSELING }?.let(::GrowthCounselingApi)
    init { load() }
    private suspend fun connected(): GrowthBusinessApi {
        synchronized(manager) { if (manager.getSiteOrNull(type.siteKey) == null) manager.register(GrowthBusinessSession(type)) }
        return GrowthBusinessApi(manager.ensureSite(type.siteKey, userInitiated = true), type).also { api = it; tabs = it.tabs; ready = true }
    }
    fun load(selected: String = tab, more: Boolean = false) {
        if (loading || busy || (more && page?.hasMore != true)) return
        viewModelScope.launch {
            loading = true; error = null
            try {
                val client = api ?: connected()
                val nextTab = selected.ifBlank { client.tabs.first() }
                val nextNumber = if (more && nextTab == tab) pageNumber + 1 else 1
                val result = if (type == GrowthBusinessType.PROFILE) GrowthBusinessPage(emptyList()) else client.load(nextTab, nextNumber)
                val previous = page
                page = if (nextNumber == 1 || previous == null) result else {
                    var added = 0
                    result.copy(sections = result.sections.map { section ->
                        val old = previous.sections.firstOrNull { it.title == section.title }?.items.orEmpty()
                        val all = (old + section.items).distinctBy { it.raw }
                        added += all.size - old.size
                        section.copy(items = all)
                    }, hasMore = result.hasMore).let { it.copy(hasMore = it.hasMore && added > 0) }
                }
                tab = nextTab; pageNumber = nextNumber
                if (!more) uncertain = false
            } catch (e: Exception) { error = failure(e) }
            finally { loading = false }
        }
    }
    fun actions(item: GrowthBusinessItem) = api?.actions(tab, item).orEmpty()
    fun perform(action: GrowthBusinessAction, item: GrowthBusinessItem, done: () -> Unit) {
        if (busy || loading || uncertain) return
        viewModelScope.launch {
            busy = true
            try {
                checkNotNull(api).perform(action, tab, item)
                notice = if (action == GrowthBusinessAction.FUNDS_HANDLED) "学校已确认处理。若 7 个工作日内仍未发放成功，请到友谊校区主楼 1705 办公室咨询。" else "学校已确认${action.title}"
                done()
            } catch (e: Exception) { uncertain = true; notice = "办理结果未确认，请刷新记录核实后再操作。${failure(e)}" }
            finally { busy = false }
            if (!uncertain) load()
        }
    }
}

private data class GrowthDestination(val screen: String, val item: GrowthBusinessItem? = null, val instance: Int = 0)

/** 子页目标条目的 saveable 形态：整条压成 JSON 字符串。页面被压栈盖住时 miuix-nav 不组合后栈页，
 *  普通 remember 会清零、destination 落回 "home"；存进 saveable 才能在回到栈顶时恢复子页（#751）。 */
private val growthItemSaver = Saver<GrowthBusinessItem?, String>(
    save = { item -> item?.let {
        JsonObject(mapOf(
            "title" to JsonPrimitive(it.title),
            "values" to JsonArray(it.values.map { pair -> JsonArray(listOf(JsonPrimitive(pair.first), JsonPrimitive(pair.second))) }),
            "raw" to it.raw,
        )).toString()
    } },
    restore = { text -> text?.let { t ->
        runCatching {
            val obj = Json.parseToJsonElement(t).jsonObject
            GrowthBusinessItem(
                obj["title"]?.jsonPrimitive?.content.orEmpty(),
                obj["values"]?.jsonArray.orEmpty().map { pair ->
                    val parts = pair.jsonArray
                    parts.getOrNull(0)?.jsonPrimitive?.content.orEmpty() to parts.getOrNull(1)?.jsonPrimitive?.content.orEmpty()
                },
                obj["raw"]?.jsonObject ?: JsonObject(emptyMap()),
            )
        }.getOrNull()
    } },
)

private fun businessText(value: String): String = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
fun GrowthBusinessScreen(app: String, manager: SessionManager, accountKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit, onOpenBusiness: (String) -> Unit, onOpenAccounts: () -> Unit) {
    val siteKey = if (app == "publicspace") "ss_growth_space" else GrowthBusinessType.entries.firstOrNull { it.appName == app }?.siteKey
    GrowthBusinessSessionRecovery(manager, siteKey, accountKey, onOpenAccounts) {
        if (app == "publicspace") GrowthSpaceScreen(manager, accountKey, onBack)
        else GrowthBusinessContent(app, manager, accountKey, onBack, onOpenWeb, onOpenBusiness)
    }
}

@Composable
private fun GrowthBusinessSessionRecovery(
    manager: SessionManager,
    siteKey: String?,
    accountKey: String,
    onOpenAccounts: () -> Unit,
    content: @Composable () -> Unit,
) {
    var expired by remember(manager, siteKey, accountKey) { mutableStateOf<AuthExpiredException?>(null) }
    var busy by remember { mutableStateOf(false) }
    var needsAccount by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val reportExpiry: (AuthExpiredException) -> Unit = remember(manager, siteKey, accountKey) {
        { failure -> expired = failure; needsAccount = manager.credentials == null; error = null }
    }
    CompositionLocalProvider(LocalGrowthSessionRecovery provides reportExpiry, content = content)
    val failure = expired ?: return
    GrowthDialog(show = true, title = "学校会话已失效", onDismissRequest = { if (!busy) expired = null }) {
        Text(error ?: "重新登录后请刷新学校记录，核实上次操作结果。草稿会留在当前页。")
        TextButton(text = "稍后", onClick = { expired = null }, enabled = !busy, modifier = Modifier.fillMaxWidth())
        TextButton(
            text = if (busy) "正在重新登录…" else if (needsAccount) "去登录校园账号" else "重新登录",
            enabled = !busy && siteKey != null,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            onClick = {
                if (needsAccount) {
                    expired = null
                    onOpenAccounts()
                } else if (!busy && siteKey != null) {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            renewGrowthBusinessSession(manager, siteKey, failure)
                            expired = null
                        } catch (e: AuthExpiredException) {
                            needsAccount = true
                            error = "请先重新登录校园账号，再回到这里核实学校记录。"
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            error = e.message ?: "学校登录失败，请重试。"
                        } finally {
                            busy = false
                        }
                    }
                }
            },
        )
    }
}

internal suspend fun renewGrowthBusinessSession(manager: SessionManager, siteKey: String, failure: AuthExpiredException) {
    val site = manager.getSite(siteKey)
    val (username, password) = manager.credentials ?: throw AuthExpiredException(site.siteName)
    // An explicit retry must reauthenticate even if the failed session has no recorded epoch.
    site.ensureLogin(username, password, force = true, staleEpoch = failure.failedLoginEpoch ?: -1L, userInitiated = true)
}

@Composable
private fun GrowthBusinessContent(app: String, manager: SessionManager, accountKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit, onOpenBusiness: (String) -> Unit) {
    val type = GrowthBusinessType.entries.firstOrNull { it.appName == app }
    if (type == null) { LaunchedEffect(app) { onBack() }; return }
    val vm: GrowthBusinessViewModel = viewModel(key = "growth_${accountKey}_${type.appName}") { GrowthBusinessViewModel(manager, type) }
    GrowthAuthWatch(vm, onBack)
    val profileApi = remember(vm, vm.ready) { vm.profileApi() }
    if (profileApi != null) { GrowthProfileScreen(profileApi, accountKey, onBack, onOpenWeb); return }
    val archive = rememberGrowthArchiveExport(vm)
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<GrowthBusinessItem?>(null) }
    // 子页目标与实例号都要 saveable：被盖住再回栈顶时 miuix-nav 只保留 saveable 状态和 ViewModelStore，
    // 普通 remember 全部清零（destination 落回 "home"、序号归零还会撞回旧 ViewModel key）。
    var examination by rememberSaveable(stateSaver = growthItemSaver) { mutableStateOf<GrowthBusinessItem?>(null) }
    var examInstance by rememberSaveable { mutableStateOf(0) }
    var questionnaire by rememberSaveable(stateSaver = growthItemSaver) { mutableStateOf<GrowthBusinessItem?>(null) }
    var surveyInstance by rememberSaveable { mutableStateOf(0) }
    var psychometric by rememberSaveable(stateSaver = growthItemSaver) { mutableStateOf<GrowthBusinessItem?>(null) }
    var psychometricInstance by rememberSaveable { mutableStateOf(0) }
    var evaluation by rememberSaveable(stateSaver = growthItemSaver) { mutableStateOf<GrowthBusinessItem?>(null) }
    var evaluationInstance by rememberSaveable { mutableStateOf(0) }
    var learning by rememberSaveable(stateSaver = growthItemSaver) { mutableStateOf<GrowthBusinessItem?>(null) }
    var learningInstance by rememberSaveable { mutableStateOf(0) }
    var credit by rememberSaveable(stateSaver = growthItemSaver) { mutableStateOf<GrowthBusinessItem?>(null) }
    var creditInstance by rememberSaveable { mutableStateOf(0) }
    var award by rememberSaveable(stateSaver = growthItemSaver) { mutableStateOf<GrowthBusinessItem?>(null) }
    var awardInstance by rememberSaveable { mutableStateOf(0) }
    var counseling by rememberSaveable { mutableStateOf(false) }
    var counselingInstance by rememberSaveable { mutableStateOf(0) }
    var footprint by rememberSaveable(stateSaver = growthItemSaver) { mutableStateOf<GrowthBusinessItem?>(null) }
    var footprintInstance by rememberSaveable { mutableStateOf(0) }
    val apis = remember(vm, vm.ready) { GrowthBusinessApis(vm) }
    fun openItem(item: GrowthBusinessItem) {
        when (apis.recordScreen(item) ?: apis.applicationScreen(vm, item)) {
            "footprint" -> { footprint = item; footprintInstance++ }
            "learning" -> { learning = item; learningInstance++ }
            "credit" -> { credit = item; creditInstance++ }
            "evaluation" -> { evaluation = item; evaluationInstance++ }
            "psychometric" -> { psychometric = item; psychometricInstance++ }
            "survey" -> { questionnaire = item; surveyInstance++ }
            "exam" -> { examination = item; examInstance++ }
            "award" -> { award = item; awardInstance++ }
            else -> selected = item
        }
    }
    val destination = when {
        counseling && apis.counseling != null -> GrowthDestination("counseling", instance = counselingInstance)
        footprint != null && apis.footprint != null -> GrowthDestination("footprint", footprint, footprintInstance)
        award != null && apis.hasApplication -> GrowthDestination("award", award, awardInstance)
        learning != null && apis.learning != null -> GrowthDestination("learning", learning, learningInstance)
        credit != null && apis.credit != null -> GrowthDestination("credit", credit, creditInstance)
        evaluation != null && apis.evaluation != null -> GrowthDestination("evaluation", evaluation, evaluationInstance)
        psychometric != null && apis.psychometric != null -> GrowthDestination("psychometric", psychometric, psychometricInstance)
        questionnaire != null && apis.questionnaire != null -> GrowthDestination("survey", questionnaire, surveyInstance)
        examination != null && apis.exam != null -> GrowthDestination("exam", examination, examInstance)
        selected != null -> GrowthDestination("detail", selected)
        else -> GrowthDestination("home")
    }
    fun returnToList() {
        // 从考试页主动退出就是放弃：序号往前走一格，重进同一场考试拿一套新的 ViewModel，
        // 不会捡到 abandoned 锁死的旧实例（#751）。其它子页保持序号，重进同一记录接着填。
        if (destination.screen == "exam") examInstance++
        counseling = false; footprint = null; award = null; learning = null; credit = null
        evaluation = null; psychometric = null; questionnaire = null; examination = null; vm.load()
    }
    BackHandler(destination.screen != "home") { if (destination.screen == "detail") { if (!vm.busy) selected = null } else returnToList() }
    val businessListState = rememberLazyListState()
    AnimatedContent(destination, modifier = Modifier.fillMaxSize(), transitionSpec = {
        val direction = if (targetState.screen == "home") -1 else 1
        (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 12 * direction }) togetherWith
            (fadeOut(tween(150)) + slideOutHorizontally(tween(220)) { -it / 12 * direction })
    }, contentKey = { it.screen to it.instance }, label = "growthBusinessPage") { target ->
        when (target.screen) {
            "detail" -> GrowthBusinessDetail(vm, checkNotNull(target.item), onClose = { selected = null })
            "home" -> GrowthListPage(type.title, onBack, vm.loading && vm.page != null, { vm.load() }, state = businessListState) {
                growthBusinessListControls(vm, query, { query = it }, onTabChange = { selected = null; vm.load(it) })
                growthBusinessEntryActions(
                    vm, archive,
                    onCounseling = apis.counseling?.let { { counseling = true; counselingInstance++ } },
                    onPovertySurvey = apis.poverty?.let { { item -> questionnaire = item; surveyInstance++ } },
                    onPovertyApplication = { award = it; awardInstance++ },
                )
                growthBusinessRecords(vm, query, ::openItem)
            }
            else -> GrowthBusinessChild(target, apis, "${accountKey}_${type.appName}_${target.instance}", ::returnToList, onOpenWeb,
                onExamination = { onOpenBusiness(GrowthBusinessType.EXAM.appName) })
        }
    }
}

private class GrowthBusinessApis(vm: GrowthBusinessViewModel) {
    val counseling = vm.counselingApi()
    val footprint = vm.footprintApi()
    val poverty = vm.povertyApi()
    private val award = vm.awardApi() ?: vm.loanApi() ?: vm.jobApi() ?: vm.hardshipApi() ?: poverty
    private val green = vm.greenApi()
    val hasApplication = award != null || green != null
    val learning = vm.learningApi()
    val credit = vm.creditApi()
    val evaluation = vm.evaluationApi()
    val psychometric = vm.psychometricApi()
    private val survey = vm.surveyApi()
    val questionnaire = poverty?.questionnaire() ?: survey
    val exam = vm.examApi()

    fun application(item: GrowthBusinessItem): GrowthApplicationFormApi = green?.form(item) ?: checkNotNull(award)

    fun recordScreen(item: GrowthBusinessItem): String? {
        fun has(field: String) = item.raw[field].growthText().isNotBlank()
        return when {
            footprint != null && has("NRDM") && has("SJLY") -> "footprint"
            learning != null && has("KCDM") -> "learning"
            credit != null && has("KCDM") -> "credit"
            evaluation != null && has("ZGH") -> "evaluation"
            psychometric != null && has("PCDM") -> "psychometric"
            survey != null && has("WJDM") -> "survey"
            exam != null && has("WJDM") && item.raw["ISEND"].growthText() != "1" -> "exam"
            else -> null
        }
    }

    fun applicationScreen(vm: GrowthBusinessViewModel, item: GrowthBusinessItem): String? = when {
        award != null && (vm.tab in setOf("可申请项目", "可申请岗位") || item.raw["_loanKind"].growthText().isNotBlank()) -> "award"
        green != null && item.raw["_greenEntry"].growthText() == "1" && GrowthBusinessAction.GREEN_WITHDRAW !in vm.actions(item) -> "award"
        else -> null
    }
}

@Composable
private fun GrowthBusinessChild(
    target: GrowthDestination, apis: GrowthBusinessApis, childKey: String, onBack: () -> Unit,
    onOpenWeb: (String) -> Unit, onExamination: () -> Unit,
) {
    if (target.screen == "counseling") {
        GrowthCounselingScreen(checkNotNull(apis.counseling), childKey, onBack, onOpenWeb)
        return
    }
    val item = checkNotNull(target.item)
    when (target.screen) {
        "footprint" -> GrowthFootprintScreen(checkNotNull(apis.footprint), item, childKey, onBack, onOpenWeb)
        "award" -> GrowthAwardScreen(apis.application(item), item, childKey, onBack, onOpenWeb)
        "learning" -> GrowthLearningScreen(checkNotNull(apis.learning), item, childKey, onBack, onOpenWeb, onExamination = onExamination)
        "credit" -> GrowthCreditScreen(checkNotNull(apis.credit), item, childKey, onBack)
        "evaluation" -> GrowthEvaluationScreen(checkNotNull(apis.evaluation), item, childKey, onBack, onOpenWeb)
        "psychometric" -> GrowthPsychometricScreen(checkNotNull(apis.psychometric), item, childKey, onBack)
        "survey" -> GrowthQuestionnaireScreen(checkNotNull(apis.questionnaire), item, childKey, onBack, onOpenWeb)
        "exam" -> GrowthExamScreen(checkNotNull(apis.exam), item, childKey, onBack, onOpenWeb)
    }
}

private data class GrowthArchiveExport(val busy: Boolean, val pending: Boolean, val launch: () -> Unit)

private fun LazyListScope.growthBusinessListControls(
    vm: GrowthBusinessViewModel, query: String, onQueryChange: (String) -> Unit, onTabChange: (String) -> Unit,
) {
    if (vm.tabs.size > 1) item {
        AppChipTabRow(vm.tabs, vm.tab.ifBlank { vm.tabs.first() }, { if (it != vm.tab) onTabChange(it) }, { it })
    }
    item { AppSearchBar(query, onQueryChange, label = "搜索已加载记录", modifier = Modifier.fillMaxWidth()) }
}

private fun LazyListScope.growthBusinessEntryActions(
    vm: GrowthBusinessViewModel,
    archive: GrowthArchiveExport,
    onCounseling: (() -> Unit)?,
    onPovertySurvey: ((GrowthBusinessItem) -> Unit)?,
    onPovertyApplication: (GrowthBusinessItem) -> Unit,
) {
    val canStart = !vm.loading && !vm.busy
    onCounseling?.let { open -> item {
        Button(onClick = open, enabled = canStart, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) {
            Text("新增心理咨询预约")
        }
    } }
    onPovertySurvey?.let { open -> item {
        GrowthActionGroup {
            TextButton(text = "填写学校经济调查问卷", onClick = { open(GrowthBusinessItem("经济调查问卷", emptyList(), JsonObject(emptyMap()))) },
                enabled = canStart, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            TextButton(text = "填写困难认定申请", onClick = { onPovertyApplication(GrowthBusinessItem("家庭经济困难学生认定", emptyList(), JsonObject(emptyMap()))) },
                enabled = canStart, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
        }
    } }
    if (vm.type == GrowthBusinessType.ARCHIVE && vm.page?.sections?.any { it.items.isNotEmpty() } == true) item {
        TextButton(text = if (archive.busy) "正在导出…" else "导出成长档案 PDF", onClick = archive.launch,
            enabled = !vm.loading && !archive.busy && !archive.pending, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
    }
}

@Composable
private fun rememberGrowthArchiveExport(vm: GrowthBusinessViewModel): GrowthArchiveExport {
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var exportData by remember { mutableStateOf<GrowthBusinessPage?>(null) }
    var exportPending by rememberSaveable { mutableStateOf(false) }
    val archivePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val data = exportData; exportData = null
        if (uri != null && data == null) vm.notice = "导出页面已重新创建，请重新导出成长档案 PDF"
        exportPending = false
        if (uri != null && data != null) exportScope.launch {
            exporting = true
            try { withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { writeGrowthArchive(it, data) } ?: error("无法写入所选位置") }; vm.notice = "成长档案 PDF 已保存到所选位置" }
            catch (e: Exception) { if (e is CancellationException) throw e; vm.notice = "导出失败：${e.message.orEmpty()}" }
            finally { exporting = false }
        }
    }
    return GrowthArchiveExport(exporting, exportPending) {
        exportData = vm.page
        exportPending = true
        archivePicker.launch("学生成长档案.pdf")
    }
}

private fun LazyListScope.growthBusinessRecords(vm: GrowthBusinessViewModel, query: String, openItem: (GrowthBusinessItem) -> Unit) {
    val type = vm.type
    if (vm.loading && vm.page == null) item { SkeletonList(rows = 4, rowHeight = 88.dp) }
    vm.error?.let { item { GrowthErrorCard(it, { vm.load() }) } }
    vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
    if (vm.uncertain) item { GrowthStatus("请先核实办理记录", "上次操作结果尚未确认，刷新成功后才能继续操作。", true) }
    if (type == GrowthBusinessType.FUNDS) vm.page?.let { page -> item {
        GrowthFundsDashboard(page.sections.firstOrNull { it.title == "发放记录" }?.items.orEmpty(), page.hasMore)
    } }
    if (type == GrowthBusinessType.ARCHIVE) vm.page?.let { page -> item {
        GrowthAbilityDashboard(page.sections.filter { it.title == "素养能力" }.flatMap { it.items })
    } }
    growthBusinessSections(vm, query, openItem)
    if (vm.page?.sections?.isEmpty() == true && !vm.loading) item { GrowthEmptyState("暂无业务记录", "可下拉刷新学校数据") }
    if (vm.page?.hasMore == true) item { TextButton(text = if (vm.loading) "正在加载…" else "加载更多", onClick = { vm.load(more = true) },
        enabled = !vm.loading && !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
}

private fun LazyListScope.growthBusinessSections(vm: GrowthBusinessViewModel, query: String, openItem: (GrowthBusinessItem) -> Unit) {
    val type = vm.type
    vm.page?.sections.orEmpty().forEachIndexed { sectionIndex, section ->
        if (type == GrowthBusinessType.ARCHIVE && section.title == "素养能力") return@forEachIndexed
        val rows = section.items.filter { it.matchesBusinessQuery(query) }
        // 整个区块里每条都一样的列（本人学号、姓名之类）不进摘要，摘要只留能区分记录的两项
        val constant = if (section.items.size > 1) section.items.first().values.filter { pair -> section.items.all { pair in it.values } }.toSet() else emptySet()
        item(key = "section_$sectionIndex") { Text(section.title, style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) }
        if (rows.isEmpty() && !vm.loading) item { GrowthEmptyState(if (query.isBlank()) section.empty else "没有匹配记录", "可下拉刷新学校数据") }
        itemsIndexed(rows, key = { index, _ -> "${vm.tab}_${sectionIndex}_$index" }) { _, item ->
            val fund = if (type == GrowthBusinessType.FUNDS && section.title == "发放记录") growthFund(item.raw) else null
            val summary = fund?.let { "${it.year} · ${it.paid?.let { paid -> "实发 ¥${growthMoney(paid)}" } ?: "实发金额未提供"} · ${it.status}" }
                ?: item.businessRecordSummary(constant)
            SecondaryEntry(Icons.Outlined.Assignment, MiuixTheme.colorScheme.primary, fund?.name ?: businessText(item.title), summary, onClick = { openItem(item) })
        }
    }
}

private fun GrowthBusinessItem.matchesBusinessQuery(query: String): Boolean =
    query.isBlank() || businessText(title).contains(query, true) || values.any { businessText(it.second).contains(query, true) }

private fun GrowthBusinessItem.businessRecordSummary(constant: Set<Pair<String, String>>): String =
    values.filter { it !in constant && businessText(it.second) != businessText(title) }.take(2)
        .joinToString(" · ") { businessText(it.second) }

/** 记录详情整页显示；办理前只弹一个简短确认。 */
@Composable
private fun GrowthBusinessDetail(vm: GrowthBusinessViewModel, item: GrowthBusinessItem, onClose: () -> Unit) {
    var action by remember(item) { mutableStateOf<GrowthBusinessAction?>(null) }
    GrowthListPage(businessText(item.title), { if (!vm.busy) onClose() }, content = {
        vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
        if (vm.uncertain) item { GrowthStatus("请先核实办理记录", "上次操作结果尚未确认，刷新成功后才能继续操作。", true) }
        item { GrowthCard {
            if (item.values.isEmpty()) GrowthFields(listOf("详情" to "该记录暂未返回可展示的详情。"))
            else GrowthFields(item.values.map { (caption, value) -> businessText(caption) to businessText(value) })
        } }
        vm.actions(item).forEach { next -> item { Button(onClick = { action = next }, enabled = !vm.loading && !vm.busy && !vm.uncertain,
            modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(next.title) } } }
    }, overlay = {
        GrowthDialog(show = action != null, title = action?.title.orEmpty(), onDismissRequest = { if (!vm.busy) action = null }) {
            action?.let { current -> Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("将向学校提交「${current.title}」，请核对记录后确认。")
                vm.notice?.takeIf { vm.uncertain }?.let { Text(it, color = MiuixTheme.colorScheme.error) }
                Button(onClick = { vm.perform(current, item) { action = null; onClose() } }, enabled = !vm.loading && !vm.busy && !vm.uncertain,
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(if (vm.busy) "正在提交…" else "确认提交学校") }
            } }
        }
    })
}
