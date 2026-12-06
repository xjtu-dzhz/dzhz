package com.xjtu.toolbox.termreport

import android.content.Context
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.auth.ensureSite
import com.xjtu.toolbox.card.CampusCardSnapshot
import com.xjtu.toolbox.card.appCampusCardStore
import com.xjtu.toolbox.data.AppDatabase
import com.xjtu.toolbox.data.DataCache
import com.xjtu.toolbox.hello.MajorHistory
import com.xjtu.toolbox.home.HomeStat
import com.xjtu.toolbox.home.HomeStats
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.HeadlessSessions
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.util.CampusTimeZone
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import java.io.File
import kotlin.time.Instant

/** 学期总结在 Android 上的落点：DataCache、Room、后台会话与首页那份体测摘要。 */
class AndroidTermReportEnv(context: Context) : TermReportEnv {

    private val context = context.applicationContext

    override fun cache(account: String?): ScheduleCacheStore = DataCache(context, account)

    // filesDir：cacheDir 换包会清空，总结不能丢
    override fun reportsDir(account: String?): File = File(context.filesDir, "term_reports${AccountContext.suffixFor(account)}")

    override suspend fun customCourseCount(account: String?, termCode: String): Int =
        AppDatabase.getInstance(context).customCourseDao().getByTerm(account.orEmpty(), termCode).size

    override fun fitness(account: String?): HomeStat? = HomeStats.pushed(context, AppRoute.Fitness, account)

    override fun saveFitness(stat: HomeStat, account: String?) {
        HomeStats.push(context, AppRoute.Fitness, stat.value, stat.detail, account, stat.lines)
        HomeStats.markFetched(context, AppRoute.Fitness, account)
    }

    override fun installDate(): LocalDate? = installDate(context)

    override fun majorHistory(account: String?): List<TermMajorRecord> =
        MajorHistory.read(account).map { TermMajorRecord(it.at, it.profession, it.department) }

    override suspend fun cardSnapshot(account: String?): CampusCardSnapshot? = appCampusCardStore(context).load(account)

    override suspend fun site(type: LoginType): SiteSession? {
        // Report generation is user-initiated. Use the same foreground fitness session as the sports page.
        if (type == LoginType.FITNESS) {
            val manager = SessionManager.active ?: return null
            if (manager.credentials == null) return null
            return manager.ensureSite(type, userInitiated = true)
        }
        return HeadlessSessions.site(type)
    }

    override suspend fun manager(): SessionManager? = HeadlessSessions.manager()
}

/** 本机第一次装上的日期。 */
fun installDate(context: Context): LocalDate? = runCatching {
    val t = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
    Instant.fromEpochMilliseconds(t).toLocalDateTime(CampusTimeZone).date
}.getOrNull()
