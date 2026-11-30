package com.xjtu.toolbox.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChangelogSourceTest {

    @Test
    fun `按文件格式解析条目与已知问题`() {
        val src = """
            val ENTRIES = listOf(
                "1.2.0" to VersionChangelog(
                    items = listOf(
                        "A" to "第一条",
                        "B" to "第二条",
                    ),
                    issues = listOf(
                        "某处仍有问题",
                    )
                ),
                "1.1.0" to VersionChangelog(
                    items = listOf(
                        "C" to "旧条目"
                    )
                )
            )
        """.trimIndent()
        val parsed = ChangelogSource.parse(src)
        assertEquals(listOf("v1.2.0", "v1.1.0"), parsed.map { it.version })
        assertEquals(listOf("A 第一条", "B 第二条", "⚠️ 已知问题：某处仍有问题"), parsed[0].items)
        assertEquals(listOf("C 旧条目"), parsed[1].items)
    }

    @Test
    fun `随包资源能解析出真实日志`() {
        val bundled = bundledChangelog()
        assertTrue(bundled.isNotEmpty(), "资源 AppChangelog.kt.txt 没带进来或解析不出")
        assertTrue(bundled.all { it.items.isNotEmpty() }, "有条目解析成空：${bundled.filter { it.items.isEmpty() }.map { it.version }}")
    }
}
