package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.WRITTEN_AT_SUFFIX
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.platform.withFreshSnapshot

/**
 * Isolated multi-key `cap.storage` store backed by [KeyValueStore] with a strict UTF-8 byte
 * quota across all keys and values combined (default 1 MiB per plugin).
 *
 * Disabling a plugin must keep this store intact; call [clear] only on uninstall.
 */
class PluginStorageQuotaStore(
    val pluginId: String,
    storeFactory: (storeName: String) -> KeyValueStore = { name -> keyValueStore(name) },
    val maxTotalBytes: Int = MAX_TOTAL_BYTES,
) {
    init {
        require(PLUGIN_ID_PATTERN.matches(pluginId)) { "Invalid pluginId: $pluginId" }
        require(maxTotalBytes > 0) { "maxTotalBytes must be positive" }
    }

    val storeName: String = storeNameFor(pluginId)
    private val store: KeyValueStore = storeFactory(storeName)
    private val lock = Any()

    fun read(key: String): String? {
        validateKey(key)
        return synchronizedBlock(lock) {
            store.withFreshSnapshot { store.getString(key) }
        }
    }

    fun write(key: String, value: String) {
        validateKey(key)
        val newEntryBytes = utf8Size(key).toLong() + utf8Size(value).toLong()
        synchronizedBlock(lock) {
            store.withFreshSnapshot {
                val currentTotal = usedBytesLocked().toLong()
                val existing = store.getString(key)
                val existingBytes = if (existing != null) utf8Size(key).toLong() + utf8Size(existing).toLong() else 0L
                val projected = currentTotal - existingBytes + newEntryBytes
                require(projected <= maxTotalBytes.toLong()) {
                    "Plugin storage quota exceeded: $projected > $maxTotalBytes bytes"
                }
                store.putStringDurably(key, value)
            }
        }
    }

    fun remove(key: String) {
        validateKey(key)
        synchronizedBlock(lock) {
            store.withFreshSnapshot { store.remove(key) }
        }
    }

    fun keys(): List<String> = synchronizedBlock(lock) {
        store.withFreshSnapshot { userKeysLocked().sorted() }
    }

    fun usedBytes(): Int = synchronizedBlock(lock) {
        store.withFreshSnapshot { usedBytesLocked() }
    }

    /** Removes all data for this plugin. Call only when uninstalling, not on disable. */
    fun clear() {
        synchronizedBlock(lock) {
            store.withFreshSnapshot { store.clear() }
        }
    }

    private fun userKeysLocked(): Set<String> =
        store.keys().filterNotTo(mutableSetOf()) { it.endsWith(WRITTEN_AT_SUFFIX) }

    private fun usedBytesLocked(): Int {
        var total = 0L
        for (key in userKeysLocked()) {
            val value = store.getString(key) ?: continue
            total += utf8Size(key).toLong() + utf8Size(value).toLong()
        }
        return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun validateKey(key: String) {
        require(key.isNotEmpty()) { "Storage key must not be empty" }
        require(!key.endsWith(WRITTEN_AT_SUFFIX)) { "Storage key uses reserved host suffix" }
        require(key.none { it.isISOControl() }) { "Storage key must not contain control characters" }
    }

    private fun utf8Size(text: String): Int = text.encodeToByteArray().size

    companion object {
        const val MAX_TOTAL_BYTES: Int = 1024 * 1024
        const val STORE_PREFIX: String = "plugin_kv_"

        fun storeNameFor(pluginId: String): String {
            require(PLUGIN_ID_PATTERN.matches(pluginId)) { "Invalid pluginId: $pluginId" }
            return "$STORE_PREFIX$pluginId"
        }
    }
}
