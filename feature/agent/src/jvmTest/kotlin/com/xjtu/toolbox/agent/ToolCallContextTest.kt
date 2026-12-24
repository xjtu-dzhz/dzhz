package com.xjtu.toolbox.agent

import com.xjtu.toolbox.util.AppJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolCallContextTest {
    private fun history(json: String): List<JsonElement> = AppJson.parseToJsonElement(json).jsonArray

    @Test
    fun `模型在服务端搜到的结果也算外部内容，搜到的地址单独记下`() {
        val context = AgentRunner.callContext(history("""[
            {"role":"user","content":"最近有什么讲座"},
            {"role":"assistant","content":"有一场","${AgentAnthropicFormat.NATIVE_KEY}":[
                {"type":"server_tool_use","id":"s1","name":"web_search","input":{}},
                {"type":"web_search_tool_result","tool_use_id":"s1","content":[{"type":"web_search_result","url":"https://example.com/talk","title":"讲座"}]},
                {"type":"text","text":"有一场"}]}
        ]"""))
        assertTrue(context.tainted)
        assertEquals(setOf("https://example.com/talk"), context.searchedUrls)
    }

    @Test
    fun `没沾过外部内容的对话不受影响`() {
        assertFalse(AgentRunner.callContext(history("""[{"role":"user","content":"你好"},{"role":"assistant","content":"你好"}]""")).tainted)
    }

    @Test
    fun `分享进来的材料算外部内容`() {
        assertTrue(ToolReply.EXTERNAL_DATA in AgentAnnex.SHARED_MATERIAL)
    }
}
