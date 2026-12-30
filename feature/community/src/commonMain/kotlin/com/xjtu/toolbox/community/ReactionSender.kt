package com.xjtu.toolbox.community

import androidx.compose.runtime.mutableStateMapOf
import com.xjtu.toolbox.platform.NetworkFailure
import com.xjtu.toolbox.platform.classifyNetworkFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 同一账号的列表与详情共用。所有入口都在主线程按对象、表情分别提交。 */
internal class ReactionSender(
    private val repo: GithubDiscussionsRepository,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource.Monotonic,
    private val publish: (String, List<GithubReaction>) -> Unit,
) {
    private class Change(
        val mine: Boolean,
        val started: Long,
        val onFailure: (Throwable) -> Unit = {},
    ) {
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

    /** 详情可能已经退出，仍要把晚到的回应同步给列表。 */
    fun receive(id: String, remote: List<GithubReaction>, read: Long): List<GithubReaction> {
        val before = visible[id]
        val result = reconcile(id, remote, read)
        if (before != null && result != before) publish(id, result)
        return result
    }

    /** 列表与评论加载器自行发布整页，避免逐行回写，或把刷新误记为评论编辑。 */
    fun reconcile(id: String, remote: List<GithubReaction>, read: Long): List<GithubReaction> {
        val row = rows[id] ?: return remote
        if (read < row.lastRead) return current(id, remote)
        row.lastRead = read
        var result = remote
        val iterator = row.changes.iterator()
        while (iterator.hasNext()) {
            val (content, change) = iterator.next()
            val confirmed = change.confirmed
            val matches = remote.mine(content) == change.mine
            change.seenOnServer = matches && read > change.started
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
        val next = current(id, initial).toggled(content)
        val change = Change(next.mine(content), ++sequence, onFailure)
        row.changes[content] = change
        visible[id] = next
        publish(id, next)
        // 同一表情只发一个请求，连点时先更新界面，等当前请求结束再提交最后的选择。
        if (previous != null && previous.confirmed == null) return
        scope.launch {
            var saved = !change.mine
            var protection = previous
            var request = change
            while (true) {
                val error = repo.react(id, content, request.mine).exceptionOrNull()
                // 提交结束前发出的读请求不能覆盖已确认的操作或回滚。
                row.lastRead = ++sequence
                val wanted = row.changes.getValue(content)
                if (error == null || request.confirmedByRead(error)) {
                    saved = request.mine
                    protection = Change(saved, request.started).also { it.confirmed = time.markNow() }
                }
                // 即使请求失败，GitHub 也可能已收到操作，仍需发出后续撤回。
                if (wanted.mine != request.mine) {
                    request = wanted
                    continue
                }
                if (protection == null) row.changes.remove(content) else row.changes[content] = protection
                if (wanted.mine != saved) {
                    val reverted = current(id, next).toggled(content)
                    visible[id] = reverted
                    publish(id, reverted)
                    wanted.onFailure(checkNotNull(error))
                }
                break
            }
        }
    }

    // 只有传输中断时才采信后续读取。明确的 API 拒绝必须回滚并提示。
    private fun Change.confirmedByRead(error: Throwable): Boolean {
        if (!seenOnServer) return false
        val network = classifyNetworkFailure(error)
        return network == NetworkFailure.TIMEOUT || network == NetworkFailure.IO
    }
}
