package com.xjtu.toolbox.agent

import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.bus.BusAgentTools
import com.xjtu.toolbox.bus.BusSource
import com.xjtu.toolbox.campusmap.CampusMapAgentTools
import com.xjtu.toolbox.demo.DemoBusSource
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.degree.DegreeAgentTools
import com.xjtu.toolbox.inbox.SelfTodoAgentTools
import com.xjtu.toolbox.lms.LmsUpload
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.CustomCourseStore
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.util.AppJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** 演示账号能用的工具：查询之外只有偏好、打开页面和看当前页。没接数据的端自动少几件。 */
val DEMO_AGENT_TOOLS = setOf(
    "get_calendar", "get_schedule", "get_exam_schedule", "search_school_courses", "get_empty_rooms",
    "get_attendance", "get_grades", "get_card_info", "get_notifications", "search_yellow_page", "find_faculty",
    "get_library", "list_zyxf", "read_zyxf_file", "get_textbooks", "get_lms", "get_lms_activity",
    "app_guide", "search_campus_guide", "calculate", "preference", "open_page", "read_current_page",
)

/** 「加日程」写到哪里。 */
class AgentEventTarget(
    val account: String,
    val cache: ScheduleCacheStore,
    val store: CustomCourseStore,
    /** 缺当前学期课表时补上；返回给模型的原因，null 表示已就绪。 */
    val loadSchedule: suspend () -> String?,
    /** 加了一条、撤销一条之后，刷新这一端依赖它的东西。 */
    val onChanged: () -> Unit,
)

/** 学辅资料和思源附件怎么取、怎么存。取不到返回 null，超过上限之类有原因的直接抛 [IllegalArgumentException]。 */
interface AgentFiles {
    val backend: AgentDocBackend
    val ocr: AgentOcrClient? get() = null

    suspend fun material(fileId: Int): AgentDocumentCache.Document?
    suspend fun findAttachment(ref: LmsRef, file: String?): LmsAttachmentHit
    suspend fun attachment(upload: LmsUpload): ByteArray?

    /** 存进「下载」并登记，返回文件名；没存成是 null。 */
    suspend fun saveMaterial(fileId: Int): String?
    suspend fun saveAttachment(upload: LmsUpload, bytes: ByteArray): String?
}

/**
 * 小岱的校园工具层，各端同一份：给模型哪几件、每件怎么执行都在这里。端上只接数据和自己的动作，
 * 没接的（[events]、[files] 为 null，[honored] 没列的档，[queries] 没有的查询）不进工具表，模型凭旧对话调过来也回 not_found。
 *
 * 不碰学校系统的预订和支付接口；活动报名要用户点确认卡片。
 */
abstract class CampusAgentTools(
    memory: AgentMemory,
    interactive: Boolean,
    dispatcher: CoroutineDispatcher,
) : AgentToolBase(memory, interactive, dispatcher) {
    protected abstract val queries: AcademicQueries
    protected abstract val honored: Set<AgentCapability>

    /** 只开放这几件；null 是不另加限制。 */
    protected open val offered: Set<String>? get() = null

    protected open val events: AgentEventTarget? get() = null
    protected open val files: AgentFiles? get() = null

    /** 「我坐这儿」记在哪份空教室查询上；要 [AgentCapability.STUDY_SEAT]。 */
    protected open val rooms: RoomAgentQueries? get() = null
    protected open val canRemindSeat: Boolean get() = false

    /** 查空教室能按此刻位置排。 */
    protected open val roomLocation: Boolean get() = true

    /** 查图书馆能看别的校区。 */
    protected open val switchLibraryCampus: Boolean get() = true

    protected open fun canOpen(route: AppRoute): Boolean = true
    protected open fun pageImage(path: String): String? = null
    protected open fun setAlarm(hour: Int?, minute: Int?, message: String?, days: String?): String =
        ToolReply.notFound("tool", "set_alarm")

    /** 报名、取消报名，规则见 [changeAgentActivity]。 */
    protected open suspend fun changeActivity(action: String, id: String?, confirmed: Boolean): String =
        ToolReply.notFound("tool", "activity")

    private fun offers(name: String): Boolean {
        if (offered?.contains(name) == false) return false
        if (AgentCapability.ofTool(name)?.let { it in honored } == false) return false
        return when (name) {
            "preference", "open_page", "read_current_page", "set_alarm" -> true
            "app_setting" -> appSettings != null
            "add_schedule_event" -> events != null
            "read_zyxf_file", "save_file" -> files != null
            else -> name in queries.names
        }
    }

    final override val toolDefinitions: String by lazy {
        val all = agentToolDefinitions(
            honored, appSettings, roomLocation = roomLocation, switchLibraryCampus = switchLibraryCampus,
        )
        JsonArray(AppJson.parseToJsonElement(all).jsonArray.filter {
            AgentToolDeck.nameOf(it.jsonObject)?.let(::offers) == true
        }).toString()
    }

    final override suspend fun run(name: String, args: JsonObject): String {
        if (!offers(name)) return ToolReply.notFound("tool", name)
        return when (name) {
            "preference" -> changePreference(args)
            "open_page" -> openPage(args, ::canOpen)
            "read_current_page" -> currentPage(args, ::pageImage)
            "set_alarm" -> setAlarm(args.argInt("hour"), args.argInt("minute"), args.argStr("message"), args.argStr("days"))
            "add_schedule_event" -> checkNotNull(events).let {
                addScheduleEvent(args, it.account, it.cache, it.store, it.loadSchedule, it.onChanged)
            }
            "read_zyxf_file" -> readMaterial(checkNotNull(files), args)
            "save_file" -> saveFile(checkNotNull(files), args)
            "get_empty_rooms" -> AgentSeatAction.of(args)?.let { seat(it, args) } ?: answer(queries, name, args)
            "get_lms_activity" -> files?.takeIf { !args.argStr("file").isNullOrBlank() }?.let { readAttachment(it, args) }
                ?: answer(queries, name, args)
            "activity" -> activity(args)
            else -> answer(queries, name, args)
        }
    }

    private suspend fun seat(action: AgentSeatAction, args: JsonObject): String {
        // 工具表里没画这个参数的地方（插件、演示）传过来也不写
        val rooms = rooms?.takeIf { AgentCapability.STUDY_SEAT in honored } ?: return ToolReply.failed("study_seat", "not_supported")
        return changeSeat(rooms, action, args, canRemindSeat)
    }

    /** 智慧社区的登录失效只回给模型，不停下整轮。 */
    private suspend fun activity(args: JsonObject): String = try {
        val action = args.argStr("action")
        if (action == "apply" || action == "cancel") changeActivity(action, args.argStr("id"), args.argBool(USER_CONFIRMED_ARG) == true)
        else answer(queries, "activity", args)
    } catch (_: AuthExpiredException) {
        ToolReply.notLoggedIn(LoginType.SS.label)
    }

    // ── 文件 ──

    private val documents = AgentDocumentCache()
    private val uploads = MutableStateFlow(emptyMap<String, LmsUpload>())

    /** 读一份文档：转成文字或页面图（见 [AgentDocReader]），图先攒着等循环来取。 */
    private suspend fun readDocument(files: AgentFiles, document: AgentDocumentCache.Document, args: JsonObject): String {
        val options = AgentDocReader.Options(
            args.argStr("pages"), args.argStr("mode") ?: "auto", args.argInt("text_offset") ?: 0, args.argStr("query"),
        )
        val doc = AgentDocReader.read(files.backend, document.name, document.bytes, options, files.ocr)
        images.emitImage(doc.images)
        return doc.text
    }

    private suspend fun readMaterial(files: AgentFiles, args: JsonObject): String {
        val id = args.argInt("file_id")?.takeIf { it > 0 } ?: return ToolReply.missing("file_id")
        val document = documents.getOrLoad("zyxf:$id") { files.material(id) }
            ?: return ToolReply.failed("read_zyxf_file", "download_or_too_large")
        return readDocument(files, document, args)
    }

    private suspend fun readAttachment(files: AgentFiles, args: JsonObject): String {
        val file = attachment(files, args)
        val document = file.document ?: return file.reply
        if (!AgentDocReader.canRead(document.name)) return "result: unsupported_type; file: ${document.name}"
        return readDocument(files, document, args)
    }

    private class Attachment(val document: AgentDocumentCache.Document?, val upload: LmsUpload?, val reply: String)

    /** 找到思源某个活动里的附件并取回内容。按问法记住：翻页、读完再存时不用重新登录和定位。 */
    private suspend fun attachment(files: AgentFiles, args: JsonObject): Attachment {
        val ref = args.lmsRef()
        val file = args.argStr("file")
        var problem = ToolReply.failed("get_lms_activity.file", "download")
        val key = listOf("lms", ref.courseId, ref.course, ref.activityId, ref.activity, file)
            .joinToString("\n") { it?.toString().orEmpty().trim() }
        val document = documents.getOrLoad(key) {
            val hit = files.findAttachment(ref, file)
            val upload = hit.upload
            if (upload == null) {
                problem = hit.reply
                return@getOrLoad null
            }
            uploads.update { it + (key to upload) }
            files.attachment(upload)?.let { AgentDocumentCache.Document(upload.name, it) }
        }
        return Attachment(document, uploads.value[key], problem)
    }

    /** 学辅资料或思源附件存进「下载」，并记进下载管理。 */
    private suspend fun saveFile(files: AgentFiles, args: JsonObject): String {
        val saved = when (args.argStr("source")) {
            "zyxf" -> files.saveMaterial(args.argInt("file_id")?.takeIf { it > 0 } ?: return ToolReply.missing("file_id"))
            "lms" -> {
                val file = attachment(files, args)
                val document = file.document ?: return file.reply
                file.upload?.let { files.saveAttachment(it, document.bytes) }
            }
            else -> return ToolReply.badValue("source", "zyxf/lms")
        } ?: return ToolReply.failed("save_file", "download")
        return fileSaved(saved)
    }
}

/**
 * 校园工具层之外、各端都能有的工具。新增一件写在这里，各端一起有；传 null（[todos] 为 false）的这一端没有。
 * 只有一端有的（手机定时任务、插件）由那一端自己接在后面。
 */
fun sharedAgentTools(
    /** 天气可以联网更新；后台和自动卡片只读缓存。 */
    refreshWeather: Boolean,
    bus: BusSource,
    todos: Boolean = true,
    locate: (suspend () -> Pair<Double, Double>?)? = null,
    degree: AgentTools? = null,
    venue: AgentTools? = null,
    web: AgentTools? = null,
): List<AgentTools> = listOfNotNull(
    WeatherAgentTools(refresh = refreshWeather),
    SelfTodoAgentTools.takeIf { todos },
    CampusMapAgentTools(locate = locate),
    BusAgentTools(bus),
    degree,
    venue,
    web,
)

/** 演示账号的附加工具，全部读内置数据。 */
fun demoSharedAgentTools(demo: DemoScheduleHost): List<AgentTools> =
    listOf(BusAgentTools(DemoBusSource), DegreeAgentTools(demo.degree))
