package com.xjtu.toolbox.sports

import android.content.Context
import android.content.SharedPreferences
import com.xjtu.toolbox.account.AccountContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
    val attempt: String = "",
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
        "unknown" -> data is SportsPage.Courses || data is SportsPage.Bookings || data is SportsPage.Exemptions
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

internal open class SportsWriteJournal {
    open val coordinationKey: Any get() = this
    private var value: String? = null
    open fun read(): String? = value
    open fun write(text: String) { value = text }
}

/** Publish a replacement only after writing and syncing it; failed clears leave the old file readable. */
internal class FileSportsWriteJournal(
    private val file: File,
    private val legacy: SharedPreferences? = null,
    private val replace: (File, File) -> Unit = { from, to ->
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    },
) : SportsWriteJournal() {
    override val coordinationKey: Any = file.canonicalPath
    override fun read(): String? = synchronized(lock) {
        if (file.exists()) file.readText() else legacy?.getString("pending", null)
    }

    override fun write(text: String) = synchronized(lock) {
        val parent = requireNotNull(file.parentFile)
        check(parent.isDirectory || parent.mkdirs()) { "无法创建办理状态目录" }
        val temp = File.createTempFile(file.name, ".tmp", parent)
        try {
            FileOutputStream(temp).use {
                it.write(text.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            replace(temp, file)
        } finally { temp.delete() }
    }

    companion object { private val lock = Any() }
}

internal class SportsWriteStore(private val journal: SportsWriteJournal = SportsWriteJournal()) {
    fun read(): PendingSportsWrite? = synchronized(lock) { readUnlocked() }

    /** Atomically install this attempt only when no other page has an unresolved write. */
    fun begin(value: PendingSportsWrite): PendingSportsWrite? = synchronized(lock) {
        require(value.attempt.isNotBlank()) { "办理记录缺少唯一尝试标识" }
        val current = readUnlocked()
        if (current != null) return@synchronized current
        journal.write(Json.encodeToString(value))
        executing[journal.coordinationKey] = value
        null
    }

    fun isExecuting(value: PendingSportsWrite): Boolean = synchronized(lock) {
        executing[journal.coordinationKey] == value
    }

    /** Called only by the request owner after its transport has returned or unwound. */
    fun finish(value: PendingSportsWrite, clear: Boolean = false): Boolean = synchronized(lock) {
        if (!isExecuting(value)) return@synchronized false
        executing.remove(journal.coordinationKey)
        if (clear) clear(value) else false
    }

    fun save(value: PendingSportsWrite?) {
        synchronized(lock) { journal.write(Json.encodeToString(value)) }
    }

    /** Clear only the exact attempt being acknowledged; never erase a newer unresolved write. */
    fun clear(expected: PendingSportsWrite): Boolean = synchronized(lock) {
        if (isExecuting(expected)) return@synchronized false
        if (readUnlocked() != expected) return@synchronized false
        journal.write(Json.encodeToString(null))
        true
    }

    private fun readUnlocked(): PendingSportsWrite? = runCatching {
        executing[journal.coordinationKey] ?: journal.read()?.let { Json.decodeFromString<PendingSportsWrite?>(it) }
    }.getOrElse { PendingSportsWrite("unknown") }

    companion object {
        private val lock = Any()
        // Process death ends local transports; persisted attempts remain uncertain and are never replayed.
        private val executing = mutableMapOf<Any, PendingSportsWrite>()

        fun forAccount(context: Context, accountId: String): SportsWriteStore {
            val name = "sports_pending_write${AccountContext.suffixFor(accountId)}"
            return SportsWriteStore(FileSportsWriteJournal(
                File(context.filesDir, "$name.json"),
                context.getSharedPreferences(name, Context.MODE_PRIVATE),
            ))
        }
    }
}
