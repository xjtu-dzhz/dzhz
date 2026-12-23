package com.xjtu.toolbox.agent

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/** 卡片的四档：只有输入栏、小窗、大半屏、铺满。 */
internal enum class PidaiDetent { BAR, PEEK, HALF, FULL }

/** 四档各多高（像素），从矮到高。键盘弹出、输入栏长高时整组重算，档位不变。 */
internal class PidaiPanelHeights(composer: Float, window: Float, room: Float) {
    private val stops: FloatArray

    init {
        // 键盘弹出后可能连输入栏都放不下（横屏、带图又好几行）：不超出屏幕，上面被裁掉的是附件那一截
        val full = room.coerceAtLeast(1f)
        val bar = composer.coerceAtMost(full)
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

    /** 小岱跳起来（或从边上掉下来）到踩出这张卡片，走了几成：0 还在原处，1 踩住了。 */
    val fly = Animatable(0f)

    /** 卡片被踩、被戳得往下沉多少（像素）。 */
    val dip = Animatable(0f)

    /** 连戳时翻到卡片后面几成：1 是整只掉下去，负数是蹦起来。 */
    val tumble = Animatable(0f)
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
        agent.focusRequested = false
        agent.whisper = null
        tumble.snapTo(0f)
        dip.snapTo(0f)
        target = PidaiDetent.BAR
        level.snapTo(0f)
        agent.collapsed = true
    }

    /** 沉一下再弹回来。[force] 是 1 时约沉 9dp（[unit] 是 1dp 多少像素）。 */
    suspend fun sink(unit: Float, force: Float = 1f) =
        dip.animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 480f), initialVelocity = 330f * unit * force)

    /** 翻到卡片后面，过一会儿自己蹦上来。 */
    suspend fun fallOver() {
        try {
            tumble.animateTo(-0.22f, tween(110, easing = LinearOutSlowInEasing))
            tumble.animateTo(1f, tween(210, easing = FastOutLinearInEasing))
            delay(260)
            tumble.animateTo(-0.28f, tween(200, easing = LinearOutSlowInEasing))
            tumble.animateTo(0f, tween(130, easing = FastOutLinearInEasing))
        } finally {
            withContext(NonCancellable) { tumble.snapTo(0f) }
        }
    }

    suspend fun moveTo(detent: PidaiDetent, velocity: Float = 0f) {
        target = detent
        level.animateTo(detent.ordinal.toFloat(), spring(dampingRatio = 0.86f, stiffness = 380f), velocity)
    }
}

/**
 * 小岱的输入框和回答窗：同一张卡片，是小岱踩出来的。主界面上它蹦起来踩在底栏（[dock]）上，底栏一沉、弹开成一条
 * 输入栏；没有底栏的地方（[dock] 为 null）它从边上掉到屏幕底下，在落脚的地方砸出一条。踩住的那一刻才叫键盘，不然键盘先上来会把落脚的地方盖住。
 * 发出去以后往上长成小窗，再往上拉是大半屏、铺满。点空白处、按返回、往下拽过头都收回去。
 *
 * [figure] 是这只小岱：从 [figureOrigin] 出发，之后一直踩着卡片上沿，靠左还是靠右由 [onLeft] 定，卡片顶到屏幕上沿时隐去。
 * 位置都是窗口坐标，在布局阶段读。[onTakeOff]、[onLand] 是起跳和踩住的那一刻。[still] 为真时（朴素图标）没有这一段。
 * [floor] 是这次最矮能收到哪一档。
 */
@Composable
internal fun PidaiInputPanel(
    state: PidaiPanelState,
    visible: Boolean,
    dock: () -> Rect?,
    figureOrigin: () -> Rect?,
    figure: @Composable (room: () -> Float) -> Unit,
    onDismiss: () -> Unit,
    onLeft: Boolean = false,
    still: Boolean = false,
    onTakeOff: () -> Unit = {},
    onLand: () -> Unit = {},
    floor: PidaiDetent = PidaiDetent.BAR,
    content: @Composable () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    if (visible) BackHandler(onBack = { dismiss() })
    val dp = with(LocalDensity.current) { 1.dp.toPx() }
    LaunchedEffect(visible) {
        if (visible) {
            state.pull.snapTo(0f)
            if (still || state.open.value > 0f) {
                // 收到一半又点开：接着长回去，不重新跳一次
                launch { state.fly.animateTo(1f, tween(if (still) 0 else 160)) }
                onLand()
                state.open.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 420f))
                return@LaunchedEffect
            }
            onTakeOff()
            state.fly.animateTo(1f, tween(if (dock() == null) DROP_MS else HOP_MS, easing = LinearEasing))
            onLand()
            launch { state.sink(dp) }
            state.open.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 440f))
        } else {
            keyboard?.hide()
            // 从边上来的跳回边上；底栏那只就地站着，跟着卡片缩回底栏
            launch { if (dock() == null) state.fly.animateTo(0f, tween(BACK_MS, easing = LinearEasing)) }
            state.open.animateTo(0f, spring(dampingRatio = 1f, stiffness = 520f))
            if (dock() != null) state.fly.snapTo(0f)
        }
    }
    LaunchedEffect(state.agent.whisper) {
        if (state.agent.whisper == null) return@LaunchedEffect
        delay(WHISPER_MS)
        state.agent.whisper = null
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
            composer = maxOf(state.agent.composerHeight.toFloat(), minBar),
            window = height,
            room = bottom - status.getTop(density) - gap,
        )
        val h = state.heights.at(state.level.value)
        val w = minOf(width - 2 * side, maxWidth)
        val end = Rect((width - w) / 2, bottom - h, (width + w) / 2, bottom)
        state.settled = end
        val p = state.open.value
        // 砸出来的那一条从落脚的地方开始，比小岱略宽
        val spot = perch + 2 * gap
        val from = dock() ?: Rect(
            if (onLeft) end.left else end.right - spot, end.bottom - minBar,
            if (onLeft) end.left + spot else end.right, end.bottom,
        )
        state.from = from
        val pull = state.pull.value + state.dip.value
        val left = lerp(from.left, end.left, p)
        val right = lerp(from.right, end.right, p)
        // 键盘比卡片长得快时把卡片顶上去，不钻到键盘后面
        val base = minOf(lerp(from.bottom, end.bottom, p), end.bottom)
        return Rect(left, base - lerp(from.height, end.height, p), right, base).translate(0f, pull)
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
                .graphicsLayer {
                    alpha = (state.open.value / PANEL_COVERS_DOCK).coerceIn(0f, 1f)
                    // 不走离屏合成：那样投影会被图层边界切成方角
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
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
                fun standOn(card: Rect) = Offset(if (onLeft) card.left + gap else card.right - gap - placeable.width, card.top - placeable.height)
                val home = figureOrigin()?.topLeft ?: standOn(state.from)
                // 踩住之后一直踩着卡片上沿走；在底栏上时和站位差的那一点路上补齐
                val off = if (dock() == null) Offset.Zero else home - standOn(state.from)
                val ground = standOn(r) + off * (1f - state.open.value)
                // 踩住之前：横向匀速、竖向越掉越快，叠一道小抛物线
                val t = state.fly.value
                val at = Offset(lerp(home.x, ground.x, t), lerp(home.y, ground.y, t * t) - HOP.toPx() * PidaiMotion.hopArc(t))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(at.x.roundToInt(), at.y.roundToInt()) }
            }
                // 翻到卡片后面时，卡片上沿以下的不画
                .drawWithContent {
                    if (state.tumble.value <= 0f) drawContent()
                    else clipRect(left = -size.width, top = -size.height * 2, right = size.width * 2, bottom = size.height) { this@drawWithContent.drawContent() }
                }
                .graphicsLayer { translationY = state.tumble.value * size.height * 1.3f },
        ) { figure(room) }
    }
}

/** 在底栏上蹦多高、蹦一下多久；从边上掉下来、跳回去各多久。 */
private val HOP = 26.dp
private const val HOP_MS = 170
private const val DROP_MS = 230
private const val BACK_MS = 300

/** 小岱说的话在占位文字里停多久。 */
private const val WHISPER_MS = 3_800L

/** 长出来多少之后卡片已经盖严了底栏，底栏可以藏起来。 */
internal const val PANEL_COVERS_DOCK = 0.12f

/** 卡片顶上把手那一截的高度：页面经 [LocalContainerTopInset] 让开它。 */
private val HandleHeight = 22.dp
