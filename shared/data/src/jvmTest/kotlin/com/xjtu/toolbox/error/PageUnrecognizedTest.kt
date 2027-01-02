package com.xjtu.toolbox.error

import com.xjtu.toolbox.auth.CasRequest
import com.xjtu.toolbox.auth.SiteCall
import com.xjtu.toolbox.auth.SiteChannel
import com.xjtu.toolbox.auth.SiteReply
import com.xjtu.toolbox.faculty.FacultyDirectResponse
import com.xjtu.toolbox.faculty.FacultyDirectSource
import com.xjtu.toolbox.faculty.FacultyDirectTransport
import com.xjtu.toolbox.faculty.FacultyMember
import com.xjtu.toolbox.faculty.HomepageResult
import com.xjtu.toolbox.notification.CampusNoticeSite
import com.xjtu.toolbox.notification.NoticeResults
import com.xjtu.toolbox.notification.NotificationPage
import com.xjtu.toolbox.notification.NotificationSource
import com.xjtu.toolbox.schedule.JwxtTextbookReport
import com.xjtu.toolbox.venue.VenueApi
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 学校页面认不出来时要说出来，不能当成「没有」；只要有数据就照给，不拦。 */
class PageUnrecognizedTest {

    // ── 学院通知 ──

    private val source = NotificationSource.JWC
    private val filler = "<p>${"学院概况 师资队伍 人才培养 ".repeat(5)}</p>"
    private val rows = (1..3).joinToString("") { """<li><a href="/info/1002/$it.htm">关于考试安排的通知$it</a><span>2026-12-0$it</span></li>""" }

    private fun notices(body: (url: String) -> String): NotificationPage = CampusNoticeSite(source).page(1, { false }, body)

    @Test
    fun `通知页取到了却一条都认不出来，算认不出`() {
        val page = notices { "<body>$filler<section><article>全新的版式</article></section></body>" }
        assertTrue(page.failed)
        assertTrue(page.unrecognized)
        val merged = NoticeResults.merge(listOf(source to Result.success(page)))
        assertEquals(setOf(source), merged.skipped)
        assertEquals(setOf(source), merged.unrecognized)
    }

    @Test
    fun `页面写明没有通知时就是没有`() {
        for (empty in listOf("<div>暂无内容</div>", "<span>共0条</span>")) {
            val page = notices { "<body>$filler$empty</body>" }
            assertFalse(page.failed)
            assertTrue(page.items.isEmpty())
        }
    }

    @Test
    fun `列表页打不开只算没取到，不说改版`() {
        val page = notices { "" }
        assertTrue(page.failed)
        assertFalse(page.unrecognized)
    }

    @Test
    fun `列表页改了但备选路径上有通知，照给`() {
        val page = notices { url ->
            if (url.endsWith("/xwgg/tzgg.htm")) "<body>$filler<div class=\"list_rnr\"><ul>$rows</ul></div></body>" else "<body>$filler</body>"
        }
        assertFalse(page.failed)
        assertEquals(3, page.items.size)
    }

    @Test
    fun `第一页没有通知但还有下一页，照常往下翻`() {
        val page = notices { "<body>$filler<a href=\"jxtz2/28.htm\">下一页</a></body>" }
        assertFalse(page.failed)
        assertTrue(page.hasMore)
    }

    // ── 教材 ──

    private val session = "<script>FR.SessionMgr.register('123456', {});</script>"

    private fun textbooks(vararg pages: String) = runBlocking {
        var calls = 0
        JwxtTextbookReport { _, _, _ -> if (calls++ == 0) session else pages[calls - 2] }.load("2211223344", "2025-2026-2")
    }

    private val header = "<tr><td>课程名</td><td>书名</td><td>作者</td></tr>"

    @Test
    fun `教材报表找不到表头，算认不出`() {
        val error = assertFailsWith<PageUnrecognizedException> {
            textbooks("<table><tr><td>栏目甲</td><td>栏目乙</td></tr><tr><td>数学</td><td>高等数学</td></tr></table>")
        }
        assertEquals(SchoolPage.TEXTBOOKS, error.page)
    }

    @Test
    fun `教材报表只有表头、空白或写明没有，都是没有教材`() {
        assertTrue(textbooks("<table>$header</table>").isEmpty())
        assertTrue(textbooks("<div></div>").isEmpty())
        assertTrue(textbooks("<div>暂无数据</div>").isEmpty())
        assertTrue(textbooks("<div>共 0 条</div>").isEmpty())
    }

    @Test
    fun `第一页认不出、后面有教材，照给`() {
        val books = textbooks(
            "<script>FR._p.reportTotalPage = 2;</script><div>说明页</div>",
            "<table>$header<tr><td>数学</td><td>高等数学</td><td>示例</td></tr></table>",
        )
        assertEquals(listOf("高等数学"), books.map { it.textbookName })
    }

    // ── 场馆 ──

    private class Venues(private val reply: (url: String) -> String) : SiteChannel {
        override val siteName = "体育场馆"
        override val loginEpoch = 0L
        override fun token(name: String): String? = null
        override suspend fun ensureLogin(force: Boolean, staleEpoch: Long, userInitiated: Boolean, silent: Boolean) = Unit
        override suspend fun image(url: String, referer: String?): ByteArray? = null
        override suspend fun send(request: CasRequest, call: SiteCall, method: String?, followRedirects: Boolean) =
            SiteReply(200, request.url, reply(request.url).encodeToByteArray(), "application/json")
    }

    private fun slots(ok: String, locked: String = """{"object":[]}""") = runBlocking {
        VenueApi(Venues { if ("findOkArea" in it) ok else locked }).fetchAvailableSlots(1, "2026-12-20")
    }

    private val slot = """{"object":[{"id":7,"sname":"1号场","status":"2","stock":{"time_no":"08:00-09:00"}}]}"""

    @Test
    fun `场馆时段换了格式，算认不出`() {
        for (changed in listOf("""[1,2]""", """{"data":{"list":[]}}""", """{"object":{"rows":[]}}""", """{"object":[{"areaId":7,"period":"08:00"}]}""")) {
            val error = assertFailsWith<PageUnrecognizedException>(changed) { slots(changed) }
            assertEquals(SchoolPage.VENUE_SLOTS, error.page)
        }
    }

    @Test
    fun `场馆确实没有时段时就是没有`() {
        for (empty in listOf("", """{"object":[]}""", """{"object":null}""", """{"message":"查询成功"}""")) {
            assertTrue(slots(empty).isEmpty(), empty)
        }
    }

    @Test
    fun `可订的认不出、已占用的有数据，照给`() {
        assertEquals(listOf(7L), slots(ok = "[]", locked = slot).map { it.areaDetailId })
    }

    @Test
    fun `场馆列表换了格式算认不出，空列表不算`() {
        fun venues(body: String) = runBlocking { VenueApi(Venues { body }).fetchVenueList() }
        assertFailsWith<PageUnrecognizedException> { venues("""{"rows":[]}""") }
        assertFailsWith<PageUnrecognizedException> { venues("""[{"venueId":3}]""") }
        assertTrue(venues("[]").isEmpty())
        assertTrue(venues(" ").isEmpty())
        assertEquals(listOf(3), venues("""[{"id":3,"name":"羽毛球"},{"venueId":4}]""").map { it.id })
    }

    // ── 教师主页 ──

    private fun homepage(html: String) = runBlocking {
        val member = FacultyMember(teacherId = 1, name = "示例教师", homepageUrl = "https://gr.xjtu.edu.cn/example/zh_CN/index.htm")
        FacultyDirectSource(FacultyDirectTransport { FacultyDirectResponse(200, html) }).homepage(member)
    }

    @Test
    fun `教师主页的字段和栏目都认不出，算认不出；有一样就照给`() {
        val title = "<title>示例教师 西安交通大学教师主页</title>"
        val error = assertIs<HomepageResult.Error>(homepage("<html><head>$title</head><body>全新的版式</body></html>"))
        assertEquals(SchoolPage.FACULTY_HOME, SchoolPage.ofMessage(error.message))
        assertIs<HomepageResult.Success>(homepage("<html><head>$title</head><body><p>职称：教授</p></body></html>"))
    }
}
