package com.xjtu.toolbox.growth

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** App 按业务用途组织服务；与学校个人分组的名称、ID 和顺序无关。 */
enum class GrowthServiceCategory(val title: String) {
    AFFAIRS("学生事务"), SUPPORT("奖励资助"), LEARNING("学习发展"), GROWTH("成长评价"), WELLBEING("心理健康"), OTHER("其他服务"),
}

private val growthCategoryServices = linkedMapOf(
    GrowthServiceCategory.AFFAIRS to listOf("jbxxapp", "jjrlfxapp", "xwzsappxjtu", "publicspace"),
    GrowthServiceCategory.SUPPORT to listOf("jxjapp", "rychapp", "zxj", "knsapp", "knbzapp", "zxdkapp", "qgzxapp", "lstdapp", "zzffglappxjtu"),
    GrowthServiceCategory.LEARNING to listOf("xgdslxapp", "kwxfappxjtu", "zxktappxjtu", "zxksappxjtu"),
    GrowthServiceCategory.GROWTH to listOf("sjcjyqapp", "xsczdaappxjtu", "xgwjdcapp", "fdykhapp"),
    GrowthServiceCategory.WELLBEING to listOf("xlzxapp", "xlpcapp"),
)

fun growthServiceCategory(key: String?): GrowthServiceCategory =
    growthCategoryServices.entries.firstOrNull { key in it.value }?.key ?: GrowthServiceCategory.OTHER

internal fun growthServiceOrder(key: String?): Int = growthCategoryServices.values.flatten().indexOf(key).takeIf { it >= 0 } ?: Int.MAX_VALUE

/** 只识别已核对的学校地址；同名校外路径不能触发带学校会话的原生业务。 */
internal fun growthServiceKey(path: String): String? {
    val url = (if (path.startsWith("/")) "https://ss.xjtu.edu.cn$path" else path).toHttpUrlOrNull() ?: return null
    if (url.scheme != "https" || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    if (url.host == "tuanwei.xjtu.edu.cn" && url.encodedPath in setOf("/apply", "/apply/")) return "publicspace"
    if (url.host != "ss.xjtu.edu.cn") return null
    val parts = url.pathSegments
    val sys = when {
        parts.firstOrNull() == "sys" -> 0
        parts.take(2) == listOf("xsfw", "sys") -> 1
        else -> return null
    }
    return parts.getOrNull(sys + 1)?.takeIf { it.isNotBlank() }
}
