package com.xjtu.toolbox.growth

import kotlinx.serialization.json.JsonObject
import java.math.BigDecimal
import java.math.RoundingMode

/** Money stays in cents; absent/invalid school amounts must not become received funds. */
data class GrowthFund(val id: String, val name: String, val year: String, val due: Long?, val paid: Long?, val status: String, val failed: Boolean)
data class GrowthFundYear(val year: String, val due: Long?, val paid: Long?, val count: Int)
data class GrowthAbility(val name: String, val points: Double?) {
    val plotted: Float? get() = points?.coerceIn(0.0, 100.0)?.toFloat()
}

private fun JsonObject.value(key: String) = this[key].growthText().trim()
private fun cents(value: String): Long? = runCatching {
    value.takeIf { it.matches(Regex("[+]?\\d+(?:\\.\\d{1,2})?")) }?.let {
        BigDecimal(it).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact()
    }
}.getOrNull()

fun growthFund(row: JsonObject): GrowthFund = GrowthFund(
    row.value("WID"), row.value("ZZZLDM_DISPLAY").ifBlank { row.value("XMMC").ifBlank { "资助发放" } },
    row.value("PDXN_DISPLAY").ifBlank { row.value("PDXN").ifBlank { "学年未提供" } },
    cents(row.value("YFJE")), cents(row.value("SFJE")), row.value("FFZT_DISPLAY").ifBlank { "状态未提供" }, row.value("FFZT") == "2",
)

fun growthFunds(items: List<GrowthBusinessItem>): List<GrowthFund> = items.distinctBy {
    it.raw.value("WID").ifBlank { it.raw.toString() }
}.map { growthFund(it.raw) }

/** An aggregate with a missing amount stays unknown rather than understating the total. */
fun growthFundTotal(values: List<Long?>): Long? = if (values.isEmpty() || values.any { it == null }) null else
    runCatching { values.fold(0L) { sum, amount -> Math.addExact(sum, checkNotNull(amount)) } }.getOrNull()

/** Sum only amounts the school has actually returned; missing amounts do not erase known payments. */
fun growthFundPaidTotal(funds: List<GrowthFund>): Long? = runCatching {
    funds.mapNotNull { it.paid }.fold(0L, Math::addExact)
}.getOrNull()

fun growthFundYears(funds: List<GrowthFund>): List<GrowthFundYear> = funds.groupBy { it.year }.toSortedMap(compareByDescending { it }).map { (year, rows) ->
    GrowthFundYear(year, growthFundTotal(rows.map { it.due }), growthFundPaidTotal(rows), rows.size)
}

fun growthAbilities(items: List<GrowthBusinessItem>): List<GrowthAbility> = items.mapNotNull {
    val name = it.raw.value("MC").ifBlank { return@mapNotNull null }
    GrowthAbility(name, it.raw.value("JFZ").toDoubleOrNull()?.takeIf { value -> value.isFinite() && value >= 0 })
}.distinctBy { it.name }

fun growthMoney(cents: Long?): String = cents?.let { BigDecimal.valueOf(it, 2).toPlainString() } ?: "未提供"
