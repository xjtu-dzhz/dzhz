package com.xjtu.toolbox.card

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus
import kotlinx.serialization.Serializable

private const val WEEKS = 3
private const val LEAST_DINNERS = 5
private val BREAKFAST = 5 * 60 until 10 * 60
private val DINNER = 16 * 60 + 30 until 22 * 60

/** 明摆着不是吃饭的。其余的都算吃了：档口认不出来时，宁可少提醒。 */
private val NOT_FOOD = setOf("洗浴", "水电", "学习", "洗衣", "交通", "医疗", "充值") // l10n-ignore

/** 刷过卡的一天：吃没吃早饭，几点吃的晚饭（一天里的第几分钟，没吃是 null）。 */
@Serializable
data class MealDay(val day: String, val breakfast: Boolean, val dinner: Int? = null)

/**
 * 把新取到的 [transactions] 并进记着的 [saved]，只留 [today] 之前三周和当天。
 * 取回来的最早一天可能只有半天，所以同一天两边都算数，不拿新的盖掉旧的。
 */
fun mergeMealDays(saved: List<MealDay>, transactions: List<Transaction>, today: LocalDate): List<MealDay> {
    val since = today.minus(WEEKS, DateTimeUnit.WEEK).toString()
    val fresh = transactions.filter { it.amount < 0 && it.time.length >= 10 }.groupBy { it.time.take(10) }.map { (day, spent) ->
        // 凌晨的钟点会算成 24 点以后，落不进这两段
        val eaten = spent.filter { categoryOf(it) !in NOT_FOOD }.mapNotNull(MealReport::clockOf)
        MealDay(day, eaten.any { it in BREAKFAST }, eaten.filter { it in DINNER }.minOrNull())
    }
    return (saved + fresh).filter { it.day in since..today.toString() }.groupBy { it.day }.map { (day, same) ->
        MealDay(day, same.any { it.breakfast }, same.mapNotNull { it.dinner }.minOrNull())
    }.sortedBy { it.day }
}

/** 习惯从 [today] 之前的日子里算，今天吃没吃看今天那条。 */
fun mealFactsOf(days: List<MealDay>, today: LocalDate, checkedAt: LocalDateTime?): MealFacts {
    val (now, before) = days.partition { it.day == today.toString() }
    val dinners = before.mapNotNull { it.dinner }.sorted()
    return MealFacts(
        cardDays = before.size,
        breakfastDays = before.count { it.breakfast },
        usualDinner = dinners.takeIf { it.size >= LEAST_DINNERS }?.let { it[it.size / 2] },
        hadBreakfast = now.any { it.breakfast },
        hadDinner = now.any { it.dinner != null },
        lastUsed = days.maxOfOrNull { it.day }?.let { LocalDate.parse(it) },
        checkedAt = checkedAt,
    )
}
