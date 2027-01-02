package com.xjtu.toolbox.shell

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.schedule.CustomCourseStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import com.xjtu.toolbox.agent.AgentNowFacts
import com.xjtu.toolbox.agent.ChatterFacts
import com.xjtu.toolbox.agent.ChatterFactsLoader
import com.xjtu.toolbox.agent.PidaiAppearancePanel
import com.xjtu.toolbox.agent.PidaiHome
import com.xjtu.toolbox.agent.PidaiStage
import com.xjtu.toolbox.agent.ProactiveBubbleHost
import com.xjtu.toolbox.agent.ProactiveLevel
import com.xjtu.toolbox.agent.ProactiveLevelPicker
import com.xjtu.toolbox.agent.ProactiveReminderLoop
import com.xjtu.toolbox.agent.ProactiveSignals
import com.xjtu.toolbox.agent.ProactiveSource
import com.xjtu.toolbox.core.l10n.CoreStrings
import com.xjtu.toolbox.home.HomeHero
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.ExamCountdown
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.ScheduleDiff
import com.xjtu.toolbox.schedule.ScheduleHost
import com.xjtu.toolbox.schedule.TermAgenda
import com.xjtu.toolbox.schedule.scheduleDiffStore
import io.github.dzhz.ui.overlay.LocalOverlayHost
import com.xjtu.toolbox.util.CampusTimeZone
import com.xjtu.toolbox.util.nowOnCampus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.datetime.toInstant

/**
 * 小岱从本机缓存里知道的事：下节课、考试、调课、假期都从日程页存下的课表来，学校推来的新消息由规则自己读。
 * 桌面和网页没有校园卡、成绩、图书馆的本机数据，对应的提醒不会冒；有的端在 [withOwnData] 里补上。
 */
open class ShellProactiveSource(
    private val host: ScheduleHost,
    private val accountId: String?,
    private val custom: CustomCourseStore? = null,
    /** 切走账号之后读到的不算数。 */
    private val isCurrent: () -> Boolean = { true },
) : ProactiveSource {
    private val changes = scheduleDiffStore(accountId ?: AccountContext.activeAccountId)

    /** 这一轮要说的调课。说的时候可能刚好又调了一次，只消掉说过的这一条。 */
    private val shownChange = MutableStateFlow<ScheduleDiff.PendingChange?>(null)

    /** 上一轮评估时读好的：戳它要立刻出话，网页上也没法同步等。 */
    private var facts = ChatterFacts()

    override fun facts(): ChatterFacts = facts

    /**
     * 气泡这会儿冒不出来就等到能冒再读：规则一挑中收纳里的消息就记成念过了，挑完才发现冒不出来，那条就再也不念了。
     * 先读一遍是为了 [facts]，戳它随时要用。
     */
    override suspend fun signals(): ProactiveSignals {
        val now = read()
        if (!isCurrent() || canBubble()) return now
        snapshotFlow { canBubble() }.first { it }
        return read()
    }

    private fun canBubble() = ProactiveBubbleHost.message == null && !ProactiveBubbleHost.autoSuppressed

    private suspend fun read(): ProactiveSignals = withContext(host.io) {
        if (!isCurrent()) return@withContext ProactiveSignals()
        val cache = host.cache(accountId)
        val holidays = host.holidays.peekCached(cache)
        val agenda = TermAgenda.load(cache, custom, accountId, holidays)
        val exams = agenda?.let { ScheduleCache.readExams(cache, it.termCode) }.orEmpty()
        facts = ChatterFactsLoader.of(agenda, exams, holidays)
        val now = nowOnCampus()
        val next = agenda?.start?.let { HomeHero.find(agenda.courses, it, holidays.keys, now) }
        val change = ScheduleDiff.pendingChange(changes)
        shownChange.value = change
        val signals = withOwnData(ProactiveSignals(
            nextCourseName = next?.title,
            minutesToClass = next?.startAt?.let { (it.toInstant(CampusTimeZone) - now.toInstant(CampusTimeZone)).inWholeMinutes },
            examCountdown = ExamCountdown.next(exams, now),
            scheduleChange = change?.text,
            inClass = AgentNowFacts.classNow(now, agenda) != null,
            examToday = ExamCountdown.anyOn(exams, now.date),
        ))
        if (isCurrent()) signals else ProactiveSignals()
    }

    /** 补上这一端才有的数据，只读本机。 */
    protected open suspend fun withOwnData(signals: ProactiveSignals): ProactiveSignals = signals

    override fun consumed(id: String) {
        if (id == "schedule_change" && isCurrent()) shownChange.getAndUpdate { null }?.let { ScheduleDiff.consumePending(changes, it) }
    }
}

/** 定时看看有没有该提醒的。小岱没站在栏上、对话开着、有抽屉盖着底栏时先不冒。 */
@Composable
fun ShellProactiveLoop(stage: PidaiStage, nav: ShellNavState, source: ProactiveSource, account: Any?) {
    LaunchedEffect(Unit) { ChatterFactsLoader.recordOpen() }
    val onBar = nav.pidaiAt == PidaiHome.Bar
    val sheets = LocalOverlayHost.current?.sheets
    LaunchedEffect(stage, onBar, sheets) {
        snapshotFlow { !onBar || stage.hover || sheets?.anyOpen == true }.collect { ProactiveBubbleHost.autoSuppressed = it }
    }
    ProactiveReminderLoop(source, account)
}

/** 底栏上方的气泡，交给 [AppShell] 的 `barBubble`。带着问题的气泡点开是踩出输入框直接问。 */
@Composable
fun ShellPidaiBarBubble(stage: PidaiStage, nav: ShellNavState, handles: ShellHandles, open: (AppRoute) -> Unit) {
    val message = ProactiveBubbleHost.message ?: return
    if (nav.pidaiAt != PidaiHome.Bar) return
    val room = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } - 32.dp
    BarBubbleSlot(anchorX = stage.barAnchor.boundsInWindow?.center?.x) { pivot ->
        ShellProactiveBubble(handles, message, room.coerceIn(200.dp, 360.dp), pivot, open, openAgent = { stage.hover = true })
    }
}

/** 竖向胶囊旁边的气泡，交给 [AppShell] 的 `sideOverlay`。 */
@Composable
fun ShellPidaiSideBubble(stage: PidaiStage, nav: ShellNavState, handles: ShellHandles, open: (AppRoute) -> Unit) {
    if (nav.pidaiAt != PidaiHome.Bar) return
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        SideBubble(anchor = { stage.barAnchor.boundsInWindow }, overlayOrigin = { origin }) { message, maxWidth, pivot ->
            ShellProactiveBubble(handles, message, maxWidth, pivot, open, openAgent = { stage.hover = true })
        }
    }
}

/** 桌面和网页的小岱设置：形象，加上主动提醒的三档。[persona] 见 [PidaiAppearancePanel]。 */
@Composable
fun ShellPidaiSettings(persona: Boolean = true) {
    PidaiAppearancePanel(persona = persona) {
        ShellPidaiReminderPicker(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
    }
}

@Composable
fun ShellPidaiReminderSection() {
    io.github.dzhz.ui.lists.SettingsCard {
        ShellPidaiReminderPicker(Modifier.padding(16.dp))
    }
}

@Composable
private fun ShellPidaiReminderPicker(modifier: Modifier) {
    val strings = CoreStrings.current
    ProactiveLevelPicker(
        summary = {
            when (it) {
                ProactiveLevel.OFF -> strings.proactiveOffSummary
                ProactiveLevel.LOW -> strings.proactiveLowSummary
                ProactiveLevel.STANDARD -> strings.proactiveStandardSummary
            }
        },
        modifier = modifier,
    )
}
