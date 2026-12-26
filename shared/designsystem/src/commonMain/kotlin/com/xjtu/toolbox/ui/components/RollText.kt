/*
 * 数字滚轮（字形、曲面、随速度模糊、按剩下几格算弹簧）移植自 Mochi（mochi-compose contributors，Apache-2.0）的
 * MochiDigitWheel、MochiCounterText。按数字、文字切段对齐和整句替换是自己写的。
 */
package com.xjtu.toolbox.ui.components

import com.xjtu.toolbox.ui.motion.ramp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 会自己比对的一行字：同一句话里的数变了，只有变了的那几位滚过去，其余的字不动；话本身变了，整句由糊变清地换。
 * 「2023年9月」到「2023年10月」只有月份在动，多出一位时后面的字往右让开。变大往上滚，变小往下滚，先看左边的数（跨年时跟着年走）。
 *
 * 月份、第几周、剩几天、几项、点赞数用它。余额、总分那种从旧数一路涨到新数的用 [RollingNumberText]。
 *
 * @param rollLast 最末一位也滚。下载百分比、倒计时这类一直在跳的给 false：个位直接换，十位以上才滚，不吵
 */
@Composable
fun RollText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    style: TextStyle = MiuixTheme.textStyles.main,
    rollLast: Boolean = true,
) {
    val ink = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    // 数字等宽，滚的时候旁边的字不抖
    val shown = remember(style, ink, fontSize, fontWeight) {
        style.merge(TextStyle(color = ink, fontSize = fontSize, fontWeight = fontWeight, fontFeatureSettings = "tnum"))
    }
    val sentence = remember(text) { wordsOf(text) }
    SoftSwap(sentence, modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }, Alignment.CenterStart, blur = 6.dp) { words ->
        // 换句的时候，退场的那一句停在它最后的样子
        val last = remember { arrayOf(text) }
        val line = if (wordsOf(text) == words) text else last[0]
        SideEffect { last[0] = line }
        RollLine(line, shown, ink, rollLast)
    }
}

/** 去掉数以后剩下的话，一样就是同一句。 */
private fun wordsOf(text: String): String = text.replace(Digits, "0")

private val Digits = Regex("[0-9]+")

/** 切成一段数、一段字。 */
internal fun rollParts(text: String): List<String> = buildList {
    var at = 0
    for (run in Digits.findAll(text)) {
        if (run.range.first > at) add(text.substring(at, run.range.first))
        add(run.value)
        at = run.range.last + 1
    }
    if (at < text.length) add(text.substring(at))
}

/** 往哪边滚：从左往右第一段不一样的数说了算。 */
internal fun rollWay(old: List<String>, new: List<String>): Int {
    for (i in 0 until minOf(old.size, new.size)) {
        if (old[i] == new[i] || !new[i][0].isRollDigit()) continue
        val a = old[i].trimStart('0')
        val b = new[i].trimStart('0')
        return if (a.length != b.length) b.length.compareTo(a.length) else b.compareTo(a).coerceIn(-1, 1)
    }
    return 0
}

private fun Char.isRollDigit() = this in '0'..'9'

@Composable
private fun RollLine(text: String, style: TextStyle, ink: Color, rollLast: Boolean) {
    val parts = rollParts(text)
    // 上一次真正显示的是什么，画出来以后才记：组合半路作废重来，不会拿没显示过的去比方向
    val shown = remember { ShownLine(parts) }
    val way = if (parts == shown.parts) shown.way else rollWay(shown.parts, parts)
    SideEffect { shown.parts = parts; shown.way = way }
    val glyphs = rememberDigitGlyphs(style)
    val lastRun = parts.indexOfLast { it[0].isRollDigit() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        parts.forEachIndexed { i, part ->
            key(i) {
                if (part[0].isRollDigit()) RollDigits(part, way, glyphs, ink, instantOnes = !rollLast && i == lastRun)
                else BasicText(part, style = style, maxLines = 1, softWrap = false)
            }
        }
    }
}

private class ShownLine(var parts: List<String>) { var way = 0 }

/** 一段数，从右往左按位对齐。位数变少时，空出来的高位先沉下去再收掉。 */
@Composable
private fun RollDigits(digits: String, way: Int, glyphs: DigitGlyphs, ink: Color, instantOnes: Boolean) {
    var places by remember { mutableIntStateOf(digits.length) }
    val gone = remember { HashSet<Int>() }
    val length by rememberUpdatedState(digits.length)
    val first = remember { booleanArrayOf(true) }
    SideEffect {
        first[0] = false
        gone.removeAll { it < digits.length }
        if (digits.length > places) places = digits.length
    }
    Row {
        for (place in maxOf(places, digits.length) - 1 downTo 0) key(place) {
            DigitWheel(
                digits.getOrNull(digits.length - 1 - place)?.minus('0'), way, born = !first[0], glyphs = glyphs, color = ink, instant = instantOnes && place == 0,
            ) {
                // 只从最高位连着收，低位先退完也不会腰斩高位
                if (place >= length) {
                    gone += place
                    while (places > length && gone.remove(places - 1)) places--
                }
            }
        }
    }
}

// ══════ 一位数字的滚轮 ══════

/** 弯曲滚轮：纵向 1 格对应 45° 圆弧。 */
private const val RadiansPerCell = (PI / 4).toFloat()
private const val RadiusCells = 1f / RadiansPerCell

/** 格距是数字高度的几成：小于 1，相邻的数字互相压住一点。 */
private const val PitchPerInk = 0.8f

/** 离中心多远开始淡、多远看不见（格）。 */
private const val FadeStart = 0.5f
private const val FadeEnd = 0.85f
private val VisibleTurn = asin((FadeEnd / RadiusCells).coerceAtMost(1f))

/** 快到这个速度（格/秒）模糊满档；上限锁在滚一格的程度，再快也不更糊。 */
private const val BlurVelocity = 12f
private val BlurLimit = ramp(7f, 0f, BlurVelocity)
private const val ZoomVelocity = 30f

/** 退场的格子往下沉多远（格）。 */
private const val RetireShift = 2f
private val WidthSpring = spring(1f, 273f, 0.005f)

private class DigitGlyphs(val layouts: List<TextLayoutResult>, val width: Int, val height: Int, val inkCenter: Float, val inkHalf: Float) {
    val pitch = inkHalf * 2f * PitchPerInk
}

@Composable
private fun rememberDigitGlyphs(style: TextStyle): DigitGlyphs {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return remember(style, measurer) {
        val layouts = List(10) { measurer.measure(it.toString(), style, maxLines = 1) }
        val inks = layouts.map { it.getPathForRange(0, 1).getBounds() }.filter { it.height > 0f }
        val height = layouts[0].size.height
        val top = inks.minOfOrNull { it.top } ?: (height * 0.25f)
        val bottom = inks.maxOfOrNull { it.bottom } ?: (height * 0.75f)
        DigitGlyphs(layouts, layouts.maxOf { it.size.width }, height, (top + bottom) / 2f, (bottom - top) / 2f)
    }
}

/** 滚轮的位置 [index] 和这个位置上的数字；相邻位置差一个数字。 */
private class WheelTurn(val index: Int, val digit: Int) {
    /** 换成 [d]：way > 0 往前滚、< 0 往回滚、0 走近的那边。同一个数字不动。 */
    fun to(d: Int?, way: Int): WheelTurn = if (d == null || d == digit) this else WheelTurn(
        index + when {
            way > 0 -> (d - digit + 10) % 10
            way < 0 -> -((digit - d + 10) % 10)
            else -> (d - digit + 15) % 10 - 5
        }, d,
    )

    fun digitAt(turn: Int): Int = ((digit + turn - index) % 10 + 10) % 10
}

/** [digit] 为 null 时这一位正在消失：沉下去、宽度收回 0。[born] 是后来才多出来的，从下面升上来、宽度从 0 长出来。 */
@Composable
private fun DigitWheel(digit: Int?, way: Int, born: Boolean, glyphs: DigitGlyphs, color: Color, instant: Boolean, onGone: () -> Unit) {
    val last = remember { arrayOf(WheelTurn(0, digit ?: 0)) }
    val track = last[0].to(digit, way)
    val target = track.index
    SideEffect { last[0] = track }
    val absent = digit == null
    val gone by rememberUpdatedState(onGone)
    val leaving by rememberUpdatedState(absent)
    val snap by rememberUpdatedState(instant)
    val roll = remember { Animatable(target.toFloat()) }
    val shift = remember { Animatable(if (born || absent) 1f else 0f) }
    val wide = remember { Animatable(if (born || absent) 0f else 1f) }
    // 正从哪一侧接近目标：越过目标点以后，目标背后的字不画
    val side = remember { intArrayOf(1, target) }
    SideEffect {
        if (side[1] != target) {
            side[1] = target
            side[0] = if (target - roll.value >= 0f) 1 else -1
        }
    }
    val hold = rememberMotionHold({ roll.value + shift.value }, { abs(roll.velocity) + abs(shift.velocity) })

    OnTarget(target.toFloat()) { to ->
        // 还在外面（刚要升上来）就直接落到目标，免得升上来的时候当着人转
        if (snap || abs(shift.value) > FadeEnd) return@OnTarget roll.snapTo(to)
        // 新目标要倒着走时速度会过零，先冻住当前的运动量，模糊不会在那一瞬间闪回清晰
        if ((to - roll.value) * roll.velocity < 0f) hold.freeze(abs(roll.velocity) + abs(shift.velocity))
        roll.animateTo(to, retarget(to - roll.value, roll.velocity))
    }
    OnTarget(if (absent) RetireShift else 0f) { to ->
        if ((to - shift.value) * shift.velocity < 0f) hold.freeze(abs(roll.velocity) + abs(shift.velocity))
        shift.animateTo(to, retarget(to - shift.value, shift.velocity))
    }
    val turnNo = remember { mutableIntStateOf(0) }
    OnTarget(if (absent) 0f else 1f) { to ->
        val mine = ++turnNo.intValue
        wide.animateTo(to, WidthSpring)
        if (to == 0f && leaving && mine == turnNo.intValue) {
            snapshotFlow { mine != turnNo.intValue || !leaving || abs(shift.value) >= FadeEnd - 0.02f }.first { it }
            if (leaving && mine == turnNo.intValue) gone()
        }
    }

    val w = glyphs.width
    val h = glyphs.height
    val pitch = glyphs.pitch
    val maxBlur = w / 4f
    // 画的范围比格子大：模糊和上下露出来的一截不会被切掉
    val reach = 2f * FadeEnd * pitch + glyphs.inkHalf + maxBlur
    val padY = ceil(maxOf(reach - glyphs.inkCenter, glyphs.inkCenter + reach - h, 0f)).toInt()
    val padX = ceil(maxBlur).toInt()

    fun speed(): Float {
        roll.value
        shift.value
        val v = abs(roll.velocity) + abs(shift.velocity)
        return if (v.isFinite()) maxOf(v, hold.speed) else hold.speed
    }
    Spacer(
        Modifier.layout { measurable, _ ->
            val child = measurable.measure(Constraints.fixed(w + padX * 2, h + padY * 2))
            val slot = (w * wide.value.coerceAtLeast(0f)).roundToInt()
            layout(slot, h) { child.place((slot - w) / 2 - padX, -padY) }
        }.graphicsLayer {
            val blur = ramp(speed(), 0f, BlurVelocity).coerceAtMost(BlurLimit) * maxBlur
            renderEffect = if (blur > 0.4f) BlurEffect(blur, blur, TileMode.Decal) else null
        }.drawBehind {
            val away = shift.value
            if (abs(away) >= FadeEnd) return@drawBehind
            val position = roll.value
            val fast = speed()
            val zoom = 1f - 0.4f * (fast / ZoomVelocity).coerceIn(0f, 1f)
            val dim = (1f - 0.45f * ramp(fast, 0f, BlurVelocity)) * (1f - ramp(abs(away), FadeStart, FadeEnd))
            val passed = (position - side[1]) * side[0] > 0
            val base = floor(position).toInt()
            val turns = ceil(VisibleTurn / (RadiansPerCell * zoom)).toInt().coerceIn(1, 8)
            // 先画靠外的，再画中心那个压在上面
            for (centre in listOf(false, true)) for (turn in base - turns..base + turns) {
                if (passed && !leaving && (turn - side[1]) * side[0] > 0) continue
                val off = turn - position
                val angle = off * RadiansPerCell * zoom
                if (abs(angle) >= PI / 2) continue
                val arc = RadiusCells * sin(angle)
                if (abs(arc) >= FadeEnd || (abs(arc + away) < 0.5f) != centre) continue
                val alpha = (1f - ramp(abs(arc), FadeStart, FadeEnd)) * dim
                if (alpha <= 0.01f) continue
                val sink = (1f - 0.5f * ramp(abs(off), 0f, 1f)) * zoom
                val glyph = glyphs.layouts[track.digitAt(turn)]
                withTransform({
                    translate(padX + w / 2f, padY + glyphs.inkCenter + (arc + away) * pitch)
                    scale(sink, sink * cos(angle), pivot = Offset.Zero)
                }) { drawText(glyph, color, Offset(-glyph.size.width / 2f, -glyphs.inkCenter), alpha) }
            }
        },
    )
}

// ══════ 弹簧：按还剩几格、现在多快现算 ══════

/** 落地时冲过头多少（格）：离多近、冲多快都一样；小于 1 减去淡出带，背后的数字露不出来。 */
private const val Overshoot = 0.0948f

/** 峰值速度按距离的 0.75 次方走：各种距离手感接近，远的久一点，各位错开落定。 */
private fun retarget(remaining: Float, velocity: Float): SpringSpec<Float> {
    val distance = abs(remaining).coerceAtLeast(0.35f)
    val toward = if (remaining >= 0f) velocity else -velocity
    val peak = 7.05f * distance.pow(0.75f)
    val c = ln(distance / Overshoot) / PI.toFloat()
    val rest = (c / sqrt(1f + c * c)).coerceIn(0.4f, 0.92f)
    val omega = peak / (distance * exp(-rest * acos(rest) / sqrt(1f - rest * rest)))
    val base = (omega * omega).coerceIn(8f, 8000f)
    // 带进来的速度已经更快时不再加速，加刚度刹车
    val carry = (toward / peak).coerceAtLeast(0f)
    val stiffness = if (carry > 1f) (base * carry * carry).coerceAtMost(8000f) else base
    if (abs(toward) < 1e-4f) return spring((c / sqrt(1f + c * c)).coerceIn(0.4f, 0.93f), stiffness, 0.002f)
    var low = 0.02f
    var high = 0.99f
    repeat(12) {
        val mid = (low + high) / 2f
        if (overshoot(distance, toward, mid, stiffness) > Overshoot) low = mid else high = mid
    }
    return spring(((low + high) / 2f).coerceIn(0.4f, 0.93f), stiffness, 0.002f)
}

private fun overshoot(distance: Float, velocity: Float, damping: Float, stiffness: Float): Float {
    val omega = sqrt(stiffness)
    val sine = sqrt((1f - damping * damping).coerceAtLeast(1e-4f))
    val swing = omega * sine
    val b = (velocity - damping * omega * distance) / swing
    var phase = atan2(b, -distance)
    if (phase > 0f) phase -= (2 * PI).toFloat()
    val decay = damping * omega
    val period = (2 * PI).toFloat() / swing
    var t = (phase - atan(decay / swing)) / swing
    while (t <= 0f) t += period
    return sqrt(distance * distance + b * b) * sine * exp(-decay * t)
}

/** 换目标要倒着滚时冻住的运动量，等反过来的速度追上它再放开。 */
private class MotionHold {
    var speed by mutableFloatStateOf(0f)

    fun freeze(at: Float) { if (at > speed) speed = at }
}

/** 位置动了才开始逐帧推进，停住就停，不空转。 */
@Composable
private fun rememberMotionHold(position: () -> Float, speed: () -> Float): MotionHold {
    val hold = remember { MotionHold() }
    val where by rememberUpdatedState(position)
    val fast by rememberUpdatedState(speed)
    LaunchedEffect(hold) {
        while (true) {
            snapshotFlow { where() }.drop(1).first()
            var last = 0L
            while (true) {
                val now = withFrameNanos { it }
                val seconds = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                val current = fast().let { if (it.isFinite()) it else 0f }
                hold.speed = if (current >= hold.speed) 0f else hold.speed * exp(-seconds / 0.2f)
                if (current <= 0.5f && hold.speed <= 0.5f) { hold.speed = 0f; break }
            }
        }
    }
    return hold
}

/** 目标变了只把新目标交过去，不重启协程：在上一次还在跑时发起新的一次，连着点的速度才接得上。 */
@Composable
private fun OnTarget(target: Float, act: suspend (Float) -> Unit) {
    val latest by rememberUpdatedState(target)
    val run by rememberUpdatedState(act)
    LaunchedEffect(Unit) {
        val scope: CoroutineScope = this
        snapshotFlow { latest }.collect { to -> scope.launch { run(to) } }
    }
}
