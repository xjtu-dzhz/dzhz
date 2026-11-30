package com.xjtu.toolbox.update

import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
class AppUpdaterPickReleaseTest {

    private fun buildReleaseJson(
        tagName: String,
        name: String? = null,
        body: String = "",
        prerelease: Boolean = false,
        draft: Boolean = false,
        hasApk: Boolean = true,
        publishedAt: String? = null,
    ): JsonObject = buildJsonObject {
        put("tag_name", tagName)
        if (name != null) put("name", name)
        put("body", body)
        put("prerelease", prerelease)
        put("draft", draft)
        if (publishedAt != null) put("published_at", publishedAt)
        put("html_url", "https://github.com/releases/$tagName")
        putJsonArray("assets") {
            if (hasApk) addJsonObject {
                put("name", "app-preview.apk")
                put("browser_download_url", "https://github.com/download/$tagName/app.apk")
            }
        }
    }

    @Test
    fun pickRelease_previewDisabled_onlyReturnsFormal() {
        val releases = buildJsonArray {
            add(buildReleaseJson(tagName = "v4.9.7", name = "v4.9.7", prerelease = false))
            add(buildReleaseJson(tagName = "dev-1", name = "4.9.8-dev.1", prerelease = true))
        }

        val result = AppUpdater.pickRelease(
            releases = releases,
            currentVersion = "4.9.6",
            includePreview = false,
        )

        assertNotNull(result)
        assertEquals("4.9.7", result!!.version)
        assertFalse(result.isPreview)
    }

    @Test
    fun pickRelease_previewEnabled_returnsPreviewIfGreater() {
        val releases = buildJsonArray {
            add(buildReleaseJson(tagName = "v4.9.7", name = "v4.9.7", prerelease = false))
            add(buildReleaseJson(tagName = "v4.9.8-beta.1", name = "4.9.8-beta.1", prerelease = true))
        }

        val result = AppUpdater.pickRelease(
            releases = releases,
            currentVersion = "4.9.7",
            includePreview = true,
        )

        assertNotNull(result)
        assertEquals("4.9.8-beta.1", result!!.version)
        assertTrue(result.isPreview)
    }

    @Test
    fun pickRelease_betaTrackSkipsDev_devTrackIncludesDev() {
        val releases = buildJsonArray {
            add(buildReleaseJson(tagName = "v6.3.0", name = "v6.3.0", prerelease = false))
            add(buildReleaseJson(tagName = "v6.3.1-dev.3", name = "6.3.1-dev.3", prerelease = true))
        }

        // stable 只看正式版
        val stablePick = AppUpdater.pickRelease(releases, "6.3.0", UpdateTrack.STABLE)
        assertEquals("6.3.0", stablePick!!.version)

        // beta 不接收 dev，回落到 6.3.0
        val betaPick = AppUpdater.pickRelease(releases, "6.3.0", UpdateTrack.BETA)
        assertEquals("6.3.0", betaPick!!.version)

        // dev 能收到 6.3.1-dev.3
        val devPick = AppUpdater.pickRelease(releases, "6.3.0", UpdateTrack.DEV)
        assertEquals("6.3.1-dev.3", devPick!!.version)
        assertTrue(devPick.isPreview)

        // 同基号下 beta 高于 dev：同时有 6.3.1-dev.5 和 6.3.1-beta.1 时，dev 轨道也能平滑升到 beta.1
        val mixed = buildJsonArray {
            add(buildReleaseJson(tagName = "v6.3.1-dev.5", name = "6.3.1-dev.5", prerelease = true))
            add(buildReleaseJson(tagName = "v6.3.1-beta.1", name = "6.3.1-beta.1", prerelease = true))
        }
        val devToBeta = AppUpdater.pickRelease(mixed, "6.3.1-dev.5", UpdateTrack.DEV)
        assertEquals("6.3.1-beta.1", devToBeta!!.version)
        assertTrue(AppUpdater.isNewerUpdate("6.3.1-dev.5", devToBeta))
    }

    @Test
    fun pickRelease_previewEnabled_ignoresLegacyRolloutField() {
        // 旧 Release 说明里可能还留着 rollout: 0；新客户端不再按它分桶，开启预览就必须能收到。
        val releases = buildJsonArray {
            add(buildReleaseJson(tagName = "v4.9.8-beta.1", name = "4.9.8-beta.1", prerelease = true, body = "rollout: 0"))
        }

        val result = AppUpdater.pickRelease(
            releases = releases,
            currentVersion = "4.9.7",
            includePreview = true,
        )

        assertNotNull(result)
        assertEquals("4.9.8-beta.1", result!!.version)
    }

    @Test
    fun sameBaseStableBeatsPreviewEvenIfPreviewPublishedLater() {
        val stable = buildReleaseJson("v6.3.0", publishedAt = "2026-11-30T12:27:30Z")
        val preview = buildReleaseJson("6.3.0-beta.4", "6.3.0-beta.4", prerelease = true, publishedAt = "2026-11-30T12:28:43Z")
        for (ordered in listOf(listOf(stable, preview), listOf(preview, stable))) {
            val picked = AppUpdater.pickRelease(kotlinx.serialization.json.JsonArray(ordered), "6.3.0-beta.4", includePreview = true)!!
            assertEquals("6.3.0", picked.version)
            assertFalse(picked.isPreview)
            assertTrue(AppUpdater.isNewerUpdate("6.3.0-beta.4", picked))
            assertFalse(AppUpdater.isNewerUpdate("6.3.0", picked))
            assertFalse(AppUpdater.isNewerUpdate("6.3.1-beta.1", picked))
        }
        val previewInfo = AppUpdateInfo(
            version = "6.3.0-beta.4",
            notes = "",
            downloadUrl = "https://example.com/beta.apk",
            releaseUrl = "https://example.com/beta",
            isPreview = true,
        )
        assertFalse(AppUpdater.isNewerUpdate("6.3.0", previewInfo))
    }

    @Test
    fun pickRelease_skipsDraftAndMissingApkAndMissingName() {
        val releases = buildJsonArray {
            // Draft formal
            add(buildReleaseJson(tagName = "v4.9.9", draft = true))
            // Preview missing apk
            add(buildReleaseJson(tagName = "dev-2", name = "4.9.9-dev.2", prerelease = true, hasApk = false))
            // Preview missing name
            add(buildReleaseJson(tagName = "dev-3", name = null, prerelease = true))
            // Formal valid
            add(buildReleaseJson(tagName = "v4.9.7", name = "v4.9.7", prerelease = false))
        }

        val result = AppUpdater.pickRelease(
            releases = releases,
            currentVersion = "4.9.6",
            includePreview = true,
        )

        assertNotNull(result)
        assertEquals("4.9.7", result!!.version)
    }

    private fun validManifestJson(): String = """
        {
          "schema": 1,
          "channel": "stable",
          "versionName": "5.2.2",
          "versionCode": 92,
          "apkUrl": "https://dzhz.zyxf.top/xjtu-toolbox/apk/5.2.2/app-release.apk",
          "mirrors": ["https://github.com/xjtu-dzhz/dzhz/releases/download/v5.2.2/app-release.apk"],
          "sha256": "${"a".repeat(64)}",
          "size": 6712345,
          "notes": "## test",
          "releaseUrl": "https://github.com/xjtu-dzhz/dzhz/releases/tag/v5.2.2",
          "publishedAt": "2026-10-23T12:00:00Z"
        }
    """.trimIndent()

    @Test
    fun manifestParses() {
        val manifest = AppUpdater.parseManifest(validManifestJson())
        assertNotNull(manifest)
        assertEquals("5.2.2", manifest!!.versionName)
        assertEquals(92, manifest.versionCode)
        assertEquals(1, manifest.mirrors.size)
    }

    @Test
    fun manifestIgnoresLegacyRolloutField() {
        // 旧清单仍带 rollout: 0；新客户端不再解析这个字段，不能因此拒绝清单。
        val manifest = AppUpdater.parseManifest(
            validManifestJson().replace("\"publishedAt\"", "\"rollout\": 0,\n          \"publishedAt\"")
        )
        assertNotNull(manifest)
        assertEquals("5.2.2", manifest!!.versionName)
    }

    @Test
    fun manifestRejectsBadShaAndHttpUrl() {
        val valid = validManifestJson()
        assertNotNull(AppUpdater.parseManifest(valid))
        assertNull(AppUpdater.parseManifest(valid.replace("a".repeat(64), "short")))
        assertNull(
            AppUpdater.parseManifest(
                valid.replace("https://dzhz.zyxf.top", "http://dzhz.zyxf.top")
            )
        )
    }

    @Test
    fun newestManifestPrefersStableOverSameBasePreviewEvenIfPublishedEarlier() {
        val stable = UpdateManifest(
            schema = 1,
            channel = "stable",
            versionName = "6.3.0",
            apkUrl = "https://example.com/app.apk",
            sha256 = "a".repeat(64),
            publishedAt = "2026-11-30T12:27:30Z",
        )
        val preview = stable.copy(
            channel = "preview",
            versionName = "6.3.0-beta.4",
            publishedAt = "2026-11-30T12:28:43Z",
        )
        val nextPreview = stable.copy(
            channel = "preview",
            versionName = "6.3.1-beta.1",
            publishedAt = "2026-12-01T08:00:00Z",
        )

        assertEquals("6.3.0", AppUpdater.pickNewestManifest(stable, preview)!!.versionName)
        assertEquals("6.3.0", AppUpdater.pickNewestManifest(preview, stable)!!.versionName)
        assertEquals("6.3.1-beta.1", AppUpdater.pickNewestManifest(stable, nextPreview)!!.versionName)
        assertEquals("6.3.0", AppUpdater.pickNewestManifest(stable, null)!!.versionName)
    }

    @Test
    fun channelLabelAndNormalization() {
        assertEquals("Cloudflare", AppUpdater.channelLabel(AppUpdater.CHANNEL_CLOUDFLARE))
        assertEquals("GitHub", AppUpdater.channelLabel(AppUpdater.CHANNEL_GITHUB))
        for (value in listOf(null, "", "aliyun", "oss", "stable", "gitee", "r2", "Cloudflare")) {
            assertEquals(AppUpdater.CHANNEL_CLOUDFLARE, AppUpdater.normalizeChannel(value))
        }
        assertEquals(AppUpdater.CHANNEL_GITHUB, AppUpdater.normalizeChannel("github_latest"))
        assertEquals(AppUpdater.channelKeys.size, AppUpdater.channelLabels.size)
    }
}
