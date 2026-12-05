package com.xjtu.toolbox.growth

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class GrowthFieldLayoutTest {
    private fun field(name: String, kind: String, required: Boolean = false) =
        GrowthField(JsonObject(mapOf("name" to JsonPrimitive(name), "caption" to JsonPrimitive(name), "xtype" to JsonPrimitive(kind),
            "required" to JsonPrimitive(required))))

    @Test fun shortValuesShareGridRunsInOrder() {
        val runs = growthFieldRuns(listOf("学号" to "2201234567", "性别" to "男", "家庭住址" to "陕西省西安市碑林区咸宁西路 28 号西安交通大学兴庆校区", "民族" to "汉族", "生日" to "2004-01-01"))
        assertEquals(listOf(2, 1, 2), runs.map { it.size })
    }

    @Test fun sizeFollowsValueLength() {
        assertEquals(GrowthFieldSize.SHORT, growthFieldSize("性别", "男"))
        assertEquals(GrowthFieldSize.INLINE, growthFieldSize("所在书院与班级", "仲英书院 2201 班"))
        assertEquals(GrowthFieldSize.BLOCK, growthFieldSize("审核意见", "材料齐全\n同意"))
    }

    @Test fun editRunsKeepOrderAndSplitOnChange() {
        val runs = growthEditRuns(listOf(1, 3, 2, 4, 5)) { it % 2 == 1 }
        assertEquals(listOf(true to listOf(1, 3), false to listOf(2, 4), true to listOf(5)), runs)
    }

    @Test fun unsupportedFieldsOnlyBlockWhenRequiredAndEmpty() {
        val optional = field("MAP", "map-picker")
        val requiredFilled = field("RICH", "rich-text", required = true)
        val requiredEmpty = field("TABLE", "sub-table", required = true)
        val supported = field("NAME", "text", required = true)
        val blocking = growthBlockingFields(listOf(optional, requiredFilled, requiredEmpty, supported), mapOf("RICH" to "<p>原值</p>"))
        assertEquals(listOf("TABLE"), blocking.map { it.name })
    }
}
