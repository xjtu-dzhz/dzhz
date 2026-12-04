package com.xjtu.toolbox.notification

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.ExamCountdown
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.util.AppJson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.Serializable
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** 提醒基线由后台检查独占，日程页等展示缓存的读写不会推进它。 */
internal class ExamChangeTracker(
    private val storeFor: (String?) -> KeyValueStore = { keyValueStore("exam_change_watch" + AccountContext.suffixFor(it)) },
) {
    @Serializable
    private data class Snapshot(val exams: List<ExamItem>, val pending: Change? = null)

    @Serializable
    internal data class Change(val id: String, val lines: List<String>)

    /**
     * 把取数和落盘串起来，上一轮响应不会晚于下一轮提交。先持久化变更，再用同一 ID 写消息收纳；
     * 收纳写入失败可以重试，收纳成功后清除待发送记录，系统通知只尝试一次。
     */
    @OptIn(ExperimentalUuidApi::class)
    suspend fun check(
        account: String?,
        term: String,
        isCurrent: () -> Boolean,
        now: () -> LocalDateTime,
        fetch: suspend () -> List<ExamItem>?,
        post: (Change) -> Unit,
        deliver: (Change) -> Unit,
        onExams: (List<ExamItem>) -> Unit,
    ) = mutex.withLock {
        if (!isCurrent()) return@withLock
        val exams = fetch() ?: return@withLock
        if (!isCurrent()) return@withLock
        val store = storeFor(account)
        val key = "term_$term"
        fun save(snapshot: Snapshot) = store.putString(key, AppJson.encodeToString(snapshot))
        fun sendPending(snapshot: Snapshot): Snapshot {
            val change = snapshot.pending ?: return snapshot
            post(change)
            val sent = snapshot.copy(pending = null)
            save(sent)
            deliver(change)
            return sent
        }

        val previous = store.getString(key)
            ?.let { runCatching { AppJson.decodeFromString<Snapshot>(it) }.getOrNull() }
            ?.let(::sendPending)
        if (exams.isEmpty()) {
            onExams(exams)
            return@withLock
        }
        val comparison = ExamCountdown.compare(previous?.exams, exams, now()) ?: return@withLock
        // 顺序变化不需要改写提醒基线。
        if (previous == null || previous.exams.toSet() != comparison.exams.toSet()) {
            val pending = comparison.changes.takeIf { it.isNotEmpty() }?.let { Change(Uuid.random().toString(), it) }
            val snapshot = Snapshot(comparison.exams, pending)
            save(snapshot)
            sendPending(snapshot)
        }
        onExams(exams)
    }

    private companion object {
        val mutex = Mutex()
    }
}
