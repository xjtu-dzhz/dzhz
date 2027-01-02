package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.emptyroom.EmptyRoomSource
import com.xjtu.toolbox.emptyroom.LiveRoom
import com.xjtu.toolbox.emptyroom.LiveSnapshot
import com.xjtu.toolbox.emptyroom.NoDataException
import com.xjtu.toolbox.emptyroom.RoomInfo
import com.xjtu.toolbox.emptyroom.RoomSource
import com.xjtu.toolbox.util.todayOnCampus
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.intValue
import com.xjtu.toolbox.util.isNull
import com.xjtu.toolbox.util.requireArr
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeString
import com.xjtu.toolbox.util.safeInt
import io.ktor.client.HttpClient
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObject
import kotlin.time.Clock
import kotlin.time.Instant

/** 空闲教室的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:shared:data` 的 `AppEmptyRoomSource`）。 */
class CampusEmptyRoomApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : EmptyRoomSource {

    /** 本端能提供哪几档，屏据此画「数据源」菜单（见 [EmptyRoomSource.availableSources]）。 */
    override val availableSources: List<RoomSource>
        get() = serveSources

    /** 最后一次响应报的档位；默认是最保守的那一档（见 [availableSources]）。 */
    private var serveSources: List<RoomSource> = listOf(RoomSource.CDN)

    /** CDN 是预生成的按天快照，只有今天/明天两档。 */
    override fun availableDates(): List<String> {
        val today = todayOnCampus()
        return listOf(today.toString(), today.plus(1, DateTimeUnit.DAY).toString())
    }

    override suspend fun liveSnapshot(campus: String, force: Boolean): LiveSnapshot {
        val data = getData(
            "/api/emptyroom/rooms",
            "source" to "live",
            "campus" to campus,
            "force" to if (force) "1" else "",
        )
        refreshServeSources(data)
        return LiveSnapshot(
            campus = campus,
            buildings = data.arr("buildings").orEmpty().map { it.safeString() },
            rooms = data.arr("rooms").orEmpty().mapNotNull { element ->
                val room = element as? JsonObject ?: return@mapNotNull null
                LiveRoom(
                    name = room["name"].safeString(),
                    building = room["building"].safeString(),
                    status = room["status"].safeInt(),
                    people = room["people"].safeInt(),
                    seats = room["seats"].safeInt(),
                    course = room["course"].safeString().takeIf { it.isNotBlank() },
                    teacher = room["teacher"].safeString().takeIf { it.isNotBlank() },
                )
            },
            // 服务端给了抓取时刻就用它；没给时用「本端此刻拿到」—— 我们确实是刚拿到这一份
            //（模型 KDoc 区分的是「读落盘缓存」那种情形，这里没有缓存可读）
            fetchedAt = parseIsoMillis(data["fetchedAt"].safeString()) ?: Clock.System.now().toEpochMilliseconds(),
        )
    }

    override fun readStaleLive(campus: String): LiveSnapshot? = null

    override suspend fun rooms(
        campus: String,
        buildings: Set<String>,
        date: String,
        direct: Boolean,
        force: Boolean,
        onProgress: (done: Int, total: Int) -> Unit,
    ): List<RoomInfo> {
        if (buildings.isEmpty()) return emptyList()
        val requested = buildings.sorted()
        val data = if (direct) {
            getData(
                "/api/emptyroom/rooms",
                "source" to "direct",
                "campus" to campus,
                "date" to date,
                "building" to requested.joinToString(","),
                "force" to if (force) "1" else "",
            )
        } else {
            getData(
                "/api/emptyroom/cdn",
                "campus" to campus,
                "date" to date,
                "force" to if (force) "1" else "",
            )
        }
        refreshServeSources(data)
        if (data["noData"].safeBoolean()) {
            throw NoDataException(data["note"].safeString().ifBlank { NetworkStrings.current.emptyRoomNoDataToday })
        }
        onProgress(requested.size, requested.size)
        return parseServeRoomRows(data)
            .filter { it.campus == campus && it.building in buildings }
            .map { RoomInfo(name = it.room, size = it.seats, status = it.status) }
            .sortedBy { it.name }
    }

    override fun readStaleRooms(
        campus: String,
        buildings: Set<String>,
        date: String,
        direct: Boolean,
    ): Pair<List<RoomInfo>, Long>? = null

    /** 教室名 → 座位数（课表详情里「N座」那一格）。 */
    override suspend fun seatCount(roomName: String): Int? {
        if (roomName.isBlank()) return null
        val room = roomName.trim()
        val data = getData("/api/emptyroom/seat-count", "room" to room)
        val seats = data["seats"] ?: error("serve seats response missing seats ($room)")
        return if (seats.isNull) null else seats.intValue
    }

    /** `rooms[]` 一行；`seats` 可能是 null，按 0 算。 */
    private data class RoomRow(
        val campus: String,
        val building: String,
        val room: String,
        val seats: Int,
        val status: List<Int>,
    )

    private suspend fun getData(path: String, vararg query: Pair<String, String>): JsonObject =
        client.serveData(NetworkStrings.current.emptyRoomLoad, baseUrl, path, query.toList())

    /** serve 的 `rooms[]`（`{campus,building,room,seats,status[11]}`）→ 内部的 [RoomRow]。 */
    private fun parseServeRoomRows(data: JsonObject): List<RoomRow> =
        data.arr("rooms").orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val room = row["room"].safeString().trim()
            if (room.isEmpty()) return@mapNotNull null
            val status = runCatching { row.requireArr("status").map { it.intValue } }.getOrNull()
                ?: return@mapNotNull null
            RoomRow(
                campus = row["campus"].safeString(),
                building = row["building"].safeString(),
                room = room,
                seats = row["seats"]?.let { if (it.isNull) 0 else it.intValue } ?: 0,
                status = status,
            )
        }

    /** 把响应里的能力开关 `availableSources:[{key,name}]` 刷进 [serveSources]（键 = [RoomSource.key]）。 */
    private fun refreshServeSources(data: JsonObject) {
        val keys = data.arr("availableSources").orEmpty().mapNotNull { element ->
            val key = (element as? JsonObject)?.get("key").safeString()?.trim()
            RoomSource.entries.firstOrNull { it.key == key }
        }
        if (keys.isNotEmpty()) serveSources = keys
    }

    /** 契约里的 ISO-8601 带时区时间 → epoch 毫秒；空串/解不出给 null（兜底交给调用方）。 */
    private fun parseIsoMillis(raw: String): Long? =
        raw.takeIf { it.isNotBlank() }
            ?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
}
