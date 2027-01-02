package com.xjtu.toolbox.server

import com.xjtu.toolbox.profile.UsualCampus
import com.xjtu.toolbox.agent.APP_GUIDE
import com.xjtu.toolbox.agent.AcademicQueries
import com.xjtu.toolbox.agent.AgentMemory
import com.xjtu.toolbox.agent.AgentCapability
import com.xjtu.toolbox.agent.CampusAgentTools
import com.xjtu.toolbox.agent.CampusQueries
import com.xjtu.toolbox.agent.FacultyAgentQuery
import com.xjtu.toolbox.agent.ScheduleAgentResult
import com.xjtu.toolbox.agent.yellowPageAgentQuery
import com.xjtu.toolbox.calendar.SchoolCalendarSource
import com.xjtu.toolbox.faculty.FacultyApi
import com.xjtu.toolbox.schedule.CustomCourseStore
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.yellowpage.YellowPageSource
import kotlinx.coroutines.Dispatchers

/** serve 侧的白名单工具层：只开放 [NAMES] 里的查询，怎么查和安卓、桌面同一份。 */
internal class ServeAgentTools(
    session: ServeSession,
    memory: AgentMemory,
    dataCache: ScheduleCacheStore,
    customCourses: CustomCourseStore,
    calendar: SchoolCalendarSource,
    yellowPage: YellowPageSource,
    faculty: FacultyApi,
) : CampusAgentTools(memory, interactive = false, Dispatchers.IO) {
    private val campus = CampusQueries(session.sessionManager, dataCache, customCourses, calendar)
    override val rooms = campus.rooms(usualCampus = { UsualCampus.of(cache = dataCache) })

    override val honored = emptySet<AgentCapability>()
    override val offered = NAMES.toSet()

    override val queries = AcademicQueries(
        schedule = { name, args -> campus.schedule(name, args) },
        grades = { error("not offered") },
        calendar = campus::calendar,
        rooms = { args -> rooms.answer(args).let { ScheduleAgentResult(it.text, it.widget) } },
        yellowPage = { query, category, limit -> yellowPageAgentQuery(yellowPage, query, category, limit) },
        faculty = { args -> FacultyAgentQuery.query(args) { query, limit -> faculty.searchAll(query, limit = limit) } },
        appGuide = { APP_GUIDE },
    )

    /** 这一端真给模型的十件（顺序与 `AgentToolCatalog` 里的一致：那是唯一一份顺序定义，这里只是筛子）。 */
    companion object {
        val NAMES: List<String> = listOf(
            "get_calendar",
            "get_schedule",
            "get_exam_schedule",
            "get_empty_rooms",
            "search_yellow_page",
            "preference",
            "find_faculty",
            "app_guide",
            "search_campus_guide",
            "calculate",
        )
    }
}
