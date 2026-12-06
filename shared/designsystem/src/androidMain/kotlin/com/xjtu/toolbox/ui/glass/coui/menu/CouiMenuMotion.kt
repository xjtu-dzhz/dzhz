package com.xjtu.toolbox.ui.glass.coui.menu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.copy
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.round
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.PopupPositionProvider
import com.xjtu.toolbox.ui.components.IconMenuMorph
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** [morph]：按钮本身变成菜单（[CouiMenuPlacement.FromElement]），否则是原厂的从锚点弹出。 */
@Composable
internal fun rememberCouiMenuMotion(expanded: Boolean, morph: Boolean = false): CouiMenuMotion {
    val inspecting = LocalInspectionMode.current
    val motion = remember(inspecting, morph) { CouiMenuMotion(inspecting, morph) }
    LaunchedEffect(expanded, motion) {
        if (!expanded && !motion.visible) return@LaunchedEffect
        if (expanded) {
            motion.visible = true
            if (motion.morph) motion.prepareMorphOpen()
            // Popup 完成定位后才开始, 避免首帧从错误的锚点跳入。
            snapshotFlow { motion.positioned }.first { it }
            // 弹层是新窗口，头一回打开还要现编着色器，上屏会晚好几帧：等起点那一帧（正好盖住按钮）
            // 真画出来再藏按钮、开始计时，否则按钮先没了、和迟到的弹层交替闪，开头那段也被跳过
            if (motion.morph) {
                var waited = 0
                while (!motion.morphDrawn && waited < 6) {
                    withFrameNanos { }
                    waited++
                }
                if (motion.morphDrawn) repeat(2) { withFrameNanos { } }
            }
        }
        motion.animateTo(expanded)
        if (!expanded) {
            motion.visible = false
            motion.path = null
            motion.morphBounds = null
            motion.morphDrawn = false
        }
    }
    return motion
}

internal class CouiMenuMotion(private val inspecting: Boolean, val morph: Boolean = false) {
    var visible by mutableStateOf(false)
    var path by mutableStateOf<CouiMenuMotionPath?>(null)

    /** 按钮变形的起止矩形，定位时写入。 */
    var morphBounds by mutableStateOf<CouiMenuMorphBounds?>(null)

    /** 弹层已经把变形起点画出来了。 */
    var morphDrawn = false

    /** 菜单正替按钮画着它：真按钮这段时间藏起来。 */
    var coversElement by mutableStateOf(false)
        private set

    private var pathProgress by mutableStateOf(AnimationState(0f))
    private var scaleProgress by mutableStateOf(AnimationState(0f))
    private var opacityProgress by mutableStateOf(AnimationState(0f))
    private var closing = false

    private val morphProgress = Animatable(0f)
    private val closeProgress = Animatable(0f)
    // 收起落回按钮后：真按钮先回来，面板在它上面淡出
    private val morphHandoff = Animatable(1f)
    private var morphClosing by mutableStateOf(false)
    // 开始收起那一刻面板的样子：收起从这里出发，展开途中收起也接得上
    private var closeFrom: CouiMenuMorphFrame? = null

    val positioned: Boolean
        get() = if (morph) morphBounds != null else path != null

    /** 按钮变形的这一帧；完全展开后为 null，照常绘制。 */
    val morphFrame: CouiMenuMorphFrame?
        get() {
            val bounds = morphBounds ?: return null
            if (inspecting) return null
            val from = closeFrom
            if (morphClosing && from != null) {
                return CouiMenuMorphFrame.closing(closeProgress.value, from, bounds, morphHandoff.value)
            }
            val p = morphProgress.value
            if (p >= 1f) return null
            return CouiMenuMorphFrame.opening(p, bounds, morphHandoff.value)
        }

    val frame: CouiMenuMotionFrame
        get() = when {
            inspecting -> CouiMenuMotionFrame(Offset.Zero, 1f, 1f)
            morph -> morphFrame?.motionFrame ?: CouiMenuMotionFrame(Offset.Zero, 1f, if (morphBounds == null) 0f else 1f)
            else -> CouiMenuMotionFrame(
                translation = path?.position(pathProgress.value) ?: Offset.Zero,
                scale = scaleProgress.value.coerceAtLeast(0f),
                alpha = opacityProgress.value.coerceIn(0f, 1f),
            )
        }

    suspend fun animateTo(expanded: Boolean) {
        if (inspecting) return
        if (morph) return animateMorph(expanded)
        val fromScratch = expanded && closing &&
            scaleProgress.value >= 0.6f && opacityProgress.value <= 0.15f
        closing = !expanded
        // COUI 取消旧弹簧后以零初速重建; 特定收起状态下重开才将三个通道一并归零。
        pathProgress = AnimationState(if (fromScratch) 0f else pathProgress.value)
        scaleProgress = AnimationState(if (fromScratch) 0f else scaleProgress.value)
        opacityProgress = AnimationState(if (fromScratch) 0f else opacityProgress.value)
        val target = if (expanded) 1f else 0f
        coroutineScope {
            launch {
                pathProgress = pathProgress.animateMenuSpring(
                    target, if (expanded) OpenPathSpring else ClosePathSpring,
                )
            }
            launch {
                scaleProgress = scaleProgress.animateMenuSpring(
                    target, if (expanded) CouiMenuOpenScaleSpring else CloseScaleSpring,
                )
            }
            launch {
                opacityProgress = opacityProgress.animateMenuSpring(
                    target, if (expanded) CouiMenuOpenOpacitySpring else CloseOpacitySpring,
                )
            }
        }
    }

    /** 打开前先让面板以不透明的起点出现，盖住按钮之后才藏按钮。 */
    suspend fun prepareMorphOpen() {
        val now = morphFrame
        val bounds = morphBounds
        if (morphClosing && now != null && bounds != null) {
            // 收起途中又打开：从宽度差不多的那一点接着展开
            val span = (bounds.target.width - bounds.start.width).coerceAtLeast(1f)
            val width = ((now.rect.width - bounds.start.width) / span).coerceIn(0f, 1f)
            morphProgress.snapTo((0..100).map { it / 100f }.minBy { abs(IconMenuMorph.width(it) - width) })
        }
        morphClosing = false
        morphHandoff.snapTo(1f)
    }

    private suspend fun animateMorph(expanded: Boolean) {
        if (expanded) {
            coversElement = true
            morphProgress.animateTo(1f, tween(IconMenuMorph.OPEN_MS, easing = LinearEasing))
        } else {
            closeFrom = morphFrame ?: morphBounds?.let { CouiMenuMorphFrame.opening(1f, it, 1f) }
            closeProgress.snapTo(0f)
            morphClosing = true
            coroutineScope {
                launch { closeProgress.animateTo(1f, MorphCloseSpring) }
                // 圆快落回按钮时就把真按钮垫回去，面板在它上面慢慢化开、和余下的回弹一起走完。
                // 等停稳再淡的话，最后几帧是一块白面板突然变成半透明的玻璃按钮
                snapshotFlow { closeProgress.value >= MorphHandoffAt }.first { it }
                coversElement = false
                morphHandoff.animateTo(0f, tween(MorphHandoffMs, easing = LinearEasing))
            }
            morphProgress.snapTo(0f)
        }
    }
}

internal data class CouiMenuMotionFrame(
    val translation: Offset,
    val scale: Float,
    val alpha: Float,
    /** 纵向缩放；只有按钮变形时和 [scale] 不同。 */
    val scaleY: Float = scale,
)

/** 按钮变形的起止：按钮的可见轮廓、菜单的最终位置，都在弹层坐标里。 */
internal data class CouiMenuMorphBounds(val start: Rect, val target: Rect)

/**
 * 按钮变形的一帧。面板仍排在最终位置，由图层绕中心缩放、平移到此刻的矩形 [rect]，
 * 再裁掉多出来的下半截：内容等比缩放、外框裁切。
 */
internal class CouiMenuMorphFrame(
    val rect: Rect,
    bounds: CouiMenuMorphBounds,
    /** 尺寸展开的进度：圆角和投影跟着它从按钮过渡到菜单。 */
    val sizeProgress: Float,
    val contentAlpha: Float,
    /** 内容模糊占 [IconMenuMorph.CONTENT_BLUR] 的比例。 */
    val contentBlur: Float,
    val iconAlpha: Float,
    /** 整块面板的透明度：落回按钮后交接时淡出。 */
    val alpha: Float,
    /** 圆角往短边一半靠的程度：收起时面板收成一团。 */
    private val roundness: Float = 0f,
) {
    val scaleX: Float
    val scaleY: Float
    val translation: Offset
    private val startRadius = bounds.start.minDimension / 2f

    init {
        val target = bounds.target
        scaleX = rect.width / target.width.coerceAtLeast(1f)
        // 菜单比此刻的面板扁时纵向拉一点，起点才是那颗圆；两向很快趋同，内容显出来时已基本等比
        scaleY = max(scaleX, rect.height / target.height.coerceAtLeast(1f))
        translation = Offset(
            rect.left - (target.center.x - target.width * scaleX / 2f),
            rect.top - (target.center.y - target.height * scaleY / 2f),
        )
    }

    val motionFrame: CouiMenuMotionFrame
        get() = CouiMenuMotionFrame(translation, scaleX, alpha, scaleY)

    /** 此刻的圆角（屏幕像素）：从按钮的半径过渡到菜单的 [end]。 */
    fun radius(end: Float): Float =
        lerp(lerp(startRadius, end, sizeProgress), rect.minDimension / 2f, roundness).coerceAtMost(rect.minDimension / 2f)

    companion object {
        /** 展开：p 是时间进度。 */
        fun opening(p: Float, bounds: CouiMenuMorphBounds, alpha: Float) = CouiMenuMorphFrame(
            IconMenuMorph.rect(p, bounds.start, bounds.target), bounds, IconMenuMorph.height(p).coerceIn(0f, 1f),
            IconMenuMorph.contentAlpha(p), IconMenuMorph.contentBlur(p), IconMenuMorph.iconAlpha(p), alpha,
        )

        /** 收起：从 [from] 收成一团再滑回按钮，q 由弹簧推着走、略冲过 1 再回来。 */
        fun closing(q: Float, from: CouiMenuMorphFrame, bounds: CouiMenuMorphBounds, alpha: Float): CouiMenuMorphFrame {
            val round = IconMenuMorph.closeRoundness(q)
            return CouiMenuMorphFrame(
                IconMenuMorph.closeRect(q, from.rect, bounds.start), bounds, from.sizeProgress * (1f - round),
                min(from.contentAlpha, IconMenuMorph.closeContentAlpha(q)),
                max(from.contentBlur, IconMenuMorph.closeContentBlur(q)),
                max(from.iconAlpha, IconMenuMorph.closeIconAlpha(q)), alpha, round,
            )
        }
    }
}

private const val MorphHandoffMs = 360
private const val MorphHandoffAt = 0.95f

// 收起：起步平缓、减速落回按钮，临界阻尼不冲过头。面板快到位时就开始淡出、换回真按钮，
// 真按钮是不动的：面板要是还带着回弹，淡完那一刻看着就是从冲过头的位置硬切回原位
private val MorphCloseSpring = spring(dampingRatio = 1f, stiffness = 60f, visibilityThreshold = 0.002f)

/** 保留 Material 的横向与普通锚点定位; 触点菜单纵向只按可见窗口避让。 */
internal class CouiMenuMotionPositionProvider(
    private val delegate: PopupPositionProvider,
    private val motion: CouiMenuMotion,
    private val anchorPosition: () -> Offset?,
    private val visibleWindowBounds: () -> IntRect?,
    private val touchOffsetY: Int,
    /** [CouiMenuPlacement.FromElement] 用这块元素的窗口矩形定位。 */
    private val elementBounds: () -> IntRect? = { null },
    private val placement: CouiMenuPlacement = CouiMenuPlacement.Touch,
    private val horizontalMarginPx: Int = 0,
    /** 锚点元素可见边缘相对布局边缘的内缩（触控区比可见圆钮大一圈时用）。 */
    private val elementInsetX: Int = 0,
    private val elementInsetY: Int = 0,
) : PopupPositionProvider {
    var menuSize by mutableStateOf<IntSize?>(null)
    var popupOriginInHostWindow by mutableStateOf<IntOffset?>(null)
    var menuPosition by mutableStateOf(IntOffset.Zero)
        private set
    var anchorCenterX by mutableStateOf(0f)
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val contentSize = menuSize ?: return IntOffset.Zero
        val popupOrigin = popupOriginInHostWindow ?: return IntOffset.Zero
        val element = if (placement == CouiMenuPlacement.FromElement) elementBounds() else null
        if (element != null) {
            // 顶边压在元素顶边、靠元素所在那一侧对齐：全程盖住元素，看起来是它自己变成了菜单
            val visible = visibleWindowBounds() ?: IntRect(IntOffset.Zero, windowSize)
            val start = Rect(
                (element.left + elementInsetX).toFloat(), (element.top + elementInsetY).toFloat(),
                (element.right - elementInsetX).toFloat(), (element.bottom - elementInsetY).toFloat(),
            )
            val width = contentSize.width
            val height = contentSize.height
            val minX = visible.left + horizontalMarginPx
            val maxX = (visible.right - horizontalMarginPx - width).coerceAtLeast(minX)
            val minY = visible.top + horizontalMarginPx
            val maxY = (visible.bottom - horizontalMarginPx - height).coerceAtLeast(minY)
            val alignRight = start.center.x > (visible.left + visible.right) / 2f
            val x = (if (alignRight) start.right.toInt() - width else start.left.toInt()).coerceIn(minX, maxX)
            val y = start.top.toInt().coerceIn(minY, maxY)
            val origin = Offset(popupOrigin.x.toFloat(), popupOrigin.y.toFloat())
            motion.morphBounds = CouiMenuMorphBounds(
                start = start.translate(-origin),
                target = Rect(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat()).translate(-origin),
            )
            anchorCenterX = start.center.x - origin.x
            menuPosition = IntOffset(x, y) - popupOrigin
            return IntOffset.Zero
        }
        val touchPosition = anchorPosition()
        val positioningAnchor = touchPosition?.let { IntRect(it.round(), IntSize.Zero) } ?: anchorBounds
        val defaultPosition = delegate.calculatePosition(
            positioningAnchor, windowSize, layoutDirection, contentSize,
        )
        val position = if (touchPosition != null) {
            val visibleBounds = visibleWindowBounds() ?: IntRect(IntOffset.Zero, windowSize)
            val below = positioningAnchor.top + touchOffsetY
            val above = below - contentSize.height
            val maxTop = (visibleBounds.bottom - contentSize.height).coerceAtLeast(visibleBounds.top)
            // Material 的额外纵向留白会让靠近底部的触点失去吸附, 这里直接尝试触点两侧。
            val y = when {
                below >= visibleBounds.top && below + contentSize.height <= visibleBounds.bottom -> below
                above >= visibleBounds.top && above + contentSize.height <= visibleBounds.bottom -> above
                else -> below.coerceIn(visibleBounds.top, maxTop)
            }
            defaultPosition.copy(y = y)
        } else {
            defaultPosition
        }
        val menuCenter = Offset(
            position.x + contentSize.width / 2f,
            position.y + contentSize.height / 2f,
        )
        val anchorX = touchPosition?.x ?: (anchorBounds.left + anchorBounds.right) / 2f
        anchorCenterX = anchorX - popupOrigin.x
        val anchorY = touchPosition?.y ?: if (menuCenter.y > (anchorBounds.top + anchorBounds.bottom) / 2f) {
            anchorBounds.bottom.toFloat()
        } else {
            anchorBounds.top.toFloat()
        }
        motion.path = CouiMenuMotionPath.from(Offset(anchorX, anchorY) - menuCenter)
        menuPosition = position - popupOrigin
        return IntOffset.Zero
    }
}

/** 菜单中心相对最终位置的曲线; 中心缩放等价于 COUI 的锚点缩放加 pivot 补偿。 */
internal data class CouiMenuMotionPath(
    private val start: Offset,
    private val control1: Offset,
    private val control2: Offset,
) {
    fun position(progress: Float): Offset {
        // 不限制到 [0, 1], 保留路径弹簧的轻微回弹。
        val remaining = 1f - progress
        return start * (remaining * remaining * remaining) +
            control1 * (3f * remaining * remaining * progress) +
            control2 * (3f * remaining * progress * progress)
    }

    companion object {
        fun from(start: Offset): CouiMenuMotionPath {
            val delta = -start
            val distance = delta.getDistance()
            if (distance < 1f) return CouiMenuMotionPath(start, start, Offset.Zero)

            // COUI 的重力弧线参数使用物理像素, 不随 density 再放大。
            val distanceWeight = ((distance - 30f) / (400f - 30f)).coerceIn(0f, 1f)
            val directionWeight = min(abs(delta.x), abs(delta.y)) /
                (max(abs(delta.x), abs(delta.y)) + 0.0001f)
            val arc = 130f * distanceWeight * directionWeight
            var normal = Offset(-delta.y / distance, delta.x / distance)
            if (normal.y < 0f) normal = -normal
            if (abs(normal.y) < 0.001f) normal = Offset(0f, 1f)
            val gravity = normal * arc
            return CouiMenuMotionPath(
                start = start,
                control1 = start + delta * 0.35f + gravity,
                control2 = start + delta * 0.65f + gravity,
            )
        }
    }
}

private const val MenuSpringRestThreshold = 0.001f

private suspend fun AnimationState<Float, AnimationVector1D>.animateMenuSpring(
    target: Float,
    spec: SpringSpec<Float>,
): AnimationState<Float, AnimationVector1D> {
    animateTo(target, spec) {
        // COUI 同时等待位移和速度收敛, 不能只按位移提前结束。
        if (abs(value - target) < MenuSpringRestThreshold && abs(velocity) < MenuSpringRestThreshold) {
            cancelAnimation()
        }
    }
    return copy(value = target, velocity = 0f)
}

// response 是弹簧周期参数, 不是动画时长; 统一按单位质量换算为 Compose 刚度。
private fun menuSpring(response: Float, bounce: Float = 0f): SpringSpec<Float> {
    val angularFrequency = (2.0 * PI / response).toFloat()
    return spring(
        dampingRatio = 1f - bounce,
        stiffness = angularFrequency * angularFrequency,
        // 让上面的双阈值先决定收尾, Compose 的时长估算只作为更精细的终点。
        visibilityThreshold = MenuSpringRestThreshold * 0.001f,
    )
}

private val OpenPathSpring = menuSpring(response = 0.29f, bounce = 0.13f)
val CouiMenuOpenScaleSpring = menuSpring(response = 0.40f, bounce = 0.20f)
val CouiMenuOpenOpacitySpring = menuSpring(response = 0.27f)
private val ClosePathSpring = menuSpring(response = 0.26f)
private val CloseScaleSpring = menuSpring(response = 0.21f)
private val CloseOpacitySpring = menuSpring(response = 0.23f)
