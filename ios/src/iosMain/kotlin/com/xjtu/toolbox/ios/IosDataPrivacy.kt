package com.xjtu.toolbox.ios

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Palette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.xjtu.toolbox.archive.ArchiveImportDialog
import com.xjtu.toolbox.archive.ArchiveImportDiff
import com.xjtu.toolbox.archive.ArchiveImportMode
import com.xjtu.toolbox.archive.CourseArchiveExport
import com.xjtu.toolbox.archive.CourseArchiveImport
import com.xjtu.toolbox.community.ConfirmDialog
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.ios.l10n.IosStrings
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.schedule.KeyValueCustomCourseStore
import com.xjtu.toolbox.settings.SettingsColors
import com.xjtu.toolbox.settings.SettingsIcon
import com.xjtu.toolbox.util.campusDateTimeOf
import io.github.dzhz.ui.lists.ArrowPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * iOS 独有的单项存档导出/导入（偏好设置、自建日程），嵌入 `KtorDataPrivacySection` 的 `individual` 槽位。
 * 缓存清理、完整存档、WebDAV 与诊断均由公共 `KtorDataPrivacySection` 统一提供。
 */
@Composable
internal fun IosIndividualArchiveSection(
    workspace: IosWorkspace?,
    isCurrent: () -> Boolean,
    onChanged: () -> Unit,
) {
    val pageScope = rememberCoroutineScope()
    val scope = workspace?.scope ?: pageScope
    val changed = { refreshAfterIosArchive(onChanged) }
    val strings = IosStrings.current

    IosExportRow(
        scope, strings.dataExportPrefsTitle, strings.dataExportPrefsSummary,
        Icons.Default.Palette, SettingsColors.Purple, "dzhz-preferences",
    ) {
        IosArchive.exportPreferences()
    }
    IosPreferenceImportRow(workspace, scope, changed)
    if (workspace != null && workspace.demo == null && workspace.accountId.isNotBlank()) {
        val courses = remember { KeyValueCustomCourseStore(keyValueStore(IOS_CUSTOM_COURSE_STORE)) }
        IosExportRow(
            scope, strings.dataExportCoursesTitle, strings.dataExportCoursesSummary,
            Icons.Default.CalendarMonth, SettingsColors.Green, "dzhz-courses",
        ) {
            CourseArchiveExport.prepare(
                workspace.accountId, workspace.accountType.name, IosArchive.CREATED_BY, IosArchive.appVersion,
                courses, isCurrent,
            )
        }
        IosCourseImportRow(workspace, courses, isCurrent, changed)
    }
}

private class IosArchiveTask(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set

    fun run(action: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                showFailure(FriendlyError.of(e, action))
            } finally {
                busy = false
            }
        }
    }
}

@Composable
private fun IosExportRow(
    scope: CoroutineScope,
    title: String,
    summary: String,
    icon: ImageVector,
    color: Color,
    fileName: String,
    prepare: suspend () -> ByteArray?,
) {
    val task = remember(scope) { IosArchiveTask(scope) }
    ArrowPreference(
        title = title,
        summary = if (task.busy) IosStrings.current.commonLoadingExporting else summary,
        startAction = { SettingsIcon(icon, color) },
        onClick = {
            task.run(IosStrings.current.commonActionExport) {
                val zip = withContext(Dispatchers.IO) { prepare() }
                val stamp = campusDateTimeOf(iosNowMs()).date.toString().replace("-", "")
                when {
                    zip == null -> showBriefMessage(IosStrings.current.dataNothingToExport)
                    !shareIosBytes("$fileName-$stamp.zip", zip) -> showFailure(IosStrings.current.commonSharePanelFailed)
                }
            }
        },
    )
}

@Composable
private fun IosPreferenceImportRow(workspace: IosWorkspace?, scope: CoroutineScope, onChanged: () -> Unit) {
    val task = remember(scope) { IosArchiveTask(scope) }
    var opened by remember { mutableStateOf<IosPreferenceImport?>(null) }
    ArrowPreference(
        title = IosStrings.current.dataImportPrefsTitle,
        summary = if (task.busy) IosStrings.current.commonLoadingReading else IosStrings.current.dataImportPrefsSummary,
        startAction = { SettingsIcon(Icons.Default.Download, SettingsColors.Purple) },
        onClick = {
            task.run(IosStrings.current.commonActionImport) {
                val zip = pickIosZip() ?: return@run
                val loaded = withContext(Dispatchers.IO) { IosArchive.openPreferences(zip, workspace) }
                if (loaded.count == 0) showBriefMessage(IosStrings.current.dataNoPrefsToImport) else opened = loaded
            }
        },
    )
    opened?.let { loaded ->
        ConfirmDialog(
            title = IosStrings.current.dataImportPrefsTitle,
            summary = IosStrings.current.dataImportPrefsConfirm(loaded.summary),
            confirm = IosStrings.current.commonActionImport,
            onConfirm = {
                opened = null
                task.run(IosStrings.current.commonActionImport) {
                    loaded.apply()
                    onChanged()
                    showBriefMessage(IosStrings.current.dataImportedPrefsCount(loaded.count))
                }
            },
            onDismiss = { opened = null },
        )
    }
}

@Composable
private fun IosCourseImportRow(
    workspace: IosWorkspace,
    courses: KeyValueCustomCourseStore,
    isCurrent: () -> Boolean,
    onChanged: () -> Unit,
) {
    val task = remember(workspace) { IosArchiveTask(workspace.scope) }
    var opened by remember { mutableStateOf<CourseArchiveImport?>(null) }
    ArrowPreference(
        title = IosStrings.current.dataImportCoursesTitle,
        summary = if (task.busy && opened == null) IosStrings.current.commonLoadingReading else IosStrings.current.dataImportCoursesSummary,
        startAction = { SettingsIcon(Icons.Default.Download, SettingsColors.Green) },
        onClick = {
            task.run(IosStrings.current.commonActionImport) {
                val zip = pickIosZip() ?: return@run
                val loaded = withContext(Dispatchers.IO) {
                    CourseArchiveImport.preview(IosArchive.courseEntries(zip), workspace.accountId, courses)
                }
                if (loaded == null) showBriefMessage(IosStrings.current.dataNoCoursesToImport) else opened = loaded
            }
        },
    )
    opened?.let { loaded ->
        ArchiveImportDialog(
            mergeDiff = loaded.diff,
            mirrorDiff = loaded.mirrorDiff ?: ArchiveImportDiff(),
            note = null,
            busy = task.busy,
            onNeedMirror = {},
            onImport = { mode ->
                task.run(IosStrings.current.commonActionImport) {
                    try {
                        withContext(Dispatchers.IO) {
                            if (mode == ArchiveImportMode.MIRROR) loaded.replaceMatching(courses, isCurrent)
                            else loaded.applyTo(courses, isCurrent)
                        }
                        onChanged()
                        showBriefMessage(
                            if (mode == ArchiveImportMode.MIRROR) IosStrings.current.dataCoursesMirrored
                            else IosStrings.current.dataCoursesImported,
                        )
                    } finally {
                        opened = null
                    }
                }
            },
            onCancel = { if (!task.busy) opened = null },
        )
    }
}
