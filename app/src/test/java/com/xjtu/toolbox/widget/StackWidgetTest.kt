package com.xjtu.toolbox.widget

import android.appwidget.AppWidgetHostView
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.StackView
import android.widget.TextView
import com.xjtu.toolbox.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class StackWidgetTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val selected = listOf(StackWidgetCard.TODO, StackWidgetCard.BALANCE)

    @Test
    fun savesAnIndependentSubsetAndOrderForEachWidget() {
        StackWidgetPreferences(context).apply {
            save(101, selected)
            save(102, selected.reversed())
            assertEquals(selected, cards(101))
            assertEquals(selected.reversed(), cards(102))
            restore(intArrayOf(101, 102), intArrayOf(102, 103))
            assertEquals(StackWidgetCard.entries, cards(101))
            assertEquals(selected, cards(102))
            assertEquals(selected.reversed(), cards(103))
            remove(intArrayOf(102))
            assertEquals(StackWidgetCard.entries, cards(102))
        }
        assertEquals(selected, StackWidgetCard.decode("todo,unknown,balance,todo"))
        assertNull(StackWidgetCard.fromKey("settings"))
    }

    @Test
    fun remoteViewsRenderAndAdvanceInTheConfiguredOrder() {
        val cards = mapOf(
            StackWidgetCard.TODO to StackWidgetUpdater.CardText("实验报告", "今天 22:00"),
            StackWidgetCard.BALANCE to StackWidgetUpdater.CardText("¥42.00", ""),
        )
        val view = StackWidgetUpdater.build(context, 101, selected, cards)
            .apply(context, AppWidgetHostView(context))
        val stack = view.findViewById<StackView>(R.id.widget_stack_pages)
        assertEquals(2, stack.adapter.count)
        fun currentText(): String {
            val card = stack.adapter.getItem(stack.displayedChild) as RemoteViews
            return card.apply(context, FrameLayout(context))
                .findViewById<TextView>(R.id.widget_stack_main).text.toString()
        }
        assertEquals("实验报告", currentText())
        stack.showNext()
        assertEquals("¥42.00", currentText())
        stack.showPrevious()
        assertEquals("实验报告", currentText())
    }
}
