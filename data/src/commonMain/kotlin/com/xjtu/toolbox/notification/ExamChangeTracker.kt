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

/** 删除账号的本地缓存时，等正在处理的考试检查退出后再清理提醒快照。 */
suspend fun clearExamChangeReminderCache(account: String) = ExamChangeTracker().clear(account)

/** 提醒基线由后台检查独占，日程页等展示缓存的读写不会推进它。 */
internal class ExamChangeTracker(
    private val store: KeyValueStore = keyValueStore("exam_change_watch"),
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
        val prefix = termKeyPrefix(account)
        val key = prefix + term
        fun load(key: String) = store.getString(key)
            ?.let { runCatching { AppJson.decodeFromString<Snapshot>(it) }.getOrNull() }
        fun save(key: String, snapshot: Snapshot) = store.putStringDurably(key, AppJson.encodeToString(snapshot))
        fun sendPending(key: String, snapshot: Snapshot): Snapshot {
            val change = snapshot.pending ?: return snapshot
            post(change)
            val sent = snapshot.copy(pending = null)
            save(key, sent)
            deliver(change)
            return sent
        }

        // 待投递事件可跨学期重试，也不依赖本轮能否拉到考试表。
        for (oldKey in store.keys().filter { it.startsWith(prefix) && it != key }) {
            if (!isCurrent()) return@withLock
            load(oldKey)?.let { sendPending(oldKey, it) }
        }
        if (!isCurrent()) return@withLock
        val previous = load(key)?.let { sendPending(key, it) }
        val exams = fetch() ?: return@withLock
        if (!isCurrent()) return@withLock
        val comparison = ExamCountdown.compare(previous?.exams, exams, now())
        // 顺序变化不需要改写提醒基线。
        if (comparison != null && (previous == null || previous.exams.toSet() != comparison.exams.toSet())) {
            val pending = comparison.changes.takeIf { it.isNotEmpty() }?.let { Change(Uuid.random().toString(), it) }
            val snapshot = Snapshot(comparison.exams, pending)
            save(key, snapshot)
            sendPending(key, snapshot)
        }
        // 比较无法确认时，仍处理响应里的可用考试和临近提醒。
        onExams(exams.filter { it.courseCode.isNotBlank() || it.courseName.isNotBlank() })
    }

    suspend fun clear(account: String) = mutex.withLock {
        val prefix = termKeyPrefix(account)
        store.keys().filter { it.startsWith(prefix) }.forEach { store.putStringDurably(it, null) }
    }

    private fun termKeyPrefix(account: String?): String = "${AccountContext.suffixFor(account)}/term_"

    private companion object {
        val mutex = Mutex()
    }
}
