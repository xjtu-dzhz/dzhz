package com.xjtu.toolbox.agent

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 小岱的身体：走到哪、歪多少、压扁多少，以及此刻该摆的姿势（[stance]）。
 *
 * 位移、摇晃、压扁对所有角色都一样，统一在这里做；角色只负责画自己的表情和手脚。
 * 站在底栏上、扒在子页边上用的都是它，别的地方（如督学页）要放一只小岱，也拿一份就行：
 * 把 [stance] 交给画小岱的组件，外层挂 [walkX] 和 [pose]，需要它摆某个姿势时设 [cue]。
 */
@Stable
class PidaiMotion {
    private val walk = Animatable(0f)
    private val sway = Animatable(0f)
    private val flat = Animatable(0f)

    /** 正在踱步的方向：-1 往左、1 往右、0 没在走。 */
    private var heading by mutableFloatStateOf(0f)

    /** 正被拎着。 */
    var held by mutableStateOf(false)
        private set

    /** 扒在哪一边探头：-1 左边、1 右边、0 没有扒着。 */
    var edge by mutableFloatStateOf(0f)

    /** 外面指定的姿势，排在被拎起之后、踱步和探头之前；null = 不指定。 */
    var cue: PidaiBeat? by mutableStateOf(null)

    /** 此刻的姿势；null = 没有特别的姿势，照常待命。 */
    val stance: PidaiBeat?
        get() = when {
            held -> PidaiBeat.STRUGGLE
            cue != null -> cue
            heading != 0f -> PidaiBeat.WALK
            edge != 0f -> PidaiBeat.PEEK
            else -> null
        }

    /** 这个姿势自己看向哪边：踱步看前面，扒在边上看页面里侧。 */
    val aim: Offset?
        get() = when {
            held -> null
            heading != 0f -> Offset(heading * 0.8f, 0f)
            edge != 0f -> Offset(-edge * 0.7f, 0f)
            else -> null
        }

    /** 离开原位多远（像素），在布局阶段读。 */
    val walkX: Float get() = walk.value

    /** 往左踱 [reach] 像素，站一会儿，再走回原位。系统关了动画时不走。 */
    suspend fun stroll(reach: Float, pxPerSecond: Float) {
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return
        try {
            walkTo(-reach, pxPerSecond)
            heading = 0f
            delay(PAUSE_MS)
            walkTo(0f, pxPerSecond)
        } finally {
            heading = 0f
        }
    }

    private suspend fun walkTo(x: Float, pxPerSecond: Float) {
        val distance = x - walk.value
        if (abs(distance) < 1f) return
        heading = if (distance < 0f) -1f else 1f
        walk.animateTo(x, tween((abs(distance) / pxPerSecond * 1000).toInt(), easing = LinearEasing))
    }

    /** 走到半路有事：直接回原位。 */
    suspend fun comeHome() {
        if (walk.value != 0f) walk.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 400f))
    }

    fun grab() {
        held = true
    }

    /** 拖动时身子往后甩，手停了再荡回来：[dx] 是这一下横向挪了多少 dp。连着调用时后一次接管前一次。 */
    suspend fun swing(dx: Float) {
        sway.animateTo((dx * 2.4f).coerceIn(-MAX_SWAY, MAX_SWAY), tween(90))
        sway.animateTo(0f, spring(dampingRatio = 0.3f, stiffness = 140f))
    }

    /** 松手：不挣扎了，身子荡回来。 */
    suspend fun release() {
        held = false
        sway.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 200f))
    }

    /** 落地：压扁一下再弹回来。 */
    suspend fun land() = coroutineScope {
        launch { sway.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 300f)) }
        flat.animateTo(0.3f, tween(70, easing = FastOutSlowInEasing))
        flat.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 380f))
    }

    /**
     * 把摇晃和压扁画出来，在图层阶段读。[feet] 是脚底在画布里的高度（0..1），落地以脚底为支点；
     * 被拎着时以头顶为支点荡。[lean] 是额外歪多少度（扒在边上时身子往里探）。
     */
    fun GraphicsLayerScope.pose(feet: Float, lean: Float = 0f) {
        transformOrigin = TransformOrigin(0.5f, if (held) 0.12f else feet)
        rotationZ = sway.value + lean
        val f = flat.value
        scaleX = 1f + 0.6f * f
        scaleY = 1f - f
    }

    private companion object {
        const val PAUSE_MS = 900L
        const val MAX_SWAY = 28f
    }
}
