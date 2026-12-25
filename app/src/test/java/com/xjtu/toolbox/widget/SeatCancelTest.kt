package com.xjtu.toolbox.widget

import android.content.Intent
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.notification.LibraryActionReceiver
import com.xjtu.toolbox.notification.LibraryReminderWorker
import com.xjtu.toolbox.platform.initAndroidPlatform
import com.xjtu.toolbox.widget.smart.SeatKey
import com.xjtu.toolbox.widget.smart.SmartKeyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 智能卡片上的「取消预约」：点图标只弹确认框，确认了才真的发出去。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SeatCancelTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() = initAndroidPlatform(app)

    private fun pending(kind: SmartKeyKind, action: String) =
        shadowOf(SmartWidgetUpdater.keyIntent(app, widgetId = 7, slot = 1, SeatKey(kind, action, action)))

    private fun sentActions() = shadowOf(app).broadcastIntents
        .filter { it.action == LibraryActionReceiver.INTENT_ACTION }
        .map { it.component?.className to it.getStringExtra(LibraryReminderWorker.KEY_ACTION) }

    private fun openAndClick(button: String) {
        val intent = Intent(pending(SmartKeyKind.CANCEL, "取消预约").savedIntent)
        ActivityScenario.launch<SeatCancelActivity>(intent).use {
            compose.onNode(hasText(button) and hasClickAction()).performClick()
            compose.waitForIdle()
        }
    }

    @Test
    fun `取消预约打开确认框，其他座位键照旧直接发`() {
        val cancel = pending(SmartKeyKind.CANCEL, "取消预约")
        assertTrue(cancel.isActivity)
        assertEquals(SeatCancelActivity::class.java.name, cancel.savedIntent.component?.className)
        assertTrue(pending(SmartKeyKind.CHECKIN, "入馆签到").isBroadcast)
    }

    @Test
    fun `点取消什么都不发`() {
        openAndClick("取消")
        assertEquals(emptyList<Any>(), sentActions())
    }

    @Test
    fun `确认后发出取消预约`() {
        openAndClick("取消预约")
        assertEquals(listOf(LibraryActionReceiver::class.java.name to "取消预约"), sentActions())
    }

    @Test
    fun `正文写清座位，没签到的提醒三十分钟限制`() {
        val booked = LibrarySeatFact("056", "南楼二层大厅", "已预约", listOf("取消预约"), at = 1L)
        assertEquals("座位 056（南楼二层大厅）\n取消后 30 分钟内不能再预约。", seatCancelSummary(booked))
        assertEquals("座位 056（南楼二层大厅）", seatCancelSummary(booked.copy(status = "使用中")))
        assertEquals("取消后 30 分钟内不能再预约。", seatCancelSummary(null))
    }
}
