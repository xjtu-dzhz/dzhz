package com.xjtu.toolbox.attendance

/**
 * 人脸签到网页的准入规则，各端同一份。
 *
 * - 只认 HTTPS 默认端口（写不写 `:443` 都行），不接受账号信息、反斜杠、空白、控制字符、百分号编码和 `.`、`..` 路径段。
 * - 主框架只能在考勤站的学生页、认证落地页和学校统一认证之间跳转。
 * - 相机只给考勤站、且当前在前台已加载完的学生页；登录页和同站其他业务不能申请，也不注入脚本。
 */
object FaceCheckInPolicy {
    const val ORIGIN = "https://bk-kq.xjtu.edu.cn"
    const val HOST = "bk-kq.xjtu.edu.cn"
    val LOGIN_HOSTS: Set<String> = setOf("login.xjtu.edu.cn", "cas.xjtu.edu.cn")
    val navigationOrigins: List<String> = listOf(ORIGIN) + LOGIN_HOSTS.map { "https://$it" }

    private val HOST_PATTERN = Regex("^[a-z0-9-]+(?:\\.[a-z0-9-]+)+$")
    private const val MAX_URL_LENGTH = 8192

    private fun secureTarget(url: String?): Pair<String, String>? {
        if (url == null || url.isEmpty() || url.length > MAX_URL_LENGTH) return null
        if (url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val rest = url.substring(8).substringBefore('?').substringBefore('#')
        val authority = rest.substringBefore('/')
        if (authority.isEmpty() || '@' in authority) return null
        val host = authority.lowercase().removeSuffix(":443")
        if (':' in host || !HOST_PATTERN.matches(host)) return null
        val rawPath = "/" + rest.substringAfter('/', "")
        if ('%' in rawPath || '\\' in rawPath) return null
        if (rawPath.split('/').any { it == "." || it == ".." }) return null
        return host to rawPath
    }

    fun isNavigationAllowed(url: String?): Boolean {
        val (host, path) = secureTarget(url) ?: return false
        return when (host) {
            HOST -> path == "/student-h5" || path == "/studenth5" ||
                path.startsWith("/studenth5/") || path.startsWith("/sa/auth/cas/")
            in LOGIN_HOSTS -> true
            else -> false
        }
    }

    fun isLoginPage(url: String?): Boolean {
        val (host, path) = secureTarget(url) ?: return false
        return host in LOGIN_HOSTS ||
            (host == HOST && (path.startsWith("/sa/auth/cas/") || path.startsWith("/studenth5/login")))
    }

    fun isStudentPage(url: String?): Boolean {
        val (host, path) = secureTarget(url) ?: return false
        return host == HOST && path.startsWith("/studenth5/student/")
    }

    fun isExactFaceOrigin(origin: String?): Boolean {
        if (origin == null || origin.isEmpty() || origin.length > MAX_URL_LENGTH) return false
        if (origin.any { it.isWhitespace() || it.isISOControl() || it == '\\' || it == '?' || it == '#' }) return false
        val (host, path) = secureTarget(origin) ?: return false
        return host == HOST && (path == "/" || path.isEmpty())
    }

    fun canRequestCamera(
        origin: String?,
        pageUrl: String?,
        foreground: Boolean,
        current: Boolean,
        committed: Boolean,
        hasFailure: Boolean,
    ): Boolean = foreground && current && committed && !hasFailure &&
        isExactFaceOrigin(origin) && !isLoginPage(pageUrl) && isStudentPage(pageUrl)

    fun canInjectFaceScript(
        pageUrl: String?,
        foreground: Boolean,
        current: Boolean,
        committed: Boolean,
        hasFailure: Boolean,
    ): Boolean = foreground && current && committed && !hasFailure &&
        !isLoginPage(pageUrl) && isStudentPage(pageUrl)
}
