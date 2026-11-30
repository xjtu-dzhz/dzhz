package com.xjtu.toolbox.web

import com.xjtu.toolbox.nav.AppRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WebExternalUrlSecurityTest {
    @Test
    fun `外链仅放行 http 与 https 协议，拒绝 javascript 与 data 等危险协议`() {
        assertEquals("https://example.com/a?b=1", sanitizeExternalUrl("https://example.com/a?b=1"))
        assertEquals("http://xjtu.edu.cn/path", sanitizeExternalUrl("  http://xjtu.edu.cn/path  "))
        assertEquals("HTTPS://EXAMPLE.COM", sanitizeExternalUrl("HTTPS://EXAMPLE.COM"))

        assertNull(sanitizeExternalUrl(""))
        assertNull(sanitizeExternalUrl("   "))
        assertNull(sanitizeExternalUrl("javascript:alert(document.domain)"))
        assertNull(sanitizeExternalUrl("JavaScript:fetch('https://evil.example')"))
        assertNull(sanitizeExternalUrl("data:text/html,<script>alert(1)</script>"))
        assertNull(sanitizeExternalUrl("vbscript:msgbox(1)"))
        assertNull(sanitizeExternalUrl("file:///etc/passwd"))
        assertNull(sanitizeExternalUrl("/api/status"))
        assertNull(sanitizeExternalUrl("https://example.com/\r\nSet-Cookie:a=b"))
    }

    @Test
    fun `URL 参数传入 browser 路由时拒绝落地与自动跳转`() {
        assertEquals(
            WebTarget.App(AppRoute.Schedule),
            webTargetOf("browser?url=javascript%3Aalert(1)"),
        )
        assertEquals(
            WebTarget.App(AppRoute.Schedule),
            webTargetOf("browser?url=https%3A%2F%2Fevil.example"),
        )
        assertEquals(
            WebTarget.App(AppRoute.Schedule),
            webTargetOf("browser"),
        )
        // 合法页面路由仍正常解析
        assertEquals(WebTarget.App(AppRoute.EmptyRoom), webTargetOf("empty_room"))
        assertEquals(WebTarget.App(AppRoute.Lms(42)), webTargetOf("lms?courseId=42"))
    }
}
