package com.xjtu.toolbox.update

import com.xjtu.toolbox.main.shouldAutoCheckUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrBuildTest {
    private val shaA = "1a2b3c4" + "0".repeat(33)
    private val shaB = "b".repeat(40)
    private val local = PrBuild(1128, shaA, runNumber = 50)

    /** 与 pr_preview.py 写出的 latest.json 同结构。 */
    private fun json(
        schema: Int = 1,
        pr: Int = 1128,
        sha: String = shaB,
        run: Int = 51,
        url: String = "https://dl.dzhz.top/apk/pr/1128/51-bbbbbbb/dzhz-pr-1128-bbbbbbb.apk",
        sha256: String = "c".repeat(64),
    ) = """{"schema":$schema,"channel":"pr","prNumber":$pr,"headSha":"$sha","runNumber":$run,
        "apkUrl":"$url","sha256":"$sha256","size":123,"publishedAt":"2026-12-22T08:00:00Z"}"""

    private fun superseded(sha: String, run: Int) = local.isSupersededBy(local.parseManifest(json(sha = sha, run = run))!!)

    @Test
    fun onlyNewerBuildOfAnotherCommitIsAnUpdate() {
        assertTrue(superseded(shaB, 51))
        // 本机的包比清单新（手动装了还没发布的构建）：不引回旧包
        assertFalse(superseded(shaB, 49))
        // 同一提交重跑：不提示
        assertFalse(superseded(shaA, 50))
        assertFalse(superseded(shaA, 51))
    }

    @Test
    fun manifestOfAnotherPrOrWithInvalidFieldsIsRejected() {
        assertNotNull(local.parseManifest(json()))
        val invalid = listOf(
            json(pr = 1092), json(schema = 2), json(run = 0), json(sha = "bbbbbbb"),
            json(url = "http://dl.dzhz.top/a.apk"), json(sha256 = "short"), "<html></html>", "",
        )
        for (body in invalid) assertNull(body, local.parseManifest(body))
    }

    @Test
    fun updateInfoDescribesTheRemoteBuild() {
        val info = local.toUpdateInfo(local.parseManifest(json())!!)
        assertEquals("PR #1128-bbbbbbb", info.version)
        assertEquals("https://dl.dzhz.top/apk/pr/1128/51-bbbbbbb/dzhz-pr-1128-bbbbbbb.apk", info.downloadUrl)
        assertEquals("c".repeat(64), info.sha256)
        assertTrue(info.publishedAtMillis > 0)
    }

    @Test
    fun badgeTextAndPageFollowThePr() {
        assertEquals("PR #1128-1a2b3c4", local.label)
        assertEquals("https://github.com/xjtu-dzhz/dzhz/pull/1128", local.pageUrl)
    }

    @Test
    fun buildsWithoutPrMetadataAreNotPrBuilds() {
        assertNull(PrBuild.of(0, "", 0))
        assertNull(PrBuild.of(1128, "", 50))
        assertEquals(local, PrBuild.of(1128, shaA, 50))
    }

    @Test
    fun prBuildIgnoresDailyLimit() {
        val now = 10 * AppUpdater.AUTO_CHECK_INTERVAL_MS
        assertTrue(shouldAutoCheckUpdate(isPrBuild = true, lastCheckAt = now - 1, now = now))
        assertFalse(shouldAutoCheckUpdate(isPrBuild = false, lastCheckAt = now - 1, now = now))
        assertTrue(shouldAutoCheckUpdate(isPrBuild = false, lastCheckAt = 0, now = now))
    }
}
