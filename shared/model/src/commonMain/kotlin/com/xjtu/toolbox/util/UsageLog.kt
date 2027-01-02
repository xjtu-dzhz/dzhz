package com.xjtu.toolbox.util

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.venue.VenueLog
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * 札记用的按天记录，按账号分开存在本机，随存档和用户自己的 WebDAV 同步走。
 *
 * 一份是一台设备一个月的一项记录，键为 `记录|设备|yyyy-MM`，值为 `日 → 项 → 数`。
 * 每台设备只写自己的那几份，同步时不会互相覆盖，用的时候几台加在一起。
 *
 * 今天和昨天的先放在 [RECENT]，不同步，之后再并过去：打开一次盒子就要记一笔，直接记进同步的那份，
 * 每次自动同步都得重新上传整个快照。昨天的也要等，凌晨四点前的使用还算在前一天。
 *
 * 清空时在同步的那份里留一个日期（[CLEARED] 加设备编号，几台都清过以最晚的为准），那天和以前的一律不算：
 * 别的设备当时可能正好有新的一份没同步，光删掉会被它带回来。
 */
object UsageLog {
    /** 每天第一次、最后一次用盒子的时刻和前台时长，写法见 [AppSession]。 */
    const val DAY = "day"

    /** 那天用的小岱形象 `pidai:<角色>` 和主题 `theme:<主题>`。 */
    const val LOOK = "look"

    /** 点开的通知来自哪个来源（项 = `NotificationSource` 的名字）。 */
    const val NOTICES = "notices"

    /** 标过「我坐这儿」的教室。 */
    const val STUDY_ROOMS = "study_rooms"

    /** 每晚几点放下手机，见 [PhoneRest]。 */
    const val PHONE_OFF = "phone_off"

    // 年度札记到次年 12 月 25 日还能重算，要用到前一年 1 月的记录
    const val KEEP_DAYS = 760

    private const val STORE = "usage_log"
    private const val RECENT = "usage_recent"
    private const val DEVICE_STORE = "usage_device"
    private const val DEVICE_ID = "id"
    private const val CLEARED = "cleared|"

    /** 分设备之前的计数，见 [DailyCounters]；前四份还有没认出账号时另放的。 */
    private val countersBefore = listOf("app_usage", "game_playtime", "zyxf_usage", "room_queries", "agent_usage")
    private val countersWaiting = countersBefore - "agent_usage"
    private val lock = Any()

    data class Row(val device: String, val date: LocalDate, val item: String, val amount: Long)

    private fun store(account: String) = keyValueStore(STORE + AccountContext.suffixFor(account))
    private fun recentStore(account: String) = keyValueStore(RECENT + AccountContext.suffixFor(account))

    /** 在后台写时，[account] 要在排队之前取好，免得排队期间切了账号记到别人名下。 */
    fun add(
        name: String, item: String, amount: Long = 1, date: LocalDate = JournalClock.today(),
        account: String? = AccountContext.activeAccountId,
    ) = edit(name, date, account) { it[item] = (it[item] ?: 0L) + amount }

    /** 改本机那天的 [name]。没登录、演示账号、用户关了记录时不记；写不进去就少这一笔，不影响正在做的事。 */
    fun edit(name: String, date: LocalDate, account: String?, change: (MutableMap<String, Long>) -> Unit) {
        if (account == null || account == DEMO_ACCOUNT_ID || !SettingsStore().yearRecords) return
        if (!counts(date, clearedThrough(account))) return
        runCatching { synchronizedBlock(lock) {
            settle(account)
            val recent = date >= settledBefore()
            val store = if (recent) recentStore(account) else store(account)
            val key = if (recent) name else monthKey(name, date)
            val day = if (recent) date.toString() else date.dayText()
            val days = parse(store.getString(key)).toMutableMap()
            days[day] = days[day].orEmpty().toMutableMap().also(change)
            store.putString(key, encode(days))
        } }.onFailure { Log.w("UsageLog", "$name 没记下", it) } // l10n-ignore
    }

    /** 清空过的话，是哪天清的：那天和以前的都不算。 */
    internal fun clearedThrough(account: String): LocalDate? = store(account).let { store ->
        store.keys().filter { it.startsWith(CLEARED) }
            .mapNotNull { key -> runCatching { LocalDate.parse(store.getString(key).orEmpty()) }.getOrNull() }.maxOrNull()
    }

    internal fun counts(date: LocalDate, cleared: LocalDate?) = cleared == null || date > cleared

    /** [from]..[to] 之间的 [name]（null 是全部），各台设备分开列。 */
    fun rows(name: String?, from: LocalDate, to: LocalDate, account: String? = AccountContext.activeAccountId): List<Row> {
        if (account == null) return emptyList()
        val cleared = clearedThrough(account)
        return synchronizedBlock(lock) {
            runCatching { settle(account) }
            val store = store(account)
            val settled = store.keys().sorted().flatMap { key ->
                val parts = key.split('|')
                if (parts.size != 3 || name != null && parts[0] != name) emptyList()
                else parse(store.getString(key)).flatMap { (day, items) -> rowsOf(parts[1], "${parts[2]}-$day", items) }
            }
            val recent = recentStore(account)
            settled + (if (name == null) recent.keys() else setOf(name))
                .flatMap { parse(recent.getString(it)).entries }.flatMap { (date, items) -> rowsOf(THIS_DEVICE, date, items) }
        }.filter { it.date in from..to && counts(it.date, cleared) }
    }

    /** [from]..[to] 之间有记录的天数，不分是哪一项。 */
    fun recordedDays(from: LocalDate, to: LocalDate, account: String): Int = rows(null, from, to, account).distinctBy { it.date }.size

    /** [account] 今天和以前的札记记录全部清掉，包括分设备之前的计数和场馆预约，明天起重新记。写不进去会抛。 */
    fun clear(account: String) = synchronizedBlock(lock) {
        store(account).putStringDurably(CLEARED + deviceId(), JournalClock.today().toString())
        recentStore(account).clear()
        VenueLog.clear(account)
        countersWaiting.forEach { keyValueStore(it).clear(); keyValueStore(it + AccountContext.suffixFor(null)).clear() }
        dropOld(account, clearing = true)
    }

    /** 把前天和更早的并进各月那份。照原样写过去再删，中途被杀掉重来一遍结果也一样。 */
    private fun settle(account: String) {
        val recent = recentStore(account)
        val before = settledBefore().toString()
        for (name in recent.keys()) {
            val days = parse(recent.getString(name))
            val done = days.filterKeys { it < before }
            if (done.isEmpty()) continue
            val store = store(account)
            for ((month, inMonth) in done.entries.groupBy { it.key.take(MONTH_LENGTH) }) {
                val key = monthKey(name, LocalDate.parse("$month-01"))
                val merged = parse(store.getString(key)) + inMonth.associate { it.key.drop(MONTH_LENGTH + 1) to it.value }
                store.putStringDurably(key, encode(merged))
            }
            recent.putString(name, encode(days - done.keys))
            dropOld(account, clearing = false)
        }
    }

    private fun settledBefore(): LocalDate = JournalClock.today().minus(1, DateTimeUnit.DAY)

    /**
     * 去掉太久以前的和清空过的。清空过的留下空的月份而不删键，删得多了，别的设备同步时会停下来要用户确认。
     * 平时只改本机的那几份：改了别的设备的，会盖掉它刚并进去、还没同步过来的。[clearing] 是用户正在清空，
     * 这时各台的内容都在清空的日期以内。
     */
    private fun dropOld(account: String, clearing: Boolean) {
        val store = store(account)
        val months = store.keys().filter { it.count { c -> c == '|' } == 2 }
        val oldest = JournalClock.keepSince()?.toString().orEmpty().take(MONTH_LENGTH)
        months.filter { it.substringAfterLast('|') < oldest }.forEach(store::remove)
        val cleared = clearedThrough(account)?.toString() ?: return
        for (key in months) {
            val month = key.substringAfterLast('|')
            if (month < oldest || month > cleared) continue
            if (!clearing && "|${deviceId()}|" !in key) continue
            store.dropFrom(key, parse(store.getString(key))) { "$month-$it" <= cleared }
        }
        for (name in countersBefore) {
            val before = keyValueStore(name + AccountContext.suffixFor(account))
            val days = before.getString(COUNTS)?.let { runCatching { AppJson.decodeFromString<Map<String, Long>>(it) }.getOrNull() } ?: continue
            before.dropFrom(COUNTS, days) { it.first().isDigit() && it.substringBefore('|') <= cleared }
        }
    }

    private inline fun <reified V> KeyValueStore.dropFrom(key: String, saved: Map<String, V>, old: (String) -> Boolean) {
        val kept = saved.filterKeys { !old(it) }
        if (kept.size < saved.size) putString(key, AppJson.encodeToString(kept))
    }

    private fun rowsOf(device: String, date: String, items: Map<String, Long>): List<Row> {
        val parsed = runCatching { LocalDate.parse(date) }.getOrNull() ?: return emptyList()
        return items.map { (item, amount) -> Row(device, parsed, item, amount) }
    }

    private fun monthKey(name: String, date: LocalDate) = "$name|${deviceId()}|${date.toString().take(MONTH_LENGTH)}"
    private fun LocalDate.dayText() = toString().drop(MONTH_LENGTH + 1)

    private fun parse(saved: String?): Map<String, Map<String, Long>> =
        saved?.let { runCatching { AppJson.decodeFromString<Map<String, Map<String, Long>>>(it) }.getOrNull() }.orEmpty()

    private fun encode(days: Map<String, Map<String, Long>>): String = AppJson.encodeToString(days)

    /** 这台设备的编号，随机生成，不进存档：带到别的设备上，两台就会写同一份。小游戏的战绩也按它分开记。 */
    @OptIn(ExperimentalUuidApi::class)
    fun deviceId(): String {
        val store = keyValueStore(DEVICE_STORE)
        return store.getString(DEVICE_ID) ?: Uuid.random().toHexString().take(8).also { id ->
            // 只读运行（数据目录被另一个实例占着）时写不了盘，先在内存里用着
            runCatching { store.putStringDurably(DEVICE_ID, id) }.onFailure { store.putString(DEVICE_ID, id) }
        }
    }

    private const val MONTH_LENGTH = 7
    private const val COUNTS = "counts"
    private const val THIS_DEVICE = ""
}
