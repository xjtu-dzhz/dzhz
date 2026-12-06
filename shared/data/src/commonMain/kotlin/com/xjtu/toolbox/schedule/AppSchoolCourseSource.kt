package com.xjtu.toolbox.schedule

import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.demo.DemoFlag
import com.xjtu.toolbox.demo.DummyStudent

/** :core 的 [SchoolCourseSource] 的实现 —— 包住 [SchoolCourseApi]。 */
class AppSchoolCourseSource(private val api: SchoolCourseApi) : SchoolCourseSource {

    constructor(site: SiteSession) : this(SchoolCourseApi(site))

    companion object {
        val demo: SchoolCourseSource = object : SchoolCourseSource {
            override suspend fun terms() = DummyStudent.terms
            override suspend fun currentTerm() = DummyStudent.TERM_CODE
            override suspend fun departments() = DummyStudent.departments
            override suspend fun query(query: SchoolCourseQuery, page: Int, pageSize: Int) =
                DummyStudent.schoolCourseResult(page, pageSize)
        }
    }

    override suspend fun terms(): List<TermOption> {
        // 演示模式（#843）：固定假学期
        if (DemoFlag.active) return demo.terms()
        return api.getTermList()
    }

    override suspend fun currentTerm(): String {
        if (DemoFlag.active) return demo.currentTerm()
        return api.getCurrentTerm()
    }

    override suspend fun departments(): List<DepartmentOption> {
        if (DemoFlag.active) return demo.departments()
        return api.getDepartments()
    }

    override suspend fun query(query: SchoolCourseQuery, page: Int, pageSize: Int): SchoolCourseResult {
        // 演示模式（#843）：任何筛选都回那一门假课
        if (DemoFlag.active) return demo.query(query, page, pageSize)
        return api.queryCourses(
            termCode = query.termCode,
            courseName = query.courseName.ifBlank { null },
            courseCode = query.courseCode.ifBlank { null },
            teacher = query.teacher.ifBlank { null },
            departmentCode = query.departmentCode.ifBlank { null },
            className = query.className.ifBlank { null },
            campusCode = query.campusCode.ifBlank { null },
            isPublicElective = query.isPublicElective,
            electiveCategoryCode = query.electiveCategoryCode.ifBlank { null },
            weekday = query.weekday.takeIf { it > 0 },
            startSection = query.startSection.takeIf { it > 0 },
            endSection = query.endSection.takeIf { it > 0 },
            pageSize = pageSize,
            pageNumber = page,
        )
    }
}
