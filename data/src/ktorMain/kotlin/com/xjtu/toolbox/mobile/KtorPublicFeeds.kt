package com.xjtu.toolbox.mobile

import com.xjtu.toolbox.emptyroom.EmptyRoomSource
import com.xjtu.toolbox.yellowpage.YellowPageSource
import com.xjtu.toolbox.calendar.SchoolCalendarSource
import com.xjtu.toolbox.bus.BusSource
import com.xjtu.toolbox.auth.ktorCampusPublicClient
import com.xjtu.toolbox.bus.BusApi
import com.xjtu.toolbox.calendar.SchoolCalendarSourceCore
import com.xjtu.toolbox.emptyroom.publicRoomSource
import com.xjtu.toolbox.faculty.FacultyKtor
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.yellowpage.mobileYellowPageApi
import io.github.dzhz.ui.platform.BitmapLruCache
import io.github.dzhz.ui.platform.decodeImage
import io.github.dzhz.ui.platform.decodeImageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val busApi by lazy { BusApi(ktorCampusPublicClient) }

/** 不用登录就能取的几项。 */
internal class PublicHomeFeeds(
    val bus: BusSource,
    val calendar: SchoolCalendarSource,
    val yellowPage: YellowPageSource,
    val rooms: EmptyRoomSource,
)

internal fun publicHomeFeeds(
    cache: ScheduleCacheStore,
    publicRequest: suspend (String, String?) -> String,
) = PublicHomeFeeds(
    bus = busApi,
    calendar = SchoolCalendarSourceCore(
        legacyBody = { keyValueStore("phone").getString("calendar") },
    ) { publicRequest(it, null) },
    yellowPage = mobileYellowPageApi(ktorCampusPublicClient, cache),
    rooms = publicRoomSource(ktorCampusPublicClient, com.xjtu.toolbox.emptyroom.KeyValueRoomStore()),
)

internal class FacultyImages(private val transport: FacultyKtor) {
    private val photos = BitmapLruCache(12L * 1024 * 1024)
    fun cached(url: String) = photos[url]

    suspend fun load(url: String) = withContext(Dispatchers.Default) {
        val bytes = transport.photo(url) ?: return@withContext null
        val size = decodeImageSize(bytes) ?: return@withContext null
        decodeImage(bytes, size, 720)
    }?.also { photos[url] = it }
}
