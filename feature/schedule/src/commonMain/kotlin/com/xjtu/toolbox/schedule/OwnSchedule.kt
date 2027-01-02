package com.xjtu.toolbox.schedule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.schedule.l10n.ScheduleStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** 用户自己加的日程：增删改、冲突检查、从系统日历和 ICS 导入。 */
internal class OwnSchedule(private val at: ScheduleScope) {
    var customCourses by mutableStateOf<List<CustomCourse>>(emptyList()); private set
    var addScheduleDraft by mutableStateOf(CustomCourseDraft())

    /** 换了学期：上个学期的不留，订阅会补上新学期的。 */
    fun clearTerm() { customCourses = emptyList() }

    /** 换了账号：没存的草稿、等着确认的冲突一起清。 */
    fun reset() {
        clearTerm()
        addScheduleDraft = CustomCourseDraft()
        pendingSave = null
        icsPreview = null
    }

    /** 学期或账号一变就换一条订阅；要等 [ScheduleViewModel] 的状态都建好再调。 */
    fun observe() {
        at.jobs.launch {
            snapshotFlow { at.term to at.accountId }.distinctUntilChanged().collectLatest { (term, accountId) ->
                if (term.isEmpty()) return@collectLatest
                at.host.customCourses.observeByTerm(accountId, term).collect { customCourses = it }
            }
        }
    }

    /** 「填时间地点」：课名、教师、周次先填进新建日程的草稿。 */
    fun draftFromUnscheduled(u: UnscheduledCourse) {
        addScheduleDraft = CustomCourseDraft(
            courseName = u.name,
            note = u.teacher.takeIf { it.isNotEmpty() }?.let { ScheduleStrings.current.unscheduledTeacherNote(it) }.orEmpty(),
            selectedWeeks = parseWeeksText(u.weeksText).toSet(),
        )
    }

    /** 待确认的冲突：(要保存的, 与之冲突的)。 */
    internal data class PendingCustomCourseSave(
        val courses: List<CustomCourse>,
        val savedConflicts: List<CustomCourse>,
        val batchOverlaps: List<CustomCourseConflicts.BatchOverlap>,
    )

    internal var pendingSave by mutableStateOf<PendingCustomCourseSave?>(null)

    /** 把系统日历的一条填进新建日程的草稿；全天的、不在本学期的填不了，返回 false。 */
    fun draftFromCalendar(event: SystemCalendarEvent): Boolean {
        val start = at.startOfTerm ?: return false
        val course = event.toCustomCourse("", at.term, start, at.editableWeeks()) ?: return false
        addScheduleDraft = CustomCourseDraft(
            courseName = course.courseName,
            location = course.location,
            dayOfWeek = course.dayOfWeek,
            startHour = course.startMinuteOfDay / 60,
            startMinute = course.startMinuteOfDay % 60,
            endHour = course.endMinuteOfDay / 60,
            endMinute = course.endMinuteOfDay % 60,
            selectedWeeks = course.toCourseItem().getWeeks().toSet(),
        )
        return true
    }

    /** 待确认导入的 ICS：可导入的自建日程，以及跳过的条数（全天、跨天、学期外、已有）。 */
    class IcsPreview(val courses: List<CustomCourse>, val skipped: Int)

    var icsPreview by mutableStateOf<IcsPreview?>(null)

    fun previewIcs(text: String) {
        at.jobs.launch {
            val start = at.startOfTerm
            val term = at.term
            if (start == null || term.isEmpty()) {
                at.send(ScheduleEvent.Message(ScheduleStrings.current.icsNeedTermInfo))
                return@launch
            }
            val weeks = at.editableWeeks()
            val account = at.accountId
            val events = withContext(Dispatchers.Default) {
                IcsImport.parse(text, TermWeeks.dateOf(start, 1, 1), TermWeeks.dateOf(start, weeks, 7))
            }
            if (events == null) {
                at.send(ScheduleEvent.Message(ScheduleStrings.current.icsInvalidFile))
                return@launch
            }
            // 同一份文件再导一次不重复加
            val fresh = events.withoutSaved(at.host.customCourses.getByTerm(account, term), start)
            val usable = fresh.filter { it.toCustomCourse(account, term, start, weeks) != null }
            if (usable.isEmpty()) {
                at.send(ScheduleEvent.Message(
                    if (events.isEmpty()) ScheduleStrings.current.icsNoEventsInTerm else ScheduleStrings.current.icsNoneImportable, long = true,
                ))
                return@launch
            }
            icsPreview = IcsPreview(usable.toCustomCourses(account, term, start, weeks), events.size - usable.size)
        }
    }

    /**
     * 整批在一次写入里落地：中途失败或离页，一条也不留；失败后预览放回去，可以直接再点导入。
     * 写入保护内再核一遍「已有」：预览之后同一份文件已导过的条目不重复加。
     */
    fun importIcs() {
        val preview = icsPreview ?: return
        icsPreview = null
        at.jobs.launch {
            var pending = preview.courses
            val saved = try {
                while (pending.isNotEmpty()) {
                    val existing = at.host.customCourses.saveTogether(pending, replacing = emptyList()) { current ->
                        val keys = current.mapTo(HashSet(), CustomCourse::entryKey)
                        pending.filter { it.entryKey() in keys }.takeIf { it.isNotEmpty() }
                    } ?: break
                    pending = pending - existing.toSet()
                }
                pending.size
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                icsPreview = preview
                at.send(ScheduleEvent.Message(ScheduleStrings.current.icsImportFailed(FriendlyError.of(e, ScheduleStrings.current.icsActionImport)), long = true))
                return@launch
            }
            customCourses = at.host.customCourses.getByTerm(at.accountId, at.term)
            at.host.onScheduleSynced()
            at.send(ScheduleEvent.Message(if (saved == 0) ScheduleStrings.current.icsAlreadyImported else ScheduleStrings.current.icsImportedCount(saved)))
        }
    }

    // ── 自定义日程 ──
    //
    // 冲突只在周次、星期、时间都重叠时才算，交给用户选：替换 / 都保留 / 取消

    fun saveCustomCourses(entities: List<CustomCourse>) {
        if (entities.isEmpty()) return
        at.jobs.launch {
            val account = at.accountId
            val courses = entities.map { if (it.accountId.isBlank()) it.copy(accountId = account) else it }
            val batchOverlaps = CustomCourseConflicts.withinBatch(courses)
            if (batchOverlaps.isEmpty()) {
                commitCustomCourses(PendingCustomCourseSave(courses, emptyList(), batchOverlaps), replaceExisting = false)
            } else {
                val saved = at.host.customCourses.getByTerm(account, courses.first().termCode)
                pendingSave = PendingCustomCourseSave(courses, savedConflicts(courses, saved), batchOverlaps)
            }
        }
    }

    private fun savedConflicts(courses: List<CustomCourse>, saved: List<CustomCourse>): List<CustomCourse> =
        saved.filter { other ->
            courses.any { course ->
                course.id != other.id && CustomCourseConflicts.conflicts(
                    course.toCourseItem(), other.toCourseItem(), sameTerm = course.termCode == other.termCode,
                )
            }
        }

    internal fun commitCustomCourses(submission: PendingCustomCourseSave, replaceExisting: Boolean) {
        pendingSave = null
        at.jobs.launch {
            val (courses, confirmed) = submission
            val first = courses.first()
            val replacing = if (replaceExisting) confirmed else emptyList()
            val updatedConflicts = try {
                at.host.customCourses.saveTogether(courses, replacing) { current ->
                    val conflicts = savedConflicts(courses, current)
                    conflicts.takeUnless { confirmed.toSet() == it.toSet() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                at.send(ScheduleEvent.Message(FriendlyError.of(e, ScheduleStrings.current.actionSaveCustom)))
                return@launch
            }
            if (updatedConflicts != null) {
                // 和已存日程的冲突这期间没了：直接存。本批内部的重叠（overlaps）走到这里时用户已经确认过，不再弹一次
                if (updatedConflicts.isEmpty()) {
                    commitCustomCourses(submission.copy(savedConflicts = emptyList()), replaceExisting = false)
                } else {
                    pendingSave = submission.copy(savedConflicts = updatedConflicts)
                }
                return@launch
            }
            if (first.id == 0L) addScheduleDraft = CustomCourseDraft()
            customCourses = at.host.customCourses.getByTerm(at.accountId, at.term)
            at.host.onScheduleSynced()
            val strings = ScheduleStrings.current
            val verb = when {
                courses.size > 1 -> strings.msgAddedMultiSlots(courses.size.toString())
                first.id == 0L -> strings.msgAddedCustom
                else -> strings.msgUpdatedCustom
            }
            at.send(ScheduleEvent.Message(
                if (replacing.isEmpty()) verb else strings.msgReplacedSuffix(verb, replacing.joinToString(strings.weeksListSep) { it.courseName })
            ))
        }
    }

    /**
     * 屁岱排日程卡里的安排落进日程：和手动「添加日程」同一张表、同一套节次换算，只占 [date] 那一周。
     * 课和考试本来就在课表里，不经这里。
     */
    fun addPlanItems(date: LocalDate, items: List<PlanItem>) {
        if (items.isEmpty()) return
        at.jobs.launch {
            val start = at.startOfTerm
            val term = at.term
            val weeks = at.editableWeeks()
            val week = start?.let { TermWeeks.weekOf(it, date) }
            if (start == null || term.isEmpty() || week == null || week !in 1..weeks) {
                at.send(ScheduleEvent.Message(ScheduleStrings.current.msgDayNotInTerm))
                return@launch
            }
            val account = at.accountId
            val summer = XjtuTime.isSummerTime(date.monthNumber)
            items.forEach { item ->
                val startSection = kotlin.math.floor(XjtuTime.sectionScaleOf(item.startMinute, summer)).toInt().coerceIn(1, MAX_SECTIONS)
                val endSection = (kotlin.math.ceil(XjtuTime.sectionScaleOf(item.endMinute, summer)).toInt() - 1).coerceIn(startSection, MAX_SECTIONS)
                at.host.customCourses.insert(CustomCourse(
                    accountId = account,
                    courseName = item.title,
                    location = item.place,
                    weekBits = (1..weeks).joinToString("") { if (it == week) "1" else "0" },
                    dayOfWeek = date.dayOfWeek.ordinal + 1,
                    startSection = startSection,
                    endSection = endSection,
                    startMinuteOfDay = item.startMinute,
                    endMinuteOfDay = item.endMinute,
                    termCode = term,
                    note = encodeAgendaNote(item.note),
                ))
            }
            customCourses = at.host.customCourses.getByTerm(account, term)
            at.host.onScheduleSynced()
            at.send(ScheduleEvent.Message(
                if (items.size == 1) ScheduleStrings.current.msgAddedPlanSingle(items[0].title) else ScheduleStrings.current.msgAddedPlanMulti(items.size.toString())
            ))
        }
    }

    fun deleteCustomCourse(entity: CustomCourse) {
        at.jobs.launch {
            at.host.customCourses.delete(entity)
            customCourses = at.host.customCourses.getByTerm(at.accountId, at.term)
            at.host.onScheduleSynced()
            at.send(ScheduleEvent.Message(ScheduleStrings.current.msgDeletedCustom(entity.courseName)))
        }
    }
}

/** 判断「同一条日程」：不看主键和创建时刻。 */
private fun CustomCourse.entryKey(): CustomCourse = copy(id = 0, createdAt = 0)
