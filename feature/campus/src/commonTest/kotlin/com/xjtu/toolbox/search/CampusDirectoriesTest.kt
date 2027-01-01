package com.xjtu.toolbox.search

import com.xjtu.toolbox.campusmap.CampusMaps
import com.xjtu.toolbox.home.SearchWords
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.writeAs
import com.xjtu.toolbox.yellowpage.YellowPageApi
import com.xjtu.toolbox.yellowpage.YellowPageData
import com.xjtu.toolbox.yellowpage.YellowPageDepartment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class CampusDirectoriesTest {
    private class Cache : ScheduleCacheStore {
        private val saved = mutableMapOf<String, String>()
        override fun readJson(key: String, ttlMs: Long) = saved[key]
        override fun writeJson(key: String, json: String) { saved[key] = json }
        override fun readJsonStale(key: String) = saved[key]
        override fun dropJson(key: String) { saved.remove(key) }
        override fun ageMsOfJson(key: String): Long? = null
    }

    @Test
    fun placeResultsOpenTheSamePlaceOnTheMap() = runTest {
        for (query in listOf("校医院在哪", "钱学森图书馆怎么走", "涵英楼", "药学楼")) {
            val hits = CampusPlaceDirectory.find(SearchWords.subjectOf(query))
            assertTrue(hits.size in 1..3, query)
            for (hit in hits) assertEquals(hit.title, CampusMaps.find((hit.route as AppRoute.CampusMap).place)?.second?.name, query)
        }
        assertTrue(CampusPlaceDirectory.find("挂科").isEmpty())
    }

    @Test
    fun phonesComeOnlyFromWhatIsSavedOnTheDevice() = runTest {
        val cache = Cache()
        val directory = YellowPageDirectory(cache)
        assertTrue(directory.find("校医院").isEmpty())

        cache.writeAs(YellowPageApi.CACHE_KEY, YellowPageData(departments = listOf(
            YellowPageDepartment(name = "校医院急诊", phone = "82668120 / 82668121"), YellowPageDepartment(name = "校医院（未公布）"),
        )))
        val hit = directory.find(SearchWords.subjectOf("校医院的电话是多少")).single()
        assertEquals("校医院急诊", hit.title)
        assertEquals("029-82668120", hit.note)
        assertTrue(hit.link!!.startsWith("tel:") && hit.link!!.endsWith("82668120"))
    }
}
