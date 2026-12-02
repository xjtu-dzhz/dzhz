package com.xjtu.toolbox.zyxf

import androidx.compose.runtime.snapshotFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ZyxfLocalDownloadTest {
    private val entry = ZyxfApi.Entry(id = 42, name = "讲义.pdf", isFolder = false, sizeBytes = 2048)

    @Test
    fun looksUpByIdAndDropsAReferenceThatFailsToOpen() = runBlocking {
        val viewModel = ZyxfBrowseViewModel(object : ZyxfBrowseHost {
            override val saver: ZyxfSaver get() = error("Download must not start")
            override val share = null
            override fun downloadedFiles() = mapOf(42 to "unavailable", 43 to "other")
        })

        viewModel.refreshDownloadedFiles()
        assertNull(viewModel.downloadedRef(entry.copy(id = 44)))
        assertEquals("unavailable", viewModel.downloadedRef(entry))
        assertFalse(viewModel.openDownloaded(entry))
        assertNull(viewModel.downloadedRef(entry))
        assertEquals("other", viewModel.downloadedRef(entry.copy(id = 43)))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aThrowingSaverDoesNotBlockRetryOrShareAnExistingReference() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            val attempts = AtomicInteger()
            val shares = AtomicInteger()
            val viewModel = ZyxfBrowseViewModel(object : ZyxfBrowseHost {
                override val saver: ZyxfSaver
                    get() {
                        attempts.incrementAndGet()
                        throw IOException("Could not create saver")
                    }
                override val share: (ZyxfApi.Entry, String) -> Unit = { _, _ -> shares.incrementAndGet() }
                override fun downloadedFiles() = mapOf(entry.id to "cached")
            })
            viewModel.refreshDownloadedFiles()

            viewModel.share(entry)
            withTimeout(5_000) { snapshotFlow { viewModel.stateFor(entry) }.first { it == ZYXF_DOWNLOAD_FAILED } }
            assertEquals(1, attempts.get())
            assertEquals(0, shares.get())
            assertEquals("cached", viewModel.downloadedRef(entry))

            viewModel.download(entry)
            withTimeout(5_000) { snapshotFlow { viewModel.stateFor(entry) }.first { it == ZYXF_DOWNLOAD_FAILED } }
            assertEquals(2, attempts.get())
        } finally {
            Dispatchers.resetMain()
        }
    }
}
