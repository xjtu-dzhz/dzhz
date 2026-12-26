package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.LocalContentColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 整条胶囊的大按钮：按下微缩，手指在上面滑时跟着被拉扯、压扁，光斑跟着手指走，松手弹回。
 * 形变和光与底栏、顶栏圆钮是同一套，边缘是自己的画法，见 [softRim]。
 *
 * [primary] 用主色，[danger] 用红色（删除、退出这类），都不给是浅灰底。
 * [tonal] 是淡一档：底色只染一层，字用那个颜色，给次一级的主操作和不想太抢眼的危险操作。
 *
 * [phase] 由调用方按真实进展给：[ButtonPhase.Busy] 时一道柔光缓缓扫过整颗按钮，字换成 [busyText]（给了 [progress] 还会从左填满）；
 * [ButtonPhase.Done] 时光从中间绽开，字换成带对勾的 [doneText]。宽度始终不变；很快就完成的不闪一下加载。
 *
 * [holdToConfirm]：按住从左填满才执行，提前松手退回。只给无法撤销的操作，文字写明「按住删除」。
 */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    tonal: Boolean = false,
    enabled: Boolean = true,
    phase: ButtonPhase = ButtonPhase.Idle,
    progress: (() -> Float)? = null,
    busyText: String = "正在提交",
    doneText: String = "已完成",
    holdToConfirm: Boolean = false,
) = PillButton(onClick, modifier, primary, danger, tonal, enabled, phase, progress, busyText, doneText, holdToConfirm) {
    Text(text, style = MiuixTheme.textStyles.button, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** 内容自己排（图标加字、转圈）的 [PillButton]；里面的字和图标默认就是按钮该用的颜色。 */
@Composable
fun PillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    tonal: Boolean = false,
    enabled: Boolean = true,
    phase: ButtonPhase = ButtonPhase.Idle,
    progress: (() -> Float)? = null,
    busyText: String = "正在提交",
    doneText: String = "已完成",
    holdToConfirm: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val colors = MiuixTheme.colorScheme
    val accent = if (danger) colors.error else colors.primary
    val solid = (primary || danger) && !tonal
    val fill = when {
        solid -> accent
        // 染在次要按钮的底上：放在哪种底色上都看得见
        tonal -> lerp(LayerColors.button, accent, if (dark) 0.22f else 0.12f)
        else -> LayerColors.button
    }
    val ink = when {
        tonal -> accent
        danger -> colors.onError
        primary -> colors.onPrimary
        else -> colors.onSecondaryVariant
    }
    val touch = rememberTouch(enabled)
    val shown = rememberShownPhase(phase)
    val usable = enabled && shown == ButtonPhase.Idle && phase == ButtonPhase.Idle
    val hold = remember { Animatable(0f) }
    val sweep = rememberSweep(shown == ButtonPhase.Busy)
    val bloom = remember { Animatable(1f) }
    LaunchedEffect(shown) { if (shown == ButtonPhase.Done) { bloom.snapTo(0f); bloom.animateTo(1f, tween(760, easing = LinearOutSlowInEasing)) } }
    val shine = if (solid || dark) Color.White else accent
    val fillTint = if (solid) Color.White.copy(alpha = 0.26f) else accent.copy(alpha = 0.22f)
    Box(
        modifier
            .defaultMinSize(minWidth = 88.dp, minHeight = 52.dp)
            .touchable(touch) { alpha = if (enabled) 1f else 0.4f }
            .solidSurface(touch, ContinuousCapsule, fill, solid)
            .drawWithContent {
                val filled = if (holdToConfirm) hold.value else if (shown == ButtonPhase.Busy) progress?.invoke() ?: 0f else 0f
                if (filled > 0f) drawRect(fillTint, size = Size(size.width * filled.coerceIn(0f, 1f), size.height))
                if (sweep.on > 0.01f) drawSweep(sweep.at, shine, (if (solid || dark) 0.34f else 0.2f) * sweep.on)
                if (bloom.value < 1f) drawBloom(bloom.value, shine, if (solid || dark) 0.5f else 0.3f)
                drawContent()
            }
            .then(
                if (holdToConfirm) Modifier.holdToConfirm(hold, usable, onClick)
                else Modifier.clickable(remember { MutableInteractionSource() }, indication = null, enabled = usable, role = Role.Button, onClick = onClick),
            )
            .semantics { if (shown == ButtonPhase.Busy) stateDescription = "正在进行" else if (shown == ButtonPhase.Done) stateDescription = "已完成" },
        contentAlignment = Alignment.Center,
    ) {
        val label: @Composable () -> Unit = {
            CompositionLocalProvider(LocalContentColor provides ink) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = content,
                )
            }
        }
        // 换字时原来的字还占着位置，按钮不会忽宽忽窄
        if (phase != ButtonPhase.Idle || shown != ButtonPhase.Idle) Box(Modifier.alpha(0f).clearAndSetSemantics { }) { label() }
        SoftSwap(shown, blur = 6.dp) {
            when (it) {
                ButtonPhase.Idle -> label()
                ButtonPhase.Busy -> StateText(busyText, ink)
                ButtonPhase.Done -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Tick(ink); StateText(doneText, ink) }
            }
        }
    }
}

enum class ButtonPhase { Idle, Busy, Done }

/** 真正画出来的状态：加载不到 0.2 秒就完成的不显示；显示了至少留半秒，不闪一下就没。 */
@Composable
private fun rememberShownPhase(phase: ButtonPhase): ButtonPhase {
    var shown by remember { mutableStateOf(phase) }
    var since by remember { mutableStateOf<TimeMark?>(null) }
    LaunchedEffect(phase) {
        if (phase == ButtonPhase.Busy) {
            delay(200)
            since = TimeSource.Monotonic.markNow()
        } else {
            since?.let { delay(500L - it.elapsedNow().inWholeMilliseconds) }
            since = null
        }
        shown = phase
    }
    return shown
}

@Composable
private fun StateText(text: String, ink: Color) =
    Text(text, color = ink, style = MiuixTheme.textStyles.button, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Tick(color: Color) {
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(380, delayMillis = 140, easing = LinearOutSlowInEasing)) }
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val whole = Path().apply { moveTo(w * 0.1f, w * 0.54f); lineTo(w * 0.38f, w * 0.8f); lineTo(w * 0.9f, w * 0.22f) }
        val measure = PathMeasure().apply { setPath(whole, false) }
        drawPath(Path().also { measure.getSegment(0f, measure.length * drawn.value, it, true) }, color, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** 扫过去的光：走到哪了、亮到几成。停下时在原地淡掉，不会突然没。 */
private class Sweep(private val moving: State<Float>, private val shown: State<Float>) {
    val at: Float get() = moving.value
    val on: Float get() = shown.value
}

@Composable
private fun rememberSweep(running: Boolean): Sweep {
    val on = animateFloatAsState(if (running) 1f else 0f, tween(if (running) 260 else 320))
    // 没在提交就不转，不白白重画
    val at = if (running || on.value > 0f) rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing))) else remember { mutableFloatStateOf(0f) }
    return Sweep(at, on)
}

/** 一道宽而柔的斜光，从左边外面走到右边外面；上沿再亮一点，像光滑过边缘。 */
private fun DrawScope.drawSweep(at: Float, color: Color, alpha: Float) {
    val wide = size.width * 0.52f
    val x = -wide + (size.width + wide * 2f) * at
    val lean = size.height * 0.5f
    val stops = arrayOf(0f to color.copy(alpha = 0f), 0.5f to color.copy(alpha = alpha), 1f to color.copy(alpha = 0f))
    drawRect(Brush.linearGradient(*stops, start = Offset(x - wide / 2f, lean), end = Offset(x + wide / 2f, -lean)))
    drawRect(Brush.linearGradient(*stops, start = Offset(x - wide / 2f, 0f), end = Offset(x + wide / 2f, 0f)), size = Size(size.width, 2.dp.toPx()))
}

/** 完成那一下：光从中间绽开、铺满、淡掉。 */
private fun DrawScope.drawBloom(t: Float, color: Color, alpha: Float) {
    val radius = size.width * (0.12f + 0.75f * t)
    drawRect(Brush.radialGradient(0f to color.copy(alpha = alpha * (1f - t)), 0.55f to color.copy(alpha = alpha * 0.7f * (1f - t)), 1f to color.copy(alpha = 0f), center = Offset(size.width / 2f, size.height / 2f), radius = radius))
}

/** 按住 [HOLD_MS] 才执行一次；松手、手指移开太远、被滚动接走都退回。读屏上点一下就是确认。 */
@Composable
private fun Modifier.holdToConfirm(fill: Animatable<Float, *>, enabled: Boolean, confirm: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val act by rememberUpdatedState(confirm)
    var job by remember { mutableStateOf<Job?>(null) }
    fun press() {
        job?.cancel()
        job = scope.launch {
            fill.animateTo(1f, tween((HOLD_MS * (1f - fill.value)).toInt(), easing = LinearEasing))
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            act()
            fill.animateTo(0f, tween(260))
        }
    }
    fun back() {
        if (fill.value >= 1f) return
        job?.cancel()
        job = scope.launch { fill.animateTo(0f, spring(1f, 300f)) }
    }
    return semantics {
        role = Role.Button
        if (enabled) onClick { act(); true } else disabled()
    }.onKeyEvent {
        if (!enabled || it.key != Key.Enter && it.key != Key.Spacebar) return@onKeyEvent false
        if (it.type == KeyEventType.KeyUp) back() else if (job?.isActive != true) press()
        true
    }.focusable(enabled).pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            press()
            val slack = 40.dp.toPx()
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                val out = change.position.x < -slack || change.position.y < -slack ||
                    change.position.x > size.width + slack || change.position.y > size.height + slack
                if (!change.pressed || change.isConsumed || out) break
            }
            back()
        }
    }
}

private const val HOLD_MS = 800
