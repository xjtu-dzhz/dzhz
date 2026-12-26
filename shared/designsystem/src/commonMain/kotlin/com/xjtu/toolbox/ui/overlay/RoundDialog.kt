package com.xjtu.toolbox.ui.overlay

import androidx.compose.foundation.layout.PaddingValues
import com.xjtu.toolbox.ui.components.LocalPageVisible
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xjtu.toolbox.ui.components.ContinuousRoundedShape
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.OnSheet
import com.xjtu.toolbox.ui.components.PillButton
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 屏幕中间的小对话框：要用户回答是或否、填一两项时用。看内容、挑选项、填长表单用底部的 [RoundSheet]。
 * 放在正中略偏下，拇指够得着；键盘弹出时整体上移。点外部、返回键关闭，返回手势跟手缩小。
 *
 * [content] 是说明下面的内容，按钮用 [DialogButtons]。平时画在主窗口的 [OverlayHost] 里；主窗口上面压着自带窗口的抽屉，
 * 或调用处没有宿主（桌面端、别的窗口里）时，自己另开一个透明窗口来画，样子一样。
 */
@Composable
fun RoundDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    title: String? = null,
    summary: String? = null,
    allowDismiss: Boolean = true,
    backgroundColor: Color = LayerColors.sheet,
    content: @Composable () -> Unit,
) {
    val state = remember { RoundDialogState() }
    val dismiss by rememberUpdatedState(onDismissRequest)
    LaunchedEffect(show) { if (show) state.open() else state.close() }
    if (!show && !state.present) return
    // 覆盖层在窗口根部，页面切走了它不会跟着走
    if (!LocalPageVisible.current.value) return

    val host = rememberOverlayHost()
    // 只在打开那一刻定：开着的时候不换地方
    val ownWindow = remember { host == null || OpenDrawers.anyWindowOpen }
    if (ownWindow) {
        Dialog({ if (allowDismiss) dismiss() }, DialogProperties(usePlatformDefaultWidth = false)) {
            OverlayHost { DialogLayer(state, show, { dismiss() }, title, summary, allowDismiss, backgroundColor, Color.Transparent, content) }
        }
    } else {
        DialogLayer(state, show, { dismiss() }, title, summary, allowDismiss, backgroundColor, MiuixTheme.colorScheme.windowDimming, content)
    }
}

/** [scrim] 是遮罩；自己另开窗口时系统已经压暗了后面，给透明。 */
@Composable
private fun DialogLayer(
    state: RoundDialogState,
    show: Boolean,
    dismiss: () -> Unit,
    title: String?,
    summary: String?,
    allowDismiss: Boolean,
    backgroundColor: Color,
    scrim: Color,
    content: @Composable () -> Unit,
) {
    state.back.Answer(show)
    OverlayLayer(
        interactive = show,
        scrim = { scrim.copy(alpha = scrim.alpha * state.alpha) },
        onOutsideTap = { if (allowDismiss) dismiss() },
        onBack = { if (allowDismiss) dismiss() },
        backGesture = state.back.takeIf { allowDismiss },
    ) {
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)).padding(horizontal = RoundDialogDefaults.OutsideHorizontal, vertical = RoundDialogDefaults.OutsideVertical),
            contentAlignment = RoundDialogDefaults.Position,
        ) {
            Column(
                Modifier
                    .widthIn(max = RoundDialogDefaults.MaxWidth)
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = state.alpha
                        scaleX = state.scale
                        scaleY = state.scale
                        shape = DialogShape
                        clip = true
                    }
                    .background(backgroundColor)
                    .semantics { paneTitle = title ?: "对话框" }
                    .overlayInitialFocus(show)
                    // 按在框里空白处不算点外部
                    .pointerInput(Unit) { detectTapGestures {} }
                    .padding(RoundDialogDefaults.Inside),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (title != null) {
                    Text(title, style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                }
                if (summary != null) {
                    Text(
                        // 说明太长时它自己滚，下面的按钮一直露着
                        summary, Modifier.padding(top = 8.dp).weight(1f, fill = false).verticalScroll(rememberScrollState()), textAlign = TextAlign.Center,
                        style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Column(Modifier.fillMaxWidth().padding(top = if (title != null || summary != null) 20.dp else 0.dp)) {
                    OnSheet { content() }
                }
            }
        }
    }
}

/** 对话框底部的一两颗胶囊按钮，确认在右。[danger] 时确认是红色（删除、退出这类）。没给 [cancel] 就只有一颗。 */
@Composable
fun DialogButtons(
    confirm: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    cancel: String? = null,
    onCancel: () -> Unit = {},
    danger: Boolean = false,
    enabled: Boolean = true,
) = Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    if (cancel != null) PillButton(cancel, onCancel, Modifier.weight(1f))
    PillButton(confirm, onConfirm, Modifier.weight(1f), primary = true, danger = danger, enabled = enabled)
}

private val DialogShape = ContinuousRoundedShape(RoundDialogDefaults.Corner)

/** 居中对话框的尺寸，[RoundDialog] 和 [MorphDialog] 共用。 */
internal object RoundDialogDefaults {
    val Corner = 36.dp
    val MaxWidth = 340.dp
    val OutsideHorizontal = 32.dp
    val OutsideVertical = 16.dp
    val Inside = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 20.dp)

    /** 正中略偏下，拇指够得着。 */
    val Position = BiasAlignment(horizontalBias = 0f, verticalBias = 0.12f)

    /** 从这么大弹出来。 */
    const val StartScale = 0.88f
}

@Stable
private class RoundDialogState {
    private val shown = Animatable(0f)
    private val fade = Animatable(0f)

    /** 还在组合里：收起演完才为 false。 */
    var present by mutableStateOf(false)
        private set

    val alpha: Float get() = fade.value.coerceIn(0f, 1f)
    val scale: Float get() = (RoundDialogDefaults.StartScale + (1f - RoundDialogDefaults.StartScale) * shown.value) * back.factor

    suspend fun open() {
        present = true
        back.reset()
        coroutineScope {
            launch { fade.animateTo(1f, tween(120, easing = LinearEasing)) }
            launch { shown.animateTo(1f, spring(0.8f, 380f, 0.001f)) }
        }
    }

    /** 收得比弹出轻：只缩一点点就淡掉。 */
    suspend fun close() {
        if (!present) return
        coroutineScope {
            launch { fade.animateTo(0f, tween(140, easing = LinearEasing)) }
            launch { shown.animateTo(0.5f, tween(140)) }
        }
        shown.snapTo(0f)
        back.reset()
        present = false
    }

    val back = PullBack(reach = BACK_SHRINK)

    private companion object {
        const val BACK_SHRINK = 0.08f
    }
}
