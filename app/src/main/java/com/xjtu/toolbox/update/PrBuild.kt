package com.xjtu.toolbox.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.xjtu.toolbox.BuildConfig
import com.xjtu.toolbox.util.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString

/**
 * PR 测试包的身份（#1128、#1092），构建时由 PR Gate 写入。
 * 这种包只认本 PR 的最新构建，不看下载线路和版本类型设置。
 */
data class PrBuild(val number: Int, val headSha: String, val runNumber: Int) {
    private val shortSha: String get() = headSha.take(7)

    /** 版本角标的文字，如 `PR #1128-1a2b3c4`。 */
    val label: String get() = "PR #$number-$shortSha"
    val pageUrl: String get() = "https://github.com/xjtu-dzhz/dzhz/pull/$number"
    internal val manifestUrl: String get() = "${AppUpdater.R2_BASE_URL}/apk/pr/$number/latest.json"

    /**
     * 清单里的构建是否该替换本机这个包：提交不同，且构建序号更大。
     * 只比提交不够：手动装了刚构建好、还没发布到清单的包时，会被引回上一个构建。
     * 强制推送回旧提交也算新构建；同一提交重跑不算。
     */
    internal fun isSupersededBy(manifest: PrBuildManifest): Boolean =
        manifest.headSha != headSha && manifest.runNumber > runNumber

    /** 解析并校验 `latest.json`；不是本 PR 的清单按无效处理。 */
    internal fun parseManifest(body: String): PrBuildManifest? = runCatching {
        AppJson.decodeFromString<PrBuildManifest>(body).also {
            require(it.schema == 1 && it.prNumber == number && it.runNumber > 0)
            require(it.headSha.matches(HEAD_SHA))
            require(it.apkUrl.startsWith("https://"))
            require(it.sha256.matches(SHA256))
        }
    }.getOrNull()

    internal fun toUpdateInfo(manifest: PrBuildManifest): AppUpdateInfo = AppUpdateInfo(
        version = copy(headSha = manifest.headSha).label,
        notes = "",
        downloadUrl = manifest.apkUrl,
        releaseUrl = pageUrl,
        isPreview = true,
        sha256 = manifest.sha256,
        publishedAtMillis = runCatching { java.time.Instant.parse(manifest.publishedAt).toEpochMilli() }.getOrDefault(0),
        prNumber = number,
    )

    /** 用系统浏览器（或 GitHub 应用）打开 PR 页面。 */
    fun openPage(context: Context) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { com.xjtu.toolbox.platform.showBriefMessage("没有可以打开网页的应用") }
    }

    companion object {
        private val HEAD_SHA = Regex("[0-9a-f]{40}")
        private val SHA256 = Regex("[0-9a-f]{64}")

        /** 本机这个包的 PR 身份；正式版、测试版、开发版和本地构建为 null。 */
        val current: PrBuild? = of(BuildConfig.PR_NUMBER, BuildConfig.PR_HEAD_SHA, BuildConfig.PR_RUN_NUMBER)

        internal fun of(number: Int, headSha: String, runNumber: Int): PrBuild? =
            if (number > 0 && headSha.matches(HEAD_SHA)) PrBuild(number, headSha, runNumber) else null
    }
}

/** R2 上 `apk/pr/<编号>/latest.json` 的结构，由 `.github/scripts/pr_preview.py` 写入。 */
@Serializable
internal data class PrBuildManifest(
    val schema: Int = 0,
    val prNumber: Int = 0,
    val headSha: String = "",
    val runNumber: Int = 0,
    val apkUrl: String = "",
    val sha256: String = "",
    val publishedAt: String = "",
)
