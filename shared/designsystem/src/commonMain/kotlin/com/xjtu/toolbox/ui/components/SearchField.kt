package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.ui.glass.coui.CouiSearchIcon
import com.xjtu.toolbox.ui.glass.coui.SpotlightPreset
import com.xjtu.toolbox.ui.skin.AppSkins
import com.xjtu.toolbox.ui.skin.LocalSkinTone
import com.xjtu.toolbox.ui.skin.drawSkinArt
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 页面里的搜索框：一条实底胶囊，靠底色和页面分开，不描边、平时没有影子，只有上沿一道很淡的光。点进去轻轻浮起来。
 * 首页顶栏里由圆钮拉开的那条（[SearchMorph]）用的是同一条胶囊。
 */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "搜索",
    onSearch: (String) -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val raised = animateFloatAsState(if (focused) 1f else 0f, spring(1f, 260f))
    SearchCapsule(
        query, onQueryChange, label, onSearch, { raised.value },
        modifier.fillMaxWidth().height(SearchDefaults.Height).onFocusChanged { focused = it.hasFocus }.skinPerch(focused),
    )
}

internal object SearchDefaults {
    val Height = 48.dp
    val IconSize = 20.dp
    val IconStart = 16.dp

    /** 输入框左边、右边留给图标和清除的宽度。 */
    val TextStart = 46.dp
    val TextEnd = 44.dp
}

/**
 * 搜索胶囊本身，大小由 [modifier] 给。下面几个量都在绘制阶段读，给由圆钮拉开的那条用：
 *
 * @param raised 浮起几成
 * @param solid 实底显出几成；没满之前后面是圆钮的玻璃
 * @param shown 字显出几成，由糊变清
 * @param iconShift 图标离它平时的位置差多少像素
 * @param iconTint 图标平时的颜色；浮起时变成正文色
 * @param contentWidth 里面按这个宽度排好、由胶囊来裁，拉开的途中字不会跟着重排；null 就是和胶囊一样宽
 */
@Composable
internal fun SearchCapsule(
    query: String,
    onQueryChange: (String) -> Unit,
    label: String,
    onSearch: (String) -> Unit,
    raised: () -> Float,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    solid: () -> Float = { 1f },
    shown: () -> Float = { 1f },
    iconShift: () -> Float = { 0f },
    iconTint: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    contentWidth: Dp? = null,
    focus: FocusRequester = remember { FocusRequester() },
) {
    val colors = MiuixTheme.colorScheme
    val tone = LocalSkinTone.current
    val fill = tone?.card ?: LayerColors.card
    val ink = colors.onSurface
    val muted = colors.onSurfaceVariantSummary
    // 长条不缩，只跟手、有光
    val touch = rememberTouch(enabled, SpotlightPreset.OpaqueMedium2, press = false)
    val keyboard = LocalSoftwareKeyboardController.current
    val textStyle = MiuixTheme.textStyles.main.copy(fontSize = 16.sp, color = ink)
    val glass = rememberVectorPainter(CouiSearchIcon.imageVector)
    Box(modifier.touchable(touch)) {
        // 实底单独一层：拉开的途中它在玻璃上面渐渐显出来，字不跟着淡
        Box(Modifier.matchParentSize().solidSurface(touch, ContinuousCapsule, fill, raised = raised, shown = solid))
        Box(Modifier.matchParentSize().graphicsLayer { shape = ContinuousCapsule; clip = true }) {
            BasicTextField(
                query, onQueryChange,
                (if (contentWidth == null) Modifier.fillMaxSize() else Modifier.fillMaxHeight().fixedWidth(contentWidth))
                    .focusRequester(focus).semantics { contentDescription = label },
                enabled = enabled, singleLine = true, textStyle = textStyle, cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onSearch(query) }),
                decorationBox = { field ->
                    Row(
                        Modifier.fillMaxSize().padding(start = SearchDefaults.TextStart, end = SearchDefaults.TextEnd).clearing(shown),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) BasicText(label, style = textStyle.copy(color = muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            field()
                        }
                    }
                },
            )
            Spacer(
                Modifier.align(Alignment.CenterStart).padding(start = SearchDefaults.IconStart).size(SearchDefaults.IconSize)
                    .graphicsLayer { translationX = iconShift() }
                    .drawBehind { with(glass) { draw(size, colorFilter = ColorFilter.tint(lerp(iconTint, ink, raised().coerceIn(0f, 1f)))) } },
            )
            SoftSwap(query.isNotEmpty(), Modifier.align(Alignment.CenterEnd).clearing(shown), blur = 4.dp) { typed ->
                if (typed) Box(
                    Modifier.size(SearchDefaults.TextEnd, SearchDefaults.Height).semantics { contentDescription = "清空搜索" }
                        .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button) { onQueryChange(""); focus.requestFocus() },
                    Alignment.Center,
                ) { ClearGlyph(muted) }
                else Spacer(Modifier.size(0.dp, SearchDefaults.Height))
            }
        }
    }
}

/** 由糊变清地显出 [shown] 几成。 */
internal fun Modifier.clearing(shown: () -> Float): Modifier = graphicsLayer {
    val t = shown().coerceIn(0f, 1f)
    alpha = t
    val blur = 8.dp.toPx() * (1f - t)
    renderEffect = if (blur > 0.4f && t > 0f) BlurEffect(blur, blur, TileMode.Decal) else null
}

/** 按固定宽度排，从左边对齐，父级窄了就露一截。 */
private fun Modifier.fixedWidth(width: Dp): Modifier = layout { measurable, constraints ->
    val wide = width.roundToPx()
    val child = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
    layout(constraints.constrainWidth(wide), child.height) { child.place(0, 0) }
}

/** 用着主题时：点进去描边亮起，小装饰从上沿冒出来。画在框外，不占位置。 */
@Composable
private fun Modifier.skinPerch(focused: Boolean): Modifier {
    val tone = LocalSkinTone.current ?: return this
    val perch = AppSkins.current?.perch
    val rise by animateFloatAsState(if (focused) 1f else 0f, spring(0.62f, 520f))
    return drawWithContent {
        if (perch != null && rise > 0f) {
            val w = 38.dp.toPx()
            val h = w / perch.aspect
            clipRect(left = 0f, top = -h * 1.4f, right = size.width, bottom = 1.dp.toPx()) {
                this@drawWithContent.drawSkinArt(perch, Offset(34.dp.toPx(), h * (1f - rise) - h + 1.dp.toPx()), w)
            }
        }
        drawContent()
        if (rise > 0f) {
            val stroke = 1.6.dp.toPx()
            drawRoundRect(
                tone.accent, Offset(stroke / 2f, stroke / 2f), Size(size.width - stroke, size.height - stroke),
                CornerRadius((size.height - stroke) / 2f), alpha = rise.coerceIn(0f, 1f), style = Stroke(stroke),
            )
        }
    }
}
