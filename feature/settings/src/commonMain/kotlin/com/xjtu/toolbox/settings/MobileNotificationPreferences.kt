package com.xjtu.toolbox.settings

import androidx.compose.runtime.Composable
import com.xjtu.toolbox.community.CommunityActivityKind
import com.xjtu.toolbox.notification.NoticeWatchState

/** 手机设置页的「通知与提醒」。安卓、鸿蒙、iPhone 共用，各端给出权限申请、排程和本机才有的入口。 */
@Composable
fun MobileNotificationPreferences(
    state: NoticeWatchState,
    configured: () -> Boolean,
    onApply: (Boolean) -> Unit,
    permissionLauncher: @Composable ((Boolean) -> Unit) -> () -> Unit,
    dynamicSchedule: @Composable () -> Unit,
    calendar: @Composable () -> Unit,
    subscribed: (CommunityActivityKind) -> Boolean,
    subscribe: (CommunityActivityKind, Boolean) -> Unit,
    labelsUseIdentity: Boolean,
    supportsAiTags: Boolean = true,
    backgroundChecks: @Composable (@Composable ((Boolean) -> Unit) -> () -> Unit) -> Unit,
    /** 社区那一组下面说明多久查一次。 */
    communityNote: Boolean = true,
) {
    NoticeWatchPreferenceContent(state, configured, onApply, labelsUseIdentity, supportsAiTags, permissionLauncher)
    dynamicSchedule()
    calendar()
    backgroundChecks(permissionLauncher)
    // Community changes are inbox-only. They must never trigger the notification permission launcher.
    CommunityWatchPreferenceContent(
        reply = subscribed(CommunityActivityKind.REPLY),
        mention = subscribed(CommunityActivityKind.MENTION),
        onReplyChange = { subscribe(CommunityActivityKind.REPLY, it) },
        onMentionChange = { subscribe(CommunityActivityKind.MENTION, it) },
        note = communityNote,
    )
}
