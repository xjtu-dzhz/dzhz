package com.xjtu.toolbox.guard

import kotlin.test.Test

/**
 * `AppRoute` 里的每一页，安卓和 iOS 都要登记。漏登记照样能编译，用户打开那一页才出错。
 *
 * 桌面、网页在各自模块里查（`DesktopRouteCoverageJvmTest`、`WebRouteCoverageTest`）。要登记哪几处见 `docs/mobile-shell.md`。
 */
class RouteRegistrationGuardTest {
    private val routes = code("shared/navigation/src/commonMain/kotlin/com/xjtu/toolbox/nav/AppRoute.kt")
    private val androidPages = code("app/src/main/java/com/xjtu/toolbox/nav/AppNavHost.kt")
    private val iosPages = code("ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/IosPages.kt")
    private val iosShell = code("ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/IosShell.kt")

    private val declared = names(routes, """\bdata\s+(?:object|class)\s+(\w+)""")

    /** 不进返回栈的：主界面是栈底，付款码是盖在页面上的一层。 */
    private val notPages = setOf("Main", "PaymentCode")

    /** iOS 上只从别的页面带着参数进来，不列入首页能打开的那份名单。 */
    private val iosOpenedFromPages = setOf("Browser", "CommunityPost", "Jiaocai1Reader", "NoticeDetail")

    private fun code(path: String) = KotlinText(Repo.read(path)).code

    private fun names(source: String, pattern: String): Set<String> =
        Regex(pattern).findAll(source).map { it.groupValues[1] }.toSet()

    @Test
    fun `无参数的页都能从字符串认回来`() {
        val simple = names(routes.substringAfter("val simpleRoutes").substringBefore(".associateBy"), """\bAppRoute\.(\w+)""")
        assertNoViolations(
            "加进 AppRoute.kt 的 simpleRoutes，否则快捷方式和通知打不开这一页：",
            (names(routes, """\bdata\s+object\s+(\w+)""") - simple).toList(),
        )
    }

    @Test
    fun `安卓每一页都登记了内容`() {
        assertNoViolations(
            "在 AppNavHost.kt 的 appPageEntries 里加 page<AppRoute.…>：",
            (declared - notPages - names(androidPages, """\bpage<AppRoute\.(\w+)>""")).toList(),
        )
    }

    @Test
    fun `iOS 每一页都登记了内容，或写明暂不支持`() {
        val pages = names(iosPages, """\bpage<AppRoute\.(\w+)>""")
        val unsupported = names(iosPages, """\bunsupported<AppRoute\.(\w+)>""")
        assertNoViolations(
            "在 IosPages.kt 的 iosPageEntries 里加 page<AppRoute.…>()，做不了的加 unsupported<AppRoute.…>()：",
            (declared - notPages - pages - unsupported).toList(),
        )
        assertNoViolations(
            "登记了却没写画什么，会显示成「暂不支持」。在 IosPages.kt 的 IosPage 里加分支：",
            (pages - names(iosPages.substringAfter("fun IosPage("), """\bAppRoute\.(\w+)""")).toList(),
        )
        val openable = names(
            iosShell.substringAfter("val IOS_OPENABLE_ROUTE_IDS").substringBefore(".map"), """\bAppRoute\.(\w+)""",
        )
        assertNoViolations(
            "首页不会显示这一页的入口。加进 IosShell.kt 的 IOS_OPENABLE_ROUTE_IDS：",
            (pages - openable - iosOpenedFromPages).toList(),
        )
        assertNoViolations("这几页 iOS 打不开，从 IOS_OPENABLE_ROUTE_IDS 里删掉：", (openable intersect unsupported).toList())
        assertNoStaleExceptions(iosOpenedFromPages - pages)
    }
}
