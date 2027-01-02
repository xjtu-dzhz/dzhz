package com.xjtu.toolbox.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.game.blocks.BlocksMode
import com.xjtu.toolbox.game.blocks.blocksRecordId
import com.xjtu.toolbox.game.board.LeaderboardStore
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.util.GameRecordKeys
import com.xjtu.toolbox.util.UsageLog
import com.xjtu.toolbox.util.singletonState

/**
 * 小游戏的本地记录：最高分与胜负战绩。
 *
 * 全部存在一份 `keyValueStore("games")` 里，本身**不上传、不进任何网络请求**。
 *
 * 唯一的例外是分数类游戏的**全服榜**：够上榜的成绩会由 [com.xjtu.toolbox.game.board.Leaderboard]
 * 另发一份到自建服务端，上传的只有游戏、分数、名字和一个设备级匿名 ID。这份记录仍是本地的
 * 权威——榜拉不到、网断了都不影响这里的数字，对弈类战绩则始终不发给我们。
 *
 * 用户自己开了同步时，几台设备的成绩会合到一起：最高分取大的，战绩相加，键名见 [GameRecordKeys]。
 */
object GameStore {

    private fun store() = keyValueStore(GameRecordKeys.STORE)

    val titles = mapOf(
        AppRoute.GameMerge.id to "合成西交大", AppRoute.Game2048.id to "GPA 2048",
        AppRoute.GameBlocks.id to "方块", AppRoute.GameHop.id to "跳一跳",
        AppRoute.GameGomoku.id to "五子棋", AppRoute.GameGo.id to "围棋", AppRoute.GameXiangqi.id to "象棋",
    )

    fun recentRoutes(): List<String> = store().getString("recent_routes").orEmpty().split('|').filter { it in titles }

    fun summary(routeId: String): String? {
        val game = when (routeId) {
            AppRoute.GameMerge.id -> GameIds.MERGE
            AppRoute.Game2048.id -> GameIds.G2048
            AppRoute.GameBlocks.id -> GameIds.BLOCKS
            AppRoute.GameHop.id -> GameIds.HOP
            AppRoute.GameGomoku.id -> GameIds.GOMOKU
            AppRoute.GameGo.id -> GameIds.GO
            AppRoute.GameXiangqi.id -> GameIds.XIANGQI
            else -> return null
        }
        if (game in listOf(GameIds.GOMOKU, GameIds.GO, GameIds.XIANGQI)) {
            val modes = listOf("easy", "hard", "hell", "local", "online")
            val (wins, losses, draws) = results(game, modes)
            return if (wins + losses + draws > 0) "$wins 胜 · $losses 负 · $draws 和" else "继续对弈"
        }
        val best = if (game == GameIds.BLOCKS) com.xjtu.toolbox.game.blocks.BlocksMode.entries.maxOf { bestScore(com.xjtu.toolbox.game.blocks.blocksRecordId(it)) } else bestScore(game)
        return if (best > 0) "最高 $best" else "继续挑战"
    }

    fun recordOpened(routeId: String) {
        if (routeId !in titles) return
        // 趁还没有成绩先定下榜单身份：它靠有没有成绩分辨是不是以前玩过的
        LeaderboardStore.uid()
        store().putString("recent_routes", (listOf(routeId) + recentRoutes()).distinct().take(4).joinToString("|"))
        version++
    }

    /** 战绩每变一次加一，合集页据此重读。 */
    var version by singletonState { mutableIntStateOf(0) }
        private set

    // ── 分数类（2048、合成西交大…）──

    fun bestScore(game: String): Int = store().let { it.getInt(bestKey(it, game), 0) }

    /** 只增不减：传进来的分数低于已有记录时什么都不做，调用方不必自己比。 */
    fun submitScore(game: String, score: Int) {
        val s = store()
        val key = bestKey(s, game)
        if (score > s.getInt(key, 0)) {
            s.putInt(key, score)
            version++
        }
    }

    private fun bestKey(store: KeyValueStore, game: String): String =
        "best_$game".let { GameRecordKeys.sharedKey(it, generation(store, it)) }

    private fun generation(store: KeyValueStore, record: String): Int = store.getInt(GameRecordKeys.clearedKey(record), 0)

    // ── 对弈类 ──

    fun wins(game: String, difficulty: String): Int = results(game, listOf(difficulty)).first

    fun losses(game: String, difficulty: String): Int = results(game, listOf(difficulty)).second

    fun draws(game: String, difficulty: String): Int = results(game, listOf(difficulty)).third

    /** 几个难度合计的胜、负、和。 */
    fun results(game: String, difficulties: List<String>): Triple<Int, Int, Int> {
        val s = store()
        // 网页上列一次键要扫整个 localStorage，只列一次
        val keys = s.keys()
        fun sum(result: GameResult) = difficulties.sumOf { total(s, keys, resultKey(game, it, result)) }
        return Triple(sum(GameResult.WIN), sum(GameResult.LOSS), sum(GameResult.DRAW))
    }

    /** [record] 这一代的总数：分设备之前的累计，加上每台设备各自记的。最高分没有分设备的键，就是它本身。 */
    private fun total(store: KeyValueStore, keys: Set<String>, record: String): Int {
        val generation = generation(store, record)
        val ofDevices = GameRecordKeys.devicePrefix(record, generation)
        return store.getInt(GameRecordKeys.sharedKey(record, generation), 0) +
            keys.filter { it.startsWith(ofDevices) }.sumOf { store.getInt(it, 0) }
    }

    fun recordResult(game: String, difficulty: String, result: GameResult) {
        val s = store()
        val record = resultKey(game, difficulty, result)
        val key = GameRecordKeys.devicePrefix(record, generation(s, record)) + UsageLog.deviceId()
        s.putInt(key, s.getInt(key, 0) + 1)
        version++
    }

    internal fun hasRecord(record: LocalGameRecord): Boolean {
        val s = store()
        val keys = s.keys()
        return record.keys.any { total(s, keys, it) > 0 }
    }

    /**
     * 先换代再删：中途被杀也已经清掉了。只删原来的键，还没升级的设备靠它知道清过；
     * 各代的留着不算，删得多了，别的设备同步时会停下来要用户确认。
     */
    internal fun clearRecord(record: LocalGameRecord) {
        if (!hasRecord(record)) return
        val storage = store()
        try {
            for (key in record.keys) {
                storage.putInt(GameRecordKeys.clearedKey(key), generation(storage, key) + 1)
                storage.remove(key)
            }
        } finally {
            version++
        }
    }

    internal fun bestScoreSnapshot(record: LocalGameRecord): Map<String, Int> {
        require(record.isScore)
        return record.keys.associate { key ->
            val game = key.removePrefix("best_")
            game to bestScore(game)
        }.filterValues { it > 0 }
    }

    internal fun restoreBestScores(scores: Map<String, Int>) {
        scores.forEach { (game, score) -> submitScore(game, score) }
    }


    fun getString(key: String): String? = store().getString(key)

    fun putString(key: String, value: String?) = store().putString(key, value)

    fun getBoolean(key: String, default: Boolean): Boolean = store().getBoolean(key, default)

    fun putBoolean(key: String, value: Boolean) = store().putBoolean(key, value)

    fun contains(key: String): Boolean = store().contains(key)

    fun remove(key: String) = store().remove(key)
}

enum class GameResult { WIN, LOSS, DRAW }

private fun resultKey(game: String, difficulty: String, result: GameResult): String =
    "${game}_${result.name.lowercase()}_$difficulty"

/** 清理时只删除对应的历史计数或最高分，键名兼容已有记录。 */
internal enum class LocalGameRecord(val label: String, game: String, vararg difficulties: String) {
    MERGE("合成西交大", GameIds.MERGE),
    G2048("GPA 2048", GameIds.G2048),
    BLOCKS("方块", GameIds.BLOCKS),
    HOP("跳一跳", GameIds.HOP),
    GOMOKU_AI("五子棋 · 人机", GameIds.GOMOKU, "easy", "hard", "hell"),
    GOMOKU_LOCAL("五子棋 · 同屏", GameIds.GOMOKU, "local"),
    GOMOKU_ONLINE("五子棋 · 联机", GameIds.GOMOKU, "online"),
    GO_LOCAL("围棋 · 同屏", GameIds.GO, "local"),
    GO_ONLINE("围棋 · 联机", GameIds.GO, "online"),
    XIANGQI_LOCAL("象棋 · 同屏", GameIds.XIANGQI, "local"),
    XIANGQI_ONLINE("象棋 · 联机", GameIds.XIANGQI, "online");

    val isScore = difficulties.isEmpty()
    val keys: List<String> = when {
        game == GameIds.BLOCKS -> BlocksMode.entries.map { "best_${blocksRecordId(it)}" } + "best_$game"
        isScore -> listOf("best_$game")
        else -> difficulties.flatMap { mode -> GameResult.entries.map { resultKey(game, mode, it) } }
    }
}

/** 游戏标识。 */
object GameIds {
    const val MERGE = "merge"       // 合成西交大
    const val G2048 = "2048"        // GPA 2048
    const val BLOCKS = "blocks"     // 方块，记录再按玩法分
    const val HOP = "hop"           // 跳一跳
    const val GOMOKU = "gomoku"     // 五子棋
    const val GO = "go"             // 围棋
    const val XIANGQI = "xiangqi"   // 象棋
}
