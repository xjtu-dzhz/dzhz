package com.xjtu.toolbox.settings

/**
 * 更新日志的唯一数据源是 `:app` 的 `AppChangelog.kt`（CI 也按固定文本格式解析它）。
 * 这里把设置页要的 [ChangelogEntry] 从两种来源统一造出来：`:app` 直接拿结构化数据，
 * 桌面把那份源文件当资源带上，用同一套格式解析。
 */
object ChangelogSource {

    /** 一条日志在设置页里的样子：条目前缀 emoji，「已知问题」前缀警示符。 */
    fun entry(version: String, items: List<Pair<String, String>>, issues: List<String>): ChangelogEntry =
        ChangelogEntry(
            version = "v$version",
            items = items.map { (emoji, text) -> "$emoji $text" } + issues.map { "⚠️ 已知问题：$it" },
        )

    private val VERSION_HEAD = Regex("\"(\\d[^\"]*)\"\\s*to\\s*VersionChangelog\\(")
    private val PAIR = Regex("\"([^\"]+)\"\\s*to\\s*\"([^\"]+)\"")
    private val STRING = Regex("\"([^\"]+)\"")

    /** 解析 `AppChangelog.kt` 的全文，保持文件里的顺序（最新在前）；认不出的文本得到空表。 */
    fun parse(source: String): List<ChangelogEntry> {
        val heads = VERSION_HEAD.findAll(source).toList()
        return heads.mapIndexed { i, head ->
            val block = source.substring(head.range.last, heads.getOrNull(i + 1)?.range?.first ?: source.length)
            val issuesAt = block.indexOf("issues")
            val itemsPart = if (issuesAt >= 0) block.substring(0, issuesAt) else block
            val issuesPart = if (issuesAt >= 0) block.substring(issuesAt) else ""
            entry(
                version = head.groupValues[1],
                items = PAIR.findAll(itemsPart).map { it.groupValues[1] to it.groupValues[2] }.toList(),
                issues = STRING.findAll(issuesPart.substringAfter("listOf(", "")).map { it.groupValues[1] }.toList(),
            )
        }
    }
}
