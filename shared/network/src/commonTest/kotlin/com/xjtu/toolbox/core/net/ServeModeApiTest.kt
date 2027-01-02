package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.emptyroom.RoomSource
import com.xjtu.toolbox.fitness.FitnessSource
import com.xjtu.toolbox.schedule.SchoolCourseQuery
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** 网页端取数的解析—— 契约 `docs/api-contract.md` 的客户端那一侧。 */
class ServeModeApiTest {

    /** 一个只按路径答夹具的 MockEngine（与既有测试同一套写法）。 */
    private fun engineFor(vararg bodies: Pair<String, String>): MockEngine {
        val byPath = bodies.toMap()
        return MockEngine { request ->
            val body = byPath.entries.firstOrNull { request.url.encodedPath.endsWith(it.key) }?.value
                ?: error("测试没有为 ${request.url.encodedPath} 准备响应")
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
            )
        }
    }

    /** 隐私红线的例外：`fitness/score` 是本人的数据，姓名/学号可投影。 */
    @Test
    fun serveFitnessScoreCarriesStudentNameAndNumber() = runTest {
        val body = """
            {"code":0,"data":{"studentNumber":"2253415556","studentName":"测试同学",
              "totalScore":"83.4","totalGrade":"良好","reportType":"正常","reportStatus":"已审核",
              "sex":"女","grade":"2025",
              "items":[{"name":"身高 / 体重","value":"165.0cm/52.0kg","grade":"正常","tone":"green"}]}}
        """.trimIndent()
        val source: FitnessSource =
            CampusFitnessApi(createToolboxClient(engine = engineFor("/api/fitness/score" to body)))
        val score = source.score("2026")
        assertEquals("测试同学", score.studentName)
        assertEquals("2253415556", score.studentNumber)
        assertEquals("良好", score.totalGrade)
        assertEquals("身高 / 体重", score.items.single().name)
    }

    /** serve 版 school-courses：人数/学时、`YPSJDD`（[SchoolCourse.scheduleLocation]）补齐。 */
    @Test
    fun serveSchoolCourseReadsNewFieldsAndSwitches() = runTest {
        val body = """
            {"code":0,"data":{"page":1,"size":20,"total":1,
              "supportsDepartmentFilter":true,"supportsElectiveFilter":true,
              "courses":[{"courseCode":"COMP1001","courseName":"程序设计","sectionNumber":"1",
                "teacher":"张三","department":"计算机学院","credit":3.0,
                "totalHours":32.0,"lectureHours":24.0,"labHours":8.0,
                "enrollCount":98,"capacity":100,
                "className":"计算机2301","scheduleLocation":"兴庆校区 主楼A-404 周一1-2节",
                "campus":"兴庆校区","isPublicElective":false,"electiveCategory":"",
                "teachingClassId":"jxb123","termCode":"2025-2026-1"}]}}
        """.trimIndent()
        val api = CampusSchoolCourseApi(
            createToolboxClient(engine = engineFor("/api/jwxt/school-courses" to body)),
        )
        val result = api.query(SchoolCourseQuery(termCode = "2025-2026-1"), 1, 20)
        val course = result.courses.single()
        assertEquals(1, result.totalSize)
        assertEquals(32.0, course.totalHours)          // 人数/学时补齐
        assertEquals(8.0, course.labHours)
        assertEquals(98, course.enrollCount)
        assertEquals(100, course.capacity)
        assertEquals("兴庆校区 主楼A-404 周一1-2节", course.scheduleLocation)  // YPSJDD
    }

    /** serve 版 emptyroom。 */
    @Test
    fun serveEmptyRoomReadsAvailableSourcesAndRooms() = runTest {
        val body = """
            {"code":0,"data":{"availableSources":[
                {"key":"live","name":"实时状态"},{"key":"cdn","name":"CDN 课表"},{"key":"direct","name":"直查教务"}],
              "source":"cdn","campus":"兴庆校区","buildings":["主楼A"],"date":"2026-10-08",
              "noData":false,"note":null,
              "rooms":[{"campus":"兴庆校区","building":"主楼A","room":"主楼A-102","seats":96,
                "status":[1,1,0,0,1,1,1,1,1,1,1]}]}}
        """.trimIndent()
        val api = CampusEmptyRoomApi(
            createToolboxClient(engine = engineFor("/api/emptyroom/cdn" to body)),
        )
        val rooms = api.rooms("兴庆校区", setOf("主楼A"), "2026-10-08", direct = false, force = false) { _, _ -> }
        assertEquals(listOf(RoomSource.LIVE, RoomSource.CDN, RoomSource.DIRECT), api.availableSources)
        assertEquals(listOf("主楼A-102"), rooms.map { it.name })
        assertEquals(96, rooms.single().size)
    }

    /** 校历一次给全部学期，事件照读。 */
    @Test
    fun serveCalendarIsOneShotFullList() = runTest {
        val body = """
            {"code":0,"data":{"terms":[{"id":"1","startDate":"2025-09-08","endDate":"2026-01-18",
              "termName":"2025-2026学年第一学期","yearName":"2025-2026","totalWeeks":20,"workDays":95,
              "events":[{"id":"国庆-2025-10-01","startDate":"2025-10-01","endDate":"2025-10-07",
                "name":"国庆节","remark":"按国家规定","days":7,"colorHex":"#196dd0"}]}]}}
        """.trimIndent()
        val api = CampusSchoolCalendarApi(
            createToolboxClient(engine = engineFor("/api/calendar/school" to body)),
        )
        val term = api.terms().single()
        assertEquals("2025-2026学年第一学期", term.termName)
        assertEquals(95, term.workDays)
        assertEquals("国庆节", term.events.single().name)
    }

    /** 学期起始端点 */
    @Test
    fun serveTermStart() = runTest {
        val termStartBody = """
            {"code":0,"data":{"term":"2026-2027-1","startDate":"2026-09-14","totalWeeks":18}}
        """.trimIndent()
        val api = CampusApi(
            createToolboxClient(
                engine = engineFor(
                    "/api/jwxt/term-start" to termStartBody,
                ),
            ),
        )

        val start = api.termStart()
        assertEquals("2026-2027-1", start.term)
        assertEquals("2026-09-14", start.startDate)
        assertEquals(18, start.totalWeeks)

        // 失败那一支：读 message（新契约里没有 msg/error），中文短句原样带上
        val failing = CampusApi(
            createToolboxClient(
                engine = engineFor(
                    "/api/jwxt/term-start" to
                        """{"code":401,"data":null,"message":"请先登录：POST /api/session/login"}""",
                ),
            ),
        )
        val e = assertFailsWith<IllegalStateException> { failing.termStart() }
        assertTrue(e.message?.contains("请先登录") == true, "实际：${e.message}")
    }
}
