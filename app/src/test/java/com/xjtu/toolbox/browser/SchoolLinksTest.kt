package com.xjtu.toolbox.browser

import android.content.Intent
import android.app.Application
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 学校链接接管（#1056）的逻辑：域名白名单、输入解析、系统设置 Intent 链、授权状态归纳、错误页文案、cookie 注入范围。
 * 用 Robolectric 只为让 `Intent` / `Uri` / `Settings` 常量真跑起来（纯 JVM 单测里它们是未实现的桩）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class SchoolLinksTest {
    // ── 域名白名单 ──

    @Test fun schoolHostWhitelistAcceptsRootAndSubdomainsOnly() {
        listOf("xjtu.edu.cn", "jwxt.xjtu.edu.cn", "a.b.xjtu.edu.cn", "XJTU.EDU.CN", "Jwxt.Xjtu.Edu.Cn", "jwxt.xjtu.edu.cn.").forEach {
            assertTrue(it, isSchoolHost(it))
        }
        listOf(
            "", " ", null, "edu.cn", "xjtu.edu", "notxjtu.edu.cn", "evilxjtu.edu.cn",
            "xjtu.edu.cn.evil.com", "jwxt.xjtu.edu.cn.evil.com", "xjtu.edu.cn@evil.com",
            "jwxt.xjtu.edu.cn:8080", "202.117.17.144", "example.com",
        ).forEach { assertFalse(it.toString(), isSchoolHost(it)) }
    }

    @Test fun schoolLinkTargetOnlyAcceptsHttpsSchoolUrlsWithoutUserInfo() {
        val url = "https://jwxt.xjtu.edu.cn/cjcx?xq=2025-2026-1&wd=成绩#top"
        val route = schoolLinkTarget(url)
        assertNotNull(route)
        // 整条原样交给 WebView，不解析路径、不改写 query / fragment
        assertEquals(url, route!!.url)
        assertTrue(route.external)
        assertNull(route.loginType)
        assertEquals("https://xjtu.edu.cn/", schoolLinkTarget("https://xjtu.edu.cn/")?.url)
        assertEquals("https://JWXT.xjtu.edu.cn/Path?A=B#C", schoolLinkTarget("https://JWXT.xjtu.edu.cn/Path?A=B#C")?.url)

        listOf(
            "http://jwxt.xjtu.edu.cn/", "https://user@jwxt.xjtu.edu.cn/", "https://user:pass@jwxt.xjtu.edu.cn/",
            "https://notxjtu.edu.cn/", "https://xjtu.edu.cn.evil.com/", "https://example.com/?next=https://jwxt.xjtu.edu.cn/",
            "javascript:alert(1)", "file:///etc/hosts", "xjtu://schedule", "data:text/html,hi", "", "   ",
        ).forEach { assertNull(it, schoolLinkTarget(it)) }
    }

    // ── 输入框解析 ──

    @Test fun pastedInputGetsHttpsAndKeepsPath() {
        assertEquals(SchoolLinkInput.Open("https://jwxt.xjtu.edu.cn/"), parseSchoolLinkInput("  jwxt.xjtu.edu.cn/  "))
        assertEquals(SchoolLinkInput.Open("https://ywtb.xjtu.edu.cn/a/b?x=1#f"), parseSchoolLinkInput("https://ywtb.xjtu.edu.cn/a/b?x=1#f"))
        assertEquals(SchoolLinkInput.Open("https://xjtu.edu.cn"), parseSchoolLinkInput("xjtu.edu.cn"))
    }

    @Test fun invalidInputExplainsWhyWithoutOpeningAnything() {
        val empty = parseSchoolLinkInput("   ")
        assertTrue(empty is SchoolLinkInput.Invalid && empty.message.contains("请先"))
        listOf(
            "https://example.com/", "example.com", "https://notxjtu.edu.cn/", "https://xjtu.edu.cn.evil.com/x",
            "https://github.com/xjtu-dzhz/dzhz",
        ).forEach { input ->
            val result = parseSchoolLinkInput(input)
            assertTrue(input, result is SchoolLinkInput.Invalid && result.message.contains("xjtu.edu.cn"))
        }
        val http = parseSchoolLinkInput("http://jwxt.xjtu.edu.cn/")
        assertTrue(http is SchoolLinkInput.Invalid && http.message.contains("https"))
        listOf("javascript:alert(1)", "file:///sdcard/a.html", "jwxt.xjtu.edu.cn 教务处", "https://user@jwxt.xjtu.edu.cn/").forEach { input ->
            assertTrue(input, parseSchoolLinkInput(input) is SchoolLinkInput.Invalid)
        }
    }

    // ── 系统设置 Intent 链 ──

    @Test fun samsungSkipsTheCrashingActionAndGoesToDomainUrls() {
        listOf("samsung", "SAMSUNG", "Samsung", " samsung ").forEach { maker ->
            val chain = appLinksSettingsIntents("com.xjtu.toolbox.debug", maker)
            assertEquals("android.settings.MANAGE_DOMAIN_URLS", chain.first().action)
            assertTrue(chain.none { it.action == Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS })
            // 失败回退：域名管理 → 应用详情
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, chain.last().action)
            assertEquals("package:com.xjtu.toolbox.debug", chain.last().dataString)
            assertTrue(chain.all { it.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 })
        }
    }

    @Test fun otherManufacturersOpenAppByDefaultFirstThenFallBack() {
        listOf("Xiaomi", "HUAWEI", "HONOR", "OPPO", "realme", "vivo", "iQOO", "Google", "", null).forEach { maker ->
            val chain = appLinksSettingsIntents("com.xjtu.toolbox.debug", maker)
            assertEquals(listOf(
                Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                "android.settings.MANAGE_DOMAIN_URLS",
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            ), chain.map { it.action })
            val first = chain.first()
            assertEquals("package:com.xjtu.toolbox.debug", first.dataString)
            assertEquals("com.xjtu.toolbox.debug", first.data?.schemeSpecificPart)
            assertTrue(chain.all { it.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 })
        }
    }

    // ── 授权状态归纳 ──

    private val declared = mapOf("xjtu.edu.cn" to 0, "*.xjtu.edu.cn" to 0)

    @Test fun allSelectedOrVerifiedMeansActive() {
        val selected = summarizeSchoolLinks(true, mapOf("xjtu.edu.cn" to 1, "*.xjtu.edu.cn" to 1))
        assertEquals(SchoolLinksStatus.ACTIVE, selected.status)
        assertEquals(2, selected.approvedHosts)
        assertFalse(selected.showOccupiedHint)
        val verified = summarizeSchoolLinks(true, mapOf("xjtu.edu.cn" to 2, "*.xjtu.edu.cn" to 2))
        assertEquals(SchoolLinksStatus.ACTIVE, verified.status)
    }

    @Test fun partialApprovalIsReportedAsPartialWithOccupiedHint() {
        val partial = summarizeSchoolLinks(true, mapOf("xjtu.edu.cn" to 1, "*.xjtu.edu.cn" to 0))
        assertEquals(SchoolLinksStatus.PARTIAL, partial.status)
        assertEquals(1, partial.approvedHosts)
        assertEquals(2, partial.totalHosts)
        assertTrue(partial.showOccupiedHint)
        assertTrue(schoolLinksCopy(partial).detail.contains(SCHOOL_LINKS_OCCUPIED_HINT))
    }

    @Test fun disabledOrAllNoneIsInactiveWithExplicitOccupiedGuidance() {
        val none = summarizeSchoolLinks(true, declared)
        assertEquals(SchoolLinksStatus.INACTIVE, none.status)
        assertTrue(none.showOccupiedHint)
        // 不能只显示灰开关：必须明确写出「先关闭其他应用的『打开支持的链接』，再回来启用」
        val copy = schoolLinksCopy(none)
        assertTrue(copy.detail.contains("需先在系统设置中关闭其他应用的『打开支持的链接』，再回来启用本应用"))
        assertTrue(copy.actionLabel.contains("去系统设置"))
        assertTrue(SCHOOL_LINKS_OCCUPIED_HINT in SCHOOL_LINKS_OCCUPIED_BODY)

        // 应用级总开关关了：即使域名记着选中也不算生效
        val off = summarizeSchoolLinks(false, mapOf("xjtu.edu.cn" to 1, "*.xjtu.edu.cn" to 1))
        assertEquals(SchoolLinksStatus.INACTIVE, off.status)
        assertTrue(off.showOccupiedHint)

        // 只统计学校主机；别的主机即使获批也不影响结论
        val otherOnly = summarizeSchoolLinks(true, mapOf("evil.example" to 2))
        assertEquals(SchoolLinksStatus.INACTIVE, otherOnly.status)
        assertEquals(2, otherOnly.totalHosts)
    }

    @Test fun unreadableSystemStateIsUnknownNotCrash() {
        assertEquals(SchoolLinksStatus.UNKNOWN, summarizeSchoolLinks(null, declared).status)
        assertEquals(SchoolLinksStatus.UNKNOWN, summarizeSchoolLinks(true, null).status)
        val unknown = schoolLinksCopy(summarizeSchoolLinks(null, null))
        assertTrue(unknown.title.isNotBlank() && unknown.detail.isNotBlank() && unknown.actionLabel.isNotBlank())
        // 真去问系统：Robolectric / 缺实现的厂商下读不到状态也只能是 UNKNOWN，绝不能崩
        val summary = readSchoolLinksSummary(org.robolectric.RuntimeEnvironment.getApplication())
        assertEquals(SchoolLinksStatus.UNKNOWN, summary.status)
    }

    // ── 错误页文案 ──

    @Test fun onlyMainFrameFailuresOtherThanAbortedBecomeErrorPage() {
        assertNull(browserLoadErrorMessage(isMainFrame = false, errorCode = -2))
        assertNull(browserLoadErrorMessage(isMainFrame = false, errorCode = -105))
        assertNull(browserLoadErrorMessage(isMainFrame = true, errorCode = -3))
        listOf(-1, -2, -6, -7, -8, -9, -10, -11, -13, -14, -15, -20, -100, -101, -104, -105, -106, -107, -109, -118, -200, -299, -301, -302, -310).forEach { code ->
            val message = browserLoadErrorMessage(isMainFrame = true, errorCode = code)
            assertNotNull("错误码 $code 应有文案", message)
            assertTrue("错误码 $code 的文案应是中文说明：$message", message!!.startsWith("网页打不开"))
        }
        assertTrue(browserLoadErrorMessage(true, -105)!!.contains("找不到服务器"))
        assertTrue(browserLoadErrorMessage(true, -118)!!.contains("超时"))
        assertTrue(browserLoadErrorMessage(true, -102)!!.contains("连不上服务器"))
        assertTrue(browserLoadErrorMessage(true, -200)!!.contains("证书"))
    }

    // ── cookie 注入范围（#1056 安全） ──

    @Test fun genericBrowserOnlyInjectsCookiesForSchoolHostsAndVenue() {
        val domains = listOf("jwxt.xjtu.edu.cn", "JWXT.XJTU.EDU.CN", "xjtu.edu.cn", "202.117.17.144", "evil.example", "xjtu.edu.cn.evil.com", "notxjtu.edu.cn", "example.com", "", "  ")
        assertEquals(
            listOf("jwxt.xjtu.edu.cn", "xjtu.edu.cn", "202.117.17.144"),
            browserCookieDomains(domains, restrictToSchool = true),
        )
        // 插件页 / 受控站点不过滤（它们有自己的站点清单与登录流程）
        assertEquals(
            listOf("jwxt.xjtu.edu.cn", "xjtu.edu.cn", "202.117.17.144", "evil.example", "xjtu.edu.cn.evil.com", "notxjtu.edu.cn", "example.com"),
            browserCookieDomains(domains, restrictToSchool = false),
        )
    }

    @Test fun venueFlowIsOnlyTheOauthEntryToVenueIpOrTheVenueIpItself() {
        val oauth = "https://org.xjtu.edu.cn/openplatform/oauth/authorize?appId=1659&redirectUri=http://202.117.17.144:8080/web/cas/oauth2url.html"
        val pay = "http://202.117.17.144:8080/web/pay/show.html?id=1"
        assertTrue(isVenueBrowserFlow("org.xjtu.edu.cn", "202.117.17.144"))
        assertTrue(isVenueBrowserFlow("202.117.17.144", null))
        // 学校页面跳到场馆 IP 但起点不是学校域名：不算场馆流程
        assertFalse(isVenueBrowserFlow("evil.example", "202.117.17.144"))
        // 学校页面跳到别的地址：不算
        assertFalse(isVenueBrowserFlow("org.xjtu.edu.cn", "example.com"))
        assertFalse(isVenueBrowserFlow("example.com", null))
        assertFalse(isVenueBrowserFlow(null, null))
        assertNotNull(schoolLinkTarget(oauth))
        assertNull(schoolLinkTarget(pay))
    }
}
