package com.xjtu.toolbox.ui.overlay

import com.xjtu.toolbox.ui.motion.smooth
import com.xjtu.toolbox.ui.motion.responseSpring
import com.xjtu.toolbox.ui.components.LayerColors
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.captionBarPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.xjtu.toolbox.ui.components.OnSheet
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.isSquircleEnabled
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.theme.MiuixTheme

/*
 * 同窗口的对话框：和 MIUIX WindowDialog 一样的外观（标题、副标题、内容、圆角、遮罩、边距、插图避让），
 * 但画在主窗口自己的根部覆盖层里（[OverlayLayer]），不再另开一个系统窗口。
 *
 * 为什么不用 WindowDialog：它是另一个窗口，和 App 不在同一帧上屏，也没法和页面里的元素交接——
 * 按钮 / 卡片「变成」对话框时，两边各在各的窗口里提交帧，交接那一下总有一两帧两份叠着或一份都没有。
 *
 * 两种动效：
 * - 给了 [ElementAnchor]（点出它的那个按钮 / 卡片 / 列表行），而且元素交出了 [MorphAppearance]
 *   （挂了 [morphSource] / [morphAnchor]，见 MorphSource.kt），对话框从元素那里长出来、收起时缩回元素（容器变形）。
 *   覆盖层在元素那一端照元素交出来的样子画（录下来的那一层，或它的「底 + 内容」），和元素逐像素一样；
 *   覆盖层替它画着的这段时间元素藏起来（[CoverWhile]），「元素藏」和「覆盖层画」读同一份状态，同一帧切换——
 *   整段只有打开、收起落定两次硬切。中途：元素里挂了共享字的那一行（消息标题、按钮文字）一路飞成对话框标题，
 *   两份换手时透明度之和恒为 1；元素的其余部分淡出和对话框内容淡入有一段重叠，任何一帧都有东西看得见。
 * - 没给锚点、锚点上没有 [MorphAppearance]、或打开那一刻元素不在屏上：照 MIUIX DialogContentLayout 的默认动效，
 *   手机从底边滑上来、平板缩放淡入，遮罩同步，参数照抄 miuix 0.9.5（那份布局是 miuix 的内部函数，调不到）。
 *   不会出现「元素还在、面板盖在它上面淡入」的画法。
 *
 * 跟手返回：返回手势拖动时对话框沿收起的路往元素那边缩回去一截（标准动效时往下滑 / 缩小一截），取消弹回，
 * 确认后接着手势的速度收完。无障碍：打开时焦点移进对话框（[overlayInitialFocus]），下面的页面退出无障碍树（见 [OverlayHost]）。
 *
 * 布局照抄 DialogContentLayout：手机贴底（离底 12dp + 导航条 / 输入法），平板居中、最高 2/3 屏；
 * 宽最多 420dp；圆角手机按屏幕圆角减边距（32..48dp）、平板 32dp；标题 title4 中粗居中，副标题 body1 居中。
 *
 * 调用处在别的窗口里（另一个 WindowDialog / 底部弹窗 / Popup 里面）或这个窗口没有覆盖层宿主（桌面端）时，
 * 退回原来的 [WindowDialog]。
 */

/**
 * 同窗口对话框。参数和 MIUIX `WindowDialog` 一一对应（换个名字就能替换），多一个 [anchor] 和 [zIndex]。
 *
 * 和 WindowDialog 一样：[show] 变 false 时演完退场动画再消失，演完调 [onDismissFinished]；
 * 调用方直接把它移出组合（`if (x) MorphDialog(show = true)` 那种写法）则立刻消失、没有退场动画。
 * 要「缩回元素」就得让它留在组合里、改 [show]。
 *
 * 返回键（含跟手返回）、点外部都走 [onDismissRequest]；为 null 时两样都不关（和 WindowDialog 一样由调用方自己决定）。
 *
 * @param anchor 点出这个对话框的元素。元素外层挂 [morphSource] / [morphAnchor] 才会从它长出来；
 *   锚点上没有 [MorphAppearance] 的走标准动效。元素的轮廓（圆角）要和屏幕上真看到的一致，见 [MorphSource.Publish]。
 *   元素里那一行标题挂 [rememberMorphSharedText]（传同一个锚点），它会飞成对话框标题。
 * @param zIndex 覆盖层里的层级（大的在上）：要压在别的同窗口浮层上面时给（例如两步验证）。
 */
@Composable
fun MorphDialog(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    summary: String? = null,
    anchor: ElementAnchor? = null,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    zIndex: Float = 0f,
    content: @Composable () -> Unit,
) {
    val host = rememberOverlayHost()
    if (host == null) {
        RoundDialog(show, { onDismissRequest?.invoke() }, title, summary, allowDismiss = onDismissRequest != null, content = content)
        return
    }
    val backgroundColor = LayerColors.sheet
    val motion = remember { InWindowDialogMotion() }
    motion.back.Answer(show)
    // 打开那一刻决定走哪条路，之后一直走到收起演完：中途元素滚走、被删掉也不换路（展开着丢了元素的除外，见下）
    if (show && !motion.lastShow) {
        // 不订阅元素位置：元素每次排版都会更新它，读进组合的话列表一滚这里就跟着重组
        motion.fromElement = anchor != null && Snapshot.withoutReadObservation {
            anchor.appearance is MorphAppearance && anchor.boundsInWindow != null
        }
    }
    motion.lastShow = show
    val element = anchor?.takeIf { motion.fromElement }
    val appearance = element?.appearance as? MorphAppearance
    // 元素交出了外观才会走到这里：覆盖层替它画着的这段时间元素藏起来（一次硬切，不淡）
    if (element != null) element.CoverWhile { motion.coversElement && !motion.lost }

    // 元素表面此刻在覆盖层里的位置（不含按压缩放）：元素滚动、跟手时跟着动
    val rawStart: () -> Rect? = {
        element?.let { (it.surfaceBoundsInWindow ?: it.boundsInWindow)?.translate(-host.originInWindow) }
    }
    val density = LocalDensity.current
    val currentOnDismissFinished by rememberUpdatedState(onDismissFinished)

    LaunchedEffect(show, motion) {
        if (show) {
            motion.visible = true
            motion.closing = false
            if (!motion.fromElement) {
                coroutineScope {
                    launch { motion.enter.animateTo(1f, EnterSpring) }
                    launch { motion.dim.animateTo(1f, DimEnterSpec) }
                }
                return@LaunchedEffect
            }
            motion.lost = false
            motion.fade.snapTo(1f)
            // 对话框排好了才开始：同一个窗口，排好的下一帧就能接手，不用再等「真画出来」
            snapshotFlow { motion.end != null }.first { it }
            // 硬切之一：覆盖层从这一帧起在元素那一端画元素，元素同一帧藏起来
            motion.coversElement = true
            coroutineScope {
                launch { motion.center.animateTo(1f, OpenCenterSpring) }
                launch { motion.size.animateTo(1f, OpenSizeSpring) }
            }
        } else {
            if (!motion.visible) return@LaunchedEffect
            motion.closing = true
            val fromBack = motion.back.fold(if (motion.fromElement) motion.size.value else motion.enter.value, motion.center, motion.size, motion.enter, motion.dim)
            if (motion.fromElement && (rawStart() == null || !motion.coversElement)) {
                if (motion.nearlySettled) {
                    // 元素已经不在了（删掉、挪进别的分组）而对话框是展开的：当场换成标准退场。
                    // 展开时两种画法是同一帧（同一个面板、同一份内容），看不出换手
                    motion.coversElement = false
                    motion.enter.snapTo(1f)
                    motion.dim.snapTo(1f)
                    motion.fromElement = false
                } else {
                    // 还没展开就丢了元素：没有地方可缩回，也接不上标准动效，原地淡出
                    motion.lost = true
                    motion.fade.animateTo(0f, tween(LostFadeMs))
                }
            }
            if (!motion.fromElement) {
                coroutineScope {
                    if (fromBack < 0f) {
                        // 跟手返回确认：接着手势的速度收（tween 接不上速度，换同节奏的弹簧）
                        launch { motion.enter.animateTo(0f, BackExitSpring, initialVelocity = fromBack) }
                        launch { motion.dim.animateTo(0f, BackExitSpring, initialVelocity = fromBack) }
                    } else {
                        launch { motion.enter.animateTo(0f, ExitSpec) }
                        launch { motion.dim.animateTo(0f, ExitSpec) }
                    }
                }
            } else if (!motion.lost) {
                coroutineScope {
                    val start = fromBack.coerceIn(-MaxBackProgressVelocity, 0f)
                    val springs = listOf(
                        launch { motion.size.animateTo(0f, CloseSpring, initialVelocity = start) },
                        launch { motion.center.animateTo(0f, CloseSpring, initialVelocity = start) },
                    )
                    // 终点：面板在屏幕上和元素重合到 HandoffPx 以内（临界阻尼的尾巴很长，不必等它爬到 0）
                    snapshotFlow {
                        val s = rawStart() ?: return@snapshotFlow true
                        val end = motion.end ?: return@snapshotFlow true
                        val travel = (end.center - s.center).getDistance().coerceAtLeast(1f)
                        val grow = max(end.width - s.width, end.height - s.height).coerceAtLeast(1f)
                        abs(motion.center.value) <= HandoffPx / travel && abs(motion.size.value) <= HandoffPx * 2f / grow
                    }.first { it }
                    springs.forEach { it.cancel() }
                }
            }
            // 硬切之二：此刻覆盖层在元素那一端画的就是元素本身，同一帧里覆盖层停画、元素回来
            motion.coversElement = false
            motion.visible = false
            motion.center.snapTo(0f)
            motion.size.snapTo(0f)
            motion.end = null
            currentOnDismissFinished?.invoke()
        }
    }
    if (!show && !motion.visible) return

    val endRadiusPx = with(density) { RoundDialogDefaults.Corner.toPx() }
    val topInset = with(density) {
        max(
            WindowInsets.statusBars.getTop(density),
            max(WindowInsets.captionBar.getTop(density), WindowInsets.displayCutout.getTop(density)),
        ).toDp()
    }
    val squircle = isSquircleEnabled()
    val endSmooth = if (squircle) 1f else 0f
    val dimColor = MiuixTheme.colorScheme.windowDimming
    val pane = title ?: summary ?: "对话框"
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
    val dismiss: () -> Unit = { currentOnDismissRequest?.invoke() }
    // 元素那一端的共享字（组合层模式登记在这里；录层模式在元素自己那里，见 faceText）、对话框标题那一端
    val overlayElementTitle = remember { MorphTextSlot() }
    val dialogTitle = remember { MorphTextSlot() }

    // 元素那一端的排版尺寸（元素原尺寸，取整）：覆盖层在那一端按它排元素的样子
    fun faceSize(): Pair<Int, Int>? {
        val raw = rawStart() ?: motion.lastStart ?: return null
        return raw.width.roundToInt().coerceAtLeast(1) to raw.height.roundToInt().coerceAtLeast(1)
    }

    // 变形的这一帧：容器矩形、圆角、尺寸进度。只在绘制 / 图层阶段调用，不触发重组
    fun geometry(): MorphGeometry? {
        val end = motion.end ?: return null
        val raw = rawStart()?.also { motion.lastStart = it } ?: motion.lastStart ?: end
        val s = motion.sizeProgress
        val t = s.coerceIn(0f, 1f)
        // 元素此刻的按压形变只在元素那一端起作用，长开时按尺寸进度减到零
        val press = appearance?.transform?.invoke() ?: ElementTransform.Identity
        val w = 1f - t
        val kx = 1f + (press.scaleX - 1f) * w
        val ky = 1f + (press.scaleY - 1f) * w
        val c = raw.center + press.translation * w
        val start = Rect(c.x - raw.width * kx / 2f, c.y - raw.height * ky / 2f, c.x + raw.width * kx / 2f, c.y + raw.height * ky / 2f)
        val top = with(density) { (appearance?.topCornerRadius ?: 0.dp).toPx() }
        val bottom = with(density) { (appearance?.bottomCornerRadius ?: 0.dp).toPx() }
        val elementSmooth = if (appearance?.smoothCorners == true) 1f else 0f
        return MorphGeometry(
            motion.frame(start, end), end, lerp(top, endRadiusPx, t), lerp(bottom, endRadiusPx, t), s,
            smooth = if (squircle) lerp(elementSmooth, 1f, t) else 0f,
        )
    }

    // 共享字此刻是不是由覆盖层统一画（对话框标题那一行自己不画）：替元素画着、还没落定、元素那一端有共享字
    fun flying(): Boolean {
        if (appearance == null || !motion.coversElement || motion.lost || motion.settled) return false
        val slot = appearance.faceText(overlayElementTitle) ?: return false
        return slot.layout != null && slot.inkInRoot() != null
    }

    fun DrawScope.drawFlight() {
        val g = geometry() ?: return
        if (!flying()) return
        val slot = appearance?.faceText(overlayElementTitle) ?: return
        val (fw, _) = faceSize() ?: return
        val k = g.rect.width / fw
        val from = run {
            val layout = slot.layout ?: return@run null
            val local = slot.inkLocal() ?: return@run null
            val ink = slot.inkInRoot() ?: return@run null
            SharedTextEnd(layout, local, g.rect.topLeft + ink.center * k, k, k, slot.alpha)
        }
        val to = run {
            val layout = dialogTitle.layout ?: return@run null
            val local = dialogTitle.inkLocal() ?: return@run null
            val ink = dialogTitle.inkInRoot() ?: return@run null
            val k2 = (g.rect.width / g.end.width).takeIf { it.isFinite() && it > 0f } ?: 1f
            SharedTextEnd(layout, local, g.rect.topLeft + ink.center * k2, k2, k2)
        }
        clipPath(morphCornerPath(g.rect, g.top, g.bottom, g.smooth)) {
            drawSharedTextFlight(
                from, to, g.size.coerceIn(0f, 1f), sharedTitleSwap(g.size),
                toAlone = dialogContentAlpha(g.size), fromAlone = dialogFaceAlpha(g.size),
            )
        }
    }

    OverlayLayer(
        interactive = show,
        zIndex = zIndex,
        scrim = {
            val fraction = when {
                element == null -> motion.dimProgress
                motion.lost -> motion.fade.value
                motion.coversElement -> motion.sizeProgress
                else -> 0f
            }
            dimColor.copy(alpha = dimColor.alpha * fraction.coerceIn(0f, 1f))
        },
        onOutsideTap = if (onDismissRequest != null) ({ dismiss() }) else null,
        onBack = if (onDismissRequest != null) dismiss else null,
        backGesture = motion.back,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (element == null) Modifier else Modifier
                        // 只在「激活」期画：打开前（还在排版）不画，收起落定的同一帧停画——和元素藏 / 显读同一份状态
                        .graphicsLayer { alpha = if (motion.lost) motion.fade.value else if (motion.coversElement) 1f else 0f }
                        .drawBehind {
                            // 面板：从元素的轮廓、元素那块底的颜色长成对话框的圆角与底色
                            val g = geometry() ?: return@drawBehind
                            val panelAlpha = smooth(g.size / PanelFadeIn)
                            if (panelAlpha <= 0f) return@drawBehind
                            val from = appearance?.containerColor?.takeIf { it != Color.Unspecified } ?: backgroundColor
                            val color = lerp(from, backgroundColor, smooth(g.size / ColorBlend))
                            drawPath(morphCornerPath(g.rect, g.top, g.bottom, g.smooth), color.copy(alpha = color.alpha * panelAlpha))
                        },
                ),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .imePadding().navigationBarsPadding().captionBarPadding()
                    .padding(horizontal = RoundDialogDefaults.OutsideHorizontal)
                    .padding(top = topInset + RoundDialogDefaults.OutsideVertical, bottom = RoundDialogDefaults.OutsideVertical),
            ) {
                val motionModifier = if (element != null) {
                    Modifier.graphicsLayer {
                        // 内容按对话框排好的样子画，整体缩放到此刻容器的宽度、顶边对齐，裁到容器里
                        val g = geometry()
                        if (g == null || motion.settled) return@graphicsLayer
                        val k = (g.rect.width / g.end.width).takeIf { it.isFinite() && it > 0f } ?: 1f
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = k
                        scaleY = k
                        translationX = g.rect.left - g.end.left
                        translationY = g.rect.top - g.end.top
                        alpha = dialogContentAlpha(g.size)
                        shape = MorphSheetClipShape(Rect(0f, 0f, g.end.width, g.rect.height / k), g.top / k, g.bottom / k, g.smooth)
                        clip = true
                    }
                } else {
                    Modifier.graphicsLayer {
                        // 没有元素可长：原地弹出，和 RoundDialog 一样
                        val shown = motion.enterProgress
                        val k = lerp(RoundDialogDefaults.StartScale, 1f, shown)
                        scaleX = k
                        scaleY = k
                        alpha = (shown * 2f).coerceIn(0f, 1f)
                    }
                }
                CompositionLocalProvider(LocalDismissState provides dismiss) {
                    Column(
                        Modifier
                            .align(RoundDialogDefaults.Position)
                            .then(modifier)
                            .widthIn(max = RoundDialogDefaults.MaxWidth)
                            .onGloballyPositioned {
                                motion.end = Rect(it.positionInWindow() - host.originInWindow, it.size.toSize())
                            }
                            .then(motionModifier)
                            // 变形图层之内的坐标：对话框标题的位置按它算（和图层的缩放分开）
                            .onGloballyPositioned { dialogTitle.root = it }
                            .closingInert(show)
                            // 对话框上的按下不落到遮罩上（遮罩那一下是「点外部关闭」）
                            .pointerInput(Unit) {}
                            .semantics { paneTitle = pane }
                            .overlayInitialFocus(show)
                            .then(
                                // 从元素长出来时面板由外层按此刻的容器画；标准动效时面板跟着对话框一起动
                                if (element != null) Modifier
                                else Modifier.drawBehind {
                                    drawPath(morphCornerPath(Rect(Offset.Zero, size), endRadiusPx, endRadiusPx, endSmooth), backgroundColor)
                                },
                            )
                            .padding(RoundDialogDefaults.Inside),
                    ) {
                        if (title != null) {
                            Text(
                                text = title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = if (summary != null) 8.dp else 20.dp)
                                    .onGloballyPositioned { dialogTitle.node = it }
                                    // 共享字飞着的时候这一行由覆盖层统一画（见 drawFlight），落定那一帧自己画回来
                                    .drawWithContent { if (!flying()) drawContent() },
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = MiuixTheme.textStyles.title4.fontSize,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                onTextLayout = { dialogTitle.layout = it },
                            )
                        }
                        if (summary != null) {
                            Text(
                                text = summary,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.body2,
                                textAlign = TextAlign.Center,
                            )
                        }
                        OnSheet { content() }
                    }
                }
            }
            // 元素那一端：照元素交出来的样子画一份元素（元素原尺寸排），缩放到此刻容器的宽度、顶边对齐，面板长开时淡去
            if (appearance != null) {
                val faceBackground = appearance.background
                Box(
                    Modifier
                        .layout { measurable, constraints ->
                            val (w, h) = faceSize() ?: (1 to 1)
                            val placeable = measurable.measure(Constraints.fixed(w, h))
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.placeWithLayer(0, 0) {
                                    val g = geometry()
                                    if (g == null) {
                                        alpha = 0f
                                        return@placeWithLayer
                                    }
                                    val k = g.rect.width / w
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = k
                                    scaleY = k
                                    translationX = g.rect.left
                                    translationY = g.rect.top
                                    alpha = dialogFaceAlpha(g.size)
                                    shape = MorphSheetClipShape(
                                        Rect(0f, 0f, g.rect.width / k, g.rect.height / k), g.top / k, g.bottom / k, g.smooth,
                                    )
                                    clip = true
                                }
                            }
                        },
                ) {
                    if (faceBackground != null) Box(Modifier.matchParentSize(), content = faceBackground)
                    MorphFaceContent(
                        appearance,
                        overlayElementTitle,
                        Modifier
                            .matchParentSize()
                            .onGloballyPositioned { overlayElementTitle.root = it }
                            .drawWithContent {
                                drawContent()
                                // 按压压暗、压在元素上的装饰：元素那一端和元素自己一样
                                val tint = appearance.highlight()
                                if (tint.alpha > 0f) drawRect(tint)
                                val decoration = appearance.decoration
                                if (decoration != null) clipRect { decoration() }
                            },
                    )
                }
                // 共享字：元素里那一行一路飞成对话框标题
                Spacer(Modifier.fillMaxSize().drawBehind { drawFlight() })
            }
        }
    }
}

/** 同窗口对话框的状态与动画（两条路共用一份，打开那一刻定下走哪条）。 */
@Stable
private class InWindowDialogMotion {
    var lastShow = false

    /** 从元素长出来（打开那一刻定下）；展开着丢了元素时当场改成标准动效。 */
    var fromElement by mutableStateOf(false)

    /** 覆盖层组合着（打开到收起演完）。 */
    var visible by mutableStateOf(false)
    var closing = false

    // ── 标准动效（照 miuix）：进度 0 → 1，遮罩单独一条 ──
    val enter = Animatable(0f)
    val dim = Animatable(0f)

    // ── 从元素长出来 ──

    /**
     * 覆盖层正替元素画着它。元素藏不藏读它，覆盖层画不画也读它：
     * 两边在同一个窗口、读同一份状态，打开那一帧一个藏一个出，收起落定那一帧一个停一个回来。
     */
    var coversElement by mutableStateOf(false)

    /** 收起时元素已经不在了、对话框又还没展开：原地淡出，不再往回缩。 */
    var lost by mutableStateOf(false)

    /** 对话框排好后的位置（覆盖层坐标）。 */
    var end by mutableStateOf<Rect?>(null)

    /** 最后一次看到的元素位置：元素在收起途中没了时用它把这一帧画完。 */
    var lastStart: Rect? = null

    // 参考顶栏圆钮变菜单（CouiMenuMotion）：中心与尺寸各走一根弹簧，展开时中心先到、尺寸随后舒展；
    // 收起两者同一根临界阻尼弹簧，同步缩回元素
    val center = Animatable(0f)
    val size = Animatable(0f)
    val fade = Animatable(1f)

    /** 跟手返回：此刻的进度都要乘上它的 factor。 */
    val back = PullBack { closing }
    val centerProgress: Float get() = center.value * back.factor
    val sizeProgress: Float get() = size.value * back.factor
    val enterProgress: Float get() = enter.value * back.factor
    val dimProgress: Float get() = dim.value * back.factor

    val settled: Boolean
        get() = !center.isRunning && !size.isRunning && center.value == 1f && size.value == 1f && back.amount == 0f

    /** 差不多展开了：标准动效和变形在这一帧画出来是同一个样子。 */
    val nearlySettled: Boolean
        get() = abs(centerProgress - 1f) < 0.02f && abs(sizeProgress - 1f) < 0.02f

    fun frame(start: Rect, end: Rect): Rect {
        val c = androidx.compose.ui.geometry.lerp(start.center, end.center, centerProgress)
        val s = sizeProgress
        val w = lerp(start.width, end.width, s).coerceAtLeast(0f)
        val h = lerp(start.height, end.height, s).coerceAtLeast(0f)
        return Rect(c.x - w / 2f, c.y - h / 2f, c.x + w / 2f, c.y + h / 2f)
    }
}

private class MorphGeometry(
    val rect: Rect,
    val end: Rect,
    val top: Float,
    val bottom: Float,
    val size: Float,
    /** 圆角曲线：元素是圆弧时从 0 起步，终态是 miuix 平滑圆角。 */
    val smooth: Float,
)

/**
 * 退场途中的对话框不再收按下、也不再出现在无障碍树里：已经点过「确定」的按钮在收起动画里再点一下，
 * 不能把操作再做一遍。按下在最早一轮就吃掉，里面的按钮收不到。
 */
private fun Modifier.closingInert(show: Boolean): Modifier =
    if (show) this else this.clearAndSetSemantics {}.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }

/** miuix 的 DecelerateEasing(factor)：和 Android DecelerateInterpolator 同一条曲线。 */
private class DecelerateEasing(private val factor: Float) : Easing {
    override fun transform(fraction: Float): Float = 1f - (1f - fraction).pow(2f * factor)
}

// 标准动效：照 miuix 0.9.5 DialogMotion.Default（enterSpec / exitSpec / dimEnterSpec）
private val EnterSpring = responseSpring(damping = 0.82f, response = 0.3f)
private val LargeEnterSpring = responseSpring(damping = 0.8f, response = 0.3f)
private val ExitSpec = tween<Float>(200, easing = DecelerateEasing(1.5f))
private val DimEnterSpec = tween<Float>(300, easing = DecelerateEasing(1.5f))

// 从元素长出来：对话框比菜单大、走得远，比菜单的 0.25 / 0.40 稍慢一点、Q 弹收一点
private val OpenCenterSpring = responseSpring(damping = 0.9f, response = 0.32f)
private val OpenSizeSpring = responseSpring(damping = 0.86f, response = 0.42f)
// 收起用临界阻尼、中心和尺寸同一根：冲过头再回来的话，交还那几帧就是两份错开的元素
private val CloseSpring = responseSpring(damping = 1f, response = 0.3f)

// 跟手返回确认后，标准退场接着手势的速度走
private val BackExitSpring = responseSpring(damping = 1f, response = 0.25f)

/** 跟手返回确认时交给收起的进度速度上限（每秒）。 */
private const val MaxBackProgressVelocity = 3f

/** 交还元素时面板中心离元素中心最多差这么多屏幕像素。 */
private const val HandoffPx = 0.75f

/** 面板在元素外观底下淡入完的尺寸进度：远早于元素外观开始变淡，中途不透底。 */
private const val PanelFadeIn = 0.05f

/** 面板底色从元素那块底的颜色换成对话框底色用掉的尺寸进度。 */
private const val ColorBlend = 0.35f

/**
 * 元素那一端（除共享字以外）淡出、对话框内容淡入：两段有重叠（0.12..0.35），任何一帧两者透明度之和都不小于一半，
 * 中间不出现只剩面板的空档；共享字全程看得见。
 */
internal fun dialogFaceAlpha(size: Float): Float = 1f - smooth(size / 0.35f)

internal fun dialogContentAlpha(size: Float): Float = smooth((size - 0.12f) / 0.4f)

/** 元素不在了时原地淡出的时长。 */
private const val LostFadeMs = 180
