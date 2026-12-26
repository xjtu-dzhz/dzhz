/*
 * 跳过没有的字母、放不下折成点、震动随快慢变，这几样参考 suqi8/coui（Apache-2.0）的 AlphabetIndexBar；
 * 手指附近的字母像水波一样往外让开、放大，是自己的画法。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.exp
import top.yukonga.miuix.kmp.theme.MiuixTheme

val LetterKeys: List<String> = ('A'..'Z').map { it.toString() } + "#"

/** 手指在 [y]（占整条的几成）时选哪个：没有内容的字母跳到最近的有内容的。一个都没有时是 -1。 */
internal fun letterAt(y: Float, keys: List<String>, available: Set<String>): Int {
    val at = (y * keys.size).toInt().coerceIn(0, keys.lastIndex)
    return keys.indices.filter { keys[it] in available }.minByOrNull { abs(it - at) } ?: -1
}

/** [slots] 行里画哪些：放得下就全画；放不下时隔几个画一个，中间用 null（点）表示还有。首尾总在。 */
internal fun letterRows(count: Int, slots: Int): List<Int?> {
    if (count <= slots) return List(count) { it }
    val shown = ((slots + 1) / 2).coerceAtLeast(2)
    return List(shown * 2 - 1) { i -> if (i % 2 == 1) null else (i / 2f * (count - 1) / (shown - 1)).let { kotlin.math.round(it).toInt() } }
}

/**
 * 长列表右边的字母索引：按住上下滑，跳到对应的组。
 *
 * @param available 有内容的字母，其余画淡、选不中
 * @param current 列表现在滚到哪个字母，跟着高亮
 */
@Composable
fun LetterIndex(available: Set<String>, current: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier, keys: List<String> = LetterKeys) {
    val colors = MiuixTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val pick by rememberUpdatedState(onSelect)
    val has by rememberUpdatedState(available)
    var held by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(current) }
    var fingerY by remember { mutableFloatStateOf(0f) }
    val out by animateFloatAsState(if (held) 1f else 0f, if (held) spring(0.9f, 420f, 0.001f) else spring(1f, 300f, 0.001f))
    val y by animateFloatAsState(fingerY, spring(0.9f, 1400f))
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val small = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium)
    val big = MiuixTheme.textStyles.title2.copy(fontWeight = FontWeight.SemiBold)
    Box(
        modifier.width(30.dp).fillMaxHeight()
            .semantics {
                contentDescription = "字母索引"
                customActions = keys.filter { it in available }.map { CustomAccessibilityAction(it) { pick(it); true } }
            }
            .pointerInput(keys) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var lastTick = 0L
                    fun follow(at: Float, time: Long) {
                        fingerY = at.coerceIn(0f, size.height.toFloat())
                        val i = letterAt(at / size.height, keys, has)
                        if (i < 0 || keys[i] == chosen && held) return
                        chosen = keys[i]
                        pick(keys[i])
                        // 滑得再快，两下之间也隔开，不糊成一片
                        if (time - lastTick >= 25L) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            lastTick = time
                        }
                    }
                    chosen = null
                    held = true
                    try {
                        follow(down.position.y, down.uptimeMillis)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                            follow(change.position.y, change.uptimeMillis)
                        }
                    } finally {
                        held = false
                    }
                }
            }
            .drawBehind {
                val rows = letterRows(keys.size, (size.height / 15.dp.toPx()).toInt().coerceAtLeast(3))
                val step = size.height / rows.size
                val on = if (held) chosen else current
                rows.forEachIndexed { r, i ->
                    val rest = Offset(size.width / 2f, step * (r + 0.5f))
                    // 离手指越近让得越开、放得越大，一路平滑地落回去
                    val far = (rest.y - y) / 46.dp.toPx()
                    val near = exp(-far * far) * out
                    val center = rest - Offset(44.dp.toPx() * near, 0f)
                    if (i == null) {
                        drawCircle(colors.onSurfaceVariantSummary.copy(alpha = 0.4f), (1.4f + near).dp.toPx(), center)
                        return@forEachIndexed
                    }
                    val key = keys[i]
                    val tint = when {
                        key == on -> colors.primary
                        key in available -> lerp(colors.onSurfaceVariantSummary, colors.onSurface, near)
                        else -> colors.onSurfaceVariantSummary.copy(alpha = 0.35f)
                    }
                    val text = measurer.measure(key, small)
                    scale(1f + 1.5f * near, center) { drawText(text, tint, center - Offset(text.size.width / 2f, text.size.height / 2f)) }
                }
                // 折成点的那些字母，选中时在波峰外面单独写出来
                val hidden = chosen?.takeIf { k -> out > 0.01f && rows.none { it != null && keys[it] == k } }
                if (hidden != null) {
                    val text = measurer.measure(hidden, big)
                    drawText(text, colors.primary, Offset(size.width / 2f - 74.dp.toPx() * out - text.size.width / 2f, y - text.size.height / 2f), alpha = out.coerceIn(0f, 1f))
                }
            },
    )
}
