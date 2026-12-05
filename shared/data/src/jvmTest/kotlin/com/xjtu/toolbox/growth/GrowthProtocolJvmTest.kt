package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import kotlin.test.*

class GrowthProtocolJvmTest {
    private fun field(name: String, required: Boolean = true, hidden: Boolean = false, type: String = "text", check: String = "") = GrowthField(buildJsonObject {
        put("name", name); put("caption", name); put("required", required); put("hidden", hidden); put("xtype", type); put("checkType", check)
    })

    @Test fun 留校清除离校字段且要求备注() {
        val values = GrowthRules.normalized(GrowthService.HOLIDAY, mapOf("JJRQXLX" to "2", "LXRQ" to "2026-12-01", "YL8" to "610100", "YL1" to "宿舍"), JsonObject(emptyMap()))
        assertEquals("", values["LXRQ"])
        assertEquals("", values["YL8"])
        assertEquals("宿舍", values["YL1"])
        assertFalse(GrowthRules.visible(GrowthService.HOLIDAY, field("LXRQ"), values))
        assertTrue(GrowthRules.errors(GrowthService.HOLIDAY, listOf(field("BZ", required = false)), values).isNotEmpty())
    }

    @Test fun 离校区划和返校日期自动计算() {
        val values = GrowthRules.normalized(GrowthService.HOLIDAY, mapOf("JJRQXLX" to "1", "YL8_DISPLAY" to "陕西省/西安市", "YJFXRQ" to "2026-10-09"), buildJsonObject { put("JJRJSRQ", "2026-10-08 23:59:59") })
        assertEquals("0", values["YL5"])
        assertEquals("0", values["YL10"])
    }

    @Test fun 自住房豁免房东但陪读和合租仍按姓名联动() {
        val fields = listOf(field("FDXM"), field("PDRYBRGX", false), field("PDRLXDH", false), field("HZRXXGZDW", false), field("HZRLXDH", false))
        val values = mapOf("XWZSLX" to "4", "PDRXM" to "示例陪读人", "HZRXM" to "示例合租人")
        val errors = GrowthRules.errors(GrowthService.HOUSING, fields, values)
        assertFalse(errors.any { it.contains("FDXM") })
        assertEquals(4, errors.size)
        assertEquals(1, GrowthRules.errors(GrowthService.HOUSING, emptyList(), mapOf("SJH" to "13000000000", "BZ2" to "13000000000")).size)
    }

    @Test fun 其他原因类型显示必填并清理已隐藏内容() {
        val other = field("XWZSQTYY", hidden = true)
        assertTrue(GrowthRules.visible(GrowthService.HOUSING, other, mapOf("XWZSYY" to "99")))
        assertFalse(GrowthRules.visible(GrowthService.HOUSING, other, mapOf("XWZSYY" to "1")))
        val result = GrowthRules.normalized(GrowthService.HOUSING, mapOf("XWZSYY" to "1", "XWZSQTYY" to "旧内容"), JsonObject(emptyMap()))
        assertEquals("", result["XWZSQTYY"])
    }

    @Test fun 拒绝无效日期和结束早于开始() {
        val field = field("JSRQ", type = "date-local", check = "after@KSRQ")
        assertTrue(GrowthRules.errors(GrowthService.HOUSING, listOf(field), mapOf("JSRQ" to "2026-02-30")).isNotEmpty())
        assertTrue(GrowthRules.errors(GrowthService.HOUSING, listOf(field), mapOf("KSRQ" to "2026-12-10", "JSRQ" to "2026-12-01")).isNotEmpty())
    }

    @Test fun 年月字段接受有效年月但完整日期仍需要日() {
        val start = field("KSNY", type = "date-ym")
        val end = field("JSNY", type = "date-ym", check = "after@KSNY")
        assertNull(growthDateError(start, "2026-02"))
        assertNotNull(growthDateError(start, "2026-02-01"))
        assertNotNull(growthDateError(start, "2026-13"))
        assertNotNull(growthDateError(field("RQ", type = "date-local"), "2026-02"))
        assertTrue(GrowthRules.errors(GrowthService.HOUSING, listOf(start, end), mapOf("KSNY" to "2026-02", "JSNY" to "2026-12")).isEmpty())
        assertEquals(listOf("JSNY不能早于开始日期"), GrowthRules.errors(GrowthService.HOUSING, listOf(start, end), mapOf("KSNY" to "2026-02", "JSNY" to "2026-01")))
    }

    @Test fun 模型选用form覆盖属性并且不执行脚本配置() {
        val meta = growthJson.parseToJsonElement("""{"models":[{"name":"xssqbd","controls":[{"name":"SZDQ","caption":"地区","xtype":"tree","hidden":true,"form.hidden":false,"JSONParam":"{'parentNodeSelectable':false}"}]}]}""") as JsonObject
        val field = growthFields(meta, "xssqbd").single()
        assertFalse(field.hidden)
        assertEquals("false", field.parameters["parentNodeSelectable"].growthText())
        assertFails { growthFields(meta, "missing") }
        assertTrue(GrowthField(buildJsonObject { put("JSONParam", "evilFunction()") }).parameters.isEmpty())
    }

    @Test fun EMAP表格与树字典保留真实编号() {
        val data = growthJson.parseToJsonElement("""{"datas":{"code":{"rows":[{"id":"610000","name":"陕西省","isParent":true},{"id":"610102","name":"新城区","isParent":false}]}}}""")
        val options = growthOptions(data)
        assertEquals(listOf("610000", "610102"), options.map { it.id })
        assertTrue(options.first().parent)
        assertFalse(options.last().parent)
    }

    @Test fun 学校返回外站地址时不会携带会话请求() {
        assertEquals("https://ss.xjtu.edu.cn/xsfw/code/test.do", growthUrl("/xsfw/code/test.do"))
        listOf("https://example.com/xsfw/a", "//example.com/xsfw/a", "http://ss.xjtu.edu.cn/xsfw/a", "https://ss.xjtu.edu.cn:444/xsfw/a", "https://u:p@ss.xjtu.edu.cn/xsfw/a", "/other/path").forEach { assertFails { growthUrl(it) } }
    }
}
