package com.xjtu.toolbox.degree

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.cache.DemoData
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.Sha256
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal fun degreeAccount(source: DegreeSource): String? = if (source is DemoData) DEMO_ACCOUNT_ID else {
    AccountContext.activeAccountId?.takeUnless {
        it.isBlank() || it == DEMO_ACCOUNT_ID || it == AccountContext.unverifiedAccountId
    }
}

internal fun degreeViewModelKey(source: DegreeSource): String {
    val owner = degreeAccount(source)?.let { Sha256.hex(it) }
    return "degree:$owner:${AccountContext.switchEpoch}"
}

/** 只记下一次要打开的目录项。沿用按账号清理的 degree 存储，不保存报告或成绩。 */
internal class DegreePlanPreference(account: String) {
    private val storeName = "degree" + AccountContext.suffixFor(account)
    // suffixFor 会把连字符和下划线都写成下划线，键还要区分原始账号。
    private val key = "default_plan_" + Sha256.hex(account)

    fun load(): DegreePlanSummary? = runCatching {
        val stored = keyValueStore(storeName).getString(key) ?: return null
        val fields = AppJson.parseToJsonElement(stored).jsonObject
        fun text(name: String) = (fields[name] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        DegreePlanSummary(text("code"), text("name"), text("college"), text("grade"))
            .takeIf { it.code.isNotBlank() && it.name.isNotBlank() }
    }.getOrNull()

    fun save(plan: DegreePlanSummary?) {
        val value = plan?.let {
            buildJsonObject {
                put("code", it.code)
                put("name", it.name)
                put("college", it.college)
                put("grade", it.grade)
            }.toString()
        }
        val store = keyValueStore(storeName)
        store.putStringDurably(key, value)
        check(store.getString(key) == value)
    }
}
