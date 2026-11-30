package com.xjtu.toolbox.auth

import com.xjtu.toolbox.growth.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

/** 学生成长支持系统的业务会话；入口由 ss 发起 OAuth，再初始化该应用的默认角色。 */
class GrowthSession(val service: GrowthService) : CasSiteSession(service.siteKey, service.title, mustUseWebVpn = false) {
    override fun createLogin(client: OkHttpClient, visitorId: String?, cachedRsaKey: String?): XJTULogin =
        object : XJTULogin(service.index, client, visitorId, cachedRsaKey) {
            override fun postLogin(response: Response) {
                initializeGrowthRole(client, service.appName, service.index)
                if (!probe(client)) throw IOException("${service.title}未取得可用学生角色，请在学校系统确认角色权限")
            }
        }

    override suspend fun validateLogin(): Boolean = withContext(Dispatchers.IO) { probe(client) }

    private fun probe(client: OkHttpClient): Boolean = client.newCall(Request.Builder().url("${service.base}/${service.probe}")
        .header("Referer", service.index).header("X-Requested-With", "XMLHttpRequest")
        .post(FormBody.Builder().add("data", "{}").build()).build()).execute().use { reply ->
        val body = reply.body.string()
        reply.isSuccessful && reply.request.url.host == "ss.xjtu.edu.cn" &&
            runCatching { (Json.parseToJsonElement(body) as? JsonObject)?.get("code").growthText() == "0" }.getOrDefault(false)
    }
}
