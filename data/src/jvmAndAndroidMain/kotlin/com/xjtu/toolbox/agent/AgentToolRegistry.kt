package com.xjtu.toolbox.agent

import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.profile.UsualCampus
import com.xjtu.toolbox.profile.CallNames
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.attendance.AppAttendanceSource
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.StaleSessionOperation
import com.xjtu.toolbox.calendar.SchoolCalendarApi
import com.xjtu.toolbox.card.AppCampusCardSource
import com.xjtu.toolbox.coupon.CouponApi
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.emptyroom.StudySeatHooks
import com.xjtu.toolbox.faculty.FacultyApi
import com.xjtu.toolbox.fitness.FitnessApi
import com.xjtu.toolbox.lms.AppLmsSource
import com.xjtu.toolbox.lms.LmsDueStore
import com.xjtu.toolbox.lms.LmsSource
import com.xjtu.toolbox.lms.LmsUpload
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.NotificationApi
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.AppSchoolCourseSource
import com.xjtu.toolbox.schedule.JwxtScheduleApi
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.SystemCalendarRules
import com.xjtu.toolbox.schedule.readAs
import com.xjtu.toolbox.schedule.writeAs
import com.xjtu.toolbox.score.ScoreReportApi
import com.xjtu.toolbox.ss.SsActivityApi
import com.xjtu.toolbox.util.todayOnCampus
import com.xjtu.toolbox.zyxf.ZyxfAgentQuery
import com.xjtu.toolbox.zyxf.ZyxfApi
import com.xjtu.toolbox.zyxf.breadcrumb
import com.xjtu.toolbox.zyxf.download
import com.xjtu.toolbox.zyxf.listFolder
import com.xjtu.toolbox.zyxf.readBytes
import com.xjtu.toolbox.zyxf.search
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * 安卓和桌面给 [CampusAgentTools] 接的数据和动作：把 [AgentToolEnv] 里的会话、缓存接给公共查询。
 * 同一站点会话由 [CampusQueries] 复用。
 */
class AgentToolRegistry(
    private val env: AgentToolEnv,
    /** 记住的用户偏好（[AgentMemory]）：宿主可以换一份落盘实现，见那个类的 KDoc。 */
    memory: AgentMemory = AgentMemory(),
    /** 端上的能力槽位（见 `:feature:agent` 的 [AgentHost]）：闹钟、应用设置那几档由它接。 */
    private val host: AgentHost,
    allowInteractiveLogin: Boolean = false,
    /** 教师检索（公开站点）；测试可换成夹具。 */
    private val faculty: FacultyApi = FacultyApi(),
    /** DeepSeek Key（同联网搜索），给扫描页和老式 doc/ppt 做 OCR；空串则只在本机读。 */
    ocrKey: String = "",
    private val demo: DemoScheduleHost? = null,
) : CampusAgentTools(memory, allowInteractiveLogin, Dispatchers.IO) {
    /** 缓存、会话都是创建时那个账号的，之后换了账号这份工具就作废。 */
    private val account: String? = demo?.login?.accountId ?: AccountContext.activeAccountId

    override fun isCurrent(): Boolean = demo != null || AccountContext.activeAccountId == account
    override val seatAccount: String? get() = account
    override val appSettings: AgentAppSettings?
        get() = host.appSettings?.takeIf { interactive && demo == null && AgentCapability.APP_SETTINGS in host.honored }

    private val campus = CampusQueries(
        env.sessionManager, env.cache, env.customCourses, SchoolCalendarApi(), allowInteractiveLogin, ::isCurrent,
    )
    override val rooms: RoomAgentQueries = demo?.let { demoAgentRooms(it) } ?: campus.rooms(
        store = env.emptyRoomStore,
        sourcePref = { keyValueStore("empty_room").getString("empty_room_source") },
        here = env::locate,
        usualCampus = { UsualCampus.of(account) },
        seatAccount = { account },
    )
    private val materials = ZyxfAgentQuery(
        search = { ZyxfApi.search(it) },
        folder = { id, sort, desc -> ZyxfApi.listFolder(id, sort, desc) },
        breadcrumb = { ZyxfApi.breadcrumb(it) },
    )

    override val queries: AcademicQueries = demo?.let {
        demoAgentQueries(it, ::notices, ::yellowPage, ::findFaculty, ::listMaterials)
    } ?: AcademicQueries(
        schedule = { name, args -> campus.schedule(name, args, ::lmsLinks, ::calendarNote) },
        grades = ::grades,
        calendar = campus::calendar,
        textbooks = ::textbooks,
        notices = ::notices,
        rooms = { args -> rooms.answer(args).let { ScheduleAgentResult(it.text, it.widget) } },
        yellowPage = ::yellowPage,
        schoolCourses = ::schoolCourses,
        attendance = { limit ->
            campus.query(LoginType.ATTENDANCE) { AttendanceAgentQuery.query(AppAttendanceSource(it), env.cache, limit, ::isCurrent) }
        },
        fitness = { year ->
            campus.query(LoginType.FITNESS) { ScheduleAgentResult(fitnessAgentQuery(FitnessApi(it), year, ::isCurrent)) }.text
        },
        coupons = { status ->
            campus.query(LoginType.COUPON) {
                ScheduleAgentResult(CouponAgentQuery.read(status, env.cache, CouponApi(it)::queryCoupons, ::isCurrent))
            }.text
        },
        library = { args -> campus.query(LoginType.LIBRARY) { AgentLibraryLookup(it, env).query(args) } },
        card = { days, detail ->
            campus.query(LoginType.CAMPUS_CARD) {
                CardAgentQuery.query(AppCampusCardSource(it, env.cardStore), env.cache, days, detail, ::isCurrent)
            }
        },
        materials = ::listMaterials,
        faculty = ::findFaculty,
        lms = { name, args -> campus.query(LoginType.LMS) { lms(AppLmsSource(it)).query(name, args) } },
        appGuide = { APP_GUIDE },
        advisor = { env.advisorContacts().takeIf { it.isNotEmpty() }?.joinToString("\n") ?: ToolReply.empty("advisor_contact") },
        activity = { args ->
            campus.query(LoginType.SS) {
                ScheduleAgentResult(SsActivityAgentQuery(SsActivityApi(it)).query(
                    args.argStr("action").orEmpty(), args.argStr("keyword"), args.argStr("id"), args.argStr("order"),
                ))
            }.text
        },
    )

    // ── 这两端自己的动作 ──

    override val honored: Set<AgentCapability> get() = host.honored
    override val offered: Set<String>? get() = if (demo == null) null else DEMO_AGENT_TOOLS
    override val canRemindSeat: Boolean get() = demo == null && StudySeatHooks.canRemind()
    override val events = AgentEventTarget(
        account.orEmpty(), env.cache, env.customCourses, { campus.loadSchedule(null) }, env::onScheduleEventsChanged,
    )

    override fun canOpen(route: AppRoute): Boolean = env.canOpen(route)
    override fun pageImage(path: String): String? = host.imageDataUri(path)
    override fun setAlarm(hour: Int?, minute: Int?, message: String?, days: String?): String = host.setAlarm(hour, minute, message, days)

    override suspend fun changeActivity(action: String, id: String?, confirmed: Boolean): String {
        val site = campus.site(LoginType.SS)
        val session = site.session ?: return site.problem
        return changeAgentActivity(
            SsActivityApi(session), action, id, confirmed,
            ensureCurrent = { if (!isCurrent()) throw StaleSessionOperation() },
            show = { show(it) },
        )
    }

    override val files: AgentFiles = object : AgentFiles {
        override val backend get() = env.docBackend
        override val ocr = ocrKey.takeIf { it.isNotBlank() }?.let { DeepSeekOcr(it) }

        override suspend fun material(fileId: Int) =
            ZyxfApi.readBytes(fileId)?.let { (name, bytes) -> AgentDocumentCache.Document(name, bytes) }

        override suspend fun findAttachment(ref: LmsRef, file: String?): LmsAttachmentHit {
            val site = lmsSite()
            return site.source?.let { lms(it).findAttachment(ref, file) } ?: LmsAttachmentHit(reply = site.problem)
        }

        override suspend fun attachment(upload: LmsUpload): ByteArray? = lmsSite().source?.uploadBytes(upload)

        override suspend fun saveMaterial(fileId: Int): String? = ZyxfApi.download(env.zyxfSaver, fileId)?.name

        override suspend fun saveAttachment(upload: LmsUpload, bytes: ByteArray): String? =
            upload.name.takeIf { env.saveDownload(it, bytes) != null }
    }

    private class LmsSite(val source: LmsSource?, val problem: String = "")

    private suspend fun lmsSite(): LmsSite {
        demo?.let { return LmsSite(it.lms) }
        val site = campus.site(LoginType.LMS)
        return LmsSite(site.session?.let { AppLmsSource(it) }, site.problem)
    }

    // ── 查询的数据从哪来 ──

    private suspend fun grades(term: String?): AgentGradesResult {
        val site = campus.site(LoginType.JWXT)
        val session = site.session ?: return AgentGradesResult(site.problem)
        val studentId = env.activeUsername.ifBlank { return AgentGradesResult(ToolReply.failed("lookup", "no_student_id")) }
        return GradesAgentQuery.query(term, env.cache, ::isCurrent) { ScoreReportApi(session).getReportedGrade(studentId) }
    }

    private suspend fun textbooks(course: String?, term: String?): ScheduleAgentResult {
        val site = campus.site(LoginType.JWXT)
        return ScheduleAgentResult(TextbookAgentQuery.load(
            course, term, env.cache, env.activeUsername,
            source = { site.session?.let(::JwxtScheduleApi) },
            isCurrent = ::isCurrent,
            unavailable = { site.problem },
        ))
    }

    private suspend fun schoolCourses(args: JsonObject): String {
        var problem = ""
        return SchoolCourseAgentQuery.search(
            args,
            open = {
                val site = campus.site(LoginType.JWXT)
                problem = site.problem
                site.session?.let { AppSchoolCourseSource(it) }
            },
            isCurrent = ::isCurrent,
            unavailable = { problem },
        )
    }

    private suspend fun notices(args: JsonObject): ScheduleAgentResult {
        val api = NotificationApi()
        return AgentNoticeQueries(
            env.cache,
            identityNoticeSources = {
                val (department, academy) = env.profileOrgs()
                // 学院从本地缓存里取，不为此联网；取不到就只用校级几个站
                val departments = listOfNotNull(
                    department, env.cardInfo()?.department,
                    env.cache.readAs<YwtbIdentity>(YWTB_IDENTITY_KEY, ScheduleCache.TERM_TTL_MS)?.college,
                )
                AgentNoticeQueries.sources(env.accountType == AccountType.POSTGRADUATE, departments, academy)
            },
            latest = { sources, deadline -> api.getMergedNotificationsWithSkipped(sources, 1, deadlineMs = deadline) },
            search = { sources, keyword -> api.search(sources, keyword) },
        ).query(args)
    }

    private suspend fun yellowPage(query: String?, category: String?, limit: Int): String =
        yellowPageAgentQuery(env.yellowPage(), query, category, limit)

    private suspend fun findFaculty(args: JsonObject): String =
        FacultyAgentQuery.query(args) { query, limit -> faculty.searchAll(query, limit = limit) }

    private suspend fun listMaterials(args: JsonObject): ScheduleAgentResult = materials.query(args, canSave = true)

    private fun lms(source: LmsSource) = LmsAgentQueries(
        source, env.cache.takeIf { demo == null },
        storedDues = { if (demo != null) emptyList() else LmsDueStore.load(account.orEmpty()) },
        includeLinks = true,
    )

    /** 只读本机缓存（思源课程表、作业截止记录），不联网。 */
    private suspend fun lmsLinks(): ScheduleAgentQueries.LmsLinks? =
        cachedScheduleLmsLinks(env.cache, account.orEmpty(), ::isCurrent, loadDues = LmsDueStore::load)

    /** 系统日历里 [from] 起 [days] 天的日程，一条一行；用户没允许或没有时空串。 */
    private suspend fun calendarNote(from: LocalDate, days: Int, term: String, startDate: LocalDate): String {
        val (begin, end) = SystemCalendarRules.queryWindow(from, days)
        val events = env.systemCalendar(begin, end)
        if (events.isEmpty()) return ""
        return systemCalendarNote(from, days, startDate, events, env.customCourses.getByTerm(account.orEmpty(), term))
    }

    // ── 用户画像 ──

    /** 一网通办拉到的身份。姓名、学院都是死数据，记下来免得为它反复联网。 */
    @Serializable
    private data class YwtbIdentity(val name: String = "", val college: String = "")

    /** 见 [YwtbIdentity]。缓存目录本身按账号隔离，键不必再带账号。 */
    private val YWTB_IDENTITY_KEY = "agent_ywtb_identity"

    /**
     * 组装用户画像，注入首条 system prompt，写哪些见 [agentUserProfile]。
     * 姓名（只用来算称呼）和学院优先读缓存（昵称、校园卡），缺失则在线拉一网通办个人信息并缓存。
     *
     * **不缓存拼好的结果。** 这段话是从昵称、校园卡、学籍档案几处**本地**存储拼出来的，
     * 重算一次只是几个磁盘读。缓存成品反而要在每个上游变化点手动失效，而以前一处都没有：
     * 先用屁岱、后进「我的」页把学籍档案补上，画像里就一直缺校区、专业、班级，
     * 要等 TTL 到期才换——期间屁岱会拿兴庆的教室回答创新港的学生，正是校区字段要防的事。
     * 现在每次重算，档案补上、登录完成都当场反映到下一句。
     *
     * @param allowNetwork 本地补不齐姓名/学院时，是否允许联网拉一网通办。没登录时每轮都去
     *   撞一次网络只会白等，所以由调用方控制节奏（见 AgentViewModel）。
     */
    override suspend fun userContext(allowNetwork: Boolean): String = withContext(Dispatchers.IO) {
        if (demo != null) return@withContext demo.student.profileLines(CallNames.of(DEMO_ACCOUNT_ID, demo.student.name)).joinToString("\n")
        val (name, college) = nameAndCollege(allowNetwork)
        agentUserProfile(
            callName = CallNames.forAgent(account, name.orEmpty()),
            campus = UsualCampus.of(account).campus,
            accountType = env.accountType,
            studentId = env.activeUsername,
            term = ScheduleCache.readCurrentTerm(env.cache),
            profile = runCatching { env.profile() }.getOrNull(),
            college = college,
            thisYear = todayOnCampus().year,
        )
    }

    /** 本人的学号和真实姓名，只读本机。 */
    fun ownIdentity(): OwnIdentity {
        if (demo != null) return OwnIdentity(demo.student.studentId, demo.student.name)
        val profile = runCatching { env.profile() }.getOrNull()
        val card = runCatching { env.cardInfo() }.getOrNull()
        return OwnIdentity.of(
            account = env.activeUsername.ifBlank { account.orEmpty() },
            name = profile?.name?.ifBlank { null } ?: savedNameAndCollege().first.orEmpty(),
            profile?.sno, card?.studentNo,
        )
    }

    private fun savedNameAndCollege(): Pair<String?, String?> {
        var name = runCatching { env.nickname() }
            .getOrNull()?.takeIf { it.isNotBlank() }
        var college: String? = null
        runCatching { env.cardInfo() }.getOrNull()?.let { ci ->
            if (name.isNullOrBlank()) name = ci.name.takeIf { it.isNotBlank() }
            college = ci.department.takeIf { it.isNotBlank() }
        }
        // 一网通办那一趟是这里唯一的网络开销，所以单独把结果记下来：姓名和学院是死数据，
        // 记住了就不必再为它联网。缓存目录本身按账号隔离，不会串到别的账号。
        if (name.isNullOrBlank() || college.isNullOrBlank()) {
            env.cache.readAs<YwtbIdentity>(YWTB_IDENTITY_KEY, ScheduleCache.TERM_TTL_MS)?.let { id ->
                if (name.isNullOrBlank()) name = id.name.takeIf { it.isNotBlank() }
                if (college.isNullOrBlank()) college = id.college.takeIf { it.isNotBlank() }
            }
        }
        return name to college
    }

    /** 姓名与学院：昵称、校园卡、记下的一网通办身份依次补，还缺且 [allowNetwork] 才联网拉一网通办。 */
    private suspend fun nameAndCollege(allowNetwork: Boolean): Pair<String?, String?> {
        var (name, college) = savedNameAndCollege()
        if (allowNetwork && (name.isNullOrBlank() || college.isNullOrBlank())) {
            campus.site(LoginType.YWTB).session?.let { ywtbSite ->
                runCatching { env.ywtbIdentity(ywtbSite) }.getOrNull()?.let { (userName, organization) ->
                    if (name.isNullOrBlank()) name = userName.takeIf { it.isNotBlank() }
                    if (college.isNullOrBlank()) college = organization.takeIf { it.isNotBlank() }
                    val fetchedName = name.orEmpty()
                    val fetchedCollege = college.orEmpty()
                    if (fetchedName.isNotBlank() || fetchedCollege.isNotBlank()) {
                        runCatching { env.cache.writeAs(YWTB_IDENTITY_KEY, YwtbIdentity(fetchedName, fetchedCollege)) }
                    }
                }
            }
        }

        return name to college
    }
}
