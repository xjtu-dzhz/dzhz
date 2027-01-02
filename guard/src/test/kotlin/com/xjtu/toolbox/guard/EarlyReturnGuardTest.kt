package com.xjtu.toolbox.guard

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 循环里画了内容再提前返回，Compose Runtime 1.13 会数错子节点，重组时崩溃（#1567，b/569219194）。
 * 安卓包打了补丁，桌面、网页、iPhone 和鸿蒙没有。各端都升到 1.14 后删掉。
 */
class EarlyReturnGuardTest {
    private val earlyReturn = Regex("""\breturn@((?:fastF|f)orEach\w*|onEach\w*|repeat)\b""")
    private val function = Regex("""\bfun\b""")

    /** 一句话开头就是大写的调用，按约定是画界面的可组合函数。 */
    private val emits = Regex("""(?m)(?:^|[{;)]|\belse|->)[ \t]*[A-Z]\w*[ \t]*[({]""")

    /** `return@repeat Spacer(…)` 这样返回时顺手画的。 */
    private val emitsOnReturn = Regex("""[ \t]+[A-Z]\w*[ \t]*[({]""")

    private fun violations(source: KotlinText): List<Int> {
        val code = source.code
        val functions = function.findAll(code).map { it.range.first }.toList()
        return earlyReturn.findAll(code).filter { match ->
            val declaration = functions.lastOrNull { it < match.range.first } ?: return@filter false
            // 注解写在上一个声明结束之后、fun 之前
            val annotations = code.substring(0, declaration).substringAfterLast('}').substringAfterLast(';')
            val body = loopBody(code, match.range.first, match.groupValues[1])
            "@Composable" in annotations && body != null &&
                (emits.containsMatchIn(body) || emitsOnReturn.matchesAt(code, match.range.last + 1))
        }.map { source.lineOf(it.range.first) }.toList()
    }

    /** 从 [label] 那层循环的 `{` 到 [end] 之间的代码。 */
    private fun loopBody(code: String, end: Int, label: String): String? {
        val call = Regex("""\b$label\b[^{}\n]*$""")
        var depth = 0
        for (at in end - 1 downTo 0) when (code[at]) {
            '}' -> depth++
            '{' -> if (depth > 0) depth-- else if (call.containsMatchIn(code.substring(maxOf(0, at - 200), at))) return code.substring(at + 1, end)
        }
        return null
    }

    @Test
    fun `循环里画了内容就不提前返回`() {
        assertNoViolations(
            "循环里画了内容再 return@forEach / return@repeat，桌面、网页等端重组时会崩。改成 if / else：",
            Repo.production.filter { "@Composable" in it.source.code }.flatMap { file ->
                violations(file.source).map { "${file.path}:$it" }
            },
        )
    }

    @Test
    fun `认得出会崩的写法`() {
        fun lines(body: String) = violations(KotlinText("@Composable\nprivate fun Week(days: List<Int>) {\n    Column {\n$body\n    }\n}"))
        assertEquals(listOf(4), lines("days.forEach { if (it == 0) { Box(Modifier) { Text(name) }; return@forEach }\n Column { Text(name) } }"))
        assertEquals(listOf(5), lines("repeat(7) { day ->\n if (day == 0) return@repeat Spacer(Modifier)\n Cell(day) }"))
        assertEquals(emptyList(), lines("days.forEach { if (it == 0) return@forEach\n Text(name) }"))
        assertEquals(emptyList(), lines("days.forEach { val at = Offset(0f, 0f)\n if (it == 0) return@forEach\n Text(name) }"))
    }
}
