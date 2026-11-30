package com.xjtu.toolbox.desktop.web

/**
 * 学期总结的桌面载体：生成好的 HTML（自带全部样式与脚本，不引外部资源）原样放进回环页，
 * 只给入口一个路径；页面里那段内联脚本按 CSP nonce 放行，其余脚本一概不执行。
 */
internal class TermReportPage(private val html: String) : AutoCloseable {

    private val loopback = LoopbackPage(
        resources = mapOf("" to { nonce: String, _: String -> LoopbackBody(withNonce(html, nonce), "text/html; charset=utf-8") }),
        csp = { nonce ->
            "default-src 'none'; script-src 'nonce-$nonce'; style-src 'unsafe-inline'; img-src data:; font-src data:; " +
                "base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
        },
    ).start()

    fun url(): String = loopback.url()

    override fun close() = loopback.close()

    companion object {
        /** 给每一段内联脚本带上 nonce。 */
        internal fun withNonce(html: String, nonce: String): String =
            html.replace("<script>", "<script nonce=\"$nonce\">")
    }
}
