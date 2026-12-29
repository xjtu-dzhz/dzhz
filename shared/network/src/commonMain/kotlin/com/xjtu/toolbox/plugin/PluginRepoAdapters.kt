package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.network.l10n.NetworkStrings
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

data class RepoReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long = 0L,
)

data class RepoRelease(
    val tag: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val prerelease: Boolean,
    val draft: Boolean,
    val publishedAt: String = "",
    val assets: List<RepoReleaseAsset> = emptyList(),
)

data class DiscoveredRepoRelease(
    val target: RepoSubscriptionTarget,
    val entry: MarketEntry,
    val releaseTag: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val selection: ArtifactSelectionResult,
)

/** GitHub / Gitee / GitCode / GitLab Release 列表适配与发现逻辑。 */
object PluginRepoAdapters {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val VERSION_CODE_COMMENT_REGEX = Regex("<!--\\s*versionCode\\s*:\\s*(\\d+)\\s*-->")
    private val SHA256_SUMS_NAMES = setOf("sha256sums", "sha256sums.txt")

    fun releasesApiUrl(target: RepoSubscriptionTarget): String = when (target.forge) {
        RepoForge.GITHUB -> "https://api.github.com/repos/${target.projectPath}/releases?per_page=15"
        RepoForge.GITEE -> "https://gitee.com/api/v5/repos/${target.projectPath}/releases?per_page=15"
        RepoForge.GITCODE -> "https://api.gitcode.com/api/v5/repos/${target.projectPath}/releases?per_page=15"
        RepoForge.GITLAB ->
            "https://gitlab.com/api/v4/projects/${PluginRepoUrlParser.percentEncodePath(target.projectPath)}/releases?per_page=15"
    }

    fun parseReleases(forge: RepoForge, jsonText: String): List<RepoRelease> {
        val array = runCatching { json.parseToJsonElement(jsonText) as? JsonArray }.getOrNull()
            ?: throw IOException(NetworkStrings.current.repoReleaseInvalidJson)
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            when (forge) {
                RepoForge.GITLAB -> parseGitLabRelease(obj)
                RepoForge.GITHUB, RepoForge.GITEE, RepoForge.GITCODE -> parseStandardRelease(obj)
            }
        }
    }

    suspend fun discoverLatest(
        target: RepoSubscriptionTarget,
        trackBeta: Boolean,
        env: PluginHostEnvironment,
        fetchJson: suspend (url: String, accept: String) -> String,
    ): DiscoveredRepoRelease {
        val rawReleases = fetchJson(releasesApiUrl(target), "application/json")
        val releases = parseReleases(target.forge, rawReleases)
        val nonDraft = releases.filterNot { it.draft }
        if (nonDraft.isEmpty()) {
            throw IOException(NetworkStrings.current.repoReleaseNoneAvailable)
        }

        val channelFiltered = if (trackBeta) {
            nonDraft
        } else {
            nonDraft.filterNot { it.prerelease || PluginSemVer.isPrereleaseTag(it.tag) }
        }
        if (channelFiltered.isEmpty()) {
            val channelLabel = if (trackBeta) {
                NetworkStrings.current.repoChannelBeta
            } else {
                NetworkStrings.current.repoChannelStable
            }
            throw IOException(NetworkStrings.current.repoReleaseNoMatchingChannel(channelLabel))
        }

        val sorted = channelFiltered.sortedWith { a, b ->
            PluginSemVer.compare(b.tag, a.tag).takeIf { it != 0 }
                ?: b.publishedAt.compareTo(a.publishedAt)
        }

        for (release in sorted) {
            val manifestAsset = release.assets.firstOrNull { PluginReleaseManifestParser.isManifestAssetName(it.name) }
            if (manifestAsset != null) {
                val manifestText = fetchJson(manifestAsset.downloadUrl, "application/json")
                val manifest = PluginReleaseManifestParser.parse(manifestText)
                if (!trackBeta && manifest.channel == "beta") {
                    continue
                }
                val baseEntry = manifest.toMarketEntry()
                val resolvedNotes = baseEntry.notes.ifBlank { release.body.take(2000) }
                val resolvedUrl = release.htmlUrl.ifBlank { target.canonicalUrl }
                val entry = baseEntry.copy(
                    notes = resolvedNotes,
                    notesUrl = baseEntry.notesUrl.ifBlank { release.htmlUrl },
                    projectUrl = baseEntry.projectUrl.ifBlank { target.canonicalUrl },
                )
                val selection = MarketArtifactSelector.select(entry, env)
                return DiscoveredRepoRelease(
                    target = target,
                    entry = entry,
                    releaseTag = release.tag,
                    releaseNotes = resolvedNotes,
                    releaseUrl = resolvedUrl,
                    selection = selection,
                )
            }

            return discoverFromAssetsFallback(target, release, env, fetchJson)
        }

        throw IOException(
            NetworkStrings.current.repoReleaseNoMatchingChannel(NetworkStrings.current.repoChannelStable),
        )
    }

    private suspend fun discoverFromAssetsFallback(
        target: RepoSubscriptionTarget,
        release: RepoRelease,
        env: PluginHostEnvironment,
        fetchJson: suspend (url: String, accept: String) -> String,
    ): DiscoveredRepoRelease {
        val zipAssets = release.assets.filter { it.name.endsWith(".zip", ignoreCase = true) }
        if (zipAssets.isEmpty()) {
            throw IOException(NetworkStrings.current.repoReleaseNoZipAsset)
        }

        val sumsMap = collectSha256Sums(release, fetchJson)
        val artifacts = zipAssets.mapNotNull { zip ->
            val sha256 = resolveZipChecksum(zip, release, sumsMap, fetchJson)
            if (sha256 == null || !MarketIndexParser.isValidSha256(sha256)) return@mapNotNull null
            val (platform, runtime) = inferPlatformAndRuntime(zip.name)
            MarketArtifact(
                platform = platform,
                runtime = runtime,
                download = zip.downloadUrl,
                sha256 = sha256,
                size = zip.size,
            )
        }

        if (artifacts.isEmpty()) {
            throw IOException(NetworkStrings.current.repoReleaseNoChecksum)
        }

        val entry = buildFallbackEntry(target, release, artifacts)
        val resolvedNotes = release.body.take(2000)
        val resolvedUrl = release.htmlUrl.ifBlank { target.canonicalUrl }
        val selection = MarketArtifactSelector.select(entry, env)
        return DiscoveredRepoRelease(
            target = target,
            entry = entry,
            releaseTag = release.tag,
            releaseNotes = resolvedNotes,
            releaseUrl = resolvedUrl,
            selection = selection,
        )
    }

    private suspend fun collectSha256Sums(
        release: RepoRelease,
        fetchJson: suspend (url: String, accept: String) -> String,
    ): Map<String, String> {
        val sumsMap = linkedMapOf<String, String>()
        val sumsAssets = release.assets.filter { it.name.lowercase() in SHA256_SUMS_NAMES }
        for (sumsAsset in sumsAssets) {
            val text = fetchJson(sumsAsset.downloadUrl, "text/plain")
            mergeSha256Entries(sumsMap, parseSha256Sums(text))
        }
        return sumsMap
    }

    private fun mergeSha256Entries(sumsMap: MutableMap<String, String>, parsed: Map<String, String>) {
        for ((file, hex) in parsed) {
            if (file.isEmpty()) continue
            sumsMap[file] = hex
            val lower = file.lowercase()
            if (lower !in sumsMap) sumsMap[lower] = hex
        }
    }

    private suspend fun resolveZipChecksum(
        zip: RepoReleaseAsset,
        release: RepoRelease,
        sumsMap: Map<String, String>,
        fetchJson: suspend (url: String, accept: String) -> String,
    ): String? {
        val fromSums = sumsMap[zip.name] ?: sumsMap[zip.name.lowercase()]
        if (fromSums != null) return fromSums
        val sidecar = release.assets.firstOrNull {
            it.name.equals("${zip.name}.sha256", ignoreCase = true)
        } ?: return null
        val sidecarText = fetchJson(sidecar.downloadUrl, "text/plain")
        val parsed = parseSha256Sums(sidecarText)
        return parsed[zip.name] ?: parsed[zip.name.lowercase()] ?: parsed[""]
    }

    private fun buildFallbackEntry(
        target: RepoSubscriptionTarget,
        release: RepoRelease,
        artifacts: List<MarketArtifact>,
    ): MarketEntry {
        val version = release.tag.trim().let { if (it.startsWith("v", ignoreCase = true)) it.substring(1) else it }
        val commentVersionCode = VERSION_CODE_COMMENT_REGEX.find(release.body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val versionCode = commentVersionCode?.takeIf { it > 0 } ?: PluginSemVer.syntheticVersionCode(version)
        val entryType = artifacts.first().runtime
        val syntheticId = "repo.${target.forge.name.lowercase()}.${target.projectPath.lowercase().replace('/', '.')}"
        val isBeta = release.prerelease || PluginSemVer.isPrereleaseTag(release.tag)
        return MarketEntry(
            id = syntheticId,
            name = target.projectPath.substringAfterLast('/'),
            summary = release.name.takeIf { it.isNotBlank() && it != release.tag }.orEmpty(),
            isWeb = entryType == "web",
            isWebUi = entryType == "web-ui",
            version = version,
            author = target.projectPath.substringBefore('/'),
            versionCode = versionCode,
            projectUrl = target.canonicalUrl,
            notes = release.body.take(2000),
            notesUrl = release.htmlUrl,
            rawType = entryType,
            channel = if (isBeta) "beta" else "stable",
            artifacts = artifacts,
        )
    }

    private fun inferPlatformAndRuntime(fileName: String): Pair<String, String> {
        val base = fileName.removeSuffix(".zip").removeSuffix(".ZIP").lowercase()
        val tokens = base.split('-', '_', '.').filter { it.isNotEmpty() }
        return when {
            "js" in tokens && "v1" in tokens -> "all" to "js-v1"
            "js-v1" in base || "jsv1" in tokens || "js" in tokens -> "all" to "js-v1"
            "web-ui" in base || "webui" in tokens -> "all" to "web-ui"
            "web" in tokens -> "all" to "web"
            "declarative" in tokens -> "all" to "declarative"
            else -> "android" to "dex"
        }
    }

    private fun parseStandardRelease(obj: JsonObject): RepoRelease? {
        val tag = obj.str("tag_name")
        if (tag.isBlank()) return null
        val assets = (obj["assets"] as? JsonArray)?.mapNotNull { item ->
            val assetObj = item as? JsonObject ?: return@mapNotNull null
            val name = assetObj.str("name")
            val url = assetObj.str("browser_download_url")
            if (name.isBlank() || !url.startsWith("https://")) return@mapNotNull null
            RepoReleaseAsset(
                name = name,
                downloadUrl = url,
                size = (assetObj["size"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0L } ?: 0L,
            )
        }.orEmpty()
        return RepoRelease(
            tag = tag,
            name = obj.str("name").ifBlank { tag },
            body = obj.str("body"),
            htmlUrl = obj.str("html_url").takeIf { it.startsWith("https://") }.orEmpty(),
            prerelease = obj.bool("prerelease"),
            draft = obj.bool("draft"),
            publishedAt = obj.str("published_at").ifBlank { obj.str("created_at") },
            assets = assets,
        )
    }

    private fun parseGitLabRelease(obj: JsonObject): RepoRelease? {
        val tag = obj.str("tag_name")
        if (tag.isBlank()) return null
        val links = ((obj["assets"] as? JsonObject)?.get("links") as? JsonArray)?.mapNotNull { item ->
            val linkObj = item as? JsonObject ?: return@mapNotNull null
            val url = linkObj.str("direct_asset_url").ifBlank { linkObj.str("url") }
            if (!url.startsWith("https://")) return@mapNotNull null
            val name = linkObj.str("name").ifBlank {
                url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            }
            if (name.isBlank()) return@mapNotNull null
            RepoReleaseAsset(
                name = name,
                downloadUrl = url,
                size = (linkObj["size"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0L } ?: 0L,
            )
        }.orEmpty()
        val selfLink = (obj["_links"] as? JsonObject)?.str("self").orEmpty()
            .takeIf { it.startsWith("https://") }.orEmpty()
        return RepoRelease(
            tag = tag,
            name = obj.str("name").ifBlank { tag },
            body = obj.str("description"),
            htmlUrl = selfLink,
            prerelease = obj.bool("upcoming_release"),
            draft = false,
            publishedAt = obj.str("released_at").ifBlank { obj.str("created_at") },
            assets = links,
        )
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
}
