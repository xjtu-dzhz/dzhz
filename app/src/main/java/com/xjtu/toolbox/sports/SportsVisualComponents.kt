package com.xjtu.toolbox.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.fitness.SportsTerm
import com.xjtu.toolbox.ui.components.AppCardColor
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import com.xjtu.toolbox.ui.components.HeroMesh
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
internal fun SportsHero(label: String, value: String, summary: String) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(AppCardColor)) {
        HeroMesh(base = AppCardColor, accent = MiuixTheme.colorScheme.primary, modifier = Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Text(value, style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)
            Text(summary, style = MiuixTheme.textStyles.body2)
        }
    }
}

@Composable
internal fun SportsSectionTitle(title: String) {
    Text(title, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontWeight = FontWeight.Medium)
}

/** Long terms live in a wrapping selector rather than competing with short category chips. */
@Composable
internal fun SportsTermPicker(terms: List<SportsTerm>, selected: String, onSelect: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    SportsChoice("学期", terms.firstOrNull { it.id == selected }?.name.orEmpty(), { show = true },
        enabled = terms.isNotEmpty(), icon = Icons.Outlined.CalendarMonth)
    WindowDialog(show = show, title = "选择学期", onDismissRequest = { show = false }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
            Column(Modifier.weight(1f, fill = false).heightIn(max = 350.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                terms.forEach { term ->
                    Text(term.name + if (term.id == selected) " · 当前选择" else "",
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { show = false; onSelect(term.id) }.padding(14.dp),
                        style = MiuixTheme.textStyles.body2,
                        color = if (term.id == selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface)
                }
            }
            TextButton("关闭", { show = false }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}
