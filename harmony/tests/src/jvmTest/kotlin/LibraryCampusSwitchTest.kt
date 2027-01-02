package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.library.LibraryCampus
import com.xjtu.toolbox.library.LibraryRequest
import com.xjtu.toolbox.library.LibraryResponse
import com.xjtu.toolbox.library.LibraryService
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LibraryCampusSwitchTest {

    private fun modifyHtml(selectedId: String): String {
        val options = LibraryCampus.entries.joinToString("") { campus ->
            val selected = if (campus.id == selectedId) " selected=\"selected\"" else ""
            """<option value="${campus.id}"$selected>${campus.displayName}</option>"""
        }
        return """
            <html><body>
              <form action="/modify" method="post">
                <input type="hidden" name="csrf_token" value="fixture-csrf" />
                <select id="rplace" name="rplace">$options</select>
                <input id="email" name="email" value="student@xjtu.edu.cn" />
                <input id="tel" name="tel" value="13800000000" />
              </form>
            </body></html>
        """.trimIndent()
    }

    private inner class FakeLibraryServer(var campus: LibraryCampus) {
        val requests = mutableListOf<LibraryRequest>()

        val service = LibraryService(exchange = { req ->
            requests += req
            if (req.mode == LibraryRequest.Mode.CHANGE) {
                campus = checkNotNull(LibraryCampus.byId(req.form?.firstOrNull { it.first == "rplace" }?.second))
                LibraryResponse(req.url, 200, "ok")
            } else LibraryResponse(req.url, 200, modifyHtml(campus.id))
        })
    }

    @Test fun silentReaderRejectsCampusChangeAndServiceUsesNonInteractiveModify() = runBlocking {
        val server = FakeLibraryServer(LibraryCampus.XINGQING)
        val reader = server.service.silentReader()

        assertFailsWith<IllegalArgumentException> {
            reader.switchCampus(LibraryCampus.YANTA, interactive = false)
        }
        assertTrue(server.requests.none { it.mode == LibraryRequest.Mode.CHANGE })

        assertTrue(server.service.switchCampus(LibraryCampus.YANTA, interactive = false))
        assertEquals(LibraryCampus.YANTA, server.campus)
        val change = server.requests.single { it.mode == LibraryRequest.Mode.CHANGE }
        assertFalse(change.interactive)
        assertTrue(server.requests.all { !it.interactive })
        val form = assertNotNull(change.form)
        assertEquals("student@xjtu.edu.cn", form.first { it.first == "email" }.second)
        assertEquals("13800000000", form.first { it.first == "tel" }.second)
        assertEquals(LibraryCampus.YANTA.id, form.first { it.first == "rplace" }.second)
    }
}
