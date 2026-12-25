package com.xjtu.toolbox.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.agent.AgentPendingPrompt
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.home.AppService
import com.xjtu.toolbox.home.ServiceSearchContent
import com.xjtu.toolbox.inbox.InboxBell
import com.xjtu.toolbox.inbox.InboxUnreadBadge
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.ZoomOrigin
import com.xjtu.toolbox.nav.rememberZoomOrigin
import com.xjtu.toolbox.ui.glass.LocalGlassHostTransform
import com.xjtu.toolbox.ui.glass.ProvideGlassHostTransform
import com.xjtu.toolbox.ui.glass.coui.CouiToolbarStyle
import com.xjtu.toolbox.ui.glass.coui.CouiTopAppBarButtonDefaults
import com.xjtu.toolbox.ui.glass.coui.CouiTopAppBarSearchState
import com.xjtu.toolbox.ui.glass.coui.LocalCouiContentColor
import com.xjtu.toolbox.ui.glass.coui.TopAppBarSearch
import com.xjtu.toolbox.ui.glass.coui.TopAppBarSearchButton
import com.xjtu.toolbox.ui.glass.coui.rememberCouiTopAppBarSearchState
import com.xjtu.toolbox.ui.overlay.anchorCompanion
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text

/** 首页搜索：顶栏是 COUI 搜索组件这一层，下面是搜索结果内容层，两者分开。 */
internal class HomeSearch(
    expandedState: MutableState<Boolean>,
    queryState: MutableState<String>,
    cancelledState: MutableState<Boolean>,
    val state: CouiTopAppBarSearchState,
    val style: CouiToolbarStyle,
    val keyboard: SoftwareKeyboardController?,
) {
    var expanded by expandedState
    var query by queryState

    private var cancelled by cancelledState

    /** 上次是主动取消的就从空白开始；点结果切去底栏那一格再回来，输入还在。 */
    fun open() {
        if (cancelled) query = ""
        cancelled = false
        expanded = true
    }

    /** 点「取消」或按返回：放弃这次搜索。输入留到下次打开再清，结果层淡出那一下还看得见，这时清会闪一下默认页。 */
    fun cancel() {
        cancelled = true
        expanded = false
    }
}

@Composable
internal fun rememberHomeSearch(): HomeSearch {
    val expandedState = rememberSaveable { mutableStateOf(false) }
    val queryState = rememberSaveable { mutableStateOf("") }
    val cancelledState = rememberSaveable { mutableStateOf(false) }
    return HomeSearch(
        expandedState,
        queryState,
        cancelledState,
        rememberCouiTopAppBarSearchState(expandedState.value),
        CouiTopAppBarButtonDefaults.style(dark = LocalIsDarkTheme.current, search = true),
        LocalSoftwareKeyboardController.current,
    )
}

/** 首页搜索要各端给的几样。 */
class MobileSearchHost(
    val accountType: AccountType,
    /** 功能目录之外的入口（插件的公开页）。 */
    val extraServices: @Composable () -> List<AppService> = { emptyList() },
    /** 把输入的网址用 WebVPN 打开；null = 这一端没有 WebVPN，不显示这一项。 */
    val openWithWebVpn: ((String) -> Unit)? = null,
)

@Composable
internal fun HomeSearchResults(top: Dp, search: HomeSearch, router: AppRouter, host: MobileSearchHost) {
    ServiceSearchContent(
        topPadding = top,
        query = search.query,
        onQueryChange = { search.query = it },
        accountType = host.accountType,
        extraServices = host.extraServices(),
        // 跳进子页面时搜索页原样留着：先关搜索的话，底栏和小岱球会在新页面盖上来之前闪出来；
        // 返回时也正好回到搜索结果
        onRoute = { route ->
            search.keyboard?.hide()
            router.open(route)
        },
        onAskAgent = { prompt ->
            search.expanded = false
            if (router.canOpen(AppRoute.Agent)) {
                AgentPendingPrompt.set(prompt)
                router.selectTab(BottomTab.PIDAI)
            }
        },
        onOpenUrl = { url ->
            search.keyboard?.hide()
            router.open(AppRoute.Browser(url))
        },
        onOpenWithWebVpn = host.openWithWebVpn?.let { open ->
            { url ->
                search.keyboard?.hide()
                open(url)
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
internal fun MainHomeSearchBar(
    state: CouiTopAppBarSearchState,
    style: CouiToolbarStyle,
    query: String,
    setQuery: (String) -> Unit,
    expanded: Boolean,
    onSearch: () -> Unit,
    onClose: () -> Unit,
) {
    TopAppBarSearch(
        modifier = Modifier.fillMaxWidth(),
        state = state,
        style = style,
        query = query,
        onQueryChange = setQuery,
        onSearch = onSearch,
        placeholder = "搜索功能",
        focusPending = expanded,
        onFocused = {},
        action = {
            Text(
                "取消",
                color = LocalCouiContentColor.current,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        },
        onActionClick = onClose,
    ) { }
}

/** 首页顶栏右上角那一排圆钮：可展开搜索、消息。 */
@Composable
internal fun HomeTopActions(
    onInbox: (ZoomOrigin) -> Unit,
    searchState: CouiTopAppBarSearchState,
    searchStyle: CouiToolbarStyle,
    onSearchExpand: () -> Unit,
    /** 搜索是否处于展开态：动作区的布局宽度要在第一帧就让到位，见下面的注释。 */
    searching: Boolean,
    showInboxBadge: Boolean,
) {
    // 圆钮本身是玻璃、只有一圈白色微光：面板从透明长起，贴近按钮时不带深色投影
    val inboxSource = rememberZoomOrigin(CircleShape, round = true, restFill = Color.Transparent, restShadow = false)
    val density = LocalDensity.current
    val actionFullWidth = with(density) { 48.dp.roundToPx() }
    // 融球展开/收起同一条进度：0 = 圆钮，1 = 搜索框 + 取消胶囊。
    val searchProgress = searchState.progress.coerceIn(0f, 1f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 搜索圆钮是融球的起点：展开时和头像一样**当帧**让出宽度。
        // 让位不能跟着 progress 慢慢来：搜索槽的终边如果还在动画里继续右移，
        // 搜索框的右边缘就会先向左再回来（宽度增长落后于左端点的左移）。
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val width = if (searching) 0 else (actionFullWidth * (1f - searchProgress)).roundToInt().coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints.fixed(actionFullWidth, constraints.maxHeight))
                    // 圆钮一直摆在动作区长满之后的那一处：它是搜索框收起的终点，宽度逐帧长回来时终点不能跟着跑
                    layout(width, placeable.height) { placeable.placeRelative(2 * (width - actionFullWidth), 0) }
                },
        ) {
            // 渐小、渐淡交给圆钮自己画（见 GlassHostTransform）：外面套图层透明度会把投影裁成矩形
            ProvideGlassHostTransform(scale = { 1f - searchState.progress.coerceIn(0f, 1f) }, alpha = { 1f - searchState.progress.coerceIn(0f, 1f) }) {
                TopAppBarSearchButton(
                    state = searchState,
                    style = searchStyle,
                    onClick = onSearchExpand,
                    contentDescription = "搜索",
                )
            }
        }
        // 右侧铃铛也给取消胶囊让位：布局宽度当帧交还（同搜索圆钮），
        // 缩放/透明度仍跟融球同一条进度。内容固定按 48dp 量、右边缘钉在动作区末端，
        // 所以布局让位时铃铛画在原位，不会跟着布局一起缩走。
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val width = if (searching) 0 else (actionFullWidth * (1f - searchProgress)).roundToInt().coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints.fixed(actionFullWidth, constraints.maxHeight))
                    // 渐小交给渲染器画，点击区不再跟着图层缩小：缩没了就不摆，免得看不见的铃铛压在取消胶囊上抢点击
                    layout(width, placeable.height) { if (searchProgress < 1f) placeable.place(width - placeable.width, 0) }
                },
        ) {
            // 视觉宽度始终不超过布局宽度，避免和分裂中的取消胶囊重叠。
            // 玻璃圆钮的渐小、渐淡交给它自己画（见 GlassHostTransform）。角标离铃铛中心有段距离，
            // 要绕铃铛中心缩，所以单独套一层、把外层（编辑态切换）交下来的宿主变换一并乘进去，里面不再重复乘
            val shrink = { 1f - searchState.progress.coerceIn(0f, 1f) }
            val outerHost = LocalGlassHostTransform.current
            Box {
                ProvideGlassHostTransform(scale = shrink, alpha = shrink) {
                    HomeRoundAction(
                        onClick = { onInbox(inboxSource) },
                        source = inboxSource,
                    ) {
                        InboxBell(
                            {},
                            clickable = false,
                            iconSize = 24.dp,
                            containerSize = HomeTopActionSize,
                            showBadge = false,
                        )
                    }
                }
                if (showInboxBadge) Box(
                    // 和圆钮同一块大小、同一个缩放中心
                    Modifier.matchParentSize().graphicsLayer {
                        val f = shrink()
                        val k = f * (outerHost?.scale?.invoke() ?: 1f)
                        alpha = f * (outerHost?.alpha?.invoke() ?: 1f)
                        scaleX = k
                        scaleY = k
                    },
                ) {
                    CompositionLocalProvider(LocalGlassHostTransform provides null) {
                        InboxUnreadBadge(
                            Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = (-2).dp, y = 8.dp)
                                .anchorCompanion(inboxSource.anchor),
                        )
                    }
                }
            }
        }
    }
}
