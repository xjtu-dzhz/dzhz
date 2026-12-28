package com.xjtu.toolbox.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.dzhz.ui.controls.AppSlider
import io.github.dzhz.ui.controls.ButtonPhase
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.overlay.RoundSheet
import io.github.dzhz.ui.theme.DzhzTheme

/**
 * 投喂小岱：选几元，去爱发电付款。每次打开重新看本月还剩多少。
 * 读取时就按能投喂的样子排好，读完只换余量那一行；再次打开先显示上一次读到的，但要等这一次读完才能前往付款。
 */
@Composable
internal fun SponsorSheet(show: Boolean, source: String, onOpenUrl: (String) -> Unit, onDismiss: () -> Unit) {
    var stock by remember { mutableStateOf<SponsorStock>(SponsorStock.Loading) }
    var yuan by rememberSaveable { mutableIntStateOf(5) }
    var checking by remember { mutableStateOf(true) }
    LaunchedEffect(show) {
        if (!show) return@LaunchedEffect
        checking = true
        stock = Sponsor.load()
        checking = false
    }

    RoundSheet(show, onDismiss, title = "投喂小岱", halfFirst = false) {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            when (val now = stock) {
                SponsorStock.SoldOut -> {
                    Text("小岱这个月已经吃饱啦，谢谢大家", color = DzhzTheme.colors.ink)
                    PillButton("好", onDismiss, Modifier.fillMaxWidth(), primary = true)
                }
                SponsorStock.Unknown -> {
                    SponsorIntro()
                    Text("暂时无法读取本月余量，请在爱发电页面查看", color = DzhzTheme.colors.ink)
                    SponsorNote("将在浏览器中打开爱发电付款，需要用手机号或邮箱验证。")
                    PillButton("前往爱发电", { onOpenUrl(Sponsor.itemUrl); onDismiss() }, Modifier.fillMaxWidth(), primary = true)
                }
                // 同一处调用：读完时不重建，读取期间填的都留着
                SponsorStock.Loading, is SponsorStock.Available ->
                    SponsorForm(now as? SponsorStock.Available, checking, yuan, { yuan = it }, source, onOpenUrl, onDismiss)
            }
        }
    }
}

/** 填金额和称呼。[item] 为 `null` 表示还没读到过余量；[checking] 时可以先填，读完才能前往付款。 */
@Composable
private fun SponsorForm(
    item: SponsorStock.Available?, checking: Boolean, yuan: Int, onYuan: (Int) -> Unit, source: String, onOpenUrl: (String) -> Unit, onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(SponsorPrefs.name) }
    val most = item?.most ?: Sponsor.MAX_YUAN
    val pay = yuan.coerceIn(1, most)

    SponsorIntro()
    when {
        item == null -> Text("正在读取本月余量", color = DzhzTheme.colors.muted)
        item.left == null -> Text("本月余量不限", color = DzhzTheme.colors.ink)
        else -> Text("本月还可投喂 ${item.left} 元", color = DzhzTheme.colors.ink)
    }
    if (most >= 2) AppSlider((1..most).map { "$it" }, pay - 1, { onYuan(it + 1) }, title = "金额", suffix = " 元")
    TextField(name, { text -> text.take(Sponsor.MAX_NAME).let { name = it; SponsorPrefs.name = it } }, Modifier.fillMaxWidth(), label = "怎么称呼你（选填，会出现在感谢名单）", singleLine = true)
    SponsorNote("将在浏览器中打开爱发电付款，需要用手机号或邮箱验证。订单会附上应用版本和系统类型，不含账号信息。")
    PillButton(
        "前往爱发电",
        {
            if (item != null && !checking) {
                onOpenUrl(Sponsor.payUrl(item.sku, pay, name, source))
                onDismiss()
            }
        },
        Modifier.fillMaxWidth(), primary = true, phase = if (checking) ButtonPhase.Busy else ButtonPhase.Idle, busyText = "正在读取",
    )
}

@Composable
private fun SponsorIntro() = Text(
    "自愿支援，付一次算一次。优先用于域名、服务器等开支，结余用来感谢参与维护的同学。所有功能一直免费，不提供额外权益。",
    color = DzhzTheme.colors.muted, style = DzhzTheme.type.small,
)

@Composable
private fun SponsorNote(text: String) = Text(text, color = DzhzTheme.colors.muted, style = DzhzTheme.type.note)
