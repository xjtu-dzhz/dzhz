package com.xjtu.toolbox.shell

import com.xjtu.toolbox.ui.skin.LocalSkinTone
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.xjtu.toolbox.ui.glass.rememberCouiPageBackdrop
import com.xjtu.toolbox.ui.glass.GLASS_BAR_HEIGHT
import com.xjtu.toolbox.ui.glass.rememberCouiGlassBarBackdrop
import com.xjtu.toolbox.ui.glass.LocalCouiGlassBarBackdrop
import com.xjtu.toolbox.platform.smallestScreenWidthDp
import com.xjtu.toolbox.ui.WindowSize
import com.xjtu.toolbox.ui.currentWindowSize
import com.xjtu.toolbox.ui.isWideLayout
import com.xjtu.toolbox.platform.BackHandler
import top.yukonga.miuix.kmp.basic.NavigationBarDefaults
import top.yukonga.miuix.kmp.basic.NavigationRailDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.rememberNavigationRailState
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 共享壳：三端同壳的那一层 —— 顶栏 + 当前页 + 底栏/侧栏 + 壳级插槽。 */
@Composable
fun AppShell(
    nav: ShellNavState,
    page: @Composable (ShellPage, ShellPageInsets) -> Unit,
    pageHost: ShellPageHost = ShellPageHost.VISITED_TABS,
    contentWindowInsets: WindowInsets,
    glassStyle: Boolean,
    bottomInset: Dp,
    tabArt: ShellTabArt = ShellTabArt.None,
    rootModifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    snackbarHost: @Composable () -> Unit = {},
    topBar: (@Composable (ShellTab?, ShellHandles) -> Unit)? = null,
    barBubble: (@Composable (ShellHandles) -> Unit)? = null,
    /** 站在底栏上沿 / 侧栏底下的常驻附件（Android：小岱），见 [ShellBarAccessoryForm]。 */
    barAccessory: (@Composable (ShellBarAccessoryForm) -> Unit)? = null,
    /** 底栏本体的位置：底栏要变成别的东西（小岱的输入框）时，接手的一方从这里取。侧栏不报。 */
    barAnchor: com.xjtu.toolbox.ui.overlay.ElementAnchor? = null,
    railOverlay: (@Composable (ShellHandles) -> Unit)? = null,
    overlays: (@Composable (ShellHandles) -> Unit)? = null,
    sheets: (@Composable () -> Unit)? = null,
    restoring: Boolean = false,
    restoreStep: String = "",
    wideRailTabs: List<String>? = null,
    bottomTabIds: List<String>? = null,
    wideNavigationOnRight: Boolean = false,
    wideAccessoryExpanded: Boolean = false,
    /** 窗口坐标下会分隔或遮挡屏幕的折痕/铰链。 */
    separatingFold: Rect? = null,
    floatingRailBubble: (@Composable (ShellHandles, Dp, Boolean) -> Unit)? = null,
) {
    val wallpaper = rememberSharedPageWallpaper()
    val settings = remember { com.xjtu.toolbox.settings.SettingsStore() }
    val systemAvailable = com.xjtu.toolbox.ui.components.LocalSystemWallpaperAvailable.current
    val systemHome = remember(com.xjtu.toolbox.settings.HomeLayoutRevision.current, systemAvailable) {
        systemAvailable && settings.homeBackground == "system"
    }
    val isWide = isWideLayout()
    val chromeHidden = remember { mutableStateOf(false) }
    val hideBottomBar = !isWide && chromeHidden.value
    // 手机按 Compact 算：窗口宽度会在横屏应用切回、强制旋转、小窗时短暂超过 600dp，
    // 只看窗口宽度会让玻璃底栏一会儿变成不透明的悬浮胶囊、一会儿又变回来
    val windowSize = if (smallestScreenWidthDp() < 600) WindowSize.Compact else currentWindowSize()
    val form = shellForm(isWide, windowSize, glassStyle, wideGlassRail = wideRailTabs != null)
    val layout = ShellLayout(form, glassStyle, bottomInset)
    val bottomNav = remember(nav, bottomTabIds) { bottomTabIds?.let(nav::withVisibleTabs) ?: nav }
    val wideGlass = form == ShellForm.GLASS_RAIL
    val wideArea = if (wideGlass) floatingRailArea(separatingFold, wideNavigationOnRight) else null
    val surface = MiuixTheme.colorScheme.surface
    val wideBackdrop = if (wideGlass) rememberCouiPageBackdrop() else null
    SideEffect { wideBackdrop?.setBase(surface) }
    val effectiveBottomBarReserve = if (hideBottomBar) 0.dp else layout.bottomBarReserve

    // 返回键：只有接了这一档的端才注册（`:app` 的双击退出与关浮层都在这条回调里）
    if (onBack != null) BackHandler(onBack = onBack)

    // 选中 / 未选中只靠颜色区分（两态共用同一枚图标）
    val navSelectedContent = MiuixTheme.colorScheme.primary
    val navUnselectedContent = MiuixTheme.colorScheme.onSurfaceContainer
    val navItemColors = NavigationBarDefaults.navigationBarItemColors(
        selectedContentColor = navSelectedContent,
        unselectedContentColor = navUnselectedContent,
    )
    // 切页不做「从底栏那一格长出来」的放大（ShellTabZoom）：起点在左下/右下角，看着像弹出，
    // 已按需求关掉，底栏切页走整页左右滑（见 ShellTabHost 的 slide）。机制本身留在 ShellTabHost 里，恢复时把下面换成
    // rememberShellTabZoom(nav, enabled = form == ShellForm.GLASS_BAR) 即可。
    val tabZoom: ShellTabZoom? = null
    // 底栏与页面容器在窗口里的位置：只在绘制阶段读，不用 state
    val barGeometry = remember { BarGeometry() }

    // COUI 材质的页面采样源（画不出玻璃时为 null，走经典底栏）
    val couiGlassBackdrop = if (wideGlass) null else rememberCouiGlassBarBackdrop()
    // 和 ShellTabHost 的 solidBackdrop 底色一致
    couiGlassBackdrop?.setBase(if (systemHome) androidx.compose.ui.graphics.Color.Transparent else MiuixTheme.colorScheme.surface)
    val handles = ShellHandles(glassBarPresent = layout.glassBarPresent)

    // 端上那只气泡：底栏版和侧栏版共用同一份，各自只管定位
    val bubble: @Composable () -> Unit = { barBubble?.invoke(handles) }

    CompositionLocalProvider(
        LocalCouiGlassBarBackdrop provides couiGlassBackdrop,
        com.xjtu.toolbox.ui.LocalShellChromeHidden provides chromeHidden,
    ) {
    Box(Modifier.fillMaxSize().then(rootModifier)) {
        val railState = if (form == ShellForm.RAIL) rememberNavigationRailState() else null
        // 与 miuix 侧栏内部同一条弹簧，用来判断侧栏是否还在动
        val railProgress = if (railState != null) animateFloatAsState(
            targetValue = if (railState.isExpanded) 1f else 0f,
            animationSpec = spring(
                dampingRatio = 1f,
                stiffness = 322f,
                visibilityThreshold = 0.001f,
            ),
            label = "railProgress",
        ) else null
        // 窗口不到 840dp 时，展开的侧栏盖在页面上面，不再挤占页面宽度（#1040）：
        // 640dp 宽的窗口展开侧栏推开内容，页面只剩 400dp，分栏页的右栏被挤到零宽。
        // 这一档左边只留收起宽度的占位，展开、收起时页面宽度不变；更宽的窗口照旧推开内容。
        val overlayRail = railState != null && railOverlaysContent(windowSize)
        // 只在显隐切换时重组，不随动画每帧重组整个壳
        val scrimShown by remember(railState, railProgress) {
            derivedStateOf { railState?.isExpanded == true || (railProgress?.value ?: 0f) > 0.001f }
        }
        if (overlayRail && railState != null) {
            BackHandler(enabled = railState.isExpanded) { railState.collapse() }
            // 浮层侧栏里选了一格就收起来，和抽屉一样
            LaunchedEffect(nav.selected?.id) { railState.collapse() }
        }
        // Row 包 Scaffold：侧栏放在 Scaffold 外面，才不会随各 tab 顶栏高度变化上下跳
        Row(Modifier.fillMaxSize()) {
            if (overlayRail) {
                Spacer(Modifier.width(NavigationRailDefaults.MinWidth).fillMaxHeight())
            } else if (railState != null) {
                ShellNavigationRail(nav, railState, tabArt, barAccessory)
            }
            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (isWide) Modifier.clipToBounds() else Modifier)
                    .then(if (railState != null && railProgress != null && !overlayRail) Modifier.railSettledWidth(railState, railProgress) else Modifier),
                containerColor = if (systemHome) androidx.compose.ui.graphics.Color.Transparent else MiuixTheme.colorScheme.surface,
                contentWindowInsets = contentWindowInsets,
                snackbarHost = snackbarHost,
                bottomBar = {
                    if (!isWide && !glassStyle && !hideBottomBar) ClassicBottomBar(bottomNav, navItemColors, bubble, tabArt, barAccessory, barAnchor)
                },
                floatingToolbar = {
                    if (!hideBottomBar) when (form) {
                        // 量出底栏在窗口里的实际下沿：切页放大 / 收回的起止点按它算，不靠留白公式推
                        ShellForm.GLASS_BAR -> Box(Modifier.onGloballyPositioned { barGeometry.barBottom = it.boundsInWindow().bottom }) {
                            GlassBottomBar(
                                nav = bottomNav,
                                // 主题把选中块铺成实色，上面的字跟着换
                                selectedColor = LocalSkinTone.current?.onAccent ?: navSelectedContent,
                                unselectedColor = navUnselectedContent,
                                bottomPadding = layout.glassBarSlotBottomPadding,
                                bubble = bubble,
                                tabArt = tabArt,
                                accessory = barAccessory,
                                anchor = barAnchor,
                            )
                        }

                        ShellForm.FLOATING_PILL -> FloatingBottomBar(
                            nav = bottomNav,
                            colors = navItemColors,
                            offsetY = layout.bottomBarSlotOffsetY,
                            bubble = bubble,
                            tabArt = tabArt,
                            accessory = barAccessory,
                            anchor = barAnchor,
                        )

                        ShellForm.CLASSIC_BAR, ShellForm.RAIL, ShellForm.GLASS_RAIL -> Unit
                    }
                },
            ) { padding ->
                val layoutDirection = LocalLayoutDirection.current
                val statusTop = contentWindowInsets.asPaddingValues().calculateTopPadding()
                val barSeed = remember { BarHeightSeed() }
                // 顶部留白归每一页（见 ShellBarPage），这一层只垫左右和底。
                // 垫了多少就声明消费多少：经典底栏下页面里的 imePadding / windowInsetsPadding 才会扣掉底栏，不把输入框多抬一截
                val handled = if (wideGlass) PaddingValues(0.dp) else PaddingValues(
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection),
                    bottom = padding.calculateBottomPadding(),
                )
                val foregroundPadding = if (wideArea != null) {
                    val safe = contentWindowInsets.asPaddingValues()
                    wideRailForegroundPadding(
                        safe = safe,
                        direction = layoutDirection,
                        paneLeft = wideArea.left,
                        paneRight = wideArea.right,
                        onRight = wideNavigationOnRight,
                        hasAccessory = barAccessory != null,
                    )
                } else PaddingValues(0.dp)
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(handled)
                        .consumeWindowInsets(handled)
                        .onGloballyPositioned { barGeometry.hostTop = it.positionInWindow().y },
                ) {
                    ShellTabHost(
                        nav = nav,
                        pageHost = pageHost,
                        // 底栏形态才滑；侧栏是上下排的，左右滑对不上
                        slide = !isWide,
                        solidBackdrop = !systemHome,
                        modifier = Modifier
                            .then(wideBackdrop?.recordInto(Modifier) ?: Modifier)
                            .then(couiGlassBackdrop?.recordInto(Modifier) ?: Modifier),
                        zoom = tabZoom?.apply {
                            val density = LocalDensity.current
                            val edge = with(density) { 24.dp.toPx() }
                            val radius = with(density) { 24.dp.toPx() }
                            val fromBottom = with(density) {
                                (layout.glassBarSlotBottomPadding + GLASS_BAR_HEIGHT / 2 - padding.calculateBottomPadding()).toPx()
                            }
                            // 底栏中线距它下沿的距离（下沿以下是贴底留白）
                            val barCenterAboveBottom = with(density) { (layout.glassBarSlotBottomPadding + GLASS_BAR_HEIGHT / 2).toPx() }
                            origin = { index, count, size ->
                                val cx = edge + (size.width - edge * 2f) * (index + 0.5f) / count
                                // 优先用实测的底栏位置（换算到页面容器坐标）；还没量到时退回公式
                                val measured = barGeometry.barBottom
                                val cy = if (measured != null) measured - barCenterAboveBottom - barGeometry.hostTop
                                else size.height - fromBottom
                                androidx.compose.ui.geometry.Rect(cx - radius, cy - radius, cx + radius, cy + radius)
                            }
                        },
                    ) { p ->
                        ShellBarPage(
                            glass = glassStyle,
                            ownTopBar = p.tab?.drawsOwnTopBar == true,
                            statusTop = statusTop,
                            bar = if (topBar != null && p.tab?.drawsOwnTopBar != true) {
                                {
                                    topBar(p.tab, ShellHandles(glassBarPresent = handles.glassBarPresent))
                                }
                            } else {
                                null
                            },
                            seed = barSeed,
                            wallpaper = wallpaper.forRoute((p.target as? ShellTarget.App)?.route, onBar = true),
                            frostCards = p.target == ShellTarget.App(com.xjtu.toolbox.nav.AppRoute.Schedule),
                            fullBleedWallpaper = wideGlass,
                            foregroundPadding = foregroundPadding,
                            pageHandlesForegroundPadding = p.target == ShellTarget.App(com.xjtu.toolbox.nav.AppRoute.Main),
                            solidBehindPage = systemHome && p.target != ShellTarget.App(com.xjtu.toolbox.nav.AppRoute.Main),
                        ) { contentTop, contentShift ->
                            // 性能探针：这一格的组合耗时（录 trace 时按格 id 归账）
                            androidx.compose.ui.util.trace("xjtu:compose:tab:${p.tab?.id}") {
                                page(
                                    p,
                                    ShellPageInsets(
                                        contentTopPadding = contentTop,
                                        contentTopShift = contentShift,
                                        bottomBarReserve = effectiveBottomBarReserve,
                                        // 短提示落在底栏上方约 12dp：浮着的底栏预留按上限算（比实际上沿高约 8dp），只再空 4dp；
                                        // 经典底栏的预留是 0，但它占着 Scaffold 底部，按 Scaffold 量出来的底边再空 12dp
                                        messageClearance = if (effectiveBottomBarReserve > 0.dp) effectiveBottomBarReserve + 4.dp
                                            else padding.calculateBottomPadding() + 12.dp,
                                    ),
                                )
                            }
                        }
                    }

                    ShellRestoreBanner(
                        visible = restoring,
                        step = restoreStep,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = layout.bottomBarReserve),
                    )

                    sheets?.invoke()
                }
            }
        }

        if (overlayRail && railState != null && railProgress != null) {
            // 遮罩随侧栏展开渐显，点一下收起；完全收起后撤掉，不挡页面的点击
            if (scrimShown) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = railProgress.value }
                        .background(Color.Black.copy(alpha = 0.32f))
                        .pointerInput(railState) { detectTapGestures { railState.collapse() } },
                )
            }
            ShellNavigationRail(nav, railState, tabArt, barAccessory, Modifier.align(Alignment.CenterStart))
        }

        if (form == ShellForm.RAIL) railOverlay?.invoke(handles)
        if (wideArea != null) {
            Box(
                Modifier.fillMaxSize().absolutePadding(
                    left = wideArea.left + FLOATING_RAIL_EDGE_GAP,
                    right = wideArea.right + FLOATING_RAIL_EDGE_GAP,
                    top = wideArea.top + FLOATING_RAIL_EDGE_GAP,
                    bottom = wideArea.bottom + FLOATING_RAIL_EDGE_GAP,
                ),
            ) {
                val corner = if (wideNavigationOnRight) AbsoluteAlignment.BottomRight else AbsoluteAlignment.BottomLeft
                val rail = wideRailTabs.orEmpty().mapNotNull { id -> nav.tabs.tabs.firstOrNull { it.id == id } }
                WideGlassNavigationRail(nav, rail, wideBackdrop, Modifier.align(corner))
                if (barAccessory != null) {
                    WideCornerAccessory(
                        expanded = wideAccessoryExpanded,
                        onRight = wideNavigationOnRight,
                        modifier = Modifier.align(corner).absolutePadding(
                            left = if (wideNavigationOnRight) 0.dp else FLOATING_RAIL_WIDTH,
                            right = if (wideNavigationOnRight) FLOATING_RAIL_WIDTH else 0.dp,
                            bottom = 46.dp,
                        ),
                    ) { barAccessory(ShellBarAccessoryForm.WIDE_CORNER) }
                }
                val bubbleStart = FLOATING_RAIL_WIDTH + FLOATING_RAIL_ACCESSORY_WIDTH + 8.dp
                val bubbleWidth = (wideArea.width - FLOATING_RAIL_EDGE_GAP * 2 - bubbleStart).coerceAtMost(360.dp)
                if (floatingRailBubble != null && bubbleWidth >= 72.dp) {
                    Box(
                        Modifier.align(corner).absolutePadding(
                            left = if (wideNavigationOnRight) 0.dp else bubbleStart,
                            right = if (wideNavigationOnRight) bubbleStart else 0.dp,
                            bottom = 57.dp,
                        ),
                    ) { floatingRailBubble(handles, bubbleWidth, wideNavigationOnRight) }
                }
            }
        }

        // 盖满整屏的浮层（搜索、扫一扫）放在最外层，不放进 Scaffold 的内容区：
        // 放在内容区里时，Scaffold 把顶栏、底栏画在内容之上，状态栏和小白条那两条被主界面盖住。
        overlays?.invoke(handles)
    }
    }
}

@Composable
private fun WideCornerAccessory(
    expanded: Boolean,
    onRight: Boolean,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    var shown by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        if (!expanded && shown) delay(2_000)
        shown = expanded
    }
    val retreat = animateDpAsState(if (shown) 0.dp else 30.dp, tween(WIDE_PIDAI_PEEK_MS), label = "pidaiRetreat")
    val alpha = animateFloatAsState(if (shown) 1f else 0.6f, tween(WIDE_PIDAI_PEEK_MS), label = "pidaiEdgeAlpha")
    Box(
        modifier.size(FLOATING_RAIL_ACCESSORY_WIDTH)
            .graphicsLayer { this.alpha = alpha.value }
            .drawWithContent {
                // Clip the translated artwork at the rail's inner edge without shrinking the hit box.
                clipRect(top = -size.height, bottom = size.height * 2) {
                    translate(left = retreat.value.toPx() * if (onRight) 1 else -1) {
                        this@drawWithContent.drawContent()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

internal fun floatingRailPane(safe: Rect, fold: Rect?, minWidth: Float, minHeight: Float, onRight: Boolean = true): Rect {
    if (fold == null) return safe
    if (fold.width > fold.height && fold.top < safe.bottom && fold.bottom > safe.top) {
        val above = fold.top.coerceIn(safe.top, safe.bottom)
        val below = fold.bottom.coerceIn(safe.top, safe.bottom)
        return if (safe.bottom - below >= minHeight || safe.bottom - below >= above - safe.top) {
            safe.copy(top = below)
        } else {
            safe.copy(bottom = above)
        }
    }
    if (fold.height > fold.width && fold.left < safe.right && fold.right > safe.left) {
        val left = fold.left.coerceIn(safe.left, safe.right)
        val right = fold.right.coerceIn(safe.left, safe.right)
        val leftWidth = left - safe.left
        val rightWidth = safe.right - right
        val useRight = if (onRight) rightWidth >= minWidth || rightWidth >= leftWidth
            else leftWidth < minWidth && rightWidth > leftWidth
        return if (useRight) safe.copy(left = right) else safe.copy(right = left)
    }
    return safe
}

internal const val WIDE_PIDAI_PEEK_MS = 220

internal fun wideRailForegroundPadding(
    safe: PaddingValues,
    direction: androidx.compose.ui.unit.LayoutDirection,
    paneLeft: Dp,
    paneRight: Dp,
    onRight: Boolean,
    hasAccessory: Boolean,
): PaddingValues {
    val reserve = FLOATING_RAIL_EDGE_GAP + FLOATING_RAIL_WIDTH +
        if (hasAccessory) FLOATING_RAIL_ACCESSORY_WIDTH + 4.dp else 0.dp
    val left = maxOf(safe.calculateLeftPadding(direction), if (onRight) 0.dp else paneLeft + reserve)
    val right = maxOf(safe.calculateRightPadding(direction), if (onRight) paneRight + reserve else 0.dp)
    return PaddingValues.Absolute(left = left, right = right, bottom = safe.calculateBottomPadding())
}

private data class FloatingRailArea(val left: Dp, val top: Dp, val right: Dp, val bottom: Dp, val width: Dp)

@Composable
private fun floatingRailArea(fold: Rect?, onRight: Boolean): FloatingRailArea {
    // The keyboard moves the dialog. Its origin stays at the rail through opening and closing.
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.systemGestures).asPaddingValues()
    val direction = LocalLayoutDirection.current
    val window = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) {
        val left = insets.calculateLeftPadding(direction).toPx().coerceAtMost(window.width.toFloat())
        val top = insets.calculateTopPadding().toPx().coerceAtMost(window.height.toFloat())
        val safe = Rect(
            left = left,
            top = top,
            right = (window.width - insets.calculateRightPadding(direction).toPx()).coerceAtLeast(left),
            bottom = (window.height - insets.calculateBottomPadding().toPx()).coerceAtLeast(top),
        )
        val pane = floatingRailPane(safe, fold, 226.dp.toPx(), 104.dp.toPx(), onRight)
        FloatingRailArea(
            left = pane.left.toDp(),
            top = pane.top.toDp(),
            right = (window.width - pane.right).toDp(),
            bottom = (window.height - pane.bottom).toDp(),
            width = pane.width.toDp(),
        )
    }
}

/**
 * 共享壳算给当前页的那几格留白 —— 页自己拿去补（壳不知道页面内部怎么排版）。
 * 按值相等：壳重组时留白没变，页面插槽就能跳过。
 */
data class ShellPageInsets(
    /** 玻璃风格下这一页顶栏的稳定最大高度（没有顶栏时是状态栏高度）；经典风格恒为 0。 */
    val contentTopPadding: Dp,
    /** 浮在上面的底栏一共占掉多少（滚动内容末尾要留出来）。见 [ShellLayout.bottomBarReserve]。 */
    val bottomBarReserve: Dp,
    /** 全 App 短提示要离屏幕底边多高才不压住底栏（浮空底栏或经典底栏都算）。 */
    val messageClearance: Dp = 0.dp,
    /**
     * 壳为了对齐 [contentTopPadding] 把这一页整体上移的量（稳定值 − 当前实际顶栏高度）。
     * 页面里贴着屏幕顶边画的装饰（比如首页的渐进模糊带）要自己补回这段，不然会被顶出屏幕。
     * 只在布局阶段读。
     */
    val contentTopShift: () -> Dp = { 0.dp },
)

/** 共享壳交给端上插槽的那几样把手（按值相等，理由同 [ShellPageInsets]）。 */
data class ShellHandles(
    /** 玻璃胶囊底栏在场（决定气泡该不该用 COUI 材质）。 */
    val glassBarPresent: Boolean,
)

/** 底栏下沿与页面容器顶边在窗口里的位置（px），切页放大 / 收回按它找按钮。 */
private class BarGeometry {
    var barBottom: Float? = null
    var hostTop: Float = 0f
}

/**
 * 展开的侧栏是否盖在页面上面（#1040）。窗口不到 840dp（Medium 档）时推开内容，页面会只剩一半宽，
 * 这一档改成浮层；Expanded 档宽度富余，展开照旧推开内容。规则同 Material 3 的 modal 展开侧栏。
 */
fun railOverlaysContent(windowSize: WindowSize): Boolean = windowSize != WindowSize.Expanded
