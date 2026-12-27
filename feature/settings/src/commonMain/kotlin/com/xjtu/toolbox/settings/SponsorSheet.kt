package com.xjtu.toolbox.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.dzhz.ui.controls.AppCheckRow
import io.github.dzhz.ui.controls.AppOptionGroup
import io.github.dzhz.ui.controls.ButtonPhase
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.overlay.RoundSheet
import io.github.dzhz.ui.theme.DzhzTheme

/** 投喂小岱：选一份，去爱发电付款。每次打开重新看还剩几份。 */
@Composable
internal fun SponsorSheet(show: Boolean, source: String, onOpenUrl: (String) -> Unit, onDismiss: () -> Unit) {
    var options by remember { mutableStateOf<List<SponsorOption>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var picked by remember { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(show) {
        if (!show) return@LaunchedEffect
        loading = true
        options = Sponsor.load()
        val left = options.orEmpty().filter { it.left != 0 }
        if (left.none { it.sku == picked }) picked = left.firstOrNull()?.sku
        loading = false
    }
    val left = options?.filter { it.left != 0 }
    val full = !loading && left?.isEmpty() == true

    RoundSheet(show, onDismiss, title = "投喂小岱", halfFirst = false) {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            if (full) {
                Text("小岱这个月已经吃饱啦，谢谢大家", color = DzhzTheme.colors.ink)
            } else {
                Text(
                    "自愿支援，付一次算一次。优先用于域名、服务器等开支，结余用来感谢参与维护的同学。所有功能一直免费，不提供额外权益。",
                    color = DzhzTheme.colors.muted, style = DzhzTheme.type.small,
                )
                if (!left.isNullOrEmpty()) {
                    AppOptionGroup { left.forEach { AppCheckRow("${it.name} · ${it.price} 元", it.sku == picked) { picked = it.sku } } }
                    TextField(name, { name = it.take(Sponsor.MAX_NAME) }, Modifier.fillMaxWidth(), label = "怎么称呼你（选填，会出现在感谢名单）", singleLine = true)
                }
                Text(
                    "将在浏览器中打开爱发电付款，页面上会显示为商品，需要用手机号或邮箱验证。" +
                        if (left.isNullOrEmpty()) "" else "订单会附上应用版本和系统类型，不含账号信息。",
                    color = DzhzTheme.colors.muted, style = DzhzTheme.type.note,
                )
            }
            PillButton(
                if (full) "好" else "前往爱发电",
                {
                    val sku = picked
                    if (!full) onOpenUrl(if (left.isNullOrEmpty() || sku == null) Sponsor.itemUrl else Sponsor.payUrl(sku, name, source))
                    onDismiss()
                },
                Modifier.fillMaxWidth(), primary = true, phase = if (loading) ButtonPhase.Busy else ButtonPhase.Idle, busyText = "正在打开",
            )
        }
    }
}
