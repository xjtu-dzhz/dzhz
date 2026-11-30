package com.xjtu.toolbox.growth

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Account/session scoped memory only. A failed refresh retains the last successful document. */
class GrowthProfileCache(private val fetch: suspend (GrowthProfilePart) -> GrowthRecordDocument) {
    private val documents = ConcurrentHashMap<GrowthProfilePart, GrowthRecordDocument>()
    private val locks = ConcurrentHashMap<GrowthProfilePart, Mutex>()
    private val generation = AtomicInteger()
    fun peek(part: GrowthProfilePart) = documents[part]
    fun clear() { generation.incrementAndGet(); documents.clear() }
    suspend fun load(part: GrowthProfilePart, refresh: Boolean = false): GrowthRecordDocument =
        locks.getOrPut(part) { Mutex() }.withLock {
            if (!refresh) documents[part]?.let { return@withLock it }
            val started = generation.get()
            val result = fetch(part)
            if (generation.get() == started) documents[part] = result
            result
        }
}

fun growthProfileGroups(fields: List<GrowthField>): Map<String, List<GrowthField>> = fields.filter { !it.hidden }
    .groupBy { it.group.ifBlank { if (it.kind == "cache-upload") "附件材料" else "其他信息" } }
