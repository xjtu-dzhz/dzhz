package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.network.l10n.NetworkStrings

data class PluginHostEnvironment(
    val platform: String,
    val supportedRuntimes: Set<String>,
    val hostVersionCode: Int,
    val supportedCapabilities: Set<String>,
    val jsEnabledByChannel: Boolean = true,
)

sealed interface ArtifactSelectionResult {
    data class Selected(
        val artifact: MarketArtifact,
        val entry: MarketEntry,
        val degradedOptionalCapabilities: List<String>,
    ) : ArtifactSelectionResult

    data class Incompatible(
        val reasonCode: String,
        val message: String,
    ) : ArtifactSelectionResult
}

/** 按宿主平台、运行时、版本与能力筛选最匹配的插件产物。 */
object MarketArtifactSelector {
    private data class Candidate(
        val artifact: MarketArtifact,
        val exactPlatform: Boolean,
        val runtimeRank: Int,
        val degraded: List<String>,
    )

    private data class Failure(
        val exactPlatform: Boolean,
        val specificity: Int,
        val reasonCode: String,
        val message: String,
    )

    fun select(entry: MarketEntry, env: PluginHostEnvironment): ArtifactSelectionResult {
        val envPlatform = normalizePlatform(env.platform)
        val supportedRuntimes = env.supportedRuntimes.map(MarketIndexParser::normalizeRuntime).toSet()
        val eligible = mutableListOf<Candidate>()
        var bestFailure: Failure? = null

        fun recordFailure(exactPlatform: Boolean, specificity: Int, reasonCode: String, message: String) {
            val current = bestFailure
            if (current == null ||
                (exactPlatform && !current.exactPlatform) ||
                (exactPlatform == current.exactPlatform && specificity > current.specificity)
            ) {
                bestFailure = Failure(exactPlatform, specificity, reasonCode, message)
            }
        }

        for (artifact in entry.effectiveArtifacts()) {
            if (!artifact.download.startsWith("https://")) continue
            val artifactPlatform = normalizePlatform(artifact.platform)
            val isWildcard = artifactPlatform == "all" || artifactPlatform == "any"
            val exactPlatform = artifactPlatform == envPlatform
            if (!isWildcard && !exactPlatform) continue

            val runtime = MarketIndexParser.normalizeRuntime(artifact.runtime)
            if (runtime !in supportedRuntimes) continue

            if (runtime == "js-v1" && !env.jsEnabledByChannel) {
                recordFailure(
                    exactPlatform = exactPlatform,
                    specificity = 4,
                    reasonCode = "js_disabled_by_channel",
                    message = NetworkStrings.current.artifactSelectJsDisabledByChannel,
                )
                continue
            }

            val sha256 = MarketIndexParser.normalizeSha256(artifact.sha256)
            if (!MarketIndexParser.isValidSha256(sha256)) {
                recordFailure(
                    exactPlatform = exactPlatform,
                    specificity = 1,
                    reasonCode = "missing_sha256",
                    message = NetworkStrings.current.artifactSelectMissingSha256,
                )
                continue
            }

            if (artifact.minHostVersionCode > env.hostVersionCode) {
                recordFailure(
                    exactPlatform = exactPlatform,
                    specificity = 2,
                    reasonCode = "host_too_old",
                    message = NetworkStrings.current.artifactSelectHostTooOld(artifact.minHostVersionCode),
                )
                continue
            }

            val missingCaps = artifact.requiredCapabilities.filterNot { it in env.supportedCapabilities }
            if (missingCaps.isNotEmpty()) {
                recordFailure(
                    exactPlatform = exactPlatform,
                    specificity = 3,
                    reasonCode = "missing_capability",
                    message = NetworkStrings.current.artifactSelectMissingCapability(missingCaps.joinToString(", ")),
                )
                continue
            }

            val degraded = artifact.optionalCapabilities.filterNot { it in env.supportedCapabilities }
            eligible += Candidate(
                artifact = artifact.copy(runtime = runtime, sha256 = sha256),
                exactPlatform = exactPlatform,
                runtimeRank = runtimePriority(envPlatform, runtime),
                degraded = degraded,
            )
        }

        val chosen = eligible.minWithOrNull(
            compareBy<Candidate>(
                { if (it.exactPlatform) 0 else 1 },
                { it.runtimeRank },
                { it.degraded.size },
            ),
        )
        if (chosen != null) {
            return ArtifactSelectionResult.Selected(
                artifact = chosen.artifact,
                entry = entry,
                degradedOptionalCapabilities = chosen.degraded,
            )
        }

        val failure = bestFailure
        return if (failure != null) {
            ArtifactSelectionResult.Incompatible(failure.reasonCode, failure.message)
        } else {
            ArtifactSelectionResult.Incompatible(
                reasonCode = "no_compatible_artifact",
                message = NetworkStrings.current.artifactSelectNoCompatible(env.platform),
            )
        }
    }

    private fun normalizePlatform(raw: String): String = when (val value = raw.trim().lowercase()) {
        "ohos" -> "harmonyos"
        else -> value
    }

    private fun runtimePriority(envPlatform: String, runtime: String): Int =
        if (envPlatform == "android") {
            when (runtime) {
                "dex" -> 0
                "js-v1" -> 1
                "web-ui" -> 2
                "web" -> 3
                "declarative" -> 4
                else -> 5
            }
        } else {
            when (runtime) {
                "js-v1" -> 0
                "web-ui" -> 1
                "web" -> 2
                "declarative" -> 3
                "dex" -> 4
                else -> 5
            }
        }
}
