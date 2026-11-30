package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.desktop.web.AppWindow
import com.xjtu.toolbox.desktop.web.LoopbackBody
import com.xjtu.toolbox.desktop.web.LoopbackPage
import java.io.File
import java.net.ConnectException
import java.net.InetAddress
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 回环页的防线：token、Host、白名单与路径穿越、安全头、回传、关闭。 */
class LoopbackPageJvmTest {

    private class Reply(val status: Int, val headers: Map<String, String>, val body: String)

    private fun page(received: MutableList<String> = mutableListOf()) = LoopbackPage(
        resources = mapOf(
            "" to { nonce: String, query: String -> LoopbackBody("<script nonce=\"$nonce\"></script>$query", "text/html; charset=utf-8") },
            "img/a.webp" to { _: String, _: String -> LoopbackBody(byteArrayOf(1, 2, 3), "image/webp") },
        ),
        bridge = mapOf("score" to { body: String -> received += body; "ok" }),
        csp = { nonce -> "default-src 'none'; script-src 'self' 'nonce-$nonce'" },
    ).start()

    /** 原样发一份请求（HttpURLConnection 不让改 Host 头）。 */
    private fun raw(port: Int, request: String): Reply {
        Socket(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port).use { s ->
            s.soTimeout = 5_000
            val crlf = "\r\n"
            val sent = request.replaceFirst(crlf, crlf + "Connection: close" + crlf)
            s.getOutputStream().apply { write(sent.toByteArray(Charsets.ISO_8859_1)); flush() }
            val text = s.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            val head = text.substringBefore("\r\n\r\n")
            val lines = head.split("\r\n")
            val headers = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            return Reply(lines[0].split(' ')[1].toInt(), headers, text.substringAfter("\r\n\r\n", ""))
        }
    }

    private fun get(p: LoopbackPage, path: String, host: String = "127.0.0.1:${p.port}") =
        raw(p.port, "GET $path HTTP/1.1\r\nHost: $host\r\n\r\n")

    @Test
    fun `正确的 token 与 Host 拿到页面，并带上全套安全头`() = page().use { p ->
        val r = get(p, "/${p.token}/?dark=1")
        assertEquals(200, r.status)
        assertTrue(r.body.endsWith("dark=1"))
        val nonce = Regex("nonce=\"([^\"]+)\"").find(r.body)!!.groupValues[1]
        assertTrue("'nonce-$nonce'" in r.headers.getValue("content-security-policy"))
        assertEquals("nosniff", r.headers["x-content-type-options"])
        assertEquals("no-referrer", r.headers["referrer-policy"])
        assertEquals("no-store", r.headers["cache-control"])
        assertNull(r.headers["access-control-allow-origin"], "不开 CORS")
        assertEquals(3, get(p, "/${p.token}/img/a.webp").body.length)
    }

    @Test
    fun `token 不对 404，且不泄露页面`() = page().use { p ->
        assertEquals(404, get(p, "/wrong-token/").status)
        assertEquals(404, get(p, "/").status)
        assertEquals(404, get(p, "/${p.token.dropLast(1)}x/").status)
    }

    @Test
    fun `Host 头不是回环地址加端口 403（防 DNS rebinding）`() = page().use { p ->
        assertEquals(403, get(p, "/${p.token}/", host = "evil.example.com").status)
        assertEquals(403, get(p, "/${p.token}/", host = "evil.example.com:${p.port}").status)
        assertEquals(403, get(p, "/${p.token}/", host = "localhost:${p.port}").status)
        // 没有 Host 头：JDK 的 HttpServer 可能先判 400（不同平台/版本不一致），都算拒绝
        val noHost = raw(p.port, "GET /${p.token}/ HTTP/1.1\r\n\r\n").status
        assertTrue(noHost == 403 || noHost == 400, "缺 Host 应当被拒：$noHost")
    }

    @Test
    fun `路径穿越与白名单之外的路径都是 404`() = page().use { p ->
        listOf(
            "/${p.token}/../etc/passwd", "/${p.token}/img/../../x", "/${p.token}/%2e%2e/x",
            "/${p.token}/img%2f..%2f..%2fx", "/${p.token}/..%5cx", "/${p.token}/img${'\\'}a.webp",
            "/${p.token}//etc/passwd", "/${p.token}/not-listed.js", "/${p.token}/img/",
        ).forEach { val s = get(p, it).status; assertTrue(s == 404 || s == 400, "应当被拒（404，或 JDK 先判成 400）：$it → $s") }
    }

    @Test
    fun `页面回传只收 POST，正文原样交给处理函数，过大 413`() {
        val got = mutableListOf<String>()
        page(got).use { p ->
            val ok = raw(p.port, "POST /${p.token}/_bridge/score HTTP/1.1\r\nHost: 127.0.0.1:${p.port}\r\nContent-Length: 3\r\n\r\n123")
            assertEquals(200, ok.status)
            assertEquals("ok", ok.body)
            assertEquals(listOf("123"), got)
            assertEquals(405, get(p, "/${p.token}/_bridge/score").status)
            assertEquals(404, raw(p.port, "POST /${p.token}/_bridge/nope HTTP/1.1\r\nHost: 127.0.0.1:${p.port}\r\nContent-Length: 0\r\n\r\n").status)
            val big = raw(p.port, "POST /${p.token}/_bridge/score HTTP/1.1\r\nHost: 127.0.0.1:${p.port}\r\nContent-Length: ${LoopbackPage.MAX_BODY + 1}\r\n\r\n" + "a".repeat(LoopbackPage.MAX_BODY + 1))
            assertEquals(413, big.status)
            assertEquals(listOf("123"), got, "过大的正文不进处理函数")
        }
    }

    @Test
    fun `关闭之后连不上`() {
        val p = page()
        val port = p.port
        assertEquals(200, get(p, "/${p.token}/").status)
        p.close()
        assertFailsWith<ConnectException> {
            Socket(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port).close()
        }
    }

    @Test
    fun `只绑回环地址、token 至少 128 位且每次不同`() {
        page().use { a ->
            page().use { b ->
                assertTrue(a.token.length >= 32 && a.token.all { it in "0123456789abcdef" })
                assertTrue(a.token != b.token)
                assertTrue(a.url().startsWith("http://127.0.0.1:${a.port}/${a.token}/"))
            }
        }
    }

    @Test
    fun `找浏览器：Windows 按常见安装路径与注册表，Linux 按 PATH，没有就 null`() {
        val bs = '\\'
        // 与实现同一拼法：根目录 + 相对段。宿主不是 Windows 时 File 用 '/' 连接，期望值也要这样拼才对得上
        val edge = File(File("C:${bs}Program Files (x86)"), "Microsoft${bs}Edge${bs}Application${bs}msedge.exe")
        val env = mapOf("ProgramFiles(x86)" to "C:${bs}Program Files (x86)", "ProgramFiles" to "C:${bs}Program Files")
        assertEquals(edge, AppWindow.findBrowser("windows 11", env::get, { it == edge }) { null })
        val custom = File("D:${bs}Apps${bs}Chrome${bs}chrome.exe")
        assertEquals(
            custom,
            AppWindow.findBrowser("windows 11", env::get, { it == custom }) { key -> if ("chrome.exe" in key && key.startsWith("HKLM")) custom.path else null },
        )
        val chromium = File("/usr/bin/chromium")
        assertEquals(chromium, AppWindow.findBrowser("linux", mapOf("PATH" to "/opt/bin" + File.pathSeparator + "/usr/bin")::get, { it == chromium }))
        assertNull(AppWindow.findBrowser("linux", mapOf("PATH" to "/usr/bin")::get, { false }))
    }
}
