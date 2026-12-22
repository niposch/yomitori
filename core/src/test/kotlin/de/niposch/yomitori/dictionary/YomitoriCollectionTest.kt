package de.niposch.yomitori.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class YomitoriCollectionTest {
    @Test
    fun listsTheDictionariesInTheirOrderWithTheirSwitches() {
        val items = listOf(
            YomitoriCollection.Item("Jitendex", YomitoriCollection.path(1), true),
            YomitoriCollection.Item("JPDB", YomitoriCollection.path(2), false),
        )
        assertEquals(items, YomitoriCollection.items(YomitoriCollection.manifest(items)))
        assertEquals("dictionaries/2.hd", items[1].path)
    }

    @Test
    fun refusesOtherFilesAndNewerCollections() {
        assertThrows(IllegalArgumentException::class.java) { YomitoriCollection.items("""{"formatName":"dexie"}""") }
        assertThrows(IllegalArgumentException::class.java) { YomitoriCollection.items("""{"hiroiDictionaries":${YomitoriCollection.VERSION + 1}}""") }
        // Collections of SQLite files, before Yomitori's own format
        assertThrows(IllegalArgumentException::class.java) { YomitoriCollection.items("""{"hiroiDictionaries":1}""") }
    }

    private fun zip(vararg names: String): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                zip.write("{}".toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    @Test
    fun aCollectionIsToldByItsFirstEntryAndReadFromTheStart() {
        val input = ByteArrayInputStream(zip(YomitoriCollection.MANIFEST, YomitoriCollection.path(1)))
        assertTrue(YomitoriCollection.isCollection(input))
        // Still at the start: the manifest is the first entry read
        assertEquals(YomitoriCollection.MANIFEST, ZipInputStream(input).nextEntry?.name)
        assertFalse(YomitoriCollection.isCollection(ByteArrayInputStream(zip("index.json", "term_bank_1.json"))))
        assertFalse(YomitoriCollection.isCollection(ByteArrayInputStream(zip(YomitoriCollection.path(1), YomitoriCollection.MANIFEST))))
        assertFalse(YomitoriCollection.isCollection(ByteArrayInputStream("not a zip at all, but long enough to have a header".toByteArray())))
        assertFalse(YomitoriCollection.isCollection(ByteArrayInputStream(ByteArray(0))))
    }
}
