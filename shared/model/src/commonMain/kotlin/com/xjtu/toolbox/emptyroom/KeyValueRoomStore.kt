package com.xjtu.toolbox.emptyroom

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.intValue
import com.xjtu.toolbox.util.isNull
import com.xjtu.toolbox.util.safeParseJsonObject
import com.xjtu.toolbox.util.stringValue
import kotlin.time.Clock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** 空闲教室的缓存，各端共用。按账号分开存，每次访问现算存储名，切了账号不用重启。 */
class KeyValueRoomStore(
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val open: () -> KeyValueStore = { keyValueStore("empty_room_cache" + AccountContext.safeSuffix()) },
) : EmptyRoomStore {
    private val store get() = open()

    override fun savedAt(key: String): Long = store.getLong(key + TIME, 0L)

    override fun readJson(key: String, maxAgeDays: Int): String? {
        val at = savedAt(key)
        return if (at > 0L && now() - at <= maxAgeDays.coerceAtLeast(1) * DAY_MS) store.getString(key) else null
    }

    override fun writeJson(key: String, json: String) {
        val store = store
        // 一栋楼一天一份，不清会越攒越多；过了一周的不会再看
        store.keys().filter { it.endsWith(TIME) && it != EmptyRoomStore.SEAT_CACHE_KEY + TIME && now() - store.getLong(it, 0L) > KEEP_DAYS * DAY_MS }
            .forEach { store.remove(it.removeSuffix(TIME)); store.remove(it) }
        store.putString(key, json)
        store.putLong(key + TIME, now())
    }

    override fun readJsonAnyAge(key: String): String? = store.getString(key)

    override fun readRoomList(key: String, maxAgeDays: Int): List<RoomInfo>? = readJson(key, maxAgeDays)?.let(::parseRoomList)

    override fun readRoomListStale(key: String): List<RoomInfo>? = if (savedAt(key) > 0L) store.getString(key)?.let(::parseRoomList) else null

    override fun writeRoomList(key: String, rooms: List<RoomInfo>) = writeJson(
        key,
        buildJsonArray {
            rooms.forEach { room ->
                addJsonObject {
                    put("name", room.name)
                    put("size", room.size)
                    putJsonArray("status") { room.status.forEach { add(it) } }
                }
            }
        }.toString(),
    )

    override fun readCodeMap(key: String, maxAgeDays: Int): Map<String, String>? = readJson(key, maxAgeDays)?.let { raw ->
        runCatching { raw.safeParseJsonObject().entries.associate { it.key to it.value.stringValue } }.getOrNull()
    }

    override fun writeCodeMap(key: String, data: Map<String, String>) = writeJson(key, JsonObject(data.mapValues { JsonPrimitive(it.value) }).toString())

    private fun parseRoomList(raw: String): List<RoomInfo>? = runCatching {
        AppJson.parseToJsonElement(raw).jsonArray.mapNotNull { element ->
            val room = element.jsonObject
            val name = room["name"]?.takeIf { !it.isNull }?.stringValue ?: return@mapNotNull null
            val status = room.arr("status")?.map { it.intValue } ?: return@mapNotNull null
            RoomInfo(name, room["size"]?.takeIf { !it.isNull }?.intValue ?: 0, status)
        }
    }.getOrNull()

    private companion object {
        const val TIME = "_time"
        const val KEEP_DAYS = 7
        const val DAY_MS = 86_400_000L
    }
}
