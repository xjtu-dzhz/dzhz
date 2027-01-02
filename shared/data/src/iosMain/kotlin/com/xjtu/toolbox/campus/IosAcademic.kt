package com.xjtu.toolbox.campus

import io.ktor.http.Url
import com.xjtu.toolbox.notification.SiteClientIds
import com.xjtu.toolbox.notification.NOTICE_USER_AGENT
import com.xjtu.toolbox.notification.KtorNoticePages
import com.xjtu.toolbox.degree.collectDegreeCurrentCourses
import com.xjtu.toolbox.degree.AppDegreeSource
import com.xjtu.toolbox.lms.LmsApi
import com.xjtu.toolbox.schedule.CourseItem
import com.xjtu.toolbox.schedule.ScheduleChangesMissing
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.AppSchoolCourseSource
import com.xjtu.toolbox.schedule.MobileScheduleRouter
import com.xjtu.toolbox.schedule.JwxtScheduleApi
import com.xjtu.toolbox.auth.alternateSchedules
import com.xjtu.toolbox.auth.channel
import com.xjtu.toolbox.shared.data.l10n.SharedDataStrings
import com.xjtu.toolbox.auth.CampusHttpError
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.fitnessScoreBody
import com.xjtu.toolbox.calendar.SchoolCalendarSource
import com.xjtu.toolbox.calendar.SchoolCalendarSourceCore
import com.xjtu.toolbox.degree.DegreeSource
import com.xjtu.toolbox.fitness.FitnessScoreSource
import com.xjtu.toolbox.fitness.FitnessSource
import com.xjtu.toolbox.lms.LmsTodo
import com.xjtu.toolbox.schedule.HolidayCalendar
import com.xjtu.toolbox.schedule.HolidaySource
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.SchoolCourseSource
import com.xjtu.toolbox.schedule.ServedSchedule
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readRemaining
import kotlinx.io.IOException
import kotlinx.io.readByteArray

// ── 课表 ──

/**
 * 教务的课表、考试、学期、教材。[interactive] 为 false 时撞上短信验证直接抛错，不弹窗也不发短信。
 *
 * 教务会话放久了会过期，过期时会话层重登一次再查。
 */
fun IosCampusSession.timetable(interactive: Boolean): JwxtScheduleSource =
    JwxtScheduleApi(campus.channel(LoginType.JWXT, interactive))

fun IosCampusSession.scheduleChanges(termCode: String) =
    com.xjtu.toolbox.schedule.MobileScheduleRouter.changeEvents(termCode, accountId)

/** 按用户在设置里选的来源取整学期课表。 */
suspend fun IosCampusSession.fetchSchedule(
    source: JwxtScheduleSource,
    termCode: String,
    userInitiated: Boolean,
): ServedSchedule = MobileScheduleRouter.fetch(source, termCode, campus.alternateSchedules(), userInitiated, this::isCurrent)

/** 静默拉一次学堂待办，不弹登录。 */
suspend fun IosCampusSession.lmsTodos(): List<LmsTodo> =
    call { LmsApi(it.channel(LoginType.LMS, interactive = false)).getTodos() }

/** 全国节假日，公开数据。取到的留在实例里，日程和校车共用这一份。 */
val iosHolidays: HolidaySource by lazy { HolidayCalendar { url -> IosPublicHttp.text(url) } }

// ── 方案、全校课表 ──

fun IosCampusSession.degreeProgress(cache: ScheduleCacheStore, interactive: Boolean = true): DegreeSource {
    val teaching = timetable(interactive = false)
    return AppDegreeSource(
        openJwxt = { campus.channel(LoginType.JWXT, interactive) },
        openJwapp = { campus.channel(LoginType.JWAPP, interactive) },
        currentCourses = {
            collectDegreeCurrentCourses(
                currentTerm = { ScheduleCache.readCurrentTerm(cache) },
                loadCourses = { term -> degreeCourses(teaching, cache, term) },
            )
        },
    )
}

/** 某学期的教务课表：先看本机存的，没有再取，取到顺手存下。 */
private suspend fun IosCampusSession.degreeCourses(
    teaching: JwxtScheduleSource, cache: ScheduleCacheStore, term: String?,
): List<CourseItem> {
    val code = term ?: ScheduleCache.readCurrentTerm(cache)
        ?: teaching.currentTerm().also { if (isCurrent()) ScheduleCache.writeCurrentTerm(cache, it) }
    ScheduleCache.readCourses(cache, code, rememberCourseNames = false)?.let { return it }
    val courses = try {
        teaching.schedule(code).courses
    } catch (e: ScheduleChangesMissing) {
        e.courses
    }
    if (isCurrent()) ScheduleCache.writeRawCourses(cache, code, courses)
    return courses
}

fun IosCampusSession.schoolCourses(interactive: Boolean = true): SchoolCourseSource =
    AppSchoolCourseSource(campus.channel(LoginType.JWXT, interactive))

// ── 体测 ──

/** 体测成绩。 */
fun IosCampusSession.fitnessScores(interactive: Boolean = true): FitnessSource =
    FitnessScoreSource { path, fields, legacy -> call { it.fitnessScoreBody(path, fields, legacy, interactive) } }

// ── 校历 ──

/** 学校公开的校历，不用登录。 */
fun iosSchoolCalendar(): SchoolCalendarSource = SchoolCalendarSourceCore { url -> IosPublicHttp.text(url) }

private const val CALENDAR_FILE_LIMIT = 8L * 1024 * 1024

/** 教务处的校历页：和通知站同一套人机验证，过了之后取图也放行。 */
suspend fun schoolCalendarPage(url: String): String = KtorNoticePages(IosPublicHttp.client).page(url)

/** 校历原图。[referer] 是图所在的页面，要先用 [schoolCalendarPage] 取过。 */
suspend fun schoolCalendarBytes(url: String, referer: String? = null): ByteArray =
    IosPublicHttp.client.prepareGet(url) {
        header(HttpHeaders.UserAgent, NOTICE_USER_AGENT)
        SiteClientIds.cookie(Url(url).host)?.let { header(HttpHeaders.Cookie, it) }
        referer?.let { header(HttpHeaders.Referrer, it) }
        // 原图有几兆，校外网络下二十秒不一定够
        timeout { requestTimeoutMillis = 60_000 }
    }.execute { response ->
        if (response.status.value != 200) throw CampusHttpError(response.status.value)
        val bytes = response.bodyAsChannel().readRemaining(CALENDAR_FILE_LIMIT + 1).readByteArray()
        if (bytes.isEmpty() || bytes.size > CALENDAR_FILE_LIMIT) throw IOException(SharedDataStrings.current.commonDataEmptyOrTooLarge)
        bytes
    }
