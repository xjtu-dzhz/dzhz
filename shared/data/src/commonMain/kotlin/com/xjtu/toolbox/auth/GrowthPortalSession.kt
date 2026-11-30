package com.xjtu.toolbox.auth

import com.xjtu.toolbox.growth.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import java.io.IOException

/** The portal has its own session; a successful CAS callback must also expose a student profile. */
class GrowthPortalSession : CasSiteSession("ss_growth", "成长支持", mustUseWebVpn = false) {
    override fun createLogin(client: OkHttpClient, visitorId: String?, cachedRsaKey: String?): XJTULogin =
        object : XJTULogin(GROWTH_PORTAL_INDEX, client, visitorId, cachedRsaKey) {
            override fun postLogin(response: Response) {
                if (!probe(client)) throw IOException("成长支持门户未返回可用身份，请在学校系统确认登录状态")
            }
        }

    override suspend fun validateLogin(): Boolean = withContext(Dispatchers.IO) { probe(client) }

    private fun probe(client: OkHttpClient): Boolean = client.newCall(Request.Builder()
        .url("$GROWTH_PORTAL_BASE/modules/pubWork/getUserInfo.do")
        .header("Referer", GROWTH_PORTAL_INDEX).header("X-Requested-With", "XMLHttpRequest")
        .post(FormBody.Builder().add("data", "{}").build()).build()).execute().use { response ->
        val body = response.body.string()
        response.isSuccessful && response.request.url.host == "ss.xjtu.edu.cn" && runCatching {
            val root = Json.parseToJsonElement(body) as JsonObject
            root["code"].growthText() == "0" && (root["data"] as? JsonObject)?.get("userName").growthText().isNotBlank()
        }.getOrDefault(false)
    }
}
