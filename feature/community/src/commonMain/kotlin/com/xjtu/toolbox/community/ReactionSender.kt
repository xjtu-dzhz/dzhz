package com.xjtu.toolbox.community

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 点回应：先改界面再发请求，连点时界面跟着每一下变。
 *
 * 同一个表情同时只有一个请求在路上：加和撤一起发会乱序到达，界面和 GitHub 就对不上了。
 * 等它回来，如果又点过，按最后那一下再发一次。
 */
internal class ReactionSender(
    private val scope: CoroutineScope,
    private val send: suspend (id: String, content: String, add: Boolean) -> Result<Unit>,
) {
    /** 还在路上的（对象 id 与表情），值是最后一次点击要的结果。 */
    private val wanted = mutableMapOf<Pair<String, String>, Boolean>()

    /**
     * @param read 界面上现在的回应，对象已经不在时给 null
     * @param write 换成新的回应
     */
    fun toggle(
        id: String,
        content: String,
        read: () -> List<GithubReaction>?,
        write: (List<GithubReaction>) -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        val shown = read() ?: return
        val before = shown.mine(content)
        val key = id to content
        val sending = key in wanted
        wanted[key] = !before
        write(shown.toggled(content))
        if (sending) return
        scope.launch {
            var saved = before
            var error: Throwable? = null
            while (error == null) {
                val next = wanted.getValue(key)
                if (next == saved) break
                send(id, content, next).fold(onSuccess = { saved = next }, onFailure = { error = it })
            }
            val last = wanted.remove(key)
            // 只把这一个表情对齐到服务端的样子：期间刷新进来的别的内容不动，也不拿点击前的快照盖回去
            read()?.takeIf { it.mine(content) != saved }?.let { write(it.toggled(content)) }
            // 又点回了原样，没成功也不用说
            if (last != saved) error?.let(onFailure)
        }
    }
}
