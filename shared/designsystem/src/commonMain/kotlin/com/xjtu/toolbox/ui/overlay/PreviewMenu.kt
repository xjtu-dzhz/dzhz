// 交互和节奏改写自 Mochi `basic/menu/ContextMenuPreview.kt`、`basic/MochiContextMenu.kt`（c3a44e2，Apache-2.0，
// Copyright 2026 mochi-compose contributors，见 THIRD_PARTY_NOTICES.md）：抬起、避让、预览和入口画面交接的比例照原版。
//
// 改动：菜单用我们自己的 COUI 菜单，背景模糊取窗口采样源，画在根部覆盖层里；Mochi 的玻璃和下拉菜单都没有带进来。
package com.xjtu.toolbox.ui.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.xjtu.toolbox.ui.components.AppCardColor
import com.xjtu.toolbox.ui.components.LocalPageVisible
import com.xjtu.toolbox.ui.effect.smooth
import com.xjtu.toolbox.ui.glass.CouiMenuScope
import com.xjtu.toolbox.ui.glass.coui.CouiBackdrop
import com.xjtu.toolbox.ui.glass.coui.LocalCouiDarkTheme
import com.xjtu.toolbox.ui.glass.coui.couiEffectsSupported
import com.xjtu.toolbox.ui.glass.coui.menu.CouiMenuSlide
import com.xjtu.toolbox.ui.glass.coui.menu.LocalCouiMenuBackdrop
import com.xjtu.toolbox.ui.glass.coui.menu.LocalCouiMenuSlide
import com.xjtu.toolbox.ui.glass.coui.menu.Menu
import com.xjtu.toolbox.ui.glass.coui.menu.couiMenuAnchor
import com.xjtu.toolbox.ui.glass.coui.menu.rememberCouiKawaseBlur
import com.xjtu.toolbox.ui.glass.coui.menu.rememberCouiMenuAnchor
import com.xjtu.toolbox.ui.glass.rememberCouiMenuEntries
import com.xjtu.toolbox.ui.glass.toCouiMenuItems
import com.xjtu.toolbox.ui.rememberHaptics
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import kotlin.math.max
import kotlin.math.min
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 长按一条，它浮起来、旁边出菜单；手指不用抬，滑到选项上松手就选中。电脑上是右键。
 *
 * 用法：
 * ```
 * val menu = rememberPreviewMenu()
 * PreviewMenu(menu) { option("删除") { … } }
 * Row(Modifier.previewMenuAnchor(menu).appCombinedClickable(onClick = …, onLongClick = menu::open))
 * ```
 * 长按、右键、读屏的「长按」动作都由那一条自己的 [com.xjtu.toolbox.ui.input.appCombinedClickable] 给，
 * 所以长按用来多选、拖动排序的页面不受影响：不挂就是了。
 */
@Stable
class PreviewMenuState internal constructor(private val context: GraphicsContext) {
    var isOpen by mutableStateOf(false)
        private set
    internal var coordinates: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())

    /** 浮起来的那份画的就是它。列表里每条都有一个菜单，所以打开时才建。 */
    internal var layer: GraphicsLayer? by mutableStateOf(null)
        private set

    /** 浮层已经替它画着，原处变透明。 */
    internal var covered by mutableStateOf(false)
    internal val slide = CouiMenuSlide()
    internal var fingerDown = false

    /** 打开时手指还按着：接下来的滑动归菜单。 */
    internal var sliding = false

    fun open() {
        sliding = fingerDown
        isOpen = true
    }

    fun close() {
        isOpen = false
    }

    internal fun lift(up: Boolean) {
        val current = layer
        if (up && current == null) layer = context.createGraphicsLayer()
        else if (!up && current != null) {
            layer = null
            context.releaseGraphicsLayer(current)
        }
    }
}

@Composable
fun rememberPreviewMenu(): PreviewMenuState {
    val context = LocalGraphicsContext.current
    val state = remember(context) { PreviewMenuState(context) }
    DisposableEffect(state) { onDispose { state.lift(false) } }
    return state
}

/** 挂在被长按的那一条最外层，要排在点击修饰符前面。 */
fun Modifier.previewMenuAnchor(state: PreviewMenuState): Modifier = this
    .onGloballyPositioned { state.coordinates = it }
    .pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.pressed || it.previousPressed } ?: continue
                state.fingerDown = change.pressed
                if (!state.sliding) continue
                // 列表和这一条自己都不该再理会这根手指
                event.changes.forEach { it.consume() }
                if (change.pressed) state.coordinates?.takeIf { it.isAttached }?.let { state.slide.onMove?.invoke(it.localToWindow(change.position)) }
                else {
                    state.sliding = false
                    state.slide.onRelease?.invoke(!state.isOpen)
                }
            }
        }
    }
    // 浮起来以后原处只是透明，照样画着：安卓上有一帧没画到的图层，里面的内容会被系统清掉，浮层就只剩一块白底
    .graphicsLayer { alpha = if (state.covered) 0f else 1f }
    .drawWithContent {
        val layer = state.layer
        if (layer == null) drawContent()
        else {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
    }

/**
 * 菜单和浮起来的那一条，写在挂了 [previewMenuAnchor] 的那一条旁边。
 *
 * @param cornerRadius 浮起来时的圆角；[containerColor] 是它的底，列表里的行本身没有底色，要给所在卡片的颜色。
 * @param header 菜单最上面的说明，例如这条消息属于哪一类。
 * @param accessory 浮在上面的一条，例如评论的表情回应；能点，点完自己调 [PreviewMenuState.close]。
 * @param preview 比那一条更大的预览（文件首页、全文）；不给就只把那一条抬起来。里面不接触摸。
 */
@Composable
fun PreviewMenu(
    state: PreviewMenuState,
    cornerRadius: Dp = 16.dp,
    containerColor: Color = Color.Unspecified,
    header: String? = null,
    accessory: (@Composable () -> Unit)? = null,
    preview: (@Composable () -> Unit)? = null,
    items: CouiMenuScope.() -> Unit,
) {
    // 页面被切走，浮层不会跟着走，自己收掉
    val pageVisible = LocalPageVisible.current.value
    val open = state.isOpen && pageVisible
    val progress = remember { Animatable(0f) }
    LaunchedEffect(open, pageVisible) {
        if (!pageVisible) { state.close(); progress.snapTo(0f) }
        else progress.animateTo(
            if (open) 1f else 0f,
            if (open) spring(0.754f, 400f, visibilityThreshold = 0.001f) else spring(1f, 300f, visibilityThreshold = 0.002f),
        )
    }
    val shown = open || (pageVisible && progress.value > 0f)
    SideEffect { state.lift(shown) }
    if (!shown) return
    val entries = rememberCouiMenuEntries(items)
    val haptics = rememberHaptics()
    LaunchedEffect(Unit) { haptics.click() }
    val host = rememberOverlayHost()
    val density = LocalDensity.current
    val menuItems = entries.toCouiMenuItems()
    // 菜单项高 40dp、上下各 8dp、分隔线约 8dp、说明一行约 32dp，见 COUI 菜单的尺寸
    val menuHeight = with(density) {
        (40.dp * menuItems.size + 16.dp + 8.dp * menuItems.count { it.dividerBefore } + if (header == null) 0.dp else 32.dp).toPx()
    }
    val safe = WindowInsets.safeDrawing
    val fill = containerColor.takeOrElse { AppCardColor }
    val dark = LocalIsDarkTheme.current
    val drawn = OverlayLayer(interactive = open, onOutsideTap = { state.close() }, onBack = state::close) {
        val origin = host?.originInWindow ?: Offset.Zero
        val anchor = state.coordinates?.takeIf { it.isAttached }
            ?.let { Rect(it.positionInWindow() - origin, it.size.toSize()) } ?: Rect.Zero
        var target by remember { mutableStateOf(anchor) }
        var box by remember { mutableStateOf(Size.Zero) }
        PreviewVeil(LocalCouiMenuBackdrop.current.takeIf { couiEffectsSupported }, dark) { progress.value.coerceIn(0f, 1f) }
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                LiftedCard(state, anchor.size, cornerRadius, fill, { progress.value }, { anchor }, { target }, rich = preview != null)
                if (preview != null) PreviewTray(cornerRadius, fill, { progress.value }, { anchor }, { target }, preview) else Spacer(Modifier)
                if (accessory != null) AccessoryBar({ progress.value }, fill, accessory)
            },
        ) { measurables, constraints ->
            box = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
            val margin = 16.dp.toPx()
            val bar = measurables.getOrNull(2)?.measure(Constraints(maxWidth = (box.width - margin * 2f).toInt().coerceAtLeast(1)))
            val barRoom = bar?.let { it.height + AccessoryGap.roundToPx() } ?: 0
            val top = safe.getTop(this) + margin + barRoom
            // COUI 菜单自己要离屏幕下沿 48dp 才肯往下弹
            val bottom = box.height - max(safe.getBottom(this) + 52.dp.toPx(), margin)
            val room = (bottom - top - MenuGap.toPx() - menuHeight).coerceAtLeast(72.dp.toPx())
            val tray = measurables[1].measure(
                Constraints(maxWidth = min(box.width - margin * 2f, 420.dp.toPx()).toInt().coerceAtLeast(1), maxHeight = room.toInt()),
            ).takeIf { preview != null }
            val size = tray?.let { Size(it.width.toFloat(), it.height.toFloat()) } ?: anchor.size
            target = liftedRect(anchor, size, box, top, bottom, margin, MenuGap.toPx() + menuHeight, room)
            val card = measurables[0].measure(Constraints.fixed(anchor.width.toInt().coerceAtLeast(1), anchor.height.toInt().coerceAtLeast(1)))
            layout(constraints.maxWidth, constraints.maxHeight) {
                tray?.place(0, 0)
                card.place(0, 0)
                bar?.place(
                    (target.center.x - bar.width / 2f).coerceIn(margin, max(margin, box.width - margin - bar.width)).toInt(),
                    (target.top - barRoom).toInt(),
                )
            }
        }
        if (box != Size.Zero) {
            val menuAnchor = rememberCouiMenuAnchor()
            // 上下各放宽一道缝：菜单贴着这个框摆，和浮起来的那一条之间就空出来了
            val gap = with(density) { MenuGap.roundToPx() }
            Box(
                Modifier
                    .offset { IntOffset(target.left.toInt(), target.top.toInt() - gap) }
                    .size(with(density) { target.width.toDp() }, with(density) { target.height.toDp() } + MenuGap * 2)
                    .couiMenuAnchor(menuAnchor),
            ) {
                CompositionLocalProvider(LocalCouiMenuSlide provides state.slide, LocalCouiDarkTheme provides dark) {
                    Menu(
                        expanded = open,
                        onDismissRequest = state::close,
                        items = menuItems,
                        onItemClick = { state.close(); it.value() },
                        anchor = menuAnchor,
                        headerText = header,
                        headerTextAlign = TextAlign.Start,
                    )
                }
            }
        }
    }
    // 这个窗口没有覆盖层（对话框里）：不浮起来，免得藏了又画不出来
    if (!drawn) SideEffect { state.close() }
}

private val MenuGap = 10.dp
private val AccessoryGap = 8.dp
private const val LiftScale = 1.02f

/** 背景模糊加一层压暗；没有采样源时只压暗，压得重一点。 */
@Composable
private fun PreviewVeil(backdrop: CouiBackdrop?, dark: Boolean, alpha: () -> Float) {
    val scrim = Color.Black.copy(alpha = if (backdrop == null) (if (dark) 0.5f else 0.32f) else if (dark) 0.3f else 0.12f)
    if (backdrop == null) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(scrim, alpha = alpha()) })
        return
    }
    backdrop.RetainWhileComposed()
    val blur = rememberCouiKawaseBlur(backdrop, MiuixTheme.colorScheme.surface, VeilBlurLevel)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    Spacer(
        Modifier.fillMaxSize().onGloballyPositioned { coordinates = it }.graphicsLayer { this.alpha = alpha() }.drawBehind {
            coordinates?.let { blur.draw(this, it) }
            drawRect(scrim)
        },
    )
}

/** COUI 模糊的引擎等级，菜单是 160；这里背景还要认得出是哪一页，轻一些。 */
private const val VeilBlurLevel = 80

/** 抬起来的那一条：从原处走到 [target]，微微放大；有预览时变成预览的外框、很快淡掉。 */
@Composable
private fun LiftedCard(
    state: PreviewMenuState, size: Size, radius: Dp, fill: Color,
    progress: () -> Float, anchor: () -> Rect, target: () -> Rect, rich: Boolean,
) {
    val shape = RoundedCornerShape(radius)
    // 和浮层第一次画出来在同一帧里切换，不会有两份叠着或一份都没有的时候
    DisposableEffect(state) {
        state.covered = true
        onDispose { state.covered = false }
    }
    Box(
        Modifier.clearAndSetSemantics {}.graphicsLayer {
            val p = progress()
            val from = anchor()
            val to = target()
            val rect = lerpRect(from, to, p)
            val fit = if (rich) rect.width / size.width.coerceAtLeast(1f) else rect.width / size.width.coerceAtLeast(1f) * lerp(1f, LiftScale, p)
            transformOrigin = TransformOrigin(0.5f, if (rich) 0f else 0.5f)
            translationX = rect.center.x - size.width / 2f
            translationY = if (rich) rect.top else rect.center.y - size.height / 2f
            scaleX = fit
            scaleY = fit
            alpha = if (rich) 1f - smooth((p - 0.08f) / 0.28f) else 1f
            shadowElevation = if (rich) 0f else 16.dp.toPx() * smooth(p / 0.32f)
            this.shape = shape
            clip = true
        }.background(if (rich) Color.Transparent else fill).drawBehind { state.layer?.let { drawLayer(it) } },
    )
}

/** 预览的托盘：外框从原处长到 [target]，里面按宽度等比放大，高出的部分先被裁掉。 */
@Composable
private fun PreviewTray(
    radius: Dp, fill: Color, progress: () -> Float, anchor: () -> Rect, target: () -> Rect, content: @Composable () -> Unit,
) {
    Box(
        // 预览只看不念：内容和菜单里那一条说的是同一件事，读屏焦点直接落在菜单上
        Modifier.clearAndSetSemantics {}.graphicsLayer {
            val p = progress()
            val rect = lerpRect(anchor(), target(), p)
            val fit = (rect.width / size.width.coerceAtLeast(1f)).coerceAtLeast(0.01f)
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = rect.left
            translationY = rect.top
            scaleX = fit
            scaleY = fit
            alpha = smooth(p / 0.08f)
            shadowElevation = 16.dp.toPx() * smooth(p / 0.32f)
            shape = CroppedShape(rect.height / fit, radius.toPx() / fit)
            clip = true
        }.background(fill),
        contentAlignment = Alignment.TopStart,
    ) { content() }
}

@Composable
private fun AccessoryBar(progress: () -> Float, fill: Color, content: @Composable () -> Unit) {
    Box(
        Modifier.graphicsLayer {
            val p = progress()
            scaleX = lerp(0.36f, 1f, p)
            scaleY = scaleX
            alpha = smooth((p - 0.08f) / 0.42f)
            transformOrigin = TransformOrigin(0.5f, 1f)
            shadowElevation = 12.dp.toPx()
            shape = RoundedCornerShape(50)
            clip = true
        }.background(fill),
    ) { content() }
}

private class CroppedShape(private val height: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val rect = Size(size.width, min(size.height, height)).toRect()
        return Outline.Rounded(androidx.compose.ui.geometry.RoundRect(rect, androidx.compose.ui.geometry.CornerRadius(min(radius, rect.minDimension / 2f))))
    }
}

/**
 * 抬起来停在哪：放得下就在原处；下面要给菜单留 [below]，不够就往上挪；太高就等比缩到 [room] 以内。
 * [size] 是要显示的大小（那一条自己，或者预览），全部是覆盖层坐标、像素。
 */
internal fun liftedRect(
    anchor: Rect, size: Size, box: Size, top: Float, bottom: Float, margin: Float, below: Float, room: Float,
): Rect {
    val fit = min(1f, min((box.width - margin) / size.width.coerceAtLeast(1f), room / size.height.coerceAtLeast(1f)))
    val width = size.width * fit
    val height = size.height * fit
    val x = (anchor.center.x - width / 2f).coerceIn(min(margin / 2f, (box.width - width) / 2f), max(box.width - margin / 2f - width, (box.width - width) / 2f))
    // 预览比那一条高，绕着那一条的中心展开
    val wanted = if (size == anchor.size) anchor.top else anchor.center.y - height / 2f
    val y = wanted.coerceIn(top, max(top, bottom - below - height))
    return Rect(Offset(x, y), Size(width, height))
}

private fun lerpRect(a: Rect, b: Rect, t: Float) =
    Rect(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))
