package com.xjtu.toolbox.termreport

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.xjtu.toolbox.account.KtorAccounts
import com.xjtu.toolbox.profile.StudentInfoCache
import com.xjtu.toolbox.schedule.KeyValueScheduleCacheStore
import com.xjtu.toolbox.hello.HelloProfile
import com.xjtu.toolbox.hello.StudentEnrollment
import com.xjtu.toolbox.profile.StudentFieldLevel
import com.xjtu.toolbox.profile.StudentInfoDoc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withTimeoutOrNull

/* 手账在 iOS、鸿蒙上的截图、分享和播放。数据和页面在 `:feature:termreport`。 */

data class ReportImageExport(
    val savedCount: Int,
    val failedPages: List<Int>,
    val namedAlbum: Boolean = true,
    val share: suspend (String) -> Unit,
)

interface ReportViewerSurface {
    val isAttached: Boolean
    val modern: Boolean?
    val supportsExport: Boolean get() = true

    @Composable
    fun Mount(html: String, annual: Boolean, modifier: Modifier, onLoad: () -> Unit)

    fun setRendererGoneListener(listener: (() -> Unit)?)

    fun openContents()

    fun setPrivate(value: Boolean, result: (Boolean) -> Unit)

    suspend fun shareCurrent(title: String)

    suspend fun exportAll(album: String, onProgress: (Int, Int) -> Unit): ReportImageExport
}

interface ReportFrameSurface {
    suspend fun pageCount(): Int
    suspend fun start()
    suspend fun parts(page: Int, overlap: Int): Int
    suspend fun show(page: Int, part: Int, overlap: Int): Boolean
    fun finish(all: Boolean)
}

object ReportExportFrames {
    const val BRAND_HEIGHT_DP = 64
    const val BRAND_LABEL = "岱宗盒子 · dzhz.top" // l10n-ignore — 导出水印

    fun brandedDocument(html: String): String = html.replaceFirst(
        "</head>",
        """
        <style>
        body.sharing::after{content:"$BRAND_LABEL";pointer-events:none;position:fixed;inset:auto 0 0;
        height:${BRAND_HEIGHT_DP}px;z-index:2147483647;box-sizing:border-box;padding:12px 0 0 30px;
        display:flex;align-items:center;justify-content:center;font:bold 13px sans-serif;letter-spacing:.06em;
        color:rgba(255,255,255,.9);background:linear-gradient(transparent,rgba(0,0,0,.6))}
        body.sharing::before{content:"";position:fixed;bottom:15px;left:calc(50% - 80px);z-index:2147483647;
        width:22px;height:22px;pointer-events:none;background:var(--report-app-icon) center/contain no-repeat}
        </style></head>
        """.trimIndent(),
    )

    private const val OVERLAP = BRAND_HEIGHT_DP + 8

    suspend fun <T> current(surface: ReportFrameSurface, capture: suspend () -> T): T {
        try {
            surface.start()
            delay(120)
            return capture()
        } finally {
            surface.finish(false)
        }
    }

    suspend fun all(
        surface: ReportFrameSurface,
        onProgress: (Int, Int) -> Unit,
        capture: suspend (page: Int, name: String) -> Boolean,
    ): List<Int> {
        val total = surface.pageCount()
        if (total <= 0) return emptyList()
        val failed = mutableListOf<Int>()
        try {
            surface.start()
            repeat(total) { page ->
                currentCoroutineContext().ensureActive()
                val parts = surface.parts(page, OVERLAP).coerceIn(1, 8)
                var ok = true
                repeat(parts) { part ->
                    if (!surface.show(page, part, OVERLAP)) {
                        ok = false
                    } else {
                        delay(320)
                        val number = (page + 1).toString().padStart(2, '0')
                        val name = if (parts == 1) "$number.png" else "$number-${part + 1}.png"
                        if (!capture(page + 1, name)) ok = false
                    }
                }
                if (!ok) failed += page + 1
                onProgress(page + 1, total)
            }
        } finally {
            surface.finish(true)
        }
        return failed
    }
}

interface MusicOutput {
    fun prepare(url: String, ready: () -> Unit, failed: () -> Unit)
    fun output(play: Boolean, volume: Float)
    fun release()
}

private val musicCdnRegex = Regex(
    """https?://(?:[a-z0-9-]+\.)*music\.126\.net(?::443)?/[^?#]+\.mp3(?:\?[^#]*)?""",
    RegexOption.IGNORE_CASE,
)

internal suspend fun reportSongLocation(id: Long, request: suspend (String) -> Pair<Int, String?>): String? {
    if (id != TERM_SONG_ID && id != YEAR_SONG_ID) return null
    val (code, url) = request("https://music.163.com/song/media/outer/url?id=$id.mp3")
    if (code !in listOf(301, 302, 303, 307, 308) || url == null ||
        url.any { it.isWhitespace() || it.isISOControl() || it == '\\' } || !musicCdnRegex.matches(url)
    ) return null
    return "https://" + url.substringAfter("://")
}

internal suspend fun playReportMusic(
    songId: Long,
    enabled: Flow<Boolean>,
    request: suspend (String) -> Pair<Int, String?>,
    create: () -> MusicOutput,
    state: (MusicState) -> Unit,
    failed: () -> Unit,
) {
    var current: MusicOutput? = null
    val error = MutableStateFlow(false)
    try {
        enabled.combine(error) { play, broken ->
            check(!broken)
            play
        }.distinctUntilChanged().collectLatest { play ->
            if (!play) {
                current?.output(false, 0f)
                state(MusicState.OFF)
                return@collectLatest
            }
            if (current == null) {
                state(MusicState.LOADING)
                val url = checkNotNull(withTimeoutOrNull(8_000) { reportSongLocation(songId, request) })
                currentCoroutineContext().ensureActive()
                val candidate = create()
                val ready = CompletableDeferred<Unit>()
                var rejected = false
                try {
                    candidate.prepare(url, { ready.complete(Unit) }, {
                        rejected = true
                        if (current === candidate) error.value = true
                        else ready.completeExceptionally(IllegalStateException("Audio unavailable"))
                    })
                    checkNotNull(withTimeoutOrNull(15_000) { ready.await() })
                    currentCoroutineContext().ensureActive()
                    check(!rejected)
                    current = candidate
                } finally {
                    if (current !== candidate) candidate.release()
                }
            }
            val player = checkNotNull(current)
            player.output(true, 0f)
            state(MusicState.PLAYING)
            for (step in 1..20) {
                delay(70)
                player.output(true, 0.6f * step / 20)
            }
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        failed()
    } finally {
        val last = current
        current = null
        last?.release()
        state(MusicState.OFF)
    }
}

fun cachedStudentYears(
    profile: HelloProfile?,
    isCurrent: () -> Boolean = { true },
    publicDoc: () -> StudentInfoDoc?,
): StudentYears? {
    if (!isCurrent()) return null
    val years = if (profile != null && profile.grade in 1990..2100 && profile.schoolingLen > 0) {
        StudentYears(profile.grade, profile.schoolingLen)
    } else {
        val fields = publicDoc()?.parts.orEmpty().filterNot { it.restricted }
            .flatMap { it.rows.flatten() }.filter { it.level == StudentFieldLevel.PUBLIC }
        fun num(caption: String) = fields.firstOrNull { caption in it.caption }?.value
            ?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() }
        val grade = num("年级")?.takeIf { it in 1990..2100 } ?: return null // l10n-ignore — 上游档案字段名
        val len = num("学制")?.takeIf { it in 1..10 } ?: return null // l10n-ignore — 上游档案字段名
        StudentYears(grade, len)
    }
    return years.takeIf { isCurrent() }
}

/** 年级和学制：先看长期存着的，再看个人资料，没有再看智慧社区档案里的公开字段。 */
internal fun KtorAccounts.studentYearsFor(epoch: Long, account: String): StudentYears? {
    if (account.isBlank() || !ownsSession(epoch, account)) return null
    StudentEnrollment.held(account)?.let { return StudentYears(it.year, it.schoolingYears) }
    return cachedStudentYears(profileFor(epoch, account)?.value, { ownsSession(epoch, account) }) {
        StudentInfoCache.cachedPublic(KeyValueScheduleCacheStore(StudentInfoCache.publicStore(account)))
    }
}
