package com.xjtu.toolbox.server

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 工具文案两端一致的钉子 */
class ServeAgentToolCopyDriftTest {

    /** 一对「`:app` 这么写 / serve 那么写」的行块（块内可以多行，逐行 trim 后比）。 */
    private class Seam(val app: List<String>, val serve: List<String>)

    private val copied = listOf(
        "currentPeriodIndex",
        "ensureSite",
        "ensureSiteKey",
        "normalizeCampus",
        "liveRoomsReply",
        "loginHint",
        "getCurrentTime",
        "cachedTermCode",
        "cachedStartDate",
        "getSchoolCalendar",
        "ensureScheduleLoaded",
        "getSchedule",
        "scheduleChangeNote",
        "getExamSchedule",
        "getEmptyRooms",
        "parseToolDate",
        "searchYellowPage",
        "findFaculty",
    )

    /** 允许的全部差异（小岱工具层下沉到 `:data` 后：那边走宿主接口 `env`，serve 自己持有会话与缓存）。 */
    private val seams = listOf(
        // 1. 会话那一格：data 从宿主拿 `SessionManager`，serve 的会话在内核里
        Seam(
            listOf("env.sessionManager?.ensureSite(type, silent = !allowInteractiveLogin, userInitiated = allowInteractiveLogin)"),
            listOf("session.sessionManager.ensureSite(type, silent = true)"),
        ),
        Seam(
            listOf("env.sessionManager?.ensureSite(siteKey, silent = !allowInteractiveLogin, userInitiated = allowInteractiveLogin)"),
            listOf("session.sessionManager.ensureSite(siteKey, silent = true)"),
        ),
        Seam(
            listOf("dataCache, JwxtScheduleApi(site), env.sessionManager, term,"),
            listOf("dataCache, JwxtScheduleApi(site), session.sessionManager, term,"),
        ),
        // 2. 自建日程那一格：data 走宿主给的 `CustomCourseStore`，serve 直接持有同一份
        Seam(
            listOf(
                "env.customCourses",
                ".getByTerm(demo?.login?.accountId ?: com.xjtu.toolbox.account.AccountContext.activeAccountId.orEmpty(), termCode)",
            ),
            listOf(
                "customCourses.getByTerm(com.xjtu.toolbox.account.AccountContext.activeAccountId ?: \"\", termCode)",
            ),
        ),
        // 3. 空教室那一格：data 从宿主拿缓存，serve 不持有；「数据源」偏好只有 App 那一屏有
        Seam(
            listOf("return liveRoomsReply(LiveRoomApi(site, env.emptyRoomStore).fetchCampus(campus), campus, building)"),
            listOf("return liveRoomsReply(LiveRoomApi(site, null).fetchCampus(campus), campus, building)"),
        ),
        Seam(
            listOf("val api = EmptyRoomApi(env.emptyRoomStore)"),
            listOf("val api = EmptyRoomApi(null)"),
        ),
        Seam(
            listOf(
                "val sourcePref = com.xjtu.toolbox.platform.keyValueStore(if (demo != null) \"empty_room_demo\" else \"empty_room\")",
                ".getString(\"empty_room_source\")",
            ),
            listOf(
                "// serve 没有 App 那一屏的数据源偏好（`empty_room` prefs 在 :app）⇒ 一律走默认那一档",
                "val sourcePref: String? = null",
            ),
        ),
        Seam(
            listOf("EmptyRoomDirectQuery(directClient, env.emptyRoomStore)"),
            listOf("EmptyRoomDirectQuery(directClient, null)"),
        ),
        // 4. 校历那一格：data 自己 new，serve 收一格注入
        Seam(
            listOf("val terms = (demo?.schoolCalendar ?: com.xjtu.toolbox.calendar.SchoolCalendarApi()).terms()"),
            listOf("val terms = calendar.terms()"),
        ),
        // 5. 黄页那一格：data 从宿主拿，serve 收注入的那一份
        Seam(
            listOf("val data = env.yellowPage().getData()"),
            listOf("val data = yellowPage.getData()"),
        ),
        // 6. 系统日历那一格：只有手机端读得到，serve 没有
        Seam(
            listOf("val calendarNote = systemCalendarNote(targetDate, 1, termCode, startDate)"),
            emptyList(),
        ),
        Seam(
            listOf("(holiday?.let { \"｜法定假日 \$it\" } ?: \"\") + calendarNote.ifNotEmpty { \"\\n\$it\" }"),
            listOf("(holiday?.let { \"｜法定假日 \$it\" } ?: \"\")"),
        ),
        Seam(listOf("append(calendarNote)"), emptyList()),
        Seam(
            listOf(
                "val calendarNote = systemCalendarNote(monday, 7, termCode, startDate)",
                "if (weekCourses.isEmpty()) return \"第\${weekNum}周没有课。\" + calendarNote.ifNotEmpty { \"\\n\$it\" }",
            ),
            listOf("if (weekCourses.isEmpty()) return \"第\${weekNum}周没有课。\""),
        ),
        // 7. 演示账号那一格：演示宿主只接在 data 这份，serve 的演示对话直接用它
        Seam(
            listOf(
                "val maxWeek = demo?.schoolCalendar?.currentTerm?.totalWeeks ?: 25",
                "if (w in 1..maxWeek) \"第\${w}周（起始 \$startStr，开学至今 \$daysSince 天）\" else null",
            ),
            listOf(
                "if (w in 1..25) \"第\${w}周（起始 \$startStr，开学至今 \$daysSince 天）\" else null",
            ),
        ),
        Seam(
            listOf(
                "if (demo != null) {",
                "terms[com.xjtu.toolbox.calendar.defaultTermIndex(terms, today)]",
                "} else {",
                "terms.firstOrNull { today in it.startDate..it.endDate }",
                "?: terms.lastOrNull { it.startDate <= today }",
                "?: terms.last()",
                "}",
            ),
            listOf(
                "terms.firstOrNull { today in it.startDate..it.endDate }",
                "?: terms.lastOrNull { it.startDate <= today }",
                "?: terms.last()",
            ),
        ),
        Seam(
            listOf(
                "if (demo != null) {",
                "val source = checkNotNull(demo.session.source)",
                "if (term == null || term !in source.termList()) return ToolReply.notFound(\"term\", term.orEmpty())",
                "ScheduleCache.writeRawCourses(dataCache, term, source.schedule(term).courses)",
                "ScheduleCache.writeStartDate(dataCache, term, source.termStartDate(term), source.termWeeksOf(term) ?: 0)",
                "return null",
                "}",
            ),
            emptyList(),
        ),
        Seam(
            listOf(
                "val cachedCourses = ScheduleCache.readCourses(dataCache, termCode, rememberCourseNames = demo == null)",
            ),
            listOf(
                "val cachedCourses = ScheduleCache.readCourses(dataCache, termCode)",
            ),
        ),
        Seam(
            listOf(
                "val changeNote = if (demo == null) scheduleChangeNote(termCode, courses) else null",
            ),
            listOf(
                "val changeNote = scheduleChangeNote(termCode, courses)",
            ),
        ),
        Seam(
            listOf(
                "val holidays = runCatching {",
                "if (demo != null) demo.holidays.peekCached(dataCache)",
                "else com.xjtu.toolbox.schedule.HolidayApi.getHolidayDates(dataCache)",
                "}",
            ),
            listOf(
                "val holidays = runCatching { com.xjtu.toolbox.schedule.HolidayApi.getHolidayDates(dataCache) }",
            ),
        ),
        Seam(
            listOf(
                "return try {",
                "val source = demo?.session?.source ?: JwxtScheduleApi(",
                "ensureSite(LoginType.JWXT) ?: return loginHint(LoginType.JWXT),",
                ")",
                "val exams = source.examSchedule()",
            ),
            listOf(
                "val site = ensureSite(LoginType.JWXT)",
                "?: return loginHint(LoginType.JWXT)",
                "return try {",
                "val exams = JwxtScheduleApi(site).examSchedule()",
            ),
        ),
        Seam(
            listOf(
                "val site = if (demo == null) ensureSiteKey(com.xjtu.toolbox.auth.JsSession.SITE_KEY) else null",
                "if (demo != null || site != null) {",
                "val live = runCatching {",
                "demo?.let { liveRoomsReply(it.emptyRooms.liveSnapshot(targetCampus, false), targetCampus, building) }",
                "?: if (site != null) liveRoomsReply(site, targetCampus, building) else null",
                "}",
            ),
            listOf(
                "val site = ensureSiteKey(com.xjtu.toolbox.auth.JsSession.SITE_KEY)",
                "if (site != null) {",
                "val live = runCatching { liveRoomsReply(site, targetCampus, building) }",
            ),
        ),
        Seam(
            listOf(
                "demo?.let {",
                "com.xjtu.toolbox.emptyroom.RoomTimetable(",
                "it.emptyRooms.rooms(targetCampus, targetBuildings.toSet(), dateStr, false, false) { _, _ -> }, false,",
                ")",
                "} ?: com.xjtu.toolbox.emptyroom.queryRoomTimetable(",
            ),
            listOf(
                "com.xjtu.toolbox.emptyroom.queryRoomTimetable(",
            ),
        ),
    )

    /** 两个文件里同名函数的函数体逐行比 —— 差异只允许是 [seams]。 */
    @Test
    fun `逐字搬的那几段与 app 那份逐行同源，差异只有清单里声明过的那几处`() {
        val app = functionBodies(appSource(), copied)
        val serve = functionBodies(serveSource(), copied)
        assertEquals(copied.toSet(), app.keys, ":app 那边这几段没全找到（源文件路径或函数名漂了）")
        assertEquals(copied.toSet(), serve.keys, "serve 那边这几段没全找到（函数被改名/删掉了？）")

        val used = mutableSetOf<Int>()
        var compared = 0
        for (name in copied) {
            compared += assertSameExceptSeams(name, app.getValue(name), serve.getValue(name), used)
        }
        assertTrue(compared > 300, "只比了 $compared 行 —— 提取器出了毛病（这条测试要真的比到那 18 段）")

        assertEquals(
            seams.indices.toSet(),
            used,
            "差异清单里有没被用到的条目（说明那处差异已经不需要了，删掉它）",
        )
    }

    /** 逐行比一段，返回比过的行数。 */
    private fun assertSameExceptSeams(
        name: String,
        app: List<String>,
        serve: List<String>,
        used: MutableSet<Int>,
    ): Int {
        var i = 0
        var j = 0
        var compared = 0
        while (i < app.size && j < serve.size) {
            val hit = seams.indexOfFirst { seam ->
                app.subList(i, minOf(i + seam.app.size, app.size)) == seam.app &&
                    serve.subList(j, minOf(j + seam.serve.size, serve.size)) == seam.serve
            }
            if (hit >= 0) {
                used += hit
                i += seams[hit].app.size
                j += seams[hit].serve.size
                continue
            }
            assertEquals(
                app[i],
                serve[j],
                "$name：函数体第 ${i + 1} / ${j + 1} 行两边不一样 —— " +
                    "要么把两边改回一致，要么把它作为一处端上缝登记进 $seams 上面那张清单",
            )
            compared++
            i++
            j++
        }
        assertEquals(app.size - i, serve.size - j, "$name：函数体长度对不上（差在末几行）")
        assertEquals(0, app.size - i, "$name：函数体没比到底（剩下 ${app.size - i} 行）")
        return compared
    }

    // ── 源文件与提取器 ────────────────────────────────────────────────────

    private fun appSource(): String =
        // 小岱工具层已下沉到 :data（桌面与 serve 共用），不再是 :app 的那份
        File(repoRoot(), "data/src/commonMain/kotlin/com/xjtu/toolbox/agent/AgentTool.kt").readText()

    private fun serveSource(): String =
        File(repoRoot(), "server/src/main/kotlin/com/xjtu/toolbox/server/ServeAgentTools.kt").readText()

    /** 仓库根目录：从工作目录往上找 `settings.gradle.kts`（Gradle 的测试工作目录按模块而变，写死相对路径在别的跑法下会红）。 */
    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("找不到仓库根目录（settings.gradle.kts）：工作目录是 ${File(".").absolutePath}")
    }

    /** 从一份 Kotlin 源码里取出这些函数的函数体（从 `fun` 那一行到收尾大括号），逐行 trim。 */
    private fun functionBodies(source: String, names: List<String>): Map<String, List<String>> {
        val lines = source.lines()
        return names.associateWith { name ->
            val start = lines.indexOfFirst { line ->
                Regex("""^\s*(private\s+)?(suspend\s+)?fun $name\b""").containsMatchIn(line)
            }
            assertTrue(start >= 0, "源文件里找不到 fun $name")
            if (!lines[start].contains('{')) {
                return@associateWith listOf(lines[start].trim())
            }
            var depth = 0
            var end = -1
            for (j in start until lines.size) {
                depth += lines[j].count { it == '{' } - lines[j].count { it == '}' }
                if (depth == 0) {
                    end = j
                    break
                }
            }
            assertTrue(end > start, "fun $name 的大括号没配平（第 ${start + 1} 行起）")
            lines.subList(start, end + 1).map { it.trim() }
        }
    }
}
