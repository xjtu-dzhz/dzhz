package com.xjtu.toolbox.ui.components

import com.xjtu.toolbox.ui.motion.ramp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.util.lerp
import com.xjtu.toolbox.ui.glass.CouiToolbarActionButton
import com.xjtu.toolbox.ui.glass.ProvideGlassHostTransform
import com.xjtu.toolbox.ui.glass.coui.CouiSearchIcon
import com.xjtu.toolbox.ui.glass.coui.SpotlightPreset
import com.xjtu.toolbox.ui.skin.LocalSkinTone
import com.xjtu.toolbox.ui.overlay.CoverWhile
import com.xjtu.toolbox.ui.overlay.ElementAnchor
import com.xjtu.toolbox.ui.overlay.ElementSurface
import com.xjtu.toolbox.ui.overlay.LocalElementAnchor
import com.xjtu.toolbox.ui.overlay.SurfaceFrame
import com.xjtu.toolbox.ui.overlay.elementAnchor
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 顶栏的搜索圆钮拉开成一条搜索框，收起时原路缩回去。从头到尾是同一块东西：开头是圆钮自己的玻璃，
 * 左边先跑、右边跟上，拉开的途中背后渐渐垫实，最后就是页面里那条 [SearchField]。图标跟着左边走，字由糊变清，「取消」从它右端分出来。
 *
 * 用法：顶栏里放 [SearchMorphButton]，同一栏盖一个 [SearchMorphField]；其余的字套 [yieldTo]，玻璃圆钮放进 [YieldTo]，给它让地方。
 */
@Stable
class SearchMorph internal constructor(expanded: Boolean) {
    internal val anchor = ElementAnchor()

    /** 左右两条边各走各的：0 在圆钮上，1 在搜索框上。 */
    internal val lead = Animatable(if (expanded) 1f else 0f)
    internal val trail = Animatable(if (expanded) 1f else 0f)

    /** 搜索框在组合里。 */
    internal var present by mutableStateOf(expanded)

    /** 搜索框正替圆钮画着，圆钮自己藏起来。 */
    internal var covering by mutableStateOf(expanded)

    /** 拉开了几成。绘制阶段读。 */
    val progress: Float get() = lead.value.coerceIn(0f, 1f)

    internal suspend fun open() {
        present = true
        // 先组合、摆好位置，下一帧再和圆钮换手，中间没有空帧
        if (!covering) withFrameNanos { }
        covering = true
        coroutineScope {
            launch { lead.animateTo(1f, spring(0.86f, 300f, 0.0005f)) }
            launch { trail.animateTo(1f, spring(0.92f, 210f, 0.0005f)) }
        }
    }

    internal suspend fun close() {
        if (!present) return
        coroutineScope {
            launch { lead.animateTo(0f, spring(0.84f, 260f, 0.0005f)) }
            launch { trail.animateTo(0f, spring(1f, 300f, 0.0005f)) }
        }
        covering = false
        present = false
    }
}

@Composable
fun rememberSearchMorph(expanded: Boolean): SearchMorph {
    val morph = remember { SearchMorph(expanded) }
    LaunchedEffect(expanded) { if (expanded) morph.open() else morph.close() }
    return morph
}

/** 顶栏里的搜索圆钮，拉开以后空出来的位置还留着。 */
@Composable
fun SearchMorphButton(morph: SearchMorph, onClick: () -> Unit, modifier: Modifier = Modifier, label: String = "搜索") {
    morph.anchor.CoverWhile { morph.covering }
    CompositionLocalProvider(LocalElementAnchor provides morph.anchor) {
        CouiToolbarActionButton(onClick, modifier.elementAnchor(morph.anchor)) {
            Icon(CouiSearchIcon.imageVector, label, Modifier.size(SearchDefaults.IconSize), tint = MiuixTheme.colorScheme.onSurface)
        }
    }
}

/** 顶栏里的字让开：糊着淡掉。 */
fun Modifier.yieldTo(morph: SearchMorph): Modifier = clearing { morph.left }

/** 顶栏里的玻璃圆钮让开：缩小淡掉。玻璃不能在外面套图层透明度，交给它自己画。 */
@Composable
fun YieldTo(morph: SearchMorph, content: @Composable () -> Unit) =
    ProvideGlassHostTransform(scale = { 0.6f + 0.4f * morph.left }, alpha = { morph.left }, content = content)

/** 其他东西还剩几成：拉到一半以前就让完。 */
private val SearchMorph.left: Float get() = 1f - (progress / 0.5f).coerceAtMost(1f)

/** 盖在顶栏那一栏上（同样大小），拉开以后的搜索框和右边的「取消」画在这里。 */
@Composable
fun BoxScope.SearchMorphField(
    morph: SearchMorph,
    expanded: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    label: String = "搜索",
    closeText: String = "取消",
    onSearch: (String) -> Unit = {},
) {
    val density = LocalDensity.current
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var place by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    var cancel by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(expanded) {
        if (!expanded) {
            if (morph.present) { keyboard?.hide(); focusManager.clearFocus() }
        } else if (morph.lead.value < 1f) {
            // 拉开过半再弹键盘，两个动画不挤在同一刻起步
            snapshotFlow { morph.lead.value }.first { it > 0.55f }
            focus.requestFocus()
            keyboard?.show()
        }
    }
    // 上下各多留一截给影子，坐标从这一层的左上角算
    Box(Modifier.matchParentSize().bleed().onGloballyPositioned { place = it }) {
        if (!morph.present) return@Box
        // 拉开时按不到底下让开了的圆钮；收起的路上就放行，可以马上再点开
        if (expanded) Box(Modifier.matchParentSize().padding(vertical = Bleed).pointerInput(Unit) {})
        val area = place?.takeIf { it.isAttached }?.size ?: return@Box
        val wide = with(density) { (area.width - 16.dp.roundToPx() - cancel.width).toDp() }
        val button = morph.anchor.surfaceBoundsInWindow?.size ?: with(density) { Size(40.dp.toPx(), 40.dp.toPx()) }

        // 此刻的胶囊占哪儿
        fun rect(): Rect {
            val here = place?.takeIf { it.isAttached }?.positionInWindow() ?: return Rect.Zero
            val middle = area.height / 2f
            val tall = with(density) { SearchDefaults.Height.toPx() }
            val from = morph.anchor.surfaceBoundsInWindow?.translate(-here) ?: Rect(Offset(area.width - button.width, middle - button.height / 2f), button)
            val left = lerp(from.left, with(density) { 16.dp.toPx() }, morph.lead.value)
            val right = lerp(from.right, (area.width - cancel.width).toFloat(), morph.trail.value)
            val h = lerp(from.height, tall, morph.progress)
            val y = lerp(from.center.y, middle, morph.progress)
            // 收回去冲过头时，圆钮被压扁一点，不会翻过来
            return Rect(left, y - h / 2f, maxOf(right, left + from.width * 0.86f), y + h / 2f)
        }

        // 「取消」先画，压在搜索框下面：像是从它右端分出来的一块
        CloseCapsule(
            closeText, onClose, expanded, { morph.trail.value },
            Modifier.align(Alignment.CenterEnd).onSizeChanged { cancel = it }.padding(start = 10.dp, end = 16.dp),
        )
        val surface = morph.anchor.appearance as? ElementSurface
        val fill = LayerColors.card
        surface?.Surface(button) {
            val p = morph.progress
            val alpha = 1f - ramp(p, 0.8f, 0.98f)
            if (!morph.covering || alpha <= 0f) return@Surface null
            val now = rect()
            // 刚点完还在回弹：起点跟着它一起弹，拉开就没了
            val near = 1f - ramp(p, 0f, 0.4f)
            val press = surface.transform()
            val w = now.width * (1f + (press.scaleX - 1f) * near)
            val h = now.height * (1f + (press.scaleY - 1f) * near)
            SurfaceFrame(
                Rect(now.center + press.translation * near - Offset(w / 2f, h / 2f), Size(w, h)), alpha,
                corner = h / 2f, backing = fill.copy(alpha = ramp(p, 0f, 0.45f)),
            )
        }
        SearchCapsule(
            query, onQueryChange, label, onSearch, { ramp(morph.progress, 0.3f, 1f) },
            Modifier.layout { measurable, _ ->
                val now = rect()
                val child = measurable.measure(Constraints.fixed(now.width.roundToInt().coerceAtLeast(0), now.height.roundToInt().coerceAtLeast(0)))
                layout(child.width, child.height) { child.place(now.left.roundToInt(), now.top.roundToInt()) }
            }.graphicsLayer { alpha = if (morph.covering) 1f else 0f },
            enabled = expanded,
            // 圆钮没有交出玻璃（没有显卡加速）时，从头就是实底
            solid = { if (surface == null) 1f else ramp(morph.progress, 0.35f, 0.8f) },
            shown = { ramp(morph.progress, 0.4f, 0.95f) },
            iconShift = {
                val start = with(density) { SearchDefaults.IconStart.toPx() }
                ((button.width - with(density) { SearchDefaults.IconSize.toPx() }) / 2f - start) * (1f - morph.progress)
            },
            iconTint = MiuixTheme.colorScheme.onSurface,
            contentWidth = wide,
            focus = focus,
        )
    }
}

/** 搜索框旁边那颗，和搜索框同一种材质：一起浮起，按住会跟手、有光。[out] 是分出来几成，绘制阶段读。 */
@Composable
private fun CloseCapsule(text: String, onClick: () -> Unit, enabled: Boolean, out: () -> Float, modifier: Modifier) {
    val fill = LocalSkinTone.current?.card ?: LayerColors.card
    val touch = rememberTouch(enabled, SpotlightPreset.OpaqueSmall2)
    Box(
        modifier.height(SearchDefaults.Height)
            .touchable(touch) {
                // 从搜索框右端底下滑出来，边走边长到原大
                val t = out()
                val size = lerp(0.5f, 1f, t)
                translationX -= this.size.width * 0.75f * (1f - t)
                scaleX *= size
                scaleY *= size
            }
            .solidSurface(touch, ContinuousCapsule, fill, raised = { ramp(out(), 0.5f, 1f) }, shown = { ramp(out(), 0.2f, 0.6f) })
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Text(text, Modifier.clearing { ramp(out(), 0.5f, 1f) }.padding(horizontal = 18.dp), color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium) }
}

private val Bleed = 32.dp

private fun Modifier.bleed(): Modifier = layout { measurable, constraints ->
    val more = Bleed.roundToPx()
    val child = measurable.measure(constraints.offset(vertical = more * 2))
    layout(constraints.maxWidth, constraints.maxHeight) { child.place(0, -more) }
}
