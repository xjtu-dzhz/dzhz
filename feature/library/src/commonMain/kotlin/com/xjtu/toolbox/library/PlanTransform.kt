package com.xjtu.toolbox.library

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min

/**
 * 平面图的缩放与平移：屏幕 = 视图坐标 × [scale] + offset。整层图和区域座位图共用这一份。
 *
 * 视图坐标 = 图像像素按 [quarterTurns] 转过 90° 后的坐标（不转时两者相同）：重绘的长图在竖屏上转成纵向。
 * 对外的 [toImage] / [toScreen] / [focusOn] 一律收发图像坐标，[offsetX] / [offsetY] / [scale] 是视图空间的。
 *
 * 进来时和双击复位时框住 [reset] 给的那块（home）；最多能缩到整张图放下或 home 放下（取小的），
 * 最多放大到 home 的 8 倍。平移范围是「整张图 ∪ home」（`clipToHome` 时只有 home），所以区域框超出图片时也拖得到。
 *
 * 视口尺寸变化（横竖屏切换、折叠/展开侧边栏、桌面改窗口大小）走 [updateViewport]：
 * - 之前处于默认全览态（未放大）：重新框住 home 铺满新视口；
 * - 之前已放大查看局部：保持视口中心对准的图像像素与物理缩放比例不变，多出的空间自然向四周展开。
 */
@Stable
internal class PlanTransform {
    var viewport by mutableStateOf(IntSize.Zero)
        private set
    var scale by mutableFloatStateOf(1f)
    var offsetX by mutableFloatStateOf(0f)
    var offsetY by mutableFloatStateOf(0f)
    internal var homeScale = 1f
        private set
    internal var minScale = 1f
        private set
    /** 0 不转；1 顺时针 90°；-1 逆时针 90°。 */
    var quarterTurns by mutableStateOf(0)
        private set

    // 是 state：绘制里 ready 为假就提前返回、读不到 scale/offset，得靠它在 reset / resize 后触发重绘
    private var home by mutableStateOf(Rect.Zero)
    private var homeImage = Rect.Zero
    private var extent = Rect.Zero
    private var clipToHome = false
    private var imageW = 0
    private var imageH = 0
    private var initialized = false
    private var boundKey: Any? = null

    /** 每次视口变化 +1：动画帧据此判断自己是不是已经过期。 */
    private var animationToken = 0

    val zoomedIn: Boolean get() = ready && scale > homeScale * 1.02f
    val maxScale: Float get() = homeScale * 8f
    val atMaxZoom: Boolean get() = scale >= maxScale * 0.98f
    val ready: Boolean get() = viewport.width > 0 && viewport.height > 0 && home.width > 0f && initialized

    /** 当前视口正中心对应的图像原始像素坐标。 */
    val viewCenterInImage: Offset
        get() = if (!ready) homeImage.center else toImage(Offset(viewport.width / 2f, viewport.height / 2f))

    /**
     * 绑定一张平面图：同一张图重复调用不重置视野；只换朝向时保留已放大的视野；换区域（[key] 变化）重置为默认全览。
     */
    fun bind(key: Any, imageW: Int, imageH: Int, home: Rect, quarterTurns: Int = 0, clipToHome: Boolean = false) {
        // 用内容相等而不是引用相等：绑定键是区域码（String），同一区域同一张图重复绑定要保留视野
        val sameMap = boundKey == key && initialized && this.imageW == imageW && this.imageH == imageH &&
            homeImage == home && this.clipToHome == clipToHome
        if (sameMap && this.quarterTurns == quarterTurns) return
        // 转 90° 不改变像素到屏幕的比例：记下视口中心对着的图像点和缩放，换朝向后照原样摆回去
        val keep = if (sameMap && zoomedIn) viewCenterInImage to scale else null
        boundKey = key
        reset(imageW, imageH, home, quarterTurns, clipToHome)
        if (keep == null || !initialized) return
        val (center, s) = keep
        scale = s.coerceIn(minScale, maxScale)
        val v = toView(center)
        offsetX = viewport.width / 2f - v.x * scale
        offsetY = viewport.height / 2f - v.y * scale
        clamp()
    }

    fun reset(imageW: Int, imageH: Int, homeRect: Rect, quarterTurns: Int = 0, clipToHome: Boolean = false) {
        // 真重置了：进行中的聚焦/复位动画的后续帧不能再用旧目标盖掉新区域的视野
        animationToken++
        this.imageW = imageW
        this.imageH = imageH
        this.quarterTurns = quarterTurns
        this.clipToHome = clipToHome
        homeImage = homeRect
        val home = toView(homeRect)
        this.home = home
        val img = toView(Rect(0f, 0f, imageW.toFloat(), imageH.toFloat()))
        this.extent = if (clipToHome) home else Rect(min(img.left, home.left), min(img.top, home.top), max(img.right, home.right), max(img.bottom, home.bottom))
        if (viewport.width <= 0 || viewport.height <= 0 || home.width <= 0f || home.height <= 0f) {
            initialized = false
            return
        }
        homeScale = min(viewport.width / home.width, viewport.height / home.height)
        minScale = min(homeScale, min(viewport.width / extent.width, viewport.height / extent.height))
        scale = homeScale
        offsetX = viewport.width / 2f - home.center.x * homeScale
        offsetY = viewport.height / 2f - home.center.y * homeScale
        initialized = true
    }

    /**
     * 视口尺寸变化时调用：保持当前视野中心与缩放感，不粗暴重置。
     */
    fun updateViewport(newViewport: IntSize) {
        if (newViewport == viewport) return
        // 视口变了：正在跑的复位/聚焦/双击动画按旧目标算的帧不能再生效，否则会把新拟合比例覆盖掉
        animationToken++
        val oldViewport = viewport
        val wasReady = initialized && oldViewport.width > 0 && oldViewport.height > 0 && home.width > 0f && home.height > 0f
        val wasZoomedIn = wasReady && scale > homeScale * 1.02f
        val prevCenter = if (wasReady) toImage(Offset(oldViewport.width / 2f, oldViewport.height / 2f)) else homeImage.center
        val prevScale = scale

        viewport = newViewport
        if (newViewport.width <= 0 || newViewport.height <= 0 || home.width <= 0f || home.height <= 0f) return

        if (!wasReady) {
            reset(imageW, imageH, homeImage, quarterTurns, clipToHome)
            return
        }
        val center = toView(prevCenter)

        val newHomeScale = min(newViewport.width / home.width, newViewport.height / home.height)
        val newMinScale = min(newHomeScale, min(newViewport.width / extent.width, newViewport.height / extent.height))
        homeScale = newHomeScale
        minScale = newMinScale

        if (!wasZoomedIn) {
            scale = newHomeScale
            offsetX = newViewport.width / 2f - home.center.x * newHomeScale
            offsetY = newViewport.height / 2f - home.center.y * newHomeScale
        } else {
            val targetScale = prevScale.coerceIn(newMinScale, newHomeScale * 8f)
            if (targetScale <= newHomeScale * 1.02f) {
                scale = newHomeScale
                offsetX = newViewport.width / 2f - home.center.x * newHomeScale
                offsetY = newViewport.height / 2f - home.center.y * newHomeScale
            } else {
                scale = targetScale
                offsetX = newViewport.width / 2f - center.x * targetScale
                offsetY = newViewport.height / 2f - center.y * targetScale
                clamp()
            }
        }
    }

    fun toImage(p: Offset) = fromView(Offset((p.x - offsetX) / scale, (p.y - offsetY) / scale))

    fun toScreen(p: Offset) = toView(p).let { Offset(it.x * scale + offsetX, it.y * scale + offsetY) }

    private fun toView(p: Offset) = when (quarterTurns) {
        1 -> Offset(imageH - p.y, p.x)
        -1 -> Offset(p.y, imageW - p.x)
        else -> p
    }

    private fun fromView(v: Offset) = when (quarterTurns) {
        1 -> Offset(v.y, imageH - v.x)
        -1 -> Offset(imageW - v.y, v.x)
        else -> v
    }

    private fun toView(r: Rect): Rect {
        val a = toView(r.topLeft)
        val b = toView(r.bottomRight)
        return Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
    }

    /** 在 `withTransform` 里调用：把之后按图像坐标画的东西摆到屏幕上。 */
    fun applyTo(t: DrawTransform) {
        t.translate(offsetX, offsetY)
        t.scale(scale, scale, pivot = Offset.Zero)
        when (quarterTurns) {
            1 -> { t.translate(imageH.toFloat(), 0f); t.rotate(90f, pivot = Offset.Zero) }
            -1 -> { t.translate(0f, imageW.toFloat()); t.rotate(-90f, pivot = Offset.Zero) }
        }
    }

    fun clamp() {
        if (viewport.width <= 0 || viewport.height <= 0) return
        offsetX = clampAxis(offsetX, extent.left, extent.right, viewport.width, scale)
        offsetY = clampAxis(offsetY, extent.top, extent.bottom, viewport.height, scale)
    }

    private fun clampAxis(offset: Float, lo: Float, hi: Float, view: Int, s: Float): Float {
        val len = (hi - lo) * s
        return if (len <= view) (view - len) / 2f - lo * s
        else offset.coerceIn(view - hi * s, -lo * s)
    }

    /** 以屏幕点 [c] 为中心缩放到 [target]。 */
    fun zoomAround(target: Float, c: Offset) {
        if (!ready) return
        val to = target.coerceIn(minScale, maxScale)
        offsetX = c.x - (c.x - offsetX) * (to / scale)
        offsetY = c.y - (c.y - offsetY) * (to / scale)
        scale = to
        clamp()
    }

    /** 平滑复位到默认全览视野。 */
    suspend fun animateToHome() {
        if (!ready) return
        val toS = homeScale
        val toX = viewport.width / 2f - home.center.x * homeScale
        val toY = viewport.height / 2f - home.center.y * homeScale
        animateTo(toS, toX, toY)
    }

    /** 平滑聚焦到图像上的某个点（例如点击推荐座或收藏座）。 */
    suspend fun focusOn(imagePoint: Offset, minZoomFactor: Float = 2.2f) {
        if (!ready) return
        val v = toView(imagePoint)
        val toS = max(scale, (homeScale * minZoomFactor).coerceAtMost(maxScale))
        val rawX = viewport.width / 2f - v.x * toS
        val rawY = viewport.height / 2f - v.y * toS
        val toX = clampAxis(rawX, extent.left, extent.right, viewport.width, toS)
        val toY = clampAxis(rawY, extent.top, extent.bottom, viewport.height, toS)
        animateTo(toS, toX, toY)
    }

    /** 双击：[startScale]（第一下点按前的缩放）已放大就回到 home，否则在 [c] 处放大。 */
    suspend fun toggleZoom(c: Offset, startScale: Float = scale) {
        if (!ready) return
        val toS: Float
        val toX: Float
        val toY: Float
        if (startScale > homeScale * 1.3f) {
            toS = homeScale
            toX = viewport.width / 2f - home.center.x * homeScale
            toY = viewport.height / 2f - home.center.y * homeScale
        } else {
            toS = (startScale * 2.5f).coerceAtMost(maxScale).coerceAtLeast(scale)
            val rawX = c.x - (c.x - offsetX) * (toS / scale)
            val rawY = c.y - (c.y - offsetY) * (toS / scale)
            toX = clampAxis(rawX, extent.left, extent.right, viewport.width, toS)
            toY = clampAxis(rawY, extent.top, extent.bottom, viewport.height, toS)
        }
        animateTo(toS, toX, toY)
    }

    private suspend fun animateTo(toS: Float, toX: Float, toY: Float) {
        val token = ++animationToken
        val fromS = scale
        val fromX = offsetX
        val fromY = offsetY
        animate(0f, 1f, animationSpec = tween(320, easing = FastOutSlowInEasing)) { v, _ ->
            // 视口在动画期间变过：后面的帧一律不写，视野以 `updateViewport` 算出的为准
            if (token != animationToken) return@animate
            scale = fromS + (toS - fromS) * v
            offsetX = fromX + (toX - fromX) * v
            offsetY = fromY + (toY - fromY) * v
        }
        if (token == animationToken) clamp()
    }
}
