package com.xjtu.toolbox.demo

/**
 * 演示模式总闸（#843）。
 *
 * 只是一个进程内的布尔位：`:app` 在启动时从落盘配置恢复、在开发者选项里切换时更新。
 * shared 层的取数实现（校园卡、成绩、课表）在读数据前查它，命中就返回 [DummyStudent]
 * 的假数据、跳过网络与缓存写入——桌面 / Web 端永远不会置位，行为完全不变。
 *
 * 切换后要刷新界面的地方注册 [listener]（`:app` 的 [com.xjtu.toolbox.dev.DemoModeStore] 负责通知）。
 */
object DemoFlag {

    // 只在主线程写（:app 的 DemoModeStore），多端共用普通 var；@Volatile 是 JVM 注解，wasmJs 没有
    var active: Boolean = false
        private set

    private val listeners = mutableListOf<() -> Unit>()

    /** 演示模式变化时收到的回调（主线程语义由调用方保证）。 */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    /** 由 `:app` 的 DemoModeStore 调用；UI 层不要直接 set。 */
    fun set(value: Boolean) {
        if (active == value) return
        active = value
        listeners.forEach { it() }
    }
}
