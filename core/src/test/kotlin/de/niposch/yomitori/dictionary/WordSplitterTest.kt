package de.niposch.yomitori.dictionary

import de.niposch.yomitori.japanese.SudachiWords
import de.niposch.yomitori.language.Language
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Splits sentences, many as manga have them, with what Jitendex and JMnedict have for every part of them (SplitFixture), and frequencies from the Tanaka Corpus */
class WordSplitterTest {
    private companion object {
        fun lines(file: String) = WordSplitterTest::class.java.getResourceAsStream(file)!!.bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }

        val sudachi by lazy { SudachiWords(File(System.getProperty("yomitori.sudachi"))) }

        val store = object : DictionaryStore {
            val rows = lines("split-words.tsv").map { it.split('\t') }
            val entries = rows.map { (expression, reading, rules, score, name) -> TermEntry(expression, reading, "", rules, score.toInt(), "", 0, "", if (name == "1") "Names" else "Words") }
            val byForm = (entries.map { it.expression to it } + entries.filter { it.reading != it.expression }.map { it.reading to it }).groupBy({ it.first }, { it.second })
            val meta = rows.associate { row -> row[0] to row[5].split(' ').filter { it.isNotEmpty() }.map { TermMeta(row[0], "freq", it, "Tanaka Corpus") } }

            override fun findTerms(forms: Collection<String>) = forms.flatMap { byForm[it].orEmpty() }.distinct()
            override fun findTermMeta(expressions: Collection<String>) = expressions.flatMap { meta[it].orEmpty() }
            override fun findKanji(character: String) = emptyList<KanjiEntry>()
        }
        val translator = Translator(store, kinds = { mapOf("Names" to DictionaryKind.NAMES) })
    }

    private fun WordSplitter.joined(text: String) = split(text).joinToString("|") { word -> word.joinToString("") { it.text } }

    private fun check(splitter: WordSplitter) {
        val sentences = lines("split-sentences.txt")
        assertEquals(sentences.joinToString("\n"), sentences.joinToString("\n") { splitter.joined(it.replace("|", "")) })
    }

    @Test
    fun splitsWithTheDictionariesAlone() = check(WordSplitter(translator))

    @Test
    fun splitsWithSudachi() = check(WordSplitter(translator) { sudachi })

    @Test
    fun putsSmallKanaRight() {
        val splitter = WordSplitter(translator)
        for (line in lines("split-small-kana.tsv")) {
            val (read, right) = line.split('\t')
            assertEquals(right, splitter.smallKana(read))
        }
    }

    @Test
    fun keepsEveryCharacterAndTheReadings() {
        val text = "「あの映画で…」OK？ 待つの\nやめて！"
        val split = WordSplitter(translator).split(text)
        assertEquals(text, split.joinToString("") { word -> word.joinToString("") { it.text } })
        assertEquals(listOf("えいが", "ま"), split.flatten().mapNotNull { it.reading })
    }

    @Test
    fun findsWordsInTheirDictionaryForm() {
        val text = "あの映画で…OK？ やめて！"
        val words = WordSplitter(translator).words(text)
        assertEquals(listOf("映画" to "えいが"), words.filter { it.expression == "映画" }.map { it.expression to it.reading })
        // Inflected in the text, where it's marked as it is there
        assertEquals("やめて", words.last().let { text.substring(it.start, it.end) })
        assertEquals("やめる", words.last().reading)
        // No particles, nor what isn't Japanese
        assertEquals(emptyList<String>(), words.map { text.substring(it.start, it.end) }.filter { it == "で" || it == "OK" })
    }

    @Test
    fun findsTheWordsOfALanguageWithSpaces() {
        fun entry(word: String, tags: String, glossary: String = "[\"x\"]") = TermEntry(word, word, tags, "", 0, glossary, 0, "", "Wiktionary")
        val entries = listOf(
            entry("querer", "v"), entry("quiero", "non-lemma", """[["querer", ["first-person singular present indicative"]]]"""), entry("el", "art"), entry("equipaje", "n masc"),
            entry("con", "prep"), entry("Marco", "name"), entry("marco", "n masc"),
        ).groupBy { it.expression }
        val store = object : DictionaryStore {
            override fun findTerms(forms: Collection<String>) = forms.flatMap { entries[it].orEmpty() }.distinct()
            override fun dictionariesWithForms() = setOf("Wiktionary")
            override fun findTermMeta(expressions: Collection<String>) = expressions.filter { it == "equipaje" }.map { TermMeta(it, "freq", "[6000]", "Word frequency") }
            override fun findKanji(character: String) = emptyList<KanjiEntry>()
        }
        val spanish = Language.of("es")
        val words = WordSplitter(Translator(store, language = { spanish }), { spanish }).words("Quiero el equipaje con Marco, 3 veces.")
        assertEquals(listOf("querer", "equipaje", "Marco"), words.map { it.expression.replaceFirstChar { c -> if (it.name) c.uppercaseChar() else c } })
        assertEquals(listOf(null, 6000, null), words.map { it.rank })
        assertEquals(listOf(false, false, true), words.map { it.name })
        assertEquals(listOf("first-person singular present indicative"), words[0].inflections.first())
    }

    private fun store(entries: List<TermEntry>, ranks: Map<String, Int>) = object : DictionaryStore {
        override fun findTerms(forms: Collection<String>) = entries.filter { it.expression in forms }
        override fun findTermMeta(expressions: Collection<String>) = expressions.mapNotNull { e -> ranks[e]?.let { TermMeta(e, "freq", "[$it]", "Word frequency") } }
        override fun dictionariesWithForms() = setOf("Wiktionary")
        override fun existingForms(forms: Collection<String>) = entries.map { it.expression }.toSet() intersect forms.toSet()
        override fun findKanji(character: String) = emptyList<KanjiEntry>()
    }

    private fun entry(word: String, tags: String, rules: String = "") = TermEntry(word, word, tags, rules, 0, "[\"x\"]", 0, "", "D")

    @Test
    fun ranksTraditionalCharactersAsSimplifiedOnes() {
        val chinese = Language.of("zh")
        val store = store(listOf(entry("醫生", ""), entry("好", "")), mapOf("医生" to 1094, "好" to 55))
        val words = WordSplitter(Translator(store, language = { chinese }), { chinese }).words("醫生好")
        assertEquals(listOf("醫生" to 1094, "好" to 55), words.map { it.expression to it.rank })
    }

    @Test
    fun readsKoreanPronounsWithTheirParticles() {
        val korean = Language.of("ko")
        val dialect = entry("밥다", "non-lemma", "v").copy(glossary = """[["밟다", ["Gangwon"]]]""", dictionary = "Wiktionary")
        val store = store(listOf(entry("글다", "v", "v"), entry("그", "pron"), entry("영어", "n"), entry("밥", "n"), entry("밟다", "v", "v"), dialect), emptyMap())
        val translator = Translator(store, language = { korean })
        assertEquals("그", translator.lookUp("그는 영어", 0)!!.terms.first().expression)
        assertEquals("밟다", translator.lookUp("밥으면", 0)!!.terms.first().expression)
        assertEquals("밥", translator.lookUp("밥을 먹다", 0)!!.terms.first().expression)
        assertEquals(listOf("영어"), WordSplitter(translator, { korean }).words("그는 영어").map { it.expression })
    }
}
