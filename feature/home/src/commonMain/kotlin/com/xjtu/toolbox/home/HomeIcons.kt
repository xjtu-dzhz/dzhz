package com.xjtu.toolbox.home

import com.xjtu.toolbox.ui.skin.AppSkins
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EventSeat
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.ui.graphics.vector.ImageVector
import com.xjtu.toolbox.nav.AppRoute
import io.github.dzhz.ui.controls.SoftIcon
import io.github.dzhz.ui.controls.SoftIcons

/** 首页「哪个功能配哪个图标」的那张表（目录里没有图标字段）。 */
object HomeIcons {

    /** 主题画了这个功能就用主题的，没画到的用下面的默认图标。 */
    fun of(route: AppRoute): ImageVector =
        AppSkins.icon(route.id) ?: default(route).duo

    private fun default(route: AppRoute): SoftIcon = when (route) {
        AppRoute.Schedule -> SoftIcons.Calendar
        AppRoute.EmptyRoom -> SoftIcons.Door
        is AppRoute.Lms -> SoftIcons.School
        AppRoute.SchoolCourse -> SoftIcons.Checklist
        AppRoute.Attendance -> SoftIcons.ClipboardCheck
        AppRoute.Iclassface -> SoftIcons.Receipt
        AppRoute.JwappScore -> SoftIcons.Chart
        AppRoute.Judge -> SoftIcons.Comment
        AppRoute.SsActivity -> SoftIcons.Party
        AppRoute.TermReport -> SoftIcons.Spark
        AppRoute.Jiaocai -> SoftIcons.Book
        AppRoute.Jiaocai1 -> SoftIcons.Folder
        AppRoute.Library -> SoftIcons.Library
        AppRoute.Zyxf -> SoftIcons.Read
        AppRoute.Transcript -> SoftIcons.Medal
        AppRoute.Certificates -> SoftIcons.FileText
        AppRoute.StudentInfo -> SoftIcons.IdCard
        AppRoute.Notification -> SoftIcons.Bell
        AppRoute.SchoolMail -> SoftIcons.Mail
        AppRoute.Faculty -> SoftIcons.PersonSearch
        AppRoute.CampusCard -> SoftIcons.Card
        AppRoute.PaymentCode -> SoftIcons.QrCode
        AppRoute.Coupon -> SoftIcons.Meal
        AppRoute.SchoolCalendar -> SoftIcons.CalendarNote
        AppRoute.Venue -> SoftIcons.Ball
        AppRoute.Fitness -> SoftIcons.Run
        AppRoute.YellowPage -> SoftIcons.Phone
        AppRoute.CampusBus -> SoftIcons.Bus
        is AppRoute.CampusMap -> SoftIcons.Map
        AppRoute.DegreeProgress -> SoftIcons.Pie
        AppRoute.WebVpnConverter -> SoftIcons.Key
        AppServices.XJTU_LINKS -> SoftIcons.Compass
        AppRoute.SchoolLinks -> SoftIcons.Globe
        AppRoute.Agent -> SoftIcons.Robot
        AppRoute.Community -> SoftIcons.Chats
        AppRoute.Games -> SoftIcons.Gamepad
        AppRoute.Game2048 -> SoftIcons.Grid
        AppRoute.GameMerge -> SoftIcons.Layers
        AppRoute.GameBlocks -> SoftIcons.Widgets
        AppRoute.GameHop -> SoftIcons.Box
        AppRoute.GameGomoku -> SoftIcons.Dashboard
        AppRoute.GameGo -> SoftIcons.Dice
        AppRoute.GameXiangqi -> SoftIcons.Puzzle
        AppRoute.Match -> SoftIcons.People
        // 插件公开页：dex 插件是一个个页面，web 插件就是一个网址。
        // 插件不做图标（2026-11），所以这一类没有「按插件区分」的图标可用。
        is AppRoute.Plugin -> SoftIcons.Puzzle
        is AppRoute.PluginWeb -> SoftIcons.Globe
        else -> SoftIcons.Widgets
    }

    /**
     * 带插件声明的图标：[iconName] 是清单里的 `pages[].icon`（语义名，见 [semantic]），
     * 认不出来或没写就按路由取默认。
     */
    fun of(route: AppRoute, iconName: String): ImageVector = semantic(iconName) ?: of(route)

    /** 和 [of] 同一枚图标的 [SoftIcon]，卡片角上的双层图标用；图标来自主题或插件声明时没有。 */
    fun art(route: AppRoute, iconName: String): SoftIcon? =
        if (semantic(iconName) == null && AppSkins.icon(route.id) == null) default(route) else null

    /**
     * 插件图标白名单：语义名 → 宿主图标。
     *
     * 插件自己不打包图标（跨 classloader 传 vector 没意义），只能从这份表里挑一个名字。
     * **只增不减**：名字发出去就是承诺，删掉老插件会掉图标；加名字不用升 `PluginApi.VERSION`。
     */
    private val semanticIcons: Map<String, ImageVector> = mapOf(
        "calendar" to Icons.Outlined.CalendarMonth,
        "grade" to Icons.Outlined.School,
        "book" to Icons.Outlined.MenuBook,
        "card" to Icons.Outlined.CreditCard,
        "bell" to Icons.Outlined.Notifications,
        "school" to Icons.Outlined.AccountBalance,
        "exam" to Icons.Outlined.Assignment,
        "task" to Icons.Outlined.TaskAlt,
        "classroom" to Icons.Outlined.MeetingRoom,
        "seat" to Icons.Outlined.EventSeat,
        "canteen" to Icons.Outlined.Restaurant,
        "bus" to Icons.Outlined.DirectionsBus,
        "doc" to Icons.Outlined.Description,
        "download" to Icons.Outlined.Download,
        "upload" to Icons.Outlined.Upload,
        "user" to Icons.Outlined.Person,
        "time" to Icons.Outlined.Schedule,
        "star" to Icons.Outlined.Star,
        "warning" to Icons.Outlined.Warning,
        "check" to Icons.Outlined.Check,
        "refresh" to Icons.Outlined.Refresh,
        "sync" to Icons.Outlined.Sync,
        "search" to Icons.Outlined.Search,
        "filter" to Icons.Outlined.FilterList,
        "settings" to Icons.Outlined.Settings,
        "info" to Icons.Outlined.Info,
        "help" to Icons.Outlined.HelpOutline,
        "add" to Icons.Outlined.Add,
        "edit" to Icons.Outlined.Edit,
        "delete" to Icons.Outlined.Delete,
        "close" to Icons.Outlined.Close,
        "more" to Icons.Outlined.MoreVert,
        "share" to Icons.Outlined.Share,
        "copy" to Icons.Outlined.ContentCopy,
        "link" to Icons.Outlined.Link,
        "open" to Icons.Outlined.OpenInNew,
        "wifi" to Icons.Outlined.Wifi,
        "signal" to Icons.Outlined.SignalCellularAlt,
        "cloud" to Icons.Outlined.Cloud,
        "lock" to Icons.Outlined.Lock,
        "key" to Icons.Outlined.Key,
        "login" to Icons.Outlined.Login,
        "logout" to Icons.Outlined.Logout,
        "file" to Icons.Outlined.InsertDriveFile,
        "folder" to Icons.Outlined.Folder,
        "save" to Icons.Outlined.Save,
        "image" to Icons.Outlined.Image,
        "camera" to Icons.Outlined.PhotoCamera,
        "video" to Icons.Outlined.Videocam,
        "music" to Icons.Outlined.MusicNote,
        "timer" to Icons.Outlined.Timer,
        "history" to Icons.Outlined.History,
        "mail" to Icons.Outlined.Mail,
        "chat" to Icons.Outlined.Chat,
        "call" to Icons.Outlined.Call,
        "group" to Icons.Outlined.Group,
        "location" to Icons.Outlined.LocationOn,
        "map" to Icons.Outlined.Map,
        "money" to Icons.Outlined.AccountBalanceWallet,
        "pay" to Icons.Outlined.Payments,
        "chart" to Icons.Outlined.BarChart,
        "trend" to Icons.Outlined.TrendingUp,
        "error" to Icons.Outlined.ErrorOutline,
        "success" to Icons.Outlined.CheckCircle,
        "bug" to Icons.Outlined.BugReport,
        "tool" to Icons.Outlined.Build,
        "code" to Icons.Outlined.Code,
        "lightbulb" to Icons.Outlined.Lightbulb,
    )

    /** 语义名 → 图标；不认识返回 null（不是错误，不报警）。 */
    fun semantic(name: String): ImageVector? = semanticIcons[name]

    /** 分类卡的图标。 */
    fun category(category: ServiceCategory): ImageVector = when (category) {
        ServiceCategory.CLASS -> SoftIcons.School.duo
        ServiceCategory.STUDY -> SoftIcons.Chart.duo
        ServiceCategory.LIFE -> SoftIcons.Meal.duo
        ServiceCategory.TOOL -> SoftIcons.Robot.duo
        ServiceCategory.PLAY -> SoftIcons.Gamepad.duo
    }

    /** 分类借用的配色键（= 该分类里那个代表性功能的 [AppRoute.id]）。 */
    fun accentKey(category: ServiceCategory): String = when (category) {
        ServiceCategory.CLASS -> AppRoute.Schedule
        ServiceCategory.STUDY -> AppRoute.JwappScore
        ServiceCategory.LIFE -> AppRoute.CampusCard
        ServiceCategory.TOOL -> AppRoute.Agent
        ServiceCategory.PLAY -> AppRoute.Games
    }.id
}
