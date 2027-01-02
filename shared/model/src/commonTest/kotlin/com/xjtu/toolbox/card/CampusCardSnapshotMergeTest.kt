package com.xjtu.toolbox.card

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import com.xjtu.toolbox.util.JournalClock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** 学校更正过的以学校为准，学校清掉的本机留着，缺了一截的绝不能当成整段都有。 */
class CampusCardSnapshotMergeTest {
    private fun day(d: Int, month: Int = 10) = LocalDate(2026, month, d)
    private fun tx(date: LocalDate, clock: String = "12:00:00", amount: Double = -8.0) =
        Transaction(time = "$date $clock", amount = amount, description = "食堂")

    private val held = CampusCardSnapshot(CardInfo(name = "示例同学（假）", balance = 50.0), savedAt = 1_000L)
        .withTransactions(listOf(tx(day(20)), tx(day(10))), day(10), day(20))

    @Test
    fun narrowerRangeKeepsWhatWasHeldOutsideIt() {
        val merged = held.withTransactions(listOf(tx(day(22)), tx(day(20), "18:00:00"), tx(day(20))), day(18), day(22))
        assertEquals("2026-10-10", merged.rangeStart)
        assertEquals("2026-10-22", merged.rangeEnd)
        assertEquals(
            listOf("2026-10-22 12:00:00", "2026-10-20 18:00:00", "2026-10-20 12:00:00", "2026-10-10 12:00:00"),
            merged.transactions.map { it.time },
            "最新的在前，不重复",
        )
        assertEquals(emptyMap(), merged.replaced, "学校照样给的不算换掉")
        assertEquals(held.cardInfo, merged.cardInfo)
        assertEquals(1_000L, merged.savedAt)
    }

    @Test
    fun correctedTransactionReplacesTheOldOne() {
        val corrected = tx(day(20), amount = -5.0)
        val merged = held.withTransactions(listOf(corrected), day(1), day(20))
        assertEquals(listOf(corrected, tx(day(10))), merged.transactions, "20 日那笔换成更正后的，更早的学校没给，留着")
    }

    @Test
    fun emptyAnswerDoesNotEraseWhatWasHeld() {
        assertEquals(held.transactions, held.withTransactions(emptyList(), day(10), day(21)).transactions)
    }

    @Test
    fun gapOrUnfinishedLastDayIsNotStitchedTogether() {
        // 存到 20 日中午，新的从 21 日取起：20 日下午的没人取过
        val next = listOf(tx(day(22)))
        val separate = held.withTransactions(next, day(21), day(25))
        assertEquals(next, separate.transactions)
        assertEquals("2026-10-21", separate.rangeStart)
        assertEquals("2026-10-25", separate.rangeEnd)
    }

    @Test
    fun incompleteSnapshotIsReplaced() {
        val fresh = listOf(tx(day(20)))
        val merged = held.copy(transactionsComplete = false).withTransactions(fresh, day(19), day(20))
        assertEquals(fresh, merged.transactions)
        assertEquals("2026-10-19", merged.rangeStart)
        assertNotNull(merged.heldRange())
    }

    @Test
    fun pastRangeOnlyExtendsBackwards() {
        val earlier = assertNotNull(held.extendedBack(listOf(tx(day(3))), day(1), day(9)))
        assertEquals("2026-10-01", earlier.rangeStart)
        assertEquals("2026-10-20", earlier.rangeEnd)
        assertEquals(3, earlier.transactions.size)

        assertNull(held.extendedBack(listOf(tx(day(3))), day(1), day(8)), "9 日没取过，接不上")
        assertNull(held.extendedBack(emptyList(), day(12), day(15)), "已经存着的那段不动")
    }

    private fun snapshot(from: LocalDate, to: LocalDate, savedAt: Long, vararg days: LocalDate) =
        CampusCardSnapshot(CardInfo(balance = savedAt.toDouble()), savedAt = savedAt).withTransactions(days.map { tx(it) }, from, to)

    @Test
    fun twoDevicesKeepBothHistories() {
        val phone = snapshot(day(1, 1), day(20), 1_000L, day(20), day(5, 3))
        val tablet = snapshot(day(1), day(25), 2_000L, day(25), day(20))
        val merged = phone.mergedWith(tablet)
        assertEquals("2026-01-01", merged.rangeStart)
        assertEquals("2026-10-25", merged.rangeEnd)
        assertEquals(listOf(tx(day(25)), tx(day(20)), tx(day(5, 3))), merged.transactions)
        assertEquals(2_000.0, merged.cardInfo.balance, "余额取较新的")
        assertEquals(merged, tablet.mergedWith(phone), "谁合谁都一样")
        assertEquals(merged, merged.mergedWith(phone), "合过的再合一遍不变")
        assertEquals(merged, merged.mergedWith(tablet))
    }

    @Test
    fun whatTheSchoolNoLongerHasIsNotErased() {
        // 平板也选了同样长的范围，但学校已经清掉三月的，它那份里没有
        val phone = snapshot(day(1, 1), day(20), 1_000L, day(20), day(5, 3))
        val tablet = snapshot(day(1, 1), day(25), 2_000L, day(25), day(20))
        val merged = phone.mergedWith(tablet)
        assertEquals(listOf(tx(day(25)), tx(day(20)), tx(day(5, 3))), merged.transactions)
        assertEquals(merged, tablet.mergedWith(phone))
    }

    @Test
    fun correctionSurvivesSyncWithTheCopyFromBefore() {
        val cloud = held
        val corrected = tx(day(20), amount = -5.0)
        val mine = cloud.withTransactions(listOf(corrected), day(18), day(21))
        // 余额是另一台后刷的，流水还是更正前的
        val merged = mine.mergedWith(cloud.copy(savedAt = 9_000L))
        assertEquals(listOf(corrected, tx(day(10))), merged.transactions, "更正前的那笔不能又回来")
        assertEquals(merged, cloud.copy(savedAt = 9_000L).mergedWith(mine))
        assertEquals(merged, merged.mergedWith(cloud))
        // 更正过的这台之后只拉了最新几笔，另一台刚刷新过，旧的也不能赢
        val later = merged.withTransactions(listOf(tx(day(25)), corrected), day(20), day(25))
        assertEquals(1, later.mergedWith(cloud.copy(savedAt = 99_000L)).transactions.count { it.time == corrected.time })
    }

    @Test
    fun revokedTransactionDoesNotComeBack() {
        val mine = held.withTransactions(listOf(tx(day(19)), tx(day(10))), day(10), day(21))
        assertEquals(listOf(tx(day(19)), tx(day(10))), mine.mergedWith(held).transactions, "20 日那笔学校撤销了")
    }

    @Test
    fun transactionTheSchoolGivesBackIsNotErasedByTheOtherDevice() {
        val without = listOf(tx(day(19)), tx(day(10)))
        val other = held.withTransactions(without, day(10), day(21), now = 1_000L)
        val mine = other.withTransactions(listOf(tx(day(20))) + without, day(10), day(21), now = 2_000L)
        val merged = mine.mergedWith(other)
        assertEquals(1, merged.transactions.count { it == tx(day(20)) })
        assertEquals(merged, other.mergedWith(mine))
        assertEquals(merged, merged.mergedWith(other), "不来回改")
    }

    /** 手机时间调到了几个月后：只能算存到最后一笔，调回来以后中间才会去补。 */
    @Test
    fun fastPhoneClockDoesNotClaimDaysThatHaveNotHappened() {
        val today = JournalClock.today()
        val from = today.minus(40, DateTimeUnit.DAY)
        val last = today.minus(3, DateTimeUnit.DAY)
        val future = today.plus(200, DateTimeUnit.DAY)
        val saved = CampusCardSnapshot(CardInfo()).withTransactions(listOf(tx(last)), from, future)
        assertEquals(today.toString(), saved.rangeEnd)
        // 旧版已经写成未来的
        assertEquals(last, saved.copy(rangeEnd = future.toString()).heldRange()?.endInclusive)
    }

    @Test
    fun sameSavedAtPicksTheSameCardOnBothDevices() {
        val a = held.copy(cardInfo = CardInfo(balance = 1.0))
        val b = held.copy(cardInfo = CardInfo(balance = 2.0))
        assertEquals(a.mergedWith(b), b.mergedWith(a))
    }

    @Test
    fun disconnectedDevicesKeepBothAndOnlyClaimTheOlderRange() {
        val phone = snapshot(day(1, 1), day(1, 6), 1_000L, day(5, 3))
        val tablet = snapshot(day(1), day(25), 2_000L, day(25))
        val merged = phone.mergedWith(tablet)
        assertEquals(merged, tablet.mergedWith(phone))
        assertEquals("2026-01-01", merged.rangeStart)
        assertEquals("2026-06-01", merged.rangeEnd, "不把中间缺的标成已有")
        assertEquals(listOf(tx(day(25)), tx(day(5, 3))), merged.transactions, "平板那段也留着")
        assertEquals(2_000.0, merged.cardInfo.balance)
    }

    @Test
    fun deviceWithoutHistoryDoesNotEraseTheOther() {
        val phone = snapshot(day(1, 1), day(20), 1_000L, day(5, 3))
        val fresh = CampusCardSnapshot(CardInfo(balance = 9.0), savedAt = 3_000L)
        val merged = fresh.mergedWith(phone)
        assertEquals(phone.transactions, merged.transactions)
        assertEquals(9.0, merged.cardInfo.balance)
        assertEquals(merged, phone.mergedWith(fresh))
    }
}
