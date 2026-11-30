package com.xjtu.toolbox.nav

/**
 * `xjtu://<host>?…` 深链的解析（三端共用；Android 的 Intent 入口与桌面的通知点击 / 命令行参数都走这里）。
 *
 * 输入一律按不可信处理：只认 scheme `xjtu`、host 在白名单里、总长有上限、不含控制字符；
 * 其余（含任何 `https://`、`file://`、带用户信息的地址）一律返回 null。
 */
object XjtuDeepLink {

    /** [prompt] 只有 `agent` 带；只是预填，不自动发送。 */
    data class Target(val route: AppRoute, val prompt: String? = null)

    private const val SCHEME = "xjtu"
    private const val MAX_LENGTH = 2048

    fun parse(raw: String): Target? {
        val text = raw.trim()
        if (text.length > MAX_LENGTH || text.any { it.code < 0x20 || it.code == 0x7f }) return null
        if (!text.startsWith("$SCHEME://", ignoreCase = true)) return null
        val rest = text.substring(SCHEME.length + 3).substringBefore('#')
        val host = rest.substringBefore('?').substringBefore('/').lowercase()
        if (host.isEmpty() || '@' in host || ':' in host) return null
        val query = queryOf(rest.substringAfter('?', ""))
        return when (host) {
            "agent" -> Target(AppRoute.Agent, query["q"]?.takeIf { it.isNotBlank() })
            "schedule", "course" -> Target(AppRoute.Schedule)
            "empty_room" -> Target(AppRoute.EmptyRoom)
            "campus_card" -> Target(AppRoute.CampusCard)
            "payment_code", "pay" -> Target(AppRoute.PaymentCode)
            "notification" -> Target(AppRoute.Notification)
            "score", "grade" -> Target(AppRoute.JwappScore)
            "lms" -> Target(AppRoute.Lms())
            "library" -> Target(AppRoute.Library)
            "inbox", "todo" -> Target(AppRoute.Inbox)
            "community" -> Target(AppRoute.Community)
            // 站内公告详情：只接受公告 id，由详情页按 id 从可信数据源查询，拒绝外部链接伪造标题/正文/外链。
            "notice_detail" -> query["id"]?.trim()?.takeIf { it.isNotEmpty() }?.let { Target(AppRoute.NoticeDetail(noticeId = it)) }
            else -> null
        }
    }

    /** 反向：通知点击要带的深链。只给白名单里的路由生成，`parse(linkFor(r))` 必得回 [r]。 */
    fun linkFor(route: AppRoute): String? {
        val host = when (route) {
            AppRoute.Schedule -> "schedule"
            AppRoute.Notification -> "notification"
            AppRoute.JwappScore -> "score"
            AppRoute.Library -> "library"
            AppRoute.Inbox -> "inbox"
            AppRoute.Community -> "community"
            AppRoute.Agent -> "agent"
            is AppRoute.Lms -> "lms"
            else -> return null
        }
        return "$SCHEME://$host"
    }

    private fun queryOf(raw: String): Map<String, String> =
        raw.split('&').filter { it.isNotEmpty() }.associate {
            it.substringBefore('=').let(::percentDecode) to it.substringAfter('=', "").let(::percentDecode)
        }

    /** 百分号解码（UTF-8），`+` 当空格；坏的转义原样保留。 */
    internal fun percentDecode(s: String): String {
        val out = ArrayList<Byte>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) { out.add(v.toByte()); i += 3; continue }
            }
            if (c == '+') out.add(' '.code.toByte()) else out.addAll(c.toString().encodeToByteArray().toList())
            i++
        }
        return out.toByteArray().decodeToString()
    }
}
