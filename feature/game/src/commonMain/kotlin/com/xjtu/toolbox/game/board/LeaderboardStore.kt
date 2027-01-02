package com.xjtu.toolbox.game.board

import com.xjtu.toolbox.game.GameStore
import com.xjtu.toolbox.platform.AnonymousId
import com.xjtu.toolbox.platform.deviceInstallId
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.secureRandomInt
import com.xjtu.toolbox.util.GameRecordKeys
import com.xjtu.toolbox.util.UsageLog

/**
 * 榜单的本地状态：这台设备用哪个身份上榜，在每款游戏上用什么名字、以后还要不要再问。
 *
 * 名字和要不要问按游戏分开存：玩家可能想在 2048 上挂真名、在跳一跳上匿名，这是两次独立的选择。
 *
 * 服务端按「游戏 + 身份」去重，同一个身份在同一款游戏里只会有一行，改了名字也是改那一行。
 */
object LeaderboardStore {

    /** 匿名上榜时上传的名字。玩家自定义的名字不允许等于它，见 [Leaderboard.sanitizeName]。 */
    const val ANONYMOUS = "匿名"

    private const val UID = "board_uid"
    private const val SETTLED = "board_settled"
    private const val PUBLISHED = "$UID|"
    /** 身份可能全是数字，存档会把它猜成整数，前面加个字母。 */
    private const val MARK = "u:"

    /** 这台设备自己的选择，不进存档：几台设备各选各的，同步时才不会互相盖掉。 */
    private val thisDevice get() = keyValueStore("usage_device")
    private val games get() = keyValueStore(GameRecordKeys.STORE)

    /**
     * 榜单身份：一台设备一份的匿名标识，和反馈用的分开。
     *
     * **为什么不按账户做。** 「同一个账户只有一行」需要用学号派生一个稳定 ID，但学号是公开可枚举的
     * （校区分段 + 年份 + 院系 + 序号），而 App 是公开的、盐就在源码里：拿到榜单库的人把候选挨个
     * 算一遍就能反查出每行是谁，换什么哈希都一样——实测完整学号在一张消费级显卡上是秒级。
     * 加迭代只是把成本抬到"天级"，挡得住顺手而为，挡不住铁了心的人。姓名同理，而且姓名还会变。
     *
     * 所以身份是设备级的，想在几台设备上用同一个，靠用户自己的存档带过去：上过榜的身份经 [publish]
     * 写进同步的那份，别的设备看到了让用户选沿用哪个（[others]），不自己替用户换。
     *
     * 第一次用时定下来：以前玩过的接着用反馈那个 ID，榜上的记录才接得上；没玩过的新起一个。
     * 同一台手机上的正式版和开发版由设备标识算出来，是同一个。
     */
    fun uid(): String = thisDevice.getString(UID) ?: firstUid().also { thisDevice.putStringDurably(UID, it) }

    private fun firstUid(): String {
        val played = games.keys().any { it.startsWith("best_") || it.startsWith("board_") }
        return if (played) AnonymousId.get()
        else deviceInstallId("leaderboard") ?: List(16) { secureRandomInt(16).digitToChar(16) }.joinToString("")
    }

    /** 这台设备的身份已经在榜上了：记进同步的那份，别的设备才能沿用。 */
    fun publish() {
        val key = PUBLISHED + UsageLog.deviceId()
        val value = MARK + uid()
        if (games.getString(key) != value) games.putString(key, value)
    }

    /** 存档里带来的、这台设备没在用、用户也还没选过的身份。不一定在榜上，问之前先查。 */
    fun others(): Set<String> {
        val store = games
        val published = store.keys().filter { it.startsWith(PUBLISHED) }.mapNotNull { store.getString(it)?.removePrefix(MARK) }
        // 旧版本没有单独记榜单身份，存档里只有反馈那个 ID
        return (published + listOfNotNull(AnonymousId.fromArchive())).toSet() - uid() - settled()
    }

    private fun settled(): Set<String> = thisDevice.getString(SETTLED).orEmpty().split('|').toSet()

    /** 沿用 [uid] 上榜。名字和「不再提示」按游戏存，不受影响。 */
    fun adopt(uid: String) {
        thisDevice.putStringDurably(UID, uid)
        publish()
    }

    /** 不用 [uids]，以后也不再问。 */
    fun decline(uids: Collection<String>) =
        thisDevice.putString(SETTLED, (settled() + uids).filter { it.isNotEmpty() }.joinToString("|"))

    /** 本机在这款游戏上选过的身份；从没选过返回 null（那就该弹一次询问）。 */
    fun identity(game: String): Identity? {
        if (!GameStore.contains(nameKey(game))) return null
        return Identity(
            // 存的是空串 = 当时选了匿名；空串和「没存过」必须分得开，否则每次开局都会重问
            name = GameStore.getString(nameKey(game))?.takeIf { it.isNotBlank() },
            silent = GameStore.getBoolean(silentKey(game), false),
        )
    }

    fun remember(game: String, name: String?, silent: Boolean) {
        GameStore.putString(nameKey(game), name.orEmpty())
        GameStore.putBoolean(silentKey(game), silent)
    }

    /**
     * 忘掉这款游戏的身份，下次上榜重新问一遍。
     *
     * 用在名字被判不合适的场合：本机记的名字可能是在旧词表下通过的，
     * 服务端现在不收，那就不该继续拿它去撞墙。
     */
    fun forget(game: String) {
        GameStore.remove(nameKey(game))
        GameStore.remove(silentKey(game))
    }

    /** [name] 为 null 表示匿名上榜；[silent] 为 true 表示以后上榜不再询问。 */
    data class Identity(val name: String?, val silent: Boolean)

    private fun nameKey(game: String) = "board_name_$game"

    private fun silentKey(game: String) = "board_silent_$game"
}