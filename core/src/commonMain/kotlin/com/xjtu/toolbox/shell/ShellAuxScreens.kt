package com.xjtu.toolbox.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.ProfileLogoutDialogState
import com.xjtu.toolbox.account.ProfileScreen
import com.xjtu.toolbox.agent.AgentChatSession
import com.xjtu.toolbox.agent.AgentConfig
import com.xjtu.toolbox.agent.AgentHost
import com.xjtu.toolbox.agent.AgentImagePicker
import com.xjtu.toolbox.agent.AgentScreen
import com.xjtu.toolbox.agent.LocalAgentPanel
import com.xjtu.toolbox.agent.PidaiHero
import com.xjtu.toolbox.agent.PokeWhisper
import com.xjtu.toolbox.agent.agentWelcomePlainHero
import com.xjtu.toolbox.home.HomeNextUp
import com.xjtu.toolbox.home.HomeSchedule
import com.xjtu.toolbox.home.HomeScheduleStats
import com.xjtu.toolbox.home.HomeStat
import com.xjtu.toolbox.home.HomeWeatherDay
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.CustomCourse
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.util.nowOnCampus
import com.xjtu.toolbox.util.todayOnCampus
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.glass.LocalContainerTopInset
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.TextSizes
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** Shared placeholder screen for routes unavailable or not yet ported on the current host. */
@Composable
fun ShellUnavailableScreen(
    title: String,
    lines: List<String>,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    val cs = DzhzTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = cs.ink, fontSize = TextSizes.Title, fontWeight = FontWeight.Bold)
        lines.forEach { line ->
            Text(line, color = cs.muted, fontSize = TextSizes.Note)
        }
        actions()
    }
}

/** Shared compact note card placed at the top of a page to explain platform gaps. */
@Composable
fun ShellGapNote(
    text: String,
    modifier: Modifier = Modifier,
) {
    val cs = DzhzTheme.colors
    SolidCard(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        padding = PaddingValues(10.dp),
    ) {
        Text(text, color = cs.muted, fontSize = TextSizes.Note)
    }
}

/**
 * Shared host shell around [AgentScreen] for Desktop and Web.
 * Handles the header bar driven by [AgentScreen] callbacks, the compact panel state,
 * the Pidai hero / poke whisper, and an optional banner below the header.
 */
@Composable
fun ShellAgentPage(
    host: AgentHost,
    onNavigate: (AppRoute) -> Unit,
    session: AgentChatSession? = null,
    imagePicker: AgentImagePicker = AgentImagePicker.None,
    extraBottomPadding: Dp = 0.dp,
    defaultTitle: String = AgentConfig.DEFAULT_ASSISTANT_NAME,
    titleFontSize: TextUnit = TextSizes.Body,
    headerHorizontalPadding: Dp = 0.dp,
    headerVerticalPadding: Dp = 0.dp,
    headerBanner: (@Composable () -> Unit)? = null,
    appearanceSection: (@Composable () -> Unit)? = null,
    apiKeySection: (@Composable () -> Unit)? = null,
    memorySection: (@Composable () -> Unit)? = null,
) {
    val panel = LocalAgentPanel.current
    var title by remember { mutableStateOf(defaultTitle) }
    var actions by remember { mutableStateOf<(@Composable RowScope.() -> Unit)?>(null) }
    var navIcon by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }

    Column(Modifier.fillMaxSize()) {
        if (panel?.collapsed != true) Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = LocalContainerTopInset.current)
                .padding(horizontal = headerHorizontalPadding, vertical = headerVerticalPadding)
                .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navIcon?.invoke()
            Text(
                title,
                color = DzhzTheme.colors.ink,
                fontSize = titleFontSize,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = if (headerHorizontalPadding > 0.dp) 8.dp else 12.dp),
            )
            Spacer(Modifier.weight(1f))
            actions?.invoke(this)
        }
        if (panel == null) headerBanner?.invoke()
        Box(Modifier.weight(1f)) {
            AgentScreen(
                host = host,
                session = session,
                imagePicker = imagePicker,
                extraBottomPadding = extraBottomPadding,
                onNavigate = onNavigate,
                onTitleChange = { title = it },
                onActionsChange = { actions = it },
                onNavIconChange = { navIcon = it },
                hero = { t, facts, now ->
                    if (panel != null) agentWelcomePlainHero(t, facts, now) else PidaiHero(t, facts, now)
                },
                pokeWhisper = { if (panel == null) PokeWhisper(it) },
                appearanceSection = appearanceSection,
                apiKeySection = apiKeySection,
                memorySection = memorySection,
            )
        }
    }
}

/**
 * Shared profile page wrapper for wide/rail hosts (Desktop and Web), delegating
 * directly to [ProfileScreen] with `useReadableWidth = true`.
 */
@Composable
fun ShellProfilePage(
    isLoggedIn: Boolean,
    name: String,
    subtitle: String,
    bottomPadding: Dp,
    onNavigate: (AppRoute) -> Unit,
    onHeroClick: () -> Unit = { onNavigate(AppRoute.Accounts) },
    tags: List<String> = emptyList(),
    accountCount: Int = 0,
    showAccounts: Boolean = true,
    showDownloads: Boolean = true,
    showPlugins: Boolean = false,
    pluginsTitle: String? = null,
    pluginsSubtitle: String? = null,
    showTips: Boolean = true,
    showFeedback: Boolean = true,
    newFeedbackReplies: Int = 0,
    showCommunity: Boolean = true,
    showSettings: Boolean = true,
    showSponsor: Boolean = false,
    logoutLabel: String? = null,
    logoutDialog: ProfileLogoutDialogState? = null,
    onLogoutClick: (() -> Unit)? = null,
) {
    ProfileScreen(
        isLoggedIn = isLoggedIn,
        name = name,
        subtitle = subtitle,
        tags = tags,
        onNavigate = onNavigate,
        onHeroClick = onHeroClick,
        accountCount = accountCount,
        showStudentInfo = false,
        showAccounts = showAccounts,
        showDownloads = showDownloads,
        showPlugins = showPlugins,
        pluginsTitle = pluginsTitle,
        pluginsSubtitle = pluginsSubtitle,
        showTips = showTips,
        showFeedback = showFeedback,
        newFeedbackReplies = newFeedbackReplies,
        showCommunity = showCommunity,
        showSettings = showSettings,
        showSponsor = showSponsor,
        logoutLabel = logoutLabel,
        logoutDialog = logoutDialog,
        onLogoutClick = onLogoutClick,
        bottomPadding = bottomPadding,
        useReadableWidth = true,
    )
}

/** Mutable UI state snapshot populated from local schedule cache on Home. */
@Stable
class ShellHomeState(initialPinnedQuick: List<String>? = null) {
    var nextUp by mutableStateOf<HomeNextUp?>(null)
    var weatherDay by mutableStateOf<HomeWeatherDay?>(null)
    var isLoaded by mutableStateOf(false)
    var scheduleDataMissing by mutableStateOf(false)
    var weekNumber by mutableIntStateOf(0)
    var stats by mutableStateOf<Map<String, HomeStat>>(emptyMap())
    var pinnedQuick by mutableStateOf(initialPinnedQuick)
}

/** Pure snapshot loaded from local schedule cache before applying on the UI thread. */
data class ShellHomeSnapshot(
    val nextUp: HomeNextUp?,
    val weatherDay: HomeWeatherDay?,
    val scheduleDataMissing: Boolean,
    val weekNumber: Int,
    val stats: Map<String, HomeStat>,
)

/**
 * Loads home hero / week / stats snapshot from local [ScheduleCacheStore] on [readContext].
 * Callers supply [readContext] (e.g. an IO dispatcher on JVM, [EmptyCoroutineContext] on WasmJs)
 * so this helper remains strictly WasmJs-pure.
 */
suspend fun loadShellHomeSnapshot(
    cache: ScheduleCacheStore,
    holidays: (ScheduleCacheStore) -> Set<LocalDate>,
    rememberCourseNames: Boolean,
    customCourses: suspend (termCode: String) -> List<CustomCourse>,
    includeWeatherDay: Boolean,
    nextUpOverride: (suspend (HomeSchedule) -> HomeNextUp?)? = null,
    weekNumberOverride: (suspend (LocalDate, HomeSchedule) -> Int)? = null,
    statsOverride: (suspend (LocalDate) -> Map<String, HomeStat>)? = null,
    readContext: CoroutineContext = EmptyCoroutineContext,
): ShellHomeSnapshot = withContext(readContext) {
    val today = todayOnCampus()
    val term = ScheduleCache.readCurrentTerm(cache)
    val schedule = HomeSchedule.read(
        cache = cache,
        now = nowOnCampus(),
        readHolidays = holidays,
        rememberCourseNames = rememberCourseNames,
        readCustom = customCourses,
    )
    ShellHomeSnapshot(
        nextUp = if (nextUpOverride != null) nextUpOverride(schedule) else schedule.nextUp(),
        weatherDay = if (includeWeatherDay) schedule.weatherDay else null,
        scheduleDataMissing = schedule.missing,
        weekNumber = if (weekNumberOverride != null) weekNumberOverride(today, schedule) else schedule.weekNumber,
        stats = if (statsOverride != null) statsOverride(today) else HomeScheduleStats.of(cache, term, today),
    )
}

/** Applies a local schedule-cache read into [state] whenever any key changes. */
@Composable
fun rememberShellHomeData(
    state: ShellHomeState,
    vararg keys: Any?,
    loader: suspend () -> ShellHomeSnapshot,
) {
    LaunchedEffect(state, *keys) {
        val data = loader()
        state.nextUp = data.nextUp
        state.weatherDay = data.weatherDay
        state.scheduleDataMissing = data.scheduleDataMissing
        state.weekNumber = data.weekNumber
        state.stats = data.stats
        state.isLoaded = true
    }
}
