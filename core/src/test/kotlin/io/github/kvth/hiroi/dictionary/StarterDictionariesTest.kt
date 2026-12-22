package io.github.kvth.hiroi.dictionary

import io.github.kvth.hiroi.dictionary.StarterDictionaries.Kind
import io.github.kvth.hiroi.dictionary.StarterDictionaries.Starter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StarterDictionariesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val db by lazy { DictionaryDb(File(temp.root, "dictionaries"), File(temp.root, "dictionaries.json"), { 0 }) { null } }

    private fun info(title: String, terms: Int = 0, kanji: Int = 0, frequencies: Int = 0) =
        DictionaryInfo(id = 1, title = title, revision = "1", terms = terms, meta = frequencies, kanji = kanji, frequencies = frequencies)

    private fun preselected(vararg installed: DictionaryInfo) = StarterDictionaries.preselected(installed.toList()).map { it.name }

    private fun starter(name: String) = StarterDictionaries.ALL.single { it.name == name }

    /** A small dictionary of [starter]'s kind, its title with a date after it, as Jitendex's has */
    private fun fake(starter: Starter): File = temp.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            put("index.json", """{"title":"${starter.name} [2026-12-01]","revision":"1","format":3}""")
            when (starter.kind) {
                Kind.WORDS, Kind.NAMES -> put("term_bank_1.json", """[["猫","ねこ","","",0,["cat"],1,""]]""")
                Kind.KANJI -> put("kanji_bank_1.json", """[["猫","ビョウ","ねこ","",["cat"],{}]]""")
                Kind.FREQUENCY -> put("term_meta_bank_1.json", """[["猫","freq",100]]""")
            }
        }
    }

    @Test
    fun tickedToBeginWith() {
        assertEquals(listOf("Jitendex", "JMnedict", "KANJIDIC", "JPDB"), preselected())
        // Another dictionary of the kind does as well, but one of names isn't one of words
        assertEquals(listOf("JMnedict", "KANJIDIC", "JPDB"), preselected(info("JMdict", terms = 10)))
        assertEquals(listOf("Jitendex", "KANJIDIC", "JPDB"), preselected(info("JMnedict [2026-12-01]", terms = 10)))
        assertEquals(listOf("Jitendex", "JMnedict", "KANJIDIC"), preselected(info("BCCWJ", frequencies = 10)))
    }

    @Test
    fun knowsThoseInstalled() {
        assertTrue(starter("Jitendex").isIn(listOf(info("Jitendex.org [2026-12-01]"))))
        assertFalse(starter("Jiten").isIn(listOf(info("Jitendex.org [2026-12-01]"))))
        assertTrue(starter("Jiten").isIn(listOf(info("Jiten"))))
        assertTrue(starter("JPDB").isIn(listOf(info("JPDBv2㋕"))))
        assertFalse(starter("JPDB").isIn(listOf(info("My JPDB"))))
    }

    @Test
    fun inTheirOrderWhicheverIsReadyFirst() {
        for (name in listOf("JPDB", "KANJIDIC", "Jiten", "Jitendex", "BCCWJ", "JMnedict")) {
            StarterDictionaries.import(db, starter(name), fake(starter(name))) {}
        }
        assertEquals(StarterDictionaries.ALL.map { "${it.name} [2026-12-01]" }, db.dictionaries().map { it.title })
        assertEquals(emptyList<Starter>(), StarterDictionaries.preselected(db.dictionaries()))
    }
}
