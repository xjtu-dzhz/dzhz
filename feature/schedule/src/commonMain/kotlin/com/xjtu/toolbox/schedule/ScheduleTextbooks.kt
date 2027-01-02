package com.xjtu.toolbox.schedule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.auth.checkSessionGuard
import com.xjtu.toolbox.auth.withSessionGuard
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.error.SessionExpiredFailure
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.schedule.l10n.ScheduleStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 所选学期的教材：学期栏整页看，课程详情顺带取。 */
internal class ScheduleTextbooks(private val at: ScheduleScope) {
    var items by mutableStateOf<List<TextbookItem>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var loaded by mutableStateOf(false); private set
    var refreshing by mutableStateOf(false); private set
    /** 后台加载（课程详情顺带取教材）的失败原因，和教材页自己的 [error] 分开。 */
    var backgroundError by mutableStateOf<String?>(null); private set

    /** 换了学期：上个学期的教材不留。 */
    fun clearTerm() {
        loaded = false
        items = emptyList()
    }

    /** 换了账号：连状态一起清。 */
    fun reset() {
        clearTerm()
        loading = false
        refreshing = false
        error = null
        backgroundError = null
    }

    /**
     * 学期栏需要教材、还没加载过时拉一次。[requireApi] 为 true 时等教务会话就绪再拉（会话晚到会随 [ScheduleScope.source] 变化补上）；
     * 用户点进学期栏时传 false，没登录就直接给出「尚未登录」的提示。
     */
    fun ensure(requireApi: Boolean = true) {
        if (requireApi && at.source == null) return
        if (loaded || loading || at.term.isEmpty()) return
        error = null
        load(at.term)
    }

    /** 课程详情面板顺带取教材：没人在等，失败不抢导航。 */
    fun requestInBackground() {
        if (!loaded && at.term.isNotEmpty()) load(at.term, background = true)
    }

    fun reload() {
        if (at.term.isNotEmpty()) load(at.term)
    }

    /**
     * [background] 说的是有没有人在等结果：true 时不占页面加载态、不写教材页的提示条，
     * 登录过期也不弹回登录——用户只是点开了一门课。两条路径都先上缓存。
     */
    private fun load(termCode: String, background: Boolean = false) {
        val jw = at.source
        val blocked = when {
            jw == null -> ScheduleStrings.current.errNotLoggedInJwxt
            // 学号是空白就不取数 —— 除非这一端的教材接口本来就不要学号（serve 契约的
            // `/api/jwxt/textbooks` 由服务端从会话里取，见 `JwxtScheduleSource.textbooksWithoutStudentId`）
            at.studentId.isBlank() && !jw.textbooksWithoutStudentId -> ScheduleStrings.current.errNoStudentId
            else -> null
        }
        if (jw == null || blocked != null) {
            if (background) backgroundError = blocked else error = blocked
            return
        }
        if (background) {
            // 面板反复开合会一直打这个请求，后台这条防重入
            if (refreshing) return
            refreshing = true
            backgroundError = null
        } else {
            if (loaded) refreshing = true else loading = true
            error = null
        }
        val cache = at.cache
        val requestedStudent = at.studentId
        val current = at.captureSession()
        at.jobs.launch {
            try {
                withContext(at.host.io) {
                    withSessionGuard(current) {
                        ScheduleCache.readTextbooks(cache, termCode, Long.MAX_VALUE)?.let { cached ->
                            items = cached.sortedBy { if (it.hasSubstantiveTextbook) 0 else 1 }
                            loaded = true
                        }
                        // 有教材的在前
                        val fresh = jw.textbooks(requestedStudent, termCode).sortedBy { if (it.hasSubstantiveTextbook) 0 else 1 }
                        // 请求期间换了账号：结果属于上一个人，不上屏也不写缓存
                        checkSessionGuard()
                        items = fresh
                        ScheduleCache.writeTextbooks(cache, termCode, fresh)
                    }
                }
                if (!current()) return@launch
                loaded = true
                if (background) backgroundError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is SessionExpiredFailure) {
                    if (background) backgroundError = ScheduleStrings.current.errTextbookAuthExpired
                    else at.send(ScheduleEvent.AuthExpired)
                } else {
                    Log.e("ScheduleTextbooks", "loadTextbooks failed background=$background", e)
                    val msg = FriendlyError.of(e, ScheduleStrings.current.actionQueryTextbooks)
                    if (background) backgroundError = msg else error = msg
                }
            } finally {
                loading = false
                refreshing = false
            }
        }
    }
}
