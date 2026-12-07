package com.xjtu.toolbox.auth

import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.util.redactUrl
import com.xjtu.toolbox.util.safeParseJsonObject
import com.xjtu.toolbox.util.safeString
import com.xjtu.toolbox.webvpn.WebVpnUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 新思源（思源学堂 2.0，`lms-new.xjtu.edu.cn`）登录，见 #825。
 *
 * 后端和旧站同一套 `/api/` 接口，只有登录不同：identity1 Keycloak 的 PKCE 授权码流程（client `lms-web`）
 * → 统一认证 → 回调 `/auth/callback?code=…` → 拿 code 换 `access_token` → `POST /next/api/login`
 * 换学堂会话。会话在响应头 `x-session-id`，它的值就是 `session` cookie 的值。
 */
class LmsNewLogin(
    session: OkHttpClient? = null,
    visitorId: String? = null,
    cachedRsaKey: String? = null,
    private val pkce: Pkce = Pkce.create(),
) : XJTULogin(
    loginUrl = pkce.authorizeUrl(),
    existingClient = session,
    visitorId = visitorId,
    cachedRsaKey = cachedRsaKey,
) {
    /** 一次登录用的 PKCE 参数；每次 [LmsNewSession.createLogin] 新建一份。 */
    class Pkce(val verifier: String, val state: String) {
        val challenge: String = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        fun authorizeUrl(): String = AUTH_URL.toHttpUrl().newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("scope", "openid")
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .build().toString()

        companion object {
            private val random = SecureRandom()
            private fun randomToken(bytes: Int) = b64(ByteArray(bytes).also(random::nextBytes))
            private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            fun create() = Pkce(verifier = randomToken(32), state = randomToken(16))
        }
    }

    override fun postLogin(response: Response) {
        val raw = response.request.url.toString()
        val url = (WebVpnUtil.getOriginalUrl(raw) ?: raw).toHttpUrlOrNull()
        Log.d(TAG, "postLogin: finalUrl=${raw.redactUrl()}")
        // 新站按语言把 /auth/callback 再重定向到 /en/auth/callback 之类，只认路径结尾
        val code = url?.takeIf { it.host == HOST && it.encodedPath.endsWith(CALLBACK_PATH) }?.queryParameter("code")
            ?: throw RuntimeException("登录失败：新思源没有返回授权码")
        if (url.queryParameter("state") != pkce.state) throw RuntimeException("登录失败：新思源授权状态不一致")

        val tokenForm = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("client_id", CLIENT_ID)
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", pkce.verifier)
            .build()
        val accessToken = client.newCall(Request.Builder().url(TOKEN_URL).post(tokenForm).build()).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw RuntimeException("登录失败：新思源换取令牌失败（HTTP ${r.code}）")
            body.safeParseJsonObject().get("access_token").safeString().ifBlank { null }
        } ?: throw RuntimeException("登录失败：新思源没有返回令牌")

        val loginBody = buildJsonObject { put("access_token", accessToken) }.toString()
            .toRequestBody("application/json".toMediaType())
        val sessionId = client.newCall(
            Request.Builder().url("$BASE_URL/next/api/login").post(loginBody)
                .header("Accept", "application/json")
                .header("Referer", "$BASE_URL/")
                .build()
        ).execute().use { r ->
            if (!r.isSuccessful) throw RuntimeException("登录失败：新思源会话建立失败（HTTP ${r.code}）")
            r.header(SESSION_HEADER)?.takeIf { it.isNotBlank() }
        } ?: throw RuntimeException("登录失败：新思源没有返回会话")

        // 响应头里的会话即 `session` cookie；之后的 `/api/` 接口 照旧带 cookie，轮换也由 cookie 跟着走
        val base = BASE_URL.toHttpUrl()
        client.cookieJar.saveFromResponse(
            base,
            listOf(Cookie.Builder().hostOnlyDomain(HOST).path("/").name("session").value(sessionId).secure().httpOnly().build()),
        )
        Log.d(TAG, "postLogin: session established")
    }

    companion object {
        private const val TAG = "LmsNewLogin"
        const val HOST = "lms-new.xjtu.edu.cn"
        const val BASE_URL = "https://$HOST"
        const val CLIENT_ID = "lms-web"
        private const val CALLBACK_PATH = "/auth/callback"
        const val REDIRECT_URI = "$BASE_URL$CALLBACK_PATH"
        private const val OIDC = "https://identity1.xjtu.edu.cn/auth/realms/xjtu/protocol/openid-connect"
        const val AUTH_URL = "$OIDC/auth"
        const val TOKEN_URL = "$OIDC/token"
        const val SESSION_HEADER = "x-session-id"
    }
}

/** 新思源（`lms-new.xjtu.edu.cn`）的站点会话；与旧站 [LmsSession] 并存，互不影响。 */
class LmsNewSession : CasSiteSession(SITE_KEY, "新思源", mustUseWebVpn = false) {

    override fun createLogin(client: OkHttpClient, visitorId: String?, cachedRsaKey: String?): XJTULogin =
        LmsNewLogin(session = client, visitorId = visitorId, cachedRsaKey = cachedRsaKey)

    /**
     * 打开学堂网页（`lms-h5` 的作业提交页）之前调一次，道理同 [LmsSession.ensureWebSso]：网页免密靠统一认证的 TGC
     * 和 identity1 的会话 cookie，学堂会话却比它们活得久。探一次授权入口：直接带着授权码回到新站 = 两者都还活着；
     * 停在统一认证页 = 过期了，完整重登一次把它们补新。探活网络出错时不硬登，交给网页自己处理。
     */
    @Throws(IOException::class)
    suspend fun ensureWebSso(username: String, password: String) {
        ensureLogin(username, password, userInitiated = true)
        if (withContext(Dispatchers.IO) { webSsoAlive() }) return
        Log.d(TAG, "web SSO expired, re-login")
        ensureLogin(username, password, force = true, userInitiated = true)
    }

    private fun webSsoAlive(): Boolean = try {
        client.newCall(Request.Builder().url(LmsNewLogin.Pkce.create().authorizeUrl()).get().build()).execute().use { resp ->
            resp.request.url.host == LmsNewLogin.HOST
        }
    } catch (e: IOException) {
        Log.w(TAG, "web SSO probe failed: ${e.message}")
        true
    }

    override fun isAuthFailureResponse(response: Response, bodyPreview: String?): Boolean {
        // 与旧站同一后端：活动结束后的附件 403 + 「没有权限」是业务拒绝，不是掉登录
        if (response.code == 403 && bodyPreview?.contains("没有权限") == true) return false
        if (response.code == 401 || XJTULogin.isCasLoginUrl(response.request.url)) return true
        if (bodyPreview != null) return XJTULogin.isAuthFailureResponse(bodyPreview)
        return false
    }

    companion object {
        const val SITE_KEY = "lms_new"
        private const val TAG = "LmsNewSession"
    }
}
