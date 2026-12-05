package com.xjtu.toolbox.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.xjtu.toolbox.MainActivity

/**
 * 拨号暗码 `*#*#3949338#*#*`（#843）：拨号盘输入一遍即触发（Android 原生 SECRET_CODE 机制），
 * 直接打开开发者选项页。
 *
 * Manifest 里注册 `<intent-filter android.provider.Telephony.SECRET_CODE, host=3949338>`；
 * 部分国产 ROM（如 HyperOS）对暗码有限制，不触发时用设置页里的五击版本号兜底。
 */
class SecretCodeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "android.provider.Telephony.SECRET_CODE") return
        DemoModeStore(context).setMaster(true)
        Toast.makeText(context, "开发者选项已打开", Toast.LENGTH_SHORT).show()
        // 必须走不导出的内部启动别名，显式指向 MainActivity 的 Intent 不被信任，
        // EXTRA_LAUNCH_ROUTE 会被忽略停在默认页（#843 CodeRabbit）。落地设置页，
        // 开发者分类已解锁置顶可见。
        context.startActivity(MainActivity.internalLaunchIntent(context, com.xjtu.toolbox.nav.AppRoute.Settings.id))
    }
}
