package com.xjtu.toolbox

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 界面控件只用组件库 `io.github.dzhz.ui` 的，不直接引用 MIUIX、Material 控件，也不自己从 `BasicTextField` 搭输入框。
 * 库里缺什么，先补到库里再用。Material 只允许图标。
 *
 * 只看各模块的正式代码（`src/main`、`src/xxxMain`），放在 `:app` 是因为只改 feature 的 PR 也会跑这里。
 */
class LibraryOnlyTest {
    /** 允许例外的文件，写明原因。 */
    private val allowed = emptyMap<String, String>()

    private val banned = listOf(
        Regex("""\btop\.yukonga\.miuix\b"""),
        Regex("""\bandroidx\.compose\.material3\b"""),
        Regex("""\bandroidx\.compose\.material\.(?!icons\b)\w+"""),
        Regex("""\bBasicTextField\s*\("""),
    )

    private fun offenders(source: String): List<Int> = stripStringsAndComments(source).lines()
        .mapIndexedNotNull { i, line -> (i + 1).takeIf { banned.any { it.containsMatchIn(line) } } }

    @Test
    fun `正式代码只用组件库的控件`() {
        val root = File("..").canonicalFile
        val sources = root.walkTopDown()
            .onEnter { it == root || !(it.name == "build" || it.name.startsWith(".") || it.name == "node_modules") }
            .filter { it.isFile && it.extension == "kt" }
            .filter { file ->
                val parts = file.relativeTo(root).invariantSeparatorsPath.split('/')
                val set = parts.getOrNull(parts.indexOf("src") + 1).orEmpty()
                "src" in parts && (set == "main" || set.endsWith("Main"))
            }.toList()
        assertTrue("没扫到源码，仓库根认错了：$root", sources.size > 500)
        val found = sources.flatMap { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            if (path in allowed) emptyList() else offenders(file.readText()).map { "$path:$it" }
        }
        assertTrue("改用 io.github.dzhz.ui 里的控件，库里没有就先补进库：\n" + found.joinToString("\n"), found.isEmpty())
    }

    @Test
    fun `检查本身认得出违规写法`() {
        val source = """
            import top.yukonga.miuix.kmp.basic.Card
            // import top.yukonga.miuix.kmp.basic.Card
            import androidx.compose.material.icons.Icons
            import androidx.compose.material3.Button
            val s = "BasicTextField("
            BasicTextField(value, {})
        """.trimIndent()
        assertEquals(listOf(1, 4, 6), offenders(source))
    }
}
