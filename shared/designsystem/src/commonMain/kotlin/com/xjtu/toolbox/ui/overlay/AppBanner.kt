/*
 * 从顶部出现、按住暂停、甩走，这几样做法来自 Mochi（mochi-compose contributors，Apache-2.0）的 MochiToast；
 * 撤销放在底部、倒计时画在胶囊的边上，材质和弹簧，是自己的。
 */
package com.xjtu.toolbox.ui.overlay

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.unit.Dp
import com.xjtu.toolbox.ui.components.floatingSurface
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.ContinuousCapsule
import com.xjtu.toolbox.ui.components.RollText
import com.xjtu.toolbox.ui.components.SoftSwap
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class BannerData(
    val text: String, val detail: String? = null, val icon: ImageVector? = null, val count: Int = 1, val millis: Long, val onUndo: (() -> Unit)? = null,
)

/** 一个位置上的那一条：新的来了原地换掉，不排队。 */
@Stable
internal class BannerSlot {
    var data by mutableStateOf<BannerData?>(null)
    var open by mutableStateOf(false)

    fun show(next: BannerData) {
        data = next
        open = true
    }
}

@Stable
class BannerState {
    internal val notice = BannerSlot()
    internal val undo = BannerSlot()
    private val undos = mutableListOf<() -> Unit>()

    /** 告诉一声就行的：从顶上来，不挡手。 */
    fun show(text: String, detail: String? = null, icon: ImageVector? = null) {
        val length = text.length + (detail?.length ?: 0)
        notice.show(BannerData(text, detail, icon, millis = (2200L + (length - 14).coerceAtLeast(0) * 60L).coerceAtMost(5000L)))
    }

    /**
     * 做完还能反悔的：从底下来，手够得着。上一条还没走、说的又是同一件事（[done] 相同），就并成一条只加数，撤销时一起恢复。
     */
    fun undoable(done: String, onUndo: () -> Unit) {
        if (!undo.open || undo.data?.text != done) undos.clear()
        undos += onUndo
        undo.show(BannerData(done, count = undos.size, millis = 5000L) {
            val all = undos.asReversed().toList()
            undos.clear()
            all.forEach { it() }
        })
    }
}

/** 放在整个界面最上面一层，没有提示时不占触摸。[bottomPadding]：底下那条要让开的底栏有多高。 */
@Composable
fun BannerHost(state: BannerState, modifier: Modifier = Modifier, bottomPadding: Dp = 0.dp) = Box(modifier.fillMaxSize()) {
    Banner(state.notice, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp), side = -1f)
    Banner(state.undo, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = bottomPadding + 20.dp), side = 1f)
}

/** [side]：从哪边来、往哪边甩走，-1 上、1 下。 */
@Composable
private fun Banner(slot: BannerSlot, modifier: Modifier, side: Float) {
    val data = slot.data ?: return
    val scope = rememberCoroutineScope()
    val shown = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    val left = remember { mutableFloatStateOf(1f) }
    LaunchedEffect(slot.open) {
        if (slot.open) shown.animateTo(1f, spring(0.86f, 260f, 0.001f))
        else {
            shown.animateTo(0f, tween(220))
            drag.snapTo(0f)
            slot.data = null
        }
    }
    LaunchedEffect(data) {
        var last = withFrameNanos { it }
        // 又并进来一条：时间重新给足，边上的线是补满的，不是跳回去
        while (left.floatValue < 1f) withFrameNanos { now ->
            left.floatValue = (left.floatValue + (now - last) / 1e6f / 260f).coerceAtMost(1f)
            last = now
        }
        while (left.floatValue > 0f) withFrameNanos { now ->
            // 按住就停表，看完再走
            if (!held) left.floatValue -= (now - last) / 1e6f / data.millis
            last = now
        }
        slot.open = false
    }
    val dark = LocalIsDarkTheme.current
    val colors = MiuixTheme.colorScheme
    Box(
        modifier.padding(horizontal = 20.dp)
            .graphicsLayer {
                val p = shown.value
                translationY = drag.value + side * (size.height + 40.dp.toPx()) * (1f - p).coerceAtLeast(-0.05f)
                scaleX = 0.92f + 0.08f * p
                scaleY = scaleX
                alpha = (p * 1.6f).coerceIn(0f, 1f)
            }
            .pointerInput(slot) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    held = true
                    val tracker = VelocityTracker()
                    var moved = 0f
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            tracker.addPosition(change.uptimeMillis, change.position)
                            moved += change.positionChange().y
                            // 往来的那边一比一，反着只让一点点
                            val to = if (moved * side > 0f) moved else moved * 0.2f
                            scope.launch { drag.snapTo(to) }
                            if (kotlin.math.abs(moved) > viewConfiguration.touchSlop) change.consume()
                        }
                    } finally {
                        held = false
                    }
                    val away = moved * side
                    if (away > 24.dp.toPx() || away > 6.dp.toPx() && tracker.calculateVelocity().y * side > 600.dp.toPx()) slot.open = false
                    else scope.launch { drag.animateTo(0f, spring(1f, 420f)) }
                }
            }
            .floatingSurface(ContinuousCapsule, if (dark) colors.surfaceContainerHighest else colors.surfaceContainer, 18.dp)
            .then(if (data.onUndo != null) Modifier.edgeCountdown(colors.primary) { left.floatValue } else Modifier)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .animateContentSize(spring(1f, 420f)),
    ) {
        if (data.onUndo != null) Row(Modifier.heightIn(min = 48.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SoftSwap(data.text, blur = 6.dp) { Text(it, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            // 连着做几次只换数字
            if (data.count > 1) RollText(" ${data.count} 项", fontWeight = FontWeight.Medium)
            Text(
                "撤销",
                Modifier.padding(start = 12.dp).clip(ContinuousCapsule).clickable(remember { MutableInteractionSource() }, null, enabled = slot.open, role = Role.Button) {
                    slot.open = false
                    data.onUndo.invoke()
                }.padding(horizontal = 14.dp, vertical = 9.dp),
                color = colors.primary, fontWeight = FontWeight.SemiBold,
            )
        } else SoftSwap(data, blur = 6.dp) { NoticeContent(it) }
    }
}

@Composable
private fun NoticeContent(data: BannerData) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (data.icon != null) Icon(data.icon, null, Modifier.size(20.dp), tint = colors.primary)
        Column(Modifier.widthIn(max = 240.dp)) {
            Text(data.text, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (data.detail != null) {
                Text(data.detail, color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 沿着胶囊的边画一圈细线，从正上方起，还剩几成就画几成。 */
private fun Modifier.edgeCountdown(color: Color, left: () -> Float): Modifier = drawWithCache {
    val edge = Path().apply { addOutline(ContinuousCapsule.createOutline(size, layoutDirection, this@drawWithCache)) }
    val measure = PathMeasure().apply { setPath(edge, true) }
    val length = measure.length
    val top = Offset(size.width / 2f, 0f)
    val start = (0 until 240).minBy { (measure.getPosition(length * it / 240f) - top).getDistanceSquared() } / 240f * length
    // 压在边上，外面那半被裁掉
    val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
    val part = Path()
    onDrawWithContent {
        drawContent()
        val end = start + length * left().coerceIn(0f, 1f)
        part.reset()
        measure.getSegment(start, end.coerceAtMost(length), part, true)
        if (end > length) measure.getSegment(0f, end - length, part, true)
        drawPath(part, color, style = line)
    }
}
