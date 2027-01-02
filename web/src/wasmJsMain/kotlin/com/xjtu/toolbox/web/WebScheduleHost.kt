package com.xjtu.toolbox.web

import com.xjtu.toolbox.bus.BusTrips
import com.xjtu.toolbox.core.net.CampusEmptyRoomApi
import com.xjtu.toolbox.core.net.CampusAttendanceApi
import com.xjtu.toolbox.core.net.CampusLmsApi
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.inbox.OwnInbox
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.CourseLinkAccess
import com.xjtu.toolbox.schedule.CustomCourse
import com.xjtu.toolbox.schedule.HolidaySource
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.KeyValueCustomCourseStore
import com.xjtu.toolbox.schedule.KeyValueScheduleCacheStore
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.ScheduleCapability
import com.xjtu.toolbox.schedule.ScheduleHost
import com.xjtu.toolbox.schedule.ScheduleLogin
import com.xjtu.toolbox.schedule.ScheduleSession
import com.xjtu.toolbox.schedule.ScheduleChangeEvent
import com.xjtu.toolbox.schedule.ScheduleChangesMissing
import com.xjtu.toolbox.schedule.readStaleAs
import com.xjtu.toolbox.schedule.writeAs
import com.xjtu.toolbox.schedule.ServedSchedule
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.lms.LmsDue
import com.xjtu.toolbox.util.safeParseJsonObject
import com.xjtu.toolbox.util.safeString
import com.xjtu.toolbox.core.net.serveData
import com.xjtu.toolbox.web.l10n.WebStrings
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject

/** Web 端的日程页宿主面（`ScheduleHost`）。 */
internal class WebScheduleHost(
    private val client: HttpClient,
    owner: WebScheduleOwner? = null,
    private val cacheOnly: Boolean = false,
    onStale: (WebScheduleOwner?) -> Unit = {},
) : ScheduleHost {
    val access = WebScheduleAccess(owner, { readScheduleOwner(client) }, onStale)
    private val verifiedAccess = access.takeIf { owner != null }

    override fun captureSession(): () -> Boolean = access::current

    override val honored: Set<ScheduleCapability> = buildSet {
        if (owner != null) add(ScheduleCapability.CUSTOM_COURSE_EDIT)
        // 调课/停课的气泡：一条自己的提醒写进 `:core` 的收纳（见类 KDoc 与 [postScheduleChange]）
        add(ScheduleCapability.SCHEDULE_CHANGE_BUBBLE)
        add(ScheduleCapability.SEAT_COUNT)
        // 考勤（角标 + 本次考勤）、思源下钻、作业截止
        if (!cacheOnly) {
            add(ScheduleCapability.ATTENDANCE)
            add(ScheduleCapability.LMS_LINK)
            add(ScheduleCapability.DUE_HOMEWORK)
        }
    }

    /**
     * 这一端没接的那一档一句（见 [ScheduleHost.gapNotes]，共享日程屏把它画在**本该有那一块的位置**）。
     *
     * 只写 [ScheduleCapability.SHARE_FILE]：日程页顶那条总说明讲的是**取数**
     * 与在屏上没有落点的能力级缺口，而「导出日历 (ICS)」这一行落在导出菜单里 —— 那一格空着最像
     * 「坏了」，所以缺口说明就放在它本该出现的地方。文案：这一端没有什么 / 为什么 / 去哪儿能用。
     */
    override val gapNotes: Map<ScheduleCapability, String>
        get() = mapOf(
            ScheduleCapability.SHARE_FILE to WebStrings.current.scheduleIcsGapNote,
        )

    /** 课表变更（调课/停课/换教室）冒一条气泡。 */
    override fun postScheduleChange(message: String, owner: String?) {
        if (owner.isNullOrBlank() || owner != login.accountId) return
        if (access.current()) InboxStore.post(OwnInbox.scheduleChange(message))
    }

    override fun cache(accountId: String?): ScheduleCacheStore =
        KeyValueScheduleCacheStore(keyValueStore(SCHEDULE_CACHE_STORE))

    private val localCourses = KeyValueCustomCourseStore(WebCourseRowsStore(keyValueStore(CUSTOM_COURSE_STORE)))
    override val customCourses = WebCustomCourses(localCourses, access)

    suspend fun unassignedCourses(): List<CustomCourse> = localCourses.snapshotForAppend("")

    suspend fun claimCourses(owner: WebScheduleOwner, pending: List<CustomCourse>) {
        access.beforeWrite(owner.key)
        localCourses.claimUnassigned(owner.key, pending, access::current)
    }

    /** 无法确定身份时不读取旧版空账号日程，也不开放编辑。 */
    override val login: ScheduleLogin = object : ScheduleLogin {
        override val accountId: String = owner?.key ?: "web:unavailable"
        override val studentId: String = ""
        /** `true`：本端能不能取数由服务端答。 */
        override val hasCredentials: Boolean = !cacheOnly
    }

    override val session: ScheduleSession = WebScheduleSession(
        if (cacheOnly) null else WebScheduleSource(client, verifiedAccess),
        owner?.let { cache(it.key) },
        login.accountId,
        access::current,
    )

    override val holidays: HolidaySource = WebHolidaySource(client, cacheOnly)

    init {
        // 每周重复的校车要避开节假日
        BusTrips.holidays = { account -> holidays.peekCached(cache(account)).keys }
    }

    /** 课程详情里的两项下钻（思源学堂 / 本次考勤）与课格子上的考勤角标。 */
    override val courseLinks: CourseLinkAccess? = if (!cacheOnly) {
        WebCourseLinkAccess(
            attendance = CampusAttendanceApi(client, API_BASE),
            lms = CampusLmsApi(client, API_BASE),
        )
    } else {
        null
    }

    /**
     * 今日栏「接下来」的作业截止：`GET /api/lms/due`（服务端读它自己落盘的那一份，本端不为此请求学堂）。
     *
     * `accountId` 派不上：serve 那一侧按它自己的当前账号读（与其余二十多族同一条）。读不到就是空表
     * （服务端也是这套语义）⇒ 那一档自然不画。
     */
    override suspend fun dueHomeworks(accountId: String): List<LmsDue> =
        if (!cacheOnly) {
            runCatching { lmsApi.dueHomeworks() }.getOrDefault(emptyList()).also { verifiedAccess?.verify() }
        } else emptyList()

    /**
     * 「课表显示考勤角标」那一格：与 App / 桌面**同一个键、同一个默认值（默认开）**。
     *
     * 设置页那一行是共享屏画的（`SettingsScreen` 里那个开关也在本端真能改）⇒ 能读也能改。
     * 没开的人不该为点开一门课付一次考勤取数的代价（共享屏自己按这一格决定要不要拉，见 `CourseLinkSections`）。
     */
    override val attendanceBadgeEnabled: Boolean get() = settings.scheduleAttendanceBadge
    override val openWeekViewByDefault: Boolean get() = settings.scheduleOpenWeekView

    /** 思源学堂那一族的取数（作业截止 / 课程配对都走它）。 */
    private val lmsApi = CampusLmsApi(client, API_BASE)

    /** 设置（考勤角标那一格）：与设置屏同一份键值存储。 */
    private val settings = SettingsStore()

    /** 详情里「N座」那一格。 */
    private val emptyRoom = CampusEmptyRoomApi(client, API_BASE)

    override suspend fun roomSeatCount(location: String): Int? = emptyRoom.seatCount(location)

    companion object {
        /** 课表族缓存的键前缀（wasm 上落在 `xjtu-toolbox.schedule_cache.*`）。 */
        const val SCHEDULE_CACHE_STORE = "schedule_cache"

        /** 自建日程那张表（`xjtu-toolbox.custom_courses.*`）。 */
        const val CUSTOM_COURSE_STORE = "custom_courses"
    }
}

/** 教务会话那一格：本端没有登录这回事，会话在服务端进程里。 */
internal class WebScheduleSession(
    override val source: JwxtScheduleSource?,
    private val cache: ScheduleCacheStore?,
    private val accountId: String,
    private val current: () -> Boolean,
) : ScheduleSession {

    override val isLoggedIn: Boolean get() = source != null

    override suspend fun ensureLogin(userInitiated: Boolean): JwxtScheduleSource = checkNotNull(source) { WebStrings.current.scheduleSessionRetryOwner }

    override suspend fun reAuthenticate(userInitiated: Boolean): JwxtScheduleSource = ensureLogin(userInitiated)

    private val changes = mutableMapOf<String, List<ScheduleChangeEvent>>()
    private fun changesKey(termCode: String) = "changes:$accountId:$termCode"

    override fun changeEvents(termCode: String): List<ScheduleChangeEvent> {
        if (!current()) return emptyList()
        return changes.getOrPut(termCode) {
            cache?.readStaleAs<List<ScheduleChangeEvent>>(changesKey(termCode)).orEmpty()
        }
    }

    override suspend fun fetchSchedule(
        source: JwxtScheduleSource,
        termCode: String,
        userInitiated: Boolean,
    ): ServedSchedule {
        val result = source.schedule(termCode)
        if (result.changesMissing) throw ScheduleChangesMissing(result.courses)
        if (!current()) throw CancellationException()
        changes[termCode] = result.changes
        // 成功返回空列表也要覆盖旧记录。存储空间不足时仍显示本次结果。
        cache?.writeAs(changesKey(termCode), result.changes)
        return ServedSchedule(courses = result.courses, sourceKey = SettingsStore.SCHEDULE_SOURCE_JWXT)
    }
}

/** 节假日那一格：从 `/api/calendar/holidays` 取并落进课表缓存。 */
private class WebHolidaySource(
    private val client: HttpClient,
    private val cacheOnly: Boolean,
) : HolidaySource {

    override fun peekCached(cache: ScheduleCacheStore): Map<LocalDate, String> =
        parseHolidays(cache.readJson(CACHE_KEY, Long.MAX_VALUE))

    override suspend fun refresh(cache: ScheduleCacheStore, force: Boolean): Map<LocalDate, String> {
        if (cacheOnly) return peekCached(cache)
        val cached = peekCached(cache)
        val fresh = cache.ageMsOfJson(CACHE_KEY)?.let { it < REFRESH_INTERVAL_MS } == true
        if (!force && cached.isNotEmpty() && fresh) return cached
        val data = try {
            client.serveData(WebStrings.current.scheduleHolidaysLoad, API_BASE, "/api/calendar/holidays")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return cached
        }
        val holidays = data["holidays"] as? JsonObject ?: return cached
        if (holidays.isEmpty()) return cached
        cache.writeJson(CACHE_KEY, holidays.toString())
        return peekCached(cache)
    }

    private companion object {
        const val CACHE_KEY = "holiday_dates"
        const val REFRESH_INTERVAL_MS = 7L * 24 * 3600 * 1000
    }

    private fun parseHolidays(json: String?): Map<LocalDate, String> {
        if (json.isNullOrBlank()) return emptyMap()
        val root = json.safeParseJsonObject()
        return root.entries.mapNotNull { (date, name) ->
            runCatching { LocalDate.parse(date) to name.safeString() }.getOrNull()
        }.toMap()
    }
}
