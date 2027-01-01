package com.xjtu.toolbox.guard

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `AppRoute` 里的每一页，安卓、iOS 和鸿蒙都要登记。漏登记照样能编译，用户打开那一页才出错。
 *
 * 桌面、网页在各自模块里查（`DesktopRouteCoverageJvmTest`、`WebRouteCoverageTest`）。要登记哪几处见 `docs/mobile-shell.md`。
 */
class RouteRegistrationGuardTest {
    /** 不进返回栈的：主界面是栈底，付款码是盖在页面上的一层。 */
    private val notPages = setOf("Main", "PaymentCode")

    /** iOS 上只从别的页面带着参数进来，不列入首页能打开的那份名单。 */
    private val iosOpenedFromPages = setOf(
        "Browser", "CommunityPost", "Jiaocai1Reader", "NoticeDetail", "PluginDetail", "PluginTools",
    )

    /** 鸿蒙上的同一类页面。 */
    private val harmonyOpenedFromPages = setOf("Browser", "CommunityPost", "Jiaocai1Reader", "NoticeDetail")

    private fun names(source: String, pattern: String): Set<String> =
        Regex(pattern).findAll(source).map { it.groupValues[1] }.toSet()

    private fun routesIn(source: String) = names(source, """\bAppRoute\.(\w+)""")

    private fun pages(routes: String) = names(routes, """\bdata\s+(?:object|class)\s+(\w+)""") - notPages

    private fun missingFromSimpleRoutes(routes: String): Set<String> =
        names(routes, """\bdata\s+object\s+(\w+)""") -
            routesIn(routes.substringAfter("val simpleRoutes").substringBefore(".associateBy"))

    private fun missingOnAndroid(routes: String, navHost: String): Set<String> =
        pages(routes) - names(navHost, """\bpage<AppRoute\.(\w+)>""")

    /** 插件页 ID 随安装内容变化。只认首页实际接入的服务目录里的路由，不把管理页的跳转算进来。 */
    private fun iosPluginRoutes(home: String, services: String): Set<String> {
        val loadsServices = Regex("""\bpluginHost\.homeServices\(\s*\)""")
        val addsRoutes = Regex("""\bIOS_OPENABLE_ROUTE_IDS\s*\+\s*extraServices\.map\s*\{\s*it\.route\.id\s*}""")
        if (!loadsServices.containsMatchIn(home) || !addsRoutes.containsMatchIn(home)) return emptySet()
        return names(services, """\broute\s*=\s*AppRoute\.(\w+)\s*\(""")
    }

    /**
     * 一端的页面表和首页能打开的名单，iOS 和鸿蒙写法相同。
     *
     * @param pageFunction 按路由画页面的函数名
     * @param idList 首页能打开的名单
     * @param openedFromPages 只从别的页面带着参数进来、不列入名单的页
     */
    private inner class PageTable(
        pagesSource: String,
        shellSource: String,
        pageFunction: String,
        idList: String,
        private val openedFromPages: Set<String>,
        dynamicRoutes: Set<String> = emptySet(),
    ) {
        private val registered = names(pagesSource, """\bpage<AppRoute\.(\w+)>""")
        private val unsupported = names(pagesSource, """\bunsupported<AppRoute\.(\w+)>""")
        private val openable = routesIn(shellSource.substringAfter("val $idList").substringBefore(".map")) + dynamicRoutes

        /** [pageFunction] 里 `when` 的分支名。只认箭头左边的，跳转到某一页不算画了那一页。 */
        private val drawn = Regex("""(?:(?:is\s+)?AppRoute\.\w+\s*,?\s*)+->""")
            .findAll(pagesSource.substringAfter("fun $pageFunction(").substringBefore("\n}"))
            .flatMap { routesIn(it.value) }.toSet()

        fun unregistered(routes: String) = pages(routes) - registered - unsupported
        val undrawn = registered - drawn
        val hiddenFromHome = registered - openable - openedFromPages
        val openableButUnsupported = openable intersect unsupported
        val staleExceptions = openedFromPages - registered
    }

    private fun iosTable(pagesSource: String, shellSource: String, dynamicRoutes: Set<String> = emptySet()) =
        PageTable(pagesSource, shellSource, "IosPage", "IOS_OPENABLE_ROUTE_IDS", iosOpenedFromPages, dynamicRoutes)

    private fun harmonyTable(pagesSource: String, shellSource: String) =
        PageTable(pagesSource, shellSource, "KtorPage", "KTOR_OPENABLE_ROUTE_IDS", harmonyOpenedFromPages)

    private fun code(path: String) = KotlinText(Repo.read(path)).code.replace("\r\n", "\n")

    private val routes by lazy { code("shared/navigation/src/commonMain/kotlin/com/xjtu/toolbox/nav/AppRoute.kt") }

    @Test
    fun `无参数的页都能从字符串认回来`() = assertNoViolations(
        "加进 AppRoute.kt 的 simpleRoutes，否则快捷方式和通知打不开这一页：",
        missingFromSimpleRoutes(routes).toList(),
    )

    @Test
    fun `安卓每一页都登记了内容`() = assertNoViolations(
        "在 AppNavHost.kt 的 appPageEntries 里加 page<AppRoute.…>：",
        missingOnAndroid(routes, code("app/src/main/java/com/xjtu/toolbox/nav/AppNavHost.kt")).toList(),
    )

    @Test
    fun `iOS 每一页都登记了内容，或写明暂不支持`() {
        val ios = iosTable(
            code("ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/IosPages.kt"),
            code("ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/IosShell.kt"),
            iosPluginRoutes(
                code("ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/IosHome.kt"),
                code("core/src/commonMain/kotlin/com/xjtu/toolbox/plugin/PluginHomeServices.kt"),
            ),
        )
        assertRegistered(ios, "IosPages.kt 的 iosPageEntries", "IosPages.kt 的 IosPage", "IOS_OPENABLE_ROUTE_IDS 或插件服务目录")
    }

    @Test
    fun `鸿蒙每一页都登记了内容，或写明暂不支持`() {
        val harmony = harmonyTable(
            code("data/src/ktorMain/kotlin/com/xjtu/toolbox/mobile/KtorMobilePages.kt"),
            code("data/src/ktorMain/kotlin/com/xjtu/toolbox/mobile/KtorMobileShell.kt"),
        )
        assertRegistered(
            harmony, "KtorMobilePages.kt 的 ktorPageEntries", "KtorMobilePages.kt 的 KtorPage",
            "KtorMobileShell.kt 的 KTOR_OPENABLE_ROUTE_IDS",
        )
    }

    private fun assertRegistered(table: PageTable, entries: String, page: String, ids: String) {
        assertNoViolations(
            "在 $entries 里加 page<AppRoute.…>()，做不了的加 unsupported<AppRoute.…>()：",
            table.unregistered(routes).toList(),
        )
        assertNoViolations(
            "登记了却没写画什么，会显示成「暂不支持」。在 $page 里加分支：", table.undrawn.toList(),
        )
        assertNoViolations("首页不会显示这一页的入口。检查 $ids：", table.hiddenFromHome.toList())
        assertNoViolations("这几页打不开，从 $ids 里删掉：", table.openableButUnsupported.toList())
        assertNoStaleExceptions(table.staleExceptions)
    }

    @Test
    fun `插件页需要首页接入对应的动态服务`() {
        val pages = "page<AppRoute.Plugin>()\npage<AppRoute.PluginWeb>()"
        val load = "val pluginServices = pluginHost.homeServices()"
        val ids = "val routes = IOS_OPENABLE_ROUTE_IDS + extraServices.map { it.route.id }"
        val services = "AppService(route = AppRoute.Plugin(record.id, page.id))\nopen(AppRoute.PluginWeb(record.id))"
        val ios = iosTable(pages, "", iosPluginRoutes("$load\n$ids", services))
        assertEquals(setOf("PluginWeb"), ios.hiddenFromHome)
        assertEquals(emptySet(), iosPluginRoutes(load, services))
        assertEquals(emptySet(), iosPluginRoutes(ids, services))
    }

    @Test
    fun `检查本身认得出漏登记`() {
        val routes = "data object Main\ndata object Tips\ndata object Bus\ndata class Lms(val id: Int)\n" +
            "val simpleRoutes = listOf(AppRoute.Main, AppRoute.Tips).associateBy { it.id }"
        assertEquals(setOf("Bus"), missingFromSimpleRoutes(routes))
        assertEquals(setOf("Bus"), missingOnAndroid(routes, "page<AppRoute.Tips> { }\npage<AppRoute.Lms> { open(AppRoute.Bus) }"))

        val shell = "val IOS_OPENABLE_ROUTE_IDS = listOf(AppRoute.Main, AppRoute.Tips, AppRoute.Bus).map { it.id }"
        val ios = iosTable(
            "page<AppRoute.Tips>()\npage<AppRoute.Lms>()\nunsupported<AppRoute.Bus>()\n" +
                "fun IosPage(route: AppRoute) {\n    when (route) {\n        is AppRoute.Lms -> LmsPage { open(AppRoute.Tips) }\n        else -> Unsupported()\n    }\n}\n" +
                "fun openTips() = open(AppRoute.Tips)",
            shell,
        )
        assertEquals(emptySet(), ios.unregistered(routes))
        assertEquals(setOf("Tips"), ios.undrawn)
        assertEquals(setOf("Lms"), ios.hiddenFromHome)
        assertEquals(setOf("Bus"), ios.openableButUnsupported)
        assertEquals(setOf("Bus"), iosTable("page<AppRoute.Tips>()\npage<AppRoute.Lms>()", shell).unregistered(routes))

        val harmony = harmonyTable(
            "page<AppRoute.Tips>()\npage<AppRoute.Lms>()\n" +
                "fun KtorPage(route: AppRoute) {\n    when (route) {\n        is AppRoute.Lms -> LmsPage()\n        else -> Unsupported()\n    }\n}",
            "val KTOR_OPENABLE_ROUTE_IDS = listOf(AppRoute.Main, AppRoute.Tips).map { it.id }",
        )
        assertEquals(setOf("Bus"), harmony.unregistered(routes))
        assertEquals(setOf("Tips"), harmony.undrawn)
        assertEquals(setOf("Lms"), harmony.hiddenFromHome)
    }
}
