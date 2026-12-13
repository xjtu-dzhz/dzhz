package com.xjtu.toolbox.termreport

import com.xjtu.toolbox.jwapp.StoreJwappScoreCache
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.CourseItem
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/**
 * 学期总结的「成绩出齐没有」：学期一结束就能生成，不等成绩；但成绩出齐时要提醒一次，
 * 回来刷新就是完整的一份（成绩往往在学期结束后一两周才出，不提醒的话大多数人不会再回来）。
 *
 * - 「该出成绩的课」= 本学期课表里学校排的课（按课程号对齐），去掉自建日程、整学期没排课时的课，
 *   以及 **1 学分及以下** 的课（这类小课常常拖着不出分，不能让它挡住「出齐」）。
 *   课表接口不给学分，学分按课程号另外查（[JwxtScheduleSource.courseCredits]，缓存在 [ScheduleCache.readCredits]）；
 *   查不到学分的课照样算「该出」。
 * - 已出分取并集：成绩页存的缓存，加上后台查新成绩时记下的「这学期哪些课已出分」（[recordGraded]）。
 *   后台那一路只有移动教务的粗分（没评教的课不给分），不拿它覆盖成绩缓存，只用来判断出没出。
 */
object TermReportGrades {

    /** 学分不超过这个的课不算进「出齐」。 */
    const val SMALL_CREDIT = 1.0

    /** 学期结束超过这么多天就不再为它发提醒（比如隔了一学期才装上盒子）。 */
    private const val NOTIFY_WITHIN_DAYS = 60

    data class Progress(
        val term: KnownTerm,
        /** 该出成绩的课：课程号 → 课名。 */
        val expected: Map<String, String>,
        /** 已出分的课：每门一个标识，课程号或规整后的课名。 */
        val graded: Set<String>,
    ) {
        val missing: List<String> get() = expected.filter { (code, name) -> code !in graded && normName(name) !in graded }.values.toList()
        val gradedCount get() = expected.size - missing.size

        /** 该出的都出了；对不上课表（没有该出的课）不算出齐。 */
        val complete get() = expected.isNotEmpty() && missing.isEmpty()
    }

    suspend fun progress(env: TermReportEnv, account: String?, term: KnownTerm): Progress = progress(env.cache(account), account, term)

    /** [cache] 是这个账号的 JSON 缓存（后台查成绩时手里只有它）。 */
    suspend fun progress(cache: ScheduleCacheStore, account: String?, term: KnownTerm): Progress = withContext(Dispatchers.IO) {
        val courses = runCatching { ScheduleCache.readCourses(cache, term.code) }.getOrNull().orEmpty()
        val credits = runCatching { ScheduleCache.readCredits(cache, term.code) }.getOrDefault(emptyMap())
        val cached = runCatching { StoreJwappScoreCache(cache).read(Long.MAX_VALUE) }.getOrNull().orEmpty()
        Progress(
            term = term,
            expected = expectedCourses(courses, term.weeks, credits),
            graded = gradedKeys(cached, term.code) + recordedGraded(account, term.code),
        )
    }

    /** 该出成绩的课：学校排的、有课时的、学分不是 1 及以下的（不知道学分的也算）；同一课程号只算一门。 */
    internal fun expectedCourses(courses: List<CourseItem>, weeks: Int, credits: Map<String, Double>): Map<String, String> =
        courses.asSequence()
            .filter { !it.isUserCreated && it.courseCode.isNotBlank() }
            .filter { c -> c.getWeeks().any { it in 1..weeks.coerceAtLeast(1) } }
            .filter { c -> credits[c.courseCode]?.let { it > SMALL_CREDIT } ?: true }
            .associate { it.courseCode to it.courseName }

    /** 一个学期已出分的课，每门一个标识：有课程号用课程号，没有（个别成绩条目不带）用规整后的课名。 */
    internal fun gradedKeys(terms: List<TermScore>, termCode: String): Set<String> =
        terms.firstOrNull { it.termCode == termCode }?.scoreList.orEmpty()
            .map { it.courseCode?.takeIf { c -> c.isNotBlank() } ?: normName(it.courseName) }
            .toSet()

    /** 课名规整：去空白、括号统一成半角（「大学物理（1）」「大学物理(1)」算同一门）。 */
    internal fun normName(name: String): String =
        name.replace(Regex("\\s+"), "").replace('（', '(').replace('）', ')')

    /**
     * 补查这学期课表里还不知道学分的课（按课程号去全校课程查），写进学分缓存。
     * 拿不到教务会话（[source] 为 null）或查失败就算了：不知道学分的课照样算「该出」。
     */
    suspend fun ensureCredits(cache: ScheduleCacheStore, source: JwxtScheduleSource?, term: KnownTerm) {
        source ?: return
        withContext(Dispatchers.IO) {
            val courses = runCatching { ScheduleCache.readCourses(cache, term.code) }.getOrNull().orEmpty()
            val known = ScheduleCache.readCredits(cache, term.code)
            val wanted = courses.filter { !it.isUserCreated && it.courseCode.isNotBlank() }
                .map { it.courseCode }.distinct().filter { it !in known }
            if (wanted.isEmpty()) return@withContext
            val fresh = try {
                source.courseCredits(term.code, wanted)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyMap()
            }
            if (fresh.isNotEmpty()) ScheduleCache.writeCredits(cache, term.code, ScheduleCache.readCredits(cache, term.code) + fresh)
        }
    }

    // ── 后台查成绩时记下的「哪些课已出分」与提醒状态 ──

    private val store get() = keyValueStore("term_report_grades")

    private fun gradedKey(account: String?, code: String) = "graded:${account.orEmpty()}:$code"
    private fun notifiedKey(account: String?, code: String) = "notified:${account.orEmpty()}:$code"

    private fun recordedGraded(account: String?, code: String): Set<String> = runCatching {
        AppJson.decodeFromString<List<String>>(store.getString(gradedKey(account, code)) ?: "[]").toSet()
    }.getOrDefault(emptySet())

    /** 后台查到的全部成绩：记下每个学期已出分的课（只记出没出，不存分数）。 */
    fun recordGraded(terms: List<TermScore>, account: String?) {
        for (t in terms) {
            val keys = gradedKeys(terms, t.termCode)
            if (keys.isEmpty()) continue
            val merged = recordedGraded(account, t.termCode) + keys
            store.putString(gradedKey(account, t.termCode), AppJson.encodeToString(merged.toList()))
        }
    }

    /** 后台见过、成绩缓存里还没有的分（刚出的）：生成前要重拉一次成绩，不然会漏掉。 */
    suspend fun cacheBehind(cache: ScheduleCacheStore, account: String?, termCode: String): Boolean = withContext(Dispatchers.IO) {
        val cached = runCatching { StoreJwappScoreCache(cache).read(Long.MAX_VALUE) }.getOrNull().orEmpty()
        (recordedGraded(account, termCode) - gradedKeys(cached, termCode)).isNotEmpty()
    }

    /** 这一学期提醒到哪一步了：没提醒 / 已提醒「学期总结好了」 / 已提醒「成绩出齐了」。 */
    enum class Notified { NONE, READY, COMPLETE }

    fun notified(account: String?, code: String): Notified =
        runCatching { Notified.valueOf(store.getString(notifiedKey(account, code)) ?: "NONE") }.getOrDefault(Notified.NONE)

    private fun markNotified(account: String?, code: String, state: Notified) = store.putString(notifiedKey(account, code), state.name)

    /**
     * 后台查完成绩后调：该提醒就返回要发的那条（标题、正文）并记下已提醒；不该提醒返回 null。
     * - 学期结束后第一次：「学期总结好了」（成绩出齐了就直说；没出齐就说出齐了再告诉你）；
     * - 之后成绩出齐：「成绩出齐了，学期总结已更新」；
     * - 学期结束太久的不提醒。
     */
    suspend fun notificationAfterGrades(
        cache: ScheduleCacheStore,
        account: String?,
        source: JwxtScheduleSource?,
        today: LocalDate = todayOnCampus(),
    ): Pair<String, String>? {
        val term = termStatus(today).ended ?: return null
        if (today.toEpochDays() - term.endDate.toEpochDays() > NOTIFY_WITHIN_DAYS) return null
        val state = notified(account, term.code)
        if (state == Notified.COMPLETE) return null
        ensureCredits(cache, source, term)
        val p = progress(cache, account, term)
        return when (state) {
            Notified.NONE -> {
                markNotified(account, term.code, if (p.complete) Notified.COMPLETE else Notified.READY)
                if (p.complete) "学期总结好了" to "${term.name}的成绩都出了，来看看这学期的你"
                else if (p.expected.isEmpty()) "学期总结好了" to "${term.name}结束了，来看看这学期的你"
                else "学期总结好了" to "${term.name}结束了，还有 ${p.missing.size} 门成绩没出，出齐了再告诉你"
            }
            Notified.READY -> if (p.complete) {
                markNotified(account, term.code, Notified.COMPLETE)
                "成绩出齐了" to "${term.name}的成绩都出了，学期总结已更新"
            } else null
            Notified.COMPLETE -> null
        }
    }
}
