package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.schedule.DepartmentOption
import com.xjtu.toolbox.schedule.SchoolCourse
import com.xjtu.toolbox.schedule.SchoolCourseQuery
import com.xjtu.toolbox.schedule.SchoolCourseResult
import com.xjtu.toolbox.schedule.SchoolCourseSource
import com.xjtu.toolbox.schedule.TermOption
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.isObject
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeDouble
import com.xjtu.toolbox.util.safeDoubleOrNull
import com.xjtu.toolbox.util.safeInt
import com.xjtu.toolbox.util.safeIntOrNull
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 全校课表的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:shared:data` 的 `SchoolCourseApi`）。 */
class CampusSchoolCourseApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : SchoolCourseSource {

    /** serve 的 `/api/jwxt/school-courses` 报的两个能力开关（拉到响应后才更新）。 */
    private var serveDepartmentFilter = false
    private var serveElectiveFilter = false

    /** 能不能按开课单位筛（见 [SchoolCourseSource.supportsDepartmentFilter]）。 */
    override val supportsDepartmentFilter: Boolean
        get() = serveDepartmentFilter && SERVE_HAS_FILTER_OPTIONS

    /** 能不能按是否公选课 / 公选类别筛（见 [SchoolCourseSource.supportsElectiveFilter]）。 */
    override val supportsElectiveFilter: Boolean
        get() = serveElectiveFilter && SERVE_HAS_FILTER_OPTIONS

    override suspend fun terms(): List<TermOption> {
        val data = getData("/api/jwxt/terms")
        return data.arr("terms").orEmpty().mapNotNull { element ->
            val term = element as? JsonObject ?: return@mapNotNull null
            val code = term["code"].safeString().trim()
            if (code.isEmpty()) return@mapNotNull null
            TermOption(code = code, name = term["name"].safeString().trim().ifBlank { termNameOf(code) })
        }
    }

    override suspend fun currentTerm(): String = getData("/api/jwxt/term")["term"].safeString()

    /** 接口不提供开课单位那张 id 表。 */
    override suspend fun departments(): List<DepartmentOption> = emptyList()

    override suspend fun query(query: SchoolCourseQuery, page: Int, pageSize: Int): SchoolCourseResult {
        val data = getData(
            "/api/jwxt/school-courses",
            "term" to query.termCode,
            "course" to query.courseName,
            "code" to query.courseCode,
            "teacher" to query.teacher,
            "campus" to query.campusCode,
            // 「上课班级」筛选
            "classGroup" to query.className,
            "weekday" to query.weekday.takeIf { it > 0 }?.toString().orEmpty(),
            "from" to query.startSection.takeIf { it > 0 }?.toString().orEmpty(),
            "to" to query.endSection.takeIf { it > 0 }?.toString().orEmpty(),
            "page" to page.coerceAtLeast(1).toString(),
            "size" to pageSize.coerceIn(1, 200).toString(),
        )
        serveDepartmentFilter = data["supportsDepartmentFilter"].safeBoolean()
        serveElectiveFilter = data["supportsElectiveFilter"].safeBoolean()
        val courses = data.arr("courses").orEmpty()
            .mapNotNull { if (it.isObject) it.jsonObject else null }
            .map { parseCourse(it) }
        return SchoolCourseResult(
            totalSize = data["total"].safeInt(),
            pageNumber = data["page"].safeInt().coerceAtLeast(1),
            pageSize = data["size"].safeInt().coerceAtLeast(1),
            courses = courses,
        )
    }

    /** `2025-2026-1` → `2025-2026学年 第一学期`；认不出就原样返回学期号。 */
    private fun termNameOf(code: String): String {
        val year = code.substringBeforeLast('-', missingDelimiterValue = "")
        val index = code.substringAfterLast('-', missingDelimiterValue = "").toIntOrNull()
        val cn = when (index) {
            1 -> NetworkStrings.current.schoolCourseTerm1
            2 -> NetworkStrings.current.schoolCourseTerm2
            3 -> NetworkStrings.current.schoolCourseTerm3
            4 -> NetworkStrings.current.schoolCourseTerm4
            else -> null
        }
        return if (year.isEmpty() || cn == null) code else NetworkStrings.current.schoolCourseTermLabel(year, cn)
    }

    private suspend fun getData(path: String, vararg query: Pair<String, String>): JsonObject =
        client.serveData(NetworkStrings.current.schoolCourseModuleName, baseUrl, path, query.toList())
    /** serve 的 `SchoolCourseDto`：`:data` 直连教务 97 列的全量投影。 */
    private fun parseCourse(item: JsonObject): SchoolCourse = SchoolCourse(
        courseCode = item["courseCode"].safeString().trim(),
        courseName = item["courseName"].safeString().trim(),
        sectionNumber = item["sectionNumber"].safeString().trim(),
        teacher = item["teacher"].safeString().trim(),
        department = item["department"].safeString().trim(),
        credit = item["credit"].safeDouble(),
        totalHours = item["totalHours"].safeDoubleOrNull(),
        lectureHours = item["lectureHours"].safeDoubleOrNull(),
        labHours = item["labHours"].safeDoubleOrNull(),
        practiceHours = item["practiceHours"].safeDoubleOrNull(),
        enrollCount = item["enrollCount"].safeIntOrNull(),
        capacity = item["capacity"].safeIntOrNull(),
        className = item["className"].safeString().trim(),
        scheduleLocation = item["scheduleLocation"].safeString().trim(),
        campus = item["campus"].safeString().trim(),
        isPublicElective = item["isPublicElective"].safeBoolean(),
        electiveCategory = item["electiveCategory"].safeString().trim(),
        weeklyHours = item["weeklyHours"].safeDoubleOrNull(),
        maleEnrollCount = item["maleEnrollCount"].safeIntOrNull(),
        femaleEnrollCount = item["femaleEnrollCount"].safeIntOrNull(),
        teachingClassId = item["teachingClassId"].safeString().trim(),
        termCode = item["termCode"].safeString().trim(),
    )

    private companion object {
        /** serve 契约里有没有那两张筛选项表（开课单位 / 公选类别）。 */
        const val SERVE_HAS_FILTER_OPTIONS = false
    }
}
