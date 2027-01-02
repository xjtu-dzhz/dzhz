package com.xjtu.toolbox.sports

import com.xjtu.toolbox.shared.data.l10n.SharedDataStrings
import com.xjtu.toolbox.auth.AccountSwitchedException
import com.xjtu.toolbox.fitness.SportsTerm
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.TermWeeks
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** 使用日程中各学期的首个周一（含已缓存的历史学期）。 */
class SportsScheduleCalendar(
    private val cache: ScheduleCacheStore,
    private val source: suspend () -> JwxtScheduleSource,
    private val isCurrent: () -> Boolean,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    suspend fun start(term: SportsTerm): LocalDate = withContext(dispatcher) {
        checkAccount()
        val code = sportsScheduleTerm(term.name)
            ?: error(SharedDataStrings.current.sportsTermMatchFailed)
        val cached = ScheduleCache.readStartDate(cache, code)
        checkAccount()
        if (cached != null) return@withContext TermWeeks.dateOf(cached, 1, 1)
        val api = source()
        val start = api.termStartDate(code)
        checkAccount()
        ScheduleCache.writeStartDate(cache, code, start, api.termWeeksOf(code))
        TermWeeks.dateOf(start, 1, 1)
    }

    private fun checkAccount() {
        if (!isCurrent()) throw AccountSwitchedException(SharedDataStrings.current.sportsSiteName)
    }
}
