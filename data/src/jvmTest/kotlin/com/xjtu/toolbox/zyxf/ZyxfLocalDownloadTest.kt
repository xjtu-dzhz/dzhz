package com.xjtu.toolbox.zyxf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ZyxfLocalDownloadTest {
    private val entry = ZyxfApi.Entry(id = 42, name = "讲义.pdf", isFolder = false, sizeBytes = 2048)
    private val legacy = ZyxfLocalFile(null, entry.name, entry.sizeBytes, "legacy")

    @Test
    fun matchesFileIdBeforeLegacyMetadataEvenIfTheSavedNameDiffers() {
        val exact = ZyxfLocalFile(entry.id, "讲义 (1).pdf", entry.sizeBytes, "exact")
        assertEquals(exact, listOf(legacy, exact).findZyxfDownload(entry))
    }

    @Test
    fun matchesOnlyUnambiguousLegacyRecordsWithKnownSize() {
        val otherFile = legacy.copy(id = 43, ref = "different-id")
        assertEquals(legacy, listOf(otherFile, legacy).findZyxfDownload(entry))
        assertNull(listOf(otherFile).findZyxfDownload(entry))
        assertNull(listOf(legacy, legacy.copy(ref = "another-copy")).findZyxfDownload(entry))
        assertNull(listOf(legacy.copy(size = 0)).findZyxfDownload(entry))
    }
}
