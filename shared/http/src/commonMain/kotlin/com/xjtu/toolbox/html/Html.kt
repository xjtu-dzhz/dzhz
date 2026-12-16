package com.xjtu.toolbox.html

// jsoup 1.23.2 / Ksoup 0.2.6 的别名层。JVM + Android typealias 到 org.jsoup.*，iOS typealias 到 com.fleeksoft.ksoup.*。
// 只声明数据层用到的成员；每个成员都对过两边源码，对不上的改成顶层函数。
//
// 数据层调用点的改法（其余写法逐字不变，只换 import：org.jsoup.nodes.X / org.jsoup.select.Elements → com.xjtu.toolbox.html.X）：
//
// | 原写法                                                  | 改成                                              | 原因 |
// |---------------------------------------------------------|---------------------------------------------------|------|
// | import org.jsoup.Jsoup                                  | import com.xjtu.toolbox.html.Jsoup                | Jsoup 是静态方法类，这里是同名 object |
// | textNode.wholeText（属性写法，2 处）                     | textNode.getWholeText()                           | Java 的 getter 在 Kotlin 里是合成属性，expect 对不上；Ksoup 里它本来就是 getWholeText() 函数 |
// | textNode.text(newText)（LmsHtml）                        | textNode.setText(newText)（顶层扩展，需 import）    | Ksoup 的参数是 String?，jsoup 是 String，签名对不上 |
// | NodeTraversor.traverse(object : NodeVisitor {head/tail}, root) | traverseNodes(root, head = { n, d -> }, tail = { n, d -> }) | NodeVisitor 的 tail 在 jsoup/Ksoup 里是带默认实现的接口方法，expect 接口表达不了 |
// | Parser.unescapeEntities(s, false)                       | unescapeHtmlEntities(s, false)                    | Java 静态方法 / Kotlin companion 方法 |
// | doc.body()?.html()                                      | 可保持原样（只是多一个「不必要的安全调用」警告）     | body() 两边都是非空 |

expect abstract class Node {
    fun attr(attributeKey: String): String
    fun absUrl(attributeKey: String): String
    fun childNodes(): List<Node>
    fun childNodeSize(): Int
    fun nextSibling(): Node?
    fun nextElementSibling(): Element?
    fun outerHtml(): String
    fun remove()
}

expect class TextNode : Node {
    fun text(): String
    fun getWholeText(): String
}

expect open class Element : Node {
    fun tagName(): String
    fun text(): String
    fun ownText(): String
    fun wholeText(): String
    fun data(): String
    fun html(): String
    fun parent(): Element?
    fun parents(): Elements
    fun children(): Elements
    fun textNodes(): List<TextNode>
    fun select(cssQuery: String): Elements
    fun selectFirst(cssQuery: String): Element?
    fun closest(cssQuery: String): Element?
}

expect class Document : Element {
    fun title(): String
    fun body(): Element
}

// Elements 在 jsoup 与 Ksoup 里都是 Nodes<Element>，且都是 MutableList<Element>。
expect class Elements : MutableList<Element> {
    fun text(): String
    fun html(): String
    fun attr(attributeKey: String): String
    fun first(): Element?
    fun last(): Element?
    fun select(query: String): Elements
    fun selectFirst(cssQuery: String): Element?
    fun parents(): Elements
    fun after(html: String): Elements
    fun remove(): Elements
}

// ── 静态方法类：Jsoup 不能 typealias 成 object，common 里写一个同名 object，调用点只换 import ──

object Jsoup {
    inline fun parse(html: String): Document = parseHtml(html, "")
    inline fun parse(html: String, baseUri: String): Document = parseHtml(html, baseUri)
}

/** [Jsoup.parse] 的平台实现（public 只是因为 inline 要调它，别直接用）。 */
expect fun parseHtml(html: String, baseUri: String): Document

/** 原 `Parser.unescapeEntities(html, inAttribute)`。 */
expect fun unescapeHtmlEntities(html: String, inAttribute: Boolean): String

/** 原 `TextNode.text(String)`：Ksoup 的参数是 String?，对不上，改顶层扩展。 */
expect fun TextNode.setText(text: String): TextNode

/** 原 `NodeTraversor.traverse(NodeVisitor, root)`，用两个回调代替 NodeVisitor 接口。 */
expect fun traverseNodes(
    root: Node,
    head: (node: Node, depth: Int) -> Unit,
    tail: (node: Node, depth: Int) -> Unit = { _, _ -> },
)
