package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.game.GameSyncContract
import com.xjtu.toolbox.game.LeaderboardIdentityChoice
import com.xjtu.toolbox.game.LeaderboardIdentityConflict

/**
 * 仅处理 `games` store 中的排行榜身份键（`board_uid` / `board_uid_at`）合并与冲突检测。
 * 最高分与对局战绩已由 #1666 的 [com.xjtu.toolbox.util.GameRecordKeys] + [SyncValueUnion] 处理。
 */
internal object GameIdentityMerger {

    data class MergeResult(
        val identityEntries: Map<String, TypedEntry>,
        val conflict: LeaderboardIdentityConflict?,
    )

    fun merge(
        local: Map<String, TypedEntry>,
        remote: Map<String, TypedEntry>,
        remoteFeedbackAnonId: String?,
        identityChoice: LeaderboardIdentityChoice?,
    ): MergeResult {
        val out = linkedMapOf<String, TypedEntry>()
        val rawName = GameSyncContract.STORE_NAME

        fun putEntry(key: String, value: StoreValue) {
            val at = listOfNotNull(local[key]?.at, remote[key]?.at).maxOrNull()
            out[key] = TypedEntry(
                rawName = rawName,
                base = rawName,
                suffix = "",
                key = key,
                value = value,
                at = at,
                hash = SyncValueCodec.hashValue(value),
            )
        }

        val remoteHasLegacy = GameSyncContract.hasLegacyLeaderboardData(remote.keys)
        var conflict: LeaderboardIdentityConflict? = null
        when (
            val identity = GameSyncContract.mergeIdentity(
                localUid = rawStringOf(local[GameSyncContract.KEY_LEADERBOARD_UID]?.value),
                localUidAt = rawStringOf(local[GameSyncContract.KEY_LEADERBOARD_UID_AT]?.value),
                remoteUid = rawStringOf(remote[GameSyncContract.KEY_LEADERBOARD_UID]?.value),
                remoteUidAt = rawStringOf(remote[GameSyncContract.KEY_LEADERBOARD_UID_AT]?.value),
                remoteFeedbackAnonId = remoteFeedbackAnonId,
                remoteHasLegacyLeaderboard = remoteHasLegacy,
                choice = identityChoice,
            )
        ) {
            is GameSyncContract.IdentityMergeResult.Conflict -> {
                conflict = identity.conflict
                // 冲突未解决前暂保留本机（上层 NeedsConfirmation 会拦截提交）
                rawStringOf(local[GameSyncContract.KEY_LEADERBOARD_UID]?.value)?.let {
                    putEntry(GameSyncContract.KEY_LEADERBOARD_UID, StoreValue.S(it))
                }
                rawStringOf(local[GameSyncContract.KEY_LEADERBOARD_UID_AT]?.value)?.let {
                    putEntry(GameSyncContract.KEY_LEADERBOARD_UID_AT, StoreValue.S(it))
                }
            }
            is GameSyncContract.IdentityMergeResult.Resolved -> {
                identity.uid?.let { putEntry(GameSyncContract.KEY_LEADERBOARD_UID, StoreValue.S(it)) }
                identity.uidAt?.let { putEntry(GameSyncContract.KEY_LEADERBOARD_UID_AT, StoreValue.S(it)) }
            }
        }
        return MergeResult(out, conflict)
    }

    /** 将标量 `StoreValue` 转为原始字符串，避免旧版全数字 `feedback/anon_id` 被反推成数值后丢失识别。 */
    internal fun rawStringOf(value: StoreValue?): String? = when (value) {
        is StoreValue.S -> value.v
        is StoreValue.I -> value.v.toString()
        is StoreValue.L -> value.v.toString()
        is StoreValue.F -> value.v.toString()
        is StoreValue.B -> value.v.toString()
        is StoreValue.SetValue, null -> null
    }
}
