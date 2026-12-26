package com.xjtu.toolbox.ui.glass.coui.menu

import com.xjtu.toolbox.ui.motion.responseSpring
import com.xjtu.toolbox.ui.motion.smooth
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
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.PopupPositionProvider
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import com.xjtu.toolbox.ui.overlay.ElementTransform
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
            // 完成定位后才开始, 避免首帧从错误的锚点跳入。按钮变形时覆盖层和按钮同一个窗口，
            // 定位好了（覆盖层已组合、排好）就能当帧接手，不用再等「弹层真画出来」。
            snapshotFlow { motion.positioned }.first { it }
        }
        motion.animateTo(expanded)
        if (!expanded) {
            motion.visible = false
            motion.path = null
            motion.morphBounds = null
        }
    }
    return motion
}

internal class CouiMenuMotion(private val inspecting: Boolean, val morph: Boolean = false) {
    var visible by mutableStateOf(false)
    var path by mutableStateOf<CouiMenuMotionPath?>(null)

    /** 按钮变形的起止矩形，定位时写入。 */
    var morphBounds by mutableStateOf<CouiMenuMorphBounds?>(null)

    /**
     * 覆盖层正替按钮画着它（按钮变形的「激活」期）。按钮藏起来读它、覆盖层画不画也读它：
     * 两边在同一个窗口、读同一份状态，打开那一帧一个藏一个出，收起落定那一帧一个停一个回来——
     * 整段变形只有这两次硬切，没有交叉淡化，也没有「等一帧」。
     */
    var coversElement by mutableStateOf(false)

    /**
     * 整组收回按钮时带头的那一块：开着子菜单就是子菜单（它在最上面），它聚成一团变回按钮，一级面板用同一组弹簧往同一处收、
     * 一路淡进它身后。null 时就是一级面板自己。从收起开始记住，收完或重新展开到位才放开，中途又点开是原路退回去。
     */
    var lead by mutableStateOf<Rect?>(null)
        private set

    /** 此刻最上面那一块在哪（弹层坐标）；没开子菜单时给 null。收起那一刻读一次。 */
    var frontBounds: () -> Rect? = { null }

    /** 按钮交出来的此刻形变（按压回弹、跟手）：变形起点跟着它，面板长开时影响随之减到零。 */
    var anchorTransform: () -> ElementTransform = { ElementTransform.Identity }

    /**
     * 按钮交出了自己的玻璃外观（见 GlassAnchorSurface）：按钮那一端由覆盖层照它画，菜单面板在那一端完全透明。
     * 没交（实色兜底按钮）时照 MIUIX 的做法：面板随图标交接淡入淡出，按钮那一端只剩图标。
     */
    var hasAnchorSurface by mutableStateOf(false)

    private var pathProgress by mutableStateOf(AnimationState(0f))
    private var scaleProgress by mutableStateOf(AnimationState(0f))
    private var opacityProgress by mutableStateOf(AnimationState(0f))
    private var closing = false

    // 展开：中心先到位，宽、高随后舒展，高比宽慢一点，不是一个矩形整体拉大。
    // 收起：高度先收、宽度跟上，菜单离开按钮那个角、聚成一团水滴，再并进按钮。水滴多大由离按钮多远决定
    // （[blobGrowth]）：路上一直明显比按钮大，贴到跟前才缩到按钮大小、露出按钮的样子，不会有一颗小按钮从远处自己挪回来。
    // 中途任意时刻打断都原生承接当前位置与速度，无拼接跳变。
    private val morphCenter = Animatable(0f)
    private val morphSize = Animatable(0f)
    private val morphHeight = Animatable(0f)

    /** 收拢的目标是水滴（1）还是按钮（0）。单独过渡，展开到一半就收、收到一半又展开时大小不跳。 */
    private val morphGather = Animatable(0f)

    /** 面板收回到按钮大小、换回真按钮的那一刻。参数：此刻离原位还差多少（像素）、这段差距每秒收掉几倍。 */
    var onLanded: (Offset, Float) -> Unit = { _, _ -> }

    /** 正在收起：按钮的样子比展开时露得晚。 */
    private var collapsing by mutableStateOf(false)

    private val morphIconAlpha = Animatable(1f)
    private var morphSettledOpen by mutableStateOf(false)

    val positioned: Boolean
        get() = if (morph) morphBounds != null else path != null

    /** 按钮变形的这一帧，画带头的那一块、按钮的外观和图标用；完全展开并停稳后为 null，照常绘制。 */
    val morphFrame: CouiMenuMorphFrame?
        get() = morphBounds?.let { bounds -> frameTo(lead?.let { bounds.copy(target = it) } ?: bounds) }

    /** 一级面板的这一帧：带头的是子菜单时，它按自己的位置往同一颗按钮收。 */
    val mainMorphFrame: CouiMenuMorphFrame?
        get() = if (lead == null) morphFrame else morphBounds?.let(::frameTo)

    /** 一级面板还剩几成：带头的是子菜单时，刚收拢一点它就淡进子菜单身后。 */
    private val mainLeft: Float
        get() = if (lead == null) 1f else smooth((maxOf(morphSize.value, morphHeight.value, morphCenter.value) - 0.35f) / 0.55f)

    /** 菜单里的字此刻的不透明度、糊了几成。从按钮、从触点长出来都一样：放大时由糊变清，收起时先糊再退。 */
    val contentLook: Pair<Float, Float>
        get() = when {
            inspecting -> 1f to 0f
            morph -> morphFrame?.let { it.contentAlpha to it.contentBlur } ?: (1f to 0f)
            else -> 1f to morphContentBlur(scaleProgress.value)
        }

    private fun frameTo(bounds: CouiMenuMorphBounds): CouiMenuMorphFrame? {
            if (inspecting || morphSettledOpen) return null
            val size = morphSize.value
            // 离按钮还有多远：位置和大小都到了才算到
            val near = maxOf(size, morphHeight.value, morphCenter.value)
            val iconAlpha = if (collapsing) 1f - smooth((near - 0.02f) / 0.1f) else morphIconAlpha.value.coerceIn(0f, 1f)
            // 按钮的形变只在按钮那一端起作用，面板长开时按尺寸进度减到零
            val anchorWeight = (1f - size).coerceIn(0f, 1f)
            return CouiMenuMorphFrame.fromSprings(
                centerProgress = morphCenter.value,
                sizeProgress = size,
                heightProgress = morphHeight.value,
                bounds = bounds,
                contentAlpha = morphContentAlpha(near),
                iconAlpha = iconAlpha,
                alpha = if (hasAnchorSurface) morphPanelAlpha(if (collapsing) near else size) else 1f - iconAlpha,
                anchor = if (anchorWeight > 0f) anchorTransform() else ElementTransform.Identity,
                anchorWeight = anchorWeight,
                collapsing = collapsing,
                gather = morphGather.value,
            )
        }

    val frame: CouiMenuMotionFrame
        get() = when {
            inspecting -> CouiMenuMotionFrame(Offset.Zero, 1f, 1f)
            morph -> mainMorphFrame?.motionFrame?.let { if (lead == null) it else it.copy(alpha = it.alpha * mainLeft) } ?: CouiMenuMotionFrame(Offset.Zero, 1f, if (morphBounds == null) 0f else 1f)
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

    private suspend fun animateMorph(expanded: Boolean) {
        if (expanded) {
            morphSettledOpen = false
            collapsing = false
            // 硬切之一：覆盖层从这一帧起在按钮那一端画按钮（同材质、同投影、同图标），按钮同一帧藏起来
            coversElement = true
            coroutineScope {
                launch { morphGather.animateTo(0f, MorphGatherSpring) }
                launch { morphCenter.animateTo(1f, MorphOpenCenterSpring) }
                launch { morphSize.animateTo(1f, MorphOpenWidthSpring) }
                launch { morphHeight.animateTo(1f, MorphOpenHeightSpring) }
                launch { morphIconAlpha.animateTo(0f, tween(MorphMaterialMs, delayMillis = 0, easing = LinearEasing)) }
            }
            morphSettledOpen = true
            lead = null
        } else {
            if (lead == null) lead = frontBounds()
            morphSettledOpen = false
            collapsing = true
            coroutineScope {
                val springs = listOf(
                    launch { morphGather.animateTo(1f, MorphGatherSpring) },
                    launch { morphHeight.animateTo(0f, MorphCloseHeightSpring) },
                    launch { morphSize.animateTo(0f, MorphCloseWidthSpring) },
                    launch {
                        // 先原地收拢一点、离开那个角，再往按钮走；同时出发的话靠按钮的角一直钉着，只像整块缩进角落
                        snapshotFlow { morphHeight.value }.first { it < MorphLeaveAt }
                        morphCenter.animateTo(0f, MorphCloseCenterSpring)
                    },
                )
                // 终点：大小和位置都到了（或已经越过去了，带着速度一帧能跨过这段距离）。
                // 按进度比例判断的话，菜单离按钮越远，交还时错开得越多
                val (centerAt, sizeAt) = morphBounds?.let { b -> lead?.let { b.copy(target = it) } ?: b }?.let { b ->
                    val travel = (b.target.center - b.start.center).getDistance().coerceAtLeast(1f)
                    val grow = max(b.target.width - b.start.width, b.target.height - b.start.height).coerceAtLeast(1f)
                    MorphLandingPx / travel to MorphHandoffPx * 2f / grow
                } ?: (0.005f to 0.005f)
                snapshotFlow {
                    morphCenter.value <= centerAt && morphSize.value <= sizeAt && morphHeight.value <= sizeAt
                }.first { it }
                springs.forEach { it.cancel() }
            }
            // 硬切之二：此刻覆盖层在按钮那一端画的就是按钮本身（同采样源、同材质、同投影、同图标），
            // 同一帧里覆盖层停画、按钮回来。两者在同一个窗口，不存在「先后上屏」的一两帧。
            coversElement = false
            morphBounds?.let { b -> lead?.let { b.copy(target = it) } ?: b }?.let { b ->
                val left = morphCenter.value
                onLanded((b.target.center - b.start.center) * left, if (abs(left) > 0.001f) morphCenter.velocity / left else 0f)
            }
            morphCenter.snapTo(0f)
            morphSize.snapTo(0f)
            morphHeight.snapTo(0f)
            morphGather.snapTo(0f)
            morphIconAlpha.snapTo(1f)
            lead = null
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
    /** 此刻的矩形（已含按钮交出来的形变）。 */
    val rect: Rect,
    bounds: CouiMenuMorphBounds,
    /** 尺寸展开的进度：圆角和投影跟着它从按钮过渡到菜单。 */
    val sizeProgress: Float,
    val contentAlpha: Float,
    /** 内容模糊占 [MorphContentBlur] 的比例。 */
    val contentBlur: Float,
    val iconAlpha: Float,
    /** 菜单面板（材质、内容、投影）的透明度：按钮那一端为 0，由覆盖层画的按钮外观顶着。 */
    val alpha: Float,
    /** 圆角往短边一半靠的程度：收起时面板收成一团。 */
    private val roundness: Float = 0f,
    /** 图标此刻的缩放：按钮那一端跟按钮的按压缩放一致，长开后回到 1。 */
    val iconScaleX: Float = 1f,
    val iconScaleY: Float = 1f,
    /** 按钮外观此刻的不透明度。 */
    val faceAlpha: Float = 1f,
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
        /** 由双弹簧实时计算这一帧：展开和收起共用同一条连续路径，无拼接缝隙。 */
        fun fromSprings(
            centerProgress: Float,
            sizeProgress: Float,
            bounds: CouiMenuMorphBounds,
            contentAlpha: Float,
            iconAlpha: Float,
            alpha: Float,
            anchor: ElementTransform = ElementTransform.Identity,
            anchorWeight: Float = 0f,
            heightProgress: Float = sizeProgress,
            collapsing: Boolean = false,
            gather: Float = 0f,
        ): CouiMenuMorphFrame {
            val start = bounds.start
            val target = bounds.target
            // 按钮那一端带上按钮此刻的形变（刚点完、按压还在回弹）：起点就是屏幕上那颗按钮的样子
            val sx = 1f + (anchor.scaleX - 1f) * anchorWeight
            val sy = 1f + (anchor.scaleY - 1f) * anchorWeight
            val cx = lerp(start.center.x, target.center.x, centerProgress) + anchor.translation.x * anchorWeight
            val cy = lerp(start.center.y, target.center.y, centerProgress) + anchor.translation.y * anchorWeight
            val growth = blobGrowth(centerProgress * (target.center - start.center).getDistance(), start.minDimension) * gather
            val w = (lerp(minOf(start.width + growth, target.width), target.width, sizeProgress) * sx).coerceAtLeast(1f)
            val h = (lerp(minOf(start.height + growth, target.height), target.height, heightProgress) * sy).coerceAtLeast(1f)
            val rect = Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
            val clampedSize = sizeProgress.coerceIn(0f, 1f)
            // 模糊比淡入晚一步散：同步的话，最糊的时候正好最透明，看不见
            val contentBlur = morphContentBlur(maxOf(centerProgress, sizeProgress, heightProgress))
            return CouiMenuMorphFrame(
                rect = rect,
                bounds = bounds,
                sizeProgress = clampedSize,
                contentAlpha = contentAlpha,
                contentBlur = contentBlur,
                iconAlpha = iconAlpha,
                alpha = alpha,
                // 收起时随高度很快收圆：聚成水滴，而不是缩小的菜单
                roundness = if (collapsing) 1f - smooth((heightProgress - 0.4f) / 0.5f) else 1f - clampedSize,
                iconScaleX = sx,
                iconScaleY = sy,
                faceAlpha = if (collapsing) {
                    morphAnchorFaceAlpha(maxOf(sizeProgress, heightProgress, centerProgress), MorphAnchorFaceReturn)
                } else {
                    morphAnchorFaceAlpha(sizeProgress, MorphAnchorFaceFade)
                },
            )
        }
    }
}

/**
 * 收起途中水滴比按钮大多少（像素）。离得越远越大，最多大出两颗按钮；[distance] 归零时正好是按钮。
 */
internal fun blobGrowth(distance: Float, button: Float): Float {
    val most = button * 2f
    return if (distance <= 0f || most <= 0f) 0f else most * (1f - exp(-0.7f * distance / most))
}

private val MorphOpenCenterSpring = responseSpring(damping = 0.85f, response = 0.26f)
private val MorphOpenWidthSpring = responseSpring(damping = 0.85f, response = 0.36f)
private val MorphOpenHeightSpring = responseSpring(damping = 0.82f, response = 0.42f)

internal val MorphCloseHeightSpring = responseSpring(damping = 1f, response = 0.24f)
internal val MorphCloseWidthSpring = responseSpring(damping = 1f, response = 0.25f)

/** 位置带着速度并进按钮：用临界阻尼的话最后一截会慢慢爬。 */
internal val MorphCloseCenterSpring = responseSpring(damping = 0.82f, response = 0.38f)
private val MorphGatherSpring = responseSpring(damping = 1f, response = 0.12f)

/** 高度收到这么多，中心才开始往按钮走。 */
internal const val MorphLeaveAt = 0.75f

private const val MorphMaterialMs = 80

/** 交还按钮时面板比按钮最多大这么多（两边各这么多屏幕像素）。 */
private const val MorphHandoffPx = 1.5f

/** 交还按钮时它离原位最多差这么多屏幕像素。留多了，剩下那截就是真按钮自己慢慢挪回去。 */
private const val MorphLandingPx = 2f

/**
 * 按钮外观（覆盖层照按钮画的那一份）完全淡去时的尺寸进度：0 时就是按钮，到这里只剩菜单。
 * 它和菜单面板的淡入共同决定按钮那一端的样子。
 */
private const val MorphAnchorFaceFade = 0.3f

/** 收起时离按钮这么近（位置、大小都算）才露出按钮的样子。 */
private const val MorphAnchorFaceReturn = 0.12f

/** 图标化开、菜单内容显出来时最糊的程度，两边一样，在最糊的时候交接（MIUIX 是 50 像素）。 */
internal val MorphContentBlur = 18.dp

/** 菜单面板在按钮外观底下淡入完的尺寸进度：远早于按钮外观开始变淡，中途不透底。 */
private const val MorphPanelFadeIn = 0.05f

/**
 * 菜单内容此刻的不透明度，[near] 是离按钮还有多远（0 = 就是按钮，1 = 完全展开）。展开和收起同一条：
 * 按钮的样子一退内容就接上，快到按钮跟前才让出来，中途不会只剩一块空底板——底板和页面都是灰的时候特别明显。
 * 不按时间排，半路反向时也不跳。
 */
internal fun morphContentAlpha(near: Float): Float = smooth((near - 0.1f) / 0.3f)

/** 菜单内容此刻糊几成，[near] 同上：显出来以后才慢慢变清楚，收起时先糊再让给按钮。 */
internal fun morphContentBlur(near: Float): Float = 1f - smooth((near - 0.25f) / 0.6f)

/** 按钮外观此刻的不透明度。 */
private fun morphAnchorFaceAlpha(sizeProgress: Float, fade: Float): Float = 1f - smooth(sizeProgress / fade)

/** 菜单面板此刻的不透明度：按钮那一端为 0（那里只有按钮外观，和真按钮逐像素一样）。 */
private fun morphPanelAlpha(sizeProgress: Float): Float = smooth(sizeProgress / MorphPanelFadeIn)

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
    /** 元素自己报告的可见表面（窗口坐标）；有它就不用按内缩猜。 */
    private val elementSurfaceBounds: () -> Rect? = { null },
) : PopupPositionProvider {
    var menuSize by mutableStateOf<IntSize?>(null)
    /** 菜单所在层（Popup 窗口或根部覆盖层）的原点在宿主窗口里的坐标。 */
    var popupOriginInHostWindow by mutableStateOf<IntOffset?>(null)
    /**
     * 菜单根在根部覆盖层里的尺寸：按钮变形时铺满覆盖层（≈ 窗口），是拿不到可见区域时的兜底边界；
     * 从触点弹出时摆在窗口可见区域上，当作 Popup 的 windowSize。
     */
    var hostSize by mutableStateOf(IntSize.Zero)
    var menuPosition by mutableStateOf(IntOffset.Zero)
        private set
    var anchorCenterX by mutableStateOf(0f)
        private set

    /**
     * 菜单在调用处的父布局（窗口坐标）：根部覆盖层没有 Popup 的定位回调，Popup 交给 [calculatePosition] 的
     * anchorBounds 由这里补上（调用处放一个零尺寸探针读父布局，和 Popup 自己的做法一样）。
     */
    var parentCoordinates by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        if (placement == CouiMenuPlacement.FromElement && placeFromElement(windowSize) != null) return IntOffset.Zero
        placeFromTouch(anchorBounds, windowSize, layoutDirection)
        return IntOffset.Zero
    }

    /**
     * 从触点弹出、画在根部覆盖层里：在摆放阶段照 Popup 的入参自己算一遍（读的都是状态：
     * 父布局滚动、触点所在的行移动时跟着重摆）。[hostSize] 是覆盖层里菜单根的尺寸，
     * 它摆在窗口可见区域上，和 Popup 拿到的 windowSize 是同一个量。还缺尺寸、原点或父布局时返回 null。
     */
    fun placeInLayer(layoutDirection: LayoutDirection): IntOffset? {
        val parent = parentCoordinates?.takeIf { it.isAttached } ?: return null
        if (hostSize == IntSize.Zero) return null
        val anchorBounds = IntRect(parent.positionInWindow().round(), parent.size)
        return placeFromTouch(anchorBounds, hostSize, layoutDirection, region = popupOriginInHostWindow ?: return null)
    }

    /**
     * 从触点弹出：写入弹出路径和菜单位置，返回菜单在层内的位置；还缺尺寸或原点时返回 null。
     * [region] 是 [windowSize] 那块区域在窗口里的左上角：放不放得下要在同一套坐标里算，
     * 不然区域上方有状态栏时会差出这一截，下面明明放得下也翻到上面去。
     */
    private fun placeFromTouch(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, region: IntOffset = IntOffset.Zero,
    ): IntOffset? {
        val contentSize = menuSize ?: return null
        val popupOrigin = popupOriginInHostWindow ?: return null
        val touchPosition = anchorPosition()
        val positioningAnchor = touchPosition?.let { IntRect(it.round(), IntSize.Zero) } ?: anchorBounds
        val defaultPosition = delegate.calculatePosition(
            positioningAnchor.translate(-region), windowSize, layoutDirection, contentSize,
        ) + region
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
        val inLayer = position - popupOrigin
        menuPosition = inLayer
        return inLayer
    }

    /**
     * [CouiMenuPlacement.FromElement]：顶边压在元素顶边、靠元素所在那一侧对齐，全程盖住元素，看起来是它自己变成了菜单。
     * 写入变形起止和菜单位置，返回菜单在层内的位置；还缺尺寸、原点或元素位置时返回 null。
     * 根部覆盖层在摆放阶段调用（读的都是状态：元素滚动、顶栏折叠时跟着重新摆）。
     */
    fun placeFromElement(windowSize: IntSize = hostSize): IntOffset? {
        val contentSize = menuSize ?: return null
        val popupOrigin = popupOriginInHostWindow ?: return null
        val element = elementBounds() ?: return null
        val visible = visibleWindowBounds() ?: IntRect(IntOffset.Zero, windowSize)
        val start = elementSurfaceBounds() ?: Rect(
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
        val position = IntOffset(x, y) - popupOrigin
        menuPosition = position
        return position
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
