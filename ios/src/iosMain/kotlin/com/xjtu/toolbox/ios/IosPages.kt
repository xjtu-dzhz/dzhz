package com.xjtu.toolbox.ios

import androidx.compose.runtime.Composable
import com.xjtu.toolbox.nav.AppRoute

/**
 * 路由表。接进来的页要同时登记到 [IOS_OPENABLE_ROUTE_IDS]，其余一律落到「iOS 暂不支持」。
 * 每一页自己分演示与真实数据：先看 `context.demo`，再过 [IosSiteGate] 拿会话。
 */
@Composable
internal fun IosPage(context: IosPageContext, route: AppRoute) {
    when (route) {
        AppRoute.Main -> IosHomeScreen(context)
        AppRoute.Settings -> IosSettingsPage(context)
        AppRoute.Accounts -> IosAccountsPage(context)
        AppRoute.Agent -> IosAgentPage(context)

        // 教务
        AppRoute.Schedule -> IosSchedulePage(context)
        AppRoute.JwappScore -> IosScorePage(context)
        AppRoute.Transcript -> IosTranscriptPage(context)
        AppRoute.DegreeProgress -> IosDegreePage(context)
        AppRoute.SchoolCourse -> IosSchoolCoursePage(context)
        AppRoute.Judge -> IosJudgePage(context)
        AppRoute.Attendance -> IosAttendancePage(context)
        AppRoute.Iclassface -> IosIclassfacePage(context)
        AppRoute.SchoolCalendar -> IosSchoolCalendarPage(context)
        AppRoute.Fitness -> IosFitnessPage(context)
        AppRoute.Certificates -> IosCertificatesPage(context)

        // 校园生活
        AppRoute.CampusCard -> IosCampusCardPage(context)
        AppRoute.PaymentCode -> IosPaymentCodePage(context)
        AppRoute.Coupon -> IosCouponPage(context)
        AppRoute.Library -> IosLibraryPage(context)
        AppRoute.Venue -> IosVenuePage(context)
        AppRoute.EmptyRoom -> IosEmptyRoomPage(context)
        AppRoute.CampusBus -> IosBusPage(context)
        AppRoute.YellowPage -> IosYellowPagePage(context)
        AppRoute.Faculty -> IosFacultyPage(context)
        AppRoute.Notification -> IosNotificationPage(context)
        AppRoute.Inbox -> IosInboxPage(context)
        AppRoute.SsActivity -> IosSsActivityPage(context)

        // 学习资料
        is AppRoute.Lms -> IosLmsPage(context, route)
        AppRoute.Jiaocai, AppRoute.Jiaocai1 -> IosTextbookPage(context, route)
        is AppRoute.Jiaocai1Reader -> IosTextbookReaderPage(context, route)
        AppRoute.Zyxf -> IosZyxfPage(context)
        is AppRoute.DownloadManager -> IosDownloadsPage(context, route)

        // 网页
        is AppRoute.Browser -> IosBrowserPage(context, route)
        AppRoute.OfficialServices -> IosOfficialServicesPage(context)
        AppRoute.WebVpnConverter -> IosWebVpnPage(context)

        // 社区与其他
        AppRoute.Community -> IosCommunityPage(context, null)
        is AppRoute.CommunityPost -> IosCommunityPage(context, route.number)
        AppRoute.Feedback -> IosFeedbackPage(context)
        AppRoute.Match -> IosMatchPage(context)
        AppRoute.QrScan -> IosQrScanPage(context)
        AppRoute.Tips -> IosTipsPage(context)
        is AppRoute.NoticeDetail -> IosNoticeDetailPage(context, route)
        AppRoute.Games, AppRoute.Game2048, AppRoute.GameMerge, AppRoute.GameBlocks, AppRoute.GameHop,
        AppRoute.GameGomoku, AppRoute.GameGo, AppRoute.GameXiangqi -> IosGamePage(context, route)

        else -> IosUnsupportedScreen(route) { context.open(AppRoute.Main) }
    }
}
