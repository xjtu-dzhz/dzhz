// 改写自 Mochi `effect/content/MochiBlurRevealText.kt`（c3a44e2，Apache-2.0，Copyright 2026 mochi-compose contributors，
// 见 THIRD_PARTY_NOTICES.md）。节奏、模糊半径、下沉距离和分桶画模糊的办法照原版。
//
// 改动：
//   1. 做成挂在普通文字上的 Modifier：原版自己排版自己画，选字、链接、行内公式都用不了。
//   2. 只动新来的那几个字：前面的已经定住，直接照常画；每帧的开销只跟还没定住的字数有关，回答再长也一样。
//   3. 字来得比动画快时压缩间隔，不越积越多。
package com.xjtu.toolbox.ui.effect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.LocalEnterAnimations
import com.xjtu.toolbox.ui.components.LocalReducedEffects
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 一段文字的揭示进度。挂法：`Text(…, onTextLayout = state::onTextLayout, modifier = Modifier.blurReveal(state))`，
 * 两个都要给，而且 [blurReveal] 后面不能再跟 padding（按文字自己的坐标算）。
 */
@Stable
class BlurRevealState internal constructor(internal val timeline: RevealTimeline) {
    /** 为 false 时新来的字直接显示，已经在动的走完。 */
    internal var active = true
    internal var blur = true
    internal var layout: TextLayoutResult? = null
    internal var onChanged: () -> Unit = {}

    fun onTextLayout(result: TextLayoutResult) {
        layout = result
        timeline.update(result.layoutInput.text.length, active)
        onChanged()
    }
}

/**
 * [active]：新来的字要不要由糊变清（回答还在生成时传 true）。
 * [startSettled]：第一次显示时已有的字直接清楚，例如滚出屏幕又滚回来的那段。
 */
@Composable
fun rememberBlurReveal(active: Boolean, startSettled: Boolean = false): BlurRevealState {
    val state = remember { BlurRevealState(RevealTimeline(startSettled)) }
    val blur = lightEffectsSupported && !LocalReducedEffects.current
    // 排版在组合之后才来，这里先写好，不用等副作用
    state.active = active
    state.blur = blur
    return state
}

fun Modifier.blurReveal(state: BlurRevealState): Modifier = this then BlurRevealElement(state)

/** 整段由糊变清地出现，适合问候、小结这类一两句的话；换了文字会重新来一遍。切页签回来时不演。 */
@Composable
fun BlurRevealText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = MiuixTheme.textStyles.main,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val enter = LocalEnterAnimations.current.peek()
    val state = androidx.compose.runtime.key(text) { rememberBlurReveal(active = enter, startSettled = !enter) }
    Text(
        text, modifier = modifier.blurReveal(state), color = color, style = style, maxLines = maxLines, overflow = overflow,
        onTextLayout = state::onTextLayout,
    )
}

/** 每个字什么时候开始显、显到几成。只记还没定住的那一截，时间单位是秒，由 [advance] 推着走。 */
internal class RevealTimeline(private val startSettled: Boolean) {
    private val starts = ArrayDeque<Float>()

    /** 从这个字往后还没定住。 */
    var settled = 0
        private set
    private var seen = -1
    var clock = 0f
        private set

    val idle: Boolean get() = starts.isEmpty()

    fun update(length: Int, animate: Boolean) {
        val before = seen
        seen = length
        if (before < 0 && startSettled) { settled = length; return }
        val known = before.coerceAtLeast(0)
        if (length <= known) {
            // 变短了（Markdown 记号收尾后被吃掉）：剩下的字都见过，只丢掉多出来的
            while (starts.isNotEmpty() && settled + starts.size > length) starts.removeLast()
            settled = minOf(settled, length)
            return
        }
        val added = length - known
        if (!animate) {
            if (starts.isEmpty()) settled = length
            else repeat(added) { starts.addLast(starts.last()) }
            return
        }
        val gap = if (added <= 1) Stagger else minOf(Stagger, MaxSpread / (added - 1))
        var next = maxOf(clock, (starts.lastOrNull() ?: -1f) + gap).coerceAtMost(clock + MaxLag)
        repeat(added) {
            starts.addLast(maxOf(next, starts.lastOrNull() ?: 0f))
            next += gap
        }
    }

    /** 第 [index] 个字显到几成，0 看不见、1 完全清楚。 */
    fun progress(index: Int): Float {
        val slot = index - settled
        if (slot < 0) return 1f
        val t = clock - (starts.getOrNull(slot) ?: return 1f)
        if (t <= 0f) return 0f
        // 一阶逼近加一点定速，保证真的到 1
        return ((1f + Linear * Tau) * (1f - exp(-t / Tau))).coerceIn(0f, 1f).let { if (it > Done) 1f else it }
    }

    fun advance(seconds: Float) {
        clock += seconds
        while (starts.isNotEmpty() && progress(settled) >= 1f) { starts.removeFirst(); settled++ }
        // 时钟只在有活时走，歇下来归零，长时间开着也不丢精度
        if (starts.isEmpty()) clock = 0f
    }

    fun finish() {
        settled += starts.size
        starts.clear()
        clock = 0f
    }

    private companion object {
        const val Tau = 0.095f
        const val Linear = 0.45f
        const val Done = 0.995f
        const val Stagger = 0.028f

        /** 一次来一大段，也在这么久里全部开始显。 */
        const val MaxSpread = 0.56f

        /** 排队最多落后这么久，再多就压缩。 */
        const val MaxLag = 0.3f
    }
}

private data class BlurRevealElement(val state: BlurRevealState) : ModifierNodeElement<BlurRevealNode>() {
    override fun create() = BlurRevealNode(state)
    override fun update(node: BlurRevealNode) = node.replace(state)
    override fun InspectorInfo.inspectableProperties() { name = "blurReveal" }
}

private class BlurRevealNode(private var state: BlurRevealState) : Modifier.Node(), DrawModifierNode {
    private val layers = arrayOfNulls<GraphicsLayer>(Buckets)
    private val effects = arrayOfNulls<RenderEffect>(MaxHalfPixels + 1)
    private val outside = Path()
    private var job: Job? = null

    override fun onAttach() {
        state.onChanged = ::play
        play()
    }

    override fun onDetach() {
        state.onChanged = {}
        // 离开屏幕就算看过了，回来不重演
        state.timeline.finish()
        release()
    }

    fun replace(next: BlurRevealState) {
        if (next === state) return
        state.onChanged = {}
        state = next
        job?.cancel()
        job = null
        if (isAttached) onAttach()
        invalidateDraw()
    }

    private fun play() {
        if (!isAttached || state.timeline.idle || job?.isActive == true) return
        job = coroutineScope.launch {
            if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) state.timeline.finish()
            var last = 0L
            while (!state.timeline.idle) {
                withFrameNanos { now ->
                    state.timeline.advance(if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, MaximumFrame))
                    last = now
                }
                invalidateDraw()
            }
            release()
            invalidateDraw()
        }
    }

    private fun release() {
        val context: GraphicsContext = if (isAttached) requireGraphicsContext() else return
        for (i in layers.indices) {
            layers[i]?.let(context::releaseGraphicsLayer)
            layers[i] = null
        }
    }

    override fun ContentDrawScope.draw() {
        val timeline = state.timeline
        val layout = state.layout
        val length = layout?.layoutInput?.text?.length ?: 0
        val first = timeline.settled
        if (timeline.idle || layout == null || first >= length) {
            drawContent()
            return
        }
        // 已经定住的照常画，把还在动的那一截挖掉
        outside.rewind()
        segments(layout, first, length) { outside.addRect(it) }
        clipPath(outside, ClipOp.Difference) { this@draw.drawContent() }

        var index = first
        var used = 0
        while (index < length && used < Buckets) {
            val head = timeline.progress(index)
            // 后面的字只会更晚
            if (head <= Hidden) break
            val bucket = bucketOf(head)
            var end = index + 1
            var sum = head
            while (end < length) {
                val p = timeline.progress(end)
                if (p <= Hidden || bucketOf(p) != bucket) break
                sum += p
                end++
            }
            drawBucket(layout, index, end, sum / (end - index), used++)
            index = end
        }
    }

    private fun ContentDrawScope.drawBucket(layout: TextLayoutResult, start: Int, end: Int, progress: Float, slot: Int) {
        val hidden = 1f - progress
        val radius = if (state.blur) MaxBlur.toPx() * hidden.pow(1.1f) else 0f
        val pad = ceil(radius * 2f).toInt() + 2
        var bounds = Rect.Zero
        segments(layout, start, end) { bounds = if (bounds == Rect.Zero) it else bounds.union(it) }
        if (bounds.width <= 0f || bounds.height <= 0f) return
        val left = floor(bounds.left).toInt() - pad
        val top = floor(bounds.top).toInt() - pad
        val layer = layers[slot] ?: requireGraphicsContext().createGraphicsLayer().also { layers[slot] = it }
        layer.topLeft = IntOffset(left, top)
        layer.translationY = Slide.toPx() * hidden
        layer.alpha = smooth(progress / 0.72f)
        layer.renderEffect = blurEffect(radius)
        layer.record(IntSize(ceil(bounds.right).toInt() + pad - left, ceil(bounds.bottom).toInt() + pad - top)) {
            translate(-left.toFloat(), -top.toFloat()) {
                val shape = Path()
                segments(layout, start, end) { shape.addRect(it) }
                clipPath(shape) { this@drawBucket.drawContent() }
            }
        }
        drawLayer(layer)
    }

    private fun blurEffect(radius: Float): RenderEffect? {
        val half = (radius * 2f).roundToInt().coerceAtMost(MaxHalfPixels)
        if (half < 2) return null
        return effects[half] ?: BlurEffect(half / 2f, half / 2f, TileMode.Decal).also { effects[half] = it }
    }

    /** [start] 到 [end] 的字占的几块矩形，一行一块。 */
    private inline fun segments(layout: TextLayoutResult, start: Int, end: Int, each: (Rect) -> Unit) {
        val firstLine = layout.getLineForOffset(start)
        val lastLine = layout.getLineForOffset(end - 1).coerceAtMost(layout.lineCount - 1)
        for (line in firstLine..lastLine) {
            val a = layout.getBoundingBox(maxOf(start, layout.getLineStart(line)))
            val lineEnd = layout.getLineEnd(line, visibleEnd = true).coerceAtLeast(layout.getLineStart(line) + 1)
            val b = layout.getBoundingBox(minOf(end, lineEnd) - 1)
            each(Rect(minOf(a.left, b.left), layout.getLineTop(line), maxOf(a.right, b.right) + 0.5f, layout.getLineBottom(line)))
        }
    }

    private fun Rect.union(other: Rect) =
        Rect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

    private fun bucketOf(progress: Float) = ((1f - progress) * Buckets).toInt().coerceIn(0, Buckets - 1)

    private companion object {
        const val Buckets = 8
        const val Hidden = 0.005f
        const val MaxHalfPixels = 120
        const val MaximumFrame = 0.05f
        val MaxBlur = 10.dp
        val Slide = 8.dp
    }
}

internal fun smooth(x: Float): Float = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
