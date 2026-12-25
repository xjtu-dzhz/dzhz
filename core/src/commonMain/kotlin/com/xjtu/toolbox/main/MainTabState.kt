package com.xjtu.toolbox.main

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue

/** 主界面选中的底栏格（[BarTab.id]）与底栏上有哪几格，放在导航根部，跳转时可直接切。 */
@Stable
class MainTabState(initialId: String) {
    private val current = mutableStateOf(initialId)

    /** 切过来之前在哪几格，最近的在最后。每格只记一次，最多记「底栏格数 − 1」步：页签页常驻，限的是能退几步。 */
    private val history = ArrayDeque<String>()

    /** 这一次切换是不是返回键退回来的：外壳据此让当前页缩回自己的按钮，而不是让上一页再放大一次。 */
    var returning by mutableStateOf(false)
        private set

    var selectedId: String
        get() = current.value
        set(value) {
            if (value == current.value) return
            history.remove(current.value)
            history.addLast(current.value)
            val limit = (bar.size - 1).coerceAtLeast(0)
            while (history.size > limit) history.removeFirst()
            history.remove(value)
            returning = false
            current.value = value
        }

    /** 底栏从左到右的格子，跟着设置变（MainScreen 收集）。 */
    var bar by mutableStateOf(BottomTab.entries.map { BarTab.of(it) })

    fun select(tab: BottomTab) {
        selectedId = tab.name
    }

    /** 兜底回首页：不记入历史。记了的话，返回键会在首页和原页之间来回切，永远退不出 App。 */
    fun jumpHome() {
        returning = false
        current.value = BottomTab.HOME.name
    }

    /** 退回上一格；没有可退的（或那几格已经不在底栏上）返回 false。 */
    fun back(onBar: Set<String>): Boolean {
        while (history.isNotEmpty()) {
            val previous = history.removeLast()
            if (previous == current.value || previous !in onBar) continue
            returning = true
            current.value = previous
            return true
        }
        return false
    }

    companion object {
        val Saver = Saver<MainTabState, String>(
            save = { it.selectedId },
            restore = { MainTabState(it) },
        )
    }
}
