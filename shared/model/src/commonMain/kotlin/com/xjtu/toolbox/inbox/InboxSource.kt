package com.xjtu.toolbox.inbox

/** 消息收纳的取数端口：把「学校那几路」拉回来写进 [InboxStore]。 */
interface InboxSource {
    /** 拉一轮并写进 [InboxStore]；各接口互不影响（失败的保留上次结果）。 */
    suspend fun refresh(account: String?)

    /**
     * 用户从待办页点开 [category] 的一条、又回来了：静默重查这一类，不弹登录。
     * 只管在网页里办、App 自己不知道结果的几类；座位、加餐券、评教由各自的页面查到结果时更新，这里什么都不做。
     */
    suspend fun recheck(category: String, account: String?) {}

    /** 距上次成功拉取是否已过 TTL；静默的源刚失败过时也算没到。 */
    fun isDue(account: String?, now: Long): Boolean

    /** 刷新之后本端专属的补拉（默认什么都不做）。 */
    suspend fun afterRefresh(data: InboxData) {}
}
