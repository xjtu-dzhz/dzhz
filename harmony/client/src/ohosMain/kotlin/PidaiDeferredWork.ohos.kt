package com.xjtu.toolbox.harmony

import kotlinx.coroutines.withTimeoutOrNull
import com.xjtu.toolbox.util.campusDateTimeOf
import com.xjtu.toolbox.widget.WidgetTwoDayData
import com.xjtu.toolbox.widget.ScheduleCards
import com.xjtu.toolbox.agent.PidaiPush
import com.xjtu.toolbox.agent.PidaiJobs
import com.xjtu.toolbox.agent.PidaiJobHost
import com.xjtu.toolbox.agent.AgentTransport
import com.xjtu.toolbox.agent.AgentSessionPersistence
import com.xjtu.toolbox.agent.AgentInsights
import com.xjtu.toolbox.agent.AgentInsightEngine
import com.xjtu.toolbox.agent.AgentHost
import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.agent.AgentConfig
import com.xjtu.toolbox.agent.AgentFileSessions
import com.xjtu.toolbox.agent.AgentTools
import com.xjtu.toolbox.agent.OwnIdentity
import com.xjtu.toolbox.agent.CompositeAgentTools
import com.xjtu.toolbox.agent.KtorAgentWire
import com.xjtu.toolbox.agent.KtorDeepSeekWebTools
import com.xjtu.toolbox.agent.KtorWechatSearch
import com.xjtu.toolbox.agent.PidaiBriefRules
import com.xjtu.toolbox.agent.PidaiDeferredPayload
import com.xjtu.toolbox.agent.ProactiveRules
import com.xjtu.toolbox.agent.SecureAgentConfig
import com.xjtu.toolbox.agent.WeeklyReportPreferences
import com.xjtu.toolbox.core.net.toolboxEngine
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.XjtuDeepLink
import com.xjtu.toolbox.platform.DeferredTask
import com.xjtu.toolbox.util.nowOnCampus
import com.xjtu.toolbox.widget.BalanceCardStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private const val PIDAI_WORK_TIMEOUT_MS = 85_000L

private val pidaiBackgroundClient by lazy {
    HttpClient(toolboxEngine()) {
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            socketTimeoutMillis = 30_000
            requestTimeoutMillis = 40_000
        }
    }
}

internal fun pidaiDeferredTask(accountId: String?): DeferredTask = DeferredTask(
    id = PidaiDeferredPayload.WORK_ID,
    name = "pidai_tasks",
    intervalMs = MIN_PERIODIC_WORK_MS,
    enabled = PidaiBriefRules.shouldSchedule(accountId, ProactiveRules.currentLevel()),
)

internal suspend fun syncPidaiDeferredSchedule(accountId: String, isCurrent: () -> Boolean): Boolean {
    if (accountId.isBlank() || accountId == DEMO_ACCOUNT_ID || !isCurrent()) return false
    val task = withContext(Dispatchers.IO) { pidaiDeferredTask(accountId) }
    if (!isCurrent()) return false
    return try {
        val result = Host.call(
            "deferredSchedule",
            "",
            encodeDeferredTasks(listOf(task)),
            enqueueWith = { enqueue ->
                mobileAccounts.withIdentityLock { if (isCurrent()) enqueue() }
            },
        )
        result == "ok"
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}

/**
 * 后台按点跑 [PidaiJobs]，把要发的通知编成载荷交给宿主。
 * 只读本机缓存和安全库里的模型配置，不读密码、不登录学校系统；安全库在后台解不开就当作没配 Key。
 */
internal suspend fun collectPidaiWork(id: Int): String = withContext(Dispatchers.IO) {
    if (id != PidaiDeferredPayload.WORK_ID) return@withContext ""
    val accounts = AccountStore()
    val owner = accounts.activeAccountId()?.takeIf { it.isNotBlank() && it != DEMO_ACCOUNT_ID } ?: return@withContext ""
    fun current() = accounts.activeAccountId() == owner
    val receipt = currentCoroutineContext()[DeferredReceipt]
    val host = DeferredPidaiHost(owner, accounts, ::current)
    // 到时间了没跑完的留给下一轮，已经出来的照发
    attemptUnlessCancelled { withTimeoutOrNull(PIDAI_WORK_TIMEOUT_MS) { PidaiJobs(host).run() } }
    if (!current() || host.notices.isEmpty()) return@withContext ""
    receipt?.attach?.invoke { _, _ -> current() }
    PidaiDeferredPayload.encode(host.notices)
}

@OptIn(ExperimentalUuidApi::class)
private class DeferredPidaiHost(
    override val accountId: String,
    private val accounts: AccountStore,
    private val current: () -> Boolean,
) : PidaiJobHost {
    val notices = mutableListOf<PidaiDeferredPayload.Notice>()

    override fun isCurrent(): Boolean = current()

    override val weeklyReport: Boolean get() = WeeklyReportPreferences.isEnabled(accountId)

    override suspend fun insights(): AgentInsights? {
        val config = attemptUnlessCancelled { SecureAgentConfig().load(accountId) }.getOrNull()?.takeIf { it.isConfigured } ?: return null
        val wechat = KtorWechatSearch(current = current)
        val web = config.webSearchKey.takeIf { it.isNotBlank() }?.let { key ->
            KtorDeepSeekWebTools(apiKey = key, localFetch = wechat::readArticle, current = current, own = {
                OwnIdentity.of(accountId, accounts.activeAccount()?.takeIf { it.accountId == accountId }?.nickname.orEmpty())
            })
        }
        val wire = KtorAgentWire(pidaiBackgroundClient, current, callbacks = Dispatchers.Default)
        return AgentInsightEngine(object : AgentHost {
            override val io = Dispatchers.IO
            override fun loadConfig() = config
            override fun transport(): AgentTransport = wire
            override fun tools(config: AgentConfig): AgentTools = CompositeAgentTools(wechat, listOfNotNull(web))
        }, accountId = { accountId })
    }

    override fun schedule(): WidgetTwoDayData {
        val now = Clock.System.now().toEpochMilliseconds()
        return ScheduleCards.twoDayData(campusDateTimeOf(now).date, launcherTerm(accountId, now).second)
    }

    override fun balance(): Double? =
        BalanceCardStore(accountId).current(nowOnCampus().date).balance.takeIf { it >= 0f }?.toDouble()

    override fun sessions(): AgentSessionPersistence = AgentFileSessions(
        PhoneAgentFiles(accountId, current),
        newId = { Uuid.random().toString() },
        storedForm = { it.copy(llmHistory = "[]") },
    )

    override fun notify(push: PidaiPush) {
        if (notices.size == PidaiDeferredPayload.MAX_NOTICES) return
        notices += PidaiDeferredPayload.Notice(
            id = PidaiDeferredPayload.NOTICE_ID + notices.size,
            title = push.title,
            detail = push.body,
            clickUri = XjtuDeepLink.linkFor(AppRoute.Agent) ?: "xjtu://agent",
        )
    }
}
