package com.xjtu.toolbox.bulletin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GithubRateLimitTest {
    private fun of(code: Int, remaining: String? = null, reset: String? = null, retryAfter: String? = null, body: String = "") =
        GithubRateLimit.of(code, remaining, reset, retryAfter, body, nowSeconds = 1_000)

    @Test
    fun onlyRateLimitResponsesCount() {
        assertNull(of(500))
        assertNull(of(403, body = "forbidden"))
        assertNotNull(of(429))
        assertNotNull(of(403, body = "API rate limit exceeded"))
    }

    /** 不足一分钟按一分钟说，免得提示「0 分钟后再试」。 */
    @Test
    fun waitRoundsUpToWholeMinutes() {
        assertEquals(1, of(429, retryAfter = "5")?.waitMinutes)
        assertEquals(2, of(403, remaining = "0", reset = "1061")?.waitMinutes)
        assertNull(of(403, remaining = "0", reset = "900")?.waitMinutes)
    }
}
