package com.xjtu.toolbox.lab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.Recede
import com.xjtu.toolbox.nav.RecedePage
import com.xjtu.toolbox.nav.RecedingContent
import com.xjtu.toolbox.nav.rememberZoomOrigin
import com.xjtu.toolbox.nav.zoomOrigin
import com.xjtu.toolbox.ui.components.AppSegmentedTabs
import com.xjtu.toolbox.ui.components.ContinuousRoundedShape
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.SinkingDock
import com.xjtu.toolbox.ui.components.dockItem
import com.xjtu.toolbox.ui.glass.CouiGlassBarBackdrop
import com.xjtu.toolbox.ui.glass.GlassBottomTabs
import com.xjtu.toolbox.ui.glass.GlassTab
import com.xjtu.toolbox.ui.glass.LocalCouiGlassBarBackdrop
import com.xjtu.toolbox.ui.glass.rememberCouiGlassBarBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 三种：0 跟着主页内容一起糊、缩（盒子现在的）；1 直直往下退（Mochi 的）；2 新的。 */
internal var dockWay by mutableIntStateOf(2)
private var dockTab by mutableIntStateOf(0)

private val Cards = listOf(Color(0xFFDDEBFF), Color(0xFFFFE9D6), Color(0xFFE6F6E3), Color(0xFFF1E8FF))

/** 仿主页：卡片点开成一页，看底栏怎么走。返回手势拖着时它跟手露出来。 */
@Composable
internal fun DockHomePage(go: (AppRoute) -> Unit, peek: (Float) -> Unit) {
    val scope = LocalNavTransitionScope.current
    val glass = rememberCouiGlassBarBackdrop()
    val surface = MiuixTheme.colorScheme.surface
    glass?.setBase(surface)
    RecedePage({
        // 顺带把返回手势拖了多少报给外面那条底栏
        val depth = scope.relativeDepth
        peek(if (scope.gesture != null && depth in 0f..1f) 1f - depth else 0f)
        Recede.ofPage(AppRoute.SsActivity::class, depth)
    }) {
        Box(Modifier.fillMaxSize().background(surface)) {
            RecedingContent(Modifier.fillMaxSize()) {
                Column((glass?.recordInto(Modifier) ?: Modifier).fillMaxSize().background(surface)) {
                    SmallTopAppBar("底栏的进出")
                    LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 140.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Label("选一种，再点下面的卡片进去、返回。返回时慢慢往右拖，看底栏跟不跟手")
                            Box(Modifier.padding(top = 8.dp)) { AppSegmentedTabs(listOf("盒子现在", "直接往下", "新的"), dockWay, { dockWay = it }) }
                        }
                        items(8) { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(2) { col ->
                                    val shape = ContinuousRoundedShape(24.dp)
                                    val color = Cards[(row * 2 + col) % 4]
                                    val origin = rememberZoomOrigin(shape, fill = color)
                                    Box(
                                        Modifier.weight(1f).height(110.dp).zoomOrigin(origin).clip(shape).background(color).clickable { origin.open(AppRoute.Match) { go(AppRoute.Match) } }.padding(16.dp),
                                    ) { Text("卡片 ${row * 2 + col + 1}", color = Color(0xFF222222)) }
                                }
                            }
                        }
                    }
                }
                if (dockWay == 0) CompositionLocalProvider(LocalCouiGlassBarBackdrop provides glass) { DemoDock(Modifier.align(Alignment.BottomCenter)) }
            }
        }
    }
}

/** 放在返回栈外面的那条底栏。 */
@Composable
internal fun BoxScope.DockOutside(away: Boolean, peek: () -> Float, glass: CouiGlassBarBackdrop?) {
    CompositionLocalProvider(LocalCouiGlassBarBackdrop provides glass) {
        SinkingDock(away || dockWay == 0, Modifier.align(Alignment.BottomCenter), peek = { if (dockWay == 0) 0f else peek() }, plain = dockWay == 1) { DemoDock(Modifier) }
    }
}

@Composable
private fun DemoDock(modifier: Modifier) = Box(modifier) {
    val icons = remember { listOf(Icons.Default.Home, Icons.Default.DateRange, Icons.Default.AutoAwesome, Icons.Default.Person) }
    GlassBottomTabs(
        icons.mapIndexed { i, icon ->
            GlassTab(i) { chosen ->
                Icon(icon, null, Modifier.size(25.dp).dockItem(i, icons.size), tint = if (chosen) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceContainer)
            }
        },
        dockTab, { dockTab = it }, maxWidth = 330.dp,
    )
}

@Composable
internal fun DockInnerPage() = Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
    SmallTopAppBar("功能页")
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
        repeat(9) { Box(Modifier.fillMaxWidth().clip(ContinuousRoundedShape(22.dp)).background(LayerColors.card).padding(18.dp)) { Text("第 ${it + 1} 行") } }
    }
}
