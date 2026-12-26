package com.xjtu.toolbox.shell

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.xjtu.toolbox.agent.ProactiveBubbleHost
import io.github.dzhz.ui.glass.GlassBottomTabs
import io.github.dzhz.ui.glass.GlassPageBackdrop
import io.github.dzhz.ui.glass.GlassSideBar
import io.github.dzhz.ui.glass.GlassTab
import io.github.dzhz.ui.overlay.ElementAnchor
import io.github.dzhz.ui.overlay.elementAnchor
import io.github.dzhz.ui.page.DockState
import io.github.dzhz.ui.page.dockBody
import io.github.dzhz.ui.page.dockItem
import io.github.dzhz.ui.skin.LocalSkinTone
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationBarItemColors
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/*
 * 经典底栏、玻璃底栏、竖向胶囊；「屁岱那一格」的画法走 [ShellTabArt] 这条缝。
 * 玻璃底栏和竖向胶囊怎么进出由库里的 `SinkingDock`、`SideDock` 管，这里只管栏本身和站在栏上的东西。
 */

/** 经典底栏（界面风格选「经典」时用）。格数与顺序由 [ShellNavState.tabs] 说。 */
@Composable
fun ClassicBottomBar(
    nav: ShellNavState,
    colors: NavigationBarItemColors,
    bubble: @Composable () -> Unit,
    tabArt: ShellTabArt = ShellTabArt.None,
    accessory: (@Composable (ShellBarAccessoryForm) -> Unit)? = null,
    anchor: ElementAnchor? = null,
) {
    Column {
        Box(if (accessory != null) Modifier.offset(y = -PERCH_HEIGHT) else Modifier) { bubble() }
        if (accessory != null) BarPerch { accessory(ShellBarAccessoryForm.CLASSIC) }
        NavigationBar(modifier = Modifier.anchoredTo(anchor), mode = NavigationBarDisplayMode.IconAndText) {
            nav.tabs.tabs.forEach { tab ->
                if (tabArt.handles(tab)) {
                    tabArt.barTab(
                        current = nav.selected,
                        tab = tab,
                        selected = nav.selected?.id == tab.id,
                        variant = ShellTabVariant(
                            diameter = 38.dp,
                            liftUp = 8.dp,
                            paper = MiuixTheme.colorScheme.surface,
                            // 「中心那一格像普通 tab 一样占 1/5 宽」：这一格自己不是 NavigationBarItem，
                            // 宽度得由这里给（`RowScope` 的 weight 只在这里拿得到）
                            modifier = Modifier.weight(1f),
                            onClick = { nav.onSelect(tab) },
                        ),
                    )
                } else {
                    NavigationBarItem(
                        selected = nav.selected?.id == tab.id,
                        onClick = { nav.onSelect(tab) },
                        icon = tab.shownIcon,
                        label = tab.label,
                        colors = colors,
                        badge = nav.badge(tab),
                    )
                }
            }
        }
    }
}

/** 玻璃胶囊底栏，可以拖动切 tab。只有图标，胶囊收到刚好包住它们（[glassPillWidth]）。 */
@Composable
internal fun ShellGlassBar(nav: ShellNavState, selectedColor: Color, unselectedColor: Color, tabArt: ShellTabArt, anchor: ElementAnchor?) = GlassBottomTabs(
    tabs = nav.tabs.tabs.mapIndexed { index, tab ->
        GlassTab(key = tab) { selected ->
            Box(Modifier.dockItem(index, nav.tabs.size)) {
                if (tabArt.handles(tab)) tabArt.barTab(
                    current = nav.selected,
                    tab = tab,
                    selected = selected,
                    variant = ShellTabVariant(diameter = 40.dp, paper = MiuixTheme.colorScheme.surfaceContainerHigh, onClick = { nav.onSelect(tab) }),
                ) else {
                    Icon(tab.shownIcon, contentDescription = tab.label, tint = if (selected) selectedColor else unselectedColor, modifier = Modifier.size(tab.iconSize))
                    TabBadge(nav, tab)
                }
            }
        }
    },
    // -1（当前页不属于任何一格）一格都不高亮
    selectedIndex = nav.tabs.indexOf(nav.selected?.id),
    onTabSelected = { nav.onSelect(nav.tabs[it]) },
    maxWidth = glassPillWidth(nav.tabs.size),
    capsuleModifier = Modifier.dockBody().anchoredTo(anchor),
)

/** 每格 52dp，加格间 4dp 和两头 8dp。格子少时也留够附件在上面走动的宽度。 */
fun glassPillWidth(tabs: Int): Dp = maxOf(52.dp * tabs + 4.dp * (tabs - 1) + 16.dp, 232.dp)

/** 竖向胶囊：图标加名字，[backdrop] 为 null 时是实底。 */
@Composable
internal fun ShellSideBar(nav: ShellNavState, backdrop: GlassPageBackdrop?, tabArt: ShellTabArt, anchor: ElementAnchor?) = GlassSideBar(
    tabs = nav.tabs.tabs.map { tab ->
        GlassTab(key = tab) { selected ->
            Box(contentAlignment = Alignment.Center) {
                if (tabArt.handles(tab)) tabArt.barTab(
                    current = nav.selected,
                    tab = tab,
                    selected = selected,
                    variant = ShellTabVariant(diameter = 40.dp, paper = MiuixTheme.colorScheme.surfaceContainerHigh, vertical = true, onClick = { nav.onSelect(tab) }),
                ) else {
                    // 和底栏同一套颜色：主题把选中块铺成实色时字跟着换
                    val ink = if (selected) LocalSkinTone.current?.onAccent ?: MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceContainer
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box {
                            Icon(tab.shownIcon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
                            TabBadge(nav, tab)
                        }
                        Text(tab.label, color = ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    },
    selectedIndex = nav.tabs.indexOf(nav.selected?.id),
    onTabSelected = { nav.onSelect(nav.tabs[it]) },
    modifier = Modifier.anchoredTo(anchor),
    pageBackdrop = backdrop,
)

@Composable
private fun BoxScope.TabBadge(nav: ShellNavState, tab: ShellTab) {
    nav.badge(tab)?.let { badge -> Box(Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-4).dp)) { badge() } }
}

/** 把栏的位置报给 [anchor]；栏变成别的东西时由它藏起整条。 */
private fun Modifier.anchoredTo(anchor: ElementAnchor?): Modifier = if (anchor == null) this else elementAnchor(anchor)

/** 站在栏上的附件约有多高：气泡让到它头顶上面。 */
internal val PERCH_HEIGHT = 54.dp

/** 经典底栏上附件站的地方：底边对着栏的上沿，靠右。自己不占高度，往上溢出绘制，栏的高度、页面的留白都不变。 */
@Composable
private fun BarPerch(content: @Composable () -> Unit) = Box(
    Modifier.fillMaxWidth().zIndex(1f)
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, 0) { placeable.place(0, -placeable.height) }
        }
        .padding(end = 16.dp),
    contentAlignment = Alignment.BottomEnd,
) { content() }

/** 站在玻璃底栏上沿靠右。底栏退场时它原地淡掉，位置不跟着动：别的东西还要从这儿接手它。 */
@Composable
internal fun BoxScope.StandingAccessory(dock: DockState, content: @Composable () -> Unit) =
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp).graphicsLayer { alpha = (1f - dock.sunk).coerceIn(0f, 1f) }) { content() }

/** 从竖向胶囊后面探出半个身子，按着它、或它有话要说时整个出来。 */
@Composable
internal fun BoxScope.PeekingAccessory(dock: DockState, onRight: Boolean, content: @Composable () -> Unit) {
    var held by remember { mutableStateOf(false) }
    val out = held || ProactiveBubbleHost.message != null
    val hidden by animateDpAsState(if (out) 0.dp else 26.dp, spring(0.8f, 320f), label = "accessoryPeek")
    Box(
        Modifier
            .align(if (onRight) AbsoluteAlignment.BottomRight else AbsoluteAlignment.BottomLeft)
            .padding(bottom = 20.dp)
            .offset { IntOffset(hidden.roundToPx() * if (onRight) 1 else -1, 0) }
            .graphicsLayer { alpha = (1f - dock.sunk).coerceIn(0f, 1f) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    held = true
                    try { waitForUpOrCancellation(PointerEventPass.Initial) } finally { held = false }
                }
            },
    ) { content() }
}

/** 附件平时露在胶囊外面多宽，正文按它再让开一点。 */
internal val PEEK_WIDTH = 36.dp
