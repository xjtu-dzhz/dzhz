package com.xjtu.toolbox.util

import com.xjtu.toolbox.platform.keyValueStore
import kotlin.math.abs
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus

/**
 * 手账用的时间。手机时间随手就能改，而手账的记录要留两年：记错了日子、当成过期删掉，以后都补不回来。
 * 所以打开盒子时向官网对一次（见 `checkJournalClock`），记下手机差多少；手账要知道今天几号、几点，都从这里取。
 *
 * 提醒和闹钟不用它：系统按手机时间响，两边混着用反而会响错。
 */
object JournalClock {
    private const val OFFSET = "clock_offset"
    private const val CONFIRMED = "clock_confirmed"

    /** 差这么点不改，免得和手机上看到的钟点对不上。 */
    private const val TOLERANCE_MS = 5 * 60_000L

    /** 只管这台设备，不进存档和同步。 */
    private val store get() = keyValueStore("usage_device")

    /** 官网此刻是 [serverMs]，手机上是 [deviceMs]。 */
    fun checked(serverMs: Long, deviceMs: Long) {
        val offset = serverMs - deviceMs
        store.putLong(OFFSET, if (abs(offset) < TOLERANCE_MS) 0 else offset)
        store.putLong(CONFIRMED, serverMs)
    }

    /**
     * 手机上是 [deviceMs] 时，实际的时刻。没联网时按上次对出来的差算；之后手机时间又被改过，那个差就不对了，
     * 好在时间不会倒流：早于上次对好的那一刻的不取，剩下的取早的。
     */
    fun nowMs(deviceMs: Long = Clock.System.now().toEpochMilliseconds()): Long {
        val confirmed = store.getLong(CONFIRMED, 0)
        return listOf(deviceMs + store.getLong(OFFSET, 0), deviceMs).filter { it >= confirmed - TOLERANCE_MS }.minOrNull() ?: confirmed
    }

    fun now(): LocalDateTime = campusDateTimeOf(nowMs())

    fun today(): LocalDate = now().date

    /** 上次对出来手机时间不准。 */
    val off: Boolean get() = store.getLong(OFFSET, 0) != 0L

    /** 记录留到哪天，更早的可以删。只认官网确认过的时间，一次都没对上就是 null，先都留着。 */
    fun keepSince(): LocalDate? =
        store.getLong(CONFIRMED, 0).takeIf { it > 0 }?.let { campusDateTimeOf(it).date.minus(UsageLog.KEEP_DAYS, DateTimeUnit.DAY) }
}
