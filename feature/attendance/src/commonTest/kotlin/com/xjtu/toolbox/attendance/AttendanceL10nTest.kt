package com.xjtu.toolbox.attendance

import com.xjtu.toolbox.attendance.l10n.AttendanceStrings
import com.xjtu.toolbox.l10n.AppLocale
import com.xjtu.toolbox.l10n.ResolvedLanguage
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AttendanceL10nTest {
    @AfterTest
    fun tearDown() {
        AppLocale.overrideForTest(null)
    }

    @Test
    fun switchesBetweenZhAndEnWithPlaceholders() {
        AppLocale.overrideForTest(ResolvedLanguage.ZH_CN)
        assertEquals("考勤", AttendanceStrings.current.title)
        assertEquals("2026-03-05 · 第1-2节 · 正常", AttendanceStrings.current.recordDetail("2026-03-05", 1, 2, "正常"))

        AppLocale.overrideForTest(ResolvedLanguage.EN)
        assertEquals("Attendance", AttendanceStrings.current.title)
        assertEquals("2026-03-05 · Period 1-2 · Normal", AttendanceStrings.current.recordDetail("2026-03-05", 1, 2, "Normal"))
    }
}
