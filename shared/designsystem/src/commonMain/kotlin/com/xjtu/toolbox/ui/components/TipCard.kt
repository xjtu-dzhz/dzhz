package com.xjtu.toolbox.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.appSinkFeedback
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 第一次进页面时的提示：就是一张普通卡片，不染色、不描边，看过关掉就不再出现。 */
@Composable
fun TipCard(visible: Boolean, text: String, onDismiss: () -> Unit, modifier: Modifier = Modifier, title: String? = null) {
    val colors = MiuixTheme.colorScheme
    AnimatedVisibility(
        visible, modifier,
        enter = expandVertically(spring(1f, 380f, IntSize(1, 1))) + fadeIn(),
        exit = shrinkVertically(spring(1f, 380f, IntSize(1, 1))) + fadeOut(),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(ContinuousRoundedShape(22.dp)).background(LayerColors.card).padding(start = 18.dp, end = 6.dp, top = 14.dp, bottom = 16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f).padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (!title.isNullOrBlank()) Text(title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Medium)
                Text(text, style = MiuixTheme.textStyles.footnote1, color = colors.onSurfaceVariantSummary)
            }
            Box(
                Modifier.size(40.dp).clip(ContinuousCapsule)
                    .clickable(remember { MutableInteractionSource() }, appSinkFeedback(), role = Role.Button, onClick = onDismiss),
                Alignment.Center,
            ) { Icon(Icons.Default.Close, "不再提示", Modifier.size(15.dp), tint = colors.onSurface.copy(alpha = 0.32f)) }
        }
    }
}
