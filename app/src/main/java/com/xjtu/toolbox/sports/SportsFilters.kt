package com.xjtu.toolbox.sports

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.AppChipTabRow
import com.xjtu.toolbox.ui.components.AppCardColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The same COUI category chips and edge treatment as Growth Support. */
@Composable
internal fun SportsFilters(tabs: List<String>, selectedTabIndex: Int, onCard: Boolean = false, onTabSelected: (Int) -> Unit) {
    if (tabs.isEmpty()) return
    AppChipTabRow(options = tabs.indices.toList(), selected = selectedTabIndex.coerceIn(tabs.indices),
        onSelect = onTabSelected, label = { tabs[it] },
        containerColor = if (onCard) AppCardColor else MiuixTheme.colorScheme.surface, bleed = 16.dp)
}
