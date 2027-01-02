package com.xjtu.toolbox.util

import com.xjtu.toolbox.platform.keyValueStore
import kotlin.math.abs
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus

/**
 * 札记用的时间。手机时间随手就能改，而札记的记录要留两年：记错了日子、当成过期删掉，以后都补不回来。
 * 所以打开盒子时向官网对一次（见 `checkJournalClock`），记下手机差多少；札记要知道今天几号、几点，都从这里取。
 *
 * 提醒和闹钟不用它：系统按手机时间响，两边混着用反而会响错。
 */
object JournalClock {
    private const val OFFSET = "clock_offset"
    private const val CONFIRMED = "clock_confirmed"

    /** 差这么点不改，免得和手机上看到的钟点对不上。 */
    private const val TOLERANCE_MS = 5 * 60_000L
    private const val DAY_MS = 24 * 60 * 60_000L

    /** 只管这台设备，不进存档和同步。 */
    private val store get() = keyValueStore("usage_device")

    /** 官网此刻是 [serverMs]，手机上是 [deviceMs]。 */
    fun checked(serverMs: Long, deviceMs: Long) {
        val offset = serverMs - deviceMs
        store.putLong(OFFSET, if (abs(offset) < TOLERANCE_MS) 0 else offset)
        store.putLong(CONFIRMED, serverMs)
        checks.update { it + 1 }
    }

    /** 每对好一次加一。开着的页面据此重算今天几号。 */
    val checks = MutableStateFlow(0)

    /**
     * 手机上现在是 [deviceMs] 时，实际的时刻。没联网时按上次对出来的差算；之后手机时间又被改过，那个差就不对了，
     * 好在时间不会倒流：算出来早于上次对好的那一刻就不信，改看手机的，也早就停在那一刻。
     * 手机慢了一天以上、现在却已经过了那一刻，也当成是调回来了：每次打开都会对，慢着走不到那么远。
     */
    fun nowMs(deviceMs: Long = Clock.System.now().toEpochMilliseconds()): Long {
        val confirmed = store.getLong(CONFIRMED, 0)
        val offset = store.getLong(OFFSET, 0)
        val earliest = confirmed - TOLERANCE_MS
        return when {
            deviceMs + offset >= earliest && !(offset > DAY_MS && deviceMs >= earliest) -> deviceMs + offset
            deviceMs >= earliest -> deviceMs
            else -> confirmed
        }
    }

    /** 手机上早些时候记下的 [deviceMs]，按现在差多少挪过去。不能直接给 [nowMs]，它不认对好之前的时刻。 */
    fun alignMs(deviceMs: Long): Long = Clock.System.now().toEpochMilliseconds().let { deviceMs + nowMs(it) - it }

    fun now(): LocalDateTime = campusDateTimeOf(nowMs())

    fun today(): LocalDate = now().date

    /** 上次对出来手机时间不准。 */
    val off: Boolean get() = store.getLong(OFFSET, 0) != 0L

    /** 记录留到哪天，更早的可以删。只认官网确认过的时间，一次都没对上就是 null，先都留着。 */
    fun keepSince(): LocalDate? =
        store.getLong(CONFIRMED, 0).takeIf { it > 0 }?.let { campusDateTimeOf(it).date.minus(UsageLog.KEEP_DAYS, DateTimeUnit.DAY) }
}
