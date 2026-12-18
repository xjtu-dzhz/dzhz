package com.xjtu.toolbox.agent

import org.junit.Assert.*
import org.junit.Test

class AgentArticleLinkTest {
    @Test fun wechatLinkKeepsItsArticleAndSignatureParameters() {
        val url = "https://mp.weixin.qq.com/s?__biz=MzA%3D%3D&mid=123&idx=1&sn=a%2Bb&chksm=abc#rd"
        assertEquals(url, AgentArticleLink.fromUrl(url))
        assertEquals(url, AgentArticleLink.fromText("分享一篇文章\n$url"))
        assertEquals("请阅读这篇文章，概括主要内容和要点：\n$url", AgentArticleLink.prompt(url))
    }

    @Test fun shareTextExtractsTheFirstWebLinkAndDropsSurroundingPunctuation() {
        assertEquals("https://example.com/article?id=5", AgentArticleLink.fromText("推荐看看（https://example.com/article?id=5）。"))
        assertEquals("https://example.com/a", AgentArticleLink.fromText("文章 https://example.com/a\n来源 https://example.com/b"))
        assertEquals("https://example.com/topic_(test)", AgentArticleLink.fromText("(https://example.com/topic_(test))"))
        assertEquals("https://example.com/?a=1&b=2", AgentArticleLink.fromText("<a href=\"https://example.com/?a=1&amp;b=2\">文章</a>"))
    }

    @Test fun unsupportedOrMissingLinksAreIgnored() {
        listOf(null, "", "文章标题", "file:///sdcard/a.html", "javascript:alert(1)", "content://provider/article", "xjtu://agent?q=hello")
            .forEach { assertNull(AgentArticleLink.fromUrl(it)); assertNull(AgentArticleLink.fromText(it)) }
    }

    @Test fun longParenthesisTailIsTrimmedLinearlyAndKeepsUnbalancedOnesExactly() {
        // 原先 while + count + dropLast 是 O(n²)：10 万个 `)` 会卡住主线程。改成一次计数按索引裁后，输出必须与原先逐个 dropLast 相同
        val url = "https://example.com/a"
        assertTrue(AgentArticleLink.fromText("$url" + ")".repeat(100_000)) == url)
        // 有配对的左括号：只去掉「多出来」的右括号（与原先语义一致）
        assertEquals("https://example.com/a(b)", AgentArticleLink.fromText("见 $url(b))) 结尾"))
        // 无链接时仍是 null，且不会因为长串括号变慢
        assertNull(AgentArticleLink.fromText(")".repeat(100_000) + " 只是一串括号"))
    }
}
