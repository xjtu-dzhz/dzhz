/*
 * 参考 Mochi（mochi-compose contributors，Apache-2.0）的 MochiFocusLens 重写。不同：放大的是手指正下方，周围不糊；镜从手指处冒出来，用弹簧跟手。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.launch

/**
 * 按住内容，手指上方冒出一面放大镜，显示手指正下方的东西，拖着找，松手就是它。给又小又密、手指一按就挡住的内容用（座位图）。
 * 按住以前滑动、点击照常交给 [content]。
 *
 * @param onMove 手指指着内容的哪一点，按住起一直报；在这里认是哪一个，让它亮起来
 * @param onPick 松手
 * @param onCancel 被别的手势打断，不算选中
 */
@Composable
fun HoldLens(
    onMove: (Offset) -> Unit,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
    enabled: Boolean = true,
    lens: Dp = 132.dp,
    zoom: Float = 2f,
    fill: Color = LayerColors.card,
    content: @Composable BoxScope.() -> Unit,
) {
    var finger by remember { mutableStateOf<Offset?>(null) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val picture = rememberGraphicsLayer()
    val density = LocalDensity.current
    val shown = animateFloatAsState(if (finger != null) 1f else 0f, if (finger != null) spring(0.74f, 420f, 0.001f) else spring(1f, 620f, 0.001f))
    // 镜里看的那一点，松手以后留在最后的位置收回去
    val look = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val at = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val move by rememberUpdatedState(onMove)
    val pick by rememberUpdatedState(onPick)
    val cancel by rememberUpdatedState(onCancel)
    LaunchedEffect(Unit) {
        var showing = false
        snapshotFlow { finger }.collect { now ->
            if (now == null) { showing = false; return@collect }
            val to = lensPlace(now, area, with(density) { lens.toPx() }, with(density) { 28.dp.toPx() })
            if (!showing) {
                showing = true
                look.snapTo(now)
                at.snapTo(to)
            }
            // 镜里的内容紧跟手指，镜身慢半拍
            launch { look.animateTo(now, spring(1f, 2600f)) }
            launch { at.animateTo(to, spring(0.82f, 700f)) }
        }
    }
    val dark = LocalIsDarkTheme.current
    Box(modifier.onSizeChanged { area = it }, propagateMinConstraints = true) {
        // 大小由里面的内容定，镜只是盖在上面
        Box(
            Modifier.then(
                if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { finger = it; move(it) },
                        onDragEnd = { finger = null; pick() },
                        onDragCancel = { finger = null; cancel() },
                    ) { change, _ -> change.consume(); finger = change.position; move(change.position) }
                },
            ).drawWithContent {
                if (shown.value <= 0f && finger == null) return@drawWithContent drawContent()
                picture.record { this@drawWithContent.drawContent() }
                drawLayer(picture)
            },
            content = content,
        )
        if (finger != null || shown.value > 0f) Box(Modifier.matchParentSize()) { Spacer(
            Modifier.requiredSize(lens).graphicsLayer {
                val t = shown.value
                val from = look.value
                val centre = Offset(lerp(from.x, at.value.x, t), lerp(from.y, at.value.y, t))
                translationX = centre.x - size.width / 2f
                translationY = centre.y - size.height / 2f
                scaleX = lerp(0.2f, 1f, t)
                scaleY = scaleX
                alpha = (t * 3f).coerceIn(0f, 1f)
                shape = CircleShape
                clip = true
                shadowElevation = 16.dp.toPx() * t.coerceIn(0f, 1f)
                ambientShadowColor = FloatShade
                spotShadowColor = FloatShade
            }.drawBehind {
                drawRect(fill)
                val eye = look.value
                val power = lerp(1f, zoom, shown.value.coerceIn(0f, 1f))
                withTransform({
                    translate(center.x, center.y)
                    scale(power, power, Offset.Zero)
                    translate(-eye.x, -eye.y)
                }) { drawLayer(picture) }
                // 上沿一道光，和按钮、搜索框同一种
                val rim = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (dark) 0.42f else 0.95f), 0.5f to Color.White.copy(alpha = if (dark) 0.1f else 0.3f),
                    1f to if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f),
                )
                drawCircle(rim, size.width / 2f, style = Stroke(3.dp.toPx()))
            },
        ) }
    }
}

/** 镜放在手指正上方；上面放不下就挪到旁边宽的那一侧，不会挡在手指底下。 */
internal fun lensPlace(finger: Offset, area: IntSize, lens: Float, gap: Float): Offset {
    val half = lens / 2f
    val edge = gap / 3f
    fun fit(v: Float, whole: Int) = v.coerceIn(half + edge, maxOf(half + edge, whole - half - edge))
    val above = finger.y - gap - half
    if (above >= half + edge) return Offset(fit(finger.x, area.width), above)
    val side = if (finger.x < area.width / 2f) finger.x + gap + half else finger.x - gap - half
    return Offset(fit(side, area.width), half + edge)
}
