package com.xjtu.toolbox.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class XjtuDeepLinkTest {

    @Test
    fun `白名单里的 host 解析成路由`() {
        assertEquals(AppRoute.Schedule, XjtuDeepLink.parse("xjtu://schedule")?.route)
        assertEquals(AppRoute.JwappScore, XjtuDeepLink.parse("XJTU://grade?x=1")?.route)
        assertEquals(AppRoute.Lms(), XjtuDeepLink.parse("xjtu://lms")?.route)
        assertEquals(AppRoute.Inbox, XjtuDeepLink.parse("xjtu://inbox/")?.route)
    }

    @Test
    fun `agent 带预填 prompt，百分号按 UTF-8 解码`() {
        val t = XjtuDeepLink.parse("xjtu://agent?q=%E4%BD%A0%E5%A5%BD+%E5%B0%8F%E5%B2%B1")
        assertEquals(AppRoute.Agent, t?.route)
        assertEquals("你好 小岱", t?.prompt)
        assertNull(XjtuDeepLink.parse("xjtu://agent")?.prompt)
    }

    @Test
    fun `公告详情只认 id`() {
        assertEquals("n1", (XjtuDeepLink.parse("xjtu://notice_detail?id=n1")?.route as AppRoute.NoticeDetail).noticeId)
        assertNull(XjtuDeepLink.parse("xjtu://notice_detail"))
    }

    @Test
    fun `linkFor 生成的白名单路由都能原样解析回来`() {
        listOf(
            AppRoute.Schedule, AppRoute.EmptyRoom, AppRoute.CampusCard, AppRoute.PaymentCode,
            AppRoute.Notification, AppRoute.JwappScore, AppRoute.Library, AppRoute.Inbox,
            AppRoute.Community, AppRoute.Agent, AppRoute.Lms(),
        ).forEach { route ->
            val link = XjtuDeepLink.linkFor(route)
            assertNotNull(link, "白名单路由应当能生成深链：$route")
            assertEquals(route, XjtuDeepLink.parse(link)?.route, "深链要能还原成同一个路由：$link")
        }
        // 公告详情带参数：id 要转义后还原
        val detail = AppRoute.NoticeDetail(noticeId = "a b&c=d")
        val link = XjtuDeepLink.linkFor(detail)
        assertNotNull(link)
        assertEquals(detail, XjtuDeepLink.parse(link)?.route)

        // 带课次参数的学堂路由不生成：parse 还原不了，生成出来只会悄悄丢掉目标
        assertNull(XjtuDeepLink.linkFor(AppRoute.Lms(courseId = 42, activityId = 7)))
    }

    @Test
    fun `不在白名单、别的 scheme、带控制字符或过长的一律拒绝`() {
        listOf(
            "xjtu://unknown", "https://schedule", "file:///etc/passwd", "javascript:alert(1)", "xjtu://",
            "xjtu://user@schedule", "xjtu://schedule:80", "xjtu://sched\u0000ule", "xjtu://agent?q=" + "a".repeat(3000),
            "", "xjtu:schedule",
        ).forEach { assertNull(XjtuDeepLink.parse(it), "应当拒绝：$it") }
        // 首尾空白先 trim 再解析：从剪贴板里带进来的换行不算控制字符
        assertEquals(AppRoute.Schedule, XjtuDeepLink.parse("xjtu://schedule\n")?.route)
    }
}
