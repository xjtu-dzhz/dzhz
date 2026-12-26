package com.xjtu.toolbox.ui.overlay

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.style.TextAlign
import com.xjtu.toolbox.ui.components.LocalPageVisible
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xjtu.toolbox.platform.LocalWindowCornerRadiusPx
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.OnSheet
import com.xjtu.toolbox.ui.components.addContinuousRoundRect
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 圆角底部面板：四周留一道边浮在屏幕底部，下面两角跟着屏幕自己的圆角走。
 * 内容高的先停在大半屏，往上拉时边距收掉、铺到顶；往下拖或甩下去收起，返回手势跟手。
 *
 * 内容要滚动时自己带滚动容器。平时画在主窗口的 [OverlayHost] 里；没有宿主时（桌面端、别的窗口里）自己另开一个窗口。
 * 所在页面被切走时跟着消失，切回来还在。屏幕圆角读 [LocalWindowCornerRadiusPx]，没给时用固定圆角。
 *
 * @param modifier 挂在整张面板外面，画出来的东西不会被面板的圆角裁掉
 * @param halfFirst 内容高时先停在大半屏。底部有固定按钮的、一打开就要打字的给 false，不然按钮在屏幕外面
 * @param sideMargin 内容离面板左右边多远；内容自己带边距的给 0
 * @param dim 背后要不要压暗
 */
@Composable
fun RoundSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    title: String? = null,
    summary: String? = null,
    modifier: Modifier = Modifier,
    allowDismiss: Boolean = true,
    halfFirst: Boolean = true,
    backgroundColor: Color = LayerColors.sheet,
    sideMargin: Dp = 20.dp,
    dim: Boolean = true,
    content: @Composable () -> Unit,
) {
    val state = remember { RoundSheetState() }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismissRequest)
    val ownWindow = rememberOverlayHost() == null
    SideEffect {
        state.density = density.density
        state.scope = scope
        state.allowDismiss = allowDismiss
        state.halfFirst = halfFirst
        state.requestDismiss = { dismiss() }
    }
    LaunchedEffect(show) { if (show) state.open() else state.close() }
    TrackOpenDrawer(show, separateWindow = ownWindow)
    if (!show && !state.present) return
    // 覆盖层在窗口根部，页面切走了它不会跟着走
    if (!LocalPageVisible.current.value) return

    val panel: @Composable BoxScope.() -> Unit = { RoundSheetPanel(state, show, title, summary, backgroundColor, sideMargin, modifier, content) }
    if (ownWindow) {
        Dialog({ if (allowDismiss) dismiss() }, DialogProperties(usePlatformDefaultWidth = false)) {
            OverlayHost { SheetLayer(state, show, allowDismiss, Color.Transparent, { dismiss() }, panel) }
        }
    } else {
        SheetLayer(state, show, allowDismiss, if (dim) MiuixTheme.colorScheme.windowDimming else Color.Transparent, { dismiss() }, panel)
    }
}

@Composable
private fun SheetLayer(
    state: RoundSheetState,
    show: Boolean,
    allowDismiss: Boolean,
    scrim: Color,
    dismiss: () -> Unit,
    panel: @Composable BoxScope.() -> Unit,
) {
    val back = remember(state) { state.backGesture() }
    // 确认返回以后还开着：调用方没答应，回到原来那一档
    LaunchedEffect(state.asked) { if (state.asked > 0 && show) back.onCancelled() }
    OverlayLayer(
        interactive = show,
        scrim = { scrim.copy(alpha = scrim.alpha * state.scrimFraction) },
        onOutsideTap = { if (allowDismiss) dismiss() },
        onBack = { if (allowDismiss) dismiss() },
        backGesture = back.takeIf { allowDismiss },
        coversNotices = false,
        content = panel,
    )
}

@Composable
private fun RoundSheetPanel(
    state: RoundSheetState,
    show: Boolean,
    title: String?,
    summary: String?,
    backgroundColor: Color,
    sideMargin: Dp,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val screenCorner = LocalWindowCornerRadiusPx.current
    val topInset = WindowInsets.statusBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
    val ime = WindowInsets.ime
    val shape = remember(state) { RoundSheetShape(state) }
    val connection = remember(state) { state.nestedScrollConnection() }
    val pane = title ?: "弹层"
    Layout(
        content = {
            Column(
                modifier
                    .graphicsLayer {
                        val f = state.frame
                        alpha = if (f == null) 0f else 1f
                        if (f != null) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = f.scale
                            scaleY = f.scale
                            translationX = f.left
                            translationY = f.top
                        }
                        this.shape = shape
                        clip = true
                    }
                    // 底色铺到面板此刻的高度：内容刚变矮时面板还高一点，不能露出后面
                    .drawBehind { drawRect(backgroundColor, size = Size(size.width, state.frame?.naturalHeight ?: size.height)) }
                    .semantics { paneTitle = pane }
                    .overlayInitialFocus(show)
                    .pointerInput(state) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tracker = VelocityTracker()
                            // 面板跟着手走，手指在它自己的坐标里几乎不动：速度按累计位移算
                            var travelled = 0f
                            var moved = 0L
                            fun follow(change: PointerInputChange, dy: Float) {
                                change.consume()
                                travelled += dy
                                moved = change.uptimeMillis
                                tracker.addPosition(change.uptimeMillis, Offset(0f, travelled))
                                state.dragBy(-dy)
                            }
                            var over = 0f
                            val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, dy ->
                                change.consume()
                                over = dy
                            } ?: return@awaitEachGesture
                            state.beginDrag()
                            follow(drag, over)
                            if (verticalDrag(drag.id) { follow(it, it.positionChange().y) }) {
                                // 停住时没有新的移动，算出来还是停之前的速度：停够久再放，不当成甩
                                val up = currentEvent.changes.firstOrNull()?.uptimeMillis ?: moved
                                state.release(if (up - moved > STILL_MS) 0f else -tracker.calculateVelocity().y)
                            } else {
                                state.release(0f)
                            }
                        }
                    }
                    .nestedScroll(connection)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    // 键盘弹出时整张面板已经让开，里面的内容不用再让一次
                    .consumeWindowInsets(WindowInsets.ime),
            ) {
                SheetHandle()
                if (title != null) {
                    Text(
                        title,
                        Modifier.align(Alignment.CenterHorizontally).padding(start = 24.dp, end = 24.dp, bottom = if (summary == null) 14.dp else 6.dp),
                        style = MiuixTheme.textStyles.title4,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (summary != null) {
                    Text(
                        summary,
                        Modifier.align(Alignment.CenterHorizontally).padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = sideMargin).padding(bottom = 16.dp)) {
                    OnSheet { content() }
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val bottom = constraints.maxHeight - ime.getBottom(this)
        val available = (bottom - topInset.getTop(this)).coerceAtLeast(1)
        val panelWidth = minOf(width, MorphSheetDefaults.MaxWidth.roundToPx())
        val placeable = measurables.single().measure(Constraints(panelWidth, panelWidth, 0, available))
        val wide = panelWidth < width
        layout(width, constraints.maxHeight) {
            state.place(
                content = placeable.height.toFloat(),
                available = available.toFloat(),
                bottom = bottom.toFloat(),
                left = (width - panelWidth) / 2f,
                width = panelWidth.toFloat(),
                // 平板、横屏上面板不挨着屏幕两角
                // 键盘升起来下面两角就不挨着屏幕了，随它一点点收成普通圆角
                screenCorner = if (wide) 0f else screenCorner * (1f - ime.getBottom(this@Layout) / CornerFade.toPx()).coerceIn(0f, 1f),
            )
            placeable.place(0, 0)
        }
    }
}

/** 顶上的横杠：按住它（接着拖也算）变长、变粗、颜色加深，松手缩回。只看触摸、不拦截，拖动仍归面板。 */
@Composable
internal fun SheetHandle() {
    var held by remember { mutableStateOf(false) }
    // 长和粗各走各的弹簧：按下先鼓起来、慢半拍再伸长；松手先收短，粗细最后弹一小下
    val target = if (held) 1f else 0f
    val thick by animateFloatAsState(
        target, if (held) spring(0.5f, 900f, 0.001f) else spring(0.45f, 320f, 0.001f),
    )
    val long by animateFloatAsState(
        target, if (held) spring(0.55f, 260f, 0.001f) else spring(0.75f, 520f, 0.001f),
    )
    val color = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(HandleArea)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    held = true
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.id == down.id && it.pressed })
                    } finally {
                        held = false
                    }
                }
            }
            .drawBehind {
                val w = lerp(HandleWidth.toPx(), HandleWidthHeld.toPx(), long)
                val h = lerp(HandleHeight.toPx(), HandleHeightHeld.toPx(), thick)
                drawRoundRect(
                    color.copy(alpha = lerp(0.2f, 0.35f, thick.coerceIn(0f, 1f))),
                    Offset((size.width - w) / 2f, (size.height - h) / 2f), Size(w, h), CornerRadius(h / 2f),
                )
            },
    )
}

/** 手指停了这么久就算停住（毫秒）。 */
private const val STILL_MS = 40L

/** 键盘升起这么高时，面板下面两角收完。 */
private val CornerFade = 96.dp

private val HandleArea = 26.dp
private val HandleWidth = 45.dp
private val HandleWidthHeld = 50.dp
private val HandleHeight = 4.dp
private val HandleHeightHeld = 7.dp

/** 面板的高度、拖动与收放。[rise] 是露出的高度，0 = 收在底下。 */
@Stable
internal class RoundSheetState {
    var rise by mutableFloatStateOf(0f)
        private set
    private var place by mutableStateOf<Place?>(null)

    /** 还在组合里：收起动画演完才为 false。 */
    var present by mutableStateOf(false)
        private set

    lateinit var scope: CoroutineScope
    var density = 1f
    var allowDismiss = true
    var halfFirst = true
    var requestDismiss: () -> Unit = {}

    private var job: Job? = null
    private var velocity = 0f
    private var target = 0f
    private var opened = false
    private var dragging = false

    /** 没有阻力的话，手指此刻该把面板带到多高。面板的位置只由它决定，和快慢无关。 */
    private var raw = 0f

    /** 这次拖动前停着的那一档。 */
    private var from = 0f
    private var backFrom = 0f

    private data class Place(
        val detents: RoundSheetDetents, val available: Float, val bottom: Float, val left: Float, val width: Float, val screenCorner: Float,
    )

    val frame: RoundSheetFrame?
        get() = place?.let { RoundSheetGeometry.frame(rise, it.detents, it.bottom, it.left, it.width, density) }

    val screenCorner: Float get() = place?.screenCorner ?: 0f

    val scrimFraction: Float
        get() = place?.let { (rise / it.detents.lowest).coerceIn(0f, 1f) } ?: 0f

    // 内容此刻真正的高度，和面板正按多高来画：内容自己在动时后者紧跟、差一点点
    private var content = 0f
    private var shown = 0f
    private var following: Job? = null

    /**
     * 每次布局报一次尺寸。面板自己不另演一遍，谁先动听谁的：
     * - 键盘升降（[bottom] 在变）：高度、位置当场跟上，不加弹簧；
     * - 内容变高变矮：底边不动，上沿紧跟着内容走（见 [follow]）。
     */
    fun place(content: Float, available: Float, bottom: Float, left: Float, width: Float, screenCorner: Float) {
        val old = place
        this.content = content
        if (old == null || !opened || dragging || bottom != old.bottom) {
            following?.cancel()
            shown = content
        } else if (abs(content - shown) > 0.5f && following?.isActive != true) {
            following = scope.launch { follow() }
        }
        update(Place(RoundSheetGeometry.detents(shown, available, halfFirst), available, bottom, left, width, screenCorner))
    }

    private fun update(next: Place) {
        val old = place
        if (next == old) return
        place = next
        if (old == null || !opened || dragging || old.detents == next.detents) return
        val stop = if (target == old.detents.large && old.detents.medium != null) next.detents.large else next.detents.lowest
        if (stop == target) return
        // 正在滑上来或弹回去：接着走，换个终点；停着就直接到
        if (job?.isActive == true) animate(stop, velocity) else {
            target = stop
            rise = stop
        }
    }

    /** 临界阻尼地追内容的高度：内容自己在动时稳稳落后 [FOLLOW_LAG_SECONDS]，突然变时是一小段过渡，都不过头。 */
    private suspend fun follow() {
        val w = 2f / FOLLOW_LAG_SECONDS
        var speed = 0f
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
            last = now
            val gap = shown - content
            val k = speed + w * gap
            val fade = exp(-w * dt)
            val nextGap = (gap + k * dt) * fade
            speed = (speed - w * k * dt) * fade
            val done = abs(nextGap) < 0.5f && abs(speed) < 20f
            shown = if (done) content else content + nextGap
            place?.let { update(it.copy(detents = RoundSheetGeometry.detents(shown, it.available, halfFirst))) }
            if (done) return
        }
    }

    suspend fun open() {
        present = true
        // 先量出高度再滑上来
        val detents = snapshotFlow { place }.first { it != null }!!.detents
        opened = true
        run(detents.lowest, velocity)
    }

    suspend fun close() {
        if (!present) return
        opened = false
        run(0f, velocity.coerceAtMost(0f))
        following?.cancel()
        present = false
        place = null
    }

    fun beginDrag() {
        job?.cancel()
        dragging = true
        // 回落途中又抓住：从此刻看得见的位置接着拖
        raw = pull?.unresist(rise) ?: rise
        from = target
        velocity = 0f
    }

    /** 往上为正。 */
    fun dragBy(delta: Float) {
        if (!dragging) beginDrag()
        val pull = pull ?: return
        raw += delta
        rise = pull.resist(raw).coerceAtLeast(0f)
    }

    private val pull: RoundSheetPull?
        get() = place?.detents?.let { RoundSheetPull(it, allowDismiss, MAX_PULL_DP * density) }

    /** 收不收起、停哪一档看手指（拖了多远、甩多快）；接下来那一程从面板自己的速度走起，不会往外再窜一截。 */
    fun release(speed: Float) {
        if (!dragging) return
        dragging = false
        val detents = place?.detents ?: return
        if (!opened) return
        val stop = if (raw > detents.large) detents.large
            else RoundSheetGeometry.settle(raw.coerceAtLeast(0f), speed, from, detents, allowDismiss, density)
        val own = speed * (pull?.give(raw) ?: 1f)
        velocity = own
        if (stop == 0f) requestDismiss() else animate(stop, own, byHand = true)
    }

    private fun animate(to: Float, speed: Float, byHand: Boolean = false) {
        job?.cancel()
        job = scope.launch { spring(to, speed, byHand) }
    }

    private suspend fun run(to: Float, speed: Float) {
        job?.cancel()
        coroutineScope {
            val running = launch { spring(to, speed) }
            job = running
            running.join()
        }
    }

    private suspend fun spring(to: Float, speed: Float, byHand: Boolean = false) {
        target = to
        val top = place?.detents?.large ?: Float.MAX_VALUE
        val lifted = rise > top
        val fast = byHand && !lifted && abs(speed) >= RoundSheetGeometry.FAST_DP * density
        AnimationState(rise, speed).animateTo(
            to,
            // 0.344 秒的临界阻尼；只有手指甩得快才带一点回弹，收起不回弹
            spring(if (fast && to > 0f) 0.8f else 1f, STIFFNESS, 0.5f),
        ) {
            // 甩上去冲过最高一档的那点回弹也有阻尼，不会甩多快冲多高
            rise = if (!lifted && value > top) top + RoundSheetGeometry.rubber(value - top, pull?.above ?: 0f) else value.coerceAtLeast(0f)
            this@RoundSheetState.velocity = this.velocity
        }
        velocity = 0f
    }

    /** 返回手势确认、问过调用方几次「关吗」。 */
    var asked by mutableIntStateOf(0)
        private set

    fun backGesture() = object : OverlayBackGesture {
        override fun onStarted() {
            job?.cancel()
            backFrom = rise
        }

        override fun onProgress(progress: Float) {
            rise = backFrom * (1f - BACK_REACH * progress)
        }

        override fun onCancelled() {
            if (opened) animate(target.takeIf { it > 0f } ?: backFrom, 0f)
        }

        override fun onCommitted(velocity: Float) {
            this@RoundSheetState.velocity = -velocity * BACK_REACH * backFrom
            asked++
        }
    }

    /** 内容往上滚之前先把面板拉到顶；内容滚到头还往下拖，就拖面板。 */
    fun nestedScrollConnection() = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val detents = place?.detents ?: return Offset.Zero
            if (source != NestedScrollSource.UserInput || available.y >= 0f || rise >= detents.large - 0.5f) return Offset.Zero
            dragBy(-available.y)
            return Offset(0f, available.y)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            dragBy(-available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!dragging) return Velocity.Zero
            val detents = place?.detents ?: return Velocity.Zero
            // 刚好拉到顶还在往上甩：速度留给内容接着滚
            if (rise >= detents.large - 0.5f && available.y < 0f) {
                release(0f)
                return Velocity.Zero
            }
            release(-available.y)
            return available
        }
    }

    private companion object {
        const val STIFFNESS = 333.3f
        const val BACK_REACH = 0.3f

        /** 内容自己在动时面板落后多久（秒）：看得出有分量，又不拖尾。 */
        const val FOLLOW_LAG_SECONDS = 0.08f

        /** 越拉越难的那几种，最多拉出这么远。 */
        const val MAX_PULL_DP = 100f
    }
}

/** 面板的轮廓：上面两角固定，下面两角和屏幕圆角同心。画在缩放前的坐标里。 */
private class RoundSheetShape(private val state: RoundSheetState) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val frame = state.frame ?: return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
        val height = frame.naturalHeight
        val top = RoundSheetDefaults.TopCorner.toPx() / frame.scale
        val bottom = RoundSheetGeometry.bottomCorner(state.screenCorner, frame.inset, RoundSheetDefaults.BottomCorner.toPx()) / frame.scale
        // 每次都要新建：安卓按 Path 是不是同一个对象判断轮廓变没变，复用的话裁剪停在第一次的样子
        Outline.Generic(Path().apply { addContinuousRoundRect(Rect(0f, 0f, size.width, height), top, bottom) })
    }
}

internal object RoundSheetDefaults {
    val TopCorner = 38.dp

    /** 读不到屏幕圆角时下面两角用它。 */
    val BottomCorner = 32.dp
}
