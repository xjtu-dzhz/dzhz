package com.xjtu.toolbox.library

import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.util.JournalClock
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryLogKeepTest {
    private val previous = keyValueStoreRootOverride

    @BeforeTest fun setUp() { keyValueStoreRootOverride = Files.createTempDirectory("library-log-").toFile() }
    @AfterTest fun tearDown() { keyValueStoreRootOverride = previous }

    @Test
    fun `次年底重算年度札记时，前一年年初的预约和状态还在`() {
        val day = 24L * 3600 * 1000
        val january = 1_799_200_000_000L // 2027-01
        val nextDecember = january + 700 * day
        JournalClock.checked(nextDecember, nextDecember)
        LibraryLog.recordCards("keep", listOf(LibraryCard("2027-01-06", seat = "A1")))
        LibraryLog.recordStatus("keep", "三楼", "A1", "使用中", now = january)
        LibraryLog.recordCards("keep", listOf(LibraryCard("2028-12-06", seat = "B2")))
        LibraryLog.recordStatus("keep", "三楼", "B2", "使用中", now = nextDecember)
        assertEquals(listOf("A1", "B2"), LibraryLog.readCards("keep").map { it.seat })
        assertEquals(listOf("A1", "B2"), LibraryLog.readMarks("keep").map { it.seat })
    }
}
