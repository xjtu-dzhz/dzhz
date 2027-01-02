package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.fitness.CampusSportsSource
import com.xjtu.toolbox.fitness.SportsCourseAction
import com.xjtu.toolbox.fitness.SportsCourseDetail
import com.xjtu.toolbox.fitness.SportsCourseList
import com.xjtu.toolbox.fitness.SportsCourses
import com.xjtu.toolbox.fitness.SportsFitnessDocument
import com.xjtu.toolbox.fitness.SportsFitnessModule
import com.xjtu.toolbox.fitness.SportsFitnessRecord
import com.xjtu.toolbox.fitness.SportsInformation
import com.xjtu.toolbox.fitness.SportsRunRecord
import com.xjtu.toolbox.fitness.SportsRunRecords
import com.xjtu.toolbox.fitness.SportsTerm
import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.util.AppJson
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** 校园体育的网页端取数（serve 契约的 `/api/sports`）：只读，选课和收藏在手机或桌面上办。 */
class CampusSportsNetApi(private val client: HttpClient, private val baseUrl: String = "") : CampusSportsSource {
    override val hasFitnessQrCode: Boolean get() = false

    override suspend fun fitnessModules(): List<SportsFitnessModule> = read<JsonElement>("modules").items("modules")
    override suspend fun fitnessNotices(page: Int): List<SportsFitnessRecord> = read<JsonElement>("notices", "page" to "$page").items("notices")
    override suspend fun fitnessNotice(id: String): SportsFitnessDocument = read("notice", "id" to id)
    override suspend fun graduationScore(): SportsInformation = read("graduation")
    override suspend fun fitnessItem(year: String, item: Int): SportsInformation = read("item", "year" to year, "item" to "$item")
    override suspend fun courses(termId: String, list: SportsCourseList): SportsCourses = read("courses", "term" to termId, "list" to list.name)
    override suspend fun course(id: String, termId: String): SportsCourseDetail = read("course", "id" to id, "term" to termId)
    override suspend fun courseScore(id: String, termId: String): SportsInformation = read("course-score", "id" to id, "term" to termId)
    override suspend fun runTerms(records: Boolean): List<SportsTerm> = read<JsonElement>("run-terms", "records" to "$records").items("terms")
    override suspend fun runScore(termId: String): SportsInformation = read("run-score", "term" to termId)
    override suspend fun runRecords(termId: String, page: Int): SportsRunRecords = read("run-records", "term" to termId, "page" to "$page")
    override suspend fun runRules(): SportsInformation = read("run-rules")

    override suspend fun courseAction(detail: SportsCourseDetail, action: SportsCourseAction, passCode: String): Unit =
        throw UnsupportedOperationException(NetworkStrings.current.sportsWriteUnavailable)

    override suspend fun fitnessQrCode(): String = notExposed("fitness QR code")
    override suspend fun fitnessModuleUrl(module: SportsFitnessModule): String = notExposed("school sports page")
    override suspend fun runDetail(record: SportsRunRecord): SportsInformation = notExposed("run detail")

    private suspend inline fun <reified T> read(path: String, vararg query: Pair<String, String>): T =
        AppJson.decodeFromJsonElement(client.serveData(NetworkStrings.current.sportsLoad, baseUrl, "/api/sports/$path", query.toList()))

    private inline fun <reified T> JsonElement.items(key: String): List<T> =
        ((this as? JsonObject)?.get(key) as? JsonArray).orEmpty().map { AppJson.decodeFromJsonElement<T>(it) }

    private fun notExposed(what: String): Nothing = throw UnsupportedOperationException("$what is not exposed by :server")
}
