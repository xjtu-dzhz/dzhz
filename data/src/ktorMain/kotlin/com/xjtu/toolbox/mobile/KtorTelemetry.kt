package com.xjtu.toolbox.mobile

import com.xjtu.toolbox.auth.ktorCampusPublicClient
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.plugin.PluginRepoUrlParser
import com.xjtu.toolbox.telemetry.TelemetryReporter
import com.xjtu.toolbox.telemetry.TelemetryStore
import com.xjtu.toolbox.telemetry.TelemetryTransport
import com.xjtu.toolbox.telemetry.TelemetryVersionInfo
import com.xjtu.toolbox.telemetry.telemetryAvailableFor
import com.xjtu.toolbox.telemetry.telemetryChannelFor
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 匿名统计的接收地址。 */
internal const val KTOR_TELEMETRY_ENDPOINT = "https://api.dzhz.top/telemetry"

private val guard = Any()
private var created: Pair<KtorMobilePlatform, TelemetryReporter>? = null

/** 公共的匿名统计接上这一端，整个 App 共用一份。没有给接收地址的端不可用，也不询问。 */
internal fun ktorTelemetry(platform: KtorMobilePlatform): TelemetryReporter = synchronizedBlock(guard) {
    created?.takeIf { it.first === platform }?.second ?: create(platform).also { created = platform to it }
}

private fun create(platform: KtorMobilePlatform): TelemetryReporter {
    val endpoint = platform.telemetryEndpoint?.trim()?.trimEnd('/')?.takeIf(PluginRepoUrlParser::isSafePublicHttpsUrl).orEmpty()
    return TelemetryReporter(
        store = TelemetryStore(keyValueStore(TelemetryStore.NAME)),
        transport = KtorTelemetryTransport(endpoint, platform.platformTag),
        version = TelemetryVersionInfo(
            versionName = platform.appVersion,
            versionCode = platform.appVersionCode,
            channel = telemetryChannelFor(platform.appDebug, platform.appPreview, devApp = false),
            platform = platform.platformTag,
        ),
        isAvailable = telemetryAvailableFor(platform.appDebug, platform.appPreview, endpoint),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )
}

private class KtorTelemetryTransport(private val base: String, private val platformTag: String) : TelemetryTransport {
    override suspend fun postEvents(json: String): Boolean = post("$base/v1/events", json)

    override suspend fun postForget(json: String): Boolean = post("$base/v1/forget", json)

    private suspend fun post(url: String, json: String): Boolean = try {
        ktorCampusPublicClient.post(url) {
            header("User-Agent", "dzhz-$platformTag-telemetry/1")
            contentType(ContentType.Application.Json)
            setBody(json)
        }.status.isSuccess()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}
