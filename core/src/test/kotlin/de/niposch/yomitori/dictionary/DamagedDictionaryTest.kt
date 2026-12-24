package de.niposch.yomitori.dictionary

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/** A phone that loses power can leave a dictionary's file cut short, empty or with zeros in it: the others go on working */
class DamagedDictionaryTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** Where the dictionaries and their list are now */
    private var root = File("")
    private val folder get() = File(root, "dictionaries")

    private fun open() = DictionaryDb(folder, File(root, "dictionaries.json"), { 0 }, { mapOf(0 to "de") }) { null }

    private fun zip(title: String, gloss: String, revision: String = "1") = temp.newFile().also { zip ->
        val index = JSONObject().put("title", title).put("revision", revision).put("format", 3).put("sourceLanguage", "de").put("targetLanguage", "en")
        // Enough for several blocks of glossaries
        WordLists.write(zip, index, sequenceOf(WordLists.Word("Hund", "", listOf(listOf(gloss)))) + (1..3000).asSequence().map { WordLists.Word("Wort$it", "", listOf(listOf("word $it ${it * 7919}"))) })
    }

    /** All of it somewhere else, as Windows can't change files a db has open; opened again */
    private fun moved(change: () -> Unit = {}): DictionaryDb {
        val to = temp.newFolder()
        root.copyRecursively(to, overwrite = true)
        root = to
        change()
        return open()
    }

    private val first get() = File(folder, JSONObject(File(root, "dictionaries.json").readText()).getJSONArray("dictionaries").getJSONObject(0).getString("file"))

    /** A db with wty-de-en and a second dictionary, and the first one's file changed by [damage] while the app wasn't running */
    private fun damaged(damage: (File) -> Unit): DictionaryDb {
        root = temp.newFolder()
        open().apply {
            import(zip("wty-de-en", "dog")) {}
            import(zip("Zweites", "hound")) {}
        }
        return moved { damage(first) }
    }

    private fun DictionaryDb.glosses(word: String) = withGlossaries(findTerms(listOf(word))).map { it.dictionary to it.glossary }

    private fun cut(file: File, to: Long) = RandomAccessFile(file, "rw").use { it.setLength(to) }

    @Test
    fun othersAreFoundWithoutIt() {
        val ways = mapOf<String, (File) -> Unit>(
            "cut short" to { f -> cut(f, f.length() / 2) },
            "without its last bytes" to { f -> cut(f, f.length() - 1) },
            "empty" to { f -> cut(f, 0) },
            "zeros" to { f -> f.writeBytes(ByteArray(f.length().toInt())) },
        )
        for ((way, damage) in ways) {
            val db = damaged(damage)
            assertEquals(way, listOf("wty-de-en"), db.damaged().ifEmpty { db.glosses("Hund"); db.damaged() }.map { it.title })
            assertEquals(way, listOf("Zweites"), db.glosses("Hund").map { it.first })
            assertEquals(way, listOf("Zweites"), db.intact().map { it.title })
            assertEquals(way, 2, db.dictionaries().size)
            assertFalse(way, db.meaningSearchAvailableFor(db.damaged().single().id))
            assertTrue(way, db.findTermsByMeaning("hound", 5).isNotEmpty())
        }
    }

    @Test
    fun aMissingFileIsDamagedToo() {
        assertEquals(listOf("wty-de-en"), damaged { it.delete() }.damaged().map { it.title })
    }

    /** What the start can't see, as it reads little of each file, a lookup finds */
    @Test
    fun isFoundInALookup() {
        val db = damaged { f -> RandomAccessFile(f, "rw").use { it.seek(512); it.write(ByteArray(20_000)) } }
        val told = ArrayList<String>()
        db.onDamaged = { title, _ -> told += title }
        assertTrue(db.damaged().isEmpty())
        assertEquals("[]", db.glosses("Hund").single { it.first == "wty-de-en" }.second)
        assertEquals(listOf("wty-de-en"), told)
        assertEquals(listOf("Zweites"), db.glosses("Hund").map { it.first })
    }

    /** Downloading it again puts the new one in its place, switched off if it was */
    @Test
    fun importingItAgainReplacesIt() {
        val db = damaged { f -> cut(f, 700) }
        val id = db.damaged().single().id
        val file = first
        db.setEnabled(id, false)
        val starter = StarterDictionaries.of("de", "en").first { it.kind == StarterDictionaries.Kind.WORDS }
        assertFalse(starter.isIn(db.intact()))
        StarterDictionaries.import(db, starter, zip("wty-de-en", "dog", "2")) {}
        assertEquals(listOf("wty-de-en" to "2", "Zweites" to "1"), db.dictionaries().map { it.title to it.revision })
        assertTrue(db.damaged().isEmpty())
        assertFalse(db.dictionaries().first().enabled)
        db.setEnabled(db.dictionaries().first().id, true)
        assertEquals(listOf("wty-de-en", "Zweites"), db.glosses("Hund").map { it.first })
        assertFalse(file.exists())
        // One that's fine isn't imported twice
        assertThrows(IllegalArgumentException::class.java) { db.import(zip("wty-de-en", "dog")) {} }
        assertEquals(listOf("wty-de-en", "Zweites"), open().intact().map { it.title })
    }

    /** What's made from a dictionary beside it is made again */
    @Test
    fun damagedSuffixKeysAreMadeAgain() {
        damaged {}.findTermsByAffix("und", true, 5)
        val db = moved { File(first.path + ".rev").let { cut(it, it.length() / 2) } }
        assertTrue(db.damaged().isEmpty())
        assertEquals(listOf("Hund", "Hund"), db.findTermsByAffix("und", true, 5).map { it.expression })
    }
}
