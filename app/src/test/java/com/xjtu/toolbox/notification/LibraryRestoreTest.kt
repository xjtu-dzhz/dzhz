package com.xjtu.toolbox.notification

import com.xjtu.toolbox.notification.LibraryReminderPlan.CHECK_IN
import com.xjtu.toolbox.notification.LibraryReminderPlan.RESTORE
import com.xjtu.toolbox.notification.LibraryReminderPlan.RETURN
import com.xjtu.toolbox.notification.LibraryReminderPlan.pendingAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #866：退出演示后补发签到通知前现查预约。 */
class LibraryRestoreTest {

    @Test fun `补发取当前仍待签的那一项`() {
        assertEquals(CHECK_IN, pendingAction(RESTORE, setOf(CHECK_IN)))
        assertEquals(RETURN, pendingAction(RESTORE, setOf(RETURN)))
    }

    @Test fun `已签到或预约取消时不补发`() {
        assertNull(pendingAction(RESTORE, emptySet()))
        assertNull(pendingAction(RESTORE, setOf("取消预约")))
    }

    @Test fun `普通提醒只认自己那一项`() {
        assertEquals(RETURN, pendingAction(RETURN, setOf(RETURN, CHECK_IN)))
        assertNull(pendingAction(CHECK_IN, setOf(RETURN)))
    }
}
