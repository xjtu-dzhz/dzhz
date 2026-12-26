package com.xjtu.toolbox.lab

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.lab.old.CouiIconMenu as OldIconMenu
import com.xjtu.toolbox.ui.components.AppDropdownPreference
import com.xjtu.toolbox.ui.components.ContinuousRoundedShape
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.StepSlider
import com.xjtu.toolbox.ui.glass.CouiIconMenu
import com.xjtu.toolbox.ui.glass.coui.LocalCouiToolbarBackdrop
import com.xjtu.toolbox.ui.glass.coui.couiBackdrop
import com.xjtu.toolbox.ui.glass.coui.rememberCouiBackdrop
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 第五批：分档滑块、带子菜单的菜单。 */
@Composable
internal fun BatchFive() = Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
    SmallTopAppBar("第五批")
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding().padding(bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Steps()
        Label("带子菜单的菜单：左边旧的，右边新的。点开「排序方式」看箭头和下面那条线；开着子菜单时点一下外面，看整组怎么收回按钮；收到一半再点按钮，会原路退回去")
        SubMenus()
        Label("设置行里弹出的菜单：打开时里面的字现在也由糊变清，和按钮变菜单是同一套")
        RowMenus()
    }
}

@Composable
private fun Steps() {
    val efforts = listOf("低", "中", "高", "最高")
    var effort by remember { mutableIntStateOf(1) }
    var size by remember { mutableIntStateOf(1) }
    var tone by remember { mutableIntStateOf(0) }
    Label("分档滑块：慢慢拖，靠近哪一档就被吸过去，过一档轻震一下，滑块会拉长；上面只有第一个字在换。旧的要点开菜单才能选")
    Panel { AppDropdownPreference("旧思考强度", efforts.map { it + "思考" }, effort, { effort = it }) }
    Panel(20) { StepSlider(efforts, effort, { effort = it }, title = "新思考强度", suffix = "思考") }
    Panel(20) { StepSlider(listOf("小", "标准", "大", "特大"), size, { size = it }, title = "字号") }
    Label("几种只是并列、没有高低时，左边不填色")
    Panel(20) { StepSlider(listOf("简洁", "平衡", "详细"), tone, { tone = it }, title = "回答风格", filled = false) }
}

@Composable
private fun Panel(inside: Int = 0, content: @Composable () -> Unit) =
    Box(Modifier.fillMaxWidth().clip(ContinuousRoundedShape(24.dp)).background(LayerColors.card).padding(inside.dp)) { content() }

private val Sorts = listOf("按时间", "按名称", "按大小", "按类型")

@Composable
private fun SubMenus() = Box(Modifier.fillMaxWidth().height(420.dp)) {
    val backdrop = rememberCouiBackdrop()
    Box(
        Modifier.fillMaxSize().couiBackdrop(backdrop).clip(ContinuousRoundedShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFBFD8FF), Color(0xFFFFE1C7), Color(0xFFD9F2DC)))),
    )
    var sort by remember { mutableIntStateOf(0) }
    var old by remember { mutableStateOf(false) }
    var new by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalCouiToolbarBackdrop provides backdrop) {
        Box(Modifier.align(Alignment.TopStart).padding(12.dp)) {
            OldIconMenu(old, { old = it }, icon = { Text("旧") }) {
                option("旧·新建文件夹") {}
                submenu("排序方式", Sorts[sort]) { Sorts.forEachIndexed { i, name -> option(name, selected = i == sort) { sort = i } } }
                option("多选") {}
                option("刷新") {}
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
            CouiIconMenu(new, { new = it }, icon = { Text("新") }) {
                option("新·新建文件夹") {}
                submenu("排序方式", Sorts[sort]) { Sorts.forEachIndexed { i, name -> option(name, selected = i == sort) { sort = i } } }
                option("多选") {}
                option("刷新") {}
            }
        }
    }
}

@Composable
private fun RowMenus() {
    var at by remember { mutableIntStateOf(0) }
    val names = listOf("跟随系统", "浅色", "深色")
    Panel { AppDropdownPreference("新·深浅色", names, at, { at = it }) }
}
