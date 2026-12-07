package com.xjtu.toolbox.notification

import android.content.Context
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.data.DataCache
import com.xjtu.toolbox.dev.DemoOptions
import com.xjtu.toolbox.home.HomeSignals
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.widget.SmartWidgetUpdater

/** Worker 接进共享提醒检查的口：会话走 [HeadlessSessions]，送达走 [ReminderNotifier]。 */
internal class AndroidReminderHost(private val context: Context) : ReminderHost {
    private val generation = DemoOptions.generation

    override fun isCurrent(): Boolean = generation == DemoOptions.generation && !DemoOptions.isActive()

    override fun publishIfCurrent(publish: () -> Unit) = DemoOptions.publishIfCurrent(generation) {
        if (isCurrent()) publish()
    }

    override val account: String? get() = AccountContext.activeAccountId

    override suspend fun site(type: LoginType): SiteSession? = if (isCurrent()) HeadlessSessions.site(type)?.takeIf { isCurrent() } else null

    override suspend fun manager(): SessionManager? = if (isCurrent()) HeadlessSessions.manager()?.takeIf { isCurrent() } else null

    override val cache: ScheduleCacheStore by lazy { DataCache(context) }

    override fun deliver(message: ReminderMessage): Boolean = when (message.tag) {
        ReminderMessage.SCHEDULE -> ReminderNotifier.notifyScheduleChange(context, message.text)
        ReminderMessage.EXAM -> ReminderNotifier.notifyExam(context, message.title, message.text)
        ReminderMessage.EXAM_CHANGE -> ReminderNotifier.notifyExamChange(context, message.lines)
        ReminderMessage.LMS -> ReminderNotifier.notifyLmsDeadlines(context, message.lines)
        ReminderMessage.LMS_MESSAGE -> ReminderNotifier.notifyLmsMessages(context, message.key, message.title, message.lines)
        ReminderMessage.GRADE -> ReminderNotifier.notifyNewGrades(context, message.text)
        ReminderMessage.CAMPUS_CARD -> ReminderNotifier.notifyCampusCardLow(context, message.title, message.text)
        ReminderMessage.TODO -> ReminderNotifier.notifyTodo(context, message.key.removePrefix("self_todo:"), message.title, message.text)
        else -> false
    }

    // 「课表有变」那一档桌面卡片读的就是 pending，得立刻重画
    override fun scheduleChanged() = SmartWidgetUpdater.requestUpdate(context)

    override fun examsChanged() = HomeSignals.bumpStatsVersion()
}
