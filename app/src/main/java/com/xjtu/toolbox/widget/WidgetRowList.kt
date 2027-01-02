package com.xjtu.toolbox.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.xjtu.toolbox.MainActivity
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.restoreIfNeeded
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.inbox.InboxRules
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.todoCardRouteId
import com.xjtu.toolbox.notification.NoticeCard

/**
 * 待办、通知小组件的那几行。放得下就直接排在卡片里，空白处点了照样进应用；
 * 放不下才换成能上下滑的列表（列表会接走整块触摸，空白处点不到卡片）。
 *
 * 列表里的点击由桌面拼出来，只收「点的是哪一条」，打开哪一页在 [routeOf] 里按本机数据查，不信桌面给的地址。
 */
internal object WidgetRowList {
    const val OPEN_TODO = "com.xjtu.toolbox.widget.OPEN_TODO_ROW"
    const val OPEN_NOTICE = "com.xjtu.toolbox.widget.OPEN_NOTICE_ROW"
    const val EXTRA_KEY = "widget_row_key"

    /** 列表最多带多少行：整份内容要一次传给桌面，横竖屏各一份，不能太大。 */
    const val MAX_SCROLL_ROWS = 20

    /**
     * @param fits 卡片里放得下几行
     * @param row 第几行的样子；`scrolling` 为真时不带自己的点击，由这里统一填
     * @param key 点了之后用来认是哪一条
     */
    fun <T> bind(
        context: Context, views: RemoteViews, staticId: Int, scrollId: Int, rowId: Int,
        items: List<T>, fits: Int, action: String, requestCode: Int,
        row: (index: Int, item: T, scrolling: Boolean) -> RemoteViews, key: (T) -> String,
    ) {
        val scrolling = items.size > fits
        // 桌面在旧视图上 reapply，不清空的话新行接在旧行后面
        views.removeAllViews(staticId)
        views.setViewVisibility(staticId, if (items.isEmpty() || scrolling) View.GONE else View.VISIBLE)
        views.setViewVisibility(scrollId, if (scrolling) View.VISIBLE else View.GONE)
        if (!scrolling) {
            items.forEachIndexed { i, item -> views.addView(staticId, row(i, item, false)) }
            return
        }
        val list = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(false).setViewTypeCount(1)
        items.take(MAX_SCROLL_ROWS).forEachIndexed { i, item ->
            list.addItem(i.toLong(), row(i, item, true).apply {
                setOnClickFillInIntent(rowId, Intent().putExtra(EXTRA_KEY, key(item)))
            })
        }
        views.setRemoteAdapter(scrollId, list.build())
        views.setPendingIntentTemplate(
            scrollId,
            PendingIntent.getActivity(context, requestCode, MainActivity.internalLaunchIntent(context).setAction(action), PendingIntent.FLAG_MUTABLE),
        )
    }

    /** 列表里点了一行该打开的地址；不是这两种点击是 null。 */
    fun routeOf(context: Context, intent: Intent?): String? {
        if (!MainActivity.isInternalLaunchIntent(intent)) return null
        val key = intent?.getStringExtra(EXTRA_KEY)
        return when (intent?.action) {
            OPEN_TODO -> {
                AccountContext.restoreIfNeeded()
                todoRoute(key, InboxRules.todos(InboxStore.load(), System.currentTimeMillis()))
            }
            OPEN_NOTICE -> noticeRoute(key, NoticeWidgetStore.read(context).entries)
            else -> null
        }
    }

    /** 那条已经没了（办完、换了账号）就回到列表页。 */
    internal fun todoRoute(key: String?, todos: List<InboxItem>): String = todos.firstOrNull { it.id == key }.todoCardRouteId()

    internal fun noticeRoute(key: String?, entries: List<NoticeCard.Entry>): String =
        entries.firstOrNull { it.link != null && it.link == key }?.link?.let { AppRoute.Browser(it).id } ?: AppRoute.Notification.id
}
