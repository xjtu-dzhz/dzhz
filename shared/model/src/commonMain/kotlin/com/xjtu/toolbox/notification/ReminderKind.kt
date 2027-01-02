package com.xjtu.toolbox.notification

import com.xjtu.toolbox.community.CommunityActivityKind

const val REMINDER_PREFERENCES = "reminder_watch"

/**
 * 后台提醒。学校那几项互相独立，各自一个开关，也各自一份去重游标。
 *
 * [SELF_TODO] 是例外：它只用得到去重游标，**没有开关**（扫一遍本机待办是零代价，
 * 不值得再让用户去设置里打开一次），所以设置页不列它。
 *
 * 漏看代价大、平时又不出声的默认开；[LMS_MESSAGE] 连公告也发，比较密，由用户自己打开。
 */
enum class ReminderKind(val key: String, val title: String, val defaultEnabled: Boolean = false) {
    /** 图书馆预约后的签到 / 返座催办。 */
    LIBRARY("library", "图书馆签到/返座提醒", defaultEnabled = true),

    /** 课表被改、考试临近。 */
    SCHEDULE("schedule", "课表变更与考试提醒", defaultEnabled = true),

    /** 思源学堂作业快截止。 */
    LMS("lms", "作业截止提醒", defaultEnabled = true),

    /** 学堂的新消息（作业退回、成绩更新、讨论回复、公告……），按新站分组各发一条；每组在系统里单独一个通知渠道。 */
    LMS_MESSAGE("lms_message", "学堂新消息"),

    /** 社区里自己的帖子被别人回复。 */
    COMMUNITY_REPLY("community_reply", "帖子被回复", defaultEnabled = true),

    /** 社区里任意帖子 @ 了自己。 */
    COMMUNITY_MENTION("community_mention", "被 @ 提及", defaultEnabled = true),

    /** 自建待办快截止。没有开关，只有去重游标（见类注释）。 */
    SELF_TODO("self_todo", "自建待办截止提醒"),

    /** 出新成绩（#428）。查一次成绩的代价只是一天几次移动教务的静默登录。 */
    GRADE("grade", "新成绩提醒", defaultEnabled = true),

    /** 校园卡余额低于阈值时提醒及时充值（#606）。 */
    CAMPUS_CARD("campus_card", "校园卡余额提醒", defaultEnabled = true),

    /** 下课前还没查到这节课的刷卡记录（#1227）。只在上课日快下课时登录一次考勤系统。 */
    SWIPE("swipe", "下课前没刷上卡提醒", defaultEnabled = true),
}

/** 两项社区提醒各对应一个 [ReminderKind]，开关和去重游标都存在 ReminderState。 */
val CommunityActivityKind.reminder: ReminderKind
    get() = when (this) {
        CommunityActivityKind.REPLY -> ReminderKind.COMMUNITY_REPLY
        CommunityActivityKind.MENTION -> ReminderKind.COMMUNITY_MENTION
    }
