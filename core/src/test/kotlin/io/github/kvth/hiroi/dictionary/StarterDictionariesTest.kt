package io.github.kvth.hiroi.dictionary

import io.github.kvth.hiroi.dictionary.StarterDictionaries.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StarterDictionariesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val db by lazy { DictionaryDb(File(temp.root, "dictionaries"), File(temp.root, "dictionaries.json"), { 0 }) { null } }

    private fun info(terms: Int = 0, kanji: Int = 0, frequencies: Int = 0) =
        DictionaryInfo(id = 1, title = "x", revision = "1", terms = terms, meta = frequencies, kanji = kanji, frequencies = frequencies)

    private fun kinds(vararg installed: DictionaryInfo) = StarterDictionaries.missing(installed.toList()).map { it.kind }

    /** Writes a small dictionary of the kind [url] is for */
    private fun fake(url: String, file: File) {
        val starter = StarterDictionaries.ALL.single { it.url == url }
        ZipOutputStream(file.outputStream()).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            put("index.json", """{"title":"${starter.name}","revision":"1","format":3}""")
            when (starter.kind) {
                Kind.WORDS -> put("term_bank_1.json", """[["猫","ねこ","","",0,["cat"],1,""]]""")
                Kind.KANJI -> put("kanji_bank_1.json", """[["猫","ビョウ","ねこ","",["cat"],{}]]""")
                Kind.FREQUENCY -> put("term_meta_bank_1.json", """[["猫","freq",100]]""")
            }
        }
    }

    @Test
    fun onlyTheKindsThatAreMissing() {
        assertEquals(Kind.entries.toList(), kinds())
        assertEquals(listOf(Kind.KANJI, Kind.FREQUENCY), kinds(info(terms = 10)))
        assertEquals(listOf(Kind.WORDS), kinds(info(kanji = 10), info(frequencies = 10)))
        assertEquals(emptyList<Kind>(), kinds(info(terms = 1, kanji = 1), info(frequencies = 1)))
    }

    @Test
    fun installsAllOfThem() {
        StarterDictionaries.install(db, temp.root, { _, _, _ -> }, { _, _ -> }) { url, file, _ -> fake(url, file) }
        assertEquals(listOf("Jitendex", "KANJIDIC", "JPDB"), db.dictionaries().map { it.title })
        assertTrue(StarterDictionaries.missing(db.dictionaries()).isEmpty())
        assertTrue(!File(temp.root, "starter.zip").exists())
    }

    @Test
    fun goesOnAfterAFailedDownload() {
        val asked = mutableListOf<String>()
        fun install(fail: Kind?) = StarterDictionaries.install(db, temp.root, { _, _, _ -> }, { _, _ -> }) { url, file, _ ->
            val starter = StarterDictionaries.ALL.single { it.url == url }
            asked += starter.name
            if (starter.kind == fail) throw IOException("no connection")
            fake(url, file)
        }
        assertThrows(IOException::class.java) { install(fail = Kind.KANJI) }
        assertEquals(listOf("Jitendex"), db.dictionaries().map { it.title })
        install(fail = null)
        // Jitendex isn't downloaded again
        assertEquals(listOf("Jitendex", "KANJIDIC", "KANJIDIC", "JPDB"), asked)
        assertEquals(3, db.dictionaries().size)
    }
}
