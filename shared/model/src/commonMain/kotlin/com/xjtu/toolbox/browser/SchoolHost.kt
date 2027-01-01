package com.xjtu.toolbox.browser

/** 学校根域名。子域（jwxt、ywtb、library……）都挂在它下面。 */
const val SCHOOL_ROOT = "xjtu.edu.cn"

/**
 * [host] 是否在学校域名白名单里：`xjtu.edu.cn` 本身或它的任意子域（大小写不敏感，容忍末尾的根点）。
 * 只做字符串后缀判定，`xjtu.edu.cn.evil.com`、`notxjtu.edu.cn`、`evilxjtu.edu.cn` 一概不认。
 */
fun isSchoolHost(host: String?): Boolean {
    val h = host?.trim()?.lowercase()?.removeSuffix(".") ?: return false
    if (h.isEmpty()) return false
    return h == SCHOOL_ROOT || h.endsWith(".$SCHOOL_ROOT")
}

/** 主机名后面只能是端口、路径、参数：`学校域名@别处`、夹着反斜杠的都不认。 */
private val WEB_PAGE = Regex("""https?://([A-Za-z0-9.-]+)(?::\d{1,5})?((?:[/?#].*)?)""", RegexOption.IGNORE_CASE)

/** 参数里又带着一个完整网址（转义过几层都算）：可能是学校的跳转页，会把人送到别的站。 */
private val NESTED_URL = Regex("""(?:[/\\]|%(?:25)*(?:2f|5c)){2}""", RegexOption.IGNORE_CASE)

/** [url] 是不是学校网站上的一页，不会借它跳去别的站。 */
fun isSchoolPage(url: String): Boolean {
    val (host, rest) = WEB_PAGE.matchEntire(url.trim())?.destructured ?: return false
    return isSchoolHost(host) && !NESTED_URL.containsMatchIn(rest)
}
