package com.xjtu.toolbox.ui.glass.coui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope

/** 原厂先分配自然宽度，再对超出均值的项目做水位分配；宽度不足时保留短标签。 */
internal fun segmentWidths(natural: List<Float>, available: Int): List<Int> {
    val order = natural.indices.sortedBy { natural[it] }
    val result = MutableList(natural.size) { 0f }
    val mean = available.toFloat() / natural.size
    var remaining = available.toFloat()
    var limit = mean
    var index = 0
    var last = -1
    while (index < order.size) {
        val item = order[index]
        if (natural[item] < limit) {
            result[item] = natural[item]
            remaining -= natural[item]
            index++
        } else if (last == index) {
            while (index < order.size) result[order[index++]] = limit
            remaining = 0f
            break
        } else {
            limit = remaining / (order.size - index)
            last = index
        }
    }
    if (last != -1 && remaining > 0f && order.size > 1) {
        order.dropLast(1).forEach { result[it] += remaining / (order.size - 1) }
    }
    // Compose 子项按整数像素测量，累计边界取整让末项恰好结束于内容区边缘。
    var position = 0.0
    var start = 0
    return result.mapIndexed { index, width ->
        position += if (last == -1) mean else width
        val end = if (index == result.lastIndex) available else position.roundToInt().coerceIn(start, available)
        val measuredWidth = end - start
        start = end
        measuredWidth
    }
}

internal data class SegmentGeometry(
    val width: Float, val height: Float, val padding: Float,
    val widths: List<Int>, val rtl: Boolean, val small: Boolean,
) {
    private val starts = widths.runningFold(padding) { start, width -> start + width }
    val indicatorHeight get() = (height - padding * 2f).coerceAtLeast(0f)
    fun center(index: Int): Float {
        val logical = starts[index] + widths[index] / 2f
        return if (rtl) width - logical else logical
    }
    /** 滑块中心在 [x] 时该多宽：两格之间按离各自中心的远近渐变。 */
    fun widthAt(x: Float): Float {
        val order = widths.indices.sortedBy { center(it) }
        val after = order.indexOfFirst { center(it) >= x }
        if (after <= 0) return widths[if (after < 0) order.last() else order.first()].toFloat()
        val left = order[after - 1]
        val right = order[after]
        val t = (x - center(left)) / (center(right) - center(left)).coerceAtLeast(1f)
        return widths[left] + (widths[right] - widths[left]) * t
    }
    fun hit(x: Float, inset: Float = 0f): Int? {
        val logical = if (rtl) width - x else x
        return widths.indices.firstOrNull { logical >= starts[it] + inset && logical < starts[it + 1] - inset }
    }
}

internal class SegmentSelectionSession(selected: Int) {
    var allowLight = true
    var touching by mutableStateOf(false)
        private set
    var preview by mutableIntStateOf(selected)
        private set
    private var emitted = selected

    fun sync(selected: Int) { if (!touching) preview = selected }
    fun begin(selected: Int) { touching = true; preview = selected; emitted = selected }
    fun select(index: Int, onRelease: Boolean, submit: (Int) -> Unit) {
        preview = index
        if (!onRelease && index != emitted) { emitted = index; submit(index) }
    }
    fun finish(cancelled: Boolean, selected: Int, onRelease: Boolean, submit: (Int) -> Unit) {
        if (!touching) return
        if (!cancelled && onRelease && preview != selected) submit(preview)
        if (cancelled) preview = selected
        touching = false
    }
}

internal class CouiSegmentMotion(scope: CoroutineScope) {
    private var disposed = false
    private val position = CouiSpring(scope, 0f)
    private val width = CouiSpring(scope, 0f)
    private val height = CouiSpring(scope, 0f)
    private val rubber = CouiSpring(scope, 0f)
    private var geometry: SegmentGeometry? = null
    private var widthLimit = Float.MAX_VALUE
    // 拖着滑块时：从哪儿起拖、此刻该在哪；这期间选中项变了也不抢着跳过去
    private var dragFrom = 0f
    private var following = false
    private var settled = -1
    val indicatorWidth get() = width.value.coerceIn(0f, widthLimit)

    fun select(index: Int, next: SegmentGeometry, density: Float) {
        if (disposed || geometry == next && (following || index == settled)) return
        following = false
        settled = -1
        if (geometry != next) {
            geometry = next
            widthLimit = Float.MAX_VALUE
            position.setBounds(-Float.MAX_VALUE, Float.MAX_VALUE)
            width.setBounds(-Float.MAX_VALUE, Float.MAX_VALUE)
            height.setBounds(-Float.MAX_VALUE, Float.MAX_VALUE)
            position.snapTo(next.center(index))
            width.snapTo(next.widths[index].toFloat())
            height.snapTo(next.indicatorHeight)
            rubber.snapTo(0f)
            return
        }
        val targetWidth = next.widths[index].toFloat()
        val growing = targetWidth > width.value
        widthLimit = if (growing) targetWidth + (if (next.small) 5f else 7f) * density else Float.MAX_VALUE
        val minimumCenter = min(next.center(0), next.center(next.widths.lastIndex))
        val maximumCenter = max(next.center(0), next.center(next.widths.lastIndex))
        val transferRubber = rubber.value != 0f
        val positionVelocity = position.velocity
        if (transferRubber) {
            // 原厂两路动画共用 mIndicatorCenterX；切项从当前可见中心接续。
            position.snapTo((position.value.coerceIn(minimumCenter, maximumCenter) + rubber.value)
                .coerceIn(minimumCenter, maximumCenter))
        }
        rubber.snapTo(0f)
        position.setBounds(minimumCenter, maximumCenter)
        width.setBounds(0f, widthLimit)
        height.setBounds(next.indicatorHeight * .9f, Float.MAX_VALUE)
        position.animateTo(next.center(index), .4f,
            if (growing && next.small) dynamic(width.value, targetWidth, .1f, .03f, 1f) else .1f,
            velocity = if (transferRubber) positionVelocity else null)
        width.animateTo(targetWidth, dynamic(width.value, targetWidth, .6f, .4f, 2f),
            if (growing) .5f else dynamic(width.value, targetWidth, .5f, .1f, 2f), velocity = 1000f)
        height.animateTo(next.indicatorHeight, .6f, .5f, velocity = -500f)
    }

    fun rect(geometry: SegmentGeometry, scale: Float): Rect {
        val first = geometry.center(0)
        val last = geometry.center(geometry.widths.lastIndex)
        val center = position.value.coerceIn(min(first, last), max(first, last)) + rubber.value
        val halfWidth = indicatorWidth * scale / 2f
        val halfHeight = height.value.coerceAtLeast(geometry.indicatorHeight * .9f) * scale / 2f
        return Rect((center - halfWidth).coerceAtLeast(geometry.padding), geometry.height / 2f - halfHeight,
            (center + halfWidth).coerceAtMost(geometry.width - geometry.padding), geometry.height / 2f + halfHeight)
    }

    /** 按下时记住滑块此刻的位置：再次按住还在动的滑块，从看得见的地方接着拖。 */
    fun beginDrag() {
        if (disposed) return
        dragFrom = position.value + rubber.value
    }

    /**
     * 滑块跟着手指走，慢半拍、不过头；宽度随所在的两格渐变。拉过两头越拉越难，最多 [limit]。
     * 返回滑块该在的中心，调用方据此判断到了哪一格。
     */
    fun follow(delta: Float, limit: Float): Float {
        val now = geometry ?: return dragFrom
        if (disposed) return dragFrom
        if (!following) {
            following = true
            settled = -1
            widthLimit = Float.MAX_VALUE
            position.setBounds(-Float.MAX_VALUE, Float.MAX_VALUE)
            width.setBounds(0f, Float.MAX_VALUE)
        }
        val low = min(now.center(0), now.center(now.widths.lastIndex))
        val high = max(now.center(0), now.center(now.widths.lastIndex))
        val wanted = dragFrom + delta
        val target = wanted.coerceIn(low, high)
        val beyond = wanted - target
        position.animateTo(target, FOLLOW_RESPONSE, 0f)
        width.animateTo(now.widthAt(target), FOLLOW_RESPONSE, 0f)
        rubber.animateTo(sign(beyond) * limit * (1f - 1f / (abs(beyond) * .3f / limit + 1f)), FOLLOW_RESPONSE, 0f)
        return target
    }

    /** 松手：滑到 [index] 那一格停下。没拖过时什么都不做，点选的动画归 [select]。 */
    fun settle(index: Int) {
        val now = geometry ?: return
        if (disposed || !following) return
        following = false
        settled = index
        position.animateTo(now.center(index), .32f, 0f)
        width.animateTo(now.widths[index].toFloat(), .32f, 0f)
        rubber.animateTo(0f, .32f, 0f)
    }

    fun dispose() {
        disposed = true
        listOf(position, width, height, rubber).forEach { it.cancelComplete() }
    }

    private fun dynamic(from: Float, to: Float, normal: Float, minimum: Float, exponent: Float): Float =
        if (from <= 0f || to <= 0f) normal else
            (normal - (normal - minimum) * (abs(from - to) / max(from, to)).pow(exponent)).coerceIn(0f, 1f)

    private companion object {
        /** 跟手的滞后（秒）：再小就是贴着手指，再大就拖沓。 */
        const val FOLLOW_RESPONSE = .16f
    }
}
