@file:Suppress("NOTHING_TO_INLINE")

package com.xjtu.toolbox.html

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.parser.Parser
import com.fleeksoft.ksoup.select.NodeTraversor
import com.fleeksoft.ksoup.select.NodeVisitor

// iOS：typealias 到 Ksoup 0.2.6。

actual typealias Node = com.fleeksoft.ksoup.nodes.Node
actual typealias TextNode = com.fleeksoft.ksoup.nodes.TextNode
actual typealias Element = com.fleeksoft.ksoup.nodes.Element
actual typealias Document = com.fleeksoft.ksoup.nodes.Document
actual typealias Elements = com.fleeksoft.ksoup.select.Elements

actual inline fun parseHtml(html: String, baseUri: String): Document = Ksoup.parse(html, baseUri)

actual inline fun unescapeHtmlEntities(html: String, inAttribute: Boolean): String =
    Parser.unescapeEntities(html, inAttribute)

actual inline fun TextNode.setText(text: String): TextNode = this.text(text)

actual fun traverseNodes(
    root: Node,
    head: (node: Node, depth: Int) -> Unit,
    tail: (node: Node, depth: Int) -> Unit,
) {
    // 匿名对象里 head / tail 会指向自己的成员，所以先把回调存成别名。
    val onHead = head
    val onTail = tail
    NodeTraversor.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) = onHead(node, depth)
        override fun tail(node: Node, depth: Int) = onTail(node, depth)
    }, root)
}
