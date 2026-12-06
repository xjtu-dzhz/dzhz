package com.xjtu.toolbox.dev

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.card.CampusCardCache
import com.xjtu.toolbox.data.SecurePrefs
import com.xjtu.toolbox.demo.DemoFlag
import com.xjtu.toolbox.widget.CampusCardWidgetUpdater
import com.xjtu.toolbox.widget.ScheduleWidgetUpdater

/**
 * 开发者选项与演示模式的落盘存储（#843）。
 *
 * 两个开关、两种落盘时机（issue 定的语义）：
 * - [KEY_MASTER]（开发者选项主开关）：**退出开发者选项页时才落盘**。页内关掉只隐藏下方
 *   选项（值保留，防误触再打开不用重配）；关着正常退出 → 落盘 false + 重置全部子开关；
 *   异常退出（进程被杀）没走到落盘那步 → 主开关保持原值（即"忽略开关的更改"）。
 * - [KEY_DEMO_ACCOUNT]（添加演示用假账号）：**即时落盘生效**，写 [DemoFlag]。
 *
 * 主开关关闭并正常退出时重置子开关 = 把 [KEY_DEMO_ACCOUNT] 关掉（见 [setDemoAccount]）。
 */
class DemoModeStore(private val context: Context) {

    // attachBaseContext 阶段（init 收尾）传入的 base context 其 applicationContext 还是 null，
    // 与 DataCache.clearIfPackageChanged 一样按「?: context」兜底
    private val appContext: Context = context.applicationContext ?: context

    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 主开关当前落盘值。 */
    val masterEnabled: Boolean
        get() = prefs.getBoolean(KEY_MASTER, false)

    /** 演示账号是否激活。 */
    val demoAccountEnabled: Boolean
        get() = prefs.getBoolean(KEY_DEMO_ACCOUNT, false)

    /** 主开关落盘（只在开发者选项页正常退出时调用；页内切换走 [commitMasterOnExit]）。 */
    fun setMaster(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MASTER, enabled).apply()
        masterChanges++
    }

    /**
     * 开发者选项页退出时按语义落盘：
     * - 离开时主开关关着 → 落盘 false 并重置全部子开关；
     * - 主开关开着 → 只落盘 true（子开关本来就是即时落盘的，不动）。
     */
    fun commitMasterOnExit(masterOn: Boolean): Boolean {
        if (!masterOn && demoAccountEnabled) {
            if (!updateDemoAccount(enabled = false, masterOn = false)) return false
            refreshWidgets()
        } else {
            setMaster(masterOn)
        }
        return true
    }

    /** 演示账号：即时落盘 + 同步 [DemoFlag]，新演示会话不再改动真实卡缓存。 */
    fun setDemoAccount(enabled: Boolean): Boolean {
        if (!updateDemoAccount(enabled)) return false
        refreshWidgets()
        return true
    }

    private fun refreshWidgets() {
        CampusCardWidgetUpdater.requestUpdate(appContext)
        ScheduleWidgetUpdater.requestUpdate(appContext, resetToToday = false)
    }

    private fun updateDemoAccount(enabled: Boolean, masterOn: Boolean? = null): Boolean {
        if (!clearLegacyCardCacheIfNeeded()) return false
        val edit = prefs.edit().putBoolean(KEY_DEMO_ACCOUNT, enabled).putBoolean(KEY_CARD_CACHE_ISOLATED, true)
        if (demoAccountEnabled != enabled) edit.putBoolean(KEY_WIDGET_RECOVERY, !enabled)
        if (masterOn != null) edit.putBoolean(KEY_MASTER, masterOn)
        edit.apply()
        if (masterOn != null) masterChanges++
        com.xjtu.toolbox.data.DataCache.clearDemoMemory()
        DemoFlag.set(enabled)
        return true
    }

    /** 旧版演示可能已把假值写进真实账号；启动收尾时账号还未恢复，读持久化的激活账号。 */
    private fun clearLegacyCardCacheIfNeeded(): Boolean {
        if (!demoAccountEnabled || prefs.getBoolean(KEY_CARD_CACHE_ISOLATED, false)) return true
        val accountId = AccountContext.activeAccountId
            ?: SecurePrefs.open(appContext, AccountStore.FILE_NAME).getString("active_account", null)
        val p = CampusCardCache.cardPrefs(appContext, accountId)
        return p.edit()
            .remove("card_balance_cache")
            .remove("card_name_cache")
            .remove("card_today_spend_cache")
            .remove("card_cache_time")
            .remove("card_today_breakfast_cache")
            .remove("card_today_lunch_cache")
            .remove("card_today_dinner_cache")
            .remove("card_daily_rate_cache")
            .commit()
    }

    companion object {
        internal const val DEVELOPER_OPTIONS_LAUNCH_ID = "developer_options"

        internal var developerPageRequested by androidx.compose.runtime.mutableStateOf(false)
            private set

        internal fun requestDeveloperPage() { developerPageRequested = true }
        internal fun consumeDeveloperPageRequest() { developerPageRequested = false }

        internal var masterChanges by androidx.compose.runtime.mutableIntStateOf(0)
            private set

        private const val PREFS = "developer_options"
        private const val KEY_WIDGET_RECOVERY = "demo_widget_recovery_pending"

        internal fun needsWidgetRecovery(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WIDGET_RECOVERY, false)

        internal fun finishWidgetRecovery(context: Context, session: DemoFlag.Session) {
            // 与设置页的模式切换在主线程串行，避免清掉下一次退出写入的标记。
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (!session.active && DemoFlag.session == session) {
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_WIDGET_RECOVERY).apply()
                }
            }
        }

        private const val KEY_MASTER = "dev_master"
        private const val KEY_DEMO_ACCOUNT = "dev_demo_account"
        private const val KEY_CARD_CACHE_ISOLATED = "demo_card_cache_isolated"

        /** 进程启动时恢复 [DemoFlag]（XjtuApp.attachBaseContext 调）。 */
        fun init(appContext: Context) {
            val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            // 收尾旧版的部分提交；清理失败就恢复入口，让用户还能重试。
            if (!prefs.getBoolean(KEY_MASTER, false) && prefs.getBoolean(KEY_DEMO_ACCOUNT, false)) {
                val store = DemoModeStore(appContext)
                if (!store.updateDemoAccount(false)) store.setMaster(true)
            }
            DemoFlag.set(prefs.getBoolean(KEY_DEMO_ACCOUNT, false))
        }
    }
}
