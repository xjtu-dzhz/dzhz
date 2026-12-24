package com.xjtu.toolbox.platform

import android.content.Context
import android.content.SharedPreferences

/**
 * Android 端键级写入时间戳侧表。
 *
 * 直接打开原生 `SharedPreferences`（绕开 `androidPreferenceProvider` / `recordPreferences`），
 * 避免与 `RecordCodec.scoped` 的键名匹配规则冲突。
 */
object AndroidWrittenAtStore {
    const val PREFS_NAME = "archive_written_at"
    private const val KEY_SEPARATOR = '\u001F'

    private val EXCLUDED_STORES = setOf(
        PREFS_NAME,
        "webdav_credentials",
        "webdav_sync",
        "data_cache_meta",
        "serve",
        "agent_config_fallback",
        "xjtu_credentials",
        "xjtu_accounts",
        "xjtu_cookies",
        "github_community",
    )
    private val EXCLUDED_PREFIXES = listOf(
        "agent_config_secure",
        "cookies_",
        "sites_",
    )

    private fun isExcludedStore(storeName: String): Boolean =
        storeName in EXCLUDED_STORES || EXCLUDED_PREFIXES.any { storeName.startsWith(it) }

    fun record(
        context: Context,
        storeName: String,
        key: String,
        atMs: Long = System.currentTimeMillis(),
    ) {
        val atPrefs = openPrefs(context, storeName) ?: return
        atPrefs.edit().putLong(compositeKey(storeName, key), atMs).apply()
    }

    fun remove(context: Context, storeName: String, key: String) {
        val atPrefs = openPrefs(context, storeName) ?: return
        val composite = compositeKey(storeName, key)
        if (atPrefs.contains(composite)) {
            atPrefs.edit().remove(composite).apply()
        }
    }

    fun clearStore(context: Context, storeName: String) {
        val atPrefs = openPrefs(context, storeName) ?: return
        clearWithPrefix(atPrefs, storeName)
    }

    fun readStore(context: Context, storeName: String): Map<String, Long> {
        val atPrefs = openPrefs(context, storeName) ?: return emptyMap()
        val prefix = "$storeName$KEY_SEPARATOR"
        val out = linkedMapOf<String, Long>()
        for ((composite, rawValue) in atPrefs.all) {
            if (!composite.startsWith(prefix)) continue
            val ts = rawValue as? Long ?: continue
            out[composite.substring(prefix.length)] = ts
        }
        return out
    }

    internal fun recordIfSeparate(
        context: Context,
        storeName: String,
        primaryPrefs: SharedPreferences,
        key: String,
        atMs: Long = System.currentTimeMillis(),
    ) {
        val atPrefs = openSeparatePrefs(context, storeName, primaryPrefs) ?: return
        atPrefs.edit().putLong(compositeKey(storeName, key), atMs).apply()
    }

    internal fun removeIfSeparate(
        context: Context,
        storeName: String,
        primaryPrefs: SharedPreferences,
        key: String,
    ) {
        val atPrefs = openSeparatePrefs(context, storeName, primaryPrefs) ?: return
        val composite = compositeKey(storeName, key)
        if (atPrefs.contains(composite)) {
            atPrefs.edit().remove(composite).apply()
        }
    }

    internal fun clearStoreIfSeparate(
        context: Context,
        storeName: String,
        primaryPrefs: SharedPreferences,
    ) {
        val atPrefs = openSeparatePrefs(context, storeName, primaryPrefs) ?: return
        clearWithPrefix(atPrefs, storeName)
    }

    private fun openPrefs(context: Context, storeName: String): SharedPreferences? {
        if (isExcludedStore(storeName)) return null
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun openSeparatePrefs(
        context: Context,
        storeName: String,
        primaryPrefs: SharedPreferences,
    ): SharedPreferences? {
        val atPrefs = openPrefs(context, storeName) ?: return null
        // 单实例 SharedPreferences mock（如 KeyValueStoreDurableWriteTest）会返回同一个对象，静默跳过以免污染原表。
        return atPrefs.takeUnless { it === primaryPrefs }
    }

    private fun clearWithPrefix(atPrefs: SharedPreferences, storeName: String) {
        val prefix = "$storeName$KEY_SEPARATOR"
        val doomed = atPrefs.all.keys.filter { it.startsWith(prefix) }
        if (doomed.isEmpty()) return
        val editor = atPrefs.edit()
        doomed.forEach(editor::remove)
        editor.apply()
    }

    private fun compositeKey(storeName: String, key: String): String = "$storeName$KEY_SEPARATOR$key"
}
