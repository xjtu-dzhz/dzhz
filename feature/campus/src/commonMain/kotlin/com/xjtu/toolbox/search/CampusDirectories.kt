package com.xjtu.toolbox.search

import com.xjtu.toolbox.campus.l10n.CampusStrings
import com.xjtu.toolbox.campusmap.CampusMaps
import com.xjtu.toolbox.campusmap.campusPlaceNote
import com.xjtu.toolbox.campusmap.searchCampusPlaces
import com.xjtu.toolbox.home.DirectoryHit
import com.xjtu.toolbox.home.SearchDirectory
import com.xjtu.toolbox.home.searchNamed
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.readStaleAs
import com.xjtu.toolbox.util.withXianAreaCode
import com.xjtu.toolbox.yellowpage.YellowPageApi
import com.xjtu.toolbox.yellowpage.YellowPageData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 一处最多给首页搜索几条，多的去功能页里搜。 */
private const val MOST = 3

/** 首页搜索能直接查到的目录：校园地图的地点，黄页存在本机的电话。[cache] 是当前账号的缓存，null 是不查黄页。 */
fun campusDirectories(cache: ScheduleCacheStore?): List<SearchDirectory> =
    listOfNotNull(CampusPlaceDirectory, cache?.let(::YellowPageDirectory))

internal object CampusPlaceDirectory : SearchDirectory {
    override val owner = AppRoute.CampusMap()
    override val title get() = CampusStrings.current.searchPlacesTitle

    override suspend fun find(subject: String): List<DirectoryHit> = withContext(Dispatchers.Default) {
        searchCampusPlaces(subject, CampusMaps.all.first())
            .ifEmpty { CampusMaps.all.flatMap { map -> map.places.map { map to it } }.searchNamed(subject) { (_, place) -> listOf(place.name) + place.aliases } }
            .take(MOST)
            .map { (map, place) ->
                // 各校区有同名的楼，带上校区才打得准
                DirectoryHit(place.name, campusPlaceNote(map, place, CampusStrings.current), route = AppRoute.CampusMap("${map.campus} ${place.name}"))
            }
    }
}

/** 只读 [cache] 里存过的黄页，没打开过黄页就没有结果。 */
internal class YellowPageDirectory(private val cache: ScheduleCacheStore) : SearchDirectory {
    override val owner = AppRoute.YellowPage
    override val title get() = CampusStrings.current.searchPhonesTitle
    private var saved: YellowPageData? = null

    override suspend fun find(subject: String): List<DirectoryHit> = withContext(Dispatchers.Default) {
        val data = saved ?: cache.readStaleAs<YellowPageData>(YellowPageApi.CACHE_KEY)?.also { saved = it } ?: return@withContext emptyList()
        data.departments.filter { it.phoneItems.isNotEmpty() }.searchNamed(subject) { listOf(it.name) }.take(MOST).map { department ->
            val phone = department.phoneItems.first()
            DirectoryHit(department.name, phone.withXianAreaCode(), link = "tel:" + department.dialNumber(phone))
        }
    }
}
