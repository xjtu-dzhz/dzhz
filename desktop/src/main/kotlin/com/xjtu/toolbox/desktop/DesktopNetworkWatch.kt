package com.xjtu.toolbox.desktop

import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 换网络后重新判断校内外：JVM 没有系统的网络变化通知，只能隔一会儿看一次本机地址。
 * 连续两次看到同一组新地址才算换好了；断网时先等着，连上以后再比。
 */
internal class DesktopNetworkWatch(
    private val addresses: () -> Set<String> = ::localAddresses,
    private val onChanged: () -> Unit,
) {
    private var known: Set<String>? = null
    private var pending: Set<String>? = null

    fun check() {
        val now = addresses()
        val before = known
        when {
            now.isEmpty() || now == before -> pending = null
            before == null -> known = now
            now == pending -> {
                known = now
                pending = null
                onChanged()
            }
            else -> pending = now
        }
    }

    suspend fun run() = withContext(Dispatchers.IO) {
        while (true) {
            check()
            delay(INTERVAL_MS)
        }
    }

    private companion object {
        const val INTERVAL_MS = 10_000L
    }
}

/** 正在用的网卡和它的 IPv4 地址。IPv6 的临时地址每天会自己换，不算换网络。 */
private fun localAddresses(): Set<String> = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { card -> card.inetAddresses.asSequence().filterIsInstance<Inet4Address>().map { "${card.name}/${it.hostAddress}" } }
        .toSet()
}.getOrDefault(emptySet())
