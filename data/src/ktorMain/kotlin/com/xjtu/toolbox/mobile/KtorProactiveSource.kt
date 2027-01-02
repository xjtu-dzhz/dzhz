package com.xjtu.toolbox.mobile

import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.agent.InboxSignals
import com.xjtu.toolbox.agent.ProactiveSignals
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.shell.ShellProactiveSource
import com.xjtu.toolbox.util.todayOnCampus
import com.xjtu.toolbox.widget.BalanceCardStore
import kotlin.time.Clock

/** 手机上小岱还知道校园卡余额，以及收纳里新出的成绩、通知、考勤、加餐券和图书馆待办。 */
internal class KtorProactiveSource(private val workspace: KtorWorkspace) : ShellProactiveSource(
    host = workspace.schedule,
    accountId = workspace.accountId,
    custom = workspace.schedule.customCourses,
    isCurrent = workspace::isCurrent,
) {
    override val tellsAppFeatures: Boolean get() = true

    private val lock = Any()
    private val consumedIds = mutableSetOf<String>()
    private var last: InboxSignals? = null

    override suspend fun withOwnData(signals: ProactiveSignals): ProactiveSignals {
        val inbox = InboxSignals.of(
            InboxStore.load(workspace.accountId.ifBlank { null }),
            consumedIds = synchronizedBlock(lock) { consumedIds.toSet() },
            nowMs = Clock.System.now().toEpochMilliseconds(),
        )
        synchronizedBlock(lock) { last = inbox }
        return signals.copy(
            balance = cachedBalance(),
            newGradeCount = inbox.newGradeCount,
            latestNotice = inbox.notice,
            latestNoticeLink = inbox.noticeLink,
            latestNoticeSource = inbox.noticeSource,
            libraryPendingAction = inbox.libraryAction,
            attendanceAlert = inbox.attendance,
            couponAlert = inbox.coupon,
        )
    }

    private fun cachedBalance(): Double? {
        val accountId = workspace.accountId
        if (workspace.isDemo || accountId.isBlank() || accountId == DEMO_ACCOUNT_ID) return null
        workspace.card.homeSnapshot(accountId)?.cardInfo?.balance?.takeIf { it >= 0.0 }?.let { return it }
        return runCatching {
            BalanceCardStore(accountId).current(todayOnCampus()).balance.takeIf { it >= 0f }?.toDouble()
        }.getOrNull()
    }

    override fun consumed(id: String) {
        super.consumed(id)
        if (workspace.isCurrent()) synchronizedBlock(lock) { last?.itemsOf(id)?.let(consumedIds::addAll) }
    }
}
