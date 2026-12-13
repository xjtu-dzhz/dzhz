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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * 官方服务的一项服务。[url] 为空的是「专区」，点开看 [children]。
 * 地址原样保留：打开时由内置浏览器带着统一认证的 TGC 免密进去，登录与回调全由网页自己完成。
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

    fun matches(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val compact = q.replace(" ", "").lowercase()
        return name.contains(q, ignoreCase = true) || department.contains(q, ignoreCase = true) ||
            pinyin.lowercase().contains(compact)
    }
}

data class OfficialCategory(val name: String, val services: List<OfficialService>)

/** 一次在线拉取的结果：原始串（进缓存）+ 解析好的分类。 */
data class OnlineCatalog(val raw: String, val categories: List<OfficialCategory>)

/**
 * 官方服务的目录接口：一网通办 `portal-api`，认 CAS 签发的 `x-id-token`（由 [com.xjtu.toolbox.auth.YwtbSession] 注入）。
 *
 * 这一层刻意**不走 [SiteSession.executeWithReAuth]**：那条路在 401 时会拉起完整交互式登录
 * （等短信验证码、受失败冷却与全局 CasGate 串行限制），一卡就是几十秒，页面会像死了一样。
 * 这里改成「短超时请求 → 拿不到就静默补登一次 → 再拿不到就放弃」，全流程有硬上限，
 * 拿不到就返回 null，由上层照旧显示缓存或内置清单。
 */
class OfficialServicesApi(private val site: SiteSession) {

    /**
     * 拉在线清单。拿不到（没网、没权限、token 失效且补登不成）返回 null——**绝不抛给界面**，
     * 也绝不让页面停在「加载中」。
     */
    suspend fun fetchOrNull(): OnlineCatalog? = withContext(Dispatchers.IO) {
        val client = shortClient(site.client)
        // 有 token 先直接用；只有服务端**明确拒绝身份**（-1001/401）才值得补登一次，
        // 网络失败不重登（重登也没用，还会白等一次登录）
        site.localToken["id_token"]?.let { token ->
            when (val first = requestOnce(client, token)) {
                is Attempt.Ok -> return@withContext first.catalog
                Attempt.Failed -> return@withContext null
                Attempt.AuthRejected -> Unit
            }
        }
        val creds = site.manager?.credentials ?: return@withContext null
        // force = true：会话对象还是「已登录」时非强制 ensureLogin 会直接复用，拿不到新 token
        val loggedIn = runCatching {
            site.ensureLogin(creds.first, creds.second, force = true, silent = true, userInitiated = true)
        }.isSuccess
        if (!loggedIn) return@withContext null
        (requestOnce(client, site.localToken["id_token"]) as? Attempt.Ok)?.catalog
    }

    /** 一次请求的结果：区分「身份被拒」（值得补登）和「网络/服务异常」（重登没用）。 */
    private sealed interface Attempt {
        data class Ok(val catalog: OnlineCatalog) : Attempt
        data object AuthRejected : Attempt
        data object Failed : Attempt
    }

    /** 覆盖站点客户端的超时：目录接口就该几秒内出结果，慢成那样不如先用内置清单。 */
    private fun shortClient(base: OkHttpClient): OkHttpClient = base.newBuilder()
        .callTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    /** 一次请求：401/-1001 算身份被拒；其余非 2xx、空清单、解析失败都算没拿到。 */
    private fun requestOnce(client: OkHttpClient, token: String?): Attempt = runCatching {
        val builder = Request.Builder()
            .url(LIST_URL)
            .header("Accept", "application/json")
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("x-terminal-info", "h5")
        token?.let { builder.header("x-id-token", it) }
        // 官方 H5 带学号；就是 id_token 里的 sub
        token?.let { idTokenSub(it) }?.let { builder.header("x-user-name", it) }
        val request = builder.post("{}".toRequestBody(JSON_TYPE)).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                return@runCatching if (response.code == 401 || response.code == 403) Attempt.AuthRejected else Attempt.Failed
            }
            val raw = response.body?.string().orEmpty()
            val code = runCatching {
                (AppJson.parseToJsonElement(raw).jsonObject["code"] as? JsonPrimitive)?.intOrNull
            }.getOrNull()
            if (code == -1001 || code == 401) return@runCatching Attempt.AuthRejected
            val categories = runCatching { parse(raw) }.getOrNull()
            if (categories.isNullOrEmpty()) Attempt.Failed else Attempt.Ok(OnlineCatalog(raw, categories))
        }
    }.getOrElse { Attempt.Failed }

    companion object {
        /** DataCache 里原始响应的键。 */
        const val CACHE_KEY = "official_services"
        private const val ORIGIN = "https://superapp.xjtu.edu.cn"
        private const val LIST_URL = "https://ywtb.xjtu.edu.cn/portal-api/v1/service/list"
        private const val REQUEST_TIMEOUT_MS = 8_000L
        private const val CONNECT_TIMEOUT_MS = 4_000L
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
            if (root.int("code") != 0) throw java.io.IOException(root.str("message").ifBlank { "服务列表加载失败" })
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