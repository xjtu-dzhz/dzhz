package com.xjtu.toolbox.platform

/**
 * 设备级匿名标识（不含学号账号）：反馈用它把同一个人的多条反馈串起来。小游戏全服榜早先也用它，
 * 升级前上过榜的设备接着用，之后各有各的，见 `LeaderboardStore`。
 *
 * 能拿到设备级安装 ID（Android 的 `ANDROID_ID` 哈希）就用它，还没记过时顺手记一份；拿不到（桌面 / Web）
 * 就用第一次生成的随机串。存储键沿用反馈那份 `feedback/anon_id`，老数据不丢。
 */
object AnonymousId {
    private const val PREFS = "feedback"
    private const val K_ANON_ID = "anon_id"
    private const val SALT = "feedback"

    /** `by lazy`：Android 的 `keyValueStore` 要等 `initAndroidPlatform` 交进 `Context`。 */
    private val store by lazy { keyValueStore(PREFS) }

    fun get(): String {
        val fromDevice = deviceInstallId(SALT)
        if (fromDevice != null) {
            // 记着的可能是从存档恢复来的、另一台设备的：留着，不用本机的盖掉，见 [fromArchive]
            if (store.getString(K_ANON_ID) == null) store.putString(K_ANON_ID, fromDevice)
            return fromDevice
        }
        store.getString(K_ANON_ID)?.let { return it }
        val id = buildString(8) { repeat(8) { append(HEX[secureRandomInt(HEX.length)]) } }
        store.putString(K_ANON_ID, id)
        return id
    }

    /** 存档带过来的、另一台设备的标识；没有就是 null。 */
    fun fromArchive(): String? = store.getString(K_ANON_ID)?.takeIf { it != get() }

    private const val HEX = "0123456789abcdef"
}