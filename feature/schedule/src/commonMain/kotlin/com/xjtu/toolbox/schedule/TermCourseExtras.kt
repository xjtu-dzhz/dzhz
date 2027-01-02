package com.xjtu.toolbox.schedule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.withSessionGuard
import com.xjtu.toolbox.platform.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 课表接口没给的两样：每门课的学分，选上了但没排时间地点的课。 */
internal class TermCourseExtras(private val at: ScheduleScope, private val own: OwnSchedule) {
    /** 换了账号：在途的请求一起停掉。 */
    fun reset() {
        unscheduledJob?.cancel()
        unscheduledJob = null
        unscheduledAll = emptyList()
        unscheduledDismissed = emptySet()
        creditsJob?.cancel()
        creditsJob = null
        creditsJobScopeKey = ""
        creditsJobValid = null
        creditsInFlight = emptySet()
        credits = emptyMap()
    }

    // 选上了但没排时间地点的课（#360）
    private var unscheduledAll by mutableStateOf<List<UnscheduledCourse>>(emptyList())
    private var unscheduledDismissed by mutableStateOf<Set<String>>(emptySet())
    private var unscheduledJob: Job? = null

    /** 还要用户处理的未排课：没点忽略，也没照课名填过自定义日程。 */
    val pendingUnscheduled: List<UnscheduledCourse> get() = unfilledUnscheduled.filter { it.id !in unscheduledDismissed }

    /** 点过忽略的，学期页可以恢复。 */
    val ignoredUnscheduled: List<UnscheduledCourse> get() = unfilledUnscheduled.filter { it.id in unscheduledDismissed }

    private val unfilledUnscheduled: List<UnscheduledCourse>
        get() = unscheduledAll.filter { u -> own.customCourses.none { it.termCode == at.term && it.courseName.trim() == u.name } }

    /** 本学期课程号 → 学分（课表接口不给，按课程号去全校课程查；学分不变，查到的长期缓存）。 */
    var credits by mutableStateOf<Map<String, Double>>(emptyMap()); private set
    private var creditsJob: Job? = null
    private var creditsJobScopeKey = ""
    private var creditsJobValid: (() -> Boolean)? = null
    private var creditsInFlight: Set<String> = emptySet()
    /** 本次进程里确认全校课程里查不到的课程号：不在每次刷新时重复去问（请求失败的不记，下次再查）。 */
    private val creditsTried = HashSet<String>()

    private fun missingCreditCodes(term: String, existing: Map<String, Double>): List<String> =
        (at.courses.asSequence().filter { !it.isUserCreated }.map { it.courseCode } +
            unscheduledAll.asSequence().map { it.courseCode })
            .filter { it.isNotBlank() }
            .distinct()
            .filter { it !in existing && "$term/$it" !in creditsTried }
            .toList()

    private suspend fun fetchCreditsForTerm(
        source: JwxtScheduleSource,
        sessionCache: ScheduleCacheStore,
        term: String,
        wanted: List<String>,
        current: () -> Boolean,
    ) {
        if (!current()) return
        val cached = ScheduleCache.readCredits(sessionCache, term)
        val stillWanted = wanted.filter { it !in cached && "$term/$it" !in creditsTried }
        if (stillWanted.isEmpty()) return
        val fresh = try {
            withContext(at.host.io) { withSessionGuard(current) { source.courseCredits(term, stillWanted) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TermCourseExtras", "course credits failed: ${e.message}")
            return
        }
        // 换了账号的结果不要；同一账号换了学期的照样写进原学期的缓存，只是不刷新界面
        if (!current()) return
        fresh.notFound.forEach { creditsTried += "$term/$it" }
        if (fresh.credits.isEmpty()) return
        val merged = ScheduleCache.readCredits(sessionCache, term) + fresh.credits
        ScheduleCache.writeCredits(sessionCache, term, merged)
        if (term == at.term) credits = merged
    }

    /** 先上缓存，缺的再按课程号查一次（同时覆盖已排课与未排课）。 */
    fun loadCredits() {
        val term = at.term.takeIf { it.isNotEmpty() } ?: return
        val sessionCache = at.cache
        credits = ScheduleCache.readCredits(sessionCache, term)
        val wanted = missingCreditCodes(term, credits)
        if (wanted.isEmpty()) return
        val source = at.source ?: return
        val scopeKey = "${at.accountId}/$term"
        val previous = creditsJob?.takeIf { it.isActive }
        val sameScope = creditsJobScopeKey == scopeKey && previous != null && creditsJobValid?.invoke() == true
        if (sameScope && wanted.all { it in creditsInFlight }) return
        if (!sameScope) {
            previous?.cancel()
            creditsInFlight = emptySet()
        }
        val current = at.captureSession()
        creditsJobScopeKey = scopeKey
        creditsJobValid = current
        creditsInFlight = creditsInFlight + wanted
        val chainedJob = if (sameScope) previous else null
        val launchedJob = at.jobs.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext[Job]
            try {
                if (chainedJob != null) {
                    try {
                        chainedJob.join()
                    } catch (e: CancellationException) {
                        chainedJob.cancel()
                        throw e
                    }
                }
                fetchCreditsForTerm(source, sessionCache, term, wanted, current)
            } finally {
                if (creditsJob === self) {
                    creditsJob = null
                    creditsJobValid = null
                    creditsInFlight = emptySet()
                }
            }
        }
        creditsJob = launchedJob
        launchedJob.start()
    }

    /** 先上缓存，再从教务拉一次；拉不到保留缓存。 */
    fun loadUnscheduled() {
        val term = at.term.takeIf { it.isNotEmpty() } ?: return
        val sessionCache = at.cache
        unscheduledAll = ScheduleCache.readUnscheduled(sessionCache, term)
        unscheduledDismissed = unscheduledStore().getStringSet(dismissedKey(term)).orEmpty()
        if (unscheduledAll.any { it.courseCode.isNotBlank() }) loadCredits()
        val source = at.source ?: return
        unscheduledJob?.cancel()
        val current = at.captureSession()
        unscheduledJob = at.jobs.launch {
            val fresh = try {
                withContext(at.host.io) { withSessionGuard(current) { source.unscheduled(term) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("TermCourseExtras", "unscheduled courses failed: ${e.message}")
                return@launch
            }
            if (!current() || term != at.term) return@launch
            unscheduledAll = fresh
            ScheduleCache.writeUnscheduled(sessionCache, term, fresh)
            if (fresh.any { it.courseCode.isNotBlank() }) loadCredits()
        }
    }

    fun ignoreUnscheduled(id: String) = saveIgnored(unscheduledDismissed + id)

    fun restoreUnscheduled(id: String) = saveIgnored(unscheduledDismissed - id)

    private fun saveIgnored(ids: Set<String>) {
        val term = at.term.takeIf { it.isNotEmpty() } ?: return
        unscheduledDismissed = ids
        unscheduledStore().putStringSet(dismissedKey(term), unscheduledDismissed)
    }

    // 忽略记录是用户的选择，不放 DataCache：那份缓存每次升级都会清空（#844）
    private fun unscheduledStore() = com.xjtu.toolbox.platform.keyValueStore("schedule_unscheduled" + AccountContext.safeSuffix())
    private fun dismissedKey(term: String) = "dismissed_$term"
}
