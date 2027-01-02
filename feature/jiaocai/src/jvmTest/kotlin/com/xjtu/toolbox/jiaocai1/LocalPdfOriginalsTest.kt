package com.xjtu.toolbox.jiaocai1

import com.xjtu.toolbox.platform.keyValueStore
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalPdfOriginalsTest {
    private val id = "0123456789abcdef"
    private val ssno = LOCAL_PDF_PREFIX + id

    private class Folder : LocalPdfFiles {
        val names = mutableSetOf<String>()
        var stuck = false
        override fun exists(name: String) = name in names
        override fun move(from: String, to: String) {
            check(!stuck && names.remove(from))
            names += to
        }
        override fun delete(name: String) { names -= name }
    }

    private val folder = Folder()
    private val originals = LocalPdfOriginals(folder)
    private val shelf = JsonJiaocai1ShelfStore(keyValueStore("pdf-originals-test-${UUID.randomUUID()}"))

    private suspend fun import() = originals.add(id, "讲义.pdf", 3, 10, shelf) { folder.names += "$id.pdf" }

    @Test
    fun `书架那一行没删成，原件放回原处`() = runTest {
        import()
        assertFailsWith<IllegalStateException> { originals.remove(id, shelf) { error("写不进去") } }
        assertEquals(setOf("$id.pdf"), folder.names)
        assertTrue(originals.remove(id, shelf) { shelf.delete(ssno) })
        assertTrue(folder.names.isEmpty())
    }

    @Test
    fun `原件挪不动时书架不变`() = runTest {
        import()
        folder.stuck = true
        assertFalse(originals.remove(id, shelf) { shelf.delete(ssno) })
        assertNotNull(shelf.get(ssno))
    }

    @Test
    fun `删到一半被关掉，书架上还有就恢复，没有就清掉`() = runTest {
        import()
        folder.move("$id.pdf", "$id.pdf.removing")
        originals.recover(id, shelf)
        assertEquals(setOf("$id.pdf"), folder.names)

        shelf.delete(ssno)
        folder.move("$id.pdf", "$id.pdf.removing")
        originals.recover(id, shelf)
        assertTrue(folder.names.isEmpty())
        assertNull(shelf.get(ssno))
    }
}
