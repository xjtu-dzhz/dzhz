package com.xjtu.toolbox.growth

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.SiteSession
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.serialization.json.*

internal data class GrowthConfirmation(val draft: Boolean, val commitment: JsonObject?, val texts: List<String>, val seconds: Int, val values: Map<String, String>)

internal class GrowthViewModel(site: SiteSession, val service: GrowthService) : GrowthPageViewModel("学校系统暂时无法访问") {
    val api = GrowthApi(site, service)
    var document by mutableStateOf<GrowthDocument?>(null); private set
    val values = mutableStateMapOf<String, String>()
    var loading by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)
    var uncertain by mutableStateOf(false); private set
    var editing by mutableStateOf(false); private set
    var confirmation by mutableStateOf<GrowthConfirmation?>(null); private set
    var historyOpen by mutableStateOf(false); private set
    var history by mutableStateOf<List<JsonObject>>(emptyList()); private set
    var historyPage by mutableIntStateOf(0); private set
    var historyEnd by mutableStateOf(false); private set
    var historyDetail by mutableStateOf<GrowthDocument?>(null); private set
    /** 登记历史的报错单独放，回到主表单时不会冒出来，主表单的「重试」也就不会清掉草稿。 */
    var historyError by mutableStateOf<String?>(null); private set
    private var detailRequested: String? = null
    val files = mutableStateMapOf<String, List<GrowthAttachment>>()
    var optionField by mutableStateOf<GrowthField?>(null); private set
    var options by mutableStateOf<List<GrowthOption>>(emptyList()); private set
    var optionsLoading by mutableStateOf(false); private set
    var optionsError by mutableStateOf<String?>(null); private set
    var optionPath by mutableStateOf<List<GrowthOption>>(emptyList()); private set
    private var optionJob: Job? = null

    init { reload() }

    fun reload() {
        if (busy || loading) return
        confirmation = null
        viewModelScope.launch {
            loading = true; error = null
            try {
                val fresh = withContext(Dispatchers.IO) { api.load() }
                document = fresh; values.clear(); values.putAll(fresh.values)
                editing = fresh.writable && !fresh.isUpdate
                uncertain = false; files.clear()
                for (field in fresh.fields.filter { it.kind == "cache-upload" || it.name == "BRQM" }) {
                    val token = values[field.name].orEmpty()
                    if (token.isNotBlank()) {
                        try { files[field.name] = withContext(Dispatchers.IO) { api.attachments(token) } }
                        catch (e: Exception) { notice = "部分附件暂未加载：${failure(e)}" }
                    }
                }
            } catch (e: Exception) { error = failure(e) }
            finally { loading = false }
        }
    }

    fun edit() { if (document?.writable == true && !uncertain) editing = true }
    fun update(field: GrowthField, text: String, display: String? = null) {
        if (!editing || busy || uncertain) return
        confirmation = null
        values[field.name] = text
        if (display != null) values["${field.name}_DISPLAY"] = display else values.remove("${field.name}_DISPLAY")
        val normalized = GrowthRules.normalized(service, values, document?.settings ?: JsonObject(emptyMap()))
        values.putAll(normalized)
        if (service == GrowthService.HOLIDAY) {
            listOf("YL5", "YL10").forEach { name ->
                values[name]?.takeIf { it.isNotBlank() }?.let { values["${name}_DISPLAY"] = if (it == "1") "是" else "否" }
            }
        }
    }

    fun prepare(draft: Boolean) {
        val doc = document ?: return
        if (busy || uncertain || !editing) return
        val payload = GrowthRules.normalized(service, values, doc.settings)
        val errors = if (draft) emptyList() else GrowthRules.errors(service, doc.fields, payload)
        if (errors.isNotEmpty()) { notice = errors.joinToString("\n"); return }
        confirmation = null
        viewModelScope.launch {
            busy = true
            try {
                var setting: JsonObject? = null
                val texts = mutableListOf<String>()
                if (service == GrowthService.HOLIDAY && !draft) {
                    val fetched = withContext(Dispatchers.IO) { api.commitments() }
                    setting = fetched
                    api.commitmentText(fetched, payload)?.let { texts += it }
                } else if (service == GrowthService.HOUSING && !draft) {
                    texts += "本人因个人原因申请校外住宿，现郑重承诺：\n1.遵守国家的法律法规和学校的规章制度；\n2.本人提供的各种证明材料真实有效；\n3.按时参加学校、学院、书院和班级组织的教学和集体活动；\n4.在校外住宿期间，注意人身和财产安全，如遇突发情况及时与辅导员、班主任和家长联系。"
                }
                confirmation = GrowthConfirmation(draft, setting, texts,
                    if (setting != null && texts.isNotEmpty()) setting["READTIME"].growthText().toIntOrNull()?.coerceIn(0, 300) ?: 5 else 0, payload.toMap())
            } catch (e: Exception) { notice = failure(e) }
            finally { busy = false }
        }
    }

    fun dismissConfirmation() { if (!busy) confirmation = null }
    fun submit() {
        val ready = confirmation ?: return
        val doc = document ?: return
        if (busy || uncertain) return
        if (GrowthRules.normalized(service, values, doc.settings) != ready.values) {
            confirmation = null; notice = "资料已变化，请重新核对后提交"; return
        }
        val snapshot = ready.values
        viewModelScope.launch {
            busy = true; confirmation = null
            var sent = false
            var completed = false
            try {
                withContext(Dispatchers.IO) { api.submit(doc, snapshot, ready.draft, ready.commitment, onWriteStarted = { sent = true }) }
                notice = if (ready.draft) "草稿已保存" else "提交成功"
                editing = false; completed = true
                history = emptyList(); historyPage = 0; historyEnd = false
            } catch (e: Exception) {
                uncertain = sent
                notice = if (sent) "操作结果尚未确认，请先刷新核实学校记录。\n${failure(e)}" else failure(e)
            } finally { busy = false }
            if (completed) reload()
        }
    }

    fun openHistory() { historyOpen = true; historyDetail = null; detailRequested = null; if (historyPage == 0) loadHistory() }
    fun backFromHistory(): Boolean {
        if (!historyOpen) return false
        if (historyDetail != null || detailRequested != null) { historyDetail = null; detailRequested = null } else historyOpen = false
        historyError = null
        return true
    }
    fun loadHistory() {
        if (busy || historyEnd) return
        viewModelScope.launch {
            busy = true; historyError = null
            try {
                val rows = withContext(Dispatchers.IO) { api.history(historyPage + 1) }
                history = (history + rows).distinctBy { it["WID"].growthText() }; historyPage++
                historyEnd = rows.size < 20
            } catch (e: Exception) { historyError = failure(e) }
            finally { busy = false }
        }
    }
    fun retryHistory() { detailRequested?.let(::detail) ?: loadHistory() }
    fun detail(wid: String) {
        if (busy || wid.isBlank()) return
        detailRequested = wid
        viewModelScope.launch {
            busy = true; historyError = null
            try {
                val loaded = withContext(Dispatchers.IO) { api.holidayDetail(wid) }
                // 返回历史列表后丢弃已取消选择的旧请求，避免把用户重新拉回详情页。
                if (historyOpen && detailRequested == wid) historyDetail = loaded
            } catch (e: Exception) {
                val message = failure(e)
                if (historyOpen && detailRequested == wid) historyError = message
            } finally { busy = false }
        }
    }

    fun openOptions(field: GrowthField) { optionField = field; optionPath = emptyList(); loadOptions() }
    fun closeOptions() { optionJob?.cancel(); optionField = null; options = emptyList(); optionsError = null }
    fun optionsBack() { optionPath = optionPath.dropLast(1); loadOptions() }
    fun loadOptions() {
        val field = optionField ?: return
        optionJob?.cancel()
        optionJob = viewModelScope.launch {
            optionsLoading = true; optionsError = null; options = emptyList()
            try { options = withContext(Dispatchers.IO) { api.options(field, optionPath.lastOrNull()?.id.orEmpty()) } }
            catch (e: Exception) { optionsError = failure(e) }
            finally { optionsLoading = false }
        }
    }
    fun choose(option: GrowthOption) {
        val field = optionField ?: return
        if (field.kind == "tree" && option.parent) { optionPath = optionPath + option; loadOptions() }
        else if (field.kind in growthMultiOptionKinds) {
            val (value, display) = toggleGrowthOption(values[field.name].orEmpty(), values["${field.name}_DISPLAY"].orEmpty(), options, option)
            update(field, value, display)
        }
        else { update(field, option.id, (optionPath.map { it.label } + option.label).joinToString("/")); closeOptions() }
    }

    fun upload(field: GrowthField, name: String, readBytes: () -> ByteArray, signature: Boolean = false) {
        if (busy || !editing || uncertain) return
        val old = if (signature) "" else values[field.name].orEmpty()
        viewModelScope.launch {
            busy = true
            var uploading = false
            try {
                val bytes = withContext(Dispatchers.IO) { readBytes() }
                val token = withContext(Dispatchers.IO) { api.upload(field, old, name, bytes, signature, onWriteStarted = { uploading = true }) }
                values[field.name] = token
                notice = "${field.caption}已上传"
                try { files[field.name] = withContext(Dispatchers.IO) { api.attachments(token) } }
                catch (e: Exception) { notice = "${field.caption}已上传，但附件列表刷新失败。${failure(e)}" }
            } catch (e: Exception) { uncertain = uploading; notice = if (uploading) "上传未确认，请刷新学校资料核实。\n${failure(e)}" else "附件读取或校验失败，请重新选择或重试。${failure(e)}" }
            finally { busy = false }
        }
    }
}
