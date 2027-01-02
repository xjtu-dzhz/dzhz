package com.xjtu.toolbox.notification

/** 教务通知「盯梢」偏好的 Android 入口，都存在共享的 [NoticeWatchState]，进程里只留一份。 */
internal object NoticeWatchStore {
    private val state by lazy { NoticeWatchState() }

    fun state(): NoticeWatchState = state

    fun isEnabled(): Boolean = state.enabled

    fun sources(): Set<NotificationSource> = state.sources()

    fun aiTagsEnabled(): Boolean = state.aiTagsEnabled
}
