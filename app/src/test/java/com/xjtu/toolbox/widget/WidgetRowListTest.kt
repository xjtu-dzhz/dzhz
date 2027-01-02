package com.xjtu.toolbox.widget

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import com.xjtu.toolbox.MainActivity
import com.xjtu.toolbox.R
import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.NoticeCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetRowListTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val now = 1_800_000_000_000L

    private fun todos(n: Int) = List(n) { InboxItem("t$it", InboxCategories.SELF, "我的待办", "第 $it 件", time = now, route = if (it == 1) AppRoute.Coupon.id else null) }

    private fun build(n: Int, rowClicks: Boolean = true) = TodoWidgetUpdater.buildContent(context, todos(n), now, 260f, 180f, 1f, rowClicks)

    @Test
    fun `放得下直接排开，放不下才换成能滑的列表`() {
        val host = AppWidgetHostView(context)
        // reapply 从父容器认出是桌面，才给列表装内容
        val view = build(2).apply(context, host).also(host::addView)
        val fixed = view.findViewById<ViewGroup>(R.id.widget_todo_list)
        val scroll = view.findViewById<ListView>(R.id.widget_todo_scroll)
        assertEquals(View.VISIBLE to View.GONE, fixed.visibility to scroll.visibility)
        assertEquals(2, fixed.childCount)

        build(9).reapply(context, view)
        assertEquals(View.GONE to View.VISIBLE, fixed.visibility to scroll.visibility)
        assertEquals(0, fixed.childCount)
        assertEquals(9, scroll.adapter.count)

        build(30).reapply(context, view)
        assertEquals("一次传给桌面的不能太多", WidgetRowList.MAX_SCROLL_ROWS, scroll.adapter.count)

        build(0).reapply(context, view)
        assertEquals(View.GONE to View.GONE, fixed.visibility to scroll.visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.widget_todo_empty).visibility)
    }

    @Test
    fun `叠卡里的那一页不用列表`() {
        val view = build(9, rowClicks = false).apply(context, AppWidgetHostView(context))
        assertEquals(View.GONE, view.findViewById<View>(R.id.widget_todo_scroll).visibility)
    }

    @Test
    fun `点哪条进哪条，认不出的回列表页`() {
        assertEquals(AppRoute.Coupon.id, WidgetRowList.todoRoute("t1", todos(3)))
        assertEquals(AppRoute.Inbox.id, WidgetRowList.todoRoute("t9", todos(3)))
        val entries = listOf(NoticeCard.Entry("放假", null, "https://dean.xjtu.edu.cn/1", null))
        assertEquals(AppRoute.Browser("https://dean.xjtu.edu.cn/1").id, WidgetRowList.noticeRoute("https://dean.xjtu.edu.cn/1", entries))
        assertEquals(AppRoute.Notification.id, WidgetRowList.noticeRoute("https://evil.example", entries))
    }

    @Test
    fun `外面伪造的点击不认`() {
        val forged = Intent(WidgetRowList.OPEN_NOTICE).setClassName(context, MainActivity::class.java.name).putExtra(WidgetRowList.EXTRA_KEY, "x")
        assertNull(WidgetRowList.routeOf(context, forged))
    }
}
