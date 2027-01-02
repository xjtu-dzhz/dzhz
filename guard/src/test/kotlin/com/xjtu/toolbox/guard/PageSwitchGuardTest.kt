package com.xjtu.toolbox.guard

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 页面里自己管的下一级，用组件库的层级组件打开。用一个开关直接换掉整页，打开时没有滑动，返回手势也不跟手。
 *
 * 认的是 `onBack = { 开关 = false }` 或 `= null`：页面的返回只是把开关关掉，外面又没有套 [containers] 里的任何一个。
 * 只看得到同一个函数里的写法，返回写成函数引用、或经参数传进来的看不到。
 */
class PageSwitchGuardTest {
    private val closesSwitch = Regex("""\bonBack\s*=\s*\{\s*[\w.]+\s*=\s*(?:false|null)\s*\}""")

    /** 自带进退场和跟手返回的；对话框有自己的一套。 */
    private val containers = setOf("PageLevelContent", "SharedAnimatedContent", "AppDrillContent", "Dialog")

    private val nameAtEnd = Regex("""(\w+)\s*$""")
    private val functionHead = Regex("""\bfun\b[^{}]*$""")

    /** 确认不用改的文件和原因。 */
    private val allowed = mapOf(
        "app/src/main/java/com/xjtu/toolbox/jiaocai1/AndroidTextbookAgentLayout.kt" to "并排的小岱侧栏，不是换掉整页",
    )

    @Test
    fun `页内的下一级不直接换掉整页`() {
        val found = Repo.production.flatMap { file -> violations(file.source).map { file.path to it } }
        assertNoViolations(
            "整页用开关直接换掉，没有滑动，返回也不跟手。套上 PageLevelContent，列表到详情用 SharedAnimatedContent：",
            found.filter { (path, _) -> path !in allowed }.map { (path, line) -> "$path:$line" },
        )
        assertNoStaleExceptions(allowed.keys - found.map { it.first }.toSet())
    }

    @Test
    fun `检查本身认得出直接换页，放过套了层级组件的`() {
        val sample = """
            @Composable fun A() {
                if (watching) {
                    DetailPage(onBack = { watching = false })
                    return
                }
            }
            @Composable fun B() {
                when {
                    opened != null -> DetailPage(onPick = { if (it) pick() }, onBack = { state.opened = null })
                }
            }
            @Composable fun C() {
                PageLevelContent(level, onBack = { open = false }) {
                    Box(Modifier.fillMaxSize()) { DetailPage(onBack = { open = false }) }
                }
            }
            @Composable fun D() {
                SharedAnimatedContent(page, onBack = back) { shown ->
                    if (shown != null) DetailPage(onBack = { opened = null })
                }
            }
        """.trimIndent()
        assertEquals(listOf(3, 9), violations(KotlinText(sample)))
    }

    private fun violations(source: KotlinText): List<Int> =
        closesSwitch.findAll(source.code)
            .filter { match -> enclosingCalls(source.code, match.range.first).none { it in containers } }
            .map { source.lineOf(it.range.first) }
            .toList()

    /** 从 [from] 往外，到所在的函数为止，依次是哪些调用包着它。 */
    private fun enclosingCalls(code: String, from: Int): List<String> = buildList {
        var depth = 0
        for (at in from - 1 downTo 0) when (code[at]) {
            ')', '}' -> depth++
            '(', '{' -> if (depth > 0) depth-- else {
                val head = headOf(code, at)
                nameAtEnd.find(head)?.let { add(it.groupValues[1]) }
                if (functionHead.containsMatchIn(head)) return@buildList
            }
        }
    }

    /** [open] 处的括号属于谁：取它前面的文字，`Name(…) {` 跳过那对圆括号。 */
    private fun headOf(code: String, open: Int): String {
        var end = open
        while (end > 0 && code[end - 1].isWhitespace()) end--
        if (code[open] == '{' && end > 0 && code[end - 1] == ')') {
            var depth = 0
            while (end > 0) {
                end--
                if (code[end] == ')') depth++
                if (code[end] == '(' && --depth == 0) break
            }
        }
        return code.substring(maxOf(0, end - HEAD_LENGTH), end)
    }

    private companion object {
        /** 够看到函数名前的 `fun`。 */
        const val HEAD_LENGTH = 200
    }
}
