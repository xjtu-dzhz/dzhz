package com.xjtu.toolbox.lab.old

import com.xjtu.toolbox.ui.components.*

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import com.xjtu.toolbox.ui.overlay.DialogButtons
import com.xjtu.toolbox.ui.overlay.RoundDialog
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 选一个日期：月历，点上面的年月换成年月日滚轮。各端同一个样子。
 *
 * 键盘：方向键挪一天、一周，Home / End 到这周的头尾，PageUp / PageDown 翻月（按住 Shift 翻年），回车确定，Esc 关掉。
 */
@Composable
internal fun OldDatePickerDialog(
    show: Boolean,
    title: String,
    date: LocalDate,
    minDate: LocalDate,
    maxDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    var chosen by remember(show) { mutableStateOf(date) }
    // 开着跨过零点时上下界会变：每次都按当前的界限收住
    val picked = chosen.coerceIn(minDate, maxDate)
    RoundDialog(show, onDismiss, title.ifBlank { "选择日期" }) {
        val scheme = MiuixTheme.colorScheme
        val dark = LocalIsDarkTheme.current
        val focus = remember { FocusRequester() }
        // 弹窗内容第一帧才挂上焦点树，早一帧要不到
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
        Column {
            CouiCalendarPicker(
                value = picked,
                onValueChange = { chosen = it },
                minDate = minDate,
                maxDate = maxDate,
                today = remember { todayOnCampus() },
                modifier = Modifier.focusRequester(focus)
                    .focusable(),
                dark = dark,
                accent = scheme.primary,
                colors = CouiCalendarDefaults.colors(scheme.onSurface, scheme.onPrimary, dark),
            )
            DialogButtons("确定", { onConfirm(picked) }, cancel = "取消", onCancel = onDismiss)
        }
    }
}

