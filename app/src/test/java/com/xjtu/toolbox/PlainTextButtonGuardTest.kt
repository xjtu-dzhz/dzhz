package com.xjtu.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 拦住没设计过的窄灰胶囊：`TextButton` 不给颜色、也不撑满宽度，画出来就是一块默认灰底
 * （约定见 `docs/ui-guidelines.md` 的「按钮」）。
 *
 * 只拦这一种，因为它一眼能从源码看出来。弹窗里成对的「取消 / 确定」用了 `weight`，整行按钮用了 `fillMaxWidth`，
 * 该不该是灰的要看场景，这里不管。桌面和网页自己的页面（`desktop/`、`web/`）也不管。
 *
 * 放在 `:app`：只改 feature 的 PR 会跑这里的单测，不会跑 `:shared:designsystem` 的。
 */
class PlainTextButtonGuardTest {

    /** 查过、可以保留的文件 → 为什么。 */
    private val reviewed = mapOf(
        "app/src/main/java/com/xjtu/toolbox/plugin/PluginUiRenderer.kt" to "按插件给的描述画按钮，宽度由传进来的 modifier 决定",
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/components/HeroAppearance.kt" to
            "「更换图片」在 #1181 里改，合入后删掉这一条",
    )

    @Test
    fun `不留没设计过的窄灰胶囊`() {
        val repoRoot = File("..").canonicalFile
        val sources = productionSources(repoRoot)
        assertTrue("没扫到源码，仓库根认错了：$repoRoot", sources.size > 500)
        val offenders = sources.flatMap { f ->
            val path = f.relativeTo(repoRoot).invariantSeparatorsPath
            if (path in reviewed) emptyList() else findOffenders(f.readText()).map { "$path:$it" }
        }
        assertTrue(
            "这些 TextButton 会画成默认灰胶囊。次要动作换成 TextLink，和主按钮并排的加 appTonalTextButtonColors()：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    @Test
    fun `检查本身认得出违规写法`() {
        val src = """
            import top.yukonga.miuix.kmp.basic.TextButton
            // TextButton(text = "注释里的不算", onClick = {})
            TextButton(text = "重试", onClick = onRetry)
            TextButton(
                text = "a)", // 括号和注释（colors = 
                onClick = { go() },
            )
            TextButton(text = "取消", onClick = {}, modifier = Modifier.weight(1f))
            TextButton(text = "关闭", onClick = {}, modifier = Modifier.fillMaxWidth())
            TextButton(text = "拒绝", colors = appTonalTextButtonColors(), onClick = {})
            CouiToolbarTextButton(text = "x", onClick = {})
        """.trimIndent()
        assertEquals(listOf(3, 4), findOffenders(src))
    }

    private val call = Regex("""(?<!\w)TextButton\s*\(""")
    private val styled = Regex("""\bcolors\s*=|\bfillMaxWidth\s*\(|\bweight\s*\(""")

    /** 违规调用所在行号。 */
    private fun findOffenders(src: String): List<Int> = call.findAll(src).filter { m ->
        val linePrefix = src.substring(src.lastIndexOf('\n', m.range.first) + 1, m.range.first).trimStart()
        !linePrefix.startsWith("//") && !linePrefix.startsWith("*") && !linePrefix.contains("fun ") &&
            !styled.containsMatchIn(arguments(src, m.range.last + 1))
    }.map { m -> src.substring(0, m.range.first).count { it == '\n' } + 1 }.toList()

    /** 从左括号后面取到配对的右括号，字符串和行注释的内容不要。 */
    private fun arguments(src: String, start: Int): String {
        val out = StringBuilder()
        var depth = 1
        var inString = false
        var i = start
        while (i < src.length) {
            val c = src[i]
            when {
                c == '"' -> inString = !inString
                // 字符串里只管跳过转义，别的内容丢掉
                inString -> if (c == '\\') i++
                src.startsWith("//", i) -> i = src.indexOf('\n', i).let { if (it < 0) src.length else it }
                c == '(' || c == '{' || c == '[' -> { depth++; out.append(c) }
                c == ')' || c == '}' || c == ']' -> { if (--depth == 0) return out.toString(); out.append(c) }
                else -> out.append(c)
            }
            i++
        }
        return out.toString()
    }

    /** 各模块的生产源集：KMP 模块是 `src/<xxx>Main/`，安卓模块是 `src/main/`。 */
    private fun productionSources(root: File): List<File> =
        root.walkTopDown()
            .onEnter { dir ->
                dir == root || !(dir.name == "build" || dir.name.startsWith(".") || dir.name == "node_modules" ||
                    dir.parentFile == root && (dir.name == "desktop" || dir.name == "web"))
            }
            .filter { f ->
                f.isFile && f.extension == "kt" &&
                    f.relativeTo(root).invariantSeparatorsPath.split('/').let { parts ->
                        val i = parts.indexOf("src")
                        i >= 0 && i + 1 < parts.size && (parts[i + 1] == "main" || parts[i + 1].endsWith("Main"))
                    }
            }
            .toList()
}
