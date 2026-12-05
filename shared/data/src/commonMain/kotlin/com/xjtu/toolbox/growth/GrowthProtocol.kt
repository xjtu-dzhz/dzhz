package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.LocalDate
import java.time.YearMonth

/** 两个独立的 EMAP 应用分别建立会话，不借用活动报名的角色。 */
enum class GrowthService(val appName: String, val siteKey: String, val title: String, val probe: String) {
    HOLIDAY("jjrlfxapp", "ss_holiday", "假期去向登记", "modules/apply/getStuIndexPage.do"),
    HOUSING("xwzsappxjtu", "ss_housing", "校外住宿", "xwzssq/checkCanApply.do");
    val base get() = "https://ss.xjtu.edu.cn/xsfw/sys/$appName"
    val index get() = "$base/*default/index.do"
}

internal val growthJson = Json { ignoreUnknownKeys = true }

internal fun growthDateError(field: GrowthField, value: String): String? {
    val monthOnly = field.kind == "date-ym"
    val valid = runCatching { if (monthOnly) YearMonth.parse(value) else LocalDate.parse(value) }.isSuccess
    return if (valid) null else "${field.caption}应为有效${if (monthOnly) "年月（yyyy-MM）" else "日期（yyyy-MM-dd）"}"
}

private fun growthDateForComparison(value: String, kind: String?): LocalDate? = runCatching {
    if (kind == "date-ym") YearMonth.parse(value).atDay(1) else LocalDate.parse(value)
}.getOrNull()
fun JsonElement?.growthText(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.text(name: String) = get(name).growthText()
internal fun JsonObject.flag(name: String) = text(name) in setOf("true", "1")

/** 服务返回的链接仅可请求本校同源 xsfw 路径，不能把会话带到任意主机。 */
fun growthUrl(path: String): String {
    val url = "https://ss.xjtu.edu.cn/xsfw/".toHttpUrl().resolve(path)
        ?: error("学校返回了无效地址")
    require(url.scheme == "https" && url.host == "ss.xjtu.edu.cn" && url.port == 443 &&
        url.username.isEmpty() && url.password.isEmpty() && url.encodedPath.startsWith("/xsfw/")) {
        "学校返回的地址不属于学生服务系统"
    }
    return url.toString()
}

data class GrowthField(val spec: JsonObject) {
    val name get() = spec.text("name")
    fun property(key: String): String = spec["form.$key"]?.growthText()?.takeIf { it.isNotEmpty() } ?: spec.text(key)
    val caption get() = property("caption").ifBlank { name }
    val kind get() = property("xtype").ifBlank { "text" }
    val group get() = property("groupName")
    val hidden get() = property("hidden") in setOf("true", "1")
    val readOnly get() = property("readonly") in setOf("true", "1")
    val required get() = property("required") in setOf("true", "1")
    val optionsUrl get() = property("url")
    val maxLength get() = property("dataSize").toIntOrNull()
    val parameters: JsonObject get() {
        val raw = property("JSONParam")
        // EMAP 的配置是单引号对象；只解析数据，不执行服务端提供的 JavaScript。
        return runCatching { growthJson.parseToJsonElement(raw.replace('\'', '"')) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
    }
}

fun growthFields(root: JsonObject, model: String): List<GrowthField> {
    val entry = (root["models"] as? JsonArray)?.filterIsInstance<JsonObject>()?.firstOrNull { it.text("name") == model }
        ?: error("学校表单定义缺少 $model")
    return (entry["controls"] as? JsonArray)?.filterIsInstance<JsonObject>()?.map(::GrowthField)
        ?.takeIf { it.isNotEmpty() } ?: error("学校表单没有可用字段")
}

/** EMAP 的表格接口与业务接口分别返回 datas.<动作>.rows 和 data。 */
fun growthRows(element: JsonElement?): List<JsonObject> = when (element) {
    is JsonArray -> element.filterIsInstance<JsonObject>()
    is JsonObject -> when {
        element["rows"] is JsonArray -> growthRows(element["rows"])
        element["items"] is JsonArray -> growthRows(element["items"])
        element["datas"] is JsonObject -> (element["datas"] as JsonObject).values.flatMap(::growthRows)
        element["data"] != null -> growthRows(element["data"])
        else -> emptyList()
    }
    else -> emptyList()
}

data class GrowthOption(val id: String, val label: String, val parent: Boolean)
fun growthOptions(element: JsonElement?): List<GrowthOption> = growthRows(element).mapNotNull { row ->
    val id = row.text("id").ifBlank { row.text("value") }
    val label = row.text("name").ifBlank { row.text("text") }.ifBlank { row.text("label") }
    if (id.isBlank() || label.isBlank()) null else GrowthOption(id, label,
        row.flag("isParent") || row.flag("hasChildren") || (row["items"] as? JsonArray)?.isNotEmpty() == true)
}

object GrowthRules {
    val housingLocked = setOf("XH", "XM", "XBDM", "MZDM", "DWDM", "ZYDM", "BJDM", "XZNJ", "SYDM", "SYBJDM", "FDYXM", "XYZJDM", "XJZTDM")
    private val awayFields = setOf("JJLXR", "JJLXRDH", "YL2", "YL3", "YL4", "YL5", "LXRQ", "YJFXRQ", "YL6", "YL7", "YL8", "YL9", "YL10", "DZ_CXFS", "DZ_SFHJ")

    fun visible(service: GrowthService, field: GrowthField, values: Map<String, String>): Boolean = when {
        service == GrowthService.HOLIDAY && field.name in awayFields -> values["JJRQXLX"] != "2"
        service == GrowthService.HOUSING && field.name == "XWZSQTYY" -> values["XWZSYY"] == "99"
        service == GrowthService.HOUSING && field.name == "XWZSQTLX" -> values["XWZSLX"] == "99"
        else -> !field.hidden
    }

    fun required(service: GrowthService, field: GrowthField, values: Map<String, String>): Boolean = when {
        service == GrowthService.HOLIDAY && field.name == "BZ" -> values["JJRQXLX"] == "2"
        service == GrowthService.HOUSING && field.name in setOf("FDXM", "FDGZDW", "FDLXDH") -> values["XWZSLX"] != "4"
        service == GrowthService.HOUSING && field.name in setOf("PDRYBRGX", "PDRLXDH") -> !values["PDRXM"].isNullOrBlank()
        service == GrowthService.HOUSING && field.name in setOf("HZRXXGZDW", "HZRLXDH") -> !values["HZRXM"].isNullOrBlank()
        else -> field.required
    }

    fun normalized(service: GrowthService, values: Map<String, String>, settings: JsonObject): Map<String, String> = values.toMutableMap().apply {
        if (service == GrowthService.HOLIDAY) {
            if (get("JJRQXLX") == "2") awayFields.forEach { put(it, ""); put("${it}_DISPLAY", "") }
            else {
                get("YL8_DISPLAY")?.takeIf { it.isNotBlank() }?.let { put("YL5", if (it.contains("陕西省")) "0" else "1") }
                val end = settings.text("JJRJSRQ").take(10)
                val returned = get("YJFXRQ").orEmpty().take(10)
                if (end.isNotBlank() && returned.isNotBlank()) put("YL10", if (returned > end) "0" else "1")
            }
        } else {
            if (get("XWZSYY") != "99") put("XWZSQTYY", "")
            if (get("XWZSLX") != "99") put("XWZSQTLX", "")
        }
    }

    fun errors(service: GrowthService, fields: List<GrowthField>, values: Map<String, String>): List<String> = buildList {
        fields.filter { visible(service, it, values) }.forEach { field ->
            val value = values[field.name].orEmpty().trim()
            if (required(service, field, values) && value.isBlank()) add("请填写${field.caption}")
            val max = field.maxLength
            if (value.isNotBlank() && max != null && field.kind in setOf("text", "textarea") && value.toByteArray(Charsets.UTF_8).size > max) add("${field.caption}内容过长")
            if (value.isNotBlank() && !field.readOnly && field.kind.startsWith("date")) {
                growthDateError(field, value)?.let(::add)
            }
            val check = field.property("checkType")
            if (value.isNotBlank() && (check.contains("phone") || check.contains("tel")) && !value.matches(Regex("[+0-9()\\- ]{6,25}"))) add("请检查${field.caption}")
            val after = if (check.startsWith("after@")) check.substringAfter('@') else Regex("after=\\[([^]]+)]").find(check)?.groupValues?.get(1)
            if (after != null && value.isNotBlank() && !values[after].isNullOrBlank()) {
                val start = growthDateForComparison(values.getValue(after), fields.firstOrNull { it.name == after }?.kind)
                val end = growthDateForComparison(value, field.kind)
                if (start != null && end != null && end < start) add("${field.caption}不能早于开始日期")
            }
        }
        if (service == GrowthService.HOUSING && !values["SJH"].isNullOrBlank() && values["SJH"] == values["BZ2"]) add("个人手机号和紧急联系人电话不能相同")
    }
}
