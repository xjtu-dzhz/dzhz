package com.xjtu.toolbox.notification

import android.content.Context
import android.util.Log
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.inbox.OwnInbox
import com.xjtu.toolbox.widget.NoticeWidgetStore
import com.xjtu.toolbox.widget.NoticeWidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 按用户勾选的来源抓一页通知，写小组件，必要时弹系统通知。首页刷新和 WorkManager 走同一条路。
 *
 * 间隔、去重、抓取途中改了来源或关键词就作废，都在公共的 [NoticeWatchRefresh]；这里只接本端的小组件和通知。
 */
internal object NoticeWatchSync {
    private const val TAG = "NoticeWatch"

    private val refresh by lazy { NoticeWatchRefresh(NoticeWatchStore.state()) }

    suspend fun sync(context: Context, notify: Boolean, force: Boolean = false): NoticeWatchResult {
        val app = context.applicationContext
        val api = NotificationApi()
        return refresh.refresh(
            force = force,
            publishIfCurrent = { it() },
            post = { fresh ->
                // 后台冷进程里当前账号还没恢复（为空），得从账号表里取，否则写进了无主的那份收纳，
                // 游标又推过去了，这批公告在用户自己的收纳里就永远不会出现
                val account = AccountContext.activeAccountId ?: runCatching { AccountStore().activeAccountId() }.getOrNull()
                if (account != null) InboxStore.post(fresh.map(OwnInbox::notice), account)
            },
            published = { poll, multi -> published(app, poll, multi, notify) },
            onFailure = { source, e -> Log.w(TAG, "source ${source.displayName}: ${e.message}") },
            read = { source -> withContext(Dispatchers.IO) { api.getNotificationPage(source, 1) } },
        )
    }

    private suspend fun published(app: Context, poll: NoticeWatchState.Poll?, multi: Boolean, notify: Boolean) {
        val items = poll?.items.orEmpty()
        NoticeWidgetUpdater.publish(app, NoticeCard.entries(items, multi).take(NoticeWidgetStore.MAX_ENTRIES))
        val toPush = poll?.toPush.orEmpty()
        var posted = false
        if (notify && toPush.isNotEmpty() && NoticeWatchStore.isEnabled()) {
            posted = NoticeNotifier.canPost(app)
            if (posted) {
                val tags = NoticeAiTagger.tag(app, toPush.take(NoticeNotifier.MAX_SHOWN))
                NoticeNotifier.notifyNew(app, toPush, tags)
            }
        }
        val bubble = toPush.firstOrNull()
        val newest = items.firstOrNull()?.title
        if (bubble != null && notify && !posted) UnseenNotice.put(app, bubble.title, bubble.link, bubble.source)
        else if (!newest.isNullOrBlank()) UnseenNotice.seen(app, newest)
    }
}
