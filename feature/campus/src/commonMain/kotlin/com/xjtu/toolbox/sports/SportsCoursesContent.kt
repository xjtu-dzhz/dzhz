package com.xjtu.toolbox.sports

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import io.github.dzhz.ui.lists.ListRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import com.xjtu.toolbox.fitness.*
import io.github.dzhz.ui.feedback.EmptyState
import io.github.dzhz.ui.controls.PillButton
import com.xjtu.toolbox.campus.l10n.CampusStrings

internal fun LazyListScope.sportsCourseFilters(termId: String, target: SportsDestination.Courses, vm: CampusSportsViewModel) {
    val lists = SportsCourseList.entries
    item("course-tabs") {
        SportsFilters(
            tabs = listOf(CampusStrings.current.sportsCoursesTabMine, CampusStrings.current.sportsCoursesTabAvailable, CampusStrings.current.sportsCoursesTabNext, CampusStrings.current.sportsCoursesTabFav),
            selectedTabIndex = lists.indexOf(target.list),
            onTabSelected = { vm.open(target.copy(term = target.term.ifBlank { termId }, list = lists[it]), replace = true) },
        )
    }
}

internal fun LazyListScope.sportsCourses(page: SportsCourses, target: SportsDestination.Courses, vm: CampusSportsViewModel) {
    if (page.items.isEmpty()) item { EmptyState(CampusStrings.current.sportsCoursesEmpty) }
    else item { SportsSectionTitle(when (target.list) {
        SportsCourseList.MINE -> CampusStrings.current.sportsCoursesSecMine
        SportsCourseList.AVAILABLE -> CampusStrings.current.sportsCoursesSecAvailable
        SportsCourseList.NEXT_TERM -> CampusStrings.current.sportsCoursesTabNext
        SportsCourseList.FAVORITES -> CampusStrings.current.sportsFavoriteCourse
    }) }
    itemsIndexed(page.items, key = { index, row -> "${row.id}_$index" }) { _, row ->
        SportsChoice(
            row.name.ifBlank { CampusStrings.current.sportsTitleCourses },
            listOf(row.teacher, row.time, row.address, row.quota).filter { it.isNotBlank() }.joinToString("\n"),
            { vm.open(SportsDestination.Course(row.id, page.termId)) }, enabled = row.id.isNotBlank() && !vm.busy,
        )
    }
}

internal fun LazyListScope.sportsCourse(page: SportsCourseDetail, vm: CampusSportsViewModel) {
    val detailFields = page.fields.ifEmpty { listOf(SportsField(CampusStrings.current.sportsCoursesFieldCourse, page.course.name)) }
    val groups = detailFields.groupBy { when (it.label) {
        "上课时间", "上课地点", "课程名额" -> CampusStrings.current.sportsCoursesSecSchedule // l10n-ignore
        "课程介绍" -> CampusStrings.current.sportsCoursesSecIntro // l10n-ignore
        else -> CampusStrings.current.sportsCoursesSecInfo
    } }
    groups.forEach { (title, fields) -> item { SportsFields(fields, title) } }
    item { SportsSectionTitle(CampusStrings.current.sportsCoursesSecActions) }
    item {
        SportsCard {
            if (page.canSubmit && page.buttonName.isNotBlank()) PillButton(
                page.buttonName, { vm.confirmCourse(page, SportsCourseAction.ENROLLMENT) },
                enabled = !vm.busy && !vm.writeUncertain, modifier = Modifier.fillMaxWidth(),
                primary = true,
            )
            if (page.canFavorite) PillButton(
                if (page.favorite) CampusStrings.current.sportsUnfavorite else CampusStrings.current.sportsFavoriteCourse, { vm.confirmCourse(page, SportsCourseAction.FAVORITE) },
                enabled = !vm.busy && !vm.writeUncertain, modifier = Modifier.fillMaxWidth(),
            )
            ListRow(CampusStrings.current.sportsTitleCourseScore, chevron = true, enabled = !vm.busy, contentPadding = PaddingValues(0.dp)) { vm.open(SportsDestination.CourseScore(page.course.id, page.termId)) }
        }
    }
}
