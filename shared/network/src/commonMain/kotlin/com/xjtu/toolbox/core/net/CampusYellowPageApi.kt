package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.safeString
import com.xjtu.toolbox.yellowpage.YellowPageData
import com.xjtu.toolbox.yellowpage.YellowPageSource
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement

/** 黄页的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端仍直连学校，见 `YellowPageApi`）。 */
class CampusYellowPageApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : YellowPageSource {

    override suspend fun getData(forceRefresh: Boolean): YellowPageData {
        val data = client.serveData(NetworkStrings.current.yellowPageLoad, baseUrl, "/api/info/yellowpage")
        return YellowPageData(
            categories = decodeList(data["categories"]),
            departments = decodeList(data["departments"]),
            updateTime = data["updateTime"].safeString(),
        )
    }

    private inline fun <reified T> decodeList(element: JsonElement?): List<T> =
        if (element == null) emptyList()
        else AppJson.decodeFromJsonElement<List<T>>(element)
}
