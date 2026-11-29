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
}
