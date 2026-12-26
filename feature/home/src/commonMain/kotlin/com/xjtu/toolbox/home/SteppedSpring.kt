package com.xjtu.toolbox.home

import androidx.compose.runtime.withFrameNanos
import com.xjtu.toolbox.nav.SystemMotion
import kotlin.math.PI
import kotlin.math.abs

/**
 * 自己按帧走的弹簧，首页要的两种 [androidx.compose.animation.core.Animatable] 都给不了：
 * 主线程卡住时原地等、恢复后接着走（按真实时间走的会在卡顿里走完大半程）；目标每帧都在变时速度接得顺。
 */
internal class SteppedSpring(var value: Float, var speed: Float = 0f) {
    /** 走 [seconds] 秒，分成小步算，一帧再长也不会发散。 */
    fun step(seconds: Float, target: Float, response: Float, damping: Float) {
        val omega = (2 * PI / response).toFloat()
        var left = seconds
        while (left > 0f) {
            val dt = minOf(left, 0.004f)
            speed += (omega * omega * (target - value) - 2f * damping * omega * speed) * dt
            value += speed * dt
            left -= dt
        }
    }

    /** 走到 [target] 停下。每帧把值交给 [onFrame]，它返回 false 就半路放手。 */
    suspend fun runTo(target: Float, response: Float, damping: Float, onFrame: suspend (Float) -> Boolean) {
        // 第一帧就要动：还没有上一帧的时间可比，先按半帧算
        var last = -1L
        while (abs(value - target) > 0.001f || abs(speed) > 0.02f) {
            val now = withFrameNanos { it }
            step(SystemMotion.scaled(if (last < 0L) 0.008f else ((now - last) / 1e9f).coerceIn(0f, FRAME_CAP)), target, response, damping)
            last = now
            if (!onFrame(value)) return
        }
        value = target
        speed = 0f
        onFrame(target)
    }

    private companion object {
        /** 一帧最多走这么久（秒）。只为吃掉偶发的长卡顿；定得太小，帧率一低整段就成了慢动作。 */
        const val FRAME_CAP = 0.064f
    }
}
