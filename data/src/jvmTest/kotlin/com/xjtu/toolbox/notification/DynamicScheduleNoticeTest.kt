package com.xjtu.toolbox.notification

import com.xjtu.toolbox.schedule.CourseItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DynamicScheduleNoticeTest {
    private val now = 1_800_000_000_000L
    private val item = DynamicScheduleItem(
        CourseItem(courseName = "高等数学", location = "中二-1200"), now + 60_000L, now + 6_000_000L, 480, 580,
    )

    @Test fun `开始前倒计时到开始 进行中倒计时到结束`() {
        val next = assertNotNull(DynamicSchedulePlan(item, false, 2, 1, item.startAt).noticeAt(now, rainHint = "有雨"))
        assertEquals(item.startAt, next.targetAt)
        assertEquals("08:00–09:40 · 中二-1200 · 有雨", next.detail)
        assertTrue("2 项课程 · 1 项日程" in next.expandedText)
        val ongoing = assertNotNull(DynamicSchedulePlan(item, true, 2, 1, item.endAt).noticeAt(now))
        assertEquals(item.endAt, ongoing.targetAt)
        assertEquals(item.endAt, ongoing.expiresAt)
    }

    @Test fun `没有下一项或过了该更新的时刻就不显示`() {
        assertNull(DynamicSchedulePlan(null, false, 0, 0, now + 1).noticeAt(now))
        assertNull(DynamicSchedulePlan(item, false, 1, 0, now).noticeAt(now))
    }

    @Test fun `该出发时写几点上课 不写还剩几分钟`() {
        val walk = WalkPlan(leaveAt = now, minutes = 8, toBuilding = "中二", startAt = item.startAt)
        assertNull(walkHintText(walk, now - 1))
        val early = assertNotNull(walkHintText(walk, now))
        assertEquals(early, walkHintText(walk, now + 30_000L))
        assertNull(walkHintText(walk, item.startAt))
    }
}
