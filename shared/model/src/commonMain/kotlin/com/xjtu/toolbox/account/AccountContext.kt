package com.xjtu.toolbox.account

import com.xjtu.toolbox.auth.AccountType

import kotlin.concurrent.Volatile

/** 进程级账号上下文。 */
object AccountContext {
    @Volatile
    var activeAccountId: String? = null

    /**
     * 每切一次账号命名空间加一（见 SessionManager.reconfigureForAccount）；进行中的登录据此发现账号已经换了。
     *
     * 生产代码递增必须经 [advanceSwitchEpoch]：前台与后台 headless 持有**两个** SessionManager 实例，
     * 各自在实例私有的 accountStateLock 里推进这份全局代数，`++` 的读改写跨实例不互斥——
     * 丢一次递增等于代数回退，旧账号的快照会重新通过等值校验（CodeRabbit 八轮）。
     * （`public set` 仅为测试注入保留；读侧等值比较用 `@Volatile` 读即可，递增单调不减。）
     */
    @Volatile
    var switchEpoch: Long = 0L

    /** [switchEpoch] 读改写的全局互斥锁。 */
    private val switchEpochLock = Any()

    /** 原子推进账号代数并返回推进后的值。 */
    fun advanceSwitchEpoch(): Long = synchronized(switchEpochLock) {
        switchEpoch += 1
        switchEpoch
    }

    /** 当前激活账号的身份（本科 / 研究生）。 */
    @Volatile
    var activeAccountType: AccountType = AccountType.UNDERGRADUATE

    /** 用于文件名/SharedPreferences 名的安全化账号后缀（当前激活账号）。 */
    fun safeSuffix(): String = suffixFor(activeAccountId)

    /** 指定账号的后缀。 */
    fun suffixFor(accountId: String?): String {
        val id = accountId ?: return "default"
        return "_" + id.replace(Regex("[^a-zA-Z0-9]"), "_")
    }
}
