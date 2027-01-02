// l10n-ignore-file
package com.xjtu.toolbox.notification

import com.xjtu.toolbox.network.HttpClients
import com.xjtu.toolbox.platform.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.brotli.BrotliInterceptor
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "XjtuSiteFetcher"

/** 域名级别失败缓存：记录 DNS/连接超时失败的域名及失败时间戳，避免重复尝试 */
private val failedDomains = ConcurrentHashMap<String, Long>()
private const val DOMAIN_FAILURE_TTL_MS = 5 * 60 * 1000L // 5 分钟内不重试失败域名

internal fun isDomainFailed(domain: String): Boolean {
    val failedAt = failedDomains[domain] ?: return false
    if (System.currentTimeMillis() - failedAt > DOMAIN_FAILURE_TTL_MS) {
        failedDomains.remove(domain)
        return false
    }
    return true
}

/** 重试前调用：刚记下的失败不算数，重新连一次。 */
internal fun forgetDomainFailure(domain: String) {
    failedDomains.remove(domain)
}

private fun markDomainFailed(domain: String) {
    failedDomains[domain] = System.currentTimeMillis()
}

/** GET 一次目标页，带上已缓存的 client_id。404/5xx 抛异常，DNS/超时标记域名失败。 */
private fun getPage(client: OkHttpClient, url: String, domain: String): String {
    val reqBuilder = Request.Builder()
        .url(url)
        .header("User-Agent", NOTICE_USER_AGENT)
    SiteClientIds.cookie(domain)?.let { reqBuilder.header("Cookie", it) }

    val response = try {
        client.newCall(reqBuilder.build()).execute()
    } catch (e: Exception) {
        if (e is java.net.UnknownHostException || e is java.net.SocketTimeoutException ||
            e is java.net.ConnectException) {
            markDomainFailed(domain)
        }
        throw e
    }
    response.use {
        if (it.code == 404 || it.code >= 500) {
            throw IOException("HTTP ${it.code} for $url")
        }
        return it.body.string()
    }
}

/** 提交一次动态挑战，返回响应正文。 */
private fun submitChallenge(client: OkHttpClient, endpoint: String, body: String, referer: String): String? {
    val req = Request.Builder()
        .url(endpoint)
        .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        .header("User-Agent", NOTICE_USER_AGENT)
        .header("Referer", referer)
        .header("X-Requested-With", "XMLHttpRequest")
        .build()
    return client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) {
            Log.w(TAG, "challenge HTTP ${resp.code} for $referer")
            return null
        }
        resp.body.string()
    }
}

/** 取站群里的一个页面，必要时过人机验证，见 [fetchThroughChallenge]。 */
internal fun fetchSitePage(client: OkHttpClient, url: String): String {
    val domain = URI(url).host
    if (isDomainFailed(domain)) {
        throw java.net.UnknownHostException("Domain $domain is cached as failed")
    }
    return fetchThroughChallenge(
        url,
        get = { getPage(client, url, domain) },
        submit = { endpoint, body -> submitChallenge(client, endpoint, body, url) },
    )
}

/** 全进程一份，见 [HttpClients]。后台通知检查每轮都会 new 一个 NotificationApi。 */
internal val siteClient: OkHttpClient by lazy {
    HttpClients.base.newBuilder()
        .addInterceptor(BrotliInterceptor)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
}

/**
 * 学校站群（博达 CMS）上的非通知页面也挂着同一套人机验证，例如教务处校历页。
 * 复用这里的挑战求解和按域名缓存的 client_id，别在别处再实现一遍。
 *
 * public：`:app` 的 `SchoolCalendarImageApi` 在用它。
 */
object XjtuSiteFetcher {
    fun page(url: String): String = fetchSitePage(siteClient, url)

    /** 下载站内文件（图片等）。先取过 [page] 的话会带上已通过验证的 client_id。 */
    fun bytes(url: String, referer: String? = null): ByteArray {
        val domain = URI(url).host
        val builder = Request.Builder().url(url).header("User-Agent", NOTICE_USER_AGENT)
        referer?.let { builder.header("Referer", it) }
        SiteClientIds.cookie(domain)?.let { builder.header("Cookie", it) }
        siteClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for $url")
            return resp.body.bytes()
        }
    }
}
