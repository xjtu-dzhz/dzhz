package com.xjtu.toolbox.game.board

import com.xjtu.toolbox.game.GameStore
import com.xjtu.toolbox.platform.AnonymousId
import com.xjtu.toolbox.platform.deviceInstallId
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.putStringOrKeep
import com.xjtu.toolbox.platform.secureRandomInt
import com.xjtu.toolbox.util.GameRecordKeys
import com.xjtu.toolbox.util.UsageLog

/**
 * 榜单的本地状态：在每款游戏上用哪个身份、什么名字上榜，以后还要不要再问。
 *
 * 都按游戏分开存：玩家可能想在 2048 上挂真名、在跳一跳上匿名，这是两次独立的选择；
 * 在一款游戏上沿用别的设备的身份，也不该让这台设备在其他榜上的名次不见。
 *
 * 服务端按「游戏 + 身份」去重，同一个身份在同一款游戏里只会有一行，改了名字也是改那一行。
 */
object LeaderboardStore {

    /** 匿名上榜时上传的名字。玩家自定义的名字不允许等于它，见 [Leaderboard.sanitizeName]。 */
    const val ANONYMOUS = "匿名"

    private const val UID = "board_uid"
    private const val DECLINED = "board_declined|"
    /** 不用再从旧标识里找的：查过不在榜上，或者是沿用别的之前用的。 */
    private const val EARLIER_DONE = "board_earlier_done|"
    /** 身份可能全是数字，存档会把它猜成整数，前面加个字母。 */
    private const val MARK = "u:"

    /** 这台设备自己的选择，不进存档：几台设备各选各的，同步时才不会互相盖掉。 */
    private val thisDevice get() = keyValueStore("usage_device")
    private val games get() = keyValueStore(GameRecordKeys.STORE)

    /**
     * 榜单身份：一台设备一份的匿名标识，和反馈用的分开；在某款游戏上沿用了别的，就用沿用的那个。
     *
     * **为什么不按账户做。** 「同一个账户只有一行」需要用学号派生一个稳定 ID，但学号是公开可枚举的
     * （校区分段 + 年份 + 院系 + 序号），而 App 是公开的、盐就在源码里：拿到榜单库的人把候选挨个
     * 算一遍就能反查出每行是谁，换什么哈希都一样——实测完整学号在一张消费级显卡上是秒级。
     * 加迭代只是把成本抬到"天级"，挡得住顺手而为，挡不住铁了心的人。姓名同理，而且姓名还会变。
     *
     * 所以身份是设备级的，想在几台设备上用同一个，靠用户自己的存档带过去：上过榜的身份经 [publish]
     * 写进同步的那份，别的设备看到了让用户选沿用哪个（[others]），不自己替用户换。
     */
    fun uid(game: String): String =
        thisDevice.getString("$UID|$game") ?: thisDevice.getString(UID) ?: firstUid().also { thisDevice.putStringOrKeep(UID, it) }

    /** 以前玩过的接着用反馈那个 ID，榜上的记录才接得上；没玩过的新起一个。 */
    private fun firstUid(): String {
        val played = games.keys().any { it.startsWith("best_") || it.startsWith("board_") }
        return if (played) AnonymousId.get()
        else deviceInstallId("leaderboard") ?: List(16) { secureRandomInt(16).digitToChar(16) }.joinToString("")
    }

    /** 这台设备的身份已经在 [game] 的榜上了：记进同步的那份，别的设备才能沿用。 */
    fun publish(game: String) {
        val key = "$UID|$game|${UsageLog.deviceId()}"
        val value = MARK + uid(game)
        if (games.getString(key) != value) games.putString(key, value)
    }

    /** [game] 上可能是这个用户的其他身份，已经在用的、选过不沿用的除外。不一定在榜上，问之前先查。 */
    fun others(game: String): Set<String> {
        val store = games
        val published = store.keys().filter { it.startsWith("$UID|$game|") }.mapNotNull { store.getString(it)?.removePrefix(MARK) }
        return (published + (earlier() - listed(EARLIER_DONE, game))).toSet() - uid(game) - listed(DECLINED, game)
    }

    /**
     * 没有单独记榜单身份的旧版本用的是反馈那个 ID：存档带来的别的设备的，和这台设备自己的
     * （重装过，或者同一台手机上还有另一个盒子）。
     */
    private fun earlier(): Set<String> = setOfNotNull(AnonymousId.fromOldVersion(), AnonymousId.get())

    /** 查过 [uid] 不在 [game] 的榜上。反馈那个 ID 查一次就够，不用每次开榜都多发一个请求。 */
    fun notRanked(game: String, uid: String) {
        if (uid in earlier()) enlist(EARLIER_DONE, game, listOf(uid))
    }

    /** 以后在 [game] 上沿用 [uid]。名字和「不再提示」不受影响。 */
    fun adopt(game: String, uid: String) {
        // 换下来的可能正是旧标识，不记下会马上又问要不要沿用它；别的设备还在用它的话，照样会问
        enlist(EARLIER_DONE, game, listOf(uid(game)))
        thisDevice.putStringOrKeep("$UID|$game", uid)
        publish(game)
    }

    /** 在 [game] 上不沿用 [uids]，不再问。 */
    fun decline(game: String, uids: Collection<String>) = enlist(DECLINED, game, uids)

    private fun listed(list: String, game: String): Set<String> =
        thisDevice.getString(list + game)?.split('|').orEmpty().toSet()

    private fun enlist(list: String, game: String, uids: Collection<String>) {
        if (uids.isNotEmpty()) thisDevice.putStringOrKeep(list + game, (listed(list, game) + uids).joinToString("|"))
    }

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