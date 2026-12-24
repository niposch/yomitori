package de.niposch.yomitori.dictionary

import de.niposch.yomitori.japanese.SudachiWords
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
}
