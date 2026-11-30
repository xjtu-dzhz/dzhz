package com.xjtu.toolbox.auth

import com.xjtu.toolbox.growth.GROWTH_SPACE_BASE
import com.xjtu.toolbox.growth.growthText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class GrowthSpaceSession : CasSiteSession("ss_growth_space", "公共空间申请", mustUseWebVpn = false) {
    override fun createLogin(client: OkHttpClient, visitorId: String?, cachedRsaKey: String?): XJTULogin {
        // 原站以 POST /user 发起登录，不能用 GET 首页的 HTTP 200 代替认证。
        val target = client.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
            .newCall(Request.Builder().url("${GROWTH_SPACE_BASE}api/v4/user").post(FormBody.Builder().build()).build()).execute().use {
                val location = it.header("Location")
                if (it.code in 300..399 && location != null) it.request.url.resolve(location)?.toString()
                    ?: throw IOException("公共资源登录地址无效")
                else if (probe(client)) GROWTH_SPACE_BASE else throw IOException("公共资源系统未返回登录入口")
            }
        val url = target.toHttpUrl()
        require(url.scheme == "https" && url.host in setOf("tuanwei.xjtu.edu.cn", "org.xjtu.edu.cn", "login.xjtu.edu.cn")) { "公共资源登录跳转地址异常" }
        return object : XJTULogin(target, client, visitorId, cachedRsaKey) {
            override fun postLogin(response: Response) {
                val callback = response.request.url
                if (callback.host == "tuanwei.xjtu.edu.cn" && callback.encodedPath.startsWith("/apply/")) {
                    val guid = callback.queryParameter("guid") ?: callback.fragment?.substringAfter('?', "")
                        ?.let { "${GROWTH_SPACE_BASE}?$it".toHttpUrl().queryParameter("guid") }
                    if (!guid.isNullOrBlank()) client.newBuilder().retryOnConnectionFailure(false).build().newCall(Request.Builder()
                        .url("${GROWTH_SPACE_BASE}api/v4/user/guid").post(buildJsonObject { put("guid", guid) }.toString()
                            .toRequestBody("application/json".toMediaType())).build()).execute().use {
                            if (!it.isSuccessful) throw IOException("公共资源身份交换失败")
                        }
                }
                if (!probe(client)) throw IOException("公共资源系统未返回可用学生身份")
            }
        }
    }
    override suspend fun validateLogin(): Boolean = withContext(Dispatchers.IO) { probe(client) }
    private fun probe(client: OkHttpClient): Boolean = client.newCall(Request.Builder().url("${GROWTH_SPACE_BASE}api/v4/user").build()).execute().use {
        val text = it.body.string()
        it.isSuccessful && it.request.url.host == "tuanwei.xjtu.edu.cn" && runCatching {
            val root = Json.parseToJsonElement(text) as JsonObject
            root["success"].growthText() == "true" && (root["data"] as? JsonObject)?.get("auth").growthText().toIntOrNull()?.let { role -> role > 0 } == true
        }.getOrDefault(false)
    }
}
