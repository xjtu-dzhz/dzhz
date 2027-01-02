package com.xjtu.toolbox.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 「`AppRoute` 的每一条声明在 `:core` 的 `AppCoreRouteContent` 顶层 `when` 里都有分支」的机器可验版本。 */
class DesktopRouteCoverageJvmTest {

    private val criterion = "桌面路由全覆盖" +
        "（每条 AppRoute 声明 ↔ 一条 AppCoreRouteContent 顶层分支，DESKTOP_SUPPORTED_ROUTES 不许挂空）"

    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("找不到仓库根目录（settings.gradle.kts）：工作目录是 ${File(".").absolutePath}")
    }

    private val routeSource: String by lazy {
        File(repoRoot(), "shared/navigation/src/commonMain/kotlin/com/xjtu/toolbox/nav/AppRoute.kt").readText()
    }

    private val dispatcherSource: String by lazy {
        File(repoRoot(), "core/src/commonMain/kotlin/com/xjtu/toolbox/shell/AppCoreRouteDispatcher.kt").readText()
    }

    private val desktopPortsSource: String by lazy {
        File(repoRoot(), "desktop/src/main/kotlin/com/xjtu/toolbox/desktop/DesktopRoutePorts.kt").readText()
    }

    private fun declaredRoutes(): List<String> =
        Regex("""@Serializable\s+data\s+(?:object|class)\s+(\w+)""")
            .findAll(routeSource)
            .map { it.groupValues[1] }
            .toList()

    private fun dispatcherBranches(): List<String> {
        val start = dispatcherSource.indexOf("fun AppCoreRouteContent(")
        require(start >= 0) { "找不到 AppCoreRouteContent —— 这段解析要跟着改：$criterion" }
        val lines = dispatcherSource.substring(start).lines()
        val whenLine = lines.indexOfFirst { it.trimEnd().endsWith("when (route) {") }
        require(whenLine >= 0) { "AppCoreRouteContent 里找不到 `when (route) {` —— 这段解析要跟着改：$criterion" }
        val whenIndent = lines[whenLine].takeWhile { it == ' ' }.length
        val branchIndent = whenIndent + 4
        val branchPrefix = " ".repeat(branchIndent)
        val branches = mutableListOf<String>()
        for (line in lines.drop(whenLine + 1)) {
            if (line.isBlank()) continue
            val indent = line.takeWhile { it == ' ' }.length
            if (indent <= whenIndent) break
            if (indent != branchIndent) continue
            val branch = line.removePrefix(branchPrefix)
            Regex("""^(?:is\s+)?AppRoute\.(\w+)""").find(branch)?.let { branches += it.groupValues[1] }
        }
        return branches
    }

    @Test
    fun `每条声明在 AppCoreRouteContent 的顶层 when 里各有分支`() {
        val declared = declaredRoutes()
        val branches = dispatcherBranches()

        assertTrue(declared.isNotEmpty(), "一条 AppRoute 声明都没解析出来：$criterion")
        assertEquals(
            declared.size,
            branches.size,
            "AppCoreRouteContent 的顶层分支数（${branches.size}）与 AppRoute 的声明数（${declared.size}）不等：$criterion；" +
                "分支是这些：$branches",
        )
        assertEquals(branches.size, branches.toSet().size, "有重复的顶层分支：$branches —— $criterion")

        val missing = declared.filterNot { it in branches.toSet() }
        assertTrue(missing.isEmpty(), "这些 AppRoute 声明没有顶层分支：$missing —— $criterion")
        val unknown = branches.filterNot { it in declared.toSet() }
        assertTrue(unknown.isEmpty(), "这些顶层分支不是 AppRoute 的声明：$unknown —— $criterion")
    }

    @Test
    fun `索引页上列的每一条都有真分支（DESKTOP_SUPPORTED_ROUTES 不许挂空）`() {
        val branches = dispatcherBranches().toSet()
        DESKTOP_SUPPORTED_ROUTES.forEach { (route, label) ->
            val name = route::class.simpleName
            assertTrue(
                name != null && name in branches,
                "索引页里的「$label」（${route.id}）在 AppCoreRouteContent 的分支里没有 $name —— $criterion",
            )
        }
        assertTrue(desktopPortsSource.contains("AppRoute.Plugins,"), "Desktop 插件路由接线缺失：$criterion")
    }
}
