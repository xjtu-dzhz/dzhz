package com.xjtu.toolbox.agent

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest

class NetworkAgentImagesTest {
    private val url = "https://example.org/photo.png"
    private val png = ByteArrayOutputStream().also {
        ImageIO.write(BufferedImage(4, 7, BufferedImage.TYPE_INT_ARGB), "png", it)
    }.toByteArray()

    @Test fun rejectsInvalidLimitsAndUnsafeInputBeforeFetching() = runTest {
        val never: suspend (String, Long) -> ByteArray? = { _, _ -> throw AssertionError("unexpected fetch") }
        assertFailsWith<IllegalArgumentException> { NetworkAgentImageLoader(never, maxBytes = 0) }
        assertFailsWith<IllegalArgumentException> { NetworkAgentImageLoader(never, targetPx = 0) }
        assertFailsWith<IllegalArgumentException> { NetworkAgentImageLoader(never, maxCacheBytes = 0) }
        assertFailsWith<IllegalArgumentException> { NetworkAgentImageLoader(never, maxFailedEntries = -1) }
        val loader = NetworkAgentImageLoader(never)
        for (source in listOf("http://example.org/a", "file:///test", "https://user@example.org/", "https://ex ample.org/")) {
            assertNull(loader.load(source))
        }
    }

    @Test fun transientFetchFailuresAllowRetryAndSuccessfulDecodeIsCached() = runTest {
        var fetches = 0
        val loader = NetworkAgentImageLoader({ _, _ ->
            when (++fetches) {
                1 -> error("offline")
                2 -> throw Throwable("JS fetch error")
                3 -> null
                else -> png
            }
        })
        repeat(3) {
            assertNull(loader.load(url))
            assertFalse(loader.hasFailed(url))
        }
        val result = assertNotNull(loader.load(url))
        assertSame(result, loader.load(url))
        assertEquals(4, fetches)
    }

    @Test fun enforcesLimitEvenWhenFetcherReturnsAValidOversizedImageAndPropagatesCancellation() = runTest {
        val loader = NetworkAgentImageLoader({ _, _ -> png }, maxBytes = png.size.toLong() - 1)
        assertNull(loader.load(url))
        assertTrue(loader.hasFailed(url))
        val cancelled = NetworkAgentImageLoader({ _, _ -> throw CancellationException("gone") })
        assertFailsWith<CancellationException> { cancelled.load(url) }
        assertFalse(cancelled.hasFailed(url))
    }

    @Test fun oldestImagesLeaveWhenMemoryRunsOut() = runTest {
        // 每张 4×7，按每像素 4 字节算占 112 字节，只放得下两张
        val loader = NetworkAgentImageLoader({ _, _ -> png }, maxCacheBytes = 224)
        for (n in 1..3) assertNotNull(loader.load("https://example.org/$n.png"))
        assertNull(loader.cached("https://example.org/1.png"))
        assertNotNull(loader.cached("https://example.org/2.png"))
        assertNotNull(loader.cached("https://example.org/3.png"))
    }
}
