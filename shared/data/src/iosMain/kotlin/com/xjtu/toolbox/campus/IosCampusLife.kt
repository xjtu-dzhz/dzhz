package com.xjtu.toolbox.campus

import com.xjtu.toolbox.emptyroom.KeyValueRoomStore
import com.xjtu.toolbox.emptyroom.AppEmptyRoomSource
import com.xjtu.toolbox.auth.classroomChannel
import com.xjtu.toolbox.auth.channel
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.bus.BusApi
import com.xjtu.toolbox.bus.BusSource
import com.xjtu.toolbox.emptyroom.EmptyRoomSource
import com.xjtu.toolbox.emptyroom.publicRoomSource
import com.xjtu.toolbox.inbox.InboxSource
import com.xjtu.toolbox.notification.AppNoticeSource
import com.xjtu.toolbox.notification.KtorNoticePages
import com.xjtu.toolbox.notification.NotificationApi
import com.xjtu.toolbox.notification.NoticeSource
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.yellowpage.YellowPageSource
import com.xjtu.toolbox.yellowpage.mobileYellowPageApi
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout

// ── 要登录的 ──

/**
 * 学校消息。[silent] 为 false 时下拉刷新可以弹登录；进页自动拉的那次要传 true。
 * [online]：设备此刻有没有网，断网时的失败不记。
 * [requeryBooking]：收纳里有座位待办时，刷新后现查一次预约，签过到的马上消失。
 */
fun IosCampusSession.schoolInbox(silent: Boolean, online: () -> Boolean, requeryBooking: (suspend () -> Unit)? = null): InboxSource =
    accounts.schoolInbox(epoch, accountId, silent, online, requeryLibraryBooking = requeryBooking)

/** 空闲教室的三档：公开课表、实时占用、直接查教务。后两档用到时才登录。 */
fun IosCampusSession.emptyRooms(interactive: Boolean = true): EmptyRoomSource = AppEmptyRoomSource(
    timetable = iosPublicRooms,
    store = KeyValueRoomStore(),
    openLive = { campus.classroomChannel(interactive) },
    openJwxt = { campus.channel(LoginType.JWXT, interactive) },
)

// ── 公开的，没有登录信息 ──

/** 公开的当天教室课表，整个 App 共用一份，进出页面不重复下载。 */
val iosPublicRooms: EmptyRoomSource by lazy { publicRoomSource(IosPublicHttp.client, KeyValueRoomStore()) }

val iosBus: BusSource by lazy { BusApi(IosPublicHttp.client) }

fun iosYellowPages(cache: ScheduleCacheStore): YellowPageSource = mobileYellowPageApi(IosPublicHttp.client, cache)

/**
 * 学校各网站的通知。单独一个客户端：[IosPublicHttp] 会给每个请求加上自己的 UA，
 * 和通知请求自带的浏览器 UA 拼成两段，有的站点不认。
 */
internal val iosNoticeApi: NotificationApi by lazy {
    NotificationApi(KtorNoticePages(
        HttpClient(IosPublicHttp.client.engine) {
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                requestTimeoutMillis = 20_000
            }
        },
    ))
}

val iosNotices: NoticeSource by lazy { AppNoticeSource(iosNoticeApi) }
