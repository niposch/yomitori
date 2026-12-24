package de.niposch.yomitori.language

import de.niposch.yomitori.SentenceParsing
import de.niposch.yomitori.dictionary.DictionaryStore
import de.niposch.yomitori.dictionary.FrequencySort
import de.niposch.yomitori.dictionary.StarterDictionaries
import de.niposch.yomitori.dictionary.TermEntry
import de.niposch.yomitori.dictionary.TermMeta
import de.niposch.yomitori.dictionary.Translator
import de.niposch.yomitori.dictionary.WordSplitter
import de.niposch.yomitori.marks.NoteWords
import de.niposch.yomitori.marks.WordMatcher
import de.niposch.yomitori.settings.KeyValueStore
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.translation.TranslateDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageLookupTest {
    /** Words with their parts of speech, forms ("dijo<decir") as Wiktionary's dictionaries have them, and ranks ("casa#10") */
    private class Store(vararg words: String) : DictionaryStore {
        private val ranks = HashMap<String, Int>()
        private val terms = words.map { w ->
            val word = w.substringBefore('#').substringBefore('/').substringBefore('<')
            if ('#' in w) ranks[word] = w.substringAfter('#').toInt()
            val rules = w.substringBefore('#').substringAfter('/', "")
            val glossary = if ('<' in w) """[["${w.substringBefore('#').substringAfter('<').substringBefore('=')}",["${w.substringAfter('=', "form")}"]]]""" else """["$word"]"""
            TermEntry(word, word, if (rules == "contr") rules else "", rules, 0, glossary, 0, "", "Test", 1)
        }

        override fun findTerms(forms: Collection<String>) = terms.filter { it.expression in forms }
        override fun dictionariesWithForms() = setOf("Test")
        override fun findTermMeta(expressions: Collection<String>) = expressions.mapNotNull { e -> ranks[e]?.let { TermMeta(e, "freq", "[$it]", "Ranks", 2) } }
        override fun findKanji(character: String) = emptyList<de.niposch.yomitori.dictionary.KanjiEntry>()
        override fun existingForms(forms: Collection<String>) = forms.filterTo(HashSet()) { f -> terms.any { it.expression == f } }
    }

    private fun translator(code: String, vararg words: String) =
        Translator(Store(*words), { FrequencySort("Ranks", true) }, language = { Language.of(code) })

    /** What a tap on the character after | finds: the words, and what of the text the first is */
    private fun tap(translator: Translator, text: String): Pair<List<String>, String>? {
        val plain = text.replace("|", "")
        return translator.lookUp(plain, text.indexOf('|'))?.let { r -> r.terms.map { it.expression } to plain.substring(r.start, r.end) }
    }

    @Test
    fun findsTheWordATapIsIn() {
        val es = translator("es", "decir/v#20", "dijeron<decir", "por supuesto#900", "por#5", "supuesto#800")
        assertEquals(listOf("decir") to "dijeron", tap(es, "No me lo dij|eron."))
        assertEquals("Por supuesto", tap(es, "¡P|or supuesto!")?.second)
        assertEquals(listOf("supuesto") to "supuesto", tap(es, "Por sup|uesto"))
        assertNull(tap(es, "Por| supuesto"))
        // Nothing found still says which word it was
        assertEquals(emptyList<String>() to "xyz", tap(es, "a x|yz b"))
    }

    @Test
    fun aFormOfAWordThatIsNoNoun() {
        // The rules know todos as a noun's plural only; the dictionary says it's a form of the pronoun
        assertEquals(listOf("todo") to "Todos", tap(translator("es", "todo/pron#30", "todos<todo", "todo el día#400"), "To|dos los días"))
        // Of a noun's and a verb's the rules say which
        assertEquals(listOf("casa") to "casas", tap(translator("es", "casa/n#30", "casas<casa"), "las ca|sas"))
    }

    @Test
    fun findsTheWordInADictionaryThatKnowsNoForms() {
        fun entry(word: String, reading: String, rules: String, gloss: String, dictionary: String, priority: Int) =
            TermEntry(word, reading, "", rules, 0, "[\"$gloss\"]", 0, "", dictionary, priority)
        fun look(code: String, text: String, vararg entries: TermEntry): List<List<String>> {
            val store = object : DictionaryStore by Store() {
                override fun findTerms(forms: Collection<String>) = entries.filter { it.expression in forms }
                override fun existingForms(forms: Collection<String>) = forms.filterTo(HashSet()) { f -> entries.any { it.expression == f } }
            }
            return Translator(store, { null }, language = { Language.of(code) }).lookUp(text, 0)!!.terms.map { t -> t.entries.map { it.dictionary } }
        }
        val own = entry("hablar", "hablar", "", "sprechen", "WikDict", 1)
        assertEquals(listOf(listOf("WikDict", "Wiktionary")), look("es", "hablamos", own, entry("hablar", "hablar", "v", "to speak", "Wiktionary", 2)))
        // One result, however each writes how it's read
        assertEquals(
            listOf(listOf("HanDeDict", "CC-CEDICT")),
            look("zh", "中国", entry("中国", "zhōngguó", "", "China", "HanDeDict", 1), entry("中国", "Zhōngguó", "", "China", "CC-CEDICT", 2)),
        )
    }

    @Test
    fun findsWordsAfterAnApostrophe() {
        val fr = translator("fr", "homme/n#50", "l'#1", "aujourd'hui#80")
        assertEquals(listOf("homme") to "homme", tap(fr, "vu l’ho|mme là"))
        assertEquals("l’", tap(fr, "vu |l’homme là")?.second)
        assertEquals(listOf("aujourd'hui") to "Aujourd’hui", tap(fr, "Aujourd’h|ui"))
    }

    @Test
    fun aParticipleComesAfterItsAuxiliary() {
        val fr = translator("fr", "commis/n#900", "commettre/v#3000", "commis<commettre=past participle", "avoir/v#5", "d'avoir/contr")
        assertEquals(listOf("commettre", "commis"), tap(fr, "suspecté d’avoir com|mis l’intrusion")?.first)
        assertEquals(listOf("commettre", "commis"), tap(fr, "il n’a jamais com|mis")?.first)
        // Not "de + avoir", which says nothing
        assertEquals(listOf("avoir") to "avoir", tap(fr, "suspecté d’av|oir commis"))
        assertEquals(listOf("commis", "commettre"), tap(fr, "le com|mis a dit")?.first)
    }

    @Test
    fun aTapMeansTheWholeWord() {
        fun word(text: String) = Words.tapped(text.replace("|", ""), text.indexOf('|'))?.let { text.replace("|", "").substring(it) }
        assertEquals("Anthropic", word("pointe d’Anth|ropic de plus"))
        assertEquals("Saint-Germain", word("à Saint-Ger|main."))
        assertEquals("d’Anthropic", word("|d’Anthropic"))
        assertNull(word("oui| non"))
    }

    @Test
    fun putsAGermanVerbsPrefixBack() {
        val de = translator("de", "anrufen/v#700", "rufe an<anrufen", "rufen/v#600", "rufe<rufen", "nachgehen/v#5000", "ging nach<nachgehen", "gehen/v#60", "ging<gehen", "Haus#90")
        assertEquals("anrufen", tap(de, "Ich |rufe dich heute an.")?.first?.first())
        // No prefix: the sentence goes on after it
        assertEquals(listOf("gehen") to "ging", tap(de, "Sie |ging nach Hause."))
        assertEquals(listOf("Haus") to "HAUS", tap(de, "DAS H|AUS"))
    }

    @Test
    fun takesCompoundsApart() {
        val de = translator("de", "Kranken", "Versicherung", "Karte", "Krankenversicherung", "Art")
        assertEquals(listOf("Karte") to "karte", tap(de, "Die Krankenversicherungsk|arte"))
        assertEquals(listOf("Krankenversicherung") to "Krankenversicherung", tap(de, "Die Kranken|versicherungskarte"))
        // Korean's particles, but no such parts in English
        assertEquals(listOf("학교") to "학교", tap(translator("ko", "학교"), "학|교에서"))
        assertEquals(emptyList<String>(), tap(translator("en", "Karte"), "xk|arte")?.first)
    }

    @Test
    fun putsTheLikelyWordFirst() {
        val pt = translator("pt", "foram", "foram<ir", "ir/v#30")
        assertEquals(listOf("ir", "foram"), tap(pt, "Eles f|oram embora")?.first)
        val en = translator("en", "look forward to/v_phr#3000", "look/v#90", "forward#700")
        assertEquals("look forward to", tap(en, "She l|ooked forward to it")?.first?.first())
    }

    @Test
    fun findsChineseByItsLongestWord() {
        val zh = translator("zh", "中国", "中国人", "中", "人")
        assertEquals(listOf("中国人", "中国", "中") to "中国人", tap(zh, "我是|中国人。"))
        assertNull(tap(zh, "|abc"))
    }

    @Test
    fun splitsTextIntoWords() {
        fun split(code: String, text: String, vararg words: String) =
            WordSplitter(translator(code, *words), { Language.of(code) }).split(text).map { w -> w.joinToString("") { it.text } }
        assertEquals(listOf("C'", "est", " ", "l'", "homme", "."), split("fr", "C'est l'homme.", "c'", "est", "l'", "homme"))
        assertEquals(listOf("我", "是", "中国人"), split("zh", "我是中国人", "我", "是", "中国人"))
    }

    @Test
    fun marksKnownWordsInAnyForm() {
        val es = Language.of("es")
        assertEquals(listOf("casa", "por supuesto"), NoteWords.extractWords("<b>la casa</b><br>por supuesto (claro)", es))
        val matcher = WordMatcher(mapOf("hablar" to 1, "por supuesto" to 2, "decir" to 3), language = es) { if (it == "dije") listOf("decir") else emptyList() }
        assertEquals(listOf("hablar", "por supuesto", "decir"), matcher.find("Hablaron, por  supuesto, y dije que no.").map { it.word })
    }

    @Test
    fun keepsWordsWithApostrophesInTheirSentence() {
        val text = "Come in. I don't know Mr.X at 3.5 km. Bye"
        val at = text.indexOf("know")
        val (from, to) = SentenceParsing().sentence(text, at, at + 4)
        assertEquals("I don't know Mr.X at 3.5 km.", text.substring(from, to))
    }

    @Test
    fun tellsWhichLanguageToTranslateFrom() {
        assertEquals("es", TranslateDirection.sourceOf("¿Dónde está la estación?", "en", "es"))
        assertEquals("en", TranslateDirection.sourceOf("Where is the station?", "en", "es"))
        assertEquals("de", TranslateDirection.sourceOf("Ich habe das nicht gesehen", "en", "de"))
        assertEquals("de", TranslateDirection.sourceOf("Das ist nicht so einfach", "de", "en"))
        assertEquals("ru", TranslateDirection.sourceOf("Привет", "en", "ru"))
        assertEquals("en", TranslateDirection.sourceOf("Hello", "en", "ru"))
        assertEquals("fr", TranslateDirection.sourceOf("", "en", "fr"))
        assertEquals("ja", TranslateDirection.sourceOf("本当", "en"))
    }

    @Test
    fun offersDictionariesForEachLanguage() {
        for (language in Language.ALL) {
            val all = StarterDictionaries.of(language.code)
            assertTrue(language.code, StarterDictionaries.preselected(emptyList(), all).any { it.kind == StarterDictionaries.Kind.WORDS })
            assertEquals("ids of ${language.code}", all.size, all.map { it.id }.toSet().size)
        }
        // Who learns English gets it explained in their language, if there's enough
        fun words(speaks: String) = StarterDictionaries.preselected(emptyList(), StarterDictionaries.of("en", speaks)).first().into
        assertEquals("de", words("de"))
        assertEquals("uk", words("uk"))
        assertEquals("en", words("en"))
    }

    @Test
    fun choosesTheProfileForALanguage() {
        val values = HashMap<String, Any?>()
        val profiles = Profiles(object : KeyValueStore {
            override fun getString(key: String, default: String?) = values[key] as String? ?: default
            override fun getStringSet(key: String, default: Set<String>?) = default
            override fun getBoolean(key: String, default: Boolean) = default
            override fun getInt(key: String, default: Int) = values[key] as Int? ?: default
            override fun edit() = object : KeyValueStore.Editor {
                override fun putString(key: String, value: String?) = also { values[key] = value }
                override fun putStringSet(key: String, value: Set<String>?) = this
                override fun putBoolean(key: String, value: Boolean) = this
                override fun putInt(key: String, value: Int) = also { values[key] = value }
                override fun remove(key: String) = also { values.remove(key) }
                override fun apply() {}
            }
        })
        assertEquals("ja", profiles.language(0))
        assertNull(profiles.forLanguage("de", null))
        val german = profiles.add("Deutsch", "de").id
        val books = profiles.add("Bücher", "de").id
        profiles.setApps(books, setOf("reader"))
        assertEquals(german, profiles.forLanguage("de", "video"))
        assertEquals(books, profiles.forLanguage("de", "reader"))
        profiles.default = books
        assertEquals(books, profiles.forLanguage("de", "video"))
        assertEquals(0, profiles.forLanguage("ja", "reader"))
        assertEquals("de", profiles.list().last().language)
    }
}
