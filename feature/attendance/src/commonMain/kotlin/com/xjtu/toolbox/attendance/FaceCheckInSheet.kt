package com.xjtu.toolbox.attendance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.xjtu.toolbox.attendance.l10n.AttendanceStrings
import com.xjtu.toolbox.attendance.l10n.AttendanceStringsTable
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.error.AccountSwitchedFailure
import com.xjtu.toolbox.util.todayOnCampus
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.IconTile
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.SoftIcons
import io.github.dzhz.ui.controls.Tag
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.feedback.NoticeBar
import io.github.dzhz.ui.feedback.NoticeTone
import io.github.dzhz.ui.glass.GlassToolbarTextButton
import io.github.dzhz.ui.glass.PageScaffold
import io.github.dzhz.ui.glass.rememberReportedScrollState
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.lists.SectionDivider
import io.github.dzhz.ui.platform.BackHandler
import io.github.dzhz.ui.surface.AppInsetColor
import io.github.dzhz.ui.surface.ContinuousRoundedShape
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.Corners
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.SemanticColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

const val FACE_CHECK_IN_URL = "https://bk-kq.xjtu.edu.cn/studenth5/student/home"

fun faceCheckInLauncher(accountType: AccountType?, open: () -> Unit): (() -> Unit)? =
    open.takeIf { accountType == AccountType.UNDERGRADUATE }

/** 只有用户选择网页版才开放完整学生门户。课程与通用核验不会互相回退。 */
data class FaceCheckInTarget(val course: FaceCheckInCourse? = null, val web: Boolean = false)

/** 校方负责摄像头内的活体检测和本人确认。页面出现或切换课程都不启动摄像头。 */
@Composable
fun FaceCheckInContent(
    source: AttendanceSource,
    onBack: () -> Unit,
    verification: @Composable (FaceCheckInTarget, () -> Unit) -> Unit,
) {
    val strings = AttendanceStrings.current
    var target by remember(source) { mutableStateOf<FaceCheckInTarget?>(null) }
    var revision by remember(source) { mutableIntStateOf(0) }
    var selection by remember(source) { mutableStateOf<String?>(null) }
    var returned by remember(source) { mutableStateOf(false) }
    val current = target
    fun leave() {
        if (current == null) onBack()
        else if (target === current) {
            target = null
            returned = true
            revision++
        }
    }
    BackHandler(enabled = current != null, onBack = ::leave)
    PageScaffold(
        title = if (current != null && !current.web) strings.faceVerify else strings.faceTitle,
        onBack = ::leave,
        actions = {
            if (current == null) {
                GlassToolbarTextButton(strings.faceWeb, onClick = { target = FaceCheckInTarget(web = true) })
            }
        },
    ) { frame ->
        Box(Modifier.fillMaxSize().padding(top = frame.top)) {
            if (current != null) {
                key(current) { verification(current, ::leave) }
            } else key(source, revision) {
                FaceCheckInForm(
                    source, selection, returned,
                    onSelect = { selection = it },
                    refresh = { revision++ },
                    onDismiss = onBack,
                    open = { target = FaceCheckInTarget(it) },
                )
            }
        }
    }
}

@Composable
private fun FaceCheckInForm(
    source: AttendanceSource,
    selection: String?,
    returned: Boolean,
    onSelect: (String?) -> Unit,
    refresh: () -> Unit,
    onDismiss: () -> Unit,
    open: (FaceCheckInCourse?) -> Unit,
) {
    val words = AttendanceStrings.current
    val colors = DzhzTheme.colors
    val semantic = SemanticColors.current
    var info by remember { mutableStateOf<FaceCheckInInfo?>(null) }
    var location by remember(selection) { mutableStateOf<FaceCheckInLocation?>(null) }
    var locating by remember(selection) { mutableStateOf(true) }
    var latest by remember { mutableStateOf<String?>(null) }
    val exit by rememberUpdatedState(onDismiss)
    LaunchedEffect(source) {
        info = try {
            source.getFaceCheckIn()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is AccountSwitchedFailure) exit()
            FaceCheckInInfo()
        }
    }
    LaunchedEffect(source, returned) {
        if (!returned) return@LaunchedEffect
        val day = todayOnCampus().toString()
        latest = try {
            val last = source.getStreams(day, day).maxByOrNull { it.collectTime }
            if (last == null) words.faceEmptyStream else listOf(last.collectTime, last.location)
                .filter(String::isNotBlank).joinToString(" · ")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is AccountSwitchedFailure) exit()
            null
        }
    }
    val courses = info?.courses
    val selected = courses?.singleOrNull { selection != null && it.courseId == selection }
    val selectable = selection == null || selected?.status == FaceCheckInStatus.ENABLED
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val foreground = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(source, selection, selectable, foreground) {
        if (!selectable || !foreground) {
            location = null
            locating = true
            return@LaunchedEffect
        }
        while (true) {
            location = try {
                source.getFaceCheckInLocation(selection)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is AccountSwitchedFailure) {
                    exit()
                    return@LaunchedEffect
                }
                null
            }
            locating = false
            delay(10_000)
        }
    }
    val service = if (selection == null) info?.serviceAvailable else info?.courseServiceAvailable
    val place = location
    val blocked = selection != null && (place == null || place.blocked)
    val canOpen = foreground && selectable && service != false && !blocked && info != null
    val locationTint = when {
        blocked && !locating -> semantic.danger.foreground
        place != null && place.classroom.isNotBlank() && !locating -> semantic.success.foreground
        else -> colors.muted
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberReportedScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (returned) {
                NoticeBar(
                    text = latest?.let { listOf(words.faceLatest, it).joinToString(" · ") } ?: words.faceResult,
                    title = if (latest != null) words.faceResult else null,
                    tone = NoticeTone.Info,
                )
            }
            FaceCameraPreview()
            SolidCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(SoftIcons.Pin.duo, locationTint, size = 40.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(words.faceLocation, style = DzhzTheme.type.note, color = colors.muted)
                        val label = when {
                            !selectable -> words.faceUnknown
                            locating -> words.faceLocating
                            place == null -> words.faceLocationError
                            else -> place.classroom.ifBlank { words.faceUnlocated }
                        }
                        Text(label, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
                    }
                    TextLink(words.faceReload, refresh)
                }
                if (place != null) {
                    val note = when {
                        place.blocked && selection != null -> place.message.ifBlank { words.faceMismatch }
                        selection == null && place.classroom.isBlank() -> words.faceUnknownLocation
                        else -> place.message
                    }
                    if (note.isNotBlank()) {
                        Text(
                            note,
                            Modifier.padding(top = 8.dp),
                            color = if (blocked) semantic.danger.foreground else colors.muted,
                            style = DzhzTheme.type.note,
                        )
                    }
                }
            }
            Text(words.faceChoose, Modifier.padding(start = 4.dp), style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            SolidCard(Modifier.fillMaxWidth()) {
                val generalSelected = selection == null
                ListRow(
                    title = words.faceGeneral,
                    modifier = if (generalSelected) Modifier.background(colors.accent.copy(alpha = 0.08f)) else Modifier,
                    note = if (info == null) words.faceLoading else "",
                    trailing = { if (generalSelected) Icon(Icons.Default.CheckCircle, null, tint = colors.accent) },
                    onClick = { onSelect(null) },
                )
                courses.orEmpty().forEach { course ->
                    val id = course.courseId
                    val allowed = course.status == FaceCheckInStatus.ENABLED && id != null && courses.orEmpty().count { it.courseId == id } == 1
                    val isSelected = id != null && selected === course
                    val badge = when (course.status) {
                        FaceCheckInStatus.ENABLED -> if (allowed) words.faceServiceReady to colors.accent else words.faceServiceUnknown to colors.muted
                        FaceCheckInStatus.RECORDED -> words.faceRecorded to semantic.success.foreground
                        FaceCheckInStatus.ENDED -> words.faceEnded to colors.muted
                        FaceCheckInStatus.NOT_REQUIRED -> words.faceNotRequired to colors.muted
                        FaceCheckInStatus.DISABLED, FaceCheckInStatus.UNKNOWN -> null
                    }
                    ListRow(
                        title = course.name,
                        modifier = if (isSelected) Modifier.background(colors.accent.copy(alpha = 0.08f)) else Modifier,
                        overline = listOf(course.hours, course.classroom, course.teacher).filter(String::isNotBlank).joinToString(" · "),
                        note = if (course.status == FaceCheckInStatus.ENABLED && !allowed) words.faceUnknown else course.note(words),
                        titleLines = 3,
                        noteLines = 5,
                        trailing = {
                            if (badge != null && !isSelected) Tag(badge.first, color = badge.second)
                            if (isSelected) Icon(Icons.Default.CheckCircle, null, tint = colors.accent)
                        },
                        onClick = if (allowed) ({ onSelect(id) }) else null,
                    )
                }
                if (info != null && courses.isNullOrEmpty()) Text(
                    if (courses == null) words.faceCoursesFailed else words.faceCoursesEmpty,
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    color = colors.muted, style = DzhzTheme.type.small,
                )
            }
            Spacer(Modifier.height(2.dp))
        }
        SectionDivider(0.dp, 0.dp)
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                selected?.name ?: if (selection == null) words.faceGeneral else words.faceUnknown,
                Modifier.weight(1f), style = DzhzTheme.type.small, maxLines = 2,
            )
            Tag(
                when (service) {
                    null -> words.faceServiceUnknown
                    true -> words.faceServiceReady
                    false -> words.faceServiceUnavailable
                },
                color = when (service) {
                    true -> semantic.success.foreground
                    false -> semantic.warning.foreground
                    null -> colors.muted
                },
            )
        }
        PillButton(words.faceOpen, { if (canOpen) open(selected) }, Modifier.fillMaxWidth().padding(bottom = 12.dp), primary = true, enabled = canOpen)
    }
}

@Composable
private fun FaceCameraPreview() {
    val words = AttendanceStrings.current
    val colors = DzhzTheme.colors
    SolidCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconTile(SoftIcons.Camera.duo, colors.accent, size = 44.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(words.faceFraming, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
                    Text(words.faceInstructions, color = colors.muted, style = DzhzTheme.type.note)
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(ContinuousRoundedShape(Corners.Block))
                    .background(AppInsetColor)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StepLabel("1", words.faceVerify, colors.accent, colors.ink)
                Text("→", color = colors.muted, style = DzhzTheme.type.note)
                StepLabel("2", words.faceFinish, colors.muted, colors.muted)
            }
        }
    }
}

@Composable
private fun StepLabel(index: String, label: String, tagColor: Color, textColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Tag(index, color = tagColor)
        Text(label, style = DzhzTheme.type.note, color = textColor)
    }
}

internal fun FaceCheckInCourse.note(strings: AttendanceStringsTable): String = buildList {
    val state = when (status) {
        FaceCheckInStatus.RECORDED -> strings.faceRecorded
        FaceCheckInStatus.NOT_REQUIRED -> strings.faceNotRequired
        FaceCheckInStatus.ENDED -> strings.faceEnded
        FaceCheckInStatus.UNKNOWN -> strings.faceUnknown
        FaceCheckInStatus.ENABLED -> strings.faceEnabled
        FaceCheckInStatus.DISABLED -> strings.faceDisabled
    }
    add(state)
    if (normalWindow.isNotBlank()) add(strings.faceNormalWindow(normalWindow))
    if (lateWindow.isNotBlank()) add(strings.faceLateWindow(lateWindow))
}.joinToString("\n")
