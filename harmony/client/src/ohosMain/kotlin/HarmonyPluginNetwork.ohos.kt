@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.plugin.PluginRepoUrlParser
import io.ktor.http.Url
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import platform.posix.AF_INET
import platform.posix.AF_INET6
import platform.posix.addrinfo
import platform.posix.freeaddrinfo
import platform.posix.getaddrinfo
import platform.posix.sockaddr_in
import platform.posix.sockaddr_in6

/**
 * DNS/IP pre-flight SSRF check mirroring `IosPluginNetwork.kt`.
 *
 * Rejects non-HTTPS URLs, blank hosts, unresolvable hosts, and any resolved IPv4, IPv6, or
 * IPv4-mapped private/loopback/link-local/metadata/multicast/unspecified address.
 */
internal suspend fun checkedHarmonyPluginUrl(
    raw: String,
    resolve: suspend (String) -> Boolean = ::resolvesOnlyToPublicHarmonyAddresses,
): String {
    val url = try {
        Url(raw)
    } catch (_: IllegalArgumentException) {
        throw IOException("插件请求地址不合法")
    }
    if (url.protocol.name != "https" || url.host.isBlank() || !resolve(url.host)) {
        throw IOException("插件请求地址不安全或无法解析")
    }
    return raw
}

private suspend fun resolvesOnlyToPublicHarmonyAddresses(host: String): Boolean =
    withTimeoutOrNull(10_000L) {
        withContext(Dispatchers.IO) {
            checkHarmonyPluginAddresses(host)
        }
    } ?: false

internal fun checkHarmonyPluginAddresses(host: String): Boolean = memScoped {
    val result = alloc<CPointerVar<addrinfo>>()
    result.value = null
    if (getaddrinfo(host, null, null, result.ptr) != 0) return@memScoped false
    val head = result.value ?: return@memScoped false
    try {
        var entry = result.value
        while (entry != null) {
            val info = entry.pointed
            val address = info.ai_addr ?: return@memScoped false
            val bytes = when (info.ai_family) {
                AF_INET -> {
                    if (info.ai_addrlen.toLong() < sizeOf<sockaddr_in>()) return@memScoped false
                    address.reinterpret<sockaddr_in>().pointed.sin_addr.ptr.reinterpret<ByteVar>().readBytes(4)
                }
                AF_INET6 -> {
                    if (info.ai_addrlen.toLong() < sizeOf<sockaddr_in6>()) return@memScoped false
                    address.reinterpret<sockaddr_in6>().pointed.sin6_addr.ptr.reinterpret<ByteVar>().readBytes(16)
                }
                else -> return@memScoped false
            }
            if (!PluginRepoUrlParser.isPublicAddress(bytes)) return@memScoped false
            entry = info.ai_next
        }
        true
    } finally {
        freeaddrinfo(head)
    }
}
