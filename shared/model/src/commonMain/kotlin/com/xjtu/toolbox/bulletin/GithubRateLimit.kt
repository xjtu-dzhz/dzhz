package com.xjtu.toolbox.bulletin

/** 检查更新时 GitHub 说访问太频繁。[waitMinutes] 是它要求等的分钟数，没说就是 null。 */
class GithubRateLimit private constructor(val waitMinutes: Long?) {
    companion object {
        /** 不是限流返回 null。参数依次是状态码，`X-RateLimit-Remaining`、`X-RateLimit-Reset`、`Retry-After` 三个响应头，和正文开头。 */
        fun of(code: Int, remaining: String?, reset: String?, retryAfter: String?, body: String, nowSeconds: Long): GithubRateLimit? {
            val limited = code == 429 || (code == 403 &&
                (remaining == "0" || retryAfter != null || body.contains("rate limit", ignoreCase = true)))
            if (!limited) return null
            val seconds = retryAfter?.toLongOrNull()?.takeIf { it > 0 }
                ?: reset?.toLongOrNull()?.takeIf { remaining == "0" && it > nowSeconds }?.minus(nowSeconds)
            return GithubRateLimit(seconds?.let { (it - 1) / 60 + 1 })
        }
    }
}
