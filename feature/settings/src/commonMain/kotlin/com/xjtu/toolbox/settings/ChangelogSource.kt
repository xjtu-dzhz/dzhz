package com.xjtu.toolbox.settings

import kotlinx.coroutines.CancellationException
import com.xjtu.toolbox.platform.readBundledText
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 折叠起来的一组改动，每条是 emoji 和正文。 */
data class ChangelogGroup(val title: String, val items: List<Pair<String, String>>)

/**
 * `content/changelog.json` 解析出的一条原始版本日志。
 *
 * 有 [groups] 的版本，[items] 是发版时挑出的重点，直接显示；全部改动在 [groups] 里，按组折叠。
 * 没有 [groups] 的（6.6.7 及以前）[items] 就是全部。
 *
 * [issues] 是发版时仍然存在的问题，每条写成一句用户看得懂的话，原样显示在「已知问题」下面；
 * 不写 issue 号，也不写这一版已经修好的。
 */
data class ParsedChangelogVersion(
    val version: String,
    val items: List<Pair<String, String>>,
    val issues: List<String> = emptyList(),
    val groups: List<ChangelogGroup> = emptyList(),
)

/**
 * 更新日志的唯一数据源是 `shared/model/src/commonMain/resources/content/changelog.json`
 * （CI 也解析同一份 JSON）。这里负责严格解析并统一转为设置页要的 [ChangelogEntry]。
 */
object ChangelogSource {

    /** 一条日志在设置页里的样子：条目前缀 emoji，「已知问题」前缀警示符。 */
    fun entry(
        version: String,
        items: List<Pair<String, String>>,
        issues: List<String>,
        groups: List<ChangelogGroup> = emptyList(),
    ): ChangelogEntry =
        ChangelogEntry(
            version = "v$version",
            items = items.map { (emoji, text) -> "$emoji $text" } +
                issues.map { SettingsStrings.current.changelogKnownIssue(it) },
            groups = groups,
        )

    /** 严格解析 `content/changelog.json`，保持文件里的顺序（最新在前）；结构不合法时抛异常。 */
    fun parseVersions(source: String): List<ParsedChangelogVersion> {
        val root = Json.parseToJsonElement(source)
        require(root is JsonArray) { "changelog.json 根节点必须是数组" } // l10n-ignore
        return root.mapIndexed { index, element ->
            require(element is JsonObject) { "changelog[$index] 必须是对象" } // l10n-ignore
            val version = requireString(element["version"], "changelog[$index].version")
            require(version.isNotBlank()) { "changelog[$index].version 不能为空" } // l10n-ignore

            val items = parseItems(element["items"], "changelog[$index].items")

            val groups = if (element.containsKey("groups")) {
                val rawGroups = element["groups"]
                require(rawGroups is JsonArray) { "changelog[$index].groups 必须是数组" } // l10n-ignore
                rawGroups.mapIndexed { groupIndex, groupEl ->
                    val name = "changelog[$index].groups[$groupIndex]"
                    require(groupEl is JsonObject) { "$name 必须是对象" } // l10n-ignore
                    ChangelogGroup(requireString(groupEl["title"], "$name.title"), parseItems(groupEl["items"], "$name.items"))
                }
            } else {
                emptyList()
            }

            val issues = if (element.containsKey("issues")) {
                val rawIssues = element["issues"]
                require(rawIssues is JsonArray) { "changelog[$index].issues 必须是数组" } // l10n-ignore
                rawIssues.mapIndexed { issueIndex, issueEl ->
                    requireString(issueEl, "changelog[$index].issues[$issueIndex]")
                }
            } else {
                emptyList()
            }

            ParsedChangelogVersion(version = version, items = items, issues = issues, groups = groups)
        }
    }

    private fun parseItems(element: JsonElement?, name: String): List<Pair<String, String>> {
        require(element is JsonArray) { "$name 必须是数组" } // l10n-ignore
        return element.mapIndexed { index, item ->
            require(item is JsonArray && item.size == 2) { "$name[$index] 必须是长度为 2 的 [emoji, text] 数组" } // l10n-ignore
            requireString(item[0], "$name[$index][0]") to requireString(item[1], "$name[$index][1]")
        }
    }

    private fun requireString(element: JsonElement?, name: String): String {
        require(element is JsonPrimitive && element.isString) { "$name 必须是字符串" } // l10n-ignore
        return element.content
    }

    /** 解析 `content/changelog.json` 的全文，保持文件里的顺序（最新在前）；认不出的文本得到空表。 */
    fun parse(source: String): List<ChangelogEntry> =
        runCatching { parseVersions(source) }
            .getOrDefault(emptyList())
            .map { entry(it.version, it.items, it.issues, it.groups) }
}

/** 读随包带上的更新日志；读不到或解析不出时为空表（设置页那一行就不画）。 */
suspend fun loadChangelog(): List<ChangelogEntry> = try {
    ChangelogSource.parse(readBundledText("changelog.json"))
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    emptyList()
}
