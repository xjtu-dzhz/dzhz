package com.xjtu.toolbox.nav

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.xjtu.toolbox.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class ExternalEntrySecurityTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `仅不导出的内部入口别名才被信任为内部启动 Intent`() {
        val internal = MainActivity.internalLaunchIntent(context, AppRoute.Schedule.id)
        assertTrue(MainActivity.isInternalLaunchIntent(internal))
        assertEquals(MainActivity.INTERNAL_LAUNCH_ALIAS, internal.component?.className)
        assertEquals(AppRoute.Schedule.id, internal.getStringExtra(MainActivity.EXTRA_LAUNCH_ROUTE))

        // 第三方应用发往 exported MainActivity 的伪造 EXTRA_LAUNCH_ROUTE 必须被拒绝
        val spoofedMain = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_LAUNCH_ROUTE, AppRoute.Browser("https://evil.example").id)
        }
        assertFalse(MainActivity.isInternalLaunchIntent(spoofedMain))

        // 从最近任务历史重放的 Intent 不应再次消费内部路由
        val fromHistory = MainActivity.internalLaunchIntent(context, AppRoute.Schedule.id).apply {
            addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        }
        assertFalse(MainActivity.isInternalLaunchIntent(fromHistory))

        // 带 data 的外部深链不应走内部 extra 通道
        val withData = MainActivity.internalLaunchIntent(context, AppRoute.Schedule.id).apply {
            data = Uri.parse("xjtu://schedule")
        }
        assertFalse(MainActivity.isInternalLaunchIntent(withData))
    }

    @Test
    fun `notice_detail 深链只接受 id，忽略外部伪造的标题正文与外链`() {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(
                "xjtu://notice_detail?id=bulletin-2026&level=critical&title=%E4%BC%AA%E9%80%A0%E9%80%9A%E7%9F%A5" +
                    "&body=%E7%82%B9%E5%87%BB%E9%A2%86%E5%8F%96&url=https://evil.example",
            ),
        )
        val target = DeepLinkRouter.resolve(intent)!!
        assertEquals(AppRoute.NoticeDetail(noticeId = "bulletin-2026"), target.route)

        // 缺少或空白 id 的深链直接拒绝
        assertNull(DeepLinkRouter.resolve(Intent(Intent.ACTION_VIEW, Uri.parse("xjtu://notice_detail?title=fake"))))
        assertNull(DeepLinkRouter.resolve(Intent(Intent.ACTION_VIEW, Uri.parse("xjtu://notice_detail?id=%20%20"))))
    }

    @Test
    fun `系统交来的 https 学校链接原样进内置浏览器，其它一律拒绝`() {
        // 系统「默认打开」把学校链接交给本应用：整条原样交给内置浏览器（external），不解析路径
        listOf(
            "https://jwxt.xjtu.edu.cn/cjcx?xqdm=2025-2026-1&wd=%E6%88%90%E7%BB%A9#top",
            "https://xjtu.edu.cn/",
            "https://ywtb.xjtu.edu.cn/dataService/H5/pc/index.html?code=a%2Fb#/home",
            "https://unknown-sub.xjtu.edu.cn/whatever/path",
        ).forEach { url ->
            val target = DeepLinkRouter.resolve(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            assertEquals(url, (target?.route as? AppRoute.Browser)?.url)
            assertTrue(url, (target?.route as AppRoute.Browser).external)
            assertNull(target?.prompt)
        }
        // http、非学校域、近似域名、带用户信息、非 https scheme 都不走这个入口
        listOf(
            "http://jwxt.xjtu.edu.cn/",
            "https://example.com/",
            "https://xjtu.edu.cn.evil.com/",
            "https://notxjtu.edu.cn/",
            "https://user@jwxt.xjtu.edu.cn/",
            "https://user:pass@jwxt.xjtu.edu.cn/",
            "https://example.com/?next=https://jwxt.xjtu.edu.cn/",
            "javascript:alert(1)",
            "file:///etc/hosts",
        ).forEach { url ->
            assertNull(url, DeepLinkRouter.resolve(Intent(Intent.ACTION_VIEW, Uri.parse(url))))
        }
        // xjtu:// 深链照常
        assertEquals(AppRoute.Schedule, DeepLinkRouter.resolve(Intent(Intent.ACTION_VIEW, Uri.parse("xjtu://schedule")))?.route)
    }

    @Test
    fun `选中文字点小岱走 PROCESS_TEXT 入口，只准备草稿不自动发送`() {
        fun processText(text: String) = Intent(Intent.ACTION_PROCESS_TEXT).apply {
            component = android.content.ComponentName("com.xjtu.toolbox", DeepLinkRouter.PIDAI_LINK_ALIAS)
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
        // 选中的是带链接的文字：按「读这篇文章」准备草稿
        val link = DeepLinkRouter.resolve(processText("推荐看看 https://mp.weixin.qq.com/s/abc 这篇文章"))!!
        assertEquals(AppRoute.Agent, link.route)
        assertFalse(link.autoSend)
        assertTrue(link.prompt!!.endsWith("https://mp.weixin.qq.com/s/abc"))
        // 选中的是普通文字：原样填进输入框，等用户自己补问题
        val plain = DeepLinkRouter.resolve(processText("明天下午三点开组会"))!!
        assertEquals(AppRoute.Agent, plain.route)
        assertFalse(plain.autoSend)
        assertEquals("明天下午三点开组会", plain.prompt)
        // 空选中内容不产生草稿
        assertNull(DeepLinkRouter.resolve(processText("   ")))
    }
}
