package de.niposch.yomitori.dictionary

import de.niposch.yomitori.dictionary.StarterDictionaries.Kind
import de.niposch.yomitori.dictionary.StarterDictionaries.Starter
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.translation.TargetLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class NativeDictionariesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val db by lazy { DictionaryDb(File(temp.root, "dictionaries"), File(temp.root, "dictionaries.json"), { 0 }, { mapOf(0 to "ja", 1 to "es") }) { null } }

    private fun words(language: String, speaks: String) = StarterDictionaries.preselected(emptyList(), StarterDictionaries.of(language, speaks))
        .filter { it.kind == Kind.WORDS }.map { "${it.name} ${it.into ?: "en"}" }

    private fun info(title: String) = DictionaryInfo(id = 1, title = title, revision = "1", terms = 10, meta = 0, kanji = 0)

    /** Imports a dictionary of one word titled as [starter]'s is */
    private fun add(starter: Starter, title: String, speaks: String = "de") {
        val zip = temp.newFile()
        WordLists.write(zip, org.json.JSONObject().put("title", title).put("revision", "1").put("format", 3), sequenceOf(WordLists.Word("gato", "", listOf(listOf("x")))))
        StarterDictionaries.import(db, starter, zip, speaks) {}
    }

    @Test
    fun theMainLanguageFirstAndEnglishBeside() {
        assertEquals(listOf("JMdict de", "Jitendex en"), words("ja", "de"))
        assertEquals(listOf("WikDict de", "Wiktionary en"), words("es", "de"))
        assertEquals(listOf("HanDeDict de", "CC-CEDICT zh"), words("zh", "de").map { it.replace("CC-CEDICT en", "CC-CEDICT zh") })
        assertEquals(listOf("Korean Basic Dictionary vi", "Wiktionary en"), words("ko", "vi"))
        assertEquals(listOf("Wiktionary translations ar", "Wiktionary en"), words("en", "ar"))
        // None for the two
        assertEquals(listOf("Wiktionary en"), words("ko", "de"))
        assertEquals(listOf("Jitendex en"), words("ja", "en"))
        // English there already is no reason not to get the other
        val more = StarterDictionaries.preselected(listOf(info("Jitendex.org [2026-12-01]")), StarterDictionaries.of("ja", "de")).filter { it.kind == Kind.WORDS }
        assertEquals(listOf("JMdict"), more.map { it.name })
        // Nor is the other a reason to do without English
        val english = StarterDictionaries.preselected(listOf(info("JMdict (German) [2026-12-01]")), StarterDictionaries.of("ja", "de")).filter { it.kind == Kind.WORDS }
        assertEquals(listOf("Jitendex"), english.map { it.name })
    }

    @Test
    fun saysHowMuchIsCovered() {
        assertEquals(87, NativeDictionaries.coverage("es", "de"))
        assertEquals(99, NativeDictionaries.coverage("ja", "de"))
        assertEquals(0, NativeDictionaries.coverage("ko", "de"))
        assertNull(NativeDictionaries.coverage("es", "en"))
        assertNull(NativeDictionaries.coverage("es", "es"))
        for (language in Language.ALL) for (main in TargetLanguage.ALL) {
            val native = NativeDictionaries.of(language.code, main.code)
            val pair = "${language.code}-${main.code}"
            // What's offered is known by its title, and has its share measured
            assertEquals(pair, native.any { it.kind == Kind.WORDS }, (NativeDictionaries.coverage(language.code, main.code) ?: 0) > 0)
            val all = StarterDictionaries.of(language.code, main.code)
            assertEquals(pair, all.size, all.map { it.id }.toSet().size)
            for (starter in native) if (starter.format != StarterDictionaries.Format.YOMITAN) {
                val title = WordLists.index(starter, "1").getString("title")
                assertTrue(title, starter.isIn(listOf(info(title))))
                assertEquals(title, main.code, NativeDictionaries.into(title))
            }
        }
    }

    @Test
    fun knowsTheLanguageByTheTitle() {
        assertEquals("de", NativeDictionaries.into("JMdict (German) [2026-12-24]"))
        assertEquals("zh", NativeDictionaries.into("wty-en-cmn-gloss"))
        assertEquals("en", NativeDictionaries.into("wty-es-en"))
        assertNull(NativeDictionaries.into("大辞林"))
        assertEquals("Wiktionary", NativeDictionaries.source("wty-es-en"))
        assertEquals("Jitendex", NativeDictionaries.source("Jitendex.org [2026-12-24]"))
        assertEquals("JMdict", NativeDictionaries.source("JMdict (German) [2026-12-24]"))
    }

    @Test
    fun comesFirstWhicheverIsReadyFirstAndWhereItsLanguageIsRead() {
        fun starter(speaks: String, into: String) = StarterDictionaries.of("es", speaks).first { it.kind == Kind.WORDS && it.into == into }
        fun order() = db.dictionaries(1).map { it.title }.filter { !it.startsWith("Word") }
        // The frequency list's place is no reason to put English before the main language
        val frequency = StarterDictionaries.of("es", "de").single { it.kind == Kind.FREQUENCY }
        add(frequency, "Word frequency (es)")
        add(starter("de", "de"), "WikDict (es-de)")
        add(starter("de", "en"), "wty-es-en")
        assertEquals(listOf("WikDict (es-de)", "wty-es-en"), order())
        db.dictionaries().forEach { db.delete(it.id) }
        add(starter("de", "en"), "wty-es-en")
        add(starter("de", "de"), "WikDict (es-de)")
        assertEquals(listOf("WikDict (es-de)", "wty-es-en"), order())
        // Another main language's goes before them, and back
        add(starter("fr", "fr"), "WikDict (es-fr)", "fr")
        assertEquals(listOf("WikDict (es-fr)", "WikDict (es-de)", "wty-es-en"), order())
        StarterDictionaries.preferLanguage(db, "es", "de")
        assertEquals("WikDict (es-de)", order().first())
        StarterDictionaries.preferLanguage(db, "es", "en")
        assertEquals("wty-es-en", order().first())
    }

    @Test
    fun makesWordsOfWikDictsRows() {
        fun row(word: String, text: String, score: Double = 50.0, importance: Double = 1.0) = WordLists.Row(word, text, score, importance)
        val rows = sequenceOf(row("banco", "Bank", importance = 2.0), row("banco", "Schwarm | Bank"), row("casa", "- | <u>H</u>aus  -s | = | полн."), row("nada", "-"))
        assertEquals(
            listOf("banco" to listOf(listOf("Bank"), listOf("Schwarm")), "casa" to listOf(listOf("Haus"))),
            WordLists.wikdict(rows, "de").map { it.term to it.senses }.toList(),
        )
        // The commoner meaning before the one WikDict is surer of
        val comer = WordLists.wikdict(sequenceOf(row("comer", "zerfressen", 100.0, 0.17), row("comer", "essen | fressen", 30.6, 3.78), row("comer", "schlagen", 100.0, 2.76)), "de")
        assertEquals(listOf("essen", "schlagen", "zerfressen"), comer.single().senses.map { it.first() })
        assertEquals("schreiben", WordLists.gloss("schreiben vt A", "de"))
        assertEquals("auf Kosten (von)", WordLists.gloss("[[Kosten|auf Kosten (von)]]", "de"))
        assertEquals("отпуще́ние грехо́в", WordLists.gloss("[[отпуще́ние]] [[грех|грехо́в]]", "ru"))
    }

    @Test
    fun readsChineseWordLists() {
        val lines = sequenceOf(
            "# 銀行 银行 [yin2 hang2] /alt/",
            "銀行 银行 [yin2 hang2] /Bank (S, Wirtsch); Bsp.: 世界銀行 世界银行 -- Weltbank/Kreditinstitut (u.E.) (S)/",
            "你好 你好 [ni3 hao3] /Hallo! (Int)/",
        )
        assertEquals(
            listOf("银行 yínháng [[Bank], [Kreditinstitut]]", "銀行 yínháng [[Bank], [Kreditinstitut]]", "你好 nǐhǎo [[Hallo!]]"),
            WordLists.cedict(lines).map { "${it.term} ${it.reading} ${it.senses}" }.toList(),
        )
        assertEquals("nǚ'ér", WordLists.pinyin("nu:3 er2"))
        assertEquals("Xī'ān", WordLists.pinyin("Xi1 an1"))
        assertEquals("nǎr", WordLists.pinyin("na3 r5"))
        assertEquals("shénme", WordLists.pinyin("shen2 me5"))
        assertEquals("guì", WordLists.pinyin("gui4"))
    }

    @Test
    fun writesADictionaryThatCanBeImported() {
        val zip = temp.newFile()
        val starter = NativeDictionaries.of("es", "de").single()
        WordLists.write(zip, WordLists.index(starter, "2026.12.24"), sequenceOf(WordLists.Word("banco", "", listOf(listOf("Bank"), listOf("Schwarm")))))
        ZipFile(zip).use { assertTrue(it.getEntry("term_bank_1.json") != null) }
        val info = db.import(zip) {}
        assertEquals("WikDict (es-de)" to 2, info.title to info.terms)
        assertEquals("es", info.language)
        assertEquals("DE", db.languageTabs(enabledOnly = false)[info.title])
    }

    @Test
    fun theKoreanOnesComeWithTheApp() {
        for (into in listOf("ja", "fr", "es", "ar", "vi", "th", "id", "ru")) {
            val starter = NativeDictionaries.of("ko", into).single()
            val file = File("../app/src/main/assets/${starter.asset}")
            val index = ZipFile(file).use { zip -> Yomitan.parseIndex(zip.getInputStream(zip.getEntry("index.json")).bufferedReader().readText()) }
            assertTrue(index.title, starter.isIn(listOf(info(index.title))))
        }
    }
}
