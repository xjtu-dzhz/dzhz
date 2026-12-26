package com.xjtu.toolbox.ui.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.ui.motion.responseSpring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 返回手势拖着浮层走：对话框、面板共用。拖动时沿收起的路走 [reach] 那么一截，松手取消弹回；
 * 松手确认后先停在原处，调用方真的关了就由收起接着手势的速度走完（[fold]），没关就弹回（[Answer]）。
 *
 * 浮层把自己的进度乘上 [factor] 画出来就行。
 */
@Stable
internal class PullBack(private val reach: Float = PredictiveBackReach, private val busy: () -> Boolean = { false }) : OverlayBackGesture {
    /** 拖到哪了，0..1。 */
    var amount by mutableFloatStateOf(0f)
        private set

    /** 此刻的进度要乘上几成。 */
    val factor: Float get() = 1f - reach * amount.coerceIn(0f, 1f)

    /** 确认那一刻手势进度每秒的变化量。 */
    private var speed = 0f

    /** 问过调用方几次「关吗」。 */
    private var asked by mutableIntStateOf(0)
    private var scope: CoroutineScope? = null
    private var job: Job? = null

    override fun onStarted() { job?.cancel() }

    override fun onProgress(progress: Float) {
        if (busy()) return
        job?.cancel()
        amount = progress
    }

    override fun onCancelled() = springBack()

    override fun onCommitted(velocity: Float) {
        if (busy()) return
        job?.cancel()
        speed = velocity
        // 紧接着就会调 onBack。两边的状态在同一次重组里生效，那时还开着就是没答应，见 Answer
        asked++
    }

    private fun springBack() {
        job?.cancel()
        speed = 0f
        if (busy() || amount == 0f) return
        job = scope?.launch { animate(amount, 0f, 0f, CancelSpring) { value, _ -> amount = value } }
    }

    /** 放在浮层里，[open] 是调用方此刻要不要它开着。确认返回以后它还开着（不让关、要再问一句），就弹回去，不停在半路。 */
    @Composable
    fun Answer(open: Boolean) {
        scope = rememberCoroutineScope()
        LaunchedEffect(asked) { if (asked > 0 && open) springBack() }
    }

    /**
     * 开始收起：把拖出来的那一截并进 [values]，从此刻的样子接着收。
     * 返回收起该带着的初速（进度每秒，≤ 0），[base] 是确认时那根主进度走到了哪；没拖过是 0。
     */
    suspend fun fold(base: Float, vararg values: Animatable<Float, AnimationVector1D>): Float {
        job?.cancel()
        val carried = -reach * speed * base
        speed = 0f
        if (amount != 0f) {
            val k = factor
            for (value in values) value.snapTo(value.value * k)
            amount = 0f
        }
        return carried
    }

    fun reset() {
        job?.cancel()
        amount = 0f
        speed = 0f
    }
}

private val CancelSpring = responseSpring(damping = 1f, response = 0.3f)

/** 跟手返回最多沿收起的路走多远。 */
internal const val PredictiveBackReach = 0.4f
