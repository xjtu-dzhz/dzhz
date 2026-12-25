package com.xjtu.toolbox.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.library.LibrarySeatStore
import com.xjtu.toolbox.main.AppWindowActivity
import com.xjtu.toolbox.notification.LibraryActionReceiver
import com.xjtu.toolbox.ui.components.appDangerTextButtonColors
import com.xjtu.toolbox.ui.overlay.MorphDialog
import top.yukonga.miuix.kmp.basic.TextButton

/**
 * 智能卡片「取消预约」的确认框：透明窗口盖在桌面上，不进 App。
 *
 * 小组件自己弹不了对话框，只能打开一个窗口。确认后把同一份参数转给 [LibraryActionReceiver]，
 * 账号、模式对不上时由它拒绝。
 */
class SeatCancelActivity : AppWindowActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val summary = seatCancelSummary(LibrarySeatStore.load(this))
        setWindowContent {
            var show by remember { mutableStateOf(true) }
            MorphDialog(
                show = show,
                title = "确认取消预约",
                summary = summary,
                onDismissRequest = { show = false },
                onDismissFinished = { finish() },
            ) {
                Row(Modifier.fillMaxWidth()) {
                    TextButton(text = "取消", onClick = { show = false }, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(20.dp))
                    TextButton(
                        text = "取消预约",
                        onClick = {
                            // 退场动画期间再点不重复提交
                            if (show) {
                                show = false
                                sendBroadcast(
                                    Intent(intent).setClass(this@SeatCancelActivity, LibraryActionReceiver::class.java).setFlags(0),
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = appDangerTextButtonColors(),
                    )
                }
            }
        }
    }

    companion object {
        /** [action] 是原本直接发给 [LibraryActionReceiver] 的那份意图。 */
        fun intent(context: Context, action: Intent): Intent =
            Intent(action).setClass(context, SeatCancelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** 确认框正文：哪个座位；还没签到的，取消后 30 分钟内不能再约（和图书馆页的确认一致）。 */
internal fun seatCancelSummary(fact: LibrarySeatFact?): String {
    val seat = fact?.takeIf { it.active }
    val where = seat?.let { "座位 ${it.seat}" + if (it.area.isBlank()) "" else "（${it.area}）" }
    val checkedIn = seat?.status == "使用中" || seat?.status == "暂离"
    return listOfNotNull(where, "取消后 30 分钟内不能再预约。".takeUnless { checkedIn }).joinToString("\n")
}
