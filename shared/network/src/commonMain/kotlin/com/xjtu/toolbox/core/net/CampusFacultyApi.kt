package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.faculty.FacultyFilters
import com.xjtu.toolbox.faculty.FacultyMember
import com.xjtu.toolbox.faculty.FacultySearchPage
import com.xjtu.toolbox.faculty.FacultySearchQuery
import com.xjtu.toolbox.faculty.FacultySource
import com.xjtu.toolbox.faculty.HomepageResult
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.isObject
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeInt
import com.xjtu.toolbox.util.safeLong
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 教师检索的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:shared:data` 的 `FacultyApi`）。 */
class CampusFacultyApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : FacultySource {

    override suspend fun search(query: FacultySearchQuery, page: Int): FacultySearchPage {
        val data = getData(
            "/api/info/faculty",
            "q" to query.name,
            "college" to query.collegeId.takeIf { it > 0 }?.toString().orEmpty(),
            "discipline" to query.disciplineId.takeIf { it > 0 }?.toString().orEmpty(),
            "page" to page.coerceAtLeast(1).toString(),
        )
        contactsAvailable = data["contactsAvailable"].safeBoolean()
        val members = data.arr("members").orEmpty()
            .mapNotNull { if (it.isObject) it.jsonObject else null }
            .map { parseMember(it) }
            // 职称 / 博导硕导是**客户端**过滤（服务端没有那两张表），与 :app 的 `matches` 同逻辑
            .filter { it.matches(query) }
        return FacultySearchPage(
            total = data["total"].safeInt(),
            totalPage = data["totalPage"].safeInt().coerceAtLeast(1),
            pageIndex = data["pageIndex"].safeInt().takeIf { it > 0 } ?: page,
            members = members,
        )
    }

    /** 见类 KDoc 第 1 条：接口不提供那四张 id 表。 */
    override suspend fun filters(): FacultyFilters = FacultyFilters()

    /** 见类 KDoc 第 2 条：不做主页正文解析，一律降级成「查看主页原网页」。 */
    override suspend fun homepage(member: FacultyMember): HomepageResult =
        HomepageResult.External(member.homepageUrl)

    /** 与 `:app` 的 `FacultyMember.matches` 逐条相同：职称精确匹配 + 导师类型。 */
    private fun FacultyMember.matches(query: FacultySearchQuery): Boolean {
        if (query.proRank.isNotBlank() && proRank != query.proRank) return false
        return when (query.tutorOnly) {
            FacultySearchQuery.TutorFilter.DOCTORAL -> isDoctoralTutor
            FacultySearchQuery.TutorFilter.MASTER -> isMasterTutor
            null -> true
        }
    }

    private suspend fun getData(path: String, vararg query: Pair<String, String>): JsonObject =
        client.serveData(NetworkStrings.current.facultyModuleName, baseUrl, path, query.toList())
    /** 能力开关：本端这一次响应有没有投影联系方式（serve 恒为 `false`，见类 KDoc）。 */
    private var contactsAvailable = false

    /** serve 的 `FacultyMemberDto`：字段名与 [FacultyMember] 一一对应。 */
    private fun parseMember(item: JsonObject): FacultyMember {
        val contacts = if (contactsAvailable) item["contacts"] as? JsonObject else null
        return FacultyMember(
            teacherId = item["teacherId"].safeLong(),
            name = item["name"].safeString().trim(),
            englishName = item["englishName"].safeString().trim(),
            pinyin = item["pinyin"].safeString().trim(),
            homepageUrl = item["homepageUrl"].safeString().trim(),
            collegeName = item["collegeName"].safeString().trim(),
            proRank = item["proRank"].safeString().trim(),
            job = item["job"].safeString().trim(),
            discipline = item["discipline"].safeString().trim(),
            degree = item["degree"].safeString().trim(),
            education = item["education"].safeString().trim(),
            graduatedUniversity = item["graduatedUniversity"].safeString().trim(),
            isDoctoralTutor = item["isDoctoralTutor"].safeBoolean(),
            isMasterTutor = item["isMasterTutor"].safeBoolean(),
            profile = item["profile"].safeString().trim(),
            researchDirections = item.arr("researchDirections").orEmpty()
                .map { it.safeString().trim() }
                .filter { it.isNotEmpty() },
            picUrl = item["picUrl"].safeString().trim(),
            email = contacts?.get("email").safeString().trim().orEmpty(),
            contact = contacts?.get("contact").safeString().trim().orEmpty(),
            phone = contacts?.get("phone").safeString().trim().orEmpty(),
            mobilePhone = contacts?.get("mobilephone").safeString().trim().orEmpty(),
            officeLocation = contacts?.get("officeLocation").safeString().trim().orEmpty(),
            address = contacts?.get("address").safeString().trim().orEmpty(),
            entryTime = item["entryTime"].safeString().trim(),
            lastUpdate = item["lastUpdate"].safeString().trim(),
            clickTimes = item["clickTimes"].safeLong(),
        )
    }
}
