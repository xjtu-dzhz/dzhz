package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xjtu.toolbox.ui.skin.AppSkins
import com.xjtu.toolbox.ui.skin.LocalSkinTone
import com.xjtu.toolbox.ui.skin.drawSkinArt
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 进度走满以后。 */
enum class LineEnd {
    /** 留着一整条。 */
    Stay,

    /** 两头往中间收，折成一个对勾，停在那里。列表里要看得出哪几个已经完成时用。 */
    Tick,

    /** 折成对勾，停一下，连同自己的高度一起收起。 */
    Leave,
}

/**
 * 长条进度：一根实心圆头条，走得平稳，不回弹。用着主题时换主题的颜色，主题的小图站在走到的地方。
 *
 * @param progress 0..1；null 是还不知道，一小段来回走，走得快时拉长、两头换向时收短。知道了以后从那一段接着长，不跳
 * @param flowing 东西正在传（下载、上传）：走完的那一截上隔一会儿滑过一道很淡的光
 * @param paused 停住了：光停下，颜色退成灰
 * @param whenDone 走满以后怎么收尾，见 [LineEnd]
 */
@Composable
fun ProgressLine(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    color: Color = Color.Unspecified,
    flowing: Boolean = false,
    paused: Boolean = false,
    whenDone: LineEnd = LineEnd.Stay,
) {
    val colors = MiuixTheme.colorScheme
    val tone = LocalSkinTone.current
    val tip = AppSkins.current?.progressTip?.takeIf { color == Color.Unspecified }
    val ink = color.takeOrElse { tone?.accent ?: colors.primary }
    val track = if (tone != null) lerp(tone.background, tone.accent, if (tone.dark) 0.18f else 0.26f) else colors.onSurface.copy(alpha = 0.08f)
    val rest = colors.onSurface.copy(alpha = 0.3f)
    val unknown = progress == null

    val known = animateFloatAsState(if (unknown) 0f else 1f, spring(1f, 160f))
    val at = remember { Animatable((progress ?: 0f).coerceIn(0f, 1f)) }
    val still = animateFloatAsState(if (paused) 1f else 0f, tween(320))
    val lit = animateFloatAsState(if (flowing && !paused && progress != null && progress < 1f) 1f else 0f, tween(420))
    // 不来回走、没有光的时候不转，不白白重画
    val turn = if (unknown || known.value < 1f) rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(2200, easing = LinearEasing))) else null
    val sweep = if (lit.value > 0f) {
        rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(keyframes { durationMillis = 2800; 0f at 0 using FastOutSlowInEasing; 1f at 1500 }))
    } else null
    // 收拢几成、弯成对勾几成、收起几成
    val fold = remember { Animatable(0f) }
    val bend = remember { Animatable(0f) }
    val leave = remember { Animatable(0f) }
    val goal = (progress ?: 0f).coerceIn(0f, 1f)
    val latest = rememberUpdatedState(goal)
    LaunchedEffect(Unit) {
        var last = goal
        // 每次都接着当时的速度走，进度一格一格来也是匀的
        snapshotFlow { latest.value }.collect { next ->
            val again = last >= 1f && next < 1f
            last = next
            launch(start = CoroutineStart.UNDISPATCHED) {
                if (again) at.snapTo(0f)
                at.animateTo(next, spring(1f, 70f, 0.0005f))
            }
        }
    }
    val done = goal >= 1f && whenDone != LineEnd.Stay
    LaunchedEffect(done, whenDone) {
        if (!done) return@LaunchedEffect coroutineScope {
            // 又从头开始：对勾摊平，回到开头那一点
            launch { leave.animateTo(0f, spring(1f, 300f)) }
            launch { bend.animateTo(0f, spring(1f, 700f)) }
            launch { fold.animateTo(0f, spring(1f, 300f)) }
        }
        snapshotFlow { at.value }.first { it > 0.998f }
        delay(120)
        coroutineScope {
            launch { fold.animateTo(1f, spring(1f, 170f, 0.001f)) }
            launch { snapshotFlow { fold.value }.first { it > 0.86f }; bend.animateTo(1f, spring(0.62f, 380f, 0.001f)) }
        }
        if (whenDone == LineEnd.Leave) {
            delay(700)
            leave.animateTo(1f, spring(1f, 260f, 0.001f))
        }
    }

    Spacer(
        modifier.then(if (progress == null) Modifier.progressSemantics() else Modifier.progressSemantics(progress.coerceIn(0f, 1f)))
            .fillMaxWidth().layout { measurable, constraints ->
                // 收成对勾时长高一点，收起时让出位置
                val tall = lerp(height.toPx(), maxOf(TickRoom.toPx(), height.toPx()), fold.value) * (1f - leave.value)
                val child = measurable.measure(constraints.copy(minHeight = 0, maxHeight = tall.roundToInt().coerceAtLeast(0)))
                layout(child.width, tall.roundToInt().coerceAtLeast(0)) { child.place(0, 0) }
            }.fillMaxHeight().graphicsLayer { alpha = (1f - leave.value * 2f).coerceIn(0f, 1f) }.drawBehind {
                if (size.height <= 0f) return@drawBehind
                val folded = fold.value
                if (folded > 0f) return@drawBehind drawFolding(track, ink, folded, bend.value, at.value, height.toPx())
                val round = CornerRadius(size.height / 2f)
                drawRoundRect(track, cornerRadius = round)
                val k = known.value
                var from = 0f
                var to = at.value
                if (turn != null) {
                    val angle = turn.value * PI.toFloat() / 180f
                    val long = 0.14f + 0.2f * abs(sin(angle))
                    val start = (0.5f - 0.5f * cos(angle)) * (1f - long)
                    from = lerp(start, 0f, k)
                    to = lerp(start + long, to, k)
                }
                if (to <= 0f) return@drawBehind
                // 再短也是一个完整的圆头
                val left = from * size.width
                val right = maxOf(to * size.width, left + size.height)
                val body = Size(right - left, size.height)
                drawRoundRect(lerp(ink, rest, still.value), Offset(left, 0f), body, round)
                if (sweep != null && lit.value > 0.01f) {
                    val wide = (body.width * 0.5f).coerceAtLeast(48.dp.toPx())
                    val x = left - wide + (body.width + wide * 2f) * sweep.value
                    val shine = Color.White
                    clipPath(Path().apply { addRoundRect(RoundRect(Rect(Offset(left, 0f), body), round)) }) {
                        drawRect(
                            Brush.horizontalGradient(
                                0f to shine.copy(alpha = 0f), 0.5f to shine.copy(alpha = 0.38f * lit.value), 1f to shine.copy(alpha = 0f),
                                startX = x - wide / 2f, endX = x + wide / 2f,
                            ),
                        )
                    }
                }
                // 太细的条上不站东西，会像污点
                if (tip != null && !unknown && height >= 4.dp) {
                    val w = 22.dp.toPx()
                    drawSkinArt(tip, Offset((right - w / 2f).coerceIn(0f, (size.width - w).coerceAtLeast(0f)), size.height / 2f - w / tip.aspect * 0.56f), w)
                }
            },
    )
}

/** 对勾占的高度。 */
private val TickRoom = 20.dp

/** 走满的那一条自己折成对勾：两头往中间收短、变细，剩一小截时弯下去。从头到尾是同一根线。 */
private fun DrawScope.drawFolding(track: Color, ink: Color, folded: Float, bent: Float, filled: Float, thick: Float) {
    val k = folded.coerceIn(0f, 1f)
    val unit = 1.dp.toPx() * 1.15f
    val width = lerp(thick, 2.4.dp.toPx(), k)
    if (k < 1f) {
        val wide = size.width - (size.width - thick) * k
        drawRoundRect(track, Offset(center.x - wide / 2f, center.y - thick / 2f), Size(wide, thick), CornerRadius(thick / 2f), alpha = 1f - k)
    }
    // 对勾的三个点，见 drawTick
    val short = Offset(-5.6f * unit, 0.5f * unit)
    val low = Offset(-1.5f * unit, 4.5f * unit)
    val long = Offset(6f * unit, -4.3f * unit)
    val reach = (size.width - thick) / 2f
    fun at(end: Offset) = center + Offset(end.x, end.y * bent)
    val line = Path().apply {
        val left = at(short)
        val right = at(long)
        moveTo(lerp(center.x - reach, left.x, k), left.y)
        lineTo(lerp(center.x - reach + reach * filled, at(low).x, k), at(low).y)
        lineTo(lerp(center.x - reach + reach * 2f * filled, right.x, k), right.y)
    }
    drawPath(line, ink, maxOf(k, (filled * 20f).coerceIn(0f, 1f)), Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
