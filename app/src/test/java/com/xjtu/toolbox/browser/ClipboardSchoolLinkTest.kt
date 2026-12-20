package com.xjtu.toolbox.browser

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.xjtu.toolbox.nav.AppRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 「自动识别剪贴板」的判定：剪贴板文本只认整条 http/https 校园链接、同一条只冒一次、
 * 开关默认关且持久化、气泡点开直接进内置浏览器（external，带登录态）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class ClipboardSchoolLinkTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val clipboard: ClipboardManager get() = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    @Before fun reset() {
        ClipboardSchoolLink.setEnabled(app, false)
        app.getSharedPreferences("school_link_clipboard", Context.MODE_PRIVATE).edit().clear().commit()
        ClipboardSchoolLink.load(app)
        clipboard.setPrimaryClip(ClipData.newPlainText("test", ""))
    }

    private fun copy(text: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText("test", text))
    }

    // ── 剪贴板文本 → 校园链接 ──

    @Test fun onlyAWholeHttpOrHttpsCampusUrlCounts() {
        // 整条就是校园链接：前后空白不算别的话
        assertEquals("https://jwxt.xjtu.edu.cn/cjcx?xq=2025-2026-1#top", clipboardSchoolLink("https://jwxt.xjtu.edu.cn/cjcx?xq=2025-2026-1#top"))
        assertEquals("https://jwxt.xjtu.edu.cn/cjcx?xq=1", clipboardSchoolLink("  https://jwxt.xjtu.edu.cn/cjcx?xq=1\n"))
        assertEquals("https://xjtu.edu.cn/", clipboardSchoolLink("https://xjtu.edu.cn/"))
        assertEquals("https://a.b.xjtu.edu.cn/x", clipboardSchoolLink("https://a.b.xjtu.edu.cn/x"))
        // http 也认，统一升级成 https
        assertEquals("https://ywtb.xjtu.edu.cn/main.html", clipboardSchoolLink("http://ywtb.xjtu.edu.cn/main.html"))
        assertEquals("https://jwxt.xjtu.edu.cn/cjcx?xq=1", clipboardSchoolLink("HTTP://JWXT.xjtu.edu.cn/cjcx?xq=1"))
        // 登录中转页还原成原始校务地址（与「校园链接」页输入框、系统默认打开同一套解析）
        val relay = "https://login.xjtu.edu.cn/cas/login?service=" + java.net.URLEncoder.encode("https://jwxt.xjtu.edu.cn/jwapp/sys/homeapp/index.do", "UTF-8")
        assertEquals("https://jwxt.xjtu.edu.cn/jwapp/sys/homeapp/index.do", clipboardSchoolLink(relay))
        assertEquals(
            "https://jwxt.xjtu.edu.cn/jwapp/sys/homeapp/index.do",
            clipboardSchoolLink("http://login.xjtu.edu.cn/cas/login?service=" + java.net.URLEncoder.encode("https://jwxt.xjtu.edu.cn/jwapp/sys/homeapp/index.do", "UTF-8")),
        )
    }

    @Test fun nonCampusOrNonWholeTextIsIgnored() {
        listOf(
            null, "", "   ",
            // 普通链接、近似域名、带用户信息的链接
            "https://example.com/", "https://xjtu.edu.cn.evil.com/", "https://notxjtu.edu.cn/", "https://github.com/xjtu-dzhz/dzhz",
            "https://user@jwxt.xjtu.edu.cn/", "https://user:pass@jwxt.xjtu.edu.cn/",
            // 非 http(s) 协议
            "ftp://jwxt.xjtu.edu.cn/", "javascript:alert(1)", "file:///sdcard/a.html", "xjtu://schedule",
            // 省了协议的裸主机名：剪贴板里随手打的主机名不是要打开的链接
            "jwxt.xjtu.edu.cn", "jwxt.xjtu.edu.cn/cjcx", "xjtu.edu.cn",
            // 带别的话、带空白的分享文案不猜
            "快看这个 https://jwxt.xjtu.edu.cn/cjcx", "【教务】https://jwxt.xjtu.edu.cn/", "https://jwxt.xjtu.edu.cn/cjcx 成绩",
            "https://jwxt.xjtu.edu.cn/ https://ywtb.xjtu.edu.cn/",
            // 场馆 IP 不在校园域名白名单里：剪贴板识别只认 xjtu.edu.cn
            "http://202.117.17.144:8080/web/pay/show.html?id=1",
        ).forEach { raw -> assertNull("不应识别：$raw", clipboardSchoolLink(raw)) }
    }

    // ── 同一条只冒一次 ──

    @Test fun sameLinkBubblesOnlyOnceUntilClipboardChangesToAnotherCampusLink() {
        val a = "https://jwxt.xjtu.edu.cn/cjcx?xq=1"
        val b = "https://ywtb.xjtu.edu.cn/main.html"
        val seen = mutableSetOf<String>()
        fun next(raw: String): String? = announceableClipboardLink(raw, seen)?.also { seen += it }
        // 第一次遇到 A：冒
        assertEquals(a, next(a))
        // 还是 A（前后空白变了也一样）：不再冒
        assertNull(next(a))
        assertNull(next("  $a\n"))
        // 同一条 http 写法解析后还是 A：不重复冒
        assertNull(next("http://jwxt.xjtu.edu.cn/cjcx?xq=1"))
        // 换成 B：冒一次
        assertEquals(b, next(b))
        // 又切回 A：这一次运行里已经提醒过，不再冒
        assertNull(next(a))
        // 非校园链接不冒，也不占「已提醒」
        assertNull(next("https://example.com/"))
        // 没冒过的 C 照常冒
        val c = "https://library.xjtu.edu.cn/"
        assertEquals(c, next(c))
    }

    @Test fun persistedHistoryKeepsTheSameLinkQuietAcrossRestarts() {
        val a = "https://jwxt.xjtu.edu.cn/cjcx?xq=1"
        val relay = "https://login.xjtu.edu.cn/cas/login?service=" + java.net.URLEncoder.encode(a, "UTF-8")
        ClipboardSchoolLink.setEnabled(app, true)
        ClipboardSchoolLink.markBubbled(app, a)
        // 进程重启：内存里什么都不剩，只靠落盘的历史
        ClipboardSchoolLink.load(app)
        assertTrue(a in ClipboardSchoolLink.bubbled(app))
        // 剪贴板里还是同一条（或它的登录中转写法）：不冒
        copy(a)
        assertNull(ClipboardSchoolLink.findNew(app))
        copy(relay)
        assertNull(ClipboardSchoolLink.findNew(app))
        // 换一条新的校园链接：冒
        val b = "https://ywtb.xjtu.edu.cn/main.html"
        copy(b)
        assertEquals(b, ClipboardSchoolLink.findNew(app))
        // 读剪贴板只读不写：没标记之前再读还是它，标记之后才不再冒
        assertEquals(b, ClipboardSchoolLink.findNew(app))
        ClipboardSchoolLink.markBubbled(app, b)
        assertNull(ClipboardSchoolLink.findNew(app))
    }

    @Test fun historyIsBoundedSoThePreferenceFileDoesNotGrowForever() {
        val links = (1..40).map { "https://jwxt.xjtu.edu.cn/page/$it" }
        links.forEach { ClipboardSchoolLink.markBubbled(app, it) }
        val kept = ClipboardSchoolLink.bubbled(app)
        assertEquals(24, kept.size)
        assertTrue(links.last() in kept)
        assertFalse(links.first() in kept)
    }

    // ── 开关默认关，关着时一次也不读剪贴板 ──

    @Test fun switchIsOffByDefaultAndPersists() {
        // 全新安装：默认关
        assertFalse(ClipboardSchoolLink.isEnabled(app))
        assertFalse(ClipboardSchoolLink.enabled)
        // 默认关时剪贴板里就是校园链接也不冒
        copy("https://jwxt.xjtu.edu.cn/cjcx?xq=1")
        assertNull(ClipboardSchoolLink.findNew(app))
        assertTrue(ClipboardSchoolLink.bubbled(app).isEmpty())

        // 打开：落盘，重启后还是开的，并且立刻能识别
        ClipboardSchoolLink.setEnabled(app, true)
        assertTrue(ClipboardSchoolLink.enabled)
        ClipboardSchoolLink.load(app)
        assertTrue(ClipboardSchoolLink.enabled)
        assertEquals("https://jwxt.xjtu.edu.cn/cjcx?xq=1", ClipboardSchoolLink.findNew(app))

        // 关掉：落盘，重启后还是关的，再读也不冒
        ClipboardSchoolLink.setEnabled(app, false)
        ClipboardSchoolLink.load(app)
        assertFalse(ClipboardSchoolLink.enabled)
        assertNull(ClipboardSchoolLink.findNew(app))
    }

    @Test fun missingOrEmptyClipboardIsHarmless() {
        ClipboardSchoolLink.setEnabled(app, true)
        // 空文本、空白文本不冒
        copy("")
        assertNull(ClipboardSchoolLink.findNew(app))
        copy("   \n")
        assertNull(ClipboardSchoolLink.findNew(app))
        // 剪贴板里什么都没有：返回 null，不抛
        clipboard.clearPrimaryClip()
        assertNull(ClipboardSchoolLink.findNew(app))
    }

    @Test fun sensitiveClipboardContentIsNeverRead() {
        ClipboardSchoolLink.setEnabled(app, true)
        val secret = ClipData.newPlainText("密码", "https://jwxt.xjtu.edu.cn/cjcx?token=secret")
        secret.description.extras = android.os.PersistableBundle().apply {
            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
        clipboard.setPrimaryClip(secret)
        assertNull(readClipboardText(app))
        assertNull(ClipboardSchoolLink.findNew(app))
    }

    @Test fun clipboardTextIsReadFromThePrimaryClip() {
        copy("https://jwxt.xjtu.edu.cn/cjcx?xq=1")
        assertEquals("https://jwxt.xjtu.edu.cn/cjcx?xq=1", readClipboardText(app))
    }

    // ── 气泡点开直接进内置浏览器 ──

    @Test fun bubbleOpensTheCampusLinkDirectlyInTheBuiltInBrowser() {
        val msg = clipboardLinkMessage("https://jwxt.xjtu.edu.cn/jwapp/sys/homeapp/index.do")
        assertEquals(ClipboardSchoolLink.MESSAGE_ID, msg.id)
        assertEquals(CLIPBOARD_LINK_BUBBLE_TEXT, msg.text)
        assertTrue("气泡文案要能单行放下", msg.text.length <= 24)
        assertFalse("点气泡不进小岱对话", msg.prompt.isNotBlank())
        assertEquals(
            AppRoute.Browser("https://jwxt.xjtu.edu.cn/jwapp/sys/homeapp/index.do", external = true),
            msg.openRoute,
        )
        // external = true：不走 dzpz 登录门禁，打开方式与系统「默认打开」一致
        val route = msg.openRoute as AppRoute.Browser
        assertTrue(route.external)
        assertNull(AppRoute.Browser("https://dzpz.xjtu.edu.cn/", external = true).loginType)
    }
}
