package com.xjtu.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 防止大段硬编码文本/静态数据和疑似 `sk-` 密钥占位符回流源码（见 issue #1177）。
 *
 * - 大段文本与静态数据请放成独立文件（见 `docs/bundled-content.md`），确需留在 Kotlin 里的必须在 [reviewedLargeStrings] 写明原因。
 * - 放在 `:app` 的理由同 [PlainTextButtonGuardTest]：只改单个 feature 的 PR 也会跑这里的单测。
 */
class HardcodedDataGuardTest {

    /** 单条字符串字面量的 Modified UTF-8 上限（字节）。 */
    private val maxSingleLiteralBytes = 2_500

    /** 单文件累计字符串字面量的 Modified UTF-8 上限（字节）。 */
    private val maxFileTotalLiteralBytes = 12_000

    /** 疑似 OpenAI 风格密钥的字面量特征。 */
    private val skKeyPattern = Regex("""(?<![A-Za-z0-9])sk-[A-Za-z0-9_-]{16,}""")

    /** 经复核仍需留在 Kotlin 源码中的超大字符串文件（路径 -> 原因）。 */
    private val reviewedLargeStrings = mapOf(
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/skin/CatTheme.kt" to
            "由 CatThemeTest 从 jvmTest 导出的主题快照，#1197 合入；如需外置请单开事项",
        "shared/model/src/commonMain/kotlin/com/xjtu/toolbox/platform/qr/QrCjkTables.kt" to
            "生成器产出的高频同步 QR 字符集码表，wasmJs 每帧同步解码，不走 suspend readBundledText",
        "shared/model/src/commonMain/kotlin/com/xjtu/toolbox/campusmap/CampusMapsGenerated.kt" to
            "生成器产出的校区简图，多处同步调用（含 SmartArbiter，PR #1209 正在修改）",
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/glass/coui/CouiEdge.kt" to
            "commonMain 同步编译的 AGSL/SkSL 着色器（MPL 2.0 COUI-Kit），无法走 suspend 资源读取",
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/glass/coui/CouiFloatingShader.kt" to
            "commonMain 同步编译的 AGSL/SkSL 着色器（MPL 2.0 COUI-Kit）",
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/glass/coui/CouiCausticShader.kt" to
            "commonMain 同步编译的 AGSL/SkSL 着色器（MPL 2.0 COUI-Kit）",
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/glass/coui/CouiGradientBlur.kt" to
            "commonMain 同步编译的 AGSL/SkSL 着色器模板（含 kernelRadius 编译期常量）",
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/glass/coui/CouiSpotlight.kt" to
            "commonMain 同步编译的 AGSL/SkSL 着色器（MPL 2.0 COUI-Kit）",
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/glass/coui/CouiContour.kt" to
            "commonMain 同步编译的 AGSL/SkSL 着色器（MPL 2.0 COUI-Kit）",
        "shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/ui/components/WallpaperGlass.kt" to
            "commonMain 同步编译的液态壁纸玻璃着色器",
        "web/src/wasmJsMain/kotlin/com/xjtu/toolbox/web/WebQrCamera.kt" to
            "@JsFun 强制要求编译期常量字符串字面量",
        "web/src/wasmJsMain/kotlin/com/xjtu/toolbox/web/WebArchiveIo.kt" to
            "@JsFun 强制要求编译期常量字符串字面量",
        "testkit/src/main/kotlin/com/xjtu/toolbox/jwxt/JwxtFakeUpstream.kt" to
            "仅测试模块 :testkit 使用的假上游夹具，含常量插值，不进入安装包",
        "data/src/commonMain/kotlin/com/xjtu/toolbox/termreport/YearReportHtml.kt" to
            "分散的 HTML 模板短串累加（CSS 已由 #1195 外置），最大单串不足 1 KB",
        "data/src/commonMain/kotlin/com/xjtu/toolbox/termreport/TermReportHtml.kt" to
            "分散的 HTML 模板短串累加（CSS/JS 已由 #1195 外置），最大单串不足 1 KB",
        "data/src/commonMain/kotlin/com/xjtu/toolbox/agent/AgentTool.kt" to
            "分散的短工具说明与 Schema 文案累加（最大单串不足 200 B）",
    )

    @Test
    fun `生产源码不许新增未审查的超大硬编码字符串`() {
        val repoRoot = File("..").canonicalFile
        val sources = kotlinFiles(repoRoot, productionOnly = true)
        assertTrue("没扫到生产源码，仓库根认错了：$repoRoot", sources.size > 500)
        val offenders = sources.mapNotNull { file ->
            val path = file.relativeTo(repoRoot).invariantSeparatorsPath
            if (path in reviewedLargeStrings) return@mapNotNull null
            val stats = measureStringLiterals(file.readText())
            if (stats.maxSingleBytes >= maxSingleLiteralBytes || stats.totalBytes >= maxFileTotalLiteralBytes) {
                "$path (max=${stats.maxSingleBytes} B, total=${stats.totalBytes} B)"
            } else {
                null
            }
        }
        assertTrue(
            "这些文件含超大硬编码字符串，请按 docs/bundled-content.md 迁出为独立文件：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    @Test
    fun `所有 Kotlin 文件不许出现 sk- 密钥形态字面量`() {
        val repoRoot = File("..").canonicalFile
        val offenders = kotlinFiles(repoRoot, productionOnly = false)
            .filterNot { it.name == "HardcodedDataGuardTest.kt" }
            .flatMap { file ->
                val path = file.relativeTo(repoRoot).invariantSeparatorsPath
                findSkKeyLines(file.readText()).map { "$path:$it" }
            }
        assertTrue(
            "检测到疑似 sk- 密钥字面量（测试占位请勿使用 sk- 前缀）：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    @Test
    fun `扫描器本身能识别超长字符串与 sk- 密钥形态`() {
        val raw = "val a = \"\"\"" + "x".repeat(2600) + "\"\"\""
        val rawStats = measureStringLiterals(raw)
        assertEquals(2600, rawStats.maxSingleBytes)
        assertEquals(2600, rawStats.totalBytes)

        val cjk = "val b = \"" + "汉".repeat(1000) + "\""
        val cjkStats = measureStringLiterals(cjk)
        assertEquals(3000, cjkStats.maxSingleBytes)

        val commentsOnly = "// \"" + "x".repeat(4000) + "\"\n/* \"\"\"" + "y".repeat(4000) + "\"\"\" */"
        assertEquals(0, measureStringLiterals(commentsOnly).totalBytes)

        val keys = """
            val ok = "disk-cache-storage-path-0001"
            val bad = "${"sk"}-1234567890abcdef"
        """.trimIndent()
        assertEquals(listOf(2), findSkKeyLines(keys))
    }

    private data class LiteralStats(val maxSingleBytes: Int, val totalBytes: Int)

    private fun findSkKeyLines(src: String): List<Int> =
        src.lineSequence()
            .mapIndexedNotNull { index, line -> if (skKeyPattern.containsMatchIn(line)) index + 1 else null }
            .toList()

    private fun modifiedUtf8Bytes(text: String): Int {
        var total = 0
        var i = 0
        while (i < text.length) {
            val code = text[i].code
            total += when {
                code in 0x0001..0x007F -> 1
                code == 0x0000 || code <= 0x07FF -> 2
                else -> 3
            }
            i++
        }
        return total
    }

    private fun measureStringLiterals(src: String): LiteralStats {
        var maxSingle = 0
        var total = 0
        var i = 0
        val n = src.length
        while (i < n) {
            val c = src[i]
            when {
                c == '/' && i + 1 < n && src[i + 1] == '/' -> {
                    val end = src.indexOf('\n', i + 2)
                    i = if (end < 0) n else end + 1
                }
                c == '/' && i + 1 < n && src[i + 1] == '*' -> {
                    var depth = 1
                    i += 2
                    while (i < n && depth > 0) {
                        if (src[i] == '/' && i + 1 < n && src[i + 1] == '*') {
                            depth++
                            i += 2
                        } else if (src[i] == '*' && i + 1 < n && src[i + 1] == '/') {
                            depth--
                            i += 2
                        } else {
                            i++
                        }
                    }
                }
                src.startsWith("\"\"\"", i) -> {
                    i += 3
                    val start = i
                    while (i < n) {
                        if (src.startsWith("\"\"\"", i)) {
                            while (i < n && src[i] == '"') i++
                            val bytes = modifiedUtf8Bytes(src.substring(start, i - 3))
                            if (bytes > maxSingle) maxSingle = bytes
                            total += bytes
                            break
                        }
                        i++
                    }
                }
                c == '"' -> {
                    i++
                    val start = i
                    while (i < n && src[i] != '"') {
                        i += if (src[i] == '\\' && i + 1 < n) 2 else 1
                    }
                    val bytes = modifiedUtf8Bytes(src.substring(start, i))
                    if (bytes > maxSingle) maxSingle = bytes
                    total += bytes
                    if (i < n) i++
                }
                c == '\'' -> {
                    i++
                    while (i < n && src[i] != '\'') {
                        i += if (src[i] == '\\' && i + 1 < n) 2 else 1
                    }
                    if (i < n) i++
                }
                else -> i++
            }
        }
        return LiteralStats(maxSingle, total)
    }

    private val skipDirs = setOf("build", ".gradle", ".git", "node_modules", "thirdparty", ".kotlin", ".idea")

    private fun kotlinFiles(root: File, productionOnly: Boolean): List<File> =
        root.walkTopDown()
            .onEnter { dir -> dir == root || (!dir.name.startsWith(".") && dir.name !in skipDirs) }
            .filter { file ->
                if (!file.isFile || file.extension != "kt") return@filter false
                if (!productionOnly) return@filter true
                val parts = file.relativeTo(root).invariantSeparatorsPath.split('/')
                val srcIdx = parts.indexOf("src")
                srcIdx >= 0 && srcIdx + 1 < parts.size && (parts[srcIdx + 1] == "main" || parts[srcIdx + 1].endsWith("Main"))
            }
            .toList()
}
