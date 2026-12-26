package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 取色：左上一颗圆点是现在的颜色，方块里横着调鲜艳、竖着调明暗，下面一条选色相，再下面是常用色。
 * 没有透明度：颜色只用来画课程块、图标和主题色，存的时候不带透明度，给了反而对不上（#311）。
 */
@Composable
fun ColorField(color: Color, onColorChanged: (Color) -> Unit, modifier: Modifier = Modifier, swatches: List<Color> = CommonColors) {
    val emit by rememberUpdatedState(onColorChanged)
    val state = remember { HsvState(color) }
    SideEffect { state.follow(color) }
    val now = state.color
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(now))
            Text(hexOf(now), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
        }
        Shades(state) { emit(state.color) }
        Hues(state) { emit(state.color) }
        if (swatches.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (each in swatches) {
                val on = each.toArgb() == now.toArgb()
                val ring = animateFloatAsState(if (on) 1f else 0f, spring(0.7f, 480f))
                Canvas(
                    Modifier.size(32.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { state.set(each); emit(each) }
                        .semantics { contentDescription = "常用色 ${hexOf(each)}"; selected = on },
                ) {
                    // 选中时圆缩一点，外面让出一圈同色的环
                    val r = size.minDimension / 2f
                    drawCircle(each, r * (0.88f - 0.2f * ring.value))
                    if (ring.value > 0.01f) drawCircle(each, r * 0.94f, alpha = ring.value.coerceIn(0f, 1f), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                }
            }
        }
    }
}

/** 取色用的色相、鲜艳、明暗。拖的时候以它为准；外面塞进来新颜色才跟过去——灰阶没有色相，跟着回声走会把色相拍成 0。 */
@Stable
private class HsvState(color: Color) {
    var hue by mutableFloatStateOf(0f)
    var saturation by mutableFloatStateOf(0f)
    var value by mutableFloatStateOf(0f)
    private var synced = color.toArgb()
    val color: Color get() = opaqueHsv(hue, saturation, value)

    init { set(color) }

    fun set(to: Color) {
        val (h, s, v) = to.hsvComponents()
        if (s > 0f && v > 0f) hue = h
        saturation = s
        value = v
    }

    fun follow(outside: Color) {
        val argb = outside.toArgb()
        if (argb == synced) return
        synced = argb
        if (argb != color.toArgb()) set(outside)
    }
}

@Composable
private fun Shades(state: HsvState, changed: () -> Unit) {
    var held by remember { mutableStateOf(false) }
    val grow = animateFloatAsState(if (held) 1.25f else 1f, spring(0.7f, 420f))
    Box(
        Modifier.fillMaxWidth().height(176.dp).drag({ held = it }) { at, area ->
            state.saturation = (at.x / area.width).coerceIn(0f, 1f)
            state.value = 1f - (at.y / area.height).coerceIn(0f, 1f)
            changed()
        },
    ) {
        Canvas(Modifier.fillMaxSize().clip(ContinuousRoundedShape(20.dp))) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, opaqueHsv(state.hue, 1f, 1f))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        }
        // 单独一层、不裁剪：拖到边上圆点也是整的
        Canvas(Modifier.fillMaxSize()) {
            val r = 12.dp.toPx()
            val at = Offset(
                (state.saturation * size.width).coerceIn(r, maxOf(r, size.width - r)),
                ((1f - state.value) * size.height).coerceIn(r, maxOf(r, size.height - r)),
            )
            drawKnob(at, r * grow.value, state.color)
        }
    }
}

@Composable
private fun Hues(state: HsvState, changed: () -> Unit) {
    var held by remember { mutableStateOf(false) }
    val grow = animateFloatAsState(if (held) 1.2f else 1f, spring(0.7f, 420f))
    val rainbow = remember { List(13) { opaqueHsv(if (it == 12) 359.9f else it * 30f, 1f, 1f) } }
    Canvas(
        Modifier.ownsHorizontalDrag().fillMaxWidth().height(30.dp).drag({ held = it }) { at, area ->
            val pad = area.height / 2f
            state.hue = ((at.x - pad) / (area.width - pad * 2f)).coerceIn(0f, 1f) * 359.9f
            changed()
        },
    ) {
        val pad = size.height / 2f
        val h = 18.dp.toPx()
        drawRoundRect(Brush.horizontalGradient(rainbow, pad, size.width - pad), Offset(pad - h / 2f, (size.height - h) / 2f), Size(size.width - pad * 2f + h, h), CornerRadius(h / 2f))
        drawKnob(Offset(pad + (size.width - pad * 2f) * state.hue / 359.9f, center.y), 12.dp.toPx() * grow.value, opaqueHsv(state.hue, 1f, 1f))
    }
}

/** 白边的圆点，里面是选中的颜色，底下一点投影：放在哪种颜色上都看得清。 */
private fun DrawScope.drawKnob(at: Offset, r: Float, color: Color) {
    val soft = 4.dp.toPx()
    drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = 0.3f), r / (r + soft) to Color.Black.copy(alpha = 0.22f), 1f to Color.Transparent, center = at + Offset(0f, 1.dp.toPx()), radius = r + soft), r + soft, at + Offset(0f, 1.dp.toPx()))
    drawCircle(Color.White, r, at)
    drawCircle(color, r - 3.dp.toPx(), at)
}

/** 按下就算，拖到外面也照样跟；多指只认第一根。 */
@Composable
private fun Modifier.drag(held: (Boolean) -> Unit, moved: (Offset, Size) -> Unit): Modifier {
    val hold by rememberUpdatedState(held)
    val move by rememberUpdatedState(moved)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val area = Size(size.width.toFloat(), size.height.toFloat())
            hold(true)
            try {
                move(down.position, area)
                down.consume()
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    move(change.position, area)
                    change.consume()
                }
            } finally {
                hold(false)
            }
        }
    }
}

private fun hexOf(color: Color): String = "#" + (color.toArgb() and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')

/** 一圈色相里挑的八个，深浅底上都看得清。 */
val CommonColors: List<Color> = listOf(0xFF3482FF, 0xFF00B2A9, 0xFF34B862, 0xFFF5B400, 0xFFFF8A1F, 0xFFF0484B, 0xFFE85D9E, 0xFF8B63E8).map { Color(it) }
