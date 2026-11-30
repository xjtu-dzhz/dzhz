package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.desktop.notify.DesktopReminders
import com.xjtu.toolbox.desktop.notify.DesktopSystemTray
import java.awt.GraphicsEnvironment
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 系统通知那一层的降级验收（B-7）。
 *
 * ⚠️ **默认不真的弹**：有显示环境的开发机上跑 `:desktop:test` 会每跑一次弹一条「课表有变动 / 测试通知」，
 * 分不清是业务提醒还是测试。要连真托盘那一条，自己设 `XJTU_TRAY_NOTIFY=1` 再跑。
 *
 * 能跨机器断言的只有两件事：
 * 1. 任何环境下都不抛（提醒弹不出去不该把课表刷新变成崩溃点）；
 * 2. 返回值自洽（无头环境一定 false，弹成功就一定 `canNotify`）。
 */
class DesktopSystemTrayJvmTest {

    /** 开发机上默认不发真通知；CI（无头）本来也弹不出去，照常走断言。 */
    private fun maySend() = GraphicsEnvironment.isHeadless() || System.getenv("XJTU_TRAY_NOTIFY") == "1"

    @Test
    fun `拿不到托盘就静默跳过：不抛，退回 false`() {
        val headless = GraphicsEnvironment.isHeadless()
        val canNotify = runCatching { DesktopSystemTray.canNotify }
            .getOrElse { fail("问“能不能弹”也不该抛：$it") }
        if (headless) {
            assertFalse(canNotify, "无头环境（`DISPLAY` 为空）不该有系统托盘")
        }
        if (!maySend()) return

        val sent = runCatching { DesktopSystemTray.notify("课表有变动", "测试通知") }
            .getOrElse { fail("拿不到托盘时不该抛：$it") }
        if (headless) {
            assertFalse(sent, "无头环境不可能真弹出去")
        } else {
            assertTrue(!sent || canNotify, "弹成功了就得是“能弹”，不能说弹了又没托盘")
        }
    }

    @Test
    fun `课表变更那条提醒走的是同一个降级口`() {
        val headless = GraphicsEnvironment.isHeadless()
        if (!maySend()) {
            // 不发真通知时只确认入口本身没被改坏（惰性安装托盘，不产生气泡）
            runCatching { DesktopSystemTray.canNotify }.getOrElse { fail("托盘探测不该抛：$it") }
            return
        }
        val sent = runCatching { DesktopReminders.scheduleChanged("夹具：3-201 换到 3-305") }
            .getOrElse { fail("提醒送达不该抛：$it") }
        if (headless) assertFalse(sent, "无头环境上送达必然是 false（收纳那条路不受影响）")

        // 第二次走的是缓存下来的「这一端没有系统通知」，同样不许抛。
        runCatching { DesktopReminders.scheduleChanged("夹具：再一条") }
            .getOrElse { fail("失败是粘性的，但粘住之后更不该抛：$it") }
    }
}
