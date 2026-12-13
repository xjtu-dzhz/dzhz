package com.xjtu.toolbox.officialservices

import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.safeParseJsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64

/**
 * 官方服务的一项服务。[url] 为空的是「专区」，点开看 [children]。
 * 地址原样保留：打开时由内置浏览器带着统一认证的 TGC 进去（登录态有效时免密），登录与回调全由网页自己完成。
 */
data class OfficialService(
    val id: String,
    val name: String,
    val url: String,
    val icon: String? = null,
    val department: String = "",
    val description: String = "",
    val contact: String = "",
    val pinyin: String = "",
    val clicks: Int = 0,
    /** 学校标成只能校内访问（`needLocalNetWork`）：校外要经 WebVPN 打开。 */
    val campusOnly: Boolean = false,
    val children: List<OfficialService> = emptyList(),
) {
    val isZone: Boolean get() = children.isNotEmpty()

    /** 内置浏览器打不开时的原因（点开前先在详情里给用户看）；能打开为 null。见 [officialOpenIssue]。 */
    val openIssue: String? get() = if (isZone) null else officialOpenIssue(url)

    fun matches(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val compact = q.replace(" ", "").lowercase()
        return name.contains(q, ignoreCase = true) || department.contains(q, ignoreCase = true) ||
            pinyin.lowercase().contains(compact)
    }
}

data class OfficialCategory(val name: String, val services: List<OfficialService>)

/**
 * 清单里有两类入口在内置浏览器里走不通，点开前要先告诉用户：
 * - 微信小程序桥（一网通办 `dataService/H5/wechart`、`servicewechat.com`）：只能在微信里打开；
 * - 最终落到**非学校域名的明文 http** 地址（开放平台授权链接看它的 `redirectUri`）：
 *   `network_security_config` 只对学校域名和两个内网地址放开明文，WebView 会直接拦下。
 *   这份白名单与 `app/src/main/res/xml/network_security_config.xml` 保持一致，那边改了这里跟着改。
 */
internal fun officialOpenIssue(url: String): String? {
    val u = url.trim().toHttpUrlOrNull() ?: return null
    if ((u.host == "ywtb.xjtu.edu.cn" && u.encodedPath.startsWith("/dataService/H5/wechart")) || u.host.endsWith("servicewechat.com")) {
        return "这是微信小程序入口，内置浏览器打不开，请在微信里使用。"
    }
    val landing = (u.queryParameter("redirectUri") ?: u.queryParameter("redirect_uri"))?.trim()?.toHttpUrlOrNull() ?: u
    if (landing.scheme == "http" && !cleartextAllowed(landing.host)) {
        return "这个服务最后会跳到非学校域名的明文（http）地址，内置浏览器出于安全不会打开，请改用学校官方 App。"
    }
    return null
}

private fun cleartextAllowed(host: String): Boolean =
    host == "xjtu.edu.cn" || host.endsWith(".xjtu.edu.cn") || host in CLEARTEXT_IPS

/** `network_security_config.xml` 里放开明文的两个内网地址。 */
private val CLEARTEXT_IPS = setOf("202.117.17.144", "10.6.18.2")

/**
 * 官方服务的目录接口：一网通办 `portal-api`，认 CAS 签发的 `x-id-token`（由 [com.xjtu.toolbox.auth.YwtbSession] 注入）。
 * 与 6.3.0「移动交大」同一套：走 [SiteSession.executeWithReAuth]，令牌失效时自动重登一网通办再重放。
 */
class OfficialServicesApi(private val site: SiteSession) {

    /** 原始响应：调用方原样缓存，下次打开先解析缓存。 */
    suspend fun fetchRaw(): String {
        val request = Request.Builder()
            .url(LIST_URL)
            .header("Accept", "application/json")
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("x-terminal-info", "h5")
            .apply {
                // 官方 H5 带学号；就是 id_token 里的 sub
                site.localToken["id_token"]?.let { idTokenSub(it) }?.let { header("x-user-name", it) }
            }
            .post("{}".toRequestBody(JSON_TYPE))
            .build()
        val response = site.executeWithReAuth(request)
        return withContext(Dispatchers.IO) {
            response.use {
                val body = it.body?.string().orEmpty()
                if (!it.isSuccessful) throw IOException("服务列表加载失败（HTTP ${it.code}）")
                body
            }
        }
    }

    companion object {
        /** DataCache 里原始响应的键：沿用 6.3.0「移动交大」的键，升级上来的用户进门就有上次的清单。 */
        const val CACHE_KEY = "superapp_services"
        private const val ORIGIN = "https://superapp.xjtu.edu.cn"
        private const val LIST_URL = "https://ywtb.xjtu.edu.cn/portal-api/v1/service/list"
        private val JSON_TYPE = "application/json".toMediaType()

        /** id_token 的 sub claim（学号）；解不出来返回 null——不带学号也能拉，只是官方 H5 少一栏。 */
        private fun idTokenSub(token: String): String? = runCatching {
            val payload = token.split(".").getOrNull(1) ?: return@runCatching null
            val json = String(Base64.getUrlDecoder().decode(payload.padEnd((payload.length + 3) / 4 * 4, '=')))
            (json.safeParseJsonObject()["sub"] as? JsonPrimitive)?.content
        }.getOrNull()

        /** `{code, message, data: [{label, services: [...]}]}`；`code` 非 0 抛出服务端那句话。 */
        fun parse(raw: String): List<OfficialCategory> {
            val root = AppJson.parseToJsonElement(raw).jsonObject
            if (root.int("code") != 0) throw IOException(root.str("message").ifBlank { "服务列表加载失败" })
            val groups = root["data"] as? JsonArray ?: return emptyList()
            return groups.mapNotNull { g ->
                val group = g as? JsonObject ?: return@mapNotNull null
                val services = (group["services"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toService() }
                OfficialCategory(group.str("label"), services).takeIf { it.name.isNotBlank() && services.isNotEmpty() }
            }.distinctBy { it.name }
        }

        private fun JsonObject.toService(): OfficialService? {
            val name = str("serviceName")
            val children = ((get("aggregationServices") as? JsonObject)?.get("aggregationServiceList") as? JsonArray)
                .orEmpty()
                .mapNotNull { (it as? JsonObject)?.toChild() }
                .distinctBy { it.url }
            val url = str("serviceUrl").trim()
            // 既没有地址也没有子服务的条目点了也去不了哪儿
            if (name.isBlank() || (url.isEmpty() && children.isEmpty())) return null
            return OfficialService(
                id = str("id").ifBlank { name },
                name = name,
                url = url,
                icon = str("iconUrl").ifBlank { str("servicePicUrl") }.ifBlank { null },
                department = str("serviceDepartmentName").ifBlank { str("serviceSource") },
                description = str("serviceDesc").trim(),
                contact = str("contactInformation").trim(),
                pinyin = str("servicePinYin"),
                clicks = int("clickNum") ?: 0,
                campusOnly = bool("needLocalNetWork"),
                children = if (url.isEmpty()) children else emptyList(),
            )
        }

        /** 专区里的子服务字段是下划线命名，只有名称、地址和图标。 */
        private fun JsonObject.toChild(): OfficialService? {
            val name = str("service_name")
            val url = str("service_url").trim()
            if (name.isBlank() || url.isEmpty()) return null
            return OfficialService(
                id = str("serviceId").ifBlank { str("id") }.ifBlank { url },
                name = name,
                url = url,
                icon = str("service_icon").ifBlank { null },
                campusOnly = bool("needLocalNetWork"),
            )
        }

        private fun JsonObject.str(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

        private fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull

        private fun JsonObject.bool(key: String): Boolean = (get(key) as? JsonPrimitive)?.booleanOrNull == true
    }
}