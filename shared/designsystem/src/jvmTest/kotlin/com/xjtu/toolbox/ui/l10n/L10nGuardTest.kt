package com.xjtu.toolbox.ui.l10n

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 渐进式 L10n 防回退守卫：
 * 每完成一个模块的 l10n 迁移，就将其相对路径加入 [guardedModules]。
 * 之后该模块生产源码中若出现未豁免的硬编码中文字符串，单测直接红灯。
 *
 * 豁免方式：
 * - 单行豁免（如上游爬虫/HTML 解析关键字）：在所在行加上 `// l10n-ignore`
 * - 整文件豁免（如纯上游协议/中文词典）：在文件前 10 行内加上 `// l10n-ignore-file`
 */
class L10nGuardTest {

    private val guardedModules = listOf(
        "feature/attendance",
    )

    private val cjkRegex = Regex("""[\u4e00-\u9fff]""")

    @Test
    fun `已迁移模块的生产源码不得出现未豁免的硬编码中文`() {
        val repoRoot = File("../..").canonicalFile
        val offenders = mutableListOf<String>()

        for (moduleDir in guardedModules) {
            val dir = File(repoRoot, moduleDir)
            assertTrue(dir.isDirectory, "守卫模块路径不存在：$dir")
            val files = productionKotlinFiles(dir)
            assertTrue(files.isNotEmpty(), "守卫模块未扫到生产源码：$moduleDir")
            for (file in files) {
                val rel = file.relativeTo(repoRoot).invariantSeparatorsPath
                for ((line, snippet) in findHardcodedCjk(file.readText())) {
                    offenders += "$rel:$line  \"$snippet\""
                }
            }
        }

        assertTrue(
            offenders.isEmpty(),
            "已纳入 L10n 守卫的模块出现硬编码中文字符串（请迁入模块 l10n/*.json，若是上游协议关键字请加 `// l10n-ignore`）：\n" +
                offenders.joinToString("\n"),
        )
    }

    @Test
    fun `守卫检查本身能识别硬编码中文并尊重豁免标记`() {
        val sample = """
            package demo
            // 注释里的中文不算
            /* 块注释里的中文
               也不算 */
            fun demo() {
                val bad = "未迁移的文案"
                val ignored = "上游爬虫字段" // l10n-ignore
                val ok = "English only"
            }
        """.trimIndent()

        val hits = findHardcodedCjk(sample)
        assertEquals(1, hits.size, "应只命中未豁免的那一行，实际：$hits")
        assertEquals("未迁移的文案", hits.single().second)

        val ignoredFile = """
            // l10n-ignore-file
            package demo
            val keyword = "教务处"
        """.trimIndent()
        assertTrue(findHardcodedCjk(ignoredFile).isEmpty())
    }

    private fun productionKotlinFiles(moduleRoot: File): List<File> {
        val srcDir = File(moduleRoot, "src")
        if (!srcDir.isDirectory) return emptyList()
        return srcDir.walkTopDown()
            .filter { file ->
                if (!file.isFile || file.extension != "kt") return@filter false
                val rel = file.relativeTo(srcDir).invariantSeparatorsPath
                val sourceSet = rel.substringBefore('/')
                // 只扫 *Main（排除 commonTest / jvmTest / test / androidTest 等）
                sourceSet == "main" || sourceSet.endsWith("Main")
            }
            .toList()
    }

    internal fun findHardcodedCjk(source: String): List<Pair<Int, String>> {
        val lines = source.lines()
        if (lines.take(10).any { it.contains("l10n-ignore-file") }) return emptyList()

        val hits = mutableListOf<Pair<Int, String>>()
        var i = 0
        val n = source.length
        var line = 1

        while (i < n) {
            val c = source[i]
            if (c == '\n') {
                line++
                i++
                continue
            }
            // 行注释
            if (c == '/' && i + 1 < n && source[i + 1] == '/') {
                val end = source.indexOf('\n', i)
                i = if (end == -1) n else end
                continue
            }
            // 嵌套块注释
            if (c == '/' && i + 1 < n && source[i + 1] == '*') {
                var depth = 1
                i += 2
                while (i < n && depth > 0) {
                    if (source[i] == '\n') line++
                    else if (source[i] == '/' && i + 1 < n && source[i + 1] == '*') { depth++; i++ }
                    else if (source[i] == '*' && i + 1 < n && source[i + 1] == '/') { depth--; i++ }
                    i++
                }
                continue
            }
            // 原始多行字符串
            if (i + 2 < n && source[i] == '"' && source[i + 1] == '"' && source[i + 2] == '"') {
                val startLine = line
                i += 3
                val start = i
                val close = source.indexOf("\"\"\"", i)
                val body = if (close == -1) source.substring(start) else source.substring(start, close)
                line += body.count { it == '\n' }
                i = if (close == -1) n else close + 3
                if (cjkRegex.containsMatchIn(body) && !lines.getOrNull(startLine - 1).orEmpty().contains("l10n-ignore")) {
                    hits += startLine to body.trim().take(40)
                }
                continue
            }
            // 普通双引号字符串
            if (c == '"') {
                val startLine = line
                i++
                val sb = StringBuilder()
                while (i < n) {
                    val ch = source[i]
                    if (ch == '\\' && i + 1 < n) {
                        sb.append(ch).append(source[i + 1])
                        i += 2
                        continue
                    }
                    if (ch == '"') {
                        i++
                        break
                    }
                    if (ch == '\n') {
                        line++
                        i++
                        break
                    }
                    sb.append(ch)
                    i++
                }
                val content = sb.toString()
                if (cjkRegex.containsMatchIn(content) && !lines.getOrNull(startLine - 1).orEmpty().contains("l10n-ignore")) {
                    hits += startLine to content.take(40)
                }
                continue
            }
            i++
        }
        return hits
    }
}
