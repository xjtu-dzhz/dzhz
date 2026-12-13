package com.xjtu.toolbox.auth

import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.platform.elapsedRealtimeMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/** 一网通办（ywtb.xjtu.edu.cn）：消息收纳那四路（消息 / 事务中心 / 预约 / 校车）共用的站点，它们只认这里换来的 `x-id-token`。 */
class YwtbSession : CasSiteSession(SITE_KEY, "一网通办", mustUseWebVpn = false) {
    override fun createLogin(client: OkHttpClient, visitorId: String?, cachedRsaKey: String?): XJTULogin =
        YwtbLogin(session = client, visitorId = visitorId, cachedRsaKey = cachedRsaKey)

    override fun onLoginSuccess(login: XJTULogin) {
        (login as? YwtbLogin)?.idToken?.takeIf { it.isNotEmpty() }?.let {
            localToken["id_token"] = it
            manager?.onYwtbToken?.invoke(it)
        }
        // 刚走完统一认证（交密码或免密都算）：TGC 此刻一定有效，[ensureWebSso] 这一轮不用再探
        webSsoCheckedAt = elapsedRealtimeMs()
    }

    /** 上次确认统一认证登录态（TGC）有效的时刻；0 = 没确认过。 */
    @Volatile private var webSsoCheckedAt = 0L

    /**
     * 打开「官方服务」页时：把统一认证的登录态（TGC）补到可用，内置浏览器注进去才能免密进各项服务。
     *
     * 一网通办会话多半是从快照恢复的，根本不经过统一认证——它能用不代表 TGC 还活着
     * （与 [LmsSession.ensureWebSso] 同一个坑，#454）。所以探一次 [YwtbLogin.YWTB_LOGIN_URL]：
     * 带票回到一网通办 = TGC 有效（顺带续期）；停在统一认证页 = 过期，用存下的密码前台登一次（可能弹短信）。
     *
     * - [WEB_SSO_TTL_MS] 内确认过就不再探；网络出错不硬登，交给网页自己处理。
     * - 探活排在本 backend 的登录闸门后面：同一份统一认证会话上并发走免密跳转会互相串线（实测）。
     */
    @Throws(IOException::class)
    suspend fun ensureWebSso(username: String, password: String, accountEpoch: Long? = null) {
        val checkedAt = webSsoCheckedAt
        if (checkedAt > 0L && elapsedRealtimeMs() - checkedAt in 0 until WEB_SSO_TTL_MS) return
        val gate = backend?.loginGate ?: return
        val alive = gate.withLock(foreground = true) { withContext(Dispatchers.IO) { webSsoAlive() } }
        if (alive) {
            webSsoCheckedAt = elapsedRealtimeMs()
            return
        }
        Log.d(TAG, "web SSO expired, re-login")
        // 成功时 onLoginSuccess 记下确认时刻
        ensureLogin(username, password, force = true, userInitiated = true, accountEpoch = accountEpoch)
    }

    private fun webSsoAlive(): Boolean = try {
        client.newCall(Request.Builder().url(YwtbLogin.YWTB_LOGIN_URL).get().build()).execute().use { resp ->
            XJTULogin.casPath(resp.request.url) == null
        }
    } catch (e: IOException) {
        Log.w(TAG, "web SSO probe failed: ${e.message}")
        true
    }

    override fun decorateRequest(builder: Request.Builder): Request.Builder {
        localToken["id_token"]?.let { builder.header("x-id-token", it) }
        return builder
    }

    override fun isAuthFailureResponse(response: Response, bodyPreview: String?): Boolean {
        if (super.isAuthFailureResponse(response, bodyPreview)) return true
        val body = bodyPreview ?: return false
        // portal-api 的 token 失效回 `"code":-1001,"message":"无效 token"`
        return """"code"\s*:\s*(401|-1001)\b""".toRegex().containsMatchIn(body) ||
            body.contains("未登录") || body.contains("登录过期")
    }

    companion object {
        const val SITE_KEY = "ywtb"
        private const val TAG = "YwtbSession"
        /** 确认过 TGC 有效后多久内不再探（与站点会话的探活窗口同为 5 分钟）。 */
        private const val WEB_SSO_TTL_MS = 5 * 60_000L
    }
}
