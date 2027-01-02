package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.home.LauncherShortcutRules
import com.xjtu.toolbox.home.AppService
import com.xjtu.toolbox.home.AppServices
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore

/** Pure-KMP persistence and validation for HarmonyOS dynamic launcher shortcuts. */
internal object LauncherShortcutPreferences {
    const val STORE_NAME = "harmony_launcher_shortcuts"
    const val SELECTED_KEY = "selected_route_ids"
    const val MAX_COUNT = LauncherShortcutRules.MAX_COUNT
    private val ROUTE_ID_PATTERN = Regex("[a-z_]{1,32}")

    val defaultIds: List<String> get() = LauncherShortcutRules.defaultIds

    fun candidates(catalog: List<AppService> = AppServices.all): List<AppService> =
        catalog.filter { it.route.id.matches(ROUTE_ID_PATTERN) && it.route != AppRoute.SchoolLinks }

    fun sanitize(rawIds: List<String>, catalog: List<AppService> = candidates()): List<String> {
        val allowed = catalog.mapTo(HashSet()) { it.route.id }
        // 一个都不剩时退回默认的：鸿蒙桌面不接受空列表
        return LauncherShortcutRules.visible(rawIds, allowed).ifEmpty { LauncherShortcutRules.visible(null, allowed) }
    }

    fun selectedIds(
        store: KeyValueStore = keyValueStore(STORE_NAME),
        catalog: List<AppService> = candidates(),
    ): List<String> {
        val saved = store.getString(SELECTED_KEY)?.split(',') ?: defaultIds
        return sanitize(saved, catalog)
    }

    fun saveIds(
        ids: List<String>,
        store: KeyValueStore = keyValueStore(STORE_NAME),
        catalog: List<AppService> = candidates(),
    ): List<String> {
        val valid = sanitize(ids, catalog)
        val saved = store.getString(SELECTED_KEY)?.split(',')
        val agentShown = catalog.any { it.route == AppRoute.Agent }
        store.putString(SELECTED_KEY, LauncherShortcutRules.toSave(valid, saved, agentShown).joinToString(","))
        return valid
    }

    fun toShortcutIdsCsv(routeIds: List<String>): String =
        sanitize(routeIds).joinToString(",") { "route-$it" }
}
