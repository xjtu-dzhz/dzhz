package com.xjtu.toolbox.notification

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.jwapp.NewGradeCursor
import com.xjtu.toolbox.jwapp.ScoreItem
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock

/**
 * 新成绩的去重游标与「还没提醒」的计数（存储 `score_cursor<账号后缀>`，键名不变）。
 * 首页刷新和后台提醒共用这一份：谁先看到谁报，同一门只报一次。
 */
object GradeCursorStore {
    private val lock = Any()

    /** 旧游标（只记总门数），已由 [KEY_SEEN] 取代，读到就顺手删掉。 */
    private const val KEY_OLD_TOTAL = "proactive_score_total"
    private const val KEY_SEEN = "seen_grade_keys"
    private const val KEY_PENDING = "proactive_score_new"

    private fun store(account: String?) = keyValueStore("score_cursor${AccountContext.suffixFor(account)}")

    /**
     * 拿这次取到的全部成绩推进游标，返回**这次新出分的那几门**。首次（没有基线）只建基线、返回空：
     * 不知道之前见过哪些，报「新增 200 门」只会让人以为坏了。只有成功取到数据才调用，失败时不动基线。
     */
    fun advance(terms: List<TermScore>, account: String? = AccountContext.activeAccountId): List<ScoreItem> = runCatching {
        synchronizedBlock(lock) {
            val s = store(account)
            val previous = s.getString(KEY_SEEN)?.split('\n')?.filter { it.isNotBlank() }?.toSet()
            val adv = NewGradeCursor.advance(previous, terms)
            s.putString(KEY_SEEN, adv.seen.joinToString("\n"))
            s.remove(KEY_OLD_TOTAL)
            adv.fresh
        }
    }.getOrDefault(emptyList())

    /** 通知没发出去时记下来、交给屁岱气泡接手的新成绩门数。 */
    fun pending(account: String? = AccountContext.activeAccountId): Int = runCatching { store(account).getInt(KEY_PENDING, 0) }.getOrDefault(0)

    fun setPending(n: Int, account: String? = AccountContext.activeAccountId) {
        runCatching { store(account).putInt(KEY_PENDING, n) }
    }
}
