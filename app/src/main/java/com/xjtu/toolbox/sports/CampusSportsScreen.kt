package com.xjtu.toolbox.sports

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.fitness.*
import com.xjtu.toolbox.termreport.AndroidTermReportEnv
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 安卓的校园体育：页面在公共层，这里接上办理日志、入学年份和实时乐跑。 */
@Composable
fun CampusSportsScreen(
    source: CampusSportsSource,
    fitnessSource: FitnessSource,
    accountKey: String,
    onBack: () -> Unit,
    onScoreLoaded: (FitnessYear, FitnessScore) -> Unit,
    onOpenWeb: (String) -> Unit,
    loadTermStart: suspend (SportsTerm) -> kotlinx.datetime.LocalDate? = { null },
    runningAccountId: String = accountKey,
    runningWebSession: SiteSession? = null,
) {
    val context = LocalContext.current
    CampusSportsPages(
        source, fitnessSource, accountKey,
        writeStore = remember(runningAccountId) { SportsWriteStore.forAccount(context, runningAccountId) },
        onBack = onBack, onOpenWeb = onOpenWeb, onScoreLoaded = onScoreLoaded, loadTermStart = loadTermStart,
        enrollYear = { AndroidTermReportEnv(context).studentYears(AccountContext.activeAccountId)?.grade },
        liveRun = { onClose -> SportsRunWebScreen(runningWebSession, runningAccountId, onClose) },
    )
}

/** Publish a replacement only after writing and syncing it; failed clears leave the old file readable. */
internal class FileSportsWriteJournal(
    private val file: File,
    private val legacy: SharedPreferences? = null,
    private val replace: (File, File) -> Unit = { from, to ->
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    },
) : SportsWriteJournal() {
    override val coordinationKey: Any = file.canonicalPath
    override fun read(): String? = synchronized(lock) {
        if (file.exists()) file.readText() else legacy?.getString("pending", null)
    }

    override fun write(text: String) = synchronized(lock) {
        val parent = requireNotNull(file.parentFile)
        check(parent.isDirectory || parent.mkdirs()) { "无法创建办理状态目录" } // l10n-ignore
        val temp = File.createTempFile(file.name, ".tmp", parent)
        try {
            FileOutputStream(temp).use {
                it.write(text.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            replace(temp, file)
        } finally { temp.delete() }
    }

    companion object { private val lock = Any() }
}

internal fun SportsWriteStore.Companion.forAccount(context: Context, accountId: String): SportsWriteStore {
    val name = "sports_pending_write${AccountContext.suffixFor(accountId)}"
    return SportsWriteStore(FileSportsWriteJournal(
        File(context.filesDir, "$name.json"),
        context.getSharedPreferences(name, Context.MODE_PRIVATE),
    ))
}
