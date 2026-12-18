package com.xjtu.toolbox.nav

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test

class ArticleEntryTest {
    @Test fun imagesOpenAndShareAsDraftAttachmentsOnly() {
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            val target = DeepLinkRouter.imageTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, action, "image/png",
                listOf("content://photos/1", "content://photos/1", "content://photos/2"))!!
            assertFalse(target.autoSend)
            assertEquals(AppRoute.Agent, target.route)
            assertEquals(listOf("content://photos/1", "content://photos/2"), target.imageUris)
            assertEquals(2, target.imageCount)
        }
    }

    @Test fun imagesRejectFileSchemeAndRespectMessageLimit() {
        val target = DeepLinkRouter.imageTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_SEND_MULTIPLE,
            "image/jpeg", (1..6).map { "content://photos/$it" })!!
        assertEquals(4, target.imageUris.size)
        assertEquals(6, target.imageCount)
        assertNull(DeepLinkRouter.imageTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_SEND, "text/plain", listOf("content://photos/1")))
        assertNull(DeepLinkRouter.imageTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_VIEW, "image/png", listOf("https://example.com/a.png")))
        assertNull(DeepLinkRouter.imageTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_VIEW, "image/png", listOf("file:///data/user/0/com.xjtu.toolbox/files/secret.png")))
        val mixed = DeepLinkRouter.imageTarget(
            DeepLinkRouter.PIDAI_LINK_ALIAS,
            Intent.ACTION_VIEW,
            "image/png",
            listOf("file:///private/a.png", "content://photos/1"),
        )!!
        assertEquals(listOf("content://photos/1"), mixed.imageUris)
        assertFalse(mixed.autoSend)
    }

    @Test fun browserEntryPreparesDraftReadingRequestWithoutAutoSend() {
        val target = DeepLinkRouter.articleTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_VIEW,
            "https://mp.weixin.qq.com/s?__biz=abc&sn=xyz")!!
        assertEquals(AppRoute.Agent, target.route)
        assertFalse(target.autoSend)
        assertEquals("请阅读这篇文章，概括主要内容和要点：\nhttps://mp.weixin.qq.com/s?__biz=abc&sn=xyz", target.prompt)
    }

    @Test fun sharedTextAndClipLinksUseTheSameDraftReadingEntry() {
        val target = DeepLinkRouter.articleTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_SEND, null,
            listOf("分享一篇好文章", "https://example.com/article"))!!
        assertFalse(target.autoSend)
        assertTrue(target.prompt!!.endsWith("https://example.com/article"))
    }

    @Test fun ordinaryDeepLinksAndOtherActionsDoNotAutoSend() {
        assertFalse(DeepLinkRouter.DeepLinkTarget(AppRoute.Agent, "hello").autoSend)
        assertNull(DeepLinkRouter.articleTarget("com.xjtu.toolbox.MainActivity", Intent.ACTION_VIEW, "https://example.com/"))
        assertNull(DeepLinkRouter.articleTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_EDIT, "https://example.com/"))
        assertNull(DeepLinkRouter.articleTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_VIEW, "file:///a.html"))
        assertNull(DeepLinkRouter.articleTarget(DeepLinkRouter.PIDAI_LINK_ALIAS, Intent.ACTION_SEND, null, listOf("只有标题")))
    }

    // ── 选中文字入口（ACTION_PROCESS_TEXT，#1056 起替代「用其他方式打开」承接文本） ──

    @Test fun selectedTextWithLinkBecomesDraftReadingRequest() {
        val target = DeepLinkRouter.processTextTarget("推荐看看 https://mp.weixin.qq.com/s?__biz=abc&sn=xyz 这篇文章")!!
        assertEquals(AppRoute.Agent, target.route)
        assertFalse(target.autoSend)
        assertEquals("请阅读这篇文章，概括主要内容和要点：\nhttps://mp.weixin.qq.com/s?__biz=abc&sn=xyz", target.prompt)
    }

    @Test fun selectedTextWithoutLinkIsFilledAsDraftOnly() {
        val target = DeepLinkRouter.processTextTarget("  明天下午三点开组会  ")!!
        assertEquals(AppRoute.Agent, target.route)
        assertFalse(target.autoSend)
        assertEquals("明天下午三点开组会", target.prompt)
        assertNull(DeepLinkRouter.processTextTarget("   "))
        assertNull(DeepLinkRouter.processTextTarget(null))
        // 超长选中文本截断，和分享材料同一个上限
        assertEquals(30_000, DeepLinkRouter.processTextTarget("字".repeat(40_000))!!.prompt!!.length)
    }

}
