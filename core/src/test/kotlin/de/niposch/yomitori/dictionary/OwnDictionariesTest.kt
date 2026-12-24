package de.niposch.yomitori.dictionary

import de.niposch.yomitori.dictionary.StarterDictionaries.Kind
import de.niposch.yomitori.language.Language
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class OwnDictionariesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var read = "de"
    private val db by lazy { DictionaryDb(File(temp.root, "dictionaries"), File(temp.root, "dictionaries.json"), { 0 }, { mapOf(0 to read) }) { null } }

    private fun info(title: String) = DictionaryInfo(id = 1, title = title, revision = "1", terms = 10, meta = 0, kanji = 0)

    private fun words(language: String, speaks: String, own: Boolean, installed: List<DictionaryInfo> = emptyList()) =
        StarterDictionaries.preselected(installed, StarterDictionaries.of(language, speaks, own)).filter { it.kind == Kind.WORDS }.map { "${it.name} ${it.into ?: "en"}" }

    private fun index(title: String, language: String, into: String) =
        JSONObject().put("title", title).put("revision", "1").put("format", 3).put("sourceLanguage", language).put("targetLanguage", into)

    @Test
    fun everyLanguageHasOneKnownByItsTitle() {
        for (language in Language.ALL) {
            val starter = StarterDictionaries.own(language.code)!!
            assertTrue(language.code, OwnDictionaries.coverage(language.code) in 1..100)
            val title = starter.asset?.let { asset ->
                ZipFile(File("../app/src/main/assets/$asset")).use { zip -> Yomitan.parseIndex(zip.getInputStream(zip.getEntry("index.json")).bufferedReader().readText()) }.title
            } ?: "wty-${language.code}-${language.code}"
            assertTrue(title, starter.isIn(listOf(info(title))))
            assertEquals(title, language.code, NativeDictionaries.into(title))
            for (own in listOf(true, false)) for (speaks in listOf("en", "de", "ja", language.code)) {
                val all = StarterDictionaries.of(language.code, speaks, own)
                assertEquals("${language.code} $speaks", all.size, all.map { it.id }.toSet().size)
                assertEquals(1, all.count { it.id == starter.id })
                if (own) assertEquals(starter.id, all.first { it.kind == Kind.WORDS }.id)
            }
        }
    }

    @Test
    fun comesBesideTheOthersOnlyIfWanted() {
        assertEquals(listOf("Wiktionary en"), words("de", "en", own = false))
        assertEquals(listOf("Wiktionary de", "Wiktionary en"), words("de", "en", own = true))
        assertEquals(listOf("Wiktionary es", "WikDict de", "Wiktionary en"), words("es", "de", own = true))
        assertEquals(listOf("Wiktionary ja", "JMdict de", "Jitendex en"), words("ja", "de", own = true))
        assertEquals(listOf("Korean Basic Dictionary ko", "Wiktionary en"), words("ko", "en", own = true))
        assertEquals(listOf("Wiktionary en", "Wiktionary translations de"), words("en", "de", own = true))
        // The one there already is no reason to do without English
        assertEquals(listOf("Wiktionary en"), words("de", "en", own = true, installed = listOf(info("wty-de-de"))))
    }

    /** Whichever is there first, and again once it isn't wanted any more */
    @Test
    fun comesFirstWhileWanted() {
        fun add(speaks: String, into: String, title: String) {
            val zip = temp.newFile()
            WordLists.write(zip, index(title, "de", into), sequenceOf(WordLists.Word("Hund", "", listOf(listOf("Tier")))))
            StarterDictionaries.import(db, StarterDictionaries.of("de", speaks, true).first { it.kind == Kind.WORDS && it.into == into }, zip, speaks, own = true) {}
        }
        fun order() = db.dictionaries(0).map { it.title }
        add("fr", "en", "wty-de-en")
        add("fr", "de", "wty-de-de")
        add("fr", "fr", "WikDict (de-fr)")
        assertEquals(listOf("wty-de-de", "WikDict (de-fr)", "wty-de-en"), order())
        StarterDictionaries.preferLanguage(db, "de", "fr", own = false)
        assertEquals("WikDict (de-fr)", order().first())
        StarterDictionaries.preferLanguage(db, "de", "en", own = false)
        assertEquals("wty-de-en", order().first())
        StarterDictionaries.preferLanguage(db, "de", "fr", own = true)
        assertEquals(listOf("wty-de-de", "WikDict (de-fr)", "wty-de-en"), order())
    }

    /** "Tier" typed is the word, not every animal the dictionary explains with it */
    @Test
    fun isNotSearchedByMeaning() {
        fun add(title: String, into: String, gloss: String) = temp.newFile().let { zip ->
            WordLists.write(zip, index(title, "de", into), sequenceOf(WordLists.Word("Hund", "", listOf(listOf(gloss)))))
            db.import(zip) {}
        }
        assertFalse(db.meaningSearchAvailableFor(add("wty-de-de", "de", "Tier, das bellt").id))
        assertTrue(db.meaningSearchAvailableFor(add("wty-de-en", "en", "dog").id))
        assertEquals("DE", db.languageTabs(enabledOnly = false)["wty-de-de"])
    }

    /** Sprang is springa the verb, though its noun (a slit) comes first in the dictionary; springor is the noun */
    @Test
    fun theFormSaysWhichPartOfSpeechComesFirst() {
        read = "sv"
        val starter = StarterDictionaries.own("sv")!!
        StarterDictionaries.import(db, starter, File("../app/src/main/assets/${starter.asset}").copyTo(File(temp.root, "sv.zip")), "en", own = true) {}
        val forms = temp.newFile()
        ZipOutputStream(forms.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("index.json"))
            zip.write(index("wty-sv-en", "sv", "en").toString().toByteArray())
            zip.putNextEntry(ZipEntry("term_bank_1.json"))
            zip.write("""[["sprang","","non-lemma","",0,[["springa",["past active indicative"]],["springa",["preterite"]]],0,""],["springor","","non-lemma","",0,[["springa",["nominative plural indefinite"]]],0,""]]""".toByteArray())
        }
        db.import(forms) {}
        val translator = Translator(db, language = { Language.of("sv") })
        fun first(text: String) = translator.lookUp(text, 0)!!.terms.first().let { it.expression + " " + it.entries.first().definitionTags }
        assertEquals("springa v", first("sprang"))
        assertEquals("springa n", first("springor"))
    }

    /** One that comes with the app is one that can be imported, with a word's senses in their order */
    @Test
    fun theOnesWithTheAppCanBeImported() {
        read = "uk"
        val starter = StarterDictionaries.own("uk")!!
        val info = StarterDictionaries.import(db, starter, File("../app/src/main/assets/${starter.asset}").copyTo(File(temp.root, "uk.zip")), "en", own = true) {}
        assertEquals("uk", info.language)
        val senses = db.withGlossaries(db.findTerms(listOf("вода"))).sortedByDescending { it.score }.flatMap { Meanings.senses(it.glossary) }
        assertTrue(senses.toString(), senses.first().startsWith("прозора, безбарвна рідина"))
    }
}
