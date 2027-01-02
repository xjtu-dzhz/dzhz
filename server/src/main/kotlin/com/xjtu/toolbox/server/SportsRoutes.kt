package com.xjtu.toolbox.server

import com.xjtu.toolbox.auth.ensureSite
import com.xjtu.toolbox.fitness.CampusSportsApi
import com.xjtu.toolbox.fitness.CampusSportsSource
import com.xjtu.toolbox.fitness.SportsCourseList
import com.xjtu.toolbox.fitness.SportsFitnessModule
import com.xjtu.toolbox.fitness.SportsFitnessRecord
import com.xjtu.toolbox.fitness.SportsTerm
import com.xjtu.toolbox.server.l10n.ServerStrings
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * 校园体育的只读接口（体育课程、乐跑、体测的公告与分项），`data` 直接是 `:shared:model` 里的模型。
 *
 * 选课、收藏不提供：学校没有幂等键，结果不确定时要靠本机的核对记录拦住重复办理，浏览器存的那份谁都能清掉。
 * 学校页面的入口地址带登录凭据、体测二维码就是学号，也都不发给浏览器。
 */
internal fun Route.sportsRoutes(session: ServeSession) {
    fun ApplicationCall.query(name: String) = request.queryParameters[name]?.trim().orEmpty()

    route(SPORTS_SEGMENT) {
        get("modules") {
            call.sports(session) { SportsModulesPayload(it.fitnessModules().map { module -> module.copy(url = "") }) }
        }
        get("notices") { call.sports(session) { SportsNoticesPayload(it.fitnessNotices(call.query("page").toIntOrNull() ?: 1)) } }
        get("notice") { call.sports(session) { it.fitnessNotice(call.query("id")) } }
        get("graduation") { call.sports(session) { it.graduationScore() } }
        get("item") { call.sports(session) { it.fitnessItem(call.query("year"), call.query("item").toIntOrNull() ?: 0) } }
        get("courses") {
            val list = SportsCourseList.entries.firstOrNull { it.name == call.query("list") } ?: SportsCourseList.MINE
            call.sports(session) { it.courses(call.query("term"), list) }
        }
        get("course") {
            call.sports(session) { it.course(call.query("id"), call.query("term")).copy(canSubmit = false, canFavorite = false) }
        }
        get("course-score") { call.sports(session) { it.courseScore(call.query("id"), call.query("term")) } }
        get("run-terms") { call.sports(session) { SportsTermsPayload(it.runTerms(call.query("records") == "true")) } }
        get("run-score") { call.sports(session) { it.runScore(call.query("term")) } }
        get("run-records") { call.sports(session) { it.runRecords(call.query("term"), call.query("page").toIntOrNull() ?: 1) } }
        get("run-rules") { call.sports(session) { it.runRules() } }
    }
}

private suspend inline fun <reified T : Any> ApplicationCall.sports(session: ServeSession, block: (CampusSportsSource) -> T) {
    if (!session.authenticated) return respondLoginRequired()
    val data = try {
        block(CampusSportsApi(session.sessionManager.ensureSite(ServeSession.FITNESS_SITE_KEY, userInitiated = true, silent = true)))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return respondFetchError(e, ServerStrings.current.actionLoadSports)
    }
    respond(ApiEnvelope.ok(data))
}

@Serializable
internal data class SportsModulesPayload(val modules: List<SportsFitnessModule>)

@Serializable
internal data class SportsNoticesPayload(val notices: List<SportsFitnessRecord>)

@Serializable
internal data class SportsTermsPayload(val terms: List<SportsTerm>)

internal const val SPORTS_SEGMENT = "sports"
