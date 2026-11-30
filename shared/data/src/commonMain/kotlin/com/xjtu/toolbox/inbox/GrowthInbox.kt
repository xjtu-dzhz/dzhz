package com.xjtu.toolbox.inbox

import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.growth.GrowthMessage
import com.xjtu.toolbox.growth.GrowthMessagesApi
import com.xjtu.toolbox.nav.AppRoute
import java.io.IOException
import com.xjtu.toolbox.account.AccountContext

/** 成长支持事务消息纳入统一收纳；已读、清除、静音、置顶均复用收纳规则，不回写学校已读状态。 */
object GrowthInbox {
    const val SOURCE = "成长支持事务"
    val category: String get() = InboxCategories.school(SOURCE)
    fun isDue(account: String?, now: Long) = now - InboxStore.load(account).growthFetchedAt >= SchoolInbox.TTL_MS

    suspend fun refresh(site: SiteSession, account: String?) {
        val epoch = AccountContext.switchEpoch
        val messages = GrowthMessagesApi(site).messages(1, 30).messages
        if (epoch != AccountContext.switchEpoch) return
        InboxStore.post(items(messages), account)
        InboxStore.setGrowthFetchedAt(System.currentTimeMillis(), account)
    }

    internal fun items(messages: List<GrowthMessage>): List<InboxItem> = messages.map { message ->
        // 用学校标识与实际发送时间，不能把每次刷新的时间当新消息时间，导致已读/过期消息反复出现。
        if (message.id.isBlank() || message.time <= 0) throw IOException("成长支持消息缺少标识或发送时间，请稍后重试")
        InboxItem(
            id = "growth:${message.id}", category = category, source = SOURCE,
            title = InboxRules.plainText(message.title), body = InboxRules.plainText(message.content), time = message.time,
            route = message.link?.let { AppRoute.Browser(it).id },
        )
    }.distinctBy { it.id }
}
