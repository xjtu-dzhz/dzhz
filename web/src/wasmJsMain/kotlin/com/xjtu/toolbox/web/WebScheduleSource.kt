package com.xjtu.toolbox.web

import com.xjtu.toolbox.core.net.CampusApi
import com.xjtu.toolbox.core.net.CampusJwxtScheduleApi
import com.xjtu.toolbox.core.net.CampusSchoolCourseApi
import com.xjtu.toolbox.core.net.TermStartData
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleChangeEvent
import com.xjtu.toolbox.schedule.SourceSchedule
import com.xjtu.toolbox.schedule.TextbookItem
import io.ktor.client.HttpClient

/** Web 这一端的教务取数口。 */
internal class WebScheduleSource(
    private val client: HttpClient,
    private val access: WebScheduleAccess? = null,
) : JwxtScheduleSource {

    private val api = CampusApi(client, API_BASE)

    /** 调停补课 / 考试 / 教材三条只读端点 + `schedule?merged=1`。 */
    private val jwxt = CampusJwxtScheduleApi(client, API_BASE)

    /** 学期号 → 可读名（`/api/jwxt/terms`）。 */
    private var names: Map<String, String> = emptyMap()

    /** 学期号 → 总周数（`term-start` 的 `totalWeeks`，问到过才记）。 */
    private val weeks = mutableMapOf<String, Int>()

    private var current: String? = null

    override fun termNames(): Map<String, String> = names

    override fun termWeeksOf(term: String): Int? = weeks[term]

    override suspend fun currentTerm(): String = current ?: api.term().also { current = it }

    override suspend fun schedule(term: String?): SourceSchedule {
        // 拉取中途也可能在别处切号。响应通过复核后才能交给共享层上屏和写缓存。
        access?.verify()
        val result = loadSchedule(term)
        access?.verify()
        return result
    }

    private suspend fun loadSchedule(term: String?): SourceSchedule {
        val code = term?.trim().orEmpty().ifEmpty { currentTerm() }
        // 服务端端的是 `:data` 的 `JwxtScheduleApi.schedule()`，调停补课（调/停/补）已经合进格子
        return jwxt.mergedSchedule(code)
    }

    /** 这一端的教材接口**不要学号**：`/api/jwxt/textbooks` 由服务端从会话里取。 */
    override val textbooksWithoutStudentId: Boolean get() = true

    /** 调停补课（`/api/jwxt/changes?term=`）：说明面记录（`ScheduleChangeEvent`）。 */
    override suspend fun changes(term: String): List<ScheduleChangeEvent> =
        jwxt.changes(term).also { access?.verify() }

    /** 考试安排（`/api/jwxt/exams?term=`）：六格原样，行序 = 上游序。 */
    override suspend fun examSchedule(term: String?): List<ExamItem> =
        jwxt.examSchedule(term).also { access?.verify() }

    override suspend fun termStart(term: String): TermStartData {
        val code = term.trim()
        val start = api.termStart(code)
        if (code.isNotEmpty() && start.totalWeeks > 0) weeks[code] = start.totalWeeks
        return start
    }

    override suspend fun termList(): List<String> {
        loadTerms()
        return names.keys.toList()
    }

    /** 教材（`/api/jwxt/textbooks?term=`） */
    override suspend fun textbooks(studentId: String, term: String?): List<TextbookItem> =
        jwxt.textbooks(term).also { access?.verify() }

    private suspend fun loadTerms() {
        if (names.isNotEmpty()) return
        names = CampusSchoolCourseApi(client, API_BASE).terms().associate { it.code to it.name }
    }
}
