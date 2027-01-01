package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.termreport.ReportFiles
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.hello.MajorHistoryStore
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.CampusTimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.io.encoding.Base64
import kotlin.time.Instant
import xjtutoolbox.shared.designsystem.generated.resources.Res

internal suspend fun loadReportLogo(): String? = try {
    val icon = Res.readBytes("drawable/app_icon")
    val mime = when (icon.firstOrNull()?.toInt()?.and(255)) {
        137 -> "image/png"
        '<'.code -> "image/svg+xml"
        else -> null
    }
    mime?.let { "data:$it;base64," + Base64.encode(icon) }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

internal suspend fun loadInstallDate(): LocalDate? = try {
    Host.call("reportInstalled", "").toLongOrNull()?.takeIf { it > 0 }
        ?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(CampusTimeZone).date }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

private const val TERM_REPORTS = "term_reports"
private const val YEAR_REPORTS = "year_reports"

private fun reportStore(prefix: String, account: String?) = keyValueStore(prefix + AccountContext.suffixFor(account))

internal fun clearReportArchives(account: String) {
    val cleanup = com.xjtu.toolbox.account.AccountCleanup()
    cleanup.step { reportStore(TERM_REPORTS, account).erasePartition() }
    cleanup.step { reportStore(YEAR_REPORTS, account).erasePartition() }
    cleanup.step { MajorHistoryStore.clear(account) }
    cleanup.finish()
}

/** 学期手账和年度手账各存一份，年度的放在 `year` 那一层。 */
internal fun phoneReportFiles(account: String): ReportFiles =
    PhoneReportFiles(reportStore(TERM_REPORTS, account)) { PhoneReportFiles(reportStore(YEAR_REPORTS, account)) { error("没有更下一层") } } // l10n-ignore

private class PhoneReportFiles(private val store: KeyValueStore, private val year: () -> ReportFiles) : ReportFiles {
    override fun read(name: String): String? = store.getString(name)
    override fun write(name: String, text: String) = store.putString(name, text)
    override fun delete(name: String) = store.remove(name)
    override fun names(): List<String> = store.keys().toList()
    override fun folder(name: String): ReportFiles = year()
}
