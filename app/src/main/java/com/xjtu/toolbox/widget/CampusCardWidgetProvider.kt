package com.xjtu.toolbox.widget

import com.xjtu.toolbox.account.restoreIfNeeded

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.xjtu.toolbox.MainActivity
import com.xjtu.toolbox.R
import com.xjtu.toolbox.card.todaySummaryOf
import com.xjtu.toolbox.demo.DemoFlag
import com.xjtu.toolbox.demo.DummyStudent
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.util.RequestCodes

object CampusCardWidgetUpdater {
    private val publishLock = Any()
    fun requestUpdate(context: Context, renderOnly: Boolean = false) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
            ComponentName(context, CampusCardWidgetProvider::class.java)
        )
        if (ids.isNotEmpty()) {
            update(context, manager, ids)
        }
        // 智能卡片里的余额也来自这份缓存
        SmartWidgetUpdater.requestUpdate(context, renderOnly)
    }

    fun update(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        com.xjtu.toolbox.account.AccountContext.restoreIfNeeded()
        val session = DemoFlag.session
        val demo = session.active
        val prefs = if (demo) null else com.xjtu.toolbox.card.CampusCardCache.cardPrefs(context)
        val demoSpend = if (demo) todaySummaryOf(DummyStudent.transactionsOn(com.xjtu.toolbox.util.todayOnCampus())) else null
        val balance = if (demo) DummyStudent.cardInfo.balance.toFloat() else prefs?.getFloat("card_balance_cache", -1f) ?: -1f
        val todaySpend = demoSpend?.total?.toFloat() ?: prefs?.getFloat("card_today_spend_cache", -1f) ?: -1f
        val breakfast = demoSpend?.breakfast?.toFloat() ?: prefs?.getFloat("card_today_breakfast_cache", -1f) ?: -1f
        val lunch = demoSpend?.lunch?.toFloat() ?: prefs?.getFloat("card_today_lunch_cache", -1f) ?: -1f
        val dinner = demoSpend?.dinner?.toFloat() ?: prefs?.getFloat("card_today_dinner_cache", -1f) ?: -1f
        val cacheTime = prefs?.getLong("card_cache_time", 0L) ?: 0L

        val balanceText = formatMoney(balance)
        val todayText = formatMoney(todaySpend)
        val breakfastText = formatMealMoney(breakfast)
        val lunchText = formatMealMoney(lunch)
        val dinnerText = formatMealMoney(dinner)
        val updateTimeText = if (cacheTime == 0L) "--:--" else {
            com.xjtu.toolbox.util.campusClockText(cacheTime)
        }

        val launchIntent = MainActivity.internalLaunchIntent(context, AppRoute.CampusCard.id)
        val pendingIntent = PendingIntent.getActivity(
            context,
            RequestCodes.CAMPUS_CARD_WIDGET,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        for (id in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_campus_card)
            views.setTextViewText(R.id.widget_card_balance, balanceText)
            views.setTextViewText(R.id.widget_card_today, todayText)
            views.setTextViewText(R.id.widget_card_breakfast, breakfastText)
            views.setTextViewText(R.id.widget_card_lunch, lunchText)
            views.setTextViewText(R.id.widget_card_dinner, dinnerText)
            views.setTextViewText(R.id.widget_card_update_time, updateTimeText)
            views.setOnClickPendingIntent(R.id.widget_card_root, pendingIntent)
            synchronized(publishLock) {
                if (DemoFlag.session != session) return
                appWidgetManager.updateAppWidget(id, views)
            }
        }
    }

    private fun formatMoney(value: Float): String {
        return if (value < 0f) "--" else "¥%.2f".format(value)
    }

    private fun formatMealMoney(value: Float): String {
        if (value < 0f) return "--"
        return when {
            value >= 100f -> "%.0f".format(value)
            value >= 10f -> "%.1f".format(value)
            else -> "%.2f".format(value)
        }
    }
}

class CampusCardWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateWidgetsAsync { CampusCardWidgetUpdater.update(context, appWidgetManager, appWidgetIds) }
    }
}