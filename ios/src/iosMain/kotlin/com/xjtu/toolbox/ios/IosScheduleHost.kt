package com.xjtu.toolbox.ios

import com.xjtu.toolbox.core.net.CampusApi
import com.xjtu.toolbox.core.net.CampusEmptyRoomApi
import com.xjtu.toolbox.core.net.CampusJwxtScheduleApi
import com.xjtu.toolbox.core.net.CampusSchoolCourseApi
import com.xjtu.toolbox.core.net.TermStartData
import com.xjtu.toolbox.core.net.serveData
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.inbox.OwnInbox
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.CustomCourseStore
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.schedule.HolidaySource
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.KeyValueCustomCourseStore
import com.xjtu.toolbox.schedule.KeyValueScheduleCacheStore
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.ScheduleCapability
import com.xjtu.toolbox.schedule.ScheduleChangeEvent
import com.xjtu.toolbox.schedule.ScheduleHost
import com.xjtu.toolbox.schedule.ScheduleLogin
import com.xjtu.toolbox.schedule.ScheduleSession
import com.xjtu.toolbox.schedule.ServedSchedule
import com.xjtu.toolbox.schedule.SourceSchedule
import com.xjtu.toolbox.schedule.TextbookItem
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.util.safeParseJsonObject
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject

/**
 * iOS 的日程页宿主（含考试那一栏）：取数走 `:server` 的教务端点，写法照 `:web` 的 `WebScheduleHost` 的 serve 那一支。
 * 考勤角标、学堂下钻、作业截止、导出 ICS、系统日历骨架阶段都不接。
 */
internal class IosScheduleHost(
    private val client: HttpClient = iosServeClient,
    private val base: String = IosServeConfig.apiBase,
) : ScheduleHost {

    override val honored: Set<ScheduleCapability> = setOf(
        ScheduleCapability.CUSTOM_COURSE_EDIT,
        ScheduleCapability.SCHEDULE_CHANGE_BUBBLE,
        // 详情里「N座」：serve 的 `/api/emptyroom/seat-count`
        ScheduleCapability.SEAT_COUNT,
        // 课表落地后给首页发信号
        ScheduleCapability.HOME_SIGNALS,
    )

    override val gapNotes: Map<ScheduleCapability, String> = mapOf(
        ScheduleCapability.SHARE_FILE to "iOS 骨架版暂不支持导出日历，请在手机或桌面版导出。",
    )

    // Kotlin/Native 上也有 Dispatchers.IO（要 import kotlinx.coroutines.IO）；骨架阶段用 Default 省一层平台差异
    override val io: CoroutineDispatcher = Dispatchers.Default

    override fun onScheduleSynced() = IosHomeSignals.onScheduleSynced()

    override fun postScheduleChange(message: String) {
        InboxStore.post(OwnInbox.scheduleChange(message))
    }

    override val openWeekViewByDefault: Boolean
        get() = iosSettings.scheduleOpenWeekView

    /** 课表族缓存不分账号：服务端只有一个当前账号，换账号时整份清（见 [clearServeScheduleCache]）。 */
    override fun cache(accountId: String?): ScheduleCacheStore = iosScheduleCache()

    override val customCourses: CustomCourseStore =
        KeyValueCustomCourseStore(keyValueStore(CUSTOM_COURSE_STORE))

    /** 本端没有学号：能不能取数由服务端答。 */
    override val login: ScheduleLogin = object : ScheduleLogin {
        override val accountId: String = ""
        override val studentId: String = ""
        override val hasCredentials: Boolean = true
    }

    override val session: ScheduleSession = IosScheduleSession(IosScheduleSource(client, base))

    override val holidays: HolidaySource = IosHolidaySource(client, base)

    override val courseLinks = null

    private val emptyRoom = CampusEmptyRoomApi(client, base, IOS_API_MODE)

    override suspend fun roomSeatCount(location: String): Int? = emptyRoom.seatCount(location)

    companion object {
        /** 课表族缓存与自建日程的落盘名，与其他端同名。 */
        const val SCHEDULE_CACHE_STORE = "schedule_cache"
        const val CUSTOM_COURSE_STORE = "custom_courses"
    }
}

/** 课表族缓存（课表、考试、成绩等与其他端同键同格式的 JSON）。 */
internal fun iosScheduleCache(): ScheduleCacheStore =
    KeyValueScheduleCacheStore(keyValueStore(IosScheduleHost.SCHEDULE_CACHE_STORE))

/** 教务会话那一格：本端没有登录这回事，会话在服务端进程里。 */
private class IosScheduleSession(private val jwxtSource: IosScheduleSource) : ScheduleSession {
    override val source: JwxtScheduleSource get() = jwxtSource
    override val isLoggedIn: Boolean get() = true
    override suspend fun ensureLogin(userInitiated: Boolean): JwxtScheduleSource = jwxtSource
    override suspend fun reAuthenticate(userInitiated: Boolean): JwxtScheduleSource = jwxtSource
    override suspend fun fetchSchedule(
        source: JwxtScheduleSource,
        termCode: String,
        userInitiated: Boolean,
    ): ServedSchedule = ServedSchedule(
        courses = source.schedule(termCode).courses,
        sourceKey = SettingsStore.SCHEDULE_SOURCE_JWXT,
    )
}

/** 教务取数：只走 serve 契约（`/api/jwxt/…`），逐条照 `:web` 的 `WebScheduleSource` 的 serve 分支。 */
private class IosScheduleSource(
    private val client: HttpClient,
    private val base: String,
) : JwxtScheduleSource {

    private val api = CampusApi(client, base, IOS_API_MODE)
    private val jwxt = CampusJwxtScheduleApi(client, base, IOS_API_MODE)

    private var names: Map<String, String> = emptyMap()
    private val weeks = mutableMapOf<String, Int>()
    private var current: String? = null

    override fun termNames(): Map<String, String> = names

    override fun termWeeksOf(term: String): Int? = weeks[term]

    override suspend fun currentTerm(): String = current ?: api.term().also { current = it }

    /** `schedule?merged=1`：服务端已把调停补课合进格子。 */
    override suspend fun schedule(term: String?): SourceSchedule =
        jwxt.mergedSchedule(term?.trim().orEmpty().ifEmpty { currentTerm() })

    /** 教材接口不要学号：服务端从会话里取。 */
    override val textbooksWithoutStudentId: Boolean get() = true

    override suspend fun changes(term: String): List<ScheduleChangeEvent> = jwxt.changes(term)

    override suspend fun examSchedule(term: String?): List<ExamItem> = jwxt.examSchedule(term)

    /** `term-start` 只答当前学期：问别的学期时它会错答成当前学期，所以直接抛错。 */
    override suspend fun termStart(term: String): TermStartData {
        val code = term.trim()
        val now = currentTerm()
        if (code.isNotEmpty() && code != now) {
            throw UnsupportedOperationException("iOS 骨架版只能查看当前学期（$now）")
        }
        val start = api.termStart(code)
        if (code.isNotEmpty() && start.totalWeeks > 0) weeks[code] = start.totalWeeks
        return start
    }

    override suspend fun termList(): List<String> {
        if (names.isEmpty()) {
            names = CampusSchoolCourseApi(client, base, IOS_API_MODE).terms().associate { it.code to it.name }
        }
        return names.keys.toList()
    }

    override suspend fun textbooks(studentId: String, term: String?): List<TextbookItem> = jwxt.textbooks(term)
}

/** 节假日：`/api/calendar/holidays`，一周刷新一次并落进课表缓存。照 `:web` 的 `WebHolidaySource`。 */
private class IosHolidaySource(
    private val client: HttpClient,
    private val base: String,
) : HolidaySource {

    override fun peekCached(cache: ScheduleCacheStore): Map<LocalDate, String> =
        parseHolidays(cache.readJson(CACHE_KEY, Long.MAX_VALUE))

    override suspend fun refresh(cache: ScheduleCacheStore, force: Boolean): Map<LocalDate, String> {
        val cached = peekCached(cache)
        val fresh = cache.ageMsOfJson(CACHE_KEY)?.let { it < REFRESH_INTERVAL_MS } == true
        if (!force && cached.isNotEmpty() && fresh) return cached
        val data = try {
            client.serveData("加载节假日", base, "/api/calendar/holidays")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return cached
        }
        val holidays = data["holidays"] as? JsonObject ?: return cached
        if (holidays.isEmpty()) return cached
        cache.writeJson(CACHE_KEY, holidays.toString())
        return peekCached(cache)
    }

    private fun parseHolidays(json: String?): Map<LocalDate, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return json.safeParseJsonObject().entries.mapNotNull { (date, name) ->
            runCatching { LocalDate.parse(date) to name.safeString() }.getOrNull()
        }.toMap()
    }

    private companion object {
        const val CACHE_KEY = "holiday_dates"
        const val REFRESH_INTERVAL_MS = 7L * 24 * 3600 * 1000
    }
}
