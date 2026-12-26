/*
 * 卡片输入框的结构和出错抖动参考 suqi8/coui（Apache-2.0）的 InputView，外形和光是自己的。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 卡片输入框：没有下划线和边框，点进去时上沿亮起一道主题色的光。[error] 非空时整块晃一下，原因写在下面。
 *
 * @param maxCount 大于 0 时最多输入这么多字，右边显示字数
 * @param password 密码：默认遮住，右边有眼睛
 */
@Composable
fun InputCard(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    placeholder: String = "",
    error: String? = null,
    maxCount: Int = 0,
    password: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val lit by animateFloatAsState(if (focused || error != null) 1f else 0f, spring(1f, if (focused) 220f else 360f, 0.001f))
    val glow = if (error != null) colors.error else colors.primary
    val fillColor = LayerColors.card
    val shake = remember { Animatable(1f) }
    LaunchedEffect(error) {
        if (error == null) return@LaunchedEffect
        shake.snapTo(0f)
        shake.animateTo(1f, tween(450, easing = LinearEasing))
    }
    val focus = remember { FocusRequester() }
    var visible by remember { mutableStateOf(false) }
    val shape = remember { ContinuousRoundedShape(22.dp) }
    Column(modifier.semantics { if (error != null) error(error) }) {
        Row(
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .graphicsLayer {
                    val t = shake.value
                    if (t < 1f) translationX = 6.dp.toPx() * exp(-3.2f * t) * sin(t * 6f * PI.toFloat())
                }
                .clip(shape)
                .drawWithCache {
                    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
                    val line = Stroke(3.dp.toPx())
                    val base = this
                    onDrawBehind {
                        drawRect(fillColor)
                        if (lit > 0.01f) {
                            // 从上沿正中往两边亮开，往下很快淡掉：不是一整圈的框
                            val reach = base.size.width * (0.2f + 0.5f * lit)
                            drawPath(
                                path,
                                Brush.radialGradient(
                                    0f to glow.copy(alpha = 0.85f * lit), 0.55f to glow.copy(alpha = 0.4f * lit), 1f to glow.copy(alpha = 0f),
                                    center = Offset(base.size.width / 2f, 0f), radius = reach.coerceAtLeast(1f),
                                ),
                                style = line,
                            )
                        }
                    }
                }
                .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled) { focus.requestFocus() }
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (title != null) {
                    Text(title, style = MiuixTheme.textStyles.footnote1, color = if (focused) glow else colors.onSurfaceVariantSummary)
                }
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, color = colors.onSurfaceVariantSummary.copy(alpha = 0.7f))
                    BasicTextField(
                        value,
                        { onValueChange(if (maxCount > 0) it.take(maxCount) else it) },
                        Modifier.fillMaxWidth().focusRequester(focus),
                        enabled = enabled,
                        textStyle = MiuixTheme.textStyles.main.copy(color = colors.onSurface),
                        singleLine = singleLine,
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
                        interactionSource = source,
                        cursorBrush = SolidColor(glow),
                    )
                }
            }
            if (maxCount > 0) {
                Text(
                    "${value.length}/$maxCount", style = MiuixTheme.textStyles.footnote1,
                    color = if (value.length >= maxCount) colors.error else colors.onSurfaceVariantSummary,
                )
            }
            if (password) {
                FieldAction(if (visible) "隐藏密码" else "显示密码", { visible = !visible }) { EyeGlyph(visible, it) }
            } else if (focused && value.isNotEmpty() && enabled) {
                FieldAction("清除", { onValueChange("") }) { ClearGlyph(it) }
            }
        }
        SoftAppear(error != null, blur = 4.dp) {
            // 收起时文字还在，不会先空掉
            val shown = remember { arrayOf("") }.also { if (error != null) it[0] = error }
            Text(shown[0], Modifier.padding(start = 18.dp, top = 6.dp), style = MiuixTheme.textStyles.footnote1, color = colors.error)
        }
    }
}

@Composable
private fun FieldAction(label: String, onClick: () -> Unit, glyph: @Composable (androidx.compose.ui.graphics.Color) -> Unit) = Box(
    Modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }.padding(4.dp),
) { glyph(MiuixTheme.colorScheme.onSurfaceVariantSummary) }
