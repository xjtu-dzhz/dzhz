package com.xjtu.toolbox.agent

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object AgentArticleLink {
    private val links = Regex("https?://[^\\s<>\\\"'\\u0000-\\u0020]+", RegexOption.IGNORE_CASE)

    /**
     * 不带协议的链接候选（#1056 审查：选中文字里只有 `mp.weixin.qq.com/s/abc` 这种不带 `https://` 的链接时，
     * 点「小岱」也要能按「读这篇文章」准备草稿）。匹配「主机名以点分隔 + 可选端口 + 可选后缀」的 ASCII 片段：
     * 后缀可以直接以 `/`、`?` 或 `#` 开头（`example.com?article=123#section` 这种没写 `/` 的查询串 / 锚点不能丢）。
     * 前后不能贴着字母数字、`@`、`/`：`@` 挡在两侧，`help.org@xjtu.edu.cn` 这种邮箱的本地部分（`help.org`）与域名
     * （`xjtu.edu.cn`）都不会被当成链接。
     */
    private val bareLinks = Regex(
        """(?<![A-Za-z0-9_.@/:-])([A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+(?::\d{1,5})?(?:/[^\s<>"'，。；！？、）】》」』]*|[?#][^\s<>"'，。；！？、）】》」』]+)?)(?![A-Za-z0-9_@])""",
    )

    /** 常见的网页顶级域 / 国别域；只用来裁决**有歧义的裸名**（没有 `www.`、端口、路径/查询/锚点）——排除 `README.md`、`main.py`、`report.pdf` 这类文件名。 */
    private val webTlds = setOf(
        "com", "cn", "org", "net", "edu", "gov", "io", "cc", "me", "tv", "co", "info", "top", "xyz",
        "app", "dev", "ai", "tech", "vip", "site", "online", "link", "cloud", "club", "work", "live", "life",
        "news", "world", "today", "run", "ink", "pub", "pro", "biz", "mobi", "name", "wiki", "blog", "shop",
        "store", "fun", "love", "art", "design", "space", "website", "icu", "wang", "xin", "ltd", "group",
        "hk", "tw", "mo", "uk", "jp", "us", "de", "fr", "ru", "au", "ca", "sg", "kr", "nl", "ch", "it", "es",
        "in", "im", "fm", "so", "to", "gg", "ly", "be", "la", "st", "ac", "bilibili", "qq", "weixin",
    )

    fun fromUrl(raw: String?): String? = raw?.trim()?.toHttpUrlOrNull()?.toString()

    /** 去掉链接末尾的标点与多出来的右括号（与早先实现逐字符等价，复杂度 O(n)）。 */
    private fun trimCandidate(candidate: String): String {
        var cut = candidate.trimEnd('。', '，', '；', '！', '？', '、', '）', '】', '》', '」', '』', ',', '.', ';')
        // 原来的写法是 `while (endsWith(")") && count(')') > count('(')) dropLast(1)`：每去掉一个末尾右括号都重数整串，
        // 链接后面跟上万个 `)`（Markdown、聊天记录里很常见）时是 O(n²)。等价改写：一次数清末尾右括号数 T、
        // 全部右括号数 C、全部左括号数 O，会去掉的个数就是 min(T, max(0, C − O))——每去掉一个 C 减一，直到不再大于 O
        // 或末尾右括号去完为止，所以结果与逐个 dropLast 完全相同，复杂度降为 O(n)。
        var trailingClose = 0
        while (trailingClose < cut.length && cut[cut.length - 1 - trailingClose] == ')') trailingClose++
        if (trailingClose > 0) {
            var close = 0
            var open = 0
            for (ch in cut) {
                if (ch == ')') close++ else if (ch == '(') open++
            }
            val removed = minOf(trailingClose, (close - open).coerceAtLeast(0))
            if (removed > 0) cut = cut.substring(0, cut.length - removed)
        }
        return cut
    }

    /**
     * 从分享文本 / 选中文字里取第一条带 `http://` 或 `https://` 的网页链接。
     */
    fun fromText(text: CharSequence?): String? = links.findAll(text?.toString().orEmpty())
        .mapNotNull { match -> fromUrl(trimCandidate(match.value).replace("&amp;", "&")) }
        .firstOrNull()

    /**
     * 从选中文字里取第一条**没写协议**的链接（如 `mp.weixin.qq.com/s/abc`、`www.bilibili.com/video/BV1xx`），
     * 补成 `https://` 后按 [fromUrl] 校验；不是网页链接（纯中文、小数、文件名、邮箱、IP）返回 null。
     * 只在 [fromText] 没找到带协议链接时由选中文字入口调用（#1056 审查）。
     */
    fun fromBareText(text: CharSequence?): String? = bareLinks.findAll(text?.toString().orEmpty())
        .mapNotNull { match -> bareLinkUrl(match.value) }
        .firstOrNull()

    private fun bareLinkUrl(raw: String): String? {
        val candidate = trimCandidate(raw).replace("&amp;", "&")
        val hostPart = candidate.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = hostPart.substringBefore(':')
        val labels = host.split('.')
        if (labels.size < 2) return null
        if (labels.any { it.isEmpty() || it.length > 63 || it.startsWith('-') || it.endsWith('-') }) return null
        val tld = labels.last().lowercase()
        if (tld.length < 2 || tld.any { !it.isLetter() }) return null
        // 有歧义的裸名（没有 www. 前缀、没有端口、也没有路径/查询/锚点）最容易和文件名撞车，要求顶级域在白名单里：
        // `README.md`、`main.py`、`report.pdf` 都不是链接。带了 www.、端口或 `/ ? #` 后缀的已经是明确的网址形态，
        // 不再卡白名单——`www.example.museum/article` 这种冷门顶级域也要能认出来（#1056 审查）。
        val hasPort = hostPart.contains(':')
        val hasSuffix = candidate.any { it == '/' || it == '?' || it == '#' }
        val hasWww = host.lowercase().startsWith("www.")
        val ambiguous = !hasWww && !hasPort && !hasSuffix
        if (ambiguous && tld !in webTlds) return null
        val url = fromUrl("https://$candidate") ?: return null
        if (url.substringBefore("://") != "https") return null
        return url
    }

    fun prompt(url: String): String = "请阅读这篇文章，概括主要内容和要点：\n$url"
}
