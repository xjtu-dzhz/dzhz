package com.xjtu.toolbox.demo

import com.xjtu.toolbox.attendance.*
import com.xjtu.toolbox.card.*
import com.xjtu.toolbox.jwapp.*
import com.xjtu.toolbox.schedule.*
import com.xjtu.toolbox.score.ReportedGrade
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObject
import kotlin.time.Clock

/** One offline dataset, shared by every consumer of a demo session. */
class DemoStudent(private val schedule: JwxtScheduleSource, private val clock: Clock) {
    private val today = todayOnCampus(clock)
    val name = DemoScheduleSource.NAME
    val studentId = DemoScheduleSource.STUDENT_ID
    val department = "计算机学院"
    val cardInfo = CardInfo(account = studentId, name = name, studentNo = studentId,
        balance = 128.56, pendingAmount = 0.0, lostFlag = false, frozenFlag = false,
        expireDate = "${today.year + 3}-07-15", cardType = "校园卡", department = department)
    val transactions = listOf(
        Transaction("$today 07:52:10", "示例食堂", -5.0, 128.56, "消费", "早餐"),
        Transaction("${today.minus(1, DateTimeUnit.DAY)} 12:05:31", "示例食堂", -10.5, 133.56, "消费", "午餐"),
        Transaction("${today.minus(2, DateTimeUnit.DAY)} 17:41:22", "示例超市", -12.8, 144.06, "消费", "购物"),
        Transaction("${today.minus(3, DateTimeUnit.DAY)} 08:00:00", "示例充值", 100.0, 156.86, "充值", "历史充值"),
    )
    val campusCard: CampusCardSource = object : CampusCardSource {
        override suspend fun card() = cardInfo
        override suspend fun transactions(from: LocalDate, to: LocalDate, page: Int, pageSize: Int): Pair<Int, List<Transaction>> {
            val rows = this@DemoStudent.transactions.filter { it.time.take(10) in from.toString()..to.toString() }
            return rows.size to demoPage(rows, page, pageSize)
        }
        override suspend fun snapshot(from: LocalDate, to: LocalDate, accountId: String?) = null
        override suspend fun persistCard(card: CardInfo, accountId: String?) = Unit
        override suspend fun persist(card: CardInfo, transactions: List<Transaction>, from: LocalDate, to: LocalDate, accountId: String?) = Unit
    }

    val scores: JwappScoreSource = object : JwappScoreSource {
        override suspend fun getGrade(termCode: String?): List<TermScore> = schedule.termList()
            .filter { termCode == null || it == termCode }.map { term ->
                val courses = schedule.schedule(term).courses
                TermScore(term, schedule.termNames()[term].orEmpty(), courses.mapIndexed { index, course ->
                    val grade = 86 + index * 2
                    ScoreItem(id = "$term/${course.courseCode}", termCode = term, courseName = course.courseName,
                        courseCode = course.courseCode, score = grade.toString(), scoreValue = grade.toDouble(),
                        passFlag = true, coursePoint = 3.0, examType = "正常考试", examProp = "normal")
                })
            }

        override suspend fun getScoreDetail(courseId: String): ScoreDetail {
            val item = getGrade().flatMap { it.scoreList }.firstOrNull { it.id == courseId } ?: throw NoScoreDetailException()
            if (item.courseCode != "DEMO-CS2") throw NoScoreDetailException()
            return item.asEmptyDetail().copy(itemList = listOf(
                ScoreDetailItem("平时成绩", 25.0, "96", 96.0),
                ScoreDetailItem("期末考试", 75.0, "88", 88.0),
            ))
        }
    }
    suspend fun gradeReport(): List<ReportedGrade> = scores.getGrade().flatMap { term ->
        term.scoreList.map { ReportedGrade(it.courseName, it.coursePoint, it.score, it.gpa, term.termCode) }
    }

    val schoolCourses: SchoolCourseSource = object : SchoolCourseSource {
        override val supportsElectiveFilter = false
        override suspend fun terms() = schedule.termNames().map { TermOption(it.key, it.value) }
        override suspend fun currentTerm() = schedule.currentTerm()
        override suspend fun departments() = listOf(DepartmentOption("demo-cs", this@DemoStudent.department))
        override suspend fun query(query: SchoolCourseQuery, page: Int, pageSize: Int): SchoolCourseResult {
            val rows = schedule.schedule(query.termCode).courses.filter { course ->
                course.courseName.contains(query.courseName, ignoreCase = true) &&
                    course.courseCode.contains(query.courseCode, ignoreCase = true) &&
                    course.teacher.contains(query.teacher, ignoreCase = true) &&
                    "计算机示例班".contains(query.className, ignoreCase = true) &&
                    query.departmentCode in listOf("", "demo-cs") && query.campusCode in listOf("", "1") &&
                    query.isPublicElective != true && query.electiveCategoryCode.isEmpty() &&
                    (query.weekday == 0 || course.dayOfWeek == query.weekday) &&
                    (query.startSection == 0 || course.endSection >= query.startSection) &&
                    (query.endSection == 0 || course.startSection <= query.endSection)
            }.map { course ->
                SchoolCourse(course.courseCode, course.courseName, "01", course.teacher, department, 3.0,
                    className = "计算机示例班", scheduleLocation = "周${course.dayOfWeek} 第${course.startSection}–${course.endSection}节 ${course.location}",
                    campus = "兴庆校区", teachingClassId = "${query.termCode}/${course.courseCode}", termCode = query.termCode)
            }
            return SchoolCourseResult(rows.size, page, pageSize, demoPage(rows, page, pageSize))
        }
    }

    val attendance: AttendanceSource = object : AttendanceSource {
        override val capabilities = AttendanceCapabilities(leave = false)
        override suspend fun getStudentInfo(): Map<String, Any> = mapOf("name" to name)
        override suspend fun getTermList() = schedule.termList().map { term ->
            val start = schedule.termStartDate(term)
            TermInfo(term, schedule.termNames()[term].orEmpty(), start.toString(),
                start.plus((schedule.termWeeksOf(term) ?: 20) * 7 - 1, DateTimeUnit.DAY).toString(), term)
        }
        override suspend fun getTermBh() = schedule.currentTerm()
        override suspend fun getWaterRecords(termBh: String?, startDate: String, endDate: String): List<AttendanceWaterRecord> {
            val term = termBh ?: schedule.currentTerm()
            val courses = schedule.schedule(term).courses
            if (courses.isEmpty()) return emptyList()
            val start = schedule.termStartDate(term)
            return (1..3).flatMap { week ->
                courses.mapIndexedNotNull { index, course ->
                    val date = TermWeeks.dateOf(start, week, course.dayOfWeek)
                    if (date >= today || (startDate.isNotBlank() && date.toString() < startDate.take(10)) ||
                        (endDate.isNotBlank() && date.toString() > endDate.take(10))) return@mapIndexedNotNull null
                    AttendanceWaterRecord(sbh = "$term/$week/$index", termString = term,
                        startTime = course.startSection, endTime = course.endSection, week = week,
                        location = course.location, courseName = course.courseName, courseCode = course.courseCode,
                        teacher = course.teacher, date = date.toString(),
                        status = if (week == 2 && index == 1) WaterType.LATE else WaterType.NORMAL)
                }
            }.sortedByDescending { it.date }
        }
        override suspend fun getKqtjCurrentWeek() = computeCourseStatsFromRecords(getWaterRecords().filter { it.week == 3 })
        override suspend fun getKqtjByTime(startDate: String, endDate: String) =
            computeCourseStatsFromRecords(getWaterRecords(startDate = startDate, endDate = endDate))
        override suspend fun getStreams(startDate: String, endDate: String) =
            getWaterRecords(startDate = startDate, endDate = endDate).map {
                AttendanceStream(it.sbh, it.location, "${it.date} 07:55:00", effective = true)
            }
        override suspend fun computeCourseStatsFromRecords(records: List<AttendanceWaterRecord>) =
            records.groupBy { it.courseCode }.map { (code, rows) ->
                CourseAttendanceStat(rows.first().courseName, code, rows.count { it.status == WaterType.NORMAL },
                    rows.count { it.status == WaterType.LATE }, 0, 0, 0, rows.size)
            }
        override suspend fun getSemesterWindow(): LeaveSemesterWindow = unavailable()
        override suspend fun getFlowPreview(type: LeaveType): LeaveFlowPreview = unavailable()
        override suspend fun getLeavePage(pageNum: Int, pageSize: Int, status: String, leaveType: String): LeavePage = unavailable()
        override suspend fun uploadEvidence(fileName: String, contentType: String, bytes: ByteArray): JsonObject = unavailable()
        override suspend fun createLeave(type: LeaveType, startTime: String, endTime: String, reason: String,
            nextApproverUserId: String, evidenceFiles: List<JsonObject>, requestId: String): String = unavailable()
        override suspend fun withdrawLeave(leaveId: String, reason: String, requestId: String): Unit = unavailable()
        override suspend fun cancelLeave(leaveId: String, requestId: String): Unit = unavailable()
    }
}

private fun unavailable(): Nothing = error("演示模式不可用")

private fun <T> demoPage(rows: List<T>, page: Int, size: Int): List<T> {
    if (page < 1 || size < 1) return emptyList()
    val start = ((page - 1L) * size).coerceAtMost(rows.size.toLong()).toInt()
    return rows.drop(start).take(size)
}
