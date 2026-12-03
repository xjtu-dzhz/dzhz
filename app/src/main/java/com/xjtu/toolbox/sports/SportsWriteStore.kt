package com.xjtu.toolbox.sports

import android.content.Context
import android.content.SharedPreferences
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.data.InMemorySharedPreferences
import com.xjtu.toolbox.fitness.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Only reconciliation identifiers are retained; never store passwords, reasons or image materials. */
@Serializable
internal data class PendingSportsWrite(
    val kind: String,
    val id: String = "",
    val term: String = "",
    val date: String = "",
    val time: String = "",
    val appointment: String = "",
    val before: String = "",
    val previousIds: Set<String> = emptySet(),
) {
    private fun matches(slot: SportsBookingSlot): Boolean =
        if (appointment.isNotBlank() && slot.appointmentId.isNotBlank()) appointment == slot.appointmentId
        else slot.classId == id && slot.date == date && slot.testTime == time

    fun canReview(target: SportsDestination, data: SportsPage): Boolean = when (kind) {
        "favorite", "course" -> target == SportsDestination.Course(id, term) && data is SportsPage.Course ||
            kind == "course" && target is SportsDestination.Courses && target.list == SportsCourseList.MINE &&
            data is SportsPage.Courses && data.value.termId == term
        "book", "cancelBooking" -> target == SportsDestination.MyBookings && data is SportsPage.Bookings ||
            target is SportsDestination.BookingDetail && matches(target.slot) && data is SportsPage.BookingDetail
        "exemption", "cancelExemption" -> target == SportsDestination.Exemptions && data is SportsPage.Exemptions
        else -> false
    }

    suspend fun resolvedBy(target: SportsDestination, data: SportsPage, source: CampusSportsSource): Boolean = when (kind) {
        "favorite" -> data is SportsPage.Course && target == SportsDestination.Course(id, term) &&
            data.value.favorite != before.toBooleanStrict()
        "course" -> {
            val courses = when {
                target == SportsDestination.Course(id, term) && data is SportsPage.Course ->
                    source.courses(term, SportsCourseList.MINE)
                target is SportsDestination.Courses && target.list == SportsCourseList.MINE && data is SportsPage.Courses ->
                    data.value
                else -> null
            }
            courses != null && courses.termId == term && courses.items.any { it.id == id } != before.toBooleanStrict()
        }
        "book", "cancelBooking" -> when {
            target == SportsDestination.MyBookings && data is SportsPage.Bookings ->
                data.value.any(::matches) == (kind == "book")
            target is SportsDestination.BookingDetail && matches(target.slot) && data is SportsPage.BookingDetail ->
                data.value.status == if (kind == "book") 2 else 1
            else -> false
        }
        "exemption" -> target == SportsDestination.Exemptions && data is SportsPage.Exemptions &&
            data.value.any { it.id !in previousIds && it.title == "${term}年" }
        "cancelExemption" -> target == SportsDestination.Exemptions && data is SportsPage.Exemptions &&
            data.value.none { it.id == id }
        else -> false
    }
}

internal class SportsWriteStore(private val prefs: SharedPreferences = InMemorySharedPreferences()) {
    fun read(): PendingSportsWrite? = prefs.getString("pending", null)?.let {
        runCatching { Json.decodeFromString<PendingSportsWrite>(it) }.getOrElse { PendingSportsWrite("unknown") }
    }

    fun save(value: PendingSportsWrite?) {
        val editor = prefs.edit()
        if (value == null) editor.remove("pending") else editor.putString("pending", Json.encodeToString(value))
        check(editor.commit()) { "无法保存办理状态，请稍后重试。" }
    }

    companion object {
        fun forAccount(context: Context, accountId: String) = SportsWriteStore(
            context.getSharedPreferences("sports_pending_write${AccountContext.suffixFor(accountId)}", Context.MODE_PRIVATE),
        )
    }
}
