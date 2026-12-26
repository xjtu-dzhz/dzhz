/*
 * 几何与手感参数参考 NEORUAA/Glasmio（Apache-2.0）的 IosSheetLayout / IosSheetMotion，按同窗口覆盖层重写。
 */
package com.xjtu.toolbox.ui.overlay

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/** 圆角底部面板停在哪几档（px，都是面板露出的高度）。[medium] 为 null 表示内容不高，只有一档。 */
internal data class RoundSheetDetents(
    val large: Float,
    val medium: Float?,
    val reachesTop: Boolean,
    /** 最高一档上面还空着多少：往上拉过头时整块最多能走这么远。铺满时为 0。 */
    val headroom: Float = 0f,
) {
    val lowest: Float get() = medium ?: large
}

/** 某一刻面板画在哪（px，容器坐标）。[scale] 是整块等比缩放，[naturalHeight] 是缩放前露出的高度。 */
internal data class RoundSheetFrame(
    val left: Float,
    val top: Float,
    val scale: Float,
    val naturalHeight: Float,
    val inset: Float,
)

/**
 * 手指和面板之间的阻力：面板在哪只看手指拖了多远，不看多快，所以快慢都一样跟手。
 * 两档之间一比一；能收起的往下只沉一点点；往上拉过头、拖不走的往下，越拉越难。
 */
internal class RoundSheetPull(private val detents: RoundSheetDetents, private val dismissible: Boolean, extent: Float) {
    /** 往上最多抬多高：上面没那么多空就到顶为止。 */
    val above = min(extent, detents.headroom)
    private val below = extent

    /** 手指要它到 [raw]，面板该在哪。 */
    fun resist(raw: Float): Float {
        val base = raw.coerceIn(detents.lowest, detents.large)
        val excess = raw - base
        return base + when {
            excess > 0f -> RoundSheetGeometry.rubber(excess, above)
            dismissible -> excess * SINK_SHARE
            else -> RoundSheetGeometry.rubber(excess, below)
        }
    }

    /** [resist] 反过来。 */
    fun unresist(rise: Float): Float {
        val base = rise.coerceIn(detents.lowest, detents.large)
        val shown = rise - base
        return base + when {
            shown > 0f -> RoundSheetGeometry.unrubber(shown, above)
            dismissible -> shown / SINK_SHARE
            else -> -RoundSheetGeometry.unrubber(-shown, below)
        }
    }

    /** 在 [raw] 这里，手指走一步面板走几成：松手时手指的速度乘上它，就是面板自己的速度。 */
    fun give(raw: Float): Float = when {
        raw > detents.large -> RoundSheetGeometry.rubberGive(raw - detents.large, above)
        raw >= detents.lowest -> 1f
        dismissible -> SINK_SHARE
        else -> RoundSheetGeometry.rubberGive(detents.lowest - raw, below)
    }

    private companion object {
        const val SINK_SHARE = 0.94f
    }
}

internal object RoundSheetGeometry {
    /** 没拉满时四周留的边。 */
    const val INSET_DP = 8f
    private const val MEDIUM_RATIO = 0.56f

    /** 刚拉过头时手指走一步面板走几成。小一些，快速一抬面板也不会跟着猛窜。 */
    private const val RUBBER = 0.32f

    /** 甩动低于这个速度不算甩，高于 [FAST_DP] 时收尾带一点回弹。 */
    private const val MIN_FLING_DP = 250f
    const val FAST_DP = 1000f

    /** 松手后按这个减速率估计会滑到哪，再吸到最近的一档。 */
    private const val PROJECT_SECONDS = 0.099f

    /**
     * @param content 内容的自然高度 @param available 容器底到状态栏下沿的高度。
     * 内容超过大半屏的先停在中档，往上拉才到顶。
     */
    fun detents(content: Float, available: Float, halfFirst: Boolean = true): RoundSheetDetents {
        val large = min(content, available).coerceAtLeast(1f)
        val medium = (available * MEDIUM_RATIO).takeIf { halfFirst && large > available * 0.72f }
        return RoundSheetDetents(large, medium, reachesTop = large >= available - 1f, headroom = (available - large).coerceAtLeast(0f))
    }

    /**
     * [rise] 是面板露出的高度，0 = 完全收在底下。低于最低一档时整块往下走、大小不变；
     * 中档往上拉时边距跟着收掉，到顶时贴满左右和底边。拉过最高一档后大小不变，整块往上走。
     */
    fun frame(rise: Float, detents: RoundSheetDetents, bottom: Float, left: Float, width: Float, density: Float): RoundSheetFrame {
        val lowest = detents.lowest
        val expansion = when {
            !detents.reachesTop -> 0f
            detents.large - lowest <= 1f -> 1f
            else -> ((rise - lowest) / (detents.large - lowest)).coerceIn(0f, 1f)
        }
        val inset = INSET_DP * density * (1f - expansion)
        val scale = max(0.01f, (width - inset * 2f) / width)
        val natural = rise.coerceIn(lowest, detents.large)
        val lifted = max(0f, rise - detents.large)
        return RoundSheetFrame(
            left = left + inset,
            // 往下收时连同底边距一起走出屏幕，不会剩一条边
            top = bottom - inset - natural * scale + max(0f, lowest - rise) * (1f + inset / lowest) - lifted,
            scale = scale,
            naturalHeight = natural,
            inset = inset,
        )
    }

    /** 拉过头的阻尼：越拉越难，最多拉出 [extent]。 */
    fun rubber(excess: Float, extent: Float): Float =
        if (excess == 0f || extent <= 0f) 0f
        else sign(excess) * extent * (1f - 1f / (abs(excess) / extent * RUBBER + 1f))

    /** [rubber] 反过来：已经拉出 [shown]，手指相当于走了多远。 */
    fun unrubber(shown: Float, extent: Float): Float {
        if (shown <= 0f || extent <= 0f) return 0f
        val f = (shown / extent).coerceAtMost(0.99f)
        return extent * f / ((1f - f) * RUBBER)
    }

    /** [rubber] 在 [excess] 处的斜率。 */
    fun rubberGive(excess: Float, extent: Float): Float {
        if (extent <= 0f) return 0f
        val k = excess / extent * RUBBER + 1f
        return RUBBER / (k * k)
    }

    /** 往下拖过这么多就收起，矮面板按自己的高度算；甩得比 [DISMISS_FLING_DP] 快也收起。和 MIUIX 底部弹窗一样。 */
    private const val DISMISS_DP = 150f
    private const val DISMISS_SHARE = 0.4f
    private const val DISMISS_FLING_DP = 800f

    /**
     * 松手后停在哪一档；返回 0 表示收起。[from] 是这次拖动前停着的那一档，[velocity] 往上为正。
     * 不管停在哪一档，往下拖够了就直接收起，不先落到中档。
     */
    fun settle(
        rise: Float, velocity: Float, from: Float, detents: RoundSheetDetents, dismissible: Boolean, density: Float,
    ): Float {
        val quick = DISMISS_FLING_DP * density
        if (rise < from) {
            val far = from - rise > min(DISMISS_DP * density, from * DISMISS_SHARE)
            if (dismissible && (velocity < -quick || far && velocity < quick)) return 0f
            return from
        }
        val fling = if (abs(velocity) < MIN_FLING_DP * density) 0f else velocity
        val stops = listOfNotNull(detents.medium, detents.large)
        fun nearest(at: Float) = stops.indices.minBy { abs(stops[it] - at) }
        val now = nearest(rise)
        val then = nearest(rise + fling * PROJECT_SECONDS)
        // 甩得够快但估出来还是原地那一档：往甩的方向走一档
        if (abs(velocity) >= FAST_DP * density && now == then && (stops[now] - rise) * velocity <= 0f) {
            return stops[(now + if (velocity > 0f) 1 else -1).coerceIn(stops.indices)]
        }
        return stops[then]
    }

    /** 底部圆角：和屏幕自己的圆角同心，贴得越近越接近屏幕圆角；读不到屏幕圆角时用 [fallback]。 */
    fun bottomCorner(screenCorner: Float, inset: Float, fallback: Float): Float =
        if (screenCorner <= 0f) fallback else max(fallback, screenCorner - inset)
}
