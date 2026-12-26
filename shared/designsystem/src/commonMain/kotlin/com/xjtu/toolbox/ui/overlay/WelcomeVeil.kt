package com.xjtu.toolbox.ui.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.xjtu.toolbox.platform.LocalWindowCornerRadiusPx
import com.xjtu.toolbox.ui.components.SilkLight
import com.xjtu.toolbox.ui.components.SilkPalettes
import com.xjtu.toolbox.ui.components.addContinuousRoundRect
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import kotlin.math.max
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text

/**
 * 装完大版本第一次打开时的全屏过场：流光从中心漫开，浮出版本号和几句话，随后整片光收进首页的一张卡片里。
 * 只在大版本出现一次；轻触任何地方、按返回都能立刻进去，不碰它过几秒也会自己进去。要在 [OverlayHost] 里用。
 *
 * @param into 收进哪张卡片（窗口坐标）；没有或不在屏幕上时在原地淡掉
 * @param onEntered 已经进到首页，调用方把 [show] 置为 false
 */
@Composable
fun WelcomeVeil(
    show: Boolean,
    version: String,
    lines: List<String>,
    onEntered: () -> Unit,
    into: () -> Rect? = { null },
    intoCorner: Dp = 24.dp,
) {
    if (!show) return
    val entered by rememberUpdatedState(onEntered)
    val dark = LocalIsDarkTheme.current
    val state = remember { WelcomeState() }
    LaunchedEffect(Unit) { state.play(into) { entered() } }
    OverlayLayer(interactive = !state.leaving, zIndex = 10f, onBack = { state.enter() }) {
        VeilContent(state, version, lines, dark, intoCorner)
    }
}

@Composable
private fun VeilContent(state: WelcomeState, version: String, lines: List<String>, dark: Boolean, intoCorner: Dp) {
    val screenCorner = LocalWindowCornerRadiusPx.current
    val cardCorner = with(LocalDensity.current) { intoCorner.toPx() }
    val ink = if (dark) Color.White else Color(0xFF10131C)
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { state.host = it }
            .graphicsLayer {
                val rect = state.rect(size)
                alpha = state.veil
                shape = VeilShape(rect, lerp(screenCorner, cardCorner, state.fold))
                clip = true
            }
            .semantics {
                paneTitle = "更新完成"
                onClick("进入") { state.enter(); true }
            }
            .pointerInput(state) { detectTapGestures { state.enter() } },
    ) {
        SilkLight(
            if (dark) SilkPalettes.Dusk else SilkPalettes.Dawn,
            // 光跟着往卡片里收，卡片里看到的是整片光的缩影，不是切下来的一角
            Modifier.graphicsLayer {
                val rect = state.rect(size)
                val s = max(rect.width / size.width, rect.height / size.height).coerceAtMost(1f)
                scaleX = s
                scaleY = s
                translationX = rect.center.x - size.width / 2f
                translationY = rect.center.y - size.height / 2f
            },
            bloom = { state.bloom.value },
        )
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("岱宗盒子", Modifier.rising(state, 0), color = ink.copy(alpha = 0.6f), fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Text(version, Modifier.rising(state, 1), color = ink, fontSize = 84.sp, fontWeight = FontWeight.Light)
            lines.forEachIndexed { i, line ->
                Text(line, Modifier.rising(state, i + 2), color = ink.copy(alpha = 0.8f), fontSize = 16.sp, textAlign = TextAlign.Center)
            }
        }
        Text(
            "轻触进入", Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 40.dp).rising(state, lines.size + 3),
            color = ink.copy(alpha = 0.45f), fontSize = 14.sp,
        )
    }
}

/** 第 [order] 行字：一行接一行浮上来；离开时先一起淡掉。 */
private fun Modifier.rising(state: WelcomeState, order: Int): Modifier = graphicsLayer {
    val t = (state.words.value * WORDS_SPAN - order * WORDS_STEP).coerceIn(0f, 1f)
    val shown = 1f - (1f - t) * (1f - t) * (1f - t)
    alpha = shown * (1f - state.fold * 4f).coerceIn(0f, 1f)
    translationY = 28.dp.toPx() * (1f - shown)
    val s = 0.96f + 0.04f * shown
    scaleX = s
    scaleY = s
}

@Stable
internal class WelcomeState {
    val bloom = Animatable(0f)
    val words = Animatable(0f)

    // 收拢时中心和大小各走各的：中心快一点，大小慢一点收拢，像被吸过去
    private val move = Animatable(0f)
    private val shrink = Animatable(0f)
    private val vanish = Animatable(0f)
    var host: LayoutCoordinates? = null
    private var target: Rect? = null
    var leaving by mutableStateOf(false)
        private set

    val fold: Float get() = shrink.value.coerceIn(0f, 1f)
    val veil: Float get() = 1f - vanish.value

    fun enter() { leaving = true }

    suspend fun play(into: () -> Rect?, entered: () -> Unit) {
        coroutineScope {
            val opening = launch {
                launch { bloom.animateTo(1f, tween(1500, easing = CubicBezierEasing(0.2f, 0f, 0.1f, 1f))) }
                launch { words.animateTo(1f, tween(2100, delayMillis = 350)) }
                delay(STAY_MS)
                leaving = true
            }
            snapshotFlow { leaving }.first { it }
            opening.cancel()
            leave(into)
            entered()
        }
    }

    private suspend fun leave(into: () -> Rect?) = coroutineScope {
        val origin = host?.takeIf { it.isAttached }
        val card = into()?.let { if (origin == null) it else Rect(origin.windowToLocal(it.topLeft), it.size) }
        val screen = origin?.size
        target = card?.takeIf { screen != null && it.width > 0f && it.top >= 0f && it.bottom <= screen.height }
        if (target == null) {
            launch { shrink.animateTo(0.25f, tween(260)) }
            vanish.animateTo(1f, tween(320))
            return@coroutineScope
        }
        // 光还没漫满就要走：一边收一边补齐
        launch { bloom.animateTo(1f, tween(260)) }
        launch { move.animateTo(1f, spring(0.86f, 210f, 0.0005f)) }
        launch { shrink.animateTo(1f, spring(0.92f, 150f, 0.0005f)) }
        launch {
            // 快收到卡片那么大时才淡
            snapshotFlow { shrink.value }.first { it > 0.95f }
            vanish.animateTo(1f, tween(240))
        }
    }

    fun rect(size: Size): Rect {
        val full = Rect(Offset.Zero, size)
        val to = target ?: return full
        val center = lerp(full.center, to.center, move.value)
        val w = lerp(size.width, to.width, shrink.value).coerceAtLeast(1f)
        val h = lerp(size.height, to.height, shrink.value).coerceAtLeast(1f)
        return Rect(center.x - w / 2f, center.y - h / 2f, center.x + w / 2f, center.y + h / 2f)
    }
}

private class VeilShape(private val rect: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(Path().apply { addContinuousRoundRect(rect, corner, corner) })
}

private const val STAY_MS = 5200L
private const val WORDS_SPAN = 3.4f
private const val WORDS_STEP = 0.4f
