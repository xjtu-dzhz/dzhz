package com.xjtu.toolbox.termreport

import com.xjtu.toolbox.card.MEAL_HOURS
import com.xjtu.toolbox.card.Transaction
import com.xjtu.toolbox.card.countVisits
import com.xjtu.toolbox.card.mealSlotOf
import kotlinx.datetime.LocalDate

/**
 * 札记里吃饭的几页：猜哪家去得最多、每个月的窗口、口味换了、一般几点吃、食堂小票。年度和学期共用。
 * 都从校园卡流水里算，次数不够的那一样就没有，不硬挑一个出来。
 */
data class MealStory(
    /** 各食堂去了几次，多的在前。 */
    val canteens: List<Pair<String, Int>> = emptyList(),
    val monthly: List<MonthPlace> = emptyList(),
    val streak: PlaceStreak? = null,
    val faded: FadedPlace? = null,
    /** 后一半日子里去得明显多了的、少了的。 */
    val more: CanteenShare? = null,
    val less: CanteenShare? = null,
    val clocks: List<MealClock> = emptyList(),
    val receipt: MealReceipt? = null,
)

/** [month] 月吃得最多的 [place] 和次数。 */
data class MonthPlace(val month: Int, val place: String, val times: Int)

/** 从 [from] 起连着 [days] 天都吃 [place]。 */
data class PlaceStreak(val place: String, val from: LocalDate, val days: Int)

/** 常去过一阵，[last] 之后再没去过。 */
data class FadedPlace(val place: String, val times: Int, val first: LocalDate, val last: LocalDate)

/** 占前一半、后一半全部顿数的百分之几。 */
data class CanteenShare(val name: String, val before: Int, val after: Int)

/** 一顿饭一般几点吃，都是当天的第几分钟。 */
data class MealClock(val slot: String, val earliest: Int, val usual: Int, val latest: Int)

data class ReceiptLine(val name: String, val count: Int, val amount: Double)

/** [others] 是没列出来的那些合成的一行。 */
data class MealReceipt(val lines: List<ReceiptLine>, val others: ReceiptLine?, val count: Int, val amount: Double) {
    /** 一笔一行全打出来有多长，厘米。 */
    val lengthCm: Int get() = count * LINE_MM / 10

    companion object {
        /** 热敏小票一行连行距大约这么高，毫米。 */
        const val LINE_MM = 4
    }
}

/** 去吃了一顿。同一顿在同一处刷几次卡只算一次；[place] 认得出窗口就是窗口，认不出是食堂。 */
internal data class MealVisit(val date: LocalDate, val slot: String, val minute: Int, val place: String, val canteen: String)

private fun meals(txs: List<Transaction>) = txs.filter { it.amount < 0 && mealPlace(it) != null }

internal fun mealVisits(txs: List<Transaction>): List<MealVisit> = visitsOf(meals(txs))

private fun visitsOf(meals: List<Transaction>): List<MealVisit> = meals.mapNotNull { tx ->
    val date = dateOf(tx.time) ?: return@mapNotNull null
    val hm = tx.hm() ?: return@mapNotNull null
    val hour = hm.take(2).toIntOrNull() ?: return@mapNotNull null
    val minute = hour * 60 + (hm.drop(3).toIntOrNull() ?: return@mapNotNull null)
    val place = tx.displayMerchant.trim()
    MealVisit(date, mealSlotOf(hour) ?: "$hour 点", minute, place, canteenOf(place))
}.sortedWith(compareBy({ it.date }, { it.minute })).distinctBy { Triple(it.date, it.slot, it.place) }

/** [days] 是这份札记一共多少天；前后两半比口味时，[split] 那天起算后一半。 */
internal fun mealStory(txs: List<Transaction>, days: Int, split: LocalDate): MealStory? {
    val visits = mealVisits(txs)
    if (visits.isEmpty()) return null
    val (more, less) = canteenShares(visits, split)
    return MealStory(
        canteens = countVisits(meals(txs), ::mealPlace).toList().sortedByDescending { it.second },
        monthly = monthlyPlaces(visits),
        streak = longestStreak(visits),
        faded = fadedPlace(visits, scaled(40, days)),
        more = more,
        less = less,
        // 没写商户名的也是一顿，几点吃的照样算
        clocks = mealClocks(visitsOf(txs.filter { it.amount < 0 && it.isMeal() })),
        receipt = mealReceipt(txs, scaled(60, days)),
    )
}

/** 按一年定的门槛，日子短的札记跟着往下折，最多折一半；三百天以上算一整年。 */
internal fun scaled(yearly: Int, days: Int): Int = (yearly * (days / 300.0).coerceIn(0.5, 1.0)).toInt()

/** 一顿饭跑了同一个食堂的几个窗口，也只算去了一次。 */
private fun canteenVisits(visits: List<MealVisit>) = visits.distinctBy { Triple(it.date, it.slot, it.canteen) }

/** 每个月吃得最多的那一处。那个月没吃几顿的跳过；凑不到半年就不排。 */
internal fun monthlyPlaces(visits: List<MealVisit>): List<MonthPlace> =
    visits.groupBy { it.date.monthNumber }.filterValues { it.size >= MONTH_LEAST }.mapNotNull { (month, all) ->
        all.groupingBy { it.place }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.let { MonthPlace(month, it.key, it.value) }
    }.sortedBy { it.month }.takeIf { it.size >= 6 }.orEmpty()

/** 连着最多天都吃的那一处，三天起。 */
internal fun longestStreak(visits: List<MealVisit>): PlaceStreak? =
    visits.groupBy { it.place }.flatMap { (place, all) ->
        val runs = mutableListOf<PlaceStreak>()
        for (date in all.map { it.date }.distinct().sorted()) {
            val run = runs.lastOrNull()
            if (run != null && date.toEpochDays() - run.from.toEpochDays() == run.days.toLong()) runs[runs.lastIndex] = run.copy(days = run.days + 1)
            else runs += PlaceStreak(place, date, 1)
        }
        runs
    }.filter { it.days >= 3 }.maxByOrNull { it.days }

/** 去过好些次、后来再没去过的那一处。之后还得在学校吃满 [daysAfter] 天，不然只是放假或者毕业了。 */
internal fun fadedPlace(visits: List<MealVisit>, daysAfter: Int): FadedPlace? {
    val days = visits.map { it.date }.distinct()
    return visits.groupBy { it.place }.mapNotNull { (place, all) ->
        val last = all.maxOf { it.date }
        if (all.size < 8 || days.count { it > last } < daysAfter) null else FadedPlace(place, all.size, all.minOf { it.date }, last)
    }.maxByOrNull { it.times }
}

/** 后一半占比涨得最多、跌得最多的食堂。比的是占比，两半在校天数不一样也不影响；哪一半吃得少都不比，差不到 8 个点也不说。 */
internal fun canteenShares(visits: List<MealVisit>, split: LocalDate): Pair<CanteenShare?, CanteenShare?> {
    val (first, second) = canteenVisits(visits).partition { it.date < split }
    // 一顿跑了两个食堂，两边各算去了一次，总顿数里只算一顿
    fun meals(half: List<MealVisit>) = half.distinctBy { it.date to it.slot }.size
    if (meals(first) < 40 || meals(second) < 40) return null to null
    fun share(half: List<MealVisit>, name: String) = (half.count { it.canteen == name } * 100.0 / meals(half) + 0.5).toInt()
    val all = visits.map { it.canteen }.distinct().map { CanteenShare(it, share(first, it), share(second, it)) }
    return all.maxByOrNull { it.after - it.before }?.takeIf { it.after - it.before >= 8 } to
        all.minByOrNull { it.after - it.before }?.takeIf { it.before - it.after >= 8 }
}

/** 三顿各自最早、一般、最晚几点；一顿刷几次卡按第一次算，记到不满 20 天的那顿不说。 */
internal fun mealClocks(visits: List<MealVisit>): List<MealClock> = MEAL_HOURS.keys.mapNotNull { slot ->
    val minutes = visits.filter { it.slot == slot }.groupBy { it.date }.map { (_, same) -> same.minOf { it.minute } }
    if (minutes.size < 20) null else MealClock(slot, minutes.min(), minutes.sum() / minutes.size, minutes.max())
}

internal fun mealReceipt(txs: List<Transaction>, least: Int): MealReceipt? {
    val all = meals(txs)
    if (all.size < least) return null
    val lines = all.groupBy { canteenOf(it.displayMerchant) }
        .map { (name, same) -> ReceiptLine(name, same.size, same.sumOf { -it.amount }) }.sortedByDescending { it.count }
    val rest = lines.drop(RECEIPT_LINES)
    return MealReceipt(
        lines = lines.take(RECEIPT_LINES),
        others = rest.takeIf { it.isNotEmpty() }?.let { ReceiptLine("其他 ${it.size} 处", it.sumOf { line -> line.count }, it.sumOf { line -> line.amount }) },
        count = all.size,
        amount = all.sumOf { -it.amount },
    )
}

private const val MONTH_LEAST = 5
private const val RECEIPT_LINES = 7
