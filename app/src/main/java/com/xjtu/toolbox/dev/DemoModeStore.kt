package com.xjtu.toolbox.dev

import android.content.Context
import com.xjtu.toolbox.demo.DemoFlag

/**
 * 开发者选项与演示模式的落盘存储（#843）。
 *
 * 两个开关、两种落盘时机（issue 定的语义）：
 * - [KEY_MASTER]（开发者选项主开关）：**退出开发者选项页时才落盘**。页内关掉只隐藏下方
 *   选项（值保留，防误触再打开不用重配）；关着正常退出 → 落盘 false + 重置全部子开关；
 *   异常退出（进程被杀）没走到落盘那步 → 主开关保持原值（即"忽略开关的更改"）。
 * - [KEY_DEMO_ACCOUNT]（添加演示用假账号）：**即时落盘生效**，写 [DemoFlag]。
 *
 * 主开关关闭并正常退出时重置子开关 = 把 [KEY_DEMO_ACCOUNT] 关掉并清卡缓存（见 [setDemoAccount]）。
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
    }

    /**
     * 开发者选项页退出时按语义落盘：
     * - 离开时主开关关着 → 落盘 false 并重置全部子开关；
     * - 主开关开着 → 只落盘 true（子开关本来就是即时落盘的，不动）。
     */
    fun commitMasterOnExit(masterOn: Boolean) {
        setMaster(masterOn)
        if (!masterOn && demoAccountEnabled) setDemoAccount(false)
    }

    /** 演示账号：即时落盘 + 同步 [DemoFlag]。
     *  开与关都清一次卡缓存：开启时清掉旧的真值（演示期间刷新会写假值），
     *  关闭时清掉演示期间写进去的假值，下次真实刷新自动回填。 */
    fun setDemoAccount(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEMO_ACCOUNT, enabled).apply()
        DemoFlag.set(enabled)
        clearCardCachePrefs()
        com.xjtu.toolbox.data.DataCache.clearDemoMemory()
    }

    /** 卡余额/今日消费这些 prefs 键在演示期间会被假数据覆盖，关闭时清掉，等下次刷新回填真值。 */
    private fun clearCardCachePrefs() {
        // cardPrefs 不经过 applicationContext，直接用兜底后的 appContext（启动阶段也能用）
        val p = com.xjtu.toolbox.card.CampusCardCache.cardPrefs(appContext)
        p.edit()
            .remove("card_balance_cache")
            .remove("card_name_cache")
            .remove("card_today_spend_cache")
            .remove("card_cache_time")
            .apply()
    }

    companion object {
        private const val PREFS = "developer_options"
        private const val KEY_MASTER = "dev_master"
        private const val KEY_DEMO_ACCOUNT = "dev_demo_account"

        /** 进程启动时恢复 [DemoFlag]（XjtuApp.onCreate 调）。 */
        fun init(appContext: Context) {
            val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            // 收尾部分提交的退出（#843 CodeRabbit）：正常退出先落盘主开关再重置演示，
            // 进程在两次写之间被杀的话，启动会看到「主开关已关、演示还开着」——
            // 开发者选项入口已隐藏而演示仍生效，且不会再有人来重置。按关到底收尾。
            if (!prefs.getBoolean(KEY_MASTER, false) && prefs.getBoolean(KEY_DEMO_ACCOUNT, false)) {
                DemoModeStore(appContext).setDemoAccount(false)
                return
            }
            DemoFlag.set(prefs.getBoolean(KEY_DEMO_ACCOUNT, false))
        }
    }
}
