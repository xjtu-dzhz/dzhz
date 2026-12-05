package com.xjtu.toolbox.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.fitness.SportsFitnessModule
import com.xjtu.toolbox.ui.components.AppCardColor
import com.xjtu.toolbox.ui.components.AppSearchBar
import com.xjtu.toolbox.ui.components.EmptyState
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class SportsService(
    val title: String,
    val icon: ImageVector,
    val onOpen: () -> Unit,
)

internal data class SportsServiceGroup(
    val title: String,
    val color: Color,
    val services: List<SportsService>,
    val onOpen: (() -> Unit)? = null,
)

private val courseColor = Color(0xFF346CC5)
private val runColor = Color(0xFF288577)
private val fitnessColor = Color(0xFF7860B4)

internal fun sportsHomeGroups(vm: CampusSportsViewModel, onOpenWeb: (String) -> Unit): List<SportsServiceGroup> = listOf(
    SportsServiceGroup("体育课程", courseColor, listOf(
        SportsService("课程查询", Icons.Outlined.SportsBasketball) { vm.enter(SportsDestination.Courses()) },
    ), { vm.enter(SportsDestination.Courses()) }),
    SportsServiceGroup("乐跑", runColor, listOf(
        SportsService("成绩与记录", Icons.Outlined.Insights) { vm.enter(SportsDestination.Run()) },
        SportsService("学校规则", Icons.AutoMirrored.Outlined.Rule) { vm.enter(SportsDestination.RunRules) },
    ), { vm.enter(SportsDestination.Run()) }),
    SportsServiceGroup("体质测试", fitnessColor, sportsFitnessServices(vm, emptyList(), onOpenWeb),
        { vm.enter(SportsDestination.FitnessHome) }),
)

internal fun sportsFitnessGroups(
    vm: CampusSportsViewModel, modules: List<SportsFitnessModule>, onOpenWeb: (String) -> Unit,
): List<SportsServiceGroup> {
    val entries = sportsFitnessServices(vm, modules, onOpenWeb)
    val bookings = setOf("体测预约", "我的预约")
    val scores = setOf("一年多测成绩", "补测查询", "毕业分数", "评分标准")
    val groups = listOf(
        SportsServiceGroup("预约办理", courseColor, entries.filter { it.title in bookings }),
        SportsServiceGroup("成绩与标准", fitnessColor, entries.filter { it.title in scores }),
        SportsServiceGroup("体测服务", runColor, entries.filter { it.title !in bookings && it.title !in scores }),
    )
    val extra = modules.filter { module -> entries.none { it.title == module.name } && module.id != "1415" }
        .map { module -> SportsService(module.name, Icons.Outlined.Apps) { vm.openModule(module, onOpenWeb) } }
    return groups + if (extra.isEmpty()) emptyList() else listOf(SportsServiceGroup("其他服务", fitnessColor, extra))
}

private fun sportsFitnessServices(
    vm: CampusSportsViewModel, modules: List<SportsFitnessModule>, onOpenWeb: (String) -> Unit,
): List<SportsService> {
    fun native(name: String, icon: ImageVector, target: SportsDestination) = SportsService(name, icon) {
        val module = modules.firstOrNull { it.name == name || name == "体测二维码" && it.id == "1415" }
        if (target == SportsDestination.Standards) vm.enter(target)
        else if (module != null && module.message.isNotBlank()) vm.reportLocalFailure(module.message)
        else vm.enterFitnessService(name, target)
    }
    return listOf(
        native("体测公告", Icons.Outlined.Campaign, SportsDestination.Notices()),
        native("体测预约", Icons.Outlined.CalendarMonth, SportsDestination.Booking),
        native("我的预约", Icons.Outlined.EventAvailable, SportsDestination.MyBookings),
        native("一年多测成绩", Icons.Outlined.Assessment, SportsDestination.Fitness),
        native("免测申请", Icons.Outlined.HealthAndSafety, SportsDestination.ExemptionForm),
        SportsService("补测查询", Icons.AutoMirrored.Outlined.OpenInNew) {
            modules.firstOrNull { it.name == "补测查询" }?.let { vm.openModule(it, onOpenWeb) }
                ?: vm.openModuleByName("补测查询", onOpenWeb)
        },
        native("毕业分数", Icons.Outlined.School, SportsDestination.Graduation),
        native("评分标准", Icons.Outlined.Equalizer, SportsDestination.Standards),
        native("体测二维码", Icons.Outlined.QrCode2, SportsDestination.QrCode),
    )
}

internal fun LazyListScope.sportsServiceDirectory(
    groups: List<SportsServiceGroup>, query: String, onQuery: (String) -> Unit, enabled: Boolean,
) {
    item {
        AppSearchBar(query, onQuery, label = "搜索 ${groups.sumOf { it.services.size }} 项体育服务",
            modifier = Modifier.fillMaxWidth())
    }
    val visible = groups.map { group -> group.copy(services = group.services.filter { it.title.contains(query.trim(), ignoreCase = true) }) }
        .filter { it.services.isNotEmpty() }
    if (visible.isEmpty()) item { EmptyState("没有找到相关服务") }
    visible.forEach { group ->
        item(key = group.title) { SportsDirectorySection(group, enabled) }
    }
}

/** Uses Growth Support's section spacing, colored icons and service tiles. */
@Composable
private fun SportsDirectorySection(group: SportsServiceGroup, enabled: Boolean) {
    val fontScale = LocalDensity.current.fontScale
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppCardColor)
        .padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 6.dp)) {
        val heading = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        Row((group.onOpen?.let { heading.clickable(enabled = enabled, onClick = it) } ?: heading)
            .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(group.title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text("${group.services.size}", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(6.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (fontScale > 1.3f) (maxWidth / (84.dp * fontScale)).toInt().coerceIn(2, 8)
                else (maxWidth / 84.dp).toInt().coerceIn(4, 8)
            Column {
                group.services.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { service ->
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = enabled, role = Role.Button, onClickLabel = "打开${service.title}", onClick = service.onOpen)
                                .padding(horizontal = 2.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(group.color.copy(alpha = .12f)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(service.icon, null, Modifier.size(27.dp), tint = group.color)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(service.title, style = MiuixTheme.textStyles.footnote1, textAlign = TextAlign.Center,
                                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
