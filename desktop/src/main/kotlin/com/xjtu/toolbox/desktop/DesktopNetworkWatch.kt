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
    /** 上一次没判出来（连着网却上不去），隔一会儿要再判。 */
    private val undecided: () -> Boolean = { false },
    private val onChanged: () -> Unit,
) {
    private var known: Set<String>? = null
    private var pending: Set<String>? = null
    private var waited = 0

    fun check(now: Set<String> = addresses()) {
        val before = known
        when {
            now.isEmpty() -> pending = null
            now == before -> {
                pending = null
                waited = if (undecided()) waited + 1 else 0
                if (waited >= RETRY_ROUNDS) report(now)
            }
            before == null -> known = now
            now == pending -> report(now)
            else -> pending = now
        }
    }

    private fun report(now: Set<String>) {
        known = now
        pending = null
        waited = 0
        onChanged()
    }

    /** 只有读网卡在 IO 线程，判断和回调留在调用方的线程。 */
    suspend fun run() {
        while (true) {
            check(withContext(Dispatchers.IO) { addresses() })
            delay(INTERVAL_MS)
        }
    }

    private companion object {
        const val INTERVAL_MS = 10_000L
        const val RETRY_ROUNDS = 3
    }
}

/** 正在用的网卡和它的 IPv4 地址。IPv6 的临时地址每天会自己换，不算换网络。 */
private fun localAddresses(): Set<String> = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { card -> card.inetAddresses.asSequence().filterIsInstance<Inet4Address>().map { "${card.name}/${it.hostAddress}" } }
        .toSet()
}.getOrDefault(emptySet())
