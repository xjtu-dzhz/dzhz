package com.xjtu.toolbox.notify

/** Windows Toast 的 XML 载荷。所有文本都转义：标题、正文来自教务与社区，不可信。 */
object ToastXml {

    /** 点击时用协议激活：`xjtu://…` 交给系统，由单实例通道送到已在运行的那份。 */
    fun build(notice: DesktopNotice): String {
        val n = notice.sanitized()
        val head = n.launch?.let { """ activationType="protocol" launch="${escape(it)}"""" }.orEmpty()
        val lines = listOf(n.title) + n.text.split('\n').filter { it.isNotBlank() }.take(2)
        val texts = lines.joinToString("") { "<text>${escape(it)}</text>" }
        return """<toast$head><visual><binding template="ToastGeneric">$texts</binding></visual></toast>"""
    }

    /** XML 转义，顺带去掉 XML 1.0 不允许的字符（孤立代理项、控制符）。 */
    fun escape(s: String): String = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '&' -> append("&amp;")
                c == '<' -> append("&lt;")
                c == '>' -> append("&gt;")
                c == '"' -> append("&quot;")
                c == '\'' -> append("&apos;")
                c.code < 0x20 && c != '\t' && c != '\n' && c != '\r' -> Unit
                c == '￾' || c == '￿' -> Unit
                c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> { append(c); append(s[i + 1]); i++ }
                c.isSurrogate() -> Unit
                else -> append(c)
            }
            i++
        }
    }
}
