package com.xjtu.toolbox.ios

import com.xjtu.toolbox.core.net.ApiMode
import com.xjtu.toolbox.core.net.createToolboxClient
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeIntOrNull
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/*
 * iOS 骨架的后端：serve 模式。学校的登录与取数都在开发机上跑的 `:server` 里（`docs/api-contract.md`），
 * 本端只连它，不碰校园凭据。写法照 `:web` 的 `WebServeSession` / `toolboxWebClient`，区别只在
 * iOS 没有同源反代：服务器地址由用户填，所有 `Campus*Api` 的基址都取 [IosServeConfig.baseUrl]。
 */

/** 本端只认 serve 契约。 */
internal val IOS_API_MODE = ApiMode.SERVE

/**
 * 服务器地址与访问令牌（`:server` 启动横幅里打印的那一行）。
 * 令牌目前存在普通键值存储里，骨架之后改存钥匙串。
 */
internal object IosServeConfig {
    private val store by lazy { keyValueStore(STORE_NAME) }

    /** 形如 `http://MacBook.local:8123`；末尾不带斜杠。空串 = 还没填。 */
    var baseUrl: String
        get() = store.getString(KEY_BASE_URL).orEmpty()
        set(value) = store.putString(KEY_BASE_URL, normalizeBaseUrl(value))

    var token: String?
        get() = store.getString(KEY_TOKEN)?.takeIf { it.isNotBlank() }
        set(value) = store.putString(KEY_TOKEN, value?.trim()?.takeIf { it.isNotEmpty() })

    val configured: Boolean get() = baseUrl.isNotBlank() && token != null

    /**
     * 拼接口地址用的基址。主界面不拦登录，没填服务器也能进各屏；空基址会拼出没有主机的 `/api/...`，
     * Ktor 抛的是地址解析异常而不是网络错误，页面未必接得住（K/N 上没接住的协程异常直接闪退）。
     * 所以没填时换成本机一个必然「连接被拒」的端口，走与服务器宕机相同的网络错误分支。
     */
    val apiBase: String get() = baseUrl.ifBlank { UNCONFIGURED_BASE }

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://$trimmed"
    }

    private const val UNCONFIGURED_BASE = "http://127.0.0.1:9"
    private const val STORE_NAME = "ios_serve"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_TOKEN = "token"
}

/** 业务接口回 401（会话过期或 `:server` 那边退出了）时通知外壳回登录页；会话与探活接口自己处理 401。 */
internal object IosAuthEvents {
    var onUnauthorized: (() -> Unit)? = null
}

/** 全进程一份客户端：每一发请求现读令牌（换令牌不用重建客户端）。 */
internal val iosServeClient: HttpClient by lazy {
    createToolboxClient().config {
        defaultRequest {
            IosServeConfig.token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        }
        HttpResponseValidator {
            validateResponse { response ->
                val path = response.call.request.url.encodedPath
                if (response.status == HttpStatusCode.Unauthorized && isSessionGuardedPath(path)) {
                    IosAuthEvents.onUnauthorized?.invoke()
                }
            }
        }
    }
}

internal fun isSessionGuardedPath(path: String): Boolean =
    path.startsWith("/api/") && !path.startsWith("/api/session") && path != "/api/status"

/** 对 `:server` 的会话（`docs/api-contract.md`「会话」）。逐条照 `WebServeSession`。 */
internal class IosServeSession(private val client: HttpClient = iosServeClient) {

    private val base: String get() = IosServeConfig.apiBase

    /** `GET /api/session`：服务端进程里有没有校园会话。令牌不对时这里失败（被闸门 401）。 */
    suspend fun sessionState(): Result<Boolean> =
        call { method = HttpMethod.Get; url("$base/api/session") }
            .map { it["authenticated"].safeBoolean() }

    /** `POST /api/session/login`：等短信验证码时会挂很久（服务端最长 150 秒），MFA 要并发轮询。 */
    suspend fun login(username: String, password: String): Result<Unit> =
        call {
            method = HttpMethod.Post
            url("$base/api/session/login")
            contentType(ContentType.Application.Json)
            setBody(LoginBody(username, password))
        }.map { }

    /** `POST /api/session/logout`：服务端那一侧凭据、cookie、站点快照一起删。幂等。 */
    suspend fun logout(): Result<Unit> =
        call { method = HttpMethod.Post; url("$base/api/session/logout") }.map { }

    /** `GET /api/session/mfa`：挂起的那条短信询问（轮询，不是 SSE）。 */
    suspend fun mfa(): Result<IosMfaState> =
        call { method = HttpMethod.Get; url("$base/api/session/mfa") }.map { mfaStateOf(it) }

    suspend fun submitMfa(code: String): Result<IosMfaState> = call {
        method = HttpMethod.Post
        url("$base/api/session/mfa")
        contentType(ContentType.Application.Json)
        setBody(MfaSubmitBody(code = code))
    }.map { mfaStateOf(it) }

    /** 取消：那一发登录随后以 4xx 收尾。 */
    suspend fun cancelMfa(): Result<IosMfaState> = call {
        method = HttpMethod.Post
        url("$base/api/session/mfa")
        contentType(ContentType.Application.Json)
        setBody(MfaSubmitBody(cancel = true))
    }.map { mfaStateOf(it) }

    private fun mfaStateOf(data: JsonObject) = IosMfaState(
        pending = data["pending"].safeBoolean(),
        siteName = data["siteName"].safeString().trim().takeIf { it.isNotEmpty() },
        rejections = data["rejections"].safeIntOrNull(),
        attemptsLeft = data["attemptsLeft"].safeIntOrNull(),
    )

    /** 一次 `/api/session*` 调用：读契约的信封 `{code, data, message}`。 */
    private suspend fun call(block: HttpRequestBuilder.() -> Unit): Result<JsonObject> = try {
        if (base.isBlank()) error("还没有填写服务器地址")
        val response = client.request(block)
        val text = response.bodyAsText()
        val envelope = AppJson.parseToJsonElement(text) as? JsonObject
            ?: error("服务器返回的不是 JSON（HTTP ${response.status.value}）")
        if (envelope["code"].safeString().trim().toIntOrNull() != 0) {
            error(envelope["message"].safeString().trim().ifBlank { "服务器返回 HTTP ${response.status.value}" })
        }
        Result.success(envelope["data"] as? JsonObject ?: JsonObject(emptyMap()))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
}

/** `/api/session/mfa` 的 `data`。 */
internal data class IosMfaState(
    val pending: Boolean,
    val siteName: String? = null,
    val rejections: Int? = null,
    val attemptsLeft: Int? = null,
)

@Serializable
private data class LoginBody(val username: String, val password: String)

@Serializable
private data class MfaSubmitBody(val code: String? = null, val cancel: Boolean = false)
