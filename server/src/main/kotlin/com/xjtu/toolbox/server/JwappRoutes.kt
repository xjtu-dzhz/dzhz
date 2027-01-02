package com.xjtu.toolbox.server

import com.xjtu.toolbox.jwapp.AppJwappScoreSource
import com.xjtu.toolbox.jwapp.CjcxScore
import com.xjtu.toolbox.jwapp.NoScoreDetailException
import com.xjtu.toolbox.jwapp.ScoreDetail
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.server.l10n.ServerStrings
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable

/** `/api/jwapp*`。 */
internal fun Route.jwappRoutes(session: ServeSession) {
    route(JWAPP_SEGMENT) {

        // ── 移动教务的学期成绩（粗分）────────────────────────────────
        get(JWAPP_SCORES) {
            if (!session.authenticated) return@get call.respondLoginRequired()
            val raw = call.request.queryParameters[JWAPP_PARAM_TERM]
            // 省略 = 全部学期；给了个空白串是「形状不对」（不是「省略」）
            if (raw != null && raw.trim().isEmpty()) {
                return@get call.respondBadRequestMessage(ServerStrings.current.jwappTermInvalid)
            }
            val term = raw?.trim()
            try {
                val terms = session.jwappScoreSource().getGrade(term)
                call.respond(ApiEnvelope.ok(JwappScoresData(term = term, count = terms.size, terms = terms)))
            } catch (e: Exception) {
                call.respondUpstreamFailure(e, ServerStrings.current.actionLoadTermScores)
            }
        }

        // ── 教务的精确成绩（第二站点）──────────────────────────────────
        get(JWAPP_PRECISE_SCORES) {
            if (!session.authenticated) return@get call.respondLoginRequired()
            try {
                val scores = session.jwappScoreSource().preciseScores()
                call.respond(ApiEnvelope.ok(JwappPreciseScoresData(count = scores.size, scores = scores)))
            } catch (e: Exception) {
                call.respondUpstreamFailure(e, ServerStrings.current.actionLoadPreciseScores)
            }
        }

        // ── 一门课的分项成绩（同上一站，第二枪）────────────────────────
        get(JWAPP_SCORE_DETAIL) {
            if (!session.authenticated) return@get call.respondLoginRequired()
            val courseId = call.request.queryParameters[JWAPP_PARAM_COURSE_ID]?.trim().orEmpty()
            if (courseId.isEmpty()) {
                return@get call.respondBadRequestMessage(
                    ServerStrings.current.jwappCourseIdRequired,
                )
            }
            try {
                val detail = session.jwappScoreSource().getScoreDetail(courseId)
                call.respond(ApiEnvelope.ok(ScoreDetailData(courseId = courseId, detail = detail)))
            } catch (e: NoScoreDetailException) {
                // 上游明确说没有分项（null ≠ 字段缺失）⇒ 回 detail:null，不是故障。
                call.respond(ApiEnvelope.ok(ScoreDetailData(courseId = courseId, detail = null)))
            } catch (e: Exception) {
                call.respondUpstreamFailure(e, ServerStrings.current.actionLoadScoreDetail)
            }
        }
    }
}

// ── 数据模型（客户端形状）──────────────────────────────────────────

/** `GET /api/jwapp/scores` 的 `data`。`terms` 直接用 `:shared:model` 的 [TermScore]（`@Serializable`）。 */
@Serializable
internal data class JwappScoresData(
    /** 请求里那个学期码；`null` = 全部学期（省略了 `?term=`）。 */
    val term: String?,
    /** 学期条数（= `terms.size`）。 */
    val count: Int,
    val terms: List<TermScore>,
)

/** `GET /api/jwapp/precise-scores` 的 `data`。 */
@Serializable
internal data class JwappPreciseScoresData(val count: Int, val scores: List<CjcxScore>)

/** `GET /api/jwapp/score-detail` 的 `data`。 */
@Serializable
internal data class ScoreDetailData(
    /** 请求里那个课程 id，原样回（消费方靠它把结果对回某一门课）。 */
    val courseId: String,
    val detail: ScoreDetail?,
)

// ── 常量 ─────────────────────────────────────────────────────────────

/** 取数实例：[AppJwappScoreSource] 一个类实现两个端口，本族只需要这一个入口。 */
internal fun ServeSession.jwappScoreSource(): AppJwappScoreSource = AppJwappScoreSource(sessionManager)

internal const val JWAPP_SEGMENT = "jwapp"
internal const val JWAPP_SCORES = "scores"
internal const val JWAPP_PRECISE_SCORES = "precise-scores"
internal const val JWAPP_SCORE_DETAIL = "score-detail"
internal const val JWAPP_PARAM_TERM = "term"
internal const val JWAPP_PARAM_COURSE_ID = "courseId"
