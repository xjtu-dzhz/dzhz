package com.xjtu.toolbox.util

/**
 * 小游戏成绩在 `games` 里的键名。游戏那边读写、存档那边合并，两边认的是同一套。
 *
 * 成绩都只增不减，几台设备的值不一样时取大的就不会丢：
 * - 最高分 `best_<游戏>`，各台共用一个键。
 * - 战绩 `<游戏>_<结果>_<难度>` 是分设备之前的累计，不再改，留作大家共同的底数；之后的记在
 *   `<同名>|g<代>|<设备>`，每台只写自己的，用的时候加在一起。
 * - 用户清除后换下一代（[clearedKey] 记着第几代），以前各代的不再算。光删掉键的话，
 *   没联网的设备下次同步会把旧成绩带回来。
 */
object GameRecordKeys {
    const val STORE = "games"

    /** 没打完、还没上报的一局，后接游戏名。只和这台设备有关，不同步。 */
    const val RUN_PENDING = "run_pending_"

    private const val CLEARED = "cleared|"
    private val result = Regex("^[a-z0-9]+_(win|loss|draw)_.+")

    fun clearedKey(record: String): String = CLEARED + record

    /** [record] 在第 [generation] 代的共用键；没清除过时就是原来的键名。 */
    fun sharedKey(record: String, generation: Int): String = if (generation == 0) record else "$record|g$generation"

    /** [record] 在第 [generation] 代、各设备的键共同的开头，后面接设备编号。 */
    fun devicePrefix(record: String, generation: Int): String = "$record|g$generation|"

    /** 是不是只增不减的数：合并时取大的，不比新旧。 */
    fun growsOnly(store: String, key: String): Boolean =
        store == STORE && (key.startsWith("best_") || key.startsWith(CLEARED) || result.matches(key))
}
