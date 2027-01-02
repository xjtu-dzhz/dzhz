package com.xjtu.toolbox.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import com.xjtu.toolbox.bulletin.Bulletin
import com.xjtu.toolbox.bulletin.BulletinApi
import com.xjtu.toolbox.bulletin.BulletinHistorySource
import com.xjtu.toolbox.feedback.FeedbackApi
import com.xjtu.toolbox.feedback.FeedbackStore
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.main.LaunchBulletins
import com.xjtu.toolbox.main.LaunchUpdateHost
import com.xjtu.toolbox.network.cancellingCalls
import kotlinx.coroutines.CoroutineScope

/** 桌面端的公告：规则、记账和待办与消息的对账都在公共的 [LaunchBulletins]，这里只接取数与打开链接。 */
@Stable
internal class DesktopBulletins(
    scope: CoroutineScope,
    private val versionName: String = DesktopBuildConfig.VERSION_NAME,
    private val fetch: suspend (String) -> BulletinApi.FetchResult? = { BulletinApi.fetch(it) },
) {
    private val launch = LaunchBulletins(
        versionName = versionName,
        versionCode = null,
        scope = scope,
        updates = object : LaunchUpdateHost {
            // 桌面的新版本只在设置里查，不拼进公告条
            override fun heroNotice(): Bulletin? = null
            override fun dismissHeroNotice(id: String) = Unit
            override fun openUpdate(fallbackUrl: String?) {
                fallbackUrl?.takeIf { it.isNotBlank() }?.let(::openInBrowser)
            }
        },
        fetch = ::fetchFeed,
        vote = { pollId, selected -> FeedbackApi.vote(pollId = pollId, selected = selected, anonId = FeedbackStore.anonId()) },
        openUrl = ::openInBrowser,
        votesOf = { ids ->
            cancellingCalls { FeedbackApi.pollResults(ids, FeedbackStore.anonId()) }
                .mapNotNull { (id, poll) -> poll.mine?.let { id to it } }.toMap()
        },
    )
    val history = BulletinHistorySource(versionName) { fetchFeed() }

    /** 首页顶部那条堆叠条的内容（空 = 不画那条）。 */
    val heroBulletins: List<Bulletin> get() = launch.hero

    /** 正在弹框的那一条；null = 不弹。 */
    val launchBulletin: Bulletin? get() = launch.dialog

    private var checked = false

    suspend fun check() {
        launch.showCached()
        launch.present(launch.refresh())
        checked = true
    }

    /** 账号恢复、切换之后：公告放进这个账号的待办与消息，再跟着它的变动更新公告条。 */
    suspend fun followInbox() {
        if (checked) launch.reconcileInboxForAccount()
        snapshotFlow { InboxStore.version }.collect { launch.onInboxChanged() }
    }

    fun onTap(bulletin: Bulletin) = launch.onHeroTap(bulletin)
    fun dismissHero(bulletin: Bulletin) = launch.dismissHero(bulletin)
    fun dismissDialog(bulletin: Bulletin) = launch.dismissDialog(bulletin)
    fun confirmDialog(bulletin: Bulletin) = launch.confirmDialog(bulletin)

    @Composable
    fun Dialog() = launch.Dialog()

    private suspend fun fetchFeed(): String? = fetch(versionName)?.rawJson
}
