// 上一版的按钮（整圈 COUI 亮边），只给试验场对比，定了就删。
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
package com.xjtu.toolbox.lab.old

import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.coui.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.glass.coui.SpotlightPreset
import com.xjtu.toolbox.ui.glass.coui.couiPressMotion
import com.xjtu.toolbox.ui.glass.coui.couiTouchMotion
import com.xjtu.toolbox.ui.glass.coui.rememberCouiPressMotion
import com.xjtu.toolbox.ui.glass.coui.rememberCouiSpotlight
import com.xjtu.toolbox.ui.glass.coui.rememberCouiTouchMotion
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 整条胶囊的大按钮：按下微缩，手指在上面滑时跟着被拉扯、压扁，光斑跟着手指走，松手弹回。
 * 形变、光和边缘那一圈细亮边与底栏、顶栏圆钮是同一套。[primary] 用主色，否则用浅灰底；[danger] 是删除、退出这类的红色主按钮。
 */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val dark = LocalIsDarkTheme.current
    val colors = MiuixTheme.colorScheme
    val solid = primary || danger
    val fill = if (danger) colors.error else if (primary) colors.primary else LayerColors.button
    val ink = if (danger) colors.onError else if (primary) colors.onPrimary else colors.onSecondaryVariant
    val motion = rememberCouiTouchMotion(expanded = enabled)
    val press = rememberCouiPressMotion()
    val (lightInput, drawLight) = rememberCouiSpotlight(
        interactive = enabled,
        preset = SpotlightPreset.OpaqueMedium1,
        dark = dark,
    )
    Box(
        modifier
            .defaultMinSize(minWidth = 88.dp, minHeight = 52.dp)
            .couiTouchMotion(motion, expanded = enabled)
            .couiPressMotion(press, enabled = enabled)
            .then(lightInput)
            .graphicsLayer {
                translationX = motion.translationX.value
                translationY = motion.translationY.value
                scaleX = motion.scaleX.value + press.scale.value - 1f
                scaleY = motion.scaleY.value + press.scale.value - 1f
                alpha = if (enabled) 1f else 0.4f
                shape = ContinuousCapsule
                clip = true
            }
            .couiContentSurface(fill, if (solid) CouiContentEdge.Primary else CouiContentEdge.Secondary, dark)
            // 光直接混在底色上，字盖在光上面，不被照花
            .drawWithContent {
                drawLight?.invoke(this)
                drawContent()
            }
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
            color = ink, style = MiuixTheme.textStyles.button, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
