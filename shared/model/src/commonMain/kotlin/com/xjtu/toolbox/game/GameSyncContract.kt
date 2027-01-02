package com.xjtu.toolbox.game

import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.util.GameRecordKeys

/** 用户在多端排行榜身份冲突时的选择。 */
enum class LeaderboardIdentityChoice {
    KEEP_LOCAL,
    KEEP_REMOTE,
}

/** 排行榜身份冲突详情（仅涉及 `games/board_uid`，与 `feedback/anon_id` 完全独立）。 */
data class LeaderboardIdentityConflict(
    val localUid: String,
    val remoteUid: String,
    val isLegacyRemote: Boolean = false,
)

/** 跨模块变更通知：`:feature:settings` 在同步/导入/撤销写回后通知 `:feature:game` 刷新 `GameStore.version`。 */
object GameStoreChangeNotifier {
    private val lock = Any()
    private val listeners = mutableListOf<() -> Unit>()

    fun addListener(listener: () -> Unit) {
        synchronizedBlock(lock) {
            if (listener !in listeners) listeners += listener
        }
    }

    fun removeListener(listener: () -> Unit) {
        synchronizedBlock(lock) {
            listeners -= listener
        }
    }

    fun notifyChanged() {
        val snapshot = synchronizedBlock(lock) { listeners.toList() }
        snapshot.forEach { listener ->
            runCatching { listener() }
        }
    }
}

/**
 * 小游戏排行榜身份与同步键契约（放在 `:shared:model`，让 `:feature:game` 与 `:feature:settings` 互不依赖）。
 *
 * 最高分与对局战绩合并规则已复用 [GameRecordKeys]（#1666），此处仅维护排行榜身份解耦、跨端迁移与类型约束。
 */
object GameSyncContract {
    const val STORE_NAME = GameRecordKeys.STORE
    const val FEEDBACK_STORE_NAME = "feedback"
    const val FEEDBACK_ANON_ID_KEY = "anon_id"

    const val KEY_LEADERBOARD_UID = "board_uid"
    const val KEY_LEADERBOARD_UID_AT = "board_uid_at"

    const val BOARD_NAME_PREFIX = "board_name_"
    const val BOARD_SILENT_PREFIX = "board_silent_"

    const val RUN_PENDING_PREFIX = "run_pending_"

    fun boardNameKey(game: String): String = "$BOARD_NAME_PREFIX$game"
    fun boardSilentKey(game: String): String = "$BOARD_SILENT_PREFIX$game"

    /** 是否为局内未上报账本键（仅本机有效，不同步）。 */
    fun isRunPendingKey(key: String): Boolean = key.startsWith(RUN_PENDING_PREFIX)

    /** 是否为本契约管理的排行榜身份键。 */
    fun isIdentityKey(key: String): Boolean =
        key == KEY_LEADERBOARD_UID || key == KEY_LEADERBOARD_UID_AT

    /** 这些键必须始终按字符串 `StoreValue.S` 导出与导入，防止纯数字/十六进制被反推成 Int/Float。 */
    fun isForcedStringKey(key: String): Boolean =
        key == KEY_LEADERBOARD_UID ||
            key == KEY_LEADERBOARD_UID_AT ||
            key.startsWith(BOARD_NAME_PREFIX)

    /** 是否有历史排行榜偏好（`board_name_*` / `board_silent_*`，统一用于判定旧版是否参与过排行榜）。 */
    fun hasLegacyLeaderboardData(keys: Set<String>): Boolean =
        keys.any { k ->
            k.startsWith(BOARD_NAME_PREFIX) || k.startsWith(BOARD_SILENT_PREFIX)
        }

    /** 排行榜身份合并判定结果。 */
    sealed interface IdentityMergeResult {
        data class Resolved(val uid: String?, val uidAt: String?) : IdentityMergeResult
        data class Conflict(val conflict: LeaderboardIdentityConflict) : IdentityMergeResult
    }

    fun mergeIdentity(
        localUid: String?,
        localUidAt: String?,
        remoteUid: String?,
        remoteUidAt: String?,
        remoteFeedbackAnonId: String?,
        remoteHasLegacyLeaderboard: Boolean,
        choice: LeaderboardIdentityChoice?,
    ): IdentityMergeResult {
        val lUid = localUid?.takeIf { it.isNotBlank() }
        val rUid = remoteUid?.takeIf { it.isNotBlank() }
        val legacyUid = if (rUid == null && remoteHasLegacyLeaderboard) {
            remoteFeedbackAnonId?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val effectiveRemoteUid = rUid ?: legacyUid

        return when {
            lUid == null && effectiveRemoteUid == null -> IdentityMergeResult.Resolved(null, null)
            lUid == null -> IdentityMergeResult.Resolved(effectiveRemoteUid, remoteUidAt?.takeIf { it.isNotBlank() })
            effectiveRemoteUid == null -> IdentityMergeResult.Resolved(lUid, localUidAt?.takeIf { it.isNotBlank() })
            lUid == effectiveRemoteUid -> IdentityMergeResult.Resolved(lUid, pickUidAt(localUidAt, remoteUidAt))
            choice == LeaderboardIdentityChoice.KEEP_LOCAL ->
                IdentityMergeResult.Resolved(lUid, localUidAt?.takeIf { it.isNotBlank() })
            choice == LeaderboardIdentityChoice.KEEP_REMOTE ->
                IdentityMergeResult.Resolved(effectiveRemoteUid, remoteUidAt?.takeIf { it.isNotBlank() })
            else -> IdentityMergeResult.Conflict(
                LeaderboardIdentityConflict(
                    localUid = lUid,
                    remoteUid = effectiveRemoteUid,
                    isLegacyRemote = rUid == null && legacyUid != null,
                ),
            )
        }
    }

    private fun pickUidAt(localAt: String?, remoteAt: String?): String? {
        val l = localAt?.toLongOrNull()
        val r = remoteAt?.toLongOrNull()
        return when {
            l != null && r != null -> minOf(l, r).toString()
            l != null -> l.toString()
            r != null -> r.toString()
            !localAt.isNullOrBlank() -> localAt
            !remoteAt.isNullOrBlank() -> remoteAt
            else -> null
        }
    }
}
