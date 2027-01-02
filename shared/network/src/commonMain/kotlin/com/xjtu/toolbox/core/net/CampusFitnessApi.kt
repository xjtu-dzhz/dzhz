package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.fitness.FitnessItem
import com.xjtu.toolbox.fitness.FitnessScore
import com.xjtu.toolbox.fitness.FitnessSource
import com.xjtu.toolbox.fitness.FitnessYear
import com.xjtu.toolbox.fitness.formatFitnessScore
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.isObject
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 体测的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:shared:data` 的 `FitnessApi`）。 */
class CampusFitnessApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : FitnessSource {

    override suspend fun years(): List<FitnessYear> {
        val data = getData("/api/fitness/years")
        val list = data.arr("years") ?: return emptyList()
        return list.mapNotNull { element ->
            if (!element.isObject) return@mapNotNull null
            val item = element.jsonObject
            val yearNum = item["yearNum"].safeString().trim()
            if (yearNum.isEmpty()) return@mapNotNull null
            FitnessYear(
                yearNum = yearNum,
                name = item["name"].safeString().ifBlank { yearNum },
                checked = item["checked"].safeBoolean(),
            )
        }
    }

    override suspend fun score(yearNum: String): FitnessScore {
        val data = client.serveData(NetworkStrings.current.fitnessQueryScore, baseUrl, "/api/fitness/score", listOf("year" to yearNum))
        val items = data.arr("items").orEmpty().mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            FitnessItem(
                name = item["name"].safeString(),
                value = formatFitnessScore(item["value"].safeString()).ifBlank { NetworkStrings.current.fitnessUntested },
                grade = item["grade"].safeString().ifBlank { NetworkStrings.current.fitnessMissingItem },
                tone = item["tone"].safeString(),
            )
        }
        return FitnessScore(
            studentNumber = data["studentNumber"].safeString(),
            studentName = data["studentName"].safeString(),
            totalScore = formatFitnessScore(data["totalScore"].safeString()).ifBlank { "--" },
            totalGrade = data["totalGrade"].safeString().ifBlank { NetworkStrings.current.fitnessUntested },
            reportType = data["reportType"].safeString(),
            reportStatus = data["reportStatus"].safeString(),
            sex = data["sex"].safeString(),
            grade = data["grade"].safeString(),
            items = items,
        )
    }

    private suspend fun getData(path: String, vararg query: Pair<String, String>): JsonObject =
        client.serveData(NetworkStrings.current.fitnessLoad, baseUrl, path, query.toList())
}
