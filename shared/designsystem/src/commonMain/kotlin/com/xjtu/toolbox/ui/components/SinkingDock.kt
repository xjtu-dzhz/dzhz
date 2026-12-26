package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 底栏的进出。底栏属于几个标签页共同的上一层，不跟着某一页的内容一起糊、一起缩：打开功能页时它自己退出，回来时自己回来。
 * 放在返回栈外面、转场的叠加层下面，页面才能从它上面盖过去。
 *
 * 退出：先往中间收短一截，再沉下去。回来：从底边浮上来，边升边向两边舒展回原宽，略冲过头再落稳；格子从中间往两边依次跟上（[dockItem]）。
 * 底栏的宽度是真的在变，图标不会被压扁。中途换主意就从当时的位置接着走。
 *
 * @param away 有别的页盖在上面
 * @param peek 返回手势拖着时露出来几成（0 = 没拖），绘制以外读，可以逐帧变；松手反悔会沉回去
 * @param plain 只直直地往下退，不收短、不舒展
 */
@Composable
fun SinkingDock(
    away: Boolean,
    modifier: Modifier = Modifier,
    peek: () -> Float = { 0f },
    plain: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val motion = remember { DockMotion(away) }
    val pulled by rememberUpdatedState(peek)
    LaunchedEffect(away, plain) {
        if (away) {
            motion.leave(plain)
            snapshotFlow { pulled().coerceIn(0f, 1f) }.collectLatest { motion.follow(it, plain) }
        } else motion.arrive(plain)
    }
    if (!motion.present) return
    Box(
        modifier.fillMaxWidth().layout { measurable, constraints ->
            val whole = constraints.maxWidth
            val width = (whole * lerp(1f, NARROW, motion.narrow.value)).roundToInt().coerceIn(0, whole)
            val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(whole, child.height) {
                // 影子比底栏高出一截，沉到底时一起出屏
                child.place((whole - width) / 2, ((child.height + 24.dp.roundToPx()) * motion.sunk.value).roundToInt())
            }
        },
    ) { CompositionLocalProvider(LocalDockMotion provides motion) { content() } }
}

/** 挂在底栏每一格的内容上：回来时从中间往两边依次浮上来。不在 [SinkingDock] 里就什么都不做。 */
@Composable
fun Modifier.dockItem(index: Int, count: Int): Modifier {
    val motion = LocalDockMotion.current ?: return this
    return graphicsLayer {
        val t = motion.item(index, count)
        translationY = 16.dp.toPx() * (1f - t)
        scaleX = lerp(0.72f, 1f, t)
        scaleY = scaleX
        alpha = t.coerceIn(0f, 1f)
    }
}

/** 收到最短时还剩几成宽。 */
private const val NARROW = 0.72f

private val LocalDockMotion = staticCompositionLocalOf<DockMotion?> { null }

/**
 * 三根弹簧：沉下去几成、收短几成、格子上来几成。谁先谁后看前一根走到哪，不数毫秒，
 * 所以半路换主意时三根都从当时的位置、带着当时的速度往回走，没有哪一根还在等。
 */
@Stable
private class DockMotion(away: Boolean) {
    val sunk = Animatable(if (away) 1f else 0f)
    val narrow = Animatable(if (away) 1f else 0f)

    /** 几个格子共用的一根，各自取其中一段（[item]）：中间的先上来，两边依次跟上。 */
    private val rise = Animatable(if (away) 0f else 1f)

    /** 整个沉下去以后就不留在组合里。 */
    var present by mutableStateOf(!away)
        private set

    /** 第 [index] 格上来了几成，略冲过头再落稳。绘制阶段读。 */
    fun item(index: Int, count: Int): Float {
        val middle = (count - 1) / 2f
        val far = if (middle <= 0f) 0f else abs(index - middle) / middle
        val t = ((rise.value - STAGGER * far) / (1f - STAGGER)).coerceIn(0f, 1f) - 1f
        return 1f + t * t * ((OVER + 1f) * t + OVER)
    }

    suspend fun leave(plain: Boolean) {
        if (!present) return
        coroutineScope {
            if (!plain) {
                launch { narrow.animateTo(1f, spring(1f, 520f)) }
                // 先看得出收了一下，再沉
                snapshotFlow { narrow.value }.first { it > 0.16f }
            }
            sunk.animateTo(1f, spring(1f, if (plain) 420f else 330f))
        }
        hide()
    }

    suspend fun arrive(plain: Boolean) {
        present = true
        if (plain) {
            rise.snapTo(1f)
            narrow.snapTo(0f)
            sunk.animateTo(0f, spring(1f, 420f))
            return
        }
        coroutineScope {
            launch { sunk.animateTo(0f, spring(0.74f, 300f, 0.001f)) }
            launch { rise.animateTo(1f, spring(1f, 110f, 0.001f)) }
            // 露出一截才开始往两边舒展
            snapshotFlow { sunk.value }.first { it < 0.86f }
            narrow.animateTo(0f, spring(0.66f, 210f, 0.001f))
        }
    }

    /** 返回手势拖着：跟手露出一点，松手反悔沉回去。 */
    suspend fun follow(peek: Float, plain: Boolean) {
        if (peek <= 0f && !present) return
        present = true
        coroutineScope {
            launch { rise.animateTo(if (plain) 1f else 0.6f * peek, spring(1f, 700f, 0.001f)) }
            sunk.animateTo(1f - 0.45f * peek, spring(1f, if (peek > 0f) 900f else 500f))
        }
        if (peek <= 0f) hide()
    }

    private suspend fun hide() {
        narrow.snapTo(1f)
        rise.snapTo(0f)
        present = false
    }

    private companion object {
        /** 最外面的格子比中间的晚这么多才动。 */
        const val STAGGER = 0.3f

        /** 冲过头多少，见 easeOutBack。 */
        const val OVER = 1.3f
    }
}
