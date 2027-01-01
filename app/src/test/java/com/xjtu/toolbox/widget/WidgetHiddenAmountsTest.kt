package com.xjtu.toolbox.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.xjtu.toolbox.card.CampusCardCache
import com.xjtu.toolbox.ui.PrivateThings
import com.xjtu.toolbox.util.CampusZoneId
import com.xjtu.toolbox.widget.smart.SmartArbiter
import java.time.LocalDate
import java.time.LocalTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 桌面小组件跟随「隐藏余额和成绩」（#1575）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetHiddenAmountsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now(CampusZoneId)
    private val amounts = listOf("42.50", "18.25", "4.25", "9.50", "4.50")

    @Before
    fun cacheBalance() {
        PrivateThings.hidesAmounts = false
        CampusCardCache.cardPrefs(app).edit()
            .putFloat("card_balance_cache", 42.5f)
            .putString("card_today_date", today.toString())
            .putFloat("card_today_spend_cache", 18.25f)
            .putFloat("card_today_breakfast_cache", 4.25f)
            .putFloat("card_today_lunch_cache", 9.5f)
            .putFloat("card_today_dinner_cache", 4.5f)
            .putLong("card_cache_time", today.atTime(11, 37).atZone(CampusZoneId).toInstant().toEpochMilli())
            .commit()
    }

    @After
    fun restore() {
        PrivateThings.onHidesAmountsChanged = {}
        PrivateThings.hidesAmounts = false
    }

    private fun texts(view: View): String = when (view) {
        is TextView -> view.text.toString()
        is ViewGroup -> (0 until view.childCount).joinToString("\n") { texts(view.getChildAt(it)) }
        else -> ""
    }

    private fun RemoteViews.texts() = texts(apply(app, FrameLayout(app)))

    @Test
    fun cardAndStackPagesHideEveryAmountAndShowThemAgain() {
        for (hides in listOf(false, true, false)) {
            PrivateThings.hidesAmounts = hides
            val data = CampusCardWidgetUpdater.loadContent(app)
            val pages = listOf(
                CampusCardWidgetUpdater.buildContent(app, data),
                CampusCardWidgetUpdater.buildStackPage(app, data, height = 135f, scale = 1f),
                // 矮的那种把三餐并进「今日消费」一行
                CampusCardWidgetUpdater.buildStackPage(app, data, height = 90f, scale = 1f),
            )
            for (page in pages) {
                val text = page.texts()
                for (amount in amounts) assertEquals("$amount / $text", !hides, amount in text)
                assertTrue("更新时间照常显示", "11:37" in text)
            }
        }
    }

    @Test
    fun smartCardHidesBalanceAndSpendingAndShowsThemAgain() {
        for (hides in listOf(false, true, false)) {
            PrivateThings.hidesAmounts = hides
            val card = SmartArbiter.card(SmartWidgetUpdater.factsOf(app, today.atTime(LocalTime.NOON))).toString()
            for (amount in listOf("42.50", "18.25")) assertEquals(card, !hides, amount in card)
        }
    }

    @Test
    fun changingTheSettingRedrawsWidgetsRightAway() {
        val broadcasts = mutableListOf<Intent>()
        val context = object : ContextWrapper(app) {
            override fun sendBroadcast(intent: Intent) { broadcasts += intent }
        }
        val id = 7
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        widgets.addBoundWidget(id, AppWidgetProviderInfo().apply {
            provider = ComponentName(app, CampusCardWidgetProvider::class.java)
        })
        PrivateThings.onHidesAmountsChanged = { refreshAmountWidgets(context) }

        fun awaitBalance(shown: Boolean) {
            val deadline = System.nanoTime() + 20_000_000_000L
            fun text() = widgets.getViewFor(id)?.let(::texts).orEmpty()
            while (System.nanoTime() < deadline && (text().isEmpty() || ("42.50" in text()) != shown)) Thread.sleep(20)
            assertTrue("小组件没有重画", text().isNotEmpty())
            assertEquals(shown, "42.50" in text())
        }
        PrivateThings.hidesAmounts = true
        awaitBalance(shown = false)
        PrivateThings.hidesAmounts = false
        awaitBalance(shown = true)

        assertEquals(List(2) { SmartWidgetUpdater.ACTION_REFRESH }, broadcasts.map { it.action })
        assertTrue(broadcasts.all { it.getBooleanExtra(SmartWidgetUpdater.EXTRA_REDRAW_ONLY, false) })
    }
}
