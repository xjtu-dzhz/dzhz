package com.xjtu.toolbox.demo

import com.xjtu.toolbox.card.CardInfo
import com.xjtu.toolbox.card.Transaction
import com.xjtu.toolbox.jwapp.CjcxScore
import com.xjtu.toolbox.jwapp.ScoreDetail
import com.xjtu.toolbox.jwapp.ScoreDetailItem
import com.xjtu.toolbox.jwapp.ScoreItem
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.schedule.CourseItem
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.schedule.SchoolCourse
import com.xjtu.toolbox.schedule.SchoolCourseResult
import com.xjtu.toolbox.schedule.SourceSchedule
import com.xjtu.toolbox.schedule.TermOption
import com.xjtu.toolbox.score.ReportedGrade
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/**
 * 演示账号「小岱」的一整套假数据（#843）。
 *
 * 全部写死：姓名、学号是 issue 指定的，其余自洽编造——每次演示完全一致，
 * 便于复现、截图对稿和测试断言。只做展示层替换：不写缓存、不发网络请求。
 *
 * 口径：本科生，兴庆校区，计算机学院，2026 级；学期号固定 `2025-2026-2`，
 * 学期起点动态取「两周前的周一」——课表永远显示第 3 周，不随演示日期漂移出合理范围。
 */
object DummyStudent {

    const val NAME = "小岱"
    const val STUDENT_NO = "8073686573"
    const val TERM_CODE = "2025-2026-2"
    const val TERM_NAME = "2025-2026学年 第二学期"
    private const val TOTAL_WEEKS = 20

    /** 全部课表行的学期位图：1–16 周有课。 */
    private val WEEKS_1_16 = buildString(16) { repeat(16) { append(if (it < 16) '1' else '0') } }

    // ── 课表（个人教务课表） ─────────────────────────────────────────

    val schedule: SourceSchedule = SourceSchedule(
        courses = listOf(
            CourseItem(
                courseName = "高等数学Ⅱ", teacher = "王立", location = "兴庆校区 主楼 A305",
                weekBits = WEEKS_1_16, dayOfWeek = 1, startSection = 1, endSection = 2,
                courseCode = "MATH1002X", courseType = "必修",
            ),
            CourseItem(
                courseName = "大学英语Ⅲ", teacher = "刘畅", location = "兴庆校区 外文楼 B204",
                weekBits = WEEKS_1_16, dayOfWeek = 1, startSection = 3, endSection = 4,
                courseCode = "ENGL1003X", courseType = "必修",
            ),
            CourseItem(
                courseName = "数据结构", teacher = "陈舟", location = "兴庆校区 软件学院 演播室",
                weekBits = WEEKS_1_16, dayOfWeek = 2, startSection = 3, endSection = 4,
                courseCode = "CS2001X", courseType = "必修",
            ),
            CourseItem(
                courseName = "大学物理Ⅱ", teacher = "赵青山", location = "兴庆校区 主楼 C402",
                weekBits = WEEKS_1_16, dayOfWeek = 3, startSection = 1, endSection = 2,
                courseCode = "PHYS1002X", courseType = "必修",
            ),
            CourseItem(
                courseName = "线性代数", teacher = "孙云", location = "兴庆校区 主楼 A201",
                weekBits = WEEKS_1_16, dayOfWeek = 4, startSection = 1, endSection = 2,
                courseCode = "MATH1004X", courseType = "必修",
            ),
            CourseItem(
                courseName = "数据结构实验", teacher = "陈舟", location = "兴庆校区 软件学院 机房 3",
                weekBits = WEEKS_1_16, dayOfWeek = 5, startSection = 6, endSection = 7,
                courseCode = "CS2001P", courseType = "实验",
            ),
            CourseItem(
                courseName = "形势与政策", teacher = "李文", location = "兴庆校区 主楼 A102",
                weekBits = WEEKS_1_16, dayOfWeek = 5, startSection = 8, endSection = 8,
                courseCode = "MARX1010X", courseType = "必修",
            ),
        ),
    )

    val exams: List<ExamItem> get() = examsOn(com.xjtu.toolbox.util.todayOnCampus())

    fun examsOn(today: LocalDate): List<ExamItem> = listOf(
        ExamItem("线性代数", "MATH1004X", today.plus(2, DateTimeUnit.DAY).toString(), "08:30-10:30", "兴庆校区 主楼 A201", "07"),
        ExamItem("大学物理Ⅱ", "PHYS1002X", today.plus(4, DateTimeUnit.DAY).toString(), "14:00-16:00", "兴庆校区 主楼 C402", "12"),
        ExamItem("数据结构", "CS2001X", today.plus(6, DateTimeUnit.DAY).toString(), "08:30-10:30", "兴庆校区 软件学院 演播室", "03"),
    )

    /** 第 1 周周一 = 两周前的周一（kotlinx 的 DayOfWeek 是零基序号，MONDAY.ordinal == 0）。 */
    fun termStartDate(today: LocalDate): LocalDate =
        today.minus(today.dayOfWeek.ordinal, DateTimeUnit.DAY).minus(14, DateTimeUnit.DAY)

    // ── 成绩（jwapp 粗分 + 教务精确分 + 成绩报表） ───────────────────

    private fun score(
        name: String, code: String, scoreValue: Double, credit: Double, gpa: Double?,
        term: String = TERM_CODE,
    ) = ScoreItem(
        id = code, termCode = term, courseName = name, score = "${scoreValue.toInt()}",
        scoreValue = scoreValue, passFlag = true, coursePoint = credit, examType = "正常考试",
        examProp = "normal", gpa = gpa, source = com.xjtu.toolbox.jwapp.ScoreSource.JWAPP,
        courseCode = code,
    )

    const val SCORE_DETAIL_COURSE_ID = "CS2001X"

    val termScores: List<TermScore> = listOf(
        TermScore(
            termCode = TERM_CODE, termName = TERM_NAME,
            scoreList = listOf(
                score("高等数学Ⅱ", "MATH1002X", 91.0, credit = 5.0, gpa = 4.6),
                score("大学英语Ⅲ", "ENGL1003X", 86.0, credit = 3.0, gpa = 3.7),
                score("数据结构", SCORE_DETAIL_COURSE_ID, 94.0, credit = 4.0, gpa = 4.9),
                score("大学物理Ⅱ", "PHYS1002X", 88.0, credit = 4.0, gpa = 4.0),
                score("线性代数", "MATH1004X", 90.0, credit = 3.0, gpa = 4.5),
                score("形势与政策", "MARX1010X", 92.0, credit = 1.0, gpa = null),
            ),
        ),
        TermScore(
            termCode = "2025-2026-1", termName = "2025-2026学年 第一学期",
            scoreList = listOf(
                score("高等数学Ⅰ", "MATH1001X", 89.0, credit = 5.0, gpa = 4.3, term = "2025-2026-1"),
                score("程序设计基础", "CS1001X", 95.0, credit = 4.0, gpa = 5.0, term = "2025-2026-1"),
                score("大学英语Ⅱ", "ENGL1002X", 84.0, credit = 3.0, gpa = 3.5, term = "2025-2026-1"),
                score("思想道德与法治", "MARX1001X", 90.0, credit = 3.0, gpa = 4.0, term = "2025-2026-1"),
                score("军事理论", "MIL1001X", 88.0, credit = 2.0, gpa = null, term = "2025-2026-1"),
            ),
        ),
    )

    val scoreDetail = ScoreDetail(
        courseName = "数据结构", coursePoint = 4.0, examType = "正常考试", majorFlag = "1",
        examProp = "normal", replaceFlag = false, score = "94", scoreValue = 94.0, gpa = 4.9,
        passFlag = true, specificReason = null,
        itemList = listOf(
            ScoreDetailItem("平时成绩", 20.0, "95", 95.0),
            ScoreDetailItem("实验成绩", 20.0, "96", 96.0),
            ScoreDetailItem("期末考试", 60.0, "93", 93.0),
        ),
    )

    /** 教务精确分：学分（xf）与绩点（xfjd）取自 termScores 里同名课程，保持口径一致。 */
    val preciseScores: List<CjcxScore> = termScores.first().scoreList.filter { it.gpa != null }.map { s ->
        CjcxScore(
            courseName = s.courseName, termCode = s.termCode, zcj = s.scoreValue ?: 0.0,
            xfjd = s.gpa ?: 0.0, xf = s.coursePoint,
            djcjlxdm = "01", djcjmc = "优秀", pscj = s.scoreValue, pscjxs = null,
            qmcj = s.scoreValue, qmcjxs = null,
            kch = s.courseCode.orEmpty(), jxbid = "2025${s.courseCode}01",
            passFlag = true, examProp = s.examType, kclbdm = "",
        )
    }

    val reportedGrades: List<ReportedGrade> = termScores.flatMap { term ->
        term.scoreList.map { s ->
            ReportedGrade(courseName = s.courseName, coursePoint = s.coursePoint, score = s.score, gpa = s.gpa, term = s.termCode)
        }
    }
    // ── 校园卡 ──────────────────────────────────────────────────────

    val cardInfo = CardInfo(
        account = STUDENT_NO, name = NAME, studentNo = STUDENT_NO,
        balance = 128.56, pendingAmount = 0.0, lostFlag = false, frozenFlag = false,
        expireDate = "2029-07-15", cardType = "校园卡", department = "计算机学院",
    )

    /** 卡流水：按时间倒序（最新在前）。 */
    private val transactionFixtures: List<Transaction> = listOf(
        Transaction("2026-01-08 12:03:45", "康桥苑一楼", -9.50, 128.56, "消费", "康桥苑一楼-消费"),
        Transaction("2026-01-08 07:52:10", "康桥苑二楼", -5.00, 138.06, "消费", "康桥苑二楼-消费"),
        Transaction("2026-01-07 17:41:22", "中兴小超市", -12.80, 143.06, "消费", "中兴小超市-消费"),
        Transaction("2026-01-07 12:05:31", "康桥苑一楼", -10.50, 155.86, "消费", "康桥苑一楼-消费"),
        Transaction("2026-01-06 21:18:05", "洗澡费", -2.00, 166.36, "消费", "洗浴中心-消费"),
        Transaction("2026-01-06 12:01:19", "康桥苑三楼", -11.00, 168.36, "消费", "康桥苑三楼-消费"),
        Transaction("2026-01-05 08:56:44", "网费充值", -20.00, 179.36, "充值", "网络中心-网费充值"),
        Transaction("2026-01-01 09:00:00", "充值", 200.00, 199.36, "充值", "圈存充值"),
    )

    fun transactionsOn(today: LocalDate): List<Transaction> = transactionFixtures.map { tx ->
        val fixtureDate = LocalDate.parse(tx.time.substringBefore(' '))
        val daysAgo = fixtureDate.daysUntil(LocalDate(2026, 1, 8))
        tx.copy(time = "${today.minus(daysAgo, DateTimeUnit.DAY)} ${tx.time.substringAfter(' ')}")
    }

    // ── 全校课表（SchoolCourseSource） ───────────────────────────────

    val terms: List<TermOption> = listOf(
        TermOption(TERM_CODE, TERM_NAME),
        TermOption("2025-2026-1", "2025-2026学年 第一学期"),
    )

    val departments: List<com.xjtu.toolbox.schedule.DepartmentOption> = listOf(
        com.xjtu.toolbox.schedule.DepartmentOption("13028000", "计算机学院"),
        com.xjtu.toolbox.schedule.DepartmentOption("13027000", "软件学院"),
        com.xjtu.toolbox.schedule.DepartmentOption("13011000", "数学学院"),
        com.xjtu.toolbox.schedule.DepartmentOption("13014000", "物理学院"),
        com.xjtu.toolbox.schedule.DepartmentOption("13021000", "外国语学院"),
    )

    /** 全校课表查询：任何筛选都返回那门「数据结构」。 */
    fun schoolCourseResult(page: Int, pageSize: Int): SchoolCourseResult {
        val course = SchoolCourse(
            courseCode = "CS2001X", courseName = "数据结构", sectionNumber = "01",
            teacher = "陈舟", department = "计算机学院", credit = 4.0, totalHours = 64.0,
            lectureHours = 48.0, labHours = 16.0, className = "计算机2601",
            scheduleLocation = "兴庆校区 软件学院 演播室", campus = "兴庆校区",
            isPublicElective = false, teachingClassId = "2025CS2001X01", termCode = TERM_CODE,
        )
        return SchoolCourseResult(totalSize = 1, pageNumber = page, pageSize = pageSize, courses = listOf(course))
    }

    /** 距假学期第 1 周周一过了几天（调试 / 展示用）。 */
    fun weekOf(today: LocalDate): Int = termStartDate(today).daysUntil(today) / 7 + 1
}
