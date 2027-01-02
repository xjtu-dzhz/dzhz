package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.jwapp.CjcxScore
import com.xjtu.toolbox.jwapp.JwappScoreSource
import com.xjtu.toolbox.jwapp.JwxtScoreSupplement
import com.xjtu.toolbox.jwapp.NoScoreDetailException
import com.xjtu.toolbox.jwapp.ScoreDetail
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.score.ReportedGrade
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.isNull
import io.ktor.client.HttpClient
import kotlinx.serialization.json.decodeFromJsonElement

/** 移动教务成绩（`jwapp.xjtu.edu.cn`）的 serve 版取数：给 `:web` 用，一个类实现两个端口。 */
class CampusJwappScoreApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
    /** 见 [ApiMode]：这一份取数只认 serve 契约。 */
    private val mode: ApiMode = ApiMode.CAMPUS_API,
) : JwappScoreSource, JwxtScoreSupplement {

    /** 本端能不能拿分项成绩：serve 形态能（有 `score-detail`），campus-api 形态不能（移动教务在 campus-api 里没有对应端点，那个上游就没有这条）⇒屏在那形态下不展开那一格。 */
    override val canFetchScoreDetail: Boolean get() = mode == ApiMode.SERVE

    override suspend fun getGrade(termCode: String?): List<TermScore> {
        requireServe()
        val data = client.serveData(
            NetworkStrings.current.jwappScoreLoadTerm,
            baseUrl,
            SCORES_PATH,
            // 省略 `?term=` = 全部学期（服务端请求体里是 `{"termCode":"*"}`）；给了个空白串是「形状不对」
            // （400）⇒ 空串不发出去（`serveData` 自己也会跳过空值参数）
            listOfNotNull(termCode?.takeIf { it.isNotBlank() }?.let { TERM_PARAM to it }),
        )
        val terms = data.arr("terms") ?: return emptyList()
        // `terms` 里那一层就是 `:shared:model` 的 `TermScore`（服务端的 DTO 用的就是它自己，字段名一个不差）
        // ⇒ 直接按模型解码，不手抄一份会漂的字段表
        return AppJson.decodeFromJsonElement<List<TermScore>>(terms)
    }

    override suspend fun preciseScores(): List<CjcxScore> {
        requireServe()
        val data = client.serveData(NetworkStrings.current.jwappScoreLoadPrecise, baseUrl, PRECISE_SCORES_PATH)
        val scores = AppJson.decodeFromJsonElement<List<CjcxScore>>(data.arr("scores") ?: return emptyList())
        return scores.filter { it.courseName.isNotBlank() || it.kch.isNotBlank() }
    }

    /** 分项成绩（`GET /api/jwapp/score-detail?courseId=`）。 */
    override suspend fun getScoreDetail(courseId: String): ScoreDetail {
        requireServe()
        val id = courseId.trim()
        if (id.isEmpty()) throw IllegalArgumentException("courseId must not be empty (expected id from scores row)")
        val data = client.serveData(
            NetworkStrings.current.jwappScoreLoadDetail,
            baseUrl,
            SCORE_DETAIL_PATH,
            listOf(COURSE_ID_PARAM to id),
        )
        // 字段缺失 = 「形状没对上」；显式 null = 上游说这门课没有分项（两件事）
        val detail = data["detail"] ?: error("serve score detail response missing detail ($id)")
        if (detail.isNull) throw NoScoreDetailException()
        return AppJson.decodeFromJsonElement<ScoreDetail>(detail)
    }

    /** 成绩报表（`GET /api/jwxt/grades`）：学号由服务端按当前账号取，本端不传（隐私红线）。 */
    override suspend fun reportedGrades(): List<ReportedGrade> {
        requireServe()
        val data = client.serveData(NetworkStrings.current.jwappScoreLoadReport, baseUrl, GRADES_PATH)
        val grades = data.arr("grades") ?: return emptyList()
        // 服务端的 `GradeDto` 与 `:model` 的 `ReportedGrade` 字段一一对应 ⇒ 直接按模型解码
        return AppJson.decodeFromJsonElement<List<ReportedGrade>>(grades)
    }

    private fun requireServe() {
        if (mode != ApiMode.SERVE) serveOnly("jwapp scores", "$SCORES_PATH + $PRECISE_SCORES_PATH + $SCORE_DETAIL_PATH + $GRADES_PATH")
    }
}

/** 移动教务的学期成绩（粗分）。 */
private const val SCORES_PATH = "/api/jwapp/scores"

/** 教务的精确成绩（第二站点）。 */
private const val PRECISE_SCORES_PATH = "/api/jwapp/precise-scores"

/** 一门课的分项成绩（屏上「点开一门课」那一格）。 */
private const val SCORE_DETAIL_PATH = "/api/jwapp/score-detail"

/** 教务成绩报表（最新学期未评教的课从这里补）。 */
private const val GRADES_PATH = "/api/jwxt/grades"

private const val COURSE_ID_PARAM = "courseId"

private const val TERM_PARAM = "term"
