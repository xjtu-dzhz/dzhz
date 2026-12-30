package com.xjtu.toolbox.community

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 同一账号的列表与详情共用。所有入口都在主线程按对象、表情分别提交。 */
internal class DiscussionReactionState(
    private val repo: GithubDiscussionsRepository,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource.Monotonic,
    private val publish: (String, List<GithubReaction>) -> Unit,
) {
    private class Change(val mine: Boolean) {
        var confirmed: TimeMark? = null
        var seenOnServer = false
    }
    private class Row(var lastRead: Long = 0) {
        val changes = mutableMapOf<String, Change>()
    }

    private val rows = mutableMapOf<String, Row>()
    private val visible = mutableStateMapOf<String, List<GithubReaction>>()
    private var sequence = 0L

    fun beginRead() = ++sequence

    fun current(id: String, fallback: List<GithubReaction>) = visible[id] ?: fallback

    /** 只跟踪打开过或操作过的对象。读响应可以更新别人的票数，不能把本人的操作算两遍。 */
    fun receive(id: String, remote: List<GithubReaction>, read: Long): List<GithubReaction> {
        val row = rows[id] ?: return remote
        if (read < row.lastRead) return current(id, remote)
        row.lastRead = read
        var result = remote
        val iterator = row.changes.iterator()
        while (iterator.hasNext()) {
            val (content, change) = iterator.next()
            val confirmed = change.confirmed
            val matches = remote.mine(content) == change.mine
            change.seenOnServer = matches
            // GitHub 写后立即查询可能仍返回旧值。读到一致值就放手，跨设备变更也不会被永久遮住。
            if (confirmed != null && (matches || confirmed.elapsedNow() >= 15.seconds)) {
                iterator.remove()
            } else if (!matches) {
                result = result.toggled(content)
            }
        }
        visible[id] = result
        return result
    }

    fun track(id: String, initial: List<GithubReaction>) {
        rows.getOrPut(id) { Row() }
        if (id !in visible) visible[id] = initial
    }

    fun toggle(id: String, content: String, initial: List<GithubReaction>, onFailure: (Throwable) -> Unit = {}) {
        track(id, initial)
        val row = rows.getValue(id)
        val previous = row.changes[content]
        if (previous != null && previous.confirmed == null) return
        val next = current(id, initial).toggled(content)
        val change = Change(next.mine(content))
        row.changes[content] = change
        visible[id] = next
        publish(id, next)
        scope.launch {
            val result = repo.react(id, content, change.mine)
            // 提交结束前发出的读请求不能在此后用旧结果覆盖已确认的操作或回滚。
            row.lastRead = ++sequence
            result.fold(onSuccess = {
                change.confirmed = time.markNow()
            }, onFailure = { error ->
                // 写请求超时，但刷新已经读到了目标状态，保留服务端的计数。
                if (change.seenOnServer) {
                    row.changes.remove(content)
                    return@fold
                }
                if (previous == null) row.changes.remove(content) else row.changes[content] = previous
                val reverted = current(id, next).toggled(content)
                visible[id] = reverted
                publish(id, reverted)
                onFailure(error)
            })
        }
    }
}
