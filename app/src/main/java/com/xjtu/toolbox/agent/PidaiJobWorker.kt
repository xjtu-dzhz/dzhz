package com.xjtu.toolbox.agent

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.xjtu.toolbox.widget.WidgetTwoDayData
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.card.CampusCardCache
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.app.l10n.AppStrings
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.restoreIfNeeded
import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.auth.SilentReAuth
import com.xjtu.toolbox.auth.StaleSessionOperation
import com.xjtu.toolbox.auth.withSessionGuard
import com.xjtu.toolbox.notification.HeadlessSessions
import com.xjtu.toolbox.notification.ReminderNotifier
import com.xjtu.toolbox.util.nowOnCampus
import com.xjtu.toolbox.widget.ScheduleWidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.datetime.plus
import java.util.concurrent.TimeUnit

private const val TAG = "PidaiJobWorker"

/** 按时唤醒 [PidaiJobs]。同意过查登录后数据的定时任务走 [HeadlessSessions] 静默登录：要短信验证或密码失效就当查不到，不重试。 */
class PidaiJobWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!SettingsStore().agentEnabled) return Result.success()
        AccountContext.restoreIfNeeded()
        val owner = AccountContext.activeAccountId?.takeIf { it.isNotBlank() } ?: return Result.success()
        try {
            // 现建后台会话会推进切号代数，要在记代数之前建好
            val needsLogin = PidaiTaskStore.due(nowOnCampus(), PidaiTaskStore.all(owner)).any { it.campusData }
            val manager = if (needsLogin) HeadlessSessions.ready() else null
            val epoch = AccountContext.switchEpoch
            fun current() = owner == AccountContext.activeAccountId && epoch == AccountContext.switchEpoch
            withSessionGuard(::current) {
                PidaiJobs(Host(applicationContext, owner, manager) { current() && SettingsStore().agentEnabled }).run()
            }
        } catch (_: StaleSessionOperation) {
            // 中途换了账号，这一轮作废
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "本轮失败：${e.message}") // l10n-ignore
        }
        return Result.success()
    }

    private class Host(
        private val context: Context,
        override val accountId: String,
        private val manager: SessionManager?,
        private val current: () -> Boolean,
    ) : PidaiJobHost {
        override fun isCurrent(): Boolean = current()

        override val weeklyReport: Boolean get() = WeeklyReportPreferences.isEnabled(null)

        override suspend fun insights(): AgentInsights? = insights(AppLoginState())

        private fun insights(login: AppLoginState): AgentInsights? =
            AndroidAgentHost(context, login).let { host -> if (host.loadConfig().isConfigured) AgentInsightEngine(host) else null }

        // 会话过期要重登时也不发短信、不弹窗
        override suspend fun withCampusInsights(ask: suspend (AgentInsights) -> InsightOutcome): InsightOutcome? = withContext(SilentReAuth()) {
            val login = AppLoginState().apply {
                sessionManager = manager
                accountId = this@Host.accountId
                activeUsername = this@Host.accountId
                accountType = AccountContext.activeAccountType
            }
            insights(login)?.let { ask(it) }
        }

        override fun schedule(): WidgetTwoDayData = ScheduleWidgetUpdater.loadTwoDayData(context)

        override fun balance(): Double? = CampusCardCache.load(context, accountId)?.cardInfo?.balance

        override fun cardSpends(): List<WeeklyReportCardSpend> =
            CampusCardCache.load(context, accountId)?.transactions.orEmpty().map { WeeklyReportCardSpend(it.amount, it.time) }

        override fun sessions(): AgentSessionPersistence = AgentSessionStore(suffixOf = { AccountContext.suffixFor(accountId) })

        // 全文记入「推送记录」，通知栏只放预览（#194）
        override fun notify(push: PidaiPush) {
            ReminderNotifier.notifyPidai(
                context, push.key, push.title, if (push.loggedAt != null) preview(push.body) else push.body, push.loggedAt,
            )
        }

        private fun preview(body: String): String {
            val flat = body.replace('\n', ' ').trim()
            if (flat.length <= PREVIEW_CHARS) return flat
            val head = flat.take(PREVIEW_CHARS).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
            return head.trimEnd() + AppStrings.current.agentPushTapDetail
        }
    }

    private companion object {
        /** 通知栏正文预览的最大字数。 */
        const val PREVIEW_CHARS = 30
    }
}

object PidaiJobScheduler {
    private const val UNIQUE = "pidai_jobs"

    /** 「主动提醒」关掉或没有账号时取消；否则每小时看一次（系统按批次合并，不精确）。 */
    fun apply(context: Context) {
        val app = context.applicationContext
        val wm = WorkManager.getInstance(app)
        if (!SettingsStore().agentEnabled || ProactiveRules.currentLevel() == ProactiveLevel.OFF) {
            wm.cancelUniqueWork(UNIQUE)
            return
        }
        val request = PeriodicWorkRequestBuilder<PidaiJobWorker>(1, TimeUnit.HOURS, 20, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
