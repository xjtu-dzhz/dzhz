package com.xjtu.toolbox.util

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.settings.SettingsStore
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus

enum class ScreenChange {
    ON, OFF, LOCKED, UNLOCKED,

    /** 关机或开机。没电、重启时来不及记熄屏，正用着的那一段不知道停在几点。 */
    POWER,
}

class ScreenMoment(val atMs: Long, val change: ScreenChange)

/** 系统留着的亮屏、熄屏和解锁时刻。只有安卓给得出来，别的端不接。 */
interface PhoneRestSource {
    /** 这台手机第一次装上盒子的时刻，更新不改。 */
    val installedAtMs: Long get() = 0

    /** 用户在系统里给了「使用情况访问权限」。 */
    fun allowed(): Boolean

    /** 打开系统里给权限的那一页。 */
    fun openSettings()

    /** 设了锁屏。没设的手机亮屏就能用，等不到解锁。 */
    fun hasLock(): Boolean

    /** [fromMs] 以来还留着的，按先后排。 */
    fun moments(fromMs: Long): List<ScreenMoment>

    /** 用户开了或关了这项记录：据此排上或撤掉每天一次的后台任务。 */
    fun switched(on: Boolean)
}

/**
 * 每晚几点放下手机，给年度札记用。默认关着，用户单独打开才记；只看屏幕和锁，不看用了哪些应用。
 * 系统只留最近几天，所以平时就要取：回到前台时和每天的后台任务里各取一次，没用盒子的那几天一次补上。
 */
object PhoneRest {
    /** 各端启动时接上；null 是这一端做不到，入口都不出现。 */
    @Volatile
    var source: PhoneRestSource? = null

    /** 用户打开了，系统也还允许。 */
    val on: Boolean get() = SettingsStore().phoneRest && source?.allowed() == true

    /** 打开，并把系统还留着的这几天先取回来；没给权限时什么都不做，返回 false。 */
    fun turnOn(account: String?): Boolean {
        val source = source?.takeIf { it.allowed() } ?: return false
        SettingsStore().phoneRest = true
        source.switched(true)
        take(account, leastGapMs = 0)
        return true
    }

    fun turnOff() {
        SettingsStore().phoneRest = false
        source?.switched(false)
    }

    /**
     * 离上次取满 [leastGapMs] 才取。往回多看一天：上次取的时候手机多半正用着，那一段还没结束。
     * 手机时间不准时不取，系统记的时刻也跟着不准。
     * 关着的那段时间、别的账号登录着的时候，都不补：换了账号或重新打开，从当下开始。
     */
    fun take(account: String?, leastGapMs: Long = LEAST_GAP_MS, nowMs: Long = Clock.System.now().toEpochMilliseconds()) {
        val settings = SettingsStore()
        val before = settings.phoneRestOwner
        if (account == null || account == DEMO_ACCOUNT_ID || !settings.yearRecords || !on || JournalClock.off) {
            if (before != null) settings.phoneRestSince = nowMs
            return
        }
        // 只用来认出换没换账号，不留学号
        val owner = Sha256.hex(account.encodeToByteArray()).take(8)
        if (owner != before) {
            if (before != null) settings.phoneRestSince = nowMs
            settings.phoneRestTakenAt = 0
            // 放在最后：后台任务可能正好也在取，先认成新账号会拿旧的起点去补
            settings.phoneRestOwner = owner
        }
        val last = settings.phoneRestTakenAt.takeIf { it in 1..nowMs }
        if (last != null && nowMs - last < leastGapMs) return
        val source = source ?: return
        // 手机时间往回调过：从现在算起，不往前补，前面可能是别的账号的
        if (settings.phoneRestSince > nowMs) settings.phoneRestSince = nowMs
        val from = maxOf((last ?: (nowMs - FIRST_LOOK_MS)) - DAY_MS, settings.phoneRestSince)
        val moments = runCatching { source.moments(from) }.getOrNull() ?: return
        for ((night, minute) in nights(moments, source.hasLock())) {
            UsageLog.edit(UsageLog.PHONE_OFF, night, account) { it[MINUTE] = maxOf(it[MINUTE] ?: 0L, minute.toLong()) }
        }
        settings.phoneRestTakenAt = nowMs
    }

    /** [from]..[to] 每晚放下手机的时刻，从那天零点数起的分钟，过了零点的超过 1440。几台手机取最晚的。 */
    fun between(from: LocalDate, to: LocalDate, account: String? = AccountContext.activeAccountId): Map<LocalDate, Int> =
        UsageLog.rows(UsageLog.PHONE_OFF, from, to, account).filter { it.item == MINUTE }
            .groupBy({ it.date }, { it.amount.toInt() }).mapValues { (_, minutes) -> minutes.max() }

    /** 昨晚放下手机的时刻，写成「2:13」；没有记录是 null。 */
    fun lastNight(account: String?, now: LocalDateTime = JournalClock.now()): String? {
        val night = nightOf(now).minus(1, DateTimeUnit.DAY)
        return between(night, night, account)[night]?.let(::clock)
    }

    fun clock(minute: Int): String = "${minute / 60 % 24}:${(minute % 60).toString().padStart(2, '0')}"

    /**
     * 每晚最后一次用手机停在几点。用手机是解了锁、亮着屏的一段，不满 [LEAST_USE_MS] 的是看一眼时间，不算。
     * 一晚从 21 点到次日 4 点半，这段里没用过就没有这一晚；用过了 4 点半的按 4 点半记。
     */
    internal fun nights(moments: List<ScreenMoment>, hasLock: Boolean): Map<LocalDate, Int> {
        val nights = mutableMapOf<LocalDate, Int>()
        var locked = hasLock
        var lit = false
        var since: Long? = null
        for (moment in moments) {
            when (moment.change) {
                ScreenChange.ON -> lit = true
                ScreenChange.OFF -> lit = false
                ScreenChange.LOCKED -> locked = true
                ScreenChange.UNLOCKED -> {
                    locked = false
                    lit = true
                }
                ScreenChange.POWER -> {
                    locked = hasLock
                    lit = false
                    since = null
                }
            }
            if (lit && !locked) {
                if (since == null) since = moment.atMs
                continue
            }
            val start = since ?: continue
            since = null
            if (moment.atMs - start < LEAST_USE_MS) continue
            val night = nightOf(campusDateTimeOf(start))
            val midnight = campusEpochMsOf(LocalDateTime(night, LocalTime(0, 0)))
            val minute = ((moment.atMs - midnight) / 60_000).coerceAtMost(NIGHT_ENDS.toLong()).toInt()
            if (minute >= NIGHT_STARTS) nights[night] = maxOf(nights[night] ?: 0, minute)
        }
        return nights
    }

    /** 4 点半之前还算前一天的晚上。 */
    private fun nightOf(at: LocalDateTime): LocalDate =
        if (at.hour * 60 + at.minute < NIGHT_ENDS - DAY_MINUTES) at.date.minus(1, DateTimeUnit.DAY) else at.date

    private const val MINUTE = "minute"
    private const val DAY_MINUTES = 24 * 60
    private const val NIGHT_STARTS = 21 * 60
    private const val NIGHT_ENDS = 28 * 60 + 30
    private const val LEAST_USE_MS = 60_000L
    private const val LEAST_GAP_MS = 60 * 60_000L
    private const val DAY_MS = 24 * 60 * 60_000L

    /** 第一次打开往回看多久；系统留不了这么多天，有多少取多少。 */
    private const val FIRST_LOOK_MS = 10 * DAY_MS
}
