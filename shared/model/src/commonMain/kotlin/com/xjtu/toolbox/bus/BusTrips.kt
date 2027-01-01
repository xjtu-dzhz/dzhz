package com.xjtu.toolbox.bus

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.notification.TimedReminder
import com.xjtu.toolbox.notification.TimedReminders
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.schedule.CalendarEventOrigin
import com.xjtu.toolbox.schedule.SystemCalendarEvent
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.CampusTimeZone
import com.xjtu.toolbox.util.todayOnCampus
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable

/**
 * 用户要坐的一班车。时刻表只查得到近几天，要显示的在选的时候一起存下。
 * [aheadMinutes] 是提前多久提醒，null 是不提醒。[repeatId] 是它属于哪一条 [BusRepeat]，单次的是 null。
 */
@Serializable
data class BusTrip(val date: LocalDate, val run: BusRun, val aheadMinutes: Int? = null, val repeatId: String? = null) {
    val id: String get() = idOf(date, run)

    /** 发车时刻；认不出来是 null。 */
    val departure: Instant? get() = timeOn(run.time)

    /** 合进日程时间轴用的样子。上游多数站点没有时刻，不知道几点到的只标发车那一刻。 */
    fun toCalendarEvent(): SystemCalendarEvent? {
        val begin = departure ?: return null
        val end = run.stops.lastOrNull()?.time?.let(::timeOn)?.takeIf { it > begin } ?: begin
        return SystemCalendarEvent(
            title = "校车 ${BusRules.shortLineName(run.lineName)}", begin = begin, end = end, allDay = false,
            location = "${run.from} → ${run.to}", calendarName = "校车", origin = CalendarEventOrigin.BUS, originId = id,
        )
    }

    /** 只写发车时刻，不写还剩几分钟：系统推迟闹钟或补发时，通知会晚到。 */
    internal fun reminder(id: String = this.id): TimedReminder? {
        val ahead = aheadMinutes ?: return null
        val departs = departure ?: return null
        return TimedReminder(
            id = id, title = "校车 ${BusRules.shortLineName(run.lineName)} ${run.time} 发车", text = "${run.from} → ${run.to}",
            at = (departs - ahead.minutes).toEpochMilliseconds(), until = departs.toEpochMilliseconds(), route = "campus_bus",
        )
    }

    private fun timeOn(hhmm: String): Instant? =
        runCatching { LocalTime.parse(hhmm) }.getOrNull()?.let { LocalDateTime(date, it).toInstant(CampusTimeZone) }

    companion object {
        /** 能选的提前量（分钟）。 */
        val AHEAD_CHOICES = listOf(15, 30, 45)

        fun idOf(date: LocalDate, run: BusRun) = "bus:${date}_${run.time}_${run.lineName}_${run.plate}"
    }
}

/**
 * 按周重复的一班车：[days] 是星期几（1–7，周一是 1），从 [since] 起算。
 * 哪天坐什么由 [on] 现算，不逐天存。某一天改坐别的班次时另存一条带 [id] 的 [BusTrip]，盖过这一天。
 */
@Serializable
data class BusRepeat(
    val id: String,
    /** 车牌、座位每天不同，不存。 */
    val run: BusRun,
    val days: List<Int>,
    val since: LocalDate,
    val aheadMinutes: Int? = null,
    /** 用户取消的日子。 */
    val off: List<LocalDate> = emptyList(),
    /** 时刻表里没有这班车的日子：放假、停开。 */
    val absent: List<LocalDate> = emptyList(),
) {
    fun on(date: LocalDate): BusTrip? = BusTrip(date, run, aheadMinutes, id)
        .takeIf { date >= since && date.dayOfWeek.isoDayNumber in days && date !in off && date !in absent }
}

/** 各账号要坐的车，存在本机。提醒是其中一项设置，跟着一起排、一起撤。 */
object BusTrips {
    private const val ITEMS = "items"
    private const val REPEATS = "repeats"
    private const val CHECKED = "checked"
    private const val AHEAD = "ahead"
    private const val KEEP_DAYS = 30

    /** 重复的班次往后看几天：列表里每条只显示最近的一天，提醒也只排这么远，之后随每天的核对往后挪。 */
    private const val HORIZON_DAYS = 7
    private const val REPEAT_REMINDER = "bus_weekly:"
    private const val GONE_REMINDER = "bus_gone:"
    private val lock = Any()
    private val changes = MutableStateFlow(0)

    /** 有增减时加一，日程页据此重读。 */
    val revision = changes.asStateFlow()

    private fun store(account: String) = keyValueStore("bus_trips" + AccountContext.suffixFor(account))

    /** 单独存着的：单次的，和重复里改坐别的班次的那几天。 */
    fun all(account: String): List<BusTrip> = synchronizedBlock(lock) { read(account) }

    fun repeats(account: String): List<BusRepeat> = synchronizedBlock(lock) { readRepeats(account) }

    fun repeat(account: String, id: String?): BusRepeat? = id?.let { repeats(account).firstOrNull { item -> item.id == it } }

    /** [from] 到 [to]（含）每天要坐的车；重复的避开 [holidays]。 */
    fun between(account: String, from: LocalDate, to: LocalDate, holidays: Set<LocalDate> = emptySet()): List<BusTrip> {
        val (single, repeats) = synchronizedBlock(lock) { read(account) to readRepeats(account) }
        val inRange = single.filter { it.date in from..to }
        if (repeats.isEmpty()) return inRange
        val changed: Set<Pair<String?, LocalDate>> = single.filter { it.repeatId != null }.mapTo(HashSet()) { it.repeatId to it.date }
        val days = generateSequence(from) { it.plus(DatePeriod(days = 1)) }.takeWhile { it <= to }.filter { it !in holidays }
        return inRange + days.flatMap { date -> repeats.mapNotNull { it.on(date) }.filter { (it.repeatId to date) !in changed } }
    }

    /** [now] 之后要坐的，先发的在前；同一条重复的只给最近的一天。 */
    fun upcoming(account: String, now: Instant, today: LocalDate = todayOnCampus()): List<BusTrip> =
        between(account, today, today.plus(DatePeriod(days = HORIZON_DAYS)))
            .mapNotNull { trip -> trip.departure?.takeIf { it > now }?.let { it to trip } }.sortedBy { it.first }.map { it.second }
            .distinctBy { it.repeatId ?: it.id }

    /** 那天要坐的是不是 [run] 这班；车牌每天可能不同，按线路、起点和时刻认。 */
    fun taking(account: String, date: LocalDate, run: BusRun): BusTrip? = between(account, date, date).firstOrNull { BusRules.sameDeparture(it.run, run) }

    fun find(account: String, id: String): BusTrip? = all(account).firstOrNull { it.id == id }

    /** 加入日程，已经加过的改提醒。取消过的那天再加回来，就恢复重复。 */
    fun put(account: String, trip: BusTrip) {
        val cancelled = repeats(account).firstOrNull { trip.repeatId == null && trip.date in it.off && it.copy(off = emptyList()).on(trip.date) != null && BusRules.sameDeparture(it.run, trip.run) }
        if (cancelled != null) return updateRepeat(account, cancelled.id) { it.copy(off = it.off - trip.date) }
        update(account) { items -> items.filterNot { it.id == trip.id || (trip.repeatId != null && it.repeatId == trip.repeatId && it.date == trip.date) } + trip }
        val reminder = trip.reminder()
        if (reminder == null) TimedReminders.remove(account, trip.id) else TimedReminders.add(account, reminder)
        if (trip.repeatId != null) arrange(account)
    }

    /** 取消 [trip] 这一天；是重复的，别的日子照旧。 */
    fun cancel(account: String, trip: BusTrip) {
        drop(account) { if (trip.repeatId == null) it.id == trip.id else it.repeatId == trip.repeatId && it.date == trip.date }
        if (trip.repeatId != null) updateRepeat(account, trip.repeatId) { it.copy(off = (it.off + trip.date).distinct()) }
    }

    /** 日程里的一条只带着编号和日期。 */
    fun cancel(account: String, id: String, date: LocalDate) {
        between(account, date, date).firstOrNull { it.id == id }?.let { cancel(account, it) }
    }

    /** [trip] 那天改坐 [run]，别的日子不变；换回原来那班就去掉这天的改动。 */
    fun change(account: String, trip: BusTrip, run: BusRun) {
        val repeat = repeat(account, trip.repeatId)
        drop(account) { it.id == trip.id || (trip.repeatId != null && it.repeatId == trip.repeatId && it.date == trip.date) }
        if (repeat != null && repeat.on(trip.date) != null && BusRules.sameDeparture(repeat.run, run)) arrange(account)
        else put(account, trip.copy(run = run))
    }

    /**
     * 改 [trip] 每周在哪几天重复，空的就是不重复。返回它现在的样子，页面接着显示这一条。
     * 改之前的那天总是留着：不在所选的几天里也照坐。
     */
    fun setDays(account: String, trip: BusTrip, days: List<Int>): BusTrip {
        val old = repeat(account, trip.repeatId)
        if (days.isEmpty()) {
            if (old == null) return trip
            val single = trip.copy(repeatId = null)
            drop(account) { it.repeatId == old.id }
            saveRepeats(account) { items -> items.filterNot { it.id == old.id } }
            put(account, single)
            return single
        }
        val wanted = days.distinct().sorted()
        // 新选的几天还没核对过时刻表
        store(account).putString(CHECKED, null)
        if (old != null) {
            // 这一天原来由重复算出来，改完不在所选的几天里：单独留一条，不让它凭空消失
            if (old.on(trip.date) != null && trip.date.dayOfWeek.isoDayNumber !in wanted && all(account).none { it.repeatId == old.id && it.date == trip.date }) put(account, trip)
            updateRepeat(account, old.id) { it.copy(days = wanted) }
            return trip
        }
        val repeat = BusRepeat("${trip.date}_${trip.run.time}_${trip.run.lineName}", trip.run.copy(plate = "", seats = 0, usedSeats = 0), wanted, trip.date, trip.aheadMinutes)
        drop(account) { it.id == trip.id }
        saveRepeats(account) { items -> items.filterNot { it.id == repeat.id } + repeat }
        if (repeat.on(trip.date) == null) put(account, trip.copy(repeatId = repeat.id))
        return trip.copy(repeatId = repeat.id, run = repeat.on(trip.date)?.run ?: trip.run)
    }

    /** 改提醒；重复的，每一天都跟着改。 */
    fun setAhead(account: String, trip: BusTrip, minutes: Int?) {
        if (trip.repeatId == null) return put(account, trip.copy(aheadMinutes = minutes))
        all(account).filter { it.repeatId == trip.repeatId }.forEach { put(account, it.copy(aheadMinutes = minutes)) }
        updateRepeat(account, trip.repeatId) { it.copy(aheadMinutes = minutes) }
    }

    /**
     * 拿 [date] 的时刻表 [runs] 核对重复的班次：没有这班车的那天不进日程、不提醒，后来又有了就恢复。
     * 整天没有车的是放假，不通知。停开、改点只在当天和前一天通知：更远的时刻表可能还没排全。
     */
    fun check(account: String, date: LocalDate, runs: List<BusRun>, now: Instant = Clock.System.now(), today: LocalDate = todayOnCampus()) {
        val repeats = repeats(account)
        if (repeats.isEmpty()) return
        val gone = mutableListOf<BusTrip>()
        val checked = repeats.map { repeat ->
            val trip = repeat.copy(absent = repeat.absent - date).on(date)
            when {
                trip == null -> repeat
                runs.any { BusRules.sameDeparture(it, repeat.run) } -> repeat.copy(absent = repeat.absent - date)
                date in repeat.absent -> repeat
                else -> repeat.copy(absent = repeat.absent + date).also { gone += trip }
            }
        }
        if (checked != repeats) saveRepeats(account) { items -> items.map { item -> checked.firstOrNull { it.id == item.id }?.let { item.copy(absent = it.absent) } ?: item } }
        arrange(account)
        if (runs.isEmpty() || !TimedReminders.supported || date > today.plus(DatePeriod(days = 1))) return
        gone.forEach { trip -> goneNotice(trip, runs, now)?.let { TimedReminders.add(account, it) } }
    }

    private fun goneNotice(trip: BusTrip, runs: List<BusRun>, now: Instant): TimedReminder? {
        val departs = trip.departure?.takeIf { it > now } ?: return null
        val near = BusRules.nearby(runs, trip.run)
        return TimedReminder(
            id = "$GONE_REMINDER${trip.repeatId}:${trip.date}",
            title = "${trip.date.month.ordinal + 1}月${trip.date.day}日 ${trip.run.time} 的校车已停开或改点",
            text = "${BusRules.shortLineName(trip.run.lineName)} ${trip.run.from} → ${trip.run.to}，" +
                if (near.isEmpty()) "当日没有相近班次" else "相近班次：${near.joinToString("、") { it.time }}",
            at = now.toEpochMilliseconds(), until = departs.toEpochMilliseconds(), route = "campus_bus",
        )
    }

    /** 有重复的班次、今天还没核对过，就该去查时刻表。 */
    fun needsCheck(account: String, today: LocalDate = todayOnCampus()): Boolean =
        repeats(account).isNotEmpty() && store(account).getString(CHECKED) != today.toString()

    /** 查今明后三天的时刻表，逐天核对。没查到的下次再查。 */
    suspend fun checkNearDays(account: String, source: BusSource, today: LocalDate = todayOnCampus()) {
        if (!needsCheck(account, today)) return
        for (offset in 0..2) {
            val date = today.plus(DatePeriod(days = offset))
            check(account, date, source.runs(date), today = today)
        }
        store(account).putString(CHECKED, today.toString())
    }

    /** 按现在存着的重排重复班次的提醒。 */
    private fun arrange(account: String) {
        val today = todayOnCampus()
        val items = between(account, today, today.plus(DatePeriod(days = HORIZON_DAYS)))
            .filter { trip -> trip.repeatId != null && find(account, trip.id) == null }
            .mapNotNull { it.reminder("$REPEAT_REMINDER${it.repeatId}:${it.date}") }
        TimedReminders.replace(account, items) { it.startsWith(REPEAT_REMINDER) }
    }

    /** 上次选的提前量，新加的一班照着用；null 是上次选了不提醒。 */
    fun preferredAhead(account: String): Int? =
        (store(account).getString(AHEAD)?.toIntOrNull() ?: BusTrip.AHEAD_CHOICES.first()).takeIf { it > 0 }

    fun preferAhead(account: String, minutes: Int?) = store(account).putString(AHEAD, (minutes ?: 0).toString())

    private fun read(account: String): List<BusTrip> =
        store(account).getString(ITEMS)?.let { runCatching { AppJson.decodeFromString<List<BusTrip>>(it) }.getOrNull() }.orEmpty()

    private fun readRepeats(account: String): List<BusRepeat> =
        store(account).getString(REPEATS)?.let { runCatching { AppJson.decodeFromString<List<BusRepeat>>(it) }.getOrNull() }.orEmpty()

    private fun drop(account: String, which: (BusTrip) -> Boolean) {
        val gone = all(account).filter(which)
        if (gone.isEmpty()) return
        update(account) { items -> items.filterNot(which) }
        gone.forEach { TimedReminders.remove(account, it.id) }
    }

    private fun updateRepeat(account: String, id: String, change: (BusRepeat) -> BusRepeat) {
        saveRepeats(account) { items -> items.map { if (it.id == id) change(it) else it } }
        arrange(account)
    }

    private fun saveRepeats(account: String, change: (List<BusRepeat>) -> List<BusRepeat>) {
        val today = todayOnCampus()
        synchronizedBlock(lock) {
            val items = change(readRepeats(account)).map { item -> item.copy(off = item.off.filter { it >= today }, absent = item.absent.filter { it >= today }) }
            store(account).putString(REPEATS, if (items.isEmpty()) null else AppJson.encodeToString(items))
        }
        changes.update { it + 1 }
    }

    private fun update(account: String, change: (List<BusTrip>) -> List<BusTrip>) {
        val oldest = todayOnCampus().minus(DatePeriod(days = KEEP_DAYS))
        synchronizedBlock(lock) {
            val items = change(read(account)).filter { it.date >= oldest }
            store(account).putString(ITEMS, if (items.isEmpty()) null else AppJson.encodeToString(items))
        }
        changes.update { it + 1 }
    }
}
