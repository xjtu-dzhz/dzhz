package com.xjtu.toolbox.platform

/**
 * 设备级匿名标识（不含学号账号）：反馈用它把同一个人的多条反馈串起来。小游戏全服榜早先也用它，
 * 升级前上过榜的设备接着用，之后各有各的，见 `LeaderboardStore`。
 *
 * 能拿到设备级安装 ID（Android 的 `ANDROID_ID` 哈希）就用它；拿不到（桌面 / Web）就用第一次生成的随机串，
 * 存在不进存档的 `usage_device` 里，别的设备的不会经同步换掉它。早先存在 `feedback/anon_id`，抄过来接着用。
 */
object AnonymousId {
    private const val K_ANON_ID = "anon_id"
    private const val SALT = "feedback"

    fun get(): String {
        deviceInstallId(SALT)?.let { return it }
        val thisDevice = keyValueStore("usage_device")
        return thisDevice.getString(K_ANON_ID) ?: (fromOldVersion() ?: newId()).also { thisDevice.putStringOrKeep(K_ANON_ID, it) }
    }

    /** 旧版本记下的那份。它会进存档，不一定是这台设备的；现在只读不写，免得把别的设备带来的盖掉。 */
    fun fromOldVersion(): String? = keyValueStore("feedback").getString(K_ANON_ID)

    private fun newId() = buildString(8) { repeat(8) { append(HEX[secureRandomInt(HEX.length)]) } }

    private const val HEX = "0123456789abcdef"
}
