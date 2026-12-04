package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.glass.PageScaffold

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal class GrowthServicesViewModel(site: SiteSession) : ViewModel() {
    private val api = GrowthPortalApi(site)
    var directory by mutableStateOf<GrowthDirectory?>(null); private set
    var loading by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)
    private val expired = Channel<Unit>(Channel.CONFLATED)
    val authExpired = expired.receiveAsFlow()

    init { refresh() }
    private fun failure(e: Exception): String {
        if (e is CancellationException) throw e
        if (e is AuthExpiredException) expired.trySend(Unit)
        return e.message ?: "学校服务暂不可用"
    }
    fun refresh() {
        if (loading || busy) return
        viewModelScope.launch {
            loading = true; error = null
            try { directory = api.directory() }
            catch (e: Exception) { error = failure(e) }
            finally { loading = false }
        }
    }
    fun favorite(application: GrowthApplication) {
        if (busy || loading) return
        val old = directory ?: return
        val value = old.favorites.none { it.id == application.id }
        viewModelScope.launch {
            busy = true
            try {
                api.favorite(application.id, value)
                fun update(app: GrowthApplication) = if (app.id == application.id) app.copy(starred = value) else app
                directory = old.copy(personalGroups = old.personalGroups.map { g -> g.copy(applications = g.applications.map(::update)) },
                    common = old.common.map(::update),
                    favorites = if (value) (old.favorites + application.copy(starred = true)).distinctBy { it.id } else old.favorites.filterNot { it.id == application.id })
                notice = if (value) "已收藏${application.title}" else "已取消收藏${application.title}"
            } catch (e: Exception) { notice = "收藏结果未确认，请刷新核实。${failure(e)}" }
            finally { busy = false }
        }
    }
}

private fun nativeGrowthRoute(application: GrowthApplication): AppRoute? = when (application.serviceKey) {
    "jjrlfxapp" -> AppRoute.HolidayRegistration
    "xwzsappxjtu" -> AppRoute.OffCampusHousing
    "publicspace" -> AppRoute.GrowthBusiness("publicspace")
    else -> GrowthBusinessType.entries.firstOrNull { it.appName == application.serviceKey }?.let { AppRoute.GrowthBusiness(it.appName) }
}

@Composable
fun GrowthServicesScreen(
    site: SiteSession, onBack: () -> Unit, onNavigate: (AppRoute) -> Unit, onOpenWeb: (String) -> Unit,
    route: AppRoute = AppRoute.GrowthServices,
) {
    val vm: GrowthServicesViewModel = viewModel(key = "growth_directory_${System.identityHashCode(site)}") { GrowthServicesViewModel(site) }
    val expiry = LocalAuthExpiry.current
    val context = LocalContext.current
    LaunchedEffect(vm.notice) { vm.notice?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.notice = null } }
    LaunchedEffect(vm, route) { vm.authExpired.collect { expiry.onAuthExpired(route, onBack) } }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf("全部") }
    val directory = vm.directory
    val applications = remember(directory) { directory?.applications.orEmpty() }
    val categories = remember(directory) {
        listOf(GrowthApplicationGroup("favorites", "收藏", directory?.favorites.orEmpty())) + directory?.categories.orEmpty()
    }
    val favorites = remember(directory) { directory?.favorites.orEmpty().map { it.id }.toSet() }
    val results = remember(applications, query) { applications.filter { it.title.contains(query.trim(), ignoreCase = true) } }
    val open: (GrowthApplication) -> Unit = { app ->
        val native = nativeGrowthRoute(app)
        if (native != null) onNavigate(native) else onOpenWeb(app.launchUrl)
    }
    val scroll = rememberCouiTopAppBarScrollBehavior()
    PageScaffold(
        title = "成长支持",
        onBack = onBack,
        scrollBehavior = scroll,
    ) { page ->
        val top = page.top
        AppPullToRefresh(isRefreshing = vm.loading && directory != null, onRefresh = vm::refresh, scrollBehavior = scroll, topPadding = top,
            modifier = Modifier.fillMaxSize()) {
            val state = rememberReportedLazyListState()
            LazyColumn(Modifier.fillMaxSize().overScrollVertical(), state = state,
                contentPadding = PaddingValues(top = top + 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "search") {
                    AppSearchBar(query, { query = it }, label = "搜索 ${applications.size} 项成长服务",
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
                when {
                    directory == null && vm.error != null -> item { Box(Modifier.padding(horizontal = 16.dp)) { GrowthErrorCard(vm.error.orEmpty(), vm::refresh) } }
                    directory == null -> item { SkeletonList(rows = 5, rowHeight = 120.dp) }
                    else -> {
                        vm.error?.let { message -> item { Box(Modifier.padding(horizontal = 16.dp)) { GrowthErrorCard(message, vm::refresh) } } }
                        if (query.isNotBlank()) item(key = "results") {
                            if (results.isEmpty()) GrowthEmptyState("没有找到相关服务", "试试其他服务名称", modifier = Modifier.padding(top = 48.dp).fillMaxWidth())
                            else GrowthServiceSection("搜索结果", results.size) {
                                GrowthServiceGrid(results, favorites, open, vm::favorite, favoriteEnabled = !vm.busy && !vm.loading)
                            }
                        } else {
                            item(key = "categories") {
                                AppChipTabRow(options = listOf("全部") + categories.map { it.title },
                                    selected = selected.takeIf { value -> value == "全部" || categories.any { it.title == value } } ?: "全部",
                                    onSelect = { selected = it }, label = { it })
                            }
                            if (selected == "全部" && directory.common.isNotEmpty()) item(key = "common") {
                                GrowthServiceSection("常用服务", directory.common.size) {
                                    GrowthServiceGrid(directory.common, favorites, open, vm::favorite, favoriteEnabled = !vm.busy && !vm.loading)
                                }
                            }
                            val shown = if (selected == "全部") categories else categories.filter { it.title == selected }.ifEmpty { categories }
                            itemsIndexed(shown, key = { _, group -> group.id }) { index, group ->
                                GrowthServiceSection(group.title, group.applications.size, Modifier.enterOnce(index)) {
                                    if (group.applications.isEmpty()) Text("长按其他分类中的服务图标即可收藏",
                                        style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp))
                                    else GrowthServiceGrid(group.applications, favorites, open, vm::favorite, favoriteEnabled = !vm.busy && !vm.loading)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
