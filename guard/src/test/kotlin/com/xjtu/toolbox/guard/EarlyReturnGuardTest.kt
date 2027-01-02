package com.xjtu.toolbox.guard

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 循环里调用过可组合函数再提前返回，Compose Runtime 1.13 重组时会崩：显示过内容的数错子节点（#1567，b/569219194），
 * 记过 `remember` 的槽位错开。前一种安卓包打了补丁，后一种各端都没有。
 */
class EarlyReturnGuardTest {
    private val earlyReturn = Regex("""\breturn@((?:fastF|f)orEach\w*|onEach\w*|repeat)\b""")

    /** 一句话开头就是大写的调用，按约定是显示内容的可组合函数；前面可以带包名。 */
    private val emits = Regex("""(?m)(?:^|[{;)]|\belse|->)[ \t]*(?:[a-z]\w*\.)*[A-Z]\w*[ \t]*[({]""")
    private val remembers = Regex("""\b(?:remember\w*|animate\w+AsState|collect\w*AsState\w*|produceState)[ \t]*[({<]""")

    /** `return@repeat Spacer(…)` 这样返回时顺手显示的。 */
    private val emitsOnReturn = Regex("""[ \t]+(?:[a-z]\w*\.)*[A-Z]\w*[ \t]*[({]""")

    /** 本文件里小写开头的可组合函数和插槽参数。 */
    private val lowercase = Regex("""@Composable\s+(?:\w+\s+)*fun\s+(?:[\w<>.]+\.)?([a-z]\w*)|\b([a-z]\w*)\s*:\s*\(?\s*@Composable\b""")

    private val function = Regex("""\bfun\b""")
    private val lazyScope = Regex("""\bLazy\w*Scope\b""")

    private fun violations(source: KotlinText): List<Int> {
        val code = source.code
        if (!earlyReturn.containsMatchIn(code)) return emptyList()
        val functions = function.findAll(code).map { it.range.first }.toList()
        val names = lowercase.findAll(code).map { it.groupValues[1] + it.groupValues[2] }.toSet()
        val calls = names.takeIf { it.isNotEmpty() }?.let { Regex("""(?<![.\w])(?:${it.joinToString("|")})(?:\?\.invoke)?[ \t]*[({]""") }
        return earlyReturn.findAll(code).filter { match ->
            // 只看可组合函数和懒列表的扩展函数，绘图、取数的循环不算
            val declared = functions.lastOrNull { it < match.range.first } ?: return@filter false
            val header = code.substring(0, declared).substringAfterLast('}').substringAfterLast(';') + code.substring(declared).substringBefore('{')
            if ("@Composable" !in header && !lazyScope.containsMatchIn(header)) return@filter false
            val body = loopBody(code, match.range.first, match.groupValues[1]) ?: return@filter false
            listOfNotNull(emits, remembers, calls).any { it.containsMatchIn(body) } || emitsOnReturn.matchesAt(code, match.range.last + 1)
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
    fun `循环里调用过可组合函数就不提前返回`() {
        assertNoViolations(
            "循环里显示了内容或 remember 之后再 return@forEach / return@repeat，重组时会崩。改成 if / else，或把判断提到最前面：",
            Repo.production.filter { "@Composable" in it.source.code }.flatMap { file ->
                violations(file.source).map { "${file.path}:$it" }
            },
        )
    }

    @Test
    fun `认得出会崩的写法`() {
        fun count(body: String) =
            violations(KotlinText("@Composable\nprivate fun Week(days: List<Int>, slot: @Composable () -> Unit) {\n    Column {\n$body\n    }\n}")).size
        val row = "\n Column { Text(name) } }"
        assertEquals(1, count("days.forEach { if (it == 0) { Box(Modifier) { Text(name) }; return@forEach }$row"))
        assertEquals(1, count("days.forEach { if (it == 0) { a.b.Box(Modifier); return@forEach }$row"))
        assertEquals(1, count("days.forEach { if (it == 0) { slot(); return@forEach }$row"))
        assertEquals(1, count("days.forEach { val x = remember(it) { it }\n if (x == 0) return@forEach$row"))
        assertEquals(1, count("days.forEach { val x = rememberName(it) ?: return@forEach$row"))
        assertEquals(1, count("repeat(7) { day ->\n if (day == 0) return@repeat Spacer(Modifier)\n Cell(day) }"))
        assertEquals(1, violations(KotlinText("fun LazyListScope.week() {\n item { days.forEach { val x = remember(it) { it }\n if (x == 0) return@forEach$row }\n}")).size)
        assertEquals(0, count("days.forEach { if (it == 0) return@forEach$row"))
        assertEquals(0, count("days.forEach { val at = Offset(0f, 0f)\n if (it == 0) return@forEach$row"))
    }
}
