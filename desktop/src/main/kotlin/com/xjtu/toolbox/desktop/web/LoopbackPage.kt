package com.xjtu.toolbox.desktop.web

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors

/** 一份会随请求生成的内容。 */
internal class LoopbackBody(val bytes: ByteArray, val contentType: String) {
    constructor(text: String, contentType: String) : this(text.toByteArray(Charsets.UTF_8), contentType)
}

/**
 * 本机回环页：只绑 127.0.0.1 的随机端口，把一个页面（及它的几份资源）交给独立浏览器窗口显示。
 *
 * 防线：
 * - 路径第一段是每次随机的 256 位 token，对不上一律 404（别的本机进程猜不到）；
 * - `Host` 头必须正是 `127.0.0.1:端口`，否则 403（防 DNS rebinding）；
 * - 只有 [resources] 里列出的相对路径存在，路径穿越（`..`、反斜杠、编码绕过）一律 404；
 * - 不发任何 CORS 头；所有响应带 CSP、`nosniff`、`no-referrer`、`no-store`；
 * - 页面回传（[bridge]）只收 POST、正文不超过 [MAX_BODY] 字节。
 *
 * 为什么手写而不用 `com.sun.net.httpserver`：打包后的运行时镜像不一定带 jdk.httpserver 模块，
 * 这里只靠 java.base。
 *
 * @param resources 白名单：相对路径（入口页是空串）→ 现取的内容；参数是本次响应的 CSP nonce 与查询串
 * @param bridge 页面回传：`POST <token>/_bridge/<name>`，参数是正文、返回值是响应文本
 * @param csp 由 nonce 给出 `Content-Security-Policy` 头的内容
 */
internal class LoopbackPage(
    private val resources: Map<String, (nonce: String, query: String) -> LoopbackBody?>,
    private val bridge: Map<String, (body: String) -> String> = emptyMap(),
    private val csp: (nonce: String) -> String,
) : AutoCloseable {

    private val random = SecureRandom()
    private val server = ServerSocket(0, 32, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "loopback-page").apply { isDaemon = true } }

    /** 256 位随机，十六进制。 */
    val token: String = ByteArray(32).also(random::nextBytes).joinToString("") { "%02x".format(it) }
    val port: Int get() = server.localPort

    /** 浏览器要打开的地址（入口页）。[query] 形如 `dark=1`。 */
    fun url(query: String = ""): String = "http://127.0.0.1:$port/$token/" + if (query.isEmpty()) "" else "?$query"

    @Volatile
    private var closed = false

    fun start(): LoopbackPage {
        pool.execute {
            while (!closed) {
                val socket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                pool.execute { runCatching { socket.use { serve(it) } } }
            }
        }
        return this
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
        pool.shutdownNow()
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = READ_TIMEOUT_MS
        val input = socket.getInputStream().buffered()
        val out = socket.getOutputStream()
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) return respond(out, 400, "Bad Request")
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            if (headers.size >= MAX_HEADERS) return respond(out, 431, "Too Many Headers")
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        // 先验 Host：任何别的主机名（包括重绑定过来的域名）都不给看内容
        if (headers["host"] != "127.0.0.1:$port") return respond(out, 403, "Forbidden")

        val method = parts[0]
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "")
        val prefix = "/$token/"
        if (!tokenMatches(path, prefix)) return respond(out, 404, "Not Found")
        val rel = decode(path.substring(prefix.length)) ?: return respond(out, 404, "Not Found")

        if (rel.startsWith(BRIDGE_PREFIX)) {
            val handler = bridge[rel.removePrefix(BRIDGE_PREFIX)] ?: return respond(out, 404, "Not Found")
            if (method != "POST") return respond(out, 405, "Method Not Allowed")
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            if (length < 0 || length > MAX_BODY) return respond(out, 413, "Payload Too Large")
            val body = readBody(input, length).toString(Charsets.UTF_8)
            val reply = runCatching { handler(body) }.getOrElse { return respond(out, 500, "Internal Error") }
            return respond(out, 200, "OK", LoopbackBody(reply, "text/plain; charset=utf-8"))
        }

        val resource = resources[rel] ?: return respond(out, 404, "Not Found")
        if (method != "GET") return respond(out, 405, "Method Not Allowed")
        val nonce = Base64.getEncoder().withoutPadding().encodeToString(ByteArray(16).also(random::nextBytes))
        val body = resource(nonce, query) ?: return respond(out, 404, "Not Found")
        respond(out, 200, "OK", body, nonce)
    }

    private fun tokenMatches(path: String, prefix: String): Boolean {
        if (path.length < prefix.length) return false
        // 固定时间比较：不从响应时间里漏出 token 的前缀
        return MessageDigest.isEqual(
            path.substring(0, prefix.length).toByteArray(Charsets.UTF_8),
            prefix.toByteArray(Charsets.UTF_8),
        )
    }

    /** 百分号解码一次；含反斜杠、`..` 段、NUL 的都当不存在。 */
    private fun decode(raw: String): String? {
        val s = runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
        if ('\\' in s || '\u0000' in s || s.startsWith("/")) return null
        if (s.split('/').any { it == ".." || it == "." }) return null
        return s
    }

    private fun respond(out: java.io.OutputStream, status: Int, reason: String, body: LoopbackBody? = null, nonce: String = "") {
        val bytes = body?.bytes ?: ByteArray(0)
        val head = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: ${body?.contentType ?: "text/plain; charset=utf-8"}\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Content-Security-Policy: ${csp(nonce)}\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(bytes)
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > MAX_LINE) return null
        }
        return buf.toString(Charsets.ISO_8859_1)
    }

    private fun readBody(input: InputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(bytes, read, length - read)
            if (n < 0) break
            read += n
        }
        return bytes.copyOf(read)
    }

    companion object {
        const val MAX_BODY = 8 * 1024
        private const val MAX_LINE = 8 * 1024
        private const val MAX_HEADERS = 64
        private const val READ_TIMEOUT_MS = 5_000
        private const val BRIDGE_PREFIX = "_bridge/"
    }
}
