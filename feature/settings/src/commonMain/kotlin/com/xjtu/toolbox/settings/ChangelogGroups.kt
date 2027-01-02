package com.xjtu.toolbox.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.lists.ExpandItem
import io.github.dzhz.ui.lists.ExpandList
import io.github.dzhz.ui.theme.DzhzTheme

/** 更新日志里折叠的各组，默认全收起，可以同时开几组。设置页和更新后的弹窗共用，一条怎么画由 [line] 决定。 */
@Composable
fun ChangelogGroups(groups: List<ChangelogGroup>, modifier: Modifier = Modifier, line: @Composable (emoji: String, text: String) -> Unit) {
    var opened by remember(groups) { mutableStateOf(emptySet<Int>()) }
    ExpandList(
        items = groups.map { group ->
            ExpandItem(group.title, trailing = { ChangelogCount(group.items.size) }) {
                group.items.forEach { (emoji, text) -> Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { line(emoji, text) } }
                Spacer(Modifier.height(10.dp))
            }
        },
        opened = opened,
        onToggle = { opened = if (it in opened) opened - it else opened + it },
        modifier = modifier,
    )
}

/** 折叠行箭头前的「N 条」。 */
@Composable
fun ChangelogCount(count: Int) =
    Text(SettingsStrings.current.changelogItemCount(count.toString()), style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
