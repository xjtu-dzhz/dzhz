package com.xjtu.toolbox.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.xjtu.toolbox.game.net.MobileBleLobbyHost
import com.xjtu.toolbox.game.net.MobileOnlineLobby
import com.xjtu.toolbox.game.net.OnlineLobby
import com.xjtu.toolbox.ui.components.LocalDeviceCapabilities

/** 公共的联机大厅接上这一端的蓝牙、星闪和相机。连接只在离开棋盘页时断开，大厅切到对局时还在用。 */
@Composable
internal fun rememberKtorOnlineLobby(platform: KtorMobilePlatform): OnlineLobby {
    val nearLinkSupported = LocalDeviceCapabilities.current.showNearLink
    val ble = remember(platform) { platform.game.createBleGatt() }
    val nearLink = remember(platform, nearLinkSupported) {
        if (nearLinkSupported) platform.game.createNearLink() else null
    }
    DisposableEffect(ble) {
        onDispose { ble.close() }
    }
    DisposableEffect(nearLink) {
        onDispose { nearLink?.close() }
    }
    return remember(platform, ble, nearLink, nearLinkSupported) {
        MobileOnlineLobby(
            host = MobileBleLobbyHost(
                ble = ble.gatt,
                nearLink = nearLink?.let { handle -> { handle.gatt } },
                nearLinkEnabled = { nearLinkSupported },
            ),
            bluetooth = ble.permission,
            camera = platform.qrCamera,
            nearLink = nearLink?.permission,
            grantOnce = platform.game.bluetoothGrantOnce,
        )
    }
}
