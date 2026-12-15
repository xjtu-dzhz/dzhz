package com.xjtu.toolbox.ui.glass

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 守住 [GlassHostTransform] 那条规矩（#992）：COUI 玻璃件的祖先上不做透明度、缩放动画、模糊、裁切。
 *
 * 玻璃件的投影画在自身边界外，外层一做整体透明度就整层离屏、投影被裁成矩形；改用 ModulateAlpha 又会让
 * 内部几层分别变淡、露出矩形断层。要整体淡入淡出、缩放，就用 [ProvideGlassHostTransform] 交给玻璃件。
 *
 * 扫全仓生产源码：找到每个玻璃件的调用处，往外逐层看包住它的语句（到所在函数为止），
 * 出现下面这些就报：`fadeIn` / `fadeOut` / `Crossfade`、带默认淡入淡出的 `AnimatedContent` /
 * `AnimatedVisibility`（显式写了 `EnterTransition.None` 或 `Glass…Swap` 的除外）、`Modifier.alpha`、
 * `graphicsLayer { alpha / renderEffect / clip }`、`blur`、`clip` / `clipToBounds`。
 * `ui/glass/coui/` 是移植来的渲染器本体，自己管合成，不扫。
 *
 * 只是源码级的近似检查：同一个函数里的嵌套能看到，跨函数传进来的内容（外层把玻璃件当参数塞进
 * 一个带淡入淡出的容器）看不到。
 */
class GlassHostGuardTest {

    /** 玻璃件：画在边界外的投影由 COUI 浮层渲染器画。 */
    private val glassCall = Regex(
        """\b(CouiToolbarActionButton|CouiToolbarTextButton|CouiTopAppBarButton|TopAppBarSearchButton|CouiGlassOrb|HomeRoundAction)\s*\(""" +
            """|\.(couiFloatingSurface|couiFloatingSurfaces|couiFloatingPair)\s*\(""",
    )

    private val forbidden = listOf(
        Regex("""\bfadeIn\s*\(""") to "fadeIn",
        Regex("""\bfadeOut\s*\(""") to "fadeOut",
        Regex("""\bCrossfade\s*\(""") to "Crossfade",
        Regex("""\.alpha\s*\(""") to "Modifier.alpha",
        Regex("""graphicsLayer\s*\{[^{}]*\b(alpha|renderEffect|clip)\s*=""") to "graphicsLayer 透明度 / 效果 / 裁切",
        Regex("""\.blur\s*\(""") to "blur",
        Regex("""\.clipToBounds\s*\(""") to "clipToBounds",
        Regex("""\.clip\s*\(""") to "clip",
    )

    /** 默认转场带淡入淡出的容器：没显式换成无淡入的转场就算违规。 */
    private val fadingContainer = Regex("""\b(AnimatedContent|AnimatedVisibility)\s*\(""")
    private val safeTransition = Regex("""EnterTransition\.None|\bGlass\w*Swap\b""")

    private val functionBoundary = Regex("""\bfun\b|\bclass\b|\bobject\b""")

    @Test
    fun `玻璃件的祖先上不做整体透明度、模糊、裁切`() {
        val repoRoot = File("../..").canonicalFile
        val sources = productionSources(repoRoot)
        assertTrue(sources.size > 500, "没扫到源码，仓库根认错了：$repoRoot")
        val offenders = sources.flatMap { f ->
            findOffenders(f.readText()).map { (line, what) -> "${f.relativeTo(repoRoot).invariantSeparatorsPath}:$line  外层有 $what" }
        }
        assertTrue(
            offenders.isEmpty(),
            "玻璃件外面套了整体效果，投影会被裁成矩形；改用 ProvideGlassHostTransform（见 GlassHostTransform）：\n" +
                offenders.joinToString("\n"),
        )
    }

    @Test
    fun `检查本身认得出违规写法`() {
        val bad = """
            @Composable fun A() {
                AnimatedVisibility(visible) {
                    CouiToolbarActionButton(onClick = {}) { }
                }
            }
            @Composable fun B() {
                Box(Modifier.graphicsLayer { alpha = f }) {
                    Row {
                        HomeRoundAction(onClick = {}) { }
                    }
                }
            }
        """.trimIndent()
        assertTrue(findOffenders(bad).size == 2, findOffenders(bad).toString())

        // #992 之前的写法：名字叫 GlassBarSwap，里面却淡入淡出
        val oldSwap = """
            private val GlassBarSwap = ContentTransform(
                targetContentEnter = fadeIn(tween(200, delayMillis = 60)),
                initialContentExit = fadeOut(tween(120)),
                sizeTransform = SizeTransform(clip = false),
            )
        """.trimIndent()
        assertTrue(findOffenders(oldSwap).size == 1, findOffenders(oldSwap).toString())

        val good = """
            @Composable fun C() {
                AnimatedContent(editing, transitionSpec = { GlassBarSwap }) { edit ->
                    ProvideGlassHostTransform(scale = { s }, alpha = { a }) {
                        CouiToolbarActionButton(onClick = {}) { }
                    }
                }
            }
            @Composable fun D() {
                Box(Modifier.graphicsLayer { alpha = f }) { Text("x") }
                CouiToolbarActionButton(onClick = {}) { }
            }
            private val GlassBarSwap = ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = ExitTransition.None,
                sizeTransform = SizeTransform(clip = false),
            )
        """.trimIndent()
        assertTrue(findOffenders(good).isEmpty(), findOffenders(good).toString())
    }

    /** 各模块 `src/<xxx>Main/` 与 `src/main/` 下的 .kt，跳过构建产物、隐藏目录（含 worktree）和渲染器本体。 */
    private fun productionSources(root: File): List<File> =
        root.walkTopDown()
            .onEnter { dir -> dir == root || !(dir.name == "build" || dir.name.startsWith(".") || dir.name == "node_modules") }
            .filter { f ->
                f.isFile && f.extension == "kt" &&
                    f.relativeTo(root).invariantSeparatorsPath.let { path ->
                        !path.contains("/ui/glass/coui/") &&
                            path.split('/').let { parts ->
                                // KMP 模块是 commonMain / androidMain…，:app 这类安卓模块是 src/main
                                val i = parts.indexOf("src")
                                i >= 0 && i + 1 < parts.size && (parts[i + 1] == "main" || parts[i + 1].endsWith("Main"))
                            }
                    }
            }
            .toList()

    /** `Glass…Swap` 这类给玻璃件用的具名转场的定义。 */
    private val glassSwapDefinition = Regex("""\bval\s+(Glass\w*Swap)\s*=""")
    private val swapEffect = Regex("""\b(fadeIn|fadeOut|scaleIn|scaleOut)\s*\(""")

    /** 违规的（行号, 外层做了什么）。 */
    private fun findOffenders(src: String): List<Pair<Int, String>> {
        val code = stripStringsAndComments(src)
        val result = mutableListOf<Pair<Int, String>>()
        // 名字叫 Glass…Swap 才被当成安全转场：定义本身不许带淡入淡出、缩放（以前的 GlassBarSwap 就带着 fadeIn）
        for (def in glassSwapDefinition.findAll(code)) {
            val body = code.substring(def.range.last + 1).let { rest ->
                val end = Regex("""\n\s*\n|\n(private |internal )?(val|fun|class|object) """).find(rest)?.range?.first ?: rest.length
                rest.substring(0, end)
            }
            swapEffect.find(body)?.let {
                result += lineOf(code, def.range.first) to "${def.groupValues[1]} 里的 ${it.groupValues[1]}"
            }
        }
        for (call in glassCall.findAll(code)) {
            var pos = call.range.first
            while (true) {
                val open = enclosingBrace(code, pos) ?: break
                val statement = code.substring(statementStart(code, open), open)
                val hit = violation(statement)
                if (hit != null) {
                    result += lineOf(code, call.range.first) to hit
                    break
                }
                if (functionBoundary.containsMatchIn(statement)) break
                pos = open
            }
        }
        return result
    }

    /** [index] 所在的行号（从 1 起）。 */
    private fun lineOf(code: String, index: Int): Int = 1 + code.substring(0, index).count { it == '\n' }

    private fun violation(statement: String): String? {
        forbidden.firstOrNull { (re, _) -> re.containsMatchIn(statement) }?.let { return it.second }
        val container = fadingContainer.find(statement) ?: return null
        return if (safeTransition.containsMatchIn(statement)) null else "${container.groupValues[1]}（默认淡入淡出）"
    }

    /** [pos] 往前第一个没配对的 `{`：包住它的那一块。 */
    private fun enclosingBrace(code: String, pos: Int): Int? {
        var depth = 0
        var i = pos - 1
        while (i >= 0) {
            when (code[i]) {
                '}' -> depth++
                '{' -> if (depth == 0) return i else depth--
            }
            i--
        }
        return null
    }

    /**
     * 以 [open] 处的 `{` 开头的那一块，前面那条语句从哪开始。往回走、跳过配对的括号，
     * 遇到没配对的左括号、分号或不续行的换行就停；停在 `(` 上说明这块是括号里的 lambda 参数，
     * 语句接着从那个调用往前找。
     */
    private fun statementStart(code: String, open: Int): Int {
        var depth = 0
        var i = open - 1
        while (i >= 0) {
            when (val c = code[i]) {
                ')', ']', '}' -> depth++
                '(', '[', '{' -> {
                    if (depth == 0) return if (c == '(') statementStart(code, i) else i + 1
                    depth--
                }
                ';' -> if (depth == 0) return i + 1
                '\n' -> if (depth == 0 && !continues(code, i)) return i + 1
            }
            i--
        }
        return 0
    }

    /** 换行 [nl] 前后是不是同一条语句（下一行以 `.` / `?.` / `)` 等开头，或上一行以 `(` / `,` / `=` 等结尾）。 */
    private fun continues(code: String, nl: Int): Boolean {
        val next = code.substring(nl + 1).trimStart().firstOrNull()
        val prev = code.substring(0, nl).trimEnd().lastOrNull()
        return next in setOf('.', '?', ')', ',', ':', '|', '&', '+', '-', '*', '/') ||
            prev in setOf('(', ',', '=', '.', ':', '|', '&', '+', '-', '*', '/', '>')
    }

    /** 把字符串和注释换成空格（保留换行），免得里面的括号、关键字干扰。 */
    private fun stripStringsAndComments(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        while (i < src.length) {
            val end = literalEnd(src, i)
            if (end == null) {
                out.append(src[i])
                i++
            } else {
                while (i < end) {
                    out.append(if (src[i] == '\n') '\n' else ' ')
                    i++
                }
            }
        }
        return out.toString()
    }

    /** 从 [i] 起是注释、字符串或字符字面量的话，返回它的结束位置（不含）；否则 null。 */
    private fun literalEnd(src: String, i: Int): Int? {
        fun upTo(found: Int, extra: Int) = if (found < 0) src.length else found + extra
        return when {
            src.startsWith("//", i) -> upTo(src.indexOf('\n', i), 0)
            src.startsWith("/*", i) -> upTo(src.indexOf("*/", i + 2), 2)
            src.startsWith("\"\"\"", i) -> upTo(src.indexOf("\"\"\"", i + 3), 3)
            src[i] == '"' -> stringEnd(src, i)
            src[i] == '\'' -> upTo(src.indexOf('\'', if (src.getOrNull(i + 1) == '\\') i + 3 else i + 2), 1)
            else -> null
        }.let { it?.coerceAtMost(src.length) }
    }

    /** 普通字符串的结束位置（含结尾引号），跳过转义和 `${…}` 模板。 */
    private fun stringEnd(src: String, start: Int): Int {
        var i = start + 1
        while (i < src.length) {
            when {
                src[i] == '\\' -> i += 2
                src.startsWith("\${", i) -> {
                    var depth = 1
                    i += 2
                    while (i < src.length && depth > 0) {
                        when (src[i]) {
                            '{' -> depth++
                            '}' -> depth--
                            '"' -> { i = stringEnd(src, i) - 1 }
                        }
                        i++
                    }
                }
                src[i] == '"' -> return i + 1
                else -> i++
            }
        }
        return src.length
    }
}
