package com.xjtu.toolbox.telemetry

import android.content.Context
import com.xjtu.toolbox.BuildConfig
import com.xjtu.toolbox.data.CredentialStore
import com.xjtu.toolbox.platform.keyValueStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 安卓接上公共的匿名统计（[TelemetryReporter]）。每种渠道都必须用户明确同意后才启用。 */
object TelemetryRecorder {
    private var reporter: TelemetryReporter? = null

    /** 只有普通本地 debug 包被排除。 */
    val isAvailable: Boolean
        get() = telemetryAvailableFor(
            debug = BuildConfig.DEBUG,
            preview = BuildConfig.IS_PREVIEW,
            baseUrl = BuildConfig.TELEMETRY_BASE_URL,
        )

    val isEnabled: Boolean get() = reporter?.isEnabled == true

    fun needsConsent(): Boolean = reporter?.needsConsent ?: isAvailable

    /** 在 XjtuApp.onCreate 中、AppForeground.install 之前调用一次，要早于主界面把上次运行的版本改成当前版本。 */
    fun install(context: Context, applicationScope: CoroutineScope) {
        if (reporter != null) return
        val store = TelemetryStore(keyValueStore(TelemetryStore.NAME))
        // 换手机恢复备份会带来旧手机上次运行的版本，在这台上没更新过的不算
        val installed = context.packageManager.getPackageInfo(context.packageName, 0)
        if (isAvailable && installed.lastUpdateTime != installed.firstInstallTime) {
            store.notePreviousVersion(CredentialStore(context).lastRunVersion, BuildConfig.VERSION_NAME)
        }
        reporter = TelemetryReporter(
            store = store,
            transport = OkHttpTelemetryTransport(BuildConfig.TELEMETRY_BASE_URL),
            version = TelemetryVersionInfo(
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                channel = telemetryChannelFor(
                    debug = BuildConfig.DEBUG,
                    preview = BuildConfig.IS_PREVIEW,
                    devApp = BuildConfig.IS_DEV_APP,
                ),
                platform = "android",
            ),
            isAvailable = isAvailable,
            scope = applicationScope,
        )
    }

    fun setEnabled(enabled: Boolean) {
        reporter?.setEnabled(enabled)
    }

    fun onAppForeground() {
        reporter?.onForeground()
    }
}

/** 只走 HTTPS JSON POST，短超时，不带 cookie、账号或任何第三方请求头。 */
private class OkHttpTelemetryTransport(baseUrl: String) : TelemetryTransport {
    private val base = baseUrl.trim().trimEnd('/')
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    override suspend fun postEvents(json: String): Boolean = post("$base/v1/events", json)

    override suspend fun postForget(json: String): Boolean = post("$base/v1/forget", json)

    private suspend fun post(url: String, json: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "dzhz-android-telemetry/1")
                .post(json.toRequestBody(jsonType))
                .build()
            client.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }
}
