package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.calendar.CalendarEvent
import com.xjtu.toolbox.calendar.SchoolCalendarSource
import com.xjtu.toolbox.calendar.SchoolTerm
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.safeInt
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject

/** 校历的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端直连学校，见 `:shared:data` 的 `SchoolCalendarApi`）。 */
class CampusSchoolCalendarApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : SchoolCalendarSource {

    override suspend fun terms(): List<SchoolTerm> {
        val data = client.serveData(NetworkStrings.current.schoolCalendarLoad, baseUrl, "/api/calendar/school")
        return data.arr("terms").orEmpty().mapNotNull { element ->
            val term = element as? JsonObject ?: return@mapNotNull null
            val start = parseDateOrNull(term["startDate"].safeString()) ?: return@mapNotNull null
            val end = parseDateOrNull(term["endDate"].safeString()) ?: return@mapNotNull null
            SchoolTerm(
                id = term["id"].safeString(),
                startDate = start,
                endDate = end,
                termName = term["termName"].safeString(),
                yearName = term["yearName"].safeString(),
                totalWeeks = term["totalWeeks"].safeInt(),
                workDays = term["workDays"].safeInt(),
                events = term.arr("events").orEmpty().mapNotNull { eventElement ->
                    val event = eventElement as? JsonObject ?: return@mapNotNull null
                    val eventStart = parseDateOrNull(event["startDate"].safeString()) ?: return@mapNotNull null
                    CalendarEvent(
                        id = event["id"].safeString(),
                        startDate = eventStart,
                        endDate = parseDateOrNull(event["endDate"].safeString()) ?: eventStart,
                        name = event["name"].safeString(),
                        remark = event["remark"].safeString(),
                        days = event["days"].safeInt(),
                        colorHex = event["colorHex"].safeString(),
                    )
                },
            )
        }
    }

    /** 空串与畸形值当没有。 */
    private fun parseDateOrNull(value: String): LocalDate? {
        if (value.isBlank()) return null
        return runCatching { LocalDate.parse(value) }.getOrNull()
    }
}
