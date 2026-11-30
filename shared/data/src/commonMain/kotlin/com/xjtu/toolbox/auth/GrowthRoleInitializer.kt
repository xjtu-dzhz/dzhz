package com.xjtu.toolbox.auth

import com.xjtu.toolbox.growth.growthText
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

/** 按原站 getAppConfig → changeAppRole → setXgCommonAppRole 顺序初始化已有角色。 */
internal fun initializeGrowthRole(client: OkHttpClient, appName: String, index: String) {
    require(appName.matches(Regex("[a-z][a-z0-9]+")))
    val page = client.newCall(Request.Builder().url(index).build()).execute().use {
        val html = it.body.string()
        if (XJTULogin.isSafetyVerifyPage(html)) throw SafetyVerifyRequiredException(it, html)
        if (!it.isSuccessful || it.request.url.host != "ss.xjtu.edu.cn") throw IOException("成长支持应用登录未完成")
        html
    }
    val appId = Regex("""APPID\s*:\s*["'](\d+)["']""").find(page)?.groupValues?.get(1)
        ?: throw IOException("学校页面没有返回应用标识")
    val url = "https://ss.xjtu.edu.cn/xsfw/sys/swpubapp/indexmenu/getAppConfig.do".toHttpUrl().newBuilder()
        .addQueryParameter("appId", appId).addQueryParameter("appName", appName).build()
    val safeClient = client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    fun post(target: String, body: FormBody): JsonObject = safeClient.newCall(Request.Builder().url(target)
        .header("Referer", index).header("X-Requested-With", "XMLHttpRequest").post(body).build()).execute().use {
        if (!it.isSuccessful) throw IOException("成长支持角色初始化返回 HTTP ${it.code}")
        runCatching { Json.parseToJsonElement(it.body.string()) as? JsonObject }.getOrNull()
            ?: throw IOException("成长支持角色配置格式变化")
    }
    val config = post(url.toString(), FormBody.Builder().build())
    val roles = ((config["HEADER"] as? JsonObject)?.get("dropMenu") as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    val active = roles.filter { it["active"].growthText() == "true" }
    val role = active.singleOrNull() ?: roles.singleOrNull() ?: throw IOException("请先在学校系统选择可用学生角色")
    val id = role["id"].growthText()
    require(id.matches(Regex("[A-Za-z0-9_-]+"))) { "学校角色标识无效" }
    val changed = post("https://ss.xjtu.edu.cn/xsfw/sys/funauthapp/api/changeAppRole/$appName/$id.do", FormBody.Builder().build())
    if (changed["success"].growthText() != "true") throw IOException("学校未确认应用角色")
    val common = post("https://ss.xjtu.edu.cn/xsfw/sys/swpubapp/userinfo/setXgCommonAppRole.do",
        FormBody.Builder().add("requestParamStr", buildJsonObject { put("ROLEID", id) }.toString()).build())
    if (common["returnCode"].growthText() != "#E000000000000") throw IOException("学校未确认公共学生角色")
}
