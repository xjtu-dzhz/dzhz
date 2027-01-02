package com.xjtu.toolbox.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.xjtu.toolbox.game.net.MobileBleLobbyHost
import com.xjtu.toolbox.game.net.MobileOnlineLobby
import com.xjtu.toolbox.game.net.OnlineLobby

/** 公共的联机大厅接上这一端的蓝牙、星闪和相机。连接只在离开棋盘页时断开，大厅切到对局时还在用。 */
@Composable
internal fun rememberKtorOnlineLobby(platform: KtorMobilePlatform): OnlineLobby {
    val ble = remember(platform) { platform.game.createBleGatt() }
    val nearLink = remember(platform) { platform.game.createNearLink() }
    DisposableEffect(ble, nearLink) {
        onDispose {
            nearLink?.close()
            ble.close()
        }
    }
    return remember(platform, ble, nearLink) {
        MobileOnlineLobby(
            host = MobileBleLobbyHost(ble.gatt, nearLink?.let { handle -> { handle.gatt } }),
            bluetooth = ble.permission,
            camera = platform.qrCamera,
            nearLink = nearLink?.permission,
            grantOnce = platform.game.bluetoothGrantOnce,
        )
    }
}
