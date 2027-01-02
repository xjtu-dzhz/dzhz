package com.xjtu.toolbox.home

import com.xjtu.toolbox.nav.AppRoute

/** 长按图标的快捷方式选哪几个，安卓和鸿蒙同一套规则。存的是路由 id，按显示顺序。 */
object LauncherShortcutRules {
    const val MAX_COUNT = 4

    val defaultIds: List<String> get() = AppServices.launcherDefaults.map { it.route.id }

    /** 存着的选择里此刻能显示的。[saved] 为 null 表示没改过，用默认的。 */
    fun visible(saved: List<String>?, allowed: Set<String>, limit: Int = MAX_COUNT): List<String> =
        (saved ?: defaultIds).map(String::trim).filter { it in allowed }.distinct().take(limit)

    /** 要存下的选择：关闭小岱期间改了别的，小岱留在原来的位置，重新打开后照旧。 */
    fun toSave(chosen: List<String>, saved: List<String>?, agentEnabled: Boolean): List<String> {
        val agent = AppRoute.Agent.id
        val at = (saved ?: defaultIds).indexOf(agent)
        if (agentEnabled || agent in chosen || at < 0) return chosen
        return chosen.toMutableList().apply { add(at.coerceAtMost(size), agent) }
    }
}
