package com.xjtu.toolbox.game.board

import com.xjtu.toolbox.game.GameStore
import com.xjtu.toolbox.game.GameSyncContract
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.secureRandomInt
import com.xjtu.toolbox.platform.synchronizedBlock
import kotlin.time.Clock

/**
 * 榜单的本地状态：独立榜单 UID、以及这个玩家在这款游戏上用什么名字上榜、以后还要不要再问。
 *
 * 按游戏分开存：玩家可能想在 2048 上挂真名、在跳一跳上匿名，这是两次独立的选择。
 *
 * 身份与反馈系统（`feedback/anon_id`）完全解耦，单独保存在 `games/board_uid`，可随 WebDAV 存档跨端迁移。
 * 旧版本升级且已有榜单偏好（`board_name_*` / `board_silent_*`）时，仅只读一次 `feedback/anon_id` 迁入 `board_uid`；
 * 若原本没有 `feedback/anon_id` 或为新玩家，则生成完全独立的随机 8 位十六进制匿名 ID。迁移不会写入 `feedback/anon_id`，也不会自动上传本地成绩。
 */
object LeaderboardStore {

    /** 匿名上榜时上传的名字。玩家自定义的名字不允许等于它，见 [Leaderboard.sanitizeName]。 */
    const val ANONYMOUS = "匿名"

    private const val HEX = "0123456789abcdef"
    private val uidLock = Any()

    internal var legacyAnonIdProvider: () -> String? = {
        keyValueStore(GameSyncContract.FEEDBACK_STORE_NAME)
            .getString(GameSyncContract.FEEDBACK_ANON_ID_KEY)
            ?.takeIf { it.isNotBlank() }
    }
    internal var nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }

    /**
     * 榜单身份 = 独立于反馈系统的匿名 ID，保存在 `games/board_uid`。
     *
     * **为什么不按账户做。** 「同一个账户只有一行」需要用学号派生一个稳定 ID，但学号是公开可枚举的
     * （校区分段 + 年份 + 院系 + 序号），而 App 是公开的、盐就在源码里：拿到榜单库的人把候选挨个
     * 算一遍就能反查出每行是谁。所以排行榜使用独立随机匿名 ID，并可通过 WebDAV 存档在用户自己的设备间迁移。
     *
     * 榜上显示什么仍由玩家自己决定：昵称留空即匿名，那才是「隐藏我是谁」的那一层。
     */
    fun uid(): String {
        GameStore.getString(GameSyncContract.KEY_LEADERBOARD_UID)?.takeIf { it.isNotBlank() }?.let { return it }
        return synchronizedBlock(uidLock) {
            GameStore.getString(GameSyncContract.KEY_LEADERBOARD_UID)?.takeIf { it.isNotBlank() }?.let { return@synchronizedBlock it }
            val hasLegacyBoardPrefs = GameSyncContract.hasLegacyLeaderboardData(GameStore.keys())
            val migrated = if (hasLegacyBoardPrefs) {
                runCatching { legacyAnonIdProvider() }.getOrNull()?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val id = migrated ?: generateRandomUid()
            GameStore.putString(GameSyncContract.KEY_LEADERBOARD_UID, id)
            GameStore.putString(GameSyncContract.KEY_LEADERBOARD_UID_AT, nowMs().toString())
            id
        }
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

    private fun generateRandomUid(): String =
        buildString(8) { repeat(8) { append(HEX[secureRandomInt(HEX.length)]) } }

    private fun nameKey(game: String) = GameSyncContract.boardNameKey(game)

    private fun silentKey(game: String) = GameSyncContract.boardSilentKey(game)
}