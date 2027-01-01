package com.xjtu.toolbox.home

import com.xjtu.toolbox.l10n.AppLocale
import com.xjtu.toolbox.l10n.ResolvedLanguage
import com.xjtu.toolbox.util.CampusTimeZone
import com.xjtu.toolbox.weather.CampusWeather
import com.xjtu.toolbox.weather.WeatherReading
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toInstant

class ExamWeatherTest {
    private val eve = LocalDateTime(LocalDate(2027, 1, 7), LocalTime(20, 0))
    private val start = LocalDateTime(LocalDate(2027, 1, 8), LocalTime(9, 0))
    private val exam = HomeExam("高等数学", start, hasClock = true, label = "", place = "主楼B-205 · 座 37")

    @BeforeTest
    fun chinese() = AppLocale.overrideForTest(ResolvedLanguage.ZH_CN)

    @AfterTest
    fun reset() = AppLocale.overrideForTest(null)

    /** 开考那个钟点 -2 度，[rainAt] 是报有雨的钟点（说的是它之前的一小时）。 */
    private fun forecast(now: LocalDateTime, rainAt: Int? = null, campus: String = "兴庆校区"): CampusWeather {
        val hours = (6..12).map { hour ->
            val at = LocalDateTime(start.date, LocalTime(hour, 0)).toInstant(CampusTimeZone).epochSeconds
            WeatherReading(at, if (hour == rainAt) 61 else 0, if (hour == 9) -2.0 else 5.0)
        }
        return CampusWeather(now.toInstant(CampusTimeZone).epochSeconds, hours.first(), hourly = hours, campus = campus)
    }

    private fun place(now: LocalDateTime, weather: CampusWeather?) = exam.withWeather(weather, now).place

    @Test
    fun theEveningBeforeSaysWhatTheWeatherWillBe() {
        assertEquals("主楼B-205 · 座 37 · 开考时 -2°", place(eve, forecast(eve)))
        assertEquals("主楼B-205 · 座 37 · 开考时有雨，-2°", place(eve, forecast(eve, rainAt = 9)))
        assertEquals("主楼B-205 · 座 37 · 开考时有雨，-2°", place(eve, forecast(eve, rainAt = 10)))
        assertEquals("主楼B-205 · 座 37 · 开考时 -2°", place(eve, forecast(eve, rainAt = 12)))
    }

    @Test
    fun nothingIsAddedWhenItWouldBeTooEarlyOrWrong() {
        val noon = LocalDateTime(eve.date, LocalTime(12, 0))
        assertEquals(exam.place, place(noon, forecast(noon)))
        assertEquals(exam.place, place(start, forecast(start)))
        assertEquals(exam.place, place(eve, forecast(eve, campus = "创新港校区")))
        assertEquals(exam.place, place(eve, null))
    }
}
