package com.xjtu.toolbox.lab

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.ui.components.SearchMorphButton
import com.xjtu.toolbox.ui.components.SearchMorphField
import com.xjtu.toolbox.ui.components.SilkLight
import com.xjtu.toolbox.ui.components.SilkPalettes
import com.xjtu.toolbox.ui.components.YieldTo
import com.xjtu.toolbox.ui.components.rememberSearchMorph
import com.xjtu.toolbox.ui.components.yieldTo
import com.xjtu.toolbox.ui.glass.CouiHomeTopBarSurface
import com.xjtu.toolbox.ui.glass.CouiToolbarActionButton
import com.xjtu.toolbox.ui.glass.ProvideGlassHostTransform
import com.xjtu.toolbox.ui.glass.coui.LocalCouiContentColor
import com.xjtu.toolbox.ui.glass.coui.TopAppBarSearch
import com.xjtu.toolbox.ui.glass.coui.TopAppBarSearchButton
import com.xjtu.toolbox.ui.glass.coui.rememberCouiTopAppBarSearchState
import com.xjtu.toolbox.ui.glass.rememberCouiPageBackdrop
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val Services = listOf("成绩查询", "空闲教室", "图书馆座位", "校园卡", "校车", "考勤", "体测", "学校课程", "付款码", "校园地图", "通知公告", "场馆预订")

/** 仿首页的顶栏：右上角搜索圆钮点开成搜索框，下面换成结果。 */
@Composable
internal fun SearchPage(old: Boolean) {
    var open by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val page = rememberCouiPageBackdrop()
    fun show() { text = ""; open = true }
    BackHandler(open) { open = false }
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        Box((page?.recordInto(Modifier) ?: Modifier).fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
            LazyColumn(Modifier.fillMaxSize()) {
                item { Box(Modifier.fillMaxWidth().height(280.dp)) { SilkLight(if (LocalIsDarkTheme.current) SilkPalettes.Dusk else SilkPalettes.Dawn) } }
                items(Services + Services) { Box(Modifier.padding(16.dp, 6.dp)) { Item(it, old) } }
            }
            AnimatedVisibility(open, enter = fadeIn(tween(220)), exit = fadeOut(tween(200))) {
                LazyColumn(
                    Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface).imePadding(),
                    contentPadding = PaddingValues(16.dp, 116.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { items(Services.filter { text in it }) { Item(it, old) } }
            }
        }
        CouiHomeTopBarSurface(page, Modifier.fillMaxWidth(), backgroundAlpha = { 0f }) {
            Box(Modifier.statusBarsPadding().fillMaxWidth().height(64.dp)) {
                if (old) OldSearchBar(open, text, { text = it }, ::show) { open = false }
                else NewSearchBar(open, text, { text = it }, ::show) { open = false }
            }
        }
    }
}

@Composable
private fun NewSearchBar(open: Boolean, text: String, change: (String) -> Unit, show: () -> Unit, close: () -> Unit) = Box(Modifier.fillMaxSize()) {
    val morph = rememberSearchMorph(open)
    Row(Modifier.fillMaxSize().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Title("新首页搜索", Modifier.weight(1f).yieldTo(morph))
        SearchMorphButton(morph, show)
        YieldTo(morph) { Bell() }
    }
    SearchMorphField(morph, open, text, change, close, label = "搜索功能")
}

@Composable
private fun OldSearchBar(open: Boolean, text: String, change: (String) -> Unit, show: () -> Unit, close: () -> Unit) {
    val state = rememberCouiTopAppBarSearchState(open)
    val left = { 1f - state.progress.coerceIn(0f, 1f) }
    Row(Modifier.fillMaxSize().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TopAppBarSearch(
                state = state, query = text, onQueryChange = change, onSearch = {}, placeholder = "搜索功能", focusPending = open, onFocused = {},
                action = { Text("取消", color = LocalCouiContentColor.current, fontSize = 15.sp, fontWeight = FontWeight.Medium) }, onActionClick = close,
            ) { Title("旧首页搜索") }
        }
        if (!open) {
            TopAppBarSearchButton(state = state, onClick = show, contentDescription = "搜索")
            ProvideGlassHostTransform(scale = left, alpha = left) { Bell() }
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) = Text(text, modifier, fontWeight = FontWeight.SemiBold, style = MiuixTheme.textStyles.title3)

@Composable
private fun Bell() = CouiToolbarActionButton({}) { Icon(Icons.Default.Notifications, "消息", Modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurface) }
