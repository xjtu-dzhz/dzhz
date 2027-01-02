package com.xjtu.toolbox.agent

import com.xjtu.toolbox.lms.LmsUpload
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.AppJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** 各端共用的工具层：接了什么就给模型什么，没接的既不进工具表也不执行。 */
class CampusAgentToolsTest {
    private val pages = setOf(AgentCapability.OPEN_PAGE, AgentCapability.FILE_SAVE, AgentCapability.SCHEDULE_EVENT_WRITE)

    private class Tools(
        override val honored: Set<AgentCapability>,
        override val offered: Set<String>? = null,
        override val files: AgentFiles? = null,
    ) : CampusAgentTools(AgentMemory({ keyValueStore("campus_agent_tools_test") }, null), interactive = false, Dispatchers.Default) {
        override val queries = AcademicQueries(
            schedule = { name, _ -> ScheduleAgentResult("fixture-$name") },
            grades = { AgentGradesResult("fixture-grades") },
            lms = { name, _ -> ScheduleAgentResult("fixture-$name") },
        )

        fun names() = AppJson.parseToJsonElement(toolDefinitions).jsonArray.mapNotNull { AgentToolDeck.nameOf(it.jsonObject) }.toSet()
    }

    private class Files : AgentFiles {
        var lookups = 0
        var saved: Pair<String, String>? = null
        override val backend = object : AgentDocBackend {
            override val zip: com.xjtu.toolbox.platform.BoundedZip.Codec get() = error("纯文本不用解压")
            override suspend fun pdf(name: String, bytes: ByteArray, options: AgentDocReader.Options, ocr: AgentOcrClient?): AgentDocReader.Doc = error("unused")
            override fun image(name: String, bytes: ByteArray): AgentDocReader.Doc = error("unused")
        }
        override suspend fun material(fileId: Int) = null
        override suspend fun findAttachment(ref: LmsRef, file: String?): LmsAttachmentHit {
            lookups++
            return if (file == "讲义") LmsAttachmentHit(LmsUpload(id = 7, name = "讲义.txt")) else LmsAttachmentHit(reply = "no such file")
        }
        override suspend fun attachment(upload: LmsUpload) = "第一章 绪论".encodeToByteArray()
        override suspend fun saveMaterial(fileId: Int) = null
        override suspend fun saveAttachment(upload: LmsUpload, bytes: ByteArray) =
            upload.name.also { saved = it to bytes.decodeToString() }
    }

    @Test
    fun onlyConnectedToolsAreOfferedAndRun() = runTest {
        val tools = Tools(pages)
        val names = tools.names()
        assertTrue(names.containsAll(listOf("get_schedule", "get_grades", "get_lms", "calculate", "preference", "open_page")), "$names")
        for (name in listOf("get_library", "save_file", "read_zyxf_file", "add_schedule_event", "set_alarm", "activity")) {
            assertTrue(name !in names, name)
            assertEquals(ToolReply.notFound("tool", name), tools.execute(name, "{}"))
        }
        assertEquals("fixture-get_schedule", tools.execute("get_schedule", "{}"))
    }

    @Test
    fun aHostCanNarrowTheList() = runTest {
        val tools = Tools(pages, offered = setOf("get_schedule", "get_library"), files = Files())
        assertEquals(setOf("get_schedule"), tools.names())
        assertEquals(ToolReply.notFound("tool", "get_grades"), tools.execute("get_grades", "{}"))
    }

    /** 读完再存不用重新登录、定位；找不到时把原因原样告诉模型。 */
    @Test
    fun anAttachmentIsLocatedOnceForReadingAndSaving() = runTest {
        val files = Files()
        val tools = Tools(pages, files = files)
        val args = """{"activity_id":3,"file":"讲义"}"""
        assertTrue("第一章 绪论" in tools.execute("get_lms_activity", args))
        val reply = tools.execute("save_file", """{"source":"lms","activity_id":3,"file":"讲义"}""")
        assertTrue(reply.startsWith("ok: saved; file: 讲义.txt"), reply)
        assertEquals("讲义.txt" to "第一章 绪论", files.saved)
        assertEquals(1, files.lookups)
        assertEquals("no such file", tools.execute("get_lms_activity", """{"activity_id":3,"file":"答案"}"""))
        assertEquals("fixture-get_lms_activity", tools.execute("get_lms_activity", """{"activity_id":3}"""))
        assertEquals(ToolReply.failed("save_file", "download"), tools.execute("save_file", """{"source":"zyxf","file_id":5}"""))
    }
}
