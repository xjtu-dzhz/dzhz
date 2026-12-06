package com.xjtu.toolbox.demo

import com.xjtu.toolbox.schedule.CourseLinkAccess
import com.xjtu.toolbox.schedule.CustomCourse
import com.xjtu.toolbox.schedule.CustomCourseStore
import com.xjtu.toolbox.schedule.HolidaySource
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.ScheduleCapability
import com.xjtu.toolbox.schedule.ScheduleHost
import com.xjtu.toolbox.schedule.ScheduleLogin
import com.xjtu.toolbox.schedule.ScheduleSession
import com.xjtu.toolbox.schedule.ServedSchedule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

/** 每次进入演示新建一份。构造参数不包含真实宿主或任何平台存储。 */
class DemoScheduleHost(clock: Clock = Clock.System) : ScheduleHost {
    private val source = DemoScheduleSource(clock)
    val student = DemoStudent(source, clock)
    private val cache = DemoScheduleCache(clock)
    override val honored: Set<ScheduleCapability> = emptySet()
    override val friendTimetables = null
    override val rememberCourseNames: Boolean get() = false
    override val trackScheduleSource: Boolean get() = false
    override val courseLinks: CourseLinkAccess? = null
    override val customCourses: CustomCourseStore = NoCustomCourses
    override val login: ScheduleLogin = object : ScheduleLogin {
        override val accountId = DemoScheduleSource.STUDENT_ID
        override val studentId = DemoScheduleSource.STUDENT_ID
        override val hasCredentials = false
    }
    override val session: ScheduleSession = object : ScheduleSession {
        override val source = this@DemoScheduleHost.source
        override val isLoggedIn = true
        override suspend fun ensureLogin(userInitiated: Boolean) = source
        override suspend fun reAuthenticate(userInitiated: Boolean) = source
        override suspend fun fetchSchedule(source: JwxtScheduleSource, termCode: String, userInitiated: Boolean) =
            ServedSchedule(this.source.schedule(termCode).courses, "demo")
    }
    override val holidays: HolidaySource = object : HolidaySource {
        override fun peekCached(cache: ScheduleCacheStore): Map<LocalDate, String> = emptyMap()
        override suspend fun refresh(cache: ScheduleCacheStore, force: Boolean): Map<LocalDate, String> = emptyMap()
    }

    fun currentSchedule() = source.currentSchedule()

    override fun cache(accountId: String?): ScheduleCacheStore = cache
}

private class DemoScheduleCache(private val clock: Clock) : ScheduleCacheStore {
    private data class Entry(val json: String, val timeMs: Long)
    private val entries = MutableStateFlow<Map<String, Entry>>(emptyMap())

    override fun readJson(key: String, ttlMs: Long): String? {
        val entry = entries.value[key] ?: return null
        if (clock.now().toEpochMilliseconds() - entry.timeMs <= ttlMs) return entry.json
        entries.update { if (it[key] === entry) it - key else it }
        return null
    }

    override fun writeJson(key: String, json: String) {
        val entry = Entry(json, clock.now().toEpochMilliseconds())
        entries.update { it + (key to entry) }
    }

    override fun readJsonStale(key: String): String? = entries.value[key]?.json
    override fun dropJson(key: String) { entries.update { it - key } }
    override fun ageMsOfJson(key: String): Long? = entries.value[key]?.let { clock.now().toEpochMilliseconds() - it.timeMs }
}

private object NoCustomCourses : CustomCourseStore {
    override fun observeByTerm(accountId: String, termCode: String) = flowOf(emptyList<CustomCourse>())
    override suspend fun getByTerm(accountId: String, termCode: String): List<CustomCourse> = emptyList()
    override suspend fun getConflicts(
        accountId: String, termCode: String, dayOfWeek: Int, startSection: Int, endSection: Int,
    ): List<CustomCourse> = emptyList()
    override suspend fun getAll(accountId: String): List<CustomCourse> = emptyList()
    override suspend fun insert(course: CustomCourse): Long = unsupported()
    override suspend fun update(course: CustomCourse): Unit = unsupported()
    override suspend fun delete(course: CustomCourse): Unit = unsupported()
    override suspend fun deleteByAccount(accountId: String): Unit = unsupported()

    private fun unsupported(): Nothing = error("演示会话不支持编辑自建日程")
}
