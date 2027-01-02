// l10n-ignore-file（给模型的提示词和数据快照）
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.auth.StaleSessionOperation
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.inbox.InboxRules
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.inbox.SelfTodoRules
import com.xjtu.toolbox.inbox.SelfTodoStore
import com.xjtu.toolbox.lms.LmsDueStore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.PrivateThings
import com.xjtu.toolbox.util.minuteOfDayText
import com.xjtu.toolbox.util.nowOnCampus
import com.xjtu.toolbox.util.safeStringOrNull
import com.xjtu.toolbox.widget.WidgetTwoDayData
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.plus
import kotlin.time.Clock

/** 一条要推送的结果。[loggedAt] 是它在「推送记录」里的时间戳，没写进去是 null。 */
class PidaiPush(val key: String, val title: String, val body: String, val loggedAt: Long?)

/** 后台跑小岱任务时各端自己管的事：读本机缓存、连模型、发通知。什么时候唤醒也由各端安排。 */
interface PidaiJobHost {
    val accountId: String

    /** 还是开始时的账号，小岱也没被关掉。 */
    fun isCurrent(): Boolean

    val weeklyReport: Boolean

    /** 不登录学校系统的小岱；没配 Key 是 null。 */
    suspend fun insights(): AgentInsights?

    /** 换成能查登录后数据的小岱，只给用户同意过的任务用；这一端后台不能登录就返回 null。 */
    suspend fun withCampusInsights(ask: suspend (AgentInsights) -> InsightOutcome): InsightOutcome? = null

    /** 今天和明天的课，读本机缓存。 */
    fun schedule(): WidgetTwoDayData?

    fun balance(): Double? = null
    fun cardSpends(): List<WeeklyReportCardSpend> = emptyList()
    fun sessions(): AgentSessionPersistence
    fun notify(push: PidaiPush)
}

/**
 * 小岱的主动任务：早上一份今日简报、晚上一份明日预告（「主动提醒」为「少」时只有早报）、周日晚的周报，
 * 外加用户在对话里交代的定时任务（[PidaiTaskStore]）。结果进「消息收纳」和「推送记录」并发通知。
 *
 * 简报**不登录学校系统**：课表、余额读本机缓存，工具只给不用登录的那几件。
 * 定时任务只有建的时候用户同意过（[PidaiTask.campusData]）才查登录后的数据。
 * 要用户自己的 API Key，定时任务和简报每天合计最多 [PidaiTaskBudget.DAILY_BUDGET] 次；「主动提醒」关了就什么都不做。
 */
class PidaiJobs(private val host: PidaiJobHost) {
    private val owner = host.accountId

    suspend fun run(now: LocalDateTime = nowOnCampus()) {
        val level = ProactiveRules.currentLevel()
        if (level == ProactiveLevel.OFF) return
        val briefs = PidaiBriefRules.dueBriefs(now, level, host.weeklyReport)
        if (briefs.isEmpty() && PidaiTaskStore.due(now, PidaiTaskStore.all(owner)).isEmpty()) return
        try {
            val insights = host.insights()
            for (kind in briefs) runBrief(kind, insights, now.date)
            if (insights != null) runTasks(insights, now)
        } catch (_: StaleSessionOperation) {
            // 中途换了账号，剩下的作废
        }
    }

    private suspend fun runBrief(kind: PidaiBriefRules.Kind, insights: AgentInsights?, today: LocalDate) {
        ensureCurrent()
        // 没配 Key 时只有周报还能用模板句发出去
        if (insights == null && kind != PidaiBriefRules.Kind.WEEKLY) return
        if (!PidaiBriefRules.markOnce(owner, kind, today.toString())) return
        when (kind) {
            PidaiBriefRules.Kind.MORNING -> brief(kind, insights!!, MORNING_BRIEF, snapshot(today, tomorrow = false), today)
            PidaiBriefRules.Kind.EVENING -> brief(kind, insights!!, EVENING_BRIEF, snapshot(today, tomorrow = true), today)
            PidaiBriefRules.Kind.WEEKLY -> weekly(insights, today)
        }
    }

    private suspend fun brief(kind: PidaiBriefRules.Kind, insights: AgentInsights, spec: InsightSpec, input: String, today: LocalDate) {
        // 早晚报占额度，但额度被定时任务用完了也照发
        PidaiTaskBudget.take(owner, today.toString())
        post(kind.key, insights.run(spec, input, force = true), today)
    }

    /** 周报：数据行照本机缓存原样写，模型只补一句点评；没配 Key、额度用完或失败时用模板句。 */
    private suspend fun weekly(insights: AgentInsights?, today: LocalDate) {
        val strings = DataStrings.current
        val stats = WeeklyReportFacts.compute(LmsDueStore.load(owner), host.cardSpends(), today, nowMs())
        val facts = WeeklyReportFacts.format(stats, WeeklyReportStrings) ?: return
        val data = facts.lines.joinToString("\n")
        val comment = if (insights == null || !PidaiTaskBudget.take(owner, today.toString())) null else {
            (insights.run(WEEKLY_COMMENT, data, force = true) as? InsightOutcome.Ok)?.text("comment")?.takeIf { it.isNotBlank() }
        }
        post(
            PidaiBriefRules.Kind.WEEKLY.key, strings.pidaiBriefWeeklyTitle,
            "$data\n${strings.pidaiBriefSource}：${comment ?: facts.fallbackComment}", today,
        )
    }

    private suspend fun runTasks(insights: AgentInsights, now: LocalDateTime) {
        val today = now.date.toString()
        for (task in PidaiTaskStore.due(now, PidaiTaskStore.all(owner))) {
            ensureCurrent()
            // 零点后补跑的记在前一天名下，不和当天正常那次抢同一条收纳
            val day = PidaiTaskStore.dueDate(now, task) ?: now.date
            // 前面几件跑着的时候可能被取消或改掉了
            if (!PidaiTaskStore.markRunIfUnchanged(owner, task, nowMs())) continue
            if (!PidaiTaskBudget.take(owner, today)) continue
            val input = "今天：$today\n任务：${task.prompt}"
            val outcome = (if (task.campusData) host.withCampusInsights { it.run(CAMPUS_TASK, input, force = true) } else null)
                ?: insights.run(TASK, input, force = true)
            if (PidaiTaskStore.all(owner).any { it.id == task.id }) post("task:${task.id}", outcome, day)
        }
    }

    private fun post(key: String, outcome: InsightOutcome, day: LocalDate) {
        val ok = outcome as? InsightOutcome.Ok ?: return
        val title = ok.text("title")
        val body = ok.text("body")
        if (title.isNotEmpty() && body.isNotEmpty()) post(key, title, body, day)
    }

    /** 进收纳箱「小岱简报」、记入推送记录并发通知。 */
    private fun post(key: String, title: String, body: String, day: LocalDate) {
        ensureCurrent()
        val at = nowMs()
        InboxStore.post(
            InboxItem(
                id = "pidai:$key:$day",
                category = InboxCategories.PIDAI,
                source = DataStrings.current.pidaiBriefSource,
                title = title,
                body = body,
                time = at,
                route = AppRoute.Agent.id,
            ),
            owner,
        )
        val logged = PidaiPushLog.append(host.sessions(), key, title, body, at)
        host.notify(PidaiPush(key, title, body, at.takeIf { logged }))
    }

    /** 本机缓存里能拿到的：今天（或明天）的课、未办待办、余额。 */
    private fun snapshot(today: LocalDate, tomorrow: Boolean): String {
        val data = runCatching { host.schedule() }.getOrNull()
        val courses = (if (tomorrow) data?.tomorrow else data?.today).orEmpty()
        return buildString {
            val date = if (tomorrow) today.plus(1, DateTimeUnit.DAY) else today
            append("${if (tomorrow) "明天" else "今天"}：$date ${data?.weekText.orEmpty()}\n课：")
            if (courses.isEmpty()) append("没有（${(if (tomorrow) data?.tomorrowEmpty else data?.todayEmpty)?.title.orEmpty()}）\n")
            else courses.forEach { append("\n- ${minuteOfDayText(it.startMinute)}–${minuteOfDayText(it.endMinute)} ${it.name}｜${it.location}") }
            val todos = SelfTodoStore.open(owner).take(8)
            if (todos.isNotEmpty()) {
                append("\n待办：")
                todos.forEach { t -> append("\n- ${t.title}${SelfTodoRules.dueText(t)?.let { "（截止 $it）" }.orEmpty()}") }
            }
            // 简报会发成通知，隐藏金额时不交给模型，免得它写出来
            if (!PrivateThings.hidesAmounts) host.balance()?.let { append("\n校园卡余额：${WeeklyReportFacts.moneyText(it)} 元") }
        }
    }

    private fun InsightOutcome.Ok.text(name: String): String =
        InboxRules.markdownToPlain(json[name].safeStringOrNull().orEmpty()).trim()

    private fun ensureCurrent() {
        if (!host.isCurrent()) throw StaleSessionOperation()
    }

    private fun nowMs() = Clock.System.now().toEpochMilliseconds()

    private companion object {
        const val HOUR_MS = 60 * 60 * 1000L

        /** 后台能用的工具：都不用登录。 */
        val PUBLIC_TOOLS = setOf("get_notifications", "web_search", "web_fetch", "wechat_search", "campus_map", "app_guide", "search_campus_guide", "calculate")

        /** 用户同意后，定时任务另外能查的：只读。 */
        val CAMPUS_TOOLS = setOf(
            "get_calendar", "get_schedule", "get_exam_schedule", "get_grades", "get_lms", "get_attendance", "get_card_info", "get_library",
        )

        val MORNING_BRIEF = InsightSpec(
            id = "pidai_morning",
            tools = setOf("get_notifications", "campus_map", "search_campus_guide"),
            ttlMs = HOUR_MS,
            instruction = PidaiBriefRules.MORNING_BRIEF_INSTRUCTION,
        )

        val EVENING_BRIEF = InsightSpec(
            id = "pidai_evening",
            tools = setOf("campus_map", "search_campus_guide"),
            ttlMs = HOUR_MS,
            instruction = PidaiBriefRules.EVENING_BRIEF_INSTRUCTION,
        )

        val WEEKLY_COMMENT = InsightSpec(
            id = "pidai_weekly",
            ttlMs = HOUR_MS,
            instruction = PidaiBriefRules.WEEKLY_COMMENT_INSTRUCTION,
        )

        val TASK = taskSpec(PUBLIC_TOOLS, "后台没有登录学校系统，只能用给你的工具。")

        val CAMPUS_TASK = taskSpec(PUBLIC_TOOLS + CAMPUS_TOOLS, "任务需要的数据没查到时，写明哪一项没查到。")

        fun taskSpec(tools: Set<String>, note: String) = InsightSpec(
            id = "pidai_task",
            tools = tools,
            ttlMs = 0,
            instruction = """
任务：执行用户交给你的定时任务，结果会作为推送发给他。$note
没发现值得告诉他的，就输出 {"title":"","body":""}，不要硬凑。
只输出：{"title":"不超过 16 字","body":"不超过 150 字"}
            """.trimIndent() + PidaiBriefRules.PLAIN_TEXT_NOTE,
        )
    }
}

private object WeeklyReportStrings : WeeklyReportText {
    private val s get() = DataStrings.current

    override fun homeworkSummary(total: Int, completed: Int, overdue: Int): String =
        s.reportHomeworkSummary(total, completed) + if (overdue > 0) s.reportHomeworkOverdue(overdue) else ""

    override fun nextWeekDdl(names: String, totalCount: Int): String =
        s.reportNextWeekDdl(names) + if (totalCount > WeeklyReportFacts.MAX_UPCOMING_NAMES) " " + s.reportNextWeekMore(totalCount) else ""

    override fun cardSpent(thisWeek: String, prevWeek: String?, diffPercent: Int?): String {
        val compare = if (prevWeek != null && diffPercent != null) {
            s.reportCardCompare(prevWeek, if (diffPercent >= 0) s.reportCardMore else s.reportCardLess, WeeklyReportFacts.absPercent(diffPercent))
        } else ""
        return s.reportCardSpent(thisWeek, compare)
    }

    override val tipOverdue: String get() = s.reportTipOverdue
    override val tipUpcoming: String get() = s.reportTipUpcoming
    override val tipChill: String get() = s.reportTipChill
}
