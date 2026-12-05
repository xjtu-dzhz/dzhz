package com.xjtu.toolbox.sports

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Place
import com.xjtu.toolbox.fitness.*
import com.xjtu.toolbox.ui.components.AppDatePickerDialog
import com.xjtu.toolbox.ui.components.EmptyState
import kotlinx.datetime.LocalDate
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults

internal fun LazyListScope.sportsPlan(page: SportsBookingPlan, vm: CampusSportsViewModel) {
    if (page.id.isBlank()) item { EmptyState("暂未开放个人预约") }
    else if (page.blocked) item { SportsCard { Text("学校暂未开放你的体测预约资格，请联系体育学院核实。") } }
    else {
        item { SportsFields(listOfNotNull(page.description.takeIf { it.isNotBlank() }?.let { SportsField("计划说明", it) }), page.name) }
        if (page.locations.isEmpty()) item { EmptyState("学校暂未配置预约地点") }
        else item { SportsSectionTitle("选择体测地点") }
        itemsIndexed(page.locations, key = { index, row -> "${row.id}_$index" }) { _, row ->
            SportsChoice(row.name, onClick = { vm.open(SportsDestination.Slots(page.id, row.id, "2099-01-01")) },
                enabled = row.id.isNotBlank(), icon = Icons.Outlined.Place)
        }
    }
}

internal fun LazyListScope.sportsSlotFilters(dates: List<String>, target: SportsDestination.Slots, vm: CampusSportsViewModel) {
    if (dates.isNotEmpty() || target.date != "2099-01-01") item("slot-tabs") {
        val options = if (target.date == "2099-01-01" || target.date in dates) dates else dates + target.date
        SportsFilters(
            tabs = listOf("全部可预约日期") + options,
            selectedTabIndex = if (target.date == "2099-01-01") 0 else options.indexOf(target.date) + 1,
            onTabSelected = { vm.open(target.copy(date = if (it == 0) "2099-01-01" else options[it - 1]), replace = true) },
        )
    }
    item("slot-date") { SportsBookingDatePicker(target, vm) }
}

internal fun LazyListScope.sportsSlots(page: SportsBookingSlots, vm: CampusSportsViewModel) {
    if (page.items.isEmpty()) item { EmptyState("该日期暂无预约时段") }
    else item { SportsSectionTitle("预约时段") }
    sportsBookingRows(page.items, vm)
}

@Composable
private fun SportsBookingDatePicker(target: SportsDestination.Slots, vm: CampusSportsViewModel) {
    var show by remember { mutableStateOf(false) }
    val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))
    val initial = runCatching { LocalDate.parse(target.date) }.getOrNull()?.takeUnless { target.date == "2099-01-01" }
        ?.coerceIn(LocalDate.parse(today.toString()), LocalDate.parse(today.plusYears(1).toString()))
        ?: LocalDate.parse(today.toString())
    TextButton(if (target.date == "2099-01-01") "选择预约日期" else "预约日期：${target.date}", { show = true })
    AppDatePickerDialog(
        show = show, title = "预约日期", date = initial,
        minDate = LocalDate.parse(today.toString()), maxDate = LocalDate.parse(today.plusYears(1).toString()),
        onDismiss = { show = false },
        onConfirm = { show = false; vm.open(target.copy(date = it.toString()), replace = true) },
    )
}

internal fun LazyListScope.sportsBookings(rows: List<SportsBookingSlot>, vm: CampusSportsViewModel) {
    if (rows.isEmpty()) item { EmptyState("暂无体测预约") }
    sportsBookingRows(rows, vm)
}

private fun LazyListScope.sportsBookingRows(rows: List<SportsBookingSlot>, vm: CampusSportsViewModel) {
    itemsIndexed(rows, key = { index, row -> "${row.classId}_${row.date}_${row.testTime}_$index" }) { _, row ->
        SportsChoice(
            "${row.name.ifBlank { "体测" }} ${row.testTime}",
            listOf(row.date, row.summary).filter { it.isNotBlank() }.joinToString("\n"),
            { vm.open(SportsDestination.BookingDetail(row)) }, enabled = row.classId.isNotBlank(),
            icon = Icons.Outlined.EventAvailable,
        )
    }
}

internal fun LazyListScope.sportsBookingDetail(page: SportsBookingDetail, vm: CampusSportsViewModel) {
    val detailFields = page.fields.ifEmpty { listOf(SportsField("测试计划", page.title)) }
    val groups = detailFields.groupBy { if (it.label in setOf("测试时间", "测试地点", "测试类型")) "测试安排" else "预约信息" }
    groups.forEach { (title, fields) -> item { SportsFields(fields, title) } }
    item { SportsSectionTitle("预约办理") }
    item {
        SportsCard {
            val status = when (page.status) {
                1 -> "可预约"
                2 -> "已预约"
                3 -> "名额已满"
                4 -> "预约截止"
                5 -> "已过期"
                6 -> "已失效"
                7 -> "已取消"
                else -> "学校未返回可办状态"
            }
            Text(if (page.batch) "$status · 学校批量安排" else status)
            if (page.canBook) TextButton(
                if (vm.busy) "正在检查资格…" else "立即预约", { vm.prepareBooking(page) },
                enabled = !vm.busy && !vm.writeUncertain, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
            if (page.canCancel) TextButton(
                "取消预约", { vm.confirmCancellation(page) },
                enabled = !vm.busy && !vm.writeUncertain, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
