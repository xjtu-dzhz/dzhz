package com.xjtu.toolbox.jwapp

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.SessionExpiredException
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.ensureSite
import com.xjtu.toolbox.demo.DummyStudent
import com.xjtu.toolbox.score.ReportedGrade
import com.xjtu.toolbox.score.ScoreReportApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * `:core` 的三个端口（[JwappScoreSource] / [JwxtScoreSupplement]）在 `:data` 里的实现。
 *
 * @param studentId 成绩报表要的学号：默认取当前账号（桌面、serve 的账号 id 就是学号），Android 传登录态里的用户名。
 */
class AppJwappScoreSource(
    private val sessionManager: SessionManager,
    private val studentId: () -> String? = { AccountContext.activeAccountId },
) : JwappScoreSource, JwxtScoreSupplement {

    private fun jwappSite() = sessionManager.getSiteOrNull(JWAPP_SITE_KEY)
        ?: throw SessionExpiredException("移动教务", "移动教务站点会话不存在")

    /** 成绩页只登了移动教务；教务这半用到时再静默补登（已登录时不发请求）。 */
    private suspend fun jwxtSite() = sessionManager.ensureSite(JWXT_SITE_KEY, silent = true)

    // ── jwapp（移动教务）那半 ────────────────────────────────────────

    override suspend fun getGrade(termCode: String?): List<TermScore> {
        // 演示模式（#843）：固定假成绩，不发请求
        if (com.xjtu.toolbox.demo.DemoFlag.active) {
            return DummyStudent.termScores.filter { termCode == null || it.termCode == termCode }
        }
        return withContext(Dispatchers.IO) { JwappApi(jwappSite()).getGrade(termCode) }
    }

    override suspend fun getScoreDetail(courseId: String): ScoreDetail {
        if (com.xjtu.toolbox.demo.DemoFlag.active) {
            if (courseId != DummyStudent.SCORE_DETAIL_COURSE_ID) throw NoScoreDetailException()
            return DummyStudent.scoreDetail
        }
        return withContext(Dispatchers.IO) { JwappApi(jwappSite()).getDetail(courseId) }
    }

    /** 错误页「重试」时先强制重登一次。 */
    override suspend fun reAuthenticate() {
        // 演示模式（#843）：没有真实会话可重登
        if (com.xjtu.toolbox.demo.DemoFlag.active) return
        val creds = sessionManager.credentials ?: return
        sessionManager.getSiteOrNull(JWAPP_SITE_KEY)?.ensureLogin(
            creds.first,
            creds.second,
            force = true,
            userInitiated = true,
        )
    }

    // ── 教务（jwxt）那半 ─────────────────────────────────────────────

    override suspend fun preciseScores(): List<CjcxScore> {
        if (com.xjtu.toolbox.demo.DemoFlag.active) return DummyStudent.preciseScores
        return withContext(Dispatchers.IO) { CjcxApi(jwxtSite()).getAllScores() }
    }

    override suspend fun reportedGrades(): List<ReportedGrade> {
        if (com.xjtu.toolbox.demo.DemoFlag.active) return DummyStudent.reportedGrades
        val id = studentId()?.trim().orEmpty()
        if (id.isEmpty()) throw SessionExpiredException("教务", "未获取到学号")
        return withContext(Dispatchers.IO) { ScoreReportApi(jwxtSite()).getReportedGrade(id) }
    }

    private companion object {
        const val JWAPP_SITE_KEY = "jwapp"
        const val JWXT_SITE_KEY = "jwxt"
    }
}
