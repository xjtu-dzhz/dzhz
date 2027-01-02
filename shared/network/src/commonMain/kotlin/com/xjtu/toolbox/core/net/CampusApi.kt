package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.util.AppJson
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement

/** 接口的 `{code,data}` 信封。 */
@Serializable
data class Envelope<T>(
    val code: Int = 0,
    val data: T? = null,
    val message: String? = null,
)

@Serializable
data class TermData(val term: String)

class CampusApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) {
    suspend fun term(): String {
        val env: Envelope<TermData> = client.get("$baseUrl/api/jwxt/term").body()
        return env.data?.term
            ?: error("Missing term: code=${env.code} message=${env.message}")
    }

    /** 学期起始：`startDate` 是第 1 周周一。 */
    suspend fun termStart(term: String? = null): TermStartData {
        return AppJson.decodeFromJsonElement<TermStartData>(
            client.serveData(NetworkStrings.current.campusApiLoadTermStart, baseUrl, "/api/jwxt/term-start", listOf("term" to term.orEmpty())),
        )
    }
}
