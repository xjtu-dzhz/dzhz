package com.xjtu.toolbox.demo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 演示模式总闸（#843）。
 *
 * shared 层的取数实现（校园卡、成绩、课表）在读数据前查它，命中就返回 [DummyStudent]
 * 的假数据、跳过网络与缓存写入——桌面 / Web 端永远不会置位，行为完全不变。
 *
 * [active] 是 Compose 快照状态（先例：InboxStore.version）：读它的 Composable 在切换时
 * 自动重组，例如「我的」页 LaunchedEffect 的 key 带上它即可在演示开关变化时重新取数。
 */
object DemoFlag {

    data class Session(val active: Boolean, val generation: Long)

    var session by androidx.compose.runtime.mutableStateOf(Session(false, 0))
        private set

    val active: Boolean get() = session.active

    private val listeners = mutableListOf<() -> Unit>()

    /** 演示模式变化时收到的回调（供非 Compose 层使用；主线程语义由调用方保证）。 */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    /** 由 `:app` 的 DemoModeStore 调用；UI 层不要直接 set。 */
    fun set(value: Boolean) {
        if (active == value) return
        session = Session(value, session.generation + 1)
        listeners.forEach { it() }
    }
}
