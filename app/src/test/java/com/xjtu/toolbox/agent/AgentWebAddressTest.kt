package com.xjtu.toolbox.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

class AgentWebAddressTest {

    private fun ip(s: String) = InetAddress.getByName(s)

    @Test
    fun blocksPrivateAndSpecialRanges() {
        listOf(
            "127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.1",
            "169.254.1.1", "0.0.0.0", "100.64.0.1", "224.0.0.1",
            "::1", "fe80::1", "fd00::1", "::ffff:127.0.0.1", "::ffff:192.168.0.1",
        ).forEach { assertTrue(it, PublicNetwork.isNonPublicAddress(ip(it))) }
    }

    @Test
    fun allowsPublicAddresses() {
        listOf("202.117.0.20", "8.8.8.8", "172.32.0.1", "100.128.0.1", "2001:4860:4860::8888")
            .forEach { assertFalse(it, PublicNetwork.isNonPublicAddress(ip(it))) }
    }

    @Test
    fun urlPrecheckCatchesLiteralsButLeavesDomainsToSocketGuard() {
        assertTrue(PublicNetwork.isBlockedHost("localhost"))
        assertTrue(PublicNetwork.isBlockedHost("127.0.0.1"))
        assertTrue(PublicNetwork.isBlockedHost("[::1]"))
        assertTrue(PublicNetwork.isBlockedHost("[::ffff:10.0.0.1]"))
        assertFalse(PublicNetwork.isBlockedHost("example.com"))
        assertFalse(PublicNetwork.isBlockedHost("8.8.8.8"))
    }

    @Test(expected = java.io.IOException::class)
    fun socketGuardRefusesLoopbackBeforeConnecting() {
        PublicNetwork.publicOnlySocketFactory.createSocket().use {
            it.connect(InetSocketAddress(ip("127.0.0.1"), 9), 1000)
        }
    }

    @Test
    fun publicNetworkPolicyKeepsSystemProxyAndSocketGuard() {
        val client = PublicNetwork.applyPublicNetworkPolicy(okhttp3.OkHttpClient.Builder()).build()

        // 不强制直连：开着代理的人要靠它访问外网搜索引擎
        assertNull(client.proxy)
        assertSame(PublicNetwork.publicOnlySocketFactory, client.socketFactory)
    }

    @Test
    fun fakeIpRangeUsedByVpnTunModeIsAllowed() {
        // Clash/Surge 的 fake-ip 把所有域名解析到 198.18.0.0/15
        assertFalse(PublicNetwork.isNonPublicAddress(ip("198.18.0.5")))
        assertFalse(PublicNetwork.isNonPublicAddress(ip("198.19.255.1")))
    }

    @Test
    fun onlyTheConfiguredSystemProxyIsExemptFromTheLoopbackBlock() {
        val selector = object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> =
                listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 7890)))
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
        }
        assertTrue(PublicNetwork.isSystemProxyEndpoint(InetSocketAddress(ip("127.0.0.1"), 7890), selector))
        assertFalse(PublicNetwork.isSystemProxyEndpoint(InetSocketAddress(ip("127.0.0.1"), 8080), selector))
        assertFalse(PublicNetwork.isSystemProxyEndpoint(InetSocketAddress(ip("192.168.1.1"), 7890), selector))
        assertFalse(PublicNetwork.isSystemProxyEndpoint(InetSocketAddress(ip("127.0.0.1"), 7890), null))
    }
}
