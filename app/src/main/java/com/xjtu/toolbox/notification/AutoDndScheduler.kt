package com.xjtu.toolbox.notification

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.xjtu.toolbox.schedule.AutoDndAccess

/**
 * 自动勿扰：上课（课前、课后各留 3 分钟）和在图书馆入座（预约状态「使用中」）时把系统勿扰切到「仅优先」，
 * 两者都不满足时还原。只还原本应用切过的那一次：用户中途手动改过勿扰，就不去动它。
 * 排程挂在 [DynamicScheduleScheduler.refresh] 里，与通知共用同一个精确闹钟。
 *
 * Android 15 起（targetSdk ≥ 35）应用改不了全局勿扰：[NotificationManager.setInterruptionFilter]
 * 只是开关系统给本应用建的那条「隐式勿扰规则」。所以在新系统上还原时一律传 ALL 关掉自己那条规则，
 * 不能照旧把记下的过滤级别写回去——用户上课前本来就开着勿扰时，记下的是 PRIORITY，
 * 写回去等于把本应用的规则又打开一次，下课后勿扰就一直关不掉。
 */
internal object AutoDndScheduler {
    private const val PREFS = "auto_dnd"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PROMPT_DISMISSED = "prompt_dismissed"
    private const val KEY_APPLIED = "applied"
    private const val KEY_SAVED_FILTER = "saved_filter"
    /** 本应用是否真的把勿扰切了上去：只是记账（勿扰本来就是开的）时不能在窗口结束时动过滤器。 */
    private const val KEY_SWITCHED = "switched"
    private const val KEY_LIBRARY_INSIDE = "library_inside"
    /** 最近一次确认「人在馆里」的时刻：过了 [LIBRARY_STALE_MS] 没再确认就不算数。 */
    private const val KEY_LIBRARY_CONFIRMED_AT = "library_confirmed_at"
    /** 亮屏推迟中：熄屏时要立刻补切（见 [onScreenOff]）。 */
    private const val KEY_DEFERRED = "deferred_for_screen"
    private const val MARGIN_MS = 3 * 60_000L
    /** 亮屏暂不切勿扰时，隔多久复查一次；进程活着时熄屏会立刻补切，这只是兜底。 */
    private const val SCREEN_ON_RETRY_MS = 2 * 60_000L
    /**
     * 「在馆」的确认有效期。入座后人可能直接刷闸机走了、再没打开 App：兜底任务每 30 分钟查一次预约续期，
     * 查不到（断网、掉登录）就在这之后还原，不让勿扰一直开到第二天。
     */
    internal const val LIBRARY_STALE_MS = 90 * 60_000L
    /** 闭馆时刻（校园时间，分钟）：过了这个点「在馆」一律不算。 */
    private const val LIBRARY_CLOSE_MINUTE = 23 * 60

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun hasAccess(context: Context): Boolean = manager(context)?.isNotificationPolicyAccessGranted == true

    fun isPromptDismissed(context: Context): Boolean = prefs(context).getBoolean(KEY_PROMPT_DISMISSED, false)

    fun dismissPrompt(context: Context) {
        prefs(context).edit().putBoolean(KEY_PROMPT_DISMISSED, true).apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) restore(context)
    }

    /**
     * 图书馆预约状态查到一次就记一笔（入座 = 「使用中」，暂离、离馆都不算）。在馆时每次确认都续期，
     * 状态变了或续期都重排闹钟（还原时刻跟着确认时间走）。
     */
    fun setLibraryInside(context: Context, inside: Boolean, nowMs: Long = System.currentTimeMillis()) {
        val p = prefs(context)
        val was = p.getBoolean(KEY_LIBRARY_INSIDE, false)
        if (!was && !inside) return
        p.edit().putBoolean(KEY_LIBRARY_INSIDE, inside).putLong(KEY_LIBRARY_CONFIRMED_AT, if (inside) nowMs else 0L).apply()
        DynamicScheduleScheduler.requestRefresh(context)
    }

    /** 记着「在馆」：兜底任务据此决定要不要顺带查一次预约。 */
    fun isLibraryInsideRecorded(context: Context): Boolean = prefs(context).getBoolean(KEY_LIBRARY_INSIDE, false)

    /** 「在馆」这一条现在还作数吗；作数时返回它失效的时刻（过期或闭馆，取早的）。 */
    private fun libraryInsideUntil(context: Context, nowMs: Long): Long? {
        val p = prefs(context)
        if (!p.getBoolean(KEY_LIBRARY_INSIDE, false)) return null
        val stale = p.getLong(KEY_LIBRARY_CONFIRMED_AT, 0L) + LIBRARY_STALE_MS
        val at = com.xjtu.toolbox.util.campusDateTimeOf(nowMs)
        val minuteOfDay = at.hour * 60 + at.minute
        val close = nowMs + (LIBRARY_CLOSE_MINUTE - minuteOfDay) * 60_000L - at.second * 1000L
        return minOf(stale, close).takeIf { it > nowMs }
    }

    /** 熄屏了：亮屏推迟中的那一次马上补切（进程活着时由 App 注册的熄屏广播调）。 */
    fun onScreenOff(context: Context) {
        if (prefs(context).getBoolean(KEY_DEFERRED, false)) DynamicScheduleScheduler.requestRefresh(context)
    }

    /**
     * 按今天的课表切勿扰；返回下一个切换时刻（没有则 null）。
     * 没开或没有授权时只做还原，不排闹钟。
     */
    fun apply(context: Context, items: List<DynamicScheduleItem>, nowMs: Long): Long? {
        val nm = manager(context)
        if (!isEnabled(context) || nm == null || !hasAccess(context)) {
            restore(context)
            return null
        }
        val windows = items.map { it.startAt - MARGIN_MS to it.endAt + MARGIN_MS }
        val p = prefs(context)
        val libraryUntil = libraryInsideUntil(context, nowMs)
        val inside = windows.any { nowMs in it.first until it.second } || libraryUntil != null
        p.edit().putBoolean(KEY_DEFERRED, false).apply()
        if (inside && !p.getBoolean(KEY_APPLIED, false)) {
            val current = nm.currentInterruptionFilter
            // 勿扰已经开着（多半是用户自己切的）：记一笔就当本应用管过了——复查不再替他开、
            // 也不会覆盖他的后续手动开关；窗口结束的还原只兜底，动不了手动开的勿扰。
            val alreadyOn = current != NotificationManager.INTERRUPTION_FILTER_ALL &&
                current != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
            // 亮屏 = 用户正盯着手机（比如刚在通知上按完「返座签到」）。此刻把勿扰切上去，
            // 系统会把他眼前的通知整个从通知栏藏掉，看起来像被撤回（#794）。
            // 先不切，隔几分钟复查一次，等熄屏了再生效。
            if (!alreadyOn && context.getSystemService(PowerManager::class.java)?.isInteractive == true) {
                p.edit().putBoolean(KEY_DEFERRED, true).apply()
                return nowMs + SCREEN_ON_RETRY_MS
            }
            p.edit()
                .putBoolean(KEY_APPLIED, true)
                .putBoolean(KEY_SWITCHED, !alreadyOn)
                .apply()
            if (!alreadyOn) {
                p.edit().putInt(KEY_SAVED_FILTER, current).apply()
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            }
        } else if (!inside) {
            restore(context)
        }
        // 下一次要醒来的时刻：上下课边界，以及「在馆」失效（过期 / 闭馆）那一刻
        return (windows.flatMap { listOf(it.first, it.second) } + listOfNotNull(libraryUntil)).filter { it > nowMs }.minOrNull()
    }

    /** 窗口结束或功能关闭时调用；只还原本应用实际切上去的那一次，用户中途手动改过就不动。 */
    fun restore(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean(KEY_APPLIED, false)) return
        val switched = when {
            p.contains(KEY_SWITCHED) -> p.getBoolean(KEY_SWITCHED, false)
            // 旧版本（没有 switched 键）在切换时一定写了 saved_filter：这类记录就是本应用切的
            p.contains(KEY_SAVED_FILTER) -> true
            else -> false
        }
        val nm = manager(context)
        if (switched && nm != null && hasAccess(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                // 只关本应用自己的隐式规则，碰不到用户手动开的勿扰，也就不必判断用户改没改过。
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            } else if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                nm.setInterruptionFilter(p.getInt(KEY_SAVED_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL))
            }
        }
        p.edit()
            .putBoolean(KEY_APPLIED, false)
            .putBoolean(KEY_SWITCHED, false)
            .remove(KEY_SAVED_FILTER)
            .apply()
    }
}

/** 日程页用的那一格：开关状态、授权引导与首次提示。 */
internal class AndroidAutoDnd(private val context: Context) : AutoDndAccess {
    override val enabled: Boolean get() = AutoDndScheduler.isEnabled(context)
    override val granted: Boolean get() = AutoDndScheduler.hasAccess(context)
    override fun shouldPrompt(): Boolean = !enabled && !AutoDndScheduler.isPromptDismissed(context)
    override fun dismissPrompt() = AutoDndScheduler.dismissPrompt(context)

    override fun setEnabled(on: Boolean) {
        AutoDndScheduler.setEnabled(context, on)
        DynamicScheduleScheduler.requestRefresh(context)
    }

    override fun openAccessSettings() {
        context.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
