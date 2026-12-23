package com.xjtu.toolbox.agent

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.ui.glass.LocalContainerTopInset
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/** 卡片的四档：只有输入栏、小窗、大半屏、铺满。 */
internal enum class PidaiDetent { BAR, PEEK, HALF, FULL }

/** 四档各多高（像素），从矮到高。键盘弹出、输入栏长高时整组重算，档位不变。 */
internal class PidaiPanelHeights(bar: Float, window: Float, room: Float) {
    private val stops: FloatArray

    init {
        val full = room.coerceAtLeast(bar)
        val peek = (window * 0.46f).coerceIn(bar, full)
        val half = (window * 0.72f).coerceIn(peek, full)
        stops = floatArrayOf(bar, peek, half, full)
    }

    /** 第 [level] 档的高度，两档之间按比例。 */
    fun at(level: Float): Float {
        val l = level.coerceIn(0f, 3f)
        val i = l.toInt().coerceAtMost(2)
        return lerp(stops[i], stops[i + 1], l - i)
    }

    fun levelAt(height: Float): Float {
        for (i in 0..2) {
            if (height > stops[i + 1]) continue
            val span = stops[i + 1] - stops[i]
            return if (span < 1f) i.toFloat() else i + ((height - stops[i]) / span).coerceIn(0f, 1f)
        }
        return 3f
    }

    /** 松手后停在哪一档：按速度再走一小段，取最近的，不低于 [floor]。[velocity] 向下为正。 */
    fun settle(level: Float, velocity: Float, floor: PidaiDetent): PidaiDetent {
        val aim = at(level) - velocity * 0.12f
        return PidaiDetent.entries.filter { it >= floor }.minBy { abs(at(it.ordinal.toFloat()) - aim) }
    }
}

/** 这张卡片开着多少、在哪一档。每个窗口一份，挂在小岱的舞台上。 */
@Stable
internal class PidaiPanelState {
    val agent = AgentPanelState()

    /** 从底栏（或屏幕边的小岱）长成卡片走了几成：0 还是底栏，1 完全是卡片。 */
    val open = Animatable(0f)
    val level = Animatable(0f)
    var target by mutableStateOf(PidaiDetent.BAR)

    /** 往下拽过头的那一截（像素），松手时够远就收起。 */
    val pull = Animatable(0f)

    /** 布局时算出来的：四档高度、卡片长成后的位置。 */
    var heights = PidaiPanelHeights(0f, 0f, 0f)
    var settled = Rect.Zero

    /** 长出来之前在哪（底栏或屏幕边的小岱）。 */
    var from = Rect.Zero

    /** 卡片上沿（窗口像素）。 */
    var top by mutableFloatStateOf(0f)

    /** 收完之后复位，下次打开又是一条输入栏。卡片收完就离开组合了，所以由外面调。 */
    suspend fun reset() {
        target = PidaiDetent.BAR
        level.snapTo(0f)
        agent.collapsed = true
    }

    suspend fun moveTo(detent: PidaiDetent, velocity: Float = 0f) {
        target = detent
        level.animateTo(detent.ordinal.toFloat(), spring(dampingRatio = 0.86f, stiffness = 380f), velocity)
    }
}

/**
 * 小岱的输入框和回答窗：同一张卡片。打开时从 [origin]（底栏本体，或子页边上的小岱）长成一条输入栏，跟着键盘走；
 * 发出去以后往上长成小窗，再往上拉是大半屏、铺满。点空白处、按返回、往下拽过头都收回去。
 *
 * [figure] 是站在卡片上沿的小岱：从 [figureOrigin] 走到卡片右上角，卡片顶到屏幕上沿时隐去。位置都是窗口坐标，
 * 在布局阶段读。[floor] 是这次最矮能收到哪一档。
 */
@Composable
internal fun PidaiInputPanel(
    state: PidaiPanelState,
    visible: Boolean,
    origin: () -> Rect?,
    figureOrigin: () -> Rect?,
    figure: @Composable (room: () -> Float) -> Unit,
    onDismiss: () -> Unit,
    floor: PidaiDetent = PidaiDetent.BAR,
    content: @Composable () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    if (visible) BackHandler(onBack = { dismiss() })
    LaunchedEffect(visible) {
        if (visible) {
            state.pull.snapTo(0f)
            state.open.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 420f))
        } else {
            keyboard?.hide()
            state.open.animateTo(0f, spring(dampingRatio = 1f, stiffness = 520f))
        }
    }
    val collapsed by remember(state) { derivedStateOf { state.level.value < 0.04f } }
    SideEffect {
        state.agent.collapsed = collapsed
        state.agent.expand = { full ->
            val to = if (full) PidaiDetent.FULL else PidaiDetent.PEEK
            // 展开是要看内容，键盘先让开
            keyboard?.hide()
            if (state.target < to) scope.launch { state.moveTo(to) }
        }
    }
    LaunchedEffect(floor) { if (state.target < floor) state.moveTo(floor) }

    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val nav = WindowInsets.navigationBars
    val status = WindowInsets.statusBars
    val gap = with(density) { 8.dp.toPx() }
    val side = with(density) { 12.dp.toPx() }
    val maxWidth = with(density) { 640.dp.toPx() }
    val minBar = with(density) { 52.dp.toPx() }
    val perch = with(density) { PERCH_BOX.toPx() }

    /** 卡片此刻的位置，[width]、[height] 是窗口大小。 */
    fun card(width: Float, height: Float): Rect {
        val bottom = height - maxOf(ime.getBottom(density), nav.getBottom(density)) - gap
        state.heights = PidaiPanelHeights(
            bar = maxOf(state.agent.composerHeight.toFloat(), minBar),
            window = height,
            room = bottom - status.getTop(density) - gap,
        )
        val h = state.heights.at(state.level.value)
        val w = minOf(width - 2 * side, maxWidth)
        val end = Rect((width - w) / 2, bottom - h, (width + w) / 2, bottom)
        state.settled = end
        val p = state.open.value
        val from = origin() ?: Rect(end.left, end.bottom - minBar, end.right, end.bottom)
        state.from = from
        val pull = state.pull.value
        return Rect(
            lerp(from.left, end.left, p), lerp(from.top, end.top, p) + pull,
            lerp(from.right, end.right, p), lerp(from.bottom, end.bottom, p) + pull,
        )
    }

    Box(Modifier.fillMaxSize()) {
        // 只有输入栏时不压暗页面，但点页面仍是收起
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = 0.32f * state.open.value.coerceIn(0f, 1f) * state.level.value.coerceIn(0f, 1f)) }
                .pointerInput(Unit) { detectTapGestures { dismiss() } }
                .semantics {
                    contentDescription = "收起小岱"
                    onClick { dismiss(); true }
                },
        )
        val paper by animateColorAsState(
            if (collapsed) MiuixTheme.colorScheme.surfaceContainer else MiuixTheme.colorScheme.surface, label = "pidaiPanelPaper",
        )
        val shape = RoundedCornerShape(28.dp)
        val currentFloor by rememberUpdatedState(if (state.agent.pinned) maxOf(floor, PidaiDetent.PEEK) else floor)
        val drag = rememberDraggableState { delta ->
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                val heights = state.heights
                val lowest = heights.at(currentFloor.ordinal.toFloat())
                val now = heights.at(state.level.value)
                val overshoot = state.pull.value
                if (overshoot > 0f || now - delta < lowest) {
                    // 到底了还往下拽：整张跟着往下走一点
                    state.level.snapTo(currentFloor.ordinal.toFloat())
                    val next = overshoot + (delta - (now - lowest)) * 0.5f
                    state.pull.snapTo(next.coerceAtLeast(0f))
                } else {
                    state.level.snapTo(heights.levelAt(now - delta))
                }
            }
        }
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val r = card(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    val placeable = measurable.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(0), r.height.roundToInt().coerceAtLeast(0)))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(r.left.roundToInt(), r.top.roundToInt()) }
                }
                // 刚从底栏长出来的那一小段叠着渐显，之后底栏就藏起来了（见 PidaiStageHost）
                .graphicsLayer { alpha = (state.open.value / PANEL_COVERS_DOCK).coerceIn(0f, 1f) }
                .shadow(14.dp, shape)
                .clip(shape)
                .background(paper)
                // 深色下卡片和页面都接近黑，靠这圈细边分开
                .border(1.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.1f), shape)
                // 卡片上没被里面吃掉的点按别漏到后面的遮罩上
                .pointerInput(Unit) { detectTapGestures { } }
                .draggable(
                    orientation = Orientation.Vertical,
                    state = drag,
                    onDragStopped = { velocity ->
                        if (state.pull.value > with(density) { 28.dp.toPx() } || state.pull.value > 0f && velocity > 1_400f) {
                            dismiss()
                        } else {
                            launch { state.pull.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)) }
                            val to = state.heights.settle(state.level.value, velocity, currentFloor)
                            if (to > PidaiDetent.BAR) keyboard?.hide()
                            state.moveTo(to)
                        }
                    },
                ),
        ) {
            Box(
                Modifier
                    // 内容一直按长成后的大小排版，长的过程只是露出更多，不逐帧重排
                    .layout { measurable, constraints ->
                        val r = state.settled
                        val placeable = measurable.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(0), r.height.roundToInt().coerceAtLeast(0)))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.place((constraints.maxWidth - placeable.width) / 2, constraints.maxHeight - placeable.height)
                        }
                    }
                    .graphicsLayer { alpha = ((state.open.value - 0.3f) / 0.6f).coerceIn(0f, 1f) }
                    // 系统栏和键盘由卡片整张让开了，里面不再让一次
                    .consumeWindowInsets(WindowInsets.systemBars.union(WindowInsets.ime).union(WindowInsets.displayCutout)),
            ) {
                CompositionLocalProvider(
                    LocalAgentPanel provides state.agent,
                    LocalContainerTopInset provides if (collapsed) 0.dp else HandleHeight,
                ) { content() }
            }
            if (!collapsed) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.4f)),
                )
            }
        }
        // 小岱站在卡片上沿靠右；往上没地方站了就隐去
        val room: () -> Float = { ((state.top - status.getTop(density)) / perch * 2f - 1f).coerceIn(0f, 1f) }
        Box(
            Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints())
                val r = card(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                state.top = r.top
                // 一直踩着卡片上沿走；出发时和站位差的那一点路上补齐
                val stand = Offset(r.right - gap - placeable.width, r.top - placeable.height)
                val start = Offset(state.from.right - gap - placeable.width, state.from.top - placeable.height)
                val off = (figureOrigin()?.topLeft ?: start) - start
                val at = stand + off * (1f - state.open.value)
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(at.x.roundToInt(), at.y.roundToInt()) }
            },
        ) { figure(room) }
    }
}

/** 长出来多少之后卡片已经盖严了底栏，底栏可以藏起来。 */
internal const val PANEL_COVERS_DOCK = 0.12f

/** 卡片顶上把手那一截的高度：页面经 [LocalContainerTopInset] 让开它。 */
private val HandleHeight = 22.dp
