package com.xjtu.toolbox.community

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 回应的唯一一份状态：同一账号的列表与详情共用，所有入口都在主线程调用。
 *
 * 点击立即改界面，请求按「对象 + 表情」排队，同时只有一个在路上；它回来以后如果又点过，按最后那一下再发一次。
 * 离开页面不取消已经点下的操作。
 */
internal class DiscussionReactionState(
    private val repo: GithubDiscussionsRepository,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource.Monotonic,
    private val publish: (String, List<GithubReaction>) -> Unit,
) {
    /** 一个表情上自己的改动。没有请求在路上、保护期也过了就删掉，之后完全以服务端为准。 */
    private class Change(
        /** 服务端上自己有没有这个回应，以最近一次成功的提交为准。 */
        var saved: Boolean,
    ) {
        /** 最后一次点击要的结果，界面显示的就是它。 */
        var wanted = saved
        var onFailure: (Throwable) -> Unit = {}

        /** 在路上的请求要的结果；没有请求时为 null。 */
        var sending: Boolean? = null
        /** 这次请求发出时的序号，早于它的读取不能证明它生效。 */
        var sentAt = 0L
        /** 请求发出以后，有一次读取已经是它要的结果。 */
        var seenOnServer = false
        /** [saved] 是什么时候提交成功的；没成功过为 null。 */
        var savedAt: TimeMark? = null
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
            val mine = remote.mine(content)
            if (change.sending != null) {
                change.seenOnServer = mine == change.sending && read > change.sentAt
            } else if (mine == change.wanted || change.savedAt.let { it == null || it.elapsedNow() >= PROTECTION }) {
                // GitHub 写后立即查询可能仍返回旧值。读到一致值就放手，跨设备变更也不会被永久遮住。
                iterator.remove()
                continue
            }
            if (mine != change.wanted) result = result.toggled(content)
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
        val change = row.changes.getOrPut(content) { Change(saved = current(id, initial).mine(content)) }
        change.wanted = !change.wanted
        change.onFailure = onFailure
        show(id, current(id, initial).toggled(content))
        if (change.sending != null) return
        change.sending = change.wanted
        // 点了就要送到：离开页面会取消 scope，不能让最后那一下丢在半路
        scope.launch { withContext(NonCancellable) { submit(id, content, row, change) } }
    }

    private suspend fun submit(id: String, content: String, row: Row, change: Change) {
        var error: Throwable?
        do {
            val next = change.wanted
            change.sending = next
            change.seenOnServer = false
            change.sentAt = ++sequence
            error = repo.react(id, content, next).exceptionOrNull()
            // 提交结束前发出的读请求不能在此后用旧结果覆盖已确认的操作或回滚。
            row.lastRead = ++sequence
            // 传输中断时不知道写进去没有，之后读到过就算成功；GitHub 明确拒绝的必须回滚并提示。
            if (error == null || (change.seenOnServer && !error.isRejection())) {
                error = null
                change.saved = next
                change.savedAt = time.markNow()
            }
            // 没成功也可能是写进去了、只是结果没收到：期间点过撤回就照样发出去
        } while (change.wanted != next)
        change.sending = null

        val undo = change.wanted != change.saved
        change.wanted = change.saved
        // 从没成功过，没有要保护的结果
        if (change.savedAt == null) row.changes.remove(content)
        if (!undo) return
        show(id, visible.getValue(id).toggled(content))
        error?.let(change.onFailure)
    }

    private fun show(id: String, reactions: List<GithubReaction>) {
        visible[id] = reactions
        publish(id, reactions)
    }

    private fun Throwable.isRejection() =
        this is GithubApiException || this is GithubDiscussionException || this is GithubSignedOutException

    private companion object {
        /** 写成功以后这么久内，读到的旧结果不采用。 */
        val PROTECTION = 15.seconds
    }
}
