package com.xjtu.toolbox.agent

import com.vladsch.flexmark.html2md.converter.FlexmarkHtmlConverter
import org.jsoup.Jsoup

/**
 * 公众号文章的读取（见 [WeChatSearchTools]）。只许连公网地址的策略见 [PublicNetwork]。
 * 其余搜索、读网页走 DeepSeek（见 `DeepSeekWebTools`）。
 *
 * 转 Markdown 照 Cline UrlContentFetcher：去掉 script/style/nav/header/footer 再用 flexmark-html2md 转。
 */
internal object AgentWeb {

    /**
     * Cline：cheerio 去掉 chrome 后再 turndown。
     * smolagents：markdownify 后把连续空行收成两行。
     */
    fun htmlToMarkdown(html: String, baseUrl: String = ""): String {
        val doc = if (baseUrl.isBlank()) Jsoup.parse(html) else Jsoup.parse(html, baseUrl)
        val wechat = doc.selectFirst("#js_content, #page-content, .rich_media_content")
        if (wechat != null && wechat.text().trim().length >= 40) {
            wechat.select("img[data-src]").forEach { img ->
                val src = img.attr("data-src").ifBlank { img.attr("src") }
                if (src.isNotBlank()) img.attr("src", src)
            }
            wechat.select("script, style").remove()
            val markdown = FlexmarkHtmlConverter.builder().build().convert(wechat.outerHtml()).trim()
            return markdown.replace(Regex("\n{3,}"), "\n\n")
        }
        doc.select("script, style, nav, footer, header, noscript").remove()
        val markdown = FlexmarkHtmlConverter.builder().build().convert(doc.html()).trim()
        return markdown.replace(Regex("\n{3,}"), "\n\n")
    }
}
