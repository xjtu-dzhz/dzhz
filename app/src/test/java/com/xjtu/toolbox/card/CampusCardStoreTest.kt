package com.xjtu.toolbox.card

import android.app.Application
import android.content.Context
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CampusCardStoreTest {
    @Test
    fun transactionsOnlyPreserveSnapshotAndIndependentBalanceTimestamps() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = appCampusCardStore(context)
        val account = "student-a"
        val today = todayOnCampus()
        val from = today.minus(6, DateTimeUnit.DAY)
        val old = CampusCardSnapshot(CardInfo(name = "A", balance = 51.0), savedAt = 1_000L)
        context.getSharedPreferences("campus_card_data_cache" + AccountContext.suffixFor(account), Context.MODE_PRIVATE)
            .edit().putString("snapshot", AppJson.encodeToString(old)).apply()
        val prefs = CampusCardCache.cardPrefs(context, account)
        prefs.edit().putFloat("card_balance_cache", 32f).putString("card_name_cache", "B")
            .putLong("card_cache_time", 2_000L).apply()
        val recent = List(7) { days ->
            Transaction(time = "${today.minus(days, DateTimeUnit.DAY)} 12:00:00", amount = -8.0)
        }

        store.persistTransactions(recent, from, today, account)
        val snapshot = requireNotNull(store.load(account))
        assertEquals(old.cardInfo, snapshot.cardInfo)
        assertEquals(old.savedAt, snapshot.savedAt)
        assertEquals(recent, snapshot.transactions)
        assertEquals(from.toString(), snapshot.rangeStart)
        assertEquals(today.toString(), snapshot.rangeEnd)
        assertEquals(true, snapshot.transactionsComplete)
        assertEquals(32f, prefs.getFloat("card_balance_cache", -1f), 0f)
        assertEquals("B", prefs.getString("card_name_cache", null))
        assertEquals(2_000L, prefs.getLong("card_cache_time", 0L))
        assertEquals(8f, prefs.todayCardFloat("card_today_spend_cache"), 0f)
        assertEquals(8f, prefs.todayCardFloat("card_today_lunch_cache"), 0f)
        assertEquals(8f, prefs.getFloat("card_daily_rate_cache", -1f), 0f)

        store.persistTransactions(emptyList(), from, today.minus(1, DateTimeUnit.DAY), account)
        assertEquals(snapshot, store.load(account))
        assertEquals(8f, prefs.todayCardFloat("card_today_spend_cache"), 0f)
    }

    @Test
    fun shorterRangeKeepsLongerHistoryAndPastRangeExtendsIt() = runBlocking {
        val store = appCampusCardStore(RuntimeEnvironment.getApplication())
        val account = "student-c"
        val today = todayOnCampus()
        fun tx(daysAgo: Int) = Transaction(time = "${today.minus(daysAgo, DateTimeUnit.DAY)} 12:00:00", amount = -8.0)
        val monthAgo = today.minus(30, DateTimeUnit.DAY)
        store.persist(CardInfo(balance = 50.0), listOf(tx(0), tx(20)), monthAgo, today, account)
        store.persist(CardInfo(balance = 42.0), listOf(tx(0)), today.minus(6, DateTimeUnit.DAY), today, account)

        val kept = requireNotNull(store.load(account))
        assertEquals(42.0, kept.cardInfo.balance, 0.0)
        assertEquals(monthAgo.toString(), kept.rangeStart)
        assertEquals(listOf(tx(0), tx(20)), kept.transactions)

        store.persist(CardInfo(balance = 42.0), listOf(tx(40)), today.minus(60, DateTimeUnit.DAY), today.minus(31, DateTimeUnit.DAY), account)
        val longer = requireNotNull(store.load(account))
        assertEquals(today.minus(60, DateTimeUnit.DAY).toString(), longer.rangeStart)
        assertEquals(today.toString(), longer.rangeEnd)
        assertEquals(listOf(tx(0), tx(20), tx(40)), longer.transactions)
    }

    @Test
    fun noSnapshotStillUpdatesSpendingWithoutInventingABalance() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = appCampusCardStore(context)
        val account = "student-b"
        val today = todayOnCampus()
        val tx = Transaction(time = "$today 12:00:00", amount = -9.0)
        store.persistTransactions(listOf(tx), today, today, account)

        val prefs = CampusCardCache.cardPrefs(context, account)
        assertEquals(9f, prefs.todayCardFloat("card_today_spend_cache"), 0f)
        assertFalse(prefs.contains("card_balance_cache"))
        assertFalse(prefs.contains("card_cache_time"))
        assertNull(store.load(account))
    }
}
