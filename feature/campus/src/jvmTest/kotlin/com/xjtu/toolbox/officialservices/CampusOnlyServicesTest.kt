package com.xjtu.toolbox.officialservices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusOnlyServicesTest {
    private val home = "https://superapp.xjtu.edu.cn/#/pages/tab/index/index"
    private val seats = "http://rg.lib.xjtu.edu.cn:8086/seat/"
    private val oauth = "https://org.xjtu.edu.cn/openplatform/oauth/authorize"
    private var offCampus = true

    private fun service(url: String, campusOnly: Boolean, children: List<OfficialServiceEntry> = emptyList()) =
        OfficialServiceEntry(id = url, name = url, url = url, campusOnly = campusOnly, children = children)

    private val services = CampusOnlyServices(
        listOf(
            OfficialServiceGroup(
                "全部",
                listOf(
                    service(seats, campusOnly = true),
                    service("$oauth?appId=1&state=a b", campusOnly = true),
                    service("$oauth?appId=2", campusOnly = false),
                    service("", campusOnly = false, children = listOf(service("https://health.xjtu.edu.cn/home#/book", campusOnly = true))),
                ),
            ),
        ),
    ) { offCampus }

    private fun open(url: String, from: String? = home) = services.gatewayUrl(from, url) { "vpn:$it" }

    @Test fun campusOnlyServicesOpenThroughTheGatewayOffCampus() {
        assertEquals("vpn:$seats", open(seats))
        assertEquals("专区里的服务同样处理", "vpn:https://health.xjtu.edu.cn/home#/book", open("https://health.xjtu.edu.cn/home#/book"))
    }

    @Test fun addressesRewrittenByThePageAreStillRecognised() {
        val withToken = "http://rg.lib.xjtu.edu.cn:8086/seat?idToken=t&superappKey=idToken"
        assertEquals("vpn:$withToken", open(withToken))
        val throughCas = "https://login.xjtu.edu.cn/cas/login?service=http%3A%2F%2Frg.lib.xjtu.edu.cn%3A8086%2Fseat%2F&idToken=t"
        assertEquals("登录后会跳回校内地址，要直接去网关上的服务", "vpn:$seats", open(throughCas))
        assertEquals("vpn:$oauth?state=a%20b&appId=1", open("$oauth?state=a%20b&appId=1"))
        val routed = "https://health.xjtu.edu.cn/home#/book?idToken=t&superappKey=idToken"
        assertEquals("没有 ? 时令牌补在 # 后面", "vpn:$routed", open(routed))
        assertNull("同一页面的其他路由", open("https://health.xjtu.edu.cn/home#/report?idToken=t"))
    }

    @Test fun spellingDifferencesDoNotMatter() {
        val listed = CampusOnlyServices(
            listOf(OfficialServiceGroup("全部", listOf(service("http://RG.lib.xjtu.edu.cn:80/座位/", campusOnly = true)))),
        ) { true }
        val opened = "http://rg.lib.xjtu.edu.cn/%E5%BA%A7%E4%BD%8D/"
        assertEquals("vpn:$opened", listed.gatewayUrl(home, opened) { "vpn:$it" })
    }

    @Test fun everythingElseOpensDirectly() {
        assertNull("同一地址上的其他服务", open("$oauth?appId=2"))
        assertNull(open("https://health.xjtu.edu.cn/home#/report"))
        assertNull(open("https://login.xjtu.edu.cn/cas/login?service=https%3A%2F%2Fywtb.xjtu.edu.cn%2F"))
        assertNull("只管移动交大打开的", open(seats, from = "https://superapp.xjtu.edu.cn.example.org/"))
        assertNull(open(seats, from = null))
        offCampus = false
        assertNull("回到校内就直连", open(seats))
    }

    @Test fun conversionFailureKeepsTheOriginalNavigation() {
        assertNull(services.gatewayUrl(home, seats) { error("无法转换") })
    }

    @Test fun nothingIsPatchedWithoutAKnownCampusOnlyService() {
        assertFalse(services.isEmpty)
        assertTrue(CampusOnlyServices(listOf(OfficialServiceGroup("全部", listOf(service(seats, campusOnly = false))))) { true }.isEmpty)
    }
}
