package com.xjtu.toolbox.judge

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.core.net.serveAction
import com.xjtu.toolbox.core.net.serveData
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.isObject
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** 一份评教答卷。 */
data class CampusQuestionnaire(
    val courseName: String,
    val teacher: String,
    val finished: Boolean,
    /** QMS 答卷 id。 */
    val responseId: String,
    /** 服务端算好的标签（期中 / 期末 / 过程评教）。 */
    val tag: String = "",
    /** 评教截止日期；没有就是 null，屏上不画那一行。 */
    val deadline: kotlinx.datetime.LocalDate? = null,
)

/** Web 端评教取数，走 `:server`（`docs/api-contract.md`）。 */
class CampusJudgeApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : JudgeSource<CampusQuestionnaire> {

    /** 提交走 `POST /api/jwxt/evaluations/submit`。 */
    override val canSubmit: Boolean get() = true

    /** serve 列表带回的主观题评语（没加载过就是空）。 */
    private var serveComment: String = ""

    override val confirmText: String
        get() = if (serveComment.isNotBlank()) NetworkStrings.current.judgeConfirmWithComment(serveComment) else NetworkStrings.current.judgeConfirmDefault

    override suspend fun load(): Pair<List<CampusQuestionnaire>, List<CampusQuestionnaire>> {
        val all = fetchRows().map { parse(it) }
        return all.filter { !it.finished } to all.filter { it.finished }
    }

    override fun card(q: CampusQuestionnaire): JudgeCard =
        JudgeCard(key = q.responseId, course = q.courseName, teacher = q.teacher, tag = q.tag.ifBlank { NetworkStrings.current.judgeTagDefault }, deadline = q.deadline)

    /**
     * 一键评教：一份答卷一发 `POST /api/jwxt/evaluations/submit`。
     *
     * `submitted:false` 不是失败：已评过 ⇒ 200 + `submitted:false`（幂等），屏上照样从「未评」里移走。
     */
    override suspend fun judge(q: CampusQuestionnaire) {
        val body = buildJsonObject { put("responseId", q.responseId) }.toString()
        val outcome = client.serveAction(baseUrl, SUBMIT_PATH, body)
        if (!outcome.ok) error(NetworkStrings.current.judgeSubmitFailed(outcome.message))
    }

    private suspend fun fetchRows(): List<JsonObject> {
        val data = getData("/api/jwxt/evaluations", "finished" to "all")
        serveComment = data["comment"].safeString().trim()
        return data.arr("items").orEmpty().mapNotNull { if (it.isObject) it.jsonObject else null }
    }

    private fun parse(item: JsonObject) = CampusQuestionnaire(
        courseName = item["course"].safeString().trim(),
        teacher = item["teacher"].safeString().trim(),
        finished = item["finished"].safeBoolean(),
        responseId = item["responseId"].safeString().trim(),
        tag = item["tag"].safeString().trim(),
        deadline = item["deadline"].safeString().trim().takeIf { it.isNotEmpty() }
            ?.let { runCatching { kotlinx.datetime.LocalDate.parse(it) }.getOrNull() },
    )

    private suspend fun getData(path: String, vararg query: Pair<String, String>): JsonObject =
        client.serveData(NetworkStrings.current.judgeModuleName, baseUrl, path, query.toList())
}

/** 提交评教：请求体 `{responseId}`，serve 端按最好一档填答后提交。 */
private const val SUBMIT_PATH = "/api/jwxt/evaluations/submit"

