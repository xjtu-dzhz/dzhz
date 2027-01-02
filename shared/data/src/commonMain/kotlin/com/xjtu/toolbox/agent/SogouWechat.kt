// l10n-ignore-file
package com.xjtu.toolbox.agent

import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.xjtu.toolbox.html.dom.HtmlDom
import com.xjtu.toolbox.html.dom.HtmlElement
import com.xjtu.toolbox.util.collapseWhitespace
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.JsonArray

/** 搜狗微信搜公众号文章：请求由各端自己发，工具说明、网址、结果解析和给模型看的格式都在这里。 */
object SogouWechat {
    const val TOOL_NAME = "wechat_search"
    const val MAX_RESULTS = 20
    const val HOME = "https://weixin.sogou.com/"

    const val SEARCH_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val WECHAT_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 MicroMessenger/8.0.50.2701(0x2800323B) NetType/WIFI Language/zh_CN"

    data class Row(val title: String, val link: String, val snippet: String)

    val toolDefinitions: String by lazy {
        JsonArray(
            listOf(
                buildJsonObject {
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", TOOL_NAME)
                        put(
                            "description",
                            "搜微信公众号文章（搜狗微信），返回标题、链接、摘要，正文用 web_fetch 读。收录不全且有延迟，近几天的常搜不到。",
                        )
                        put("parameters", buildJsonObject {
                            put("type", "object")
                            put("properties", buildJsonObject {
                                put("query", buildJsonObject {
                                    put("type", "string")
                                    put("description", "关键词。")
                                })
                                put("limit", buildJsonObject {
                                    put("type", "integer")
                                    put("description", "条数，默认 8，上限 $MAX_RESULTS。")
                                })
                            })
                            put("required", JsonArray(listOf(JsonPrimitive("query"))))
                        })
                    })
                },
            ),
        ).toString()
    }

    /** 依次试：电脑版没结果时退手机版。先进 [HOME] 拿一份 cookie 再搜。 */
    fun searchUrls(query: String): List<String> {
        val encoded = query.encodeURLParameter(spaceToPlus = true)
        return listOf(
            "https://weixin.sogou.com/weixin?type=2&ie=utf8&s_from=input&query=$encoded",
            "https://weixin.sogou.com/weixinwap?type=2&query=$encoded",
        )
    }

    fun render(query: String, rows: List<Row>): String {
        if (rows.isEmpty()) return ToolReply.empty("query: $query")
        return buildString {
            append("「$query」｜搜狗微信｜${rows.size} 条\n")
            rows.forEachIndexed { i, row ->
                append("[${i + 1}] ${row.title}｜${row.link}")
                if (row.snippet.isNotBlank()) append("｜${row.snippet.take(240)}")
                append("\n")
            }
        }
    }

    /** [body] 是取好的正文，这里只截断。 */
    fun renderArticle(title: String, finalUrl: String, body: String): String = buildString {
        append("标题：${title.ifBlank { finalUrl }}\n")
        append("URL：$finalUrl\n\n正文：\n")
        append(AgentWebPolicy.truncateMarkdown(body).ifBlank { "页面无可提取正文。" })
    }

    /** Parse Sogou WeChat result items (`ul.news-list > li` or `li[id^=sogou_vr_]`). */
    fun parseResults(html: String, limit: Int, baseUrl: String): List<Row> {
        val doc = HtmlDom.parseDocument(html)
        return doc.elements()
            .filter(::isSogouResultItem)
            .mapNotNull { item ->
                val linkEl = findTitleLink(item) ?: return@mapNotNull null
                val title = linkEl.text().collapseWhitespace().ifBlank { return@mapNotNull null }
                val rawHref = linkEl.attr("href").trim()
                val link = AgentWebPolicy.resolveHttpUrl(baseUrl, rawHref) ?: return@mapNotNull null
                if (!AgentWebPolicy.isPublicHttpUrl(link)) return@mapNotNull null
                val snippet = item.elements()
                    .firstOrNull { it.hasClass("txt-info") || it.hasClass("s-p") }
                    ?.text()?.collapseWhitespace().orEmpty()
                Row(title, link, snippet)
            }
            .distinctBy { it.link }
            .take(limit)
            .toList()
    }

    private fun isSogouResultItem(el: HtmlElement): Boolean {
        if (el.tag != "li") return false
        val parent = el.parent
        if (parent != null && parent.tag == "ul" && parent.hasClass("news-list")) return true
        return el.attr("id").startsWith("sogou_vr_")
    }

    private fun findTitleLink(item: HtmlElement): HtmlElement? {
        // Try selectors in priority order so thumbnail links never preempt the article title link.
        val elements = item.elements().toList()
        elements.firstOrNull { el ->
            el.tag == "a" && hasAncestorWithin(el, item) { it.tag == "h3" }?.let { h3 ->
                hasAncestorWithin(h3, item) { it.hasClass("txt-box") } != null
            } == true
        }?.let { return it }
        elements.firstOrNull { el ->
            el.tag == "a" && hasAncestorWithin(el, item) { it.tag == "h3" } != null
        }?.let { return it }
        return elements.firstOrNull { el -> el.tag == "a" && el.attr("target") == "_blank" }
    }

    private fun hasAncestorWithin(start: HtmlElement, boundary: HtmlElement, match: (HtmlElement) -> Boolean): HtmlElement? {
        var cursor = start.parent
        while (cursor != null) {
            if (match(cursor)) return cursor
            if (cursor === boundary) return null
            cursor = cursor.parent
        }
        return null
    }
}
