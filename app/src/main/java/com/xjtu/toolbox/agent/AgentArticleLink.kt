package com.xjtu.toolbox.agent

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object AgentArticleLink {
    private val links = Regex("https?://[^\\s<>\\\"'\\u0000-\\u0020]+", RegexOption.IGNORE_CASE)

    fun fromUrl(raw: String?): String? = raw?.trim()?.toHttpUrlOrNull()?.toString()

    /**
     * 从分享文本 / 选中文字里取第一条网页链接。
     *
     * 末尾多余的右括号是 Markdown、维基或「（链接）」包住网址时常见的：只去掉「比左括号多出来的」那些 `)`。
     * 早先每去掉一个 `)` 就重数整串括号并复制整串，选择文字里一个链接后面跟着上万个 `)` 时是 O(n²)；
     * 现在先一次性数完括号，再按索引裁，语义不变。
     */
    fun fromText(text: CharSequence?): String? = links.findAll(text?.toString().orEmpty())
        .mapNotNull { match ->
            var candidate = match.value.trimEnd('。', '，', '；', '！', '？', '、', '）', '】', '》', '」', '』', ',', '.', ';')
            // 原来的写法是 `while (endsWith(")") && count(')') > count('(')) dropLast(1)`：每去掉一个末尾右括号都重数整串，
            // 链接后面跟上万个 `)`（Markdown、聊天记录里很常见）时是 O(n²)。等价改写：一次数清末尾右括号数 T、
            // 全部右括号数 C、全部左括号数 O，会去掉的个数就是 min(T, max(0, C − O))——每去掉一个 C 减一，直到不再大于 O
            // 或末尾右括号去完为止，所以结果与逐个 dropLast 完全相同，复杂度降为 O(n)。
            var trailingClose = 0
            while (trailingClose < candidate.length && candidate[candidate.length - 1 - trailingClose] == ')') trailingClose++
            if (trailingClose > 0) {
                var close = 0
                var open = 0
                for (ch in candidate) {
                    if (ch == ')') close++ else if (ch == '(') open++
                }
                val removed = minOf(trailingClose, (close - open).coerceAtLeast(0))
                if (removed > 0) candidate = candidate.substring(0, candidate.length - removed)
            }
            fromUrl(candidate.replace("&amp;", "&"))
        }.firstOrNull()

    fun prompt(url: String): String = "请阅读这篇文章，概括主要内容和要点：\n$url"
}
