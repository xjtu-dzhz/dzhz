package com.xjtu.toolbox.platform

/**
 * 设备级匿名标识（不含学号账号）：反馈用它把同一个人的多条反馈串起来。小游戏全服榜早先也用它，
 * 升级前上过榜的设备接着用，之后各有各的，见 `LeaderboardStore`。
 *
 * 能拿到设备级安装 ID（Android 的 `ANDROID_ID` 哈希）就用它，不写存储；拿不到（桌面 / Web）
 * 就用第一次生成的随机串。存储键沿用反馈那份 `feedback/anon_id`，老数据不丢。
 */
object AnonymousId {
    private const val PREFS = "feedback"
    private const val K_ANON_ID = "anon_id"
    private const val SALT = "feedback"

    /** `by lazy`：Android 的 `keyValueStore` 要等 `initAndroidPlatform` 交进 `Context`。 */
    private val store by lazy { keyValueStore(PREFS) }

    fun get(): String {
        // 存着的可能是存档从另一台设备带来的：不用它，也不盖掉它，见 [stored]
        deviceInstallId(SALT)?.let { return it }
        store.getString(K_ANON_ID)?.let { return it }
        val id = buildString(8) { repeat(8) { append(HEX[secureRandomInt(HEX.length)]) } }
        store.putString(K_ANON_ID, id)
        return id
    }

    /** 存储里的那份。存档会带着它走，不一定是这台设备的。 */
    fun stored(): String? = store.getString(K_ANON_ID)

    private const val HEX = "0123456789abcdef"
}