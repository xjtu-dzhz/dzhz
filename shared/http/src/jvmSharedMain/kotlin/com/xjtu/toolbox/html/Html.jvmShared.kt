@file:Suppress("NOTHING_TO_INLINE")

package com.xjtu.toolbox.html

// JVM + Android：typealias 回 jsoup，函数 inline 转调。

actual typealias Node = org.jsoup.nodes.Node
actual typealias TextNode = org.jsoup.nodes.TextNode
actual typealias Element = org.jsoup.nodes.Element
actual typealias Document = org.jsoup.nodes.Document
actual typealias Elements = org.jsoup.select.Elements

actual inline fun parseHtml(html: String, baseUri: String): Document = org.jsoup.Jsoup.parse(html, baseUri)

actual inline fun unescapeHtmlEntities(html: String, inAttribute: Boolean): String =
    org.jsoup.parser.Parser.unescapeEntities(html, inAttribute)

actual inline fun TextNode.setText(text: String): TextNode = this.text(text)

actual fun traverseNodes(
    root: Node,
    head: (node: Node, depth: Int) -> Unit,
    tail: (node: Node, depth: Int) -> Unit,
) {
    // 匿名对象里 head / tail 会指向自己的成员，所以先把回调存成别名。
    val onHead = head
    val onTail = tail
    org.jsoup.select.NodeTraversor.traverse(object : org.jsoup.select.NodeVisitor {
        override fun head(node: org.jsoup.nodes.Node, depth: Int) = onHead(node, depth)
        override fun tail(node: org.jsoup.nodes.Node, depth: Int) = onTail(node, depth)
    }, root)
}
