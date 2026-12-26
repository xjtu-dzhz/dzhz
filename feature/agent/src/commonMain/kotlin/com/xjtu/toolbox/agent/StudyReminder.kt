package com.xjtu.toolbox.agent

/** 每轮只看最近一次切换。未选择的应用、回桌面、锁屏都按离开处理。 */
class StudyReminder(private val targets: Set<String>) {
    private var foreground: String? = null
    private var nextReminderAt = 0L
    private var hideAt = 0L
    private var line = 0

    fun resumed(app: String) {
        if (app != foreground) clearForeground()
        if (app in targets) foreground = app
    }

    fun paused(app: String) {
        // 新 Activity 先恢复，旧应用的暂停事件后到。
        if (app == foreground) clearForeground()
    }

    fun clearForeground() {
        foreground = null
        hideAt = 0
    }

    fun dismiss() {
        hideAt = 0
    }

    /** 用单调时钟计时。跨应用共用冷却时间，连续切换也只冒头一次。 */
    fun message(nowMs: Long): String? {
        if (foreground == null) return null
        if (nowMs >= nextReminderAt) {
            nextReminderAt = nowMs + 5 * 60_000
            hideAt = nowMs + 5_000
            line = (line + 1) % lines.size
        }
        return if (nowMs < hideAt) lines[line] else null
    }

    private val lines = listOf(
        "先做完手上那道题？",
        "说好的只看一眼呢？",
        "小岱探头，学习进度如何？",
    )
}
