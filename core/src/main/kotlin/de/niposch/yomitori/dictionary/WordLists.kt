package de.niposch.yomitori.dictionary

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ln

/**
 * Makes a Yomitan dictionary, which [DictionaryDb] imports, of a word list in another format:
 * WikDict's databases (the app reads those, with Android's SQLite) and the text files of
 * CC-CEDICT's kind that HanDeDict and CFDICT are.
 */
object WordLists {
    /** A word with its senses, the likeliest first, each with its glosses */
    class Word(val term: String, val reading: String, val senses: List<List<String>>)

    /** Under this WikDict isn't sure of a translation: it went through a third language only */
    const val WIKDICT_SCORE = 10

    private const val ROWS = 5000
    private const val MOST_SENSES = 8

    /** What index.json says about [starter]'s dictionary, of [revision] */
    fun index(starter: StarterDictionaries.Starter, revision: String): JSONObject {
        val about = JSONObject().put("revision", revision).put("format", 3).put("sourceLanguage", starter.language).put("targetLanguage", starter.into)
        return when (starter.name) {
            "WikDict" -> about.put("title", "WikDict (${starter.language}-${starter.into})").put("author", "Karl Bartel").put("url", "https://www.wikdict.com")
                .put("attribution", "WikDict, from Wiktionary, CC BY-SA")
            "HanDeDict" -> about.put("title", "HanDeDict").put("url", "https://handedict.zydeo.net").put("attribution", "HanDeDict, CC BY-SA")
            "CFDICT" -> about.put("title", "CFDICT").put("url", "https://chine.in/mandarin/dictionnaire/CFDICT/").put("attribution", "CFDICT, CC BY-SA 3.0")
            else -> throw IllegalArgumentException(starter.name)
        }
    }

    fun write(zip: File, index: JSONObject, words: Sequence<Word>) = ZipOutputStream(zip.outputStream().buffered()).use { out ->
        fun put(name: String, text: String) {
            out.putNextEntry(ZipEntry(name))
            out.write(text.toByteArray())
            out.closeEntry()
        }
        put("index.json", index.toString())
        var banks = 0
        for (bank in words.flatMapIndexed(::rows).chunked(ROWS)) put("term_bank_${++banks}.json", bank.joinToString(",", "[", "]"))
        require(banks > 0) { "No words in it" }
    }

    /** A row for each of [word]'s senses, scored in their order */
    private fun rows(i: Int, word: Word): Sequence<String> = word.senses.take(MOST_SENSES).asSequence().mapIndexed { sense, glosses ->
        JSONArray(listOf(word.term, word.reading, "", "", -sense, JSONArray(glosses), i + 1, "")).toString()
    }

    // ---- WikDict ---------------------------------------------------------------------------------

    /**
     * A row of WikDict's: [word] in one sense, its [translations] with " | " between them, how sure WikDict is
     * of them ([score]) and how common they are ([importance]).
     */
    class Row(val word: String, val translations: String, val score: Double, val importance: Double) {
        /**
         * What a sense is sorted by. By the score alone comer would be "zerfressen" before "essen" and писать
         * "pinkeln" before "schreiben", by how common they are alone a doubtful one can win.
         */
        internal val weight get() = ln(score.coerceAtLeast(1.0)) * importance
    }

    /** WikDict's [rows], those of a word one after another, as words into language [into] */
    fun wikdict(rows: Sequence<Row>, into: String): Sequence<Word> = sequence {
        val same = ArrayList<Row>()
        for (row in rows) {
            if (same.isNotEmpty() && same[0].word != row.word) {
                word(same, into)?.let { yield(it) }
                same.clear()
            }
            same += row
        }
        if (same.isNotEmpty()) word(same, into)?.let { yield(it) }
    }

    private fun word(rows: List<Row>, into: String): Word? {
        val seen = HashSet<String>()
        val senses = rows.sortedByDescending { it.weight }.map { row ->
            row.translations.split(" | ").mapNotNull { gloss(it, into) }.filter { seen.add(it.replace(STRESS, "").lowercase()) }
        }.filter { it.isNotEmpty() }
        return if (senses.isEmpty()) null else Word(rows[0].word, "", senses)
    }

    /** [text] without what's left of Wiktionary's markup in some; null if it's no word */
    internal fun gloss(text: String, into: String): String? {
        val plain = text.replace(LINK) { it.groupValues[1] }.replace(TAG, "").replace("'''", "").replace("&nbsp;", " ").replace("&minus;", "−").replace("&amp;", "&")
            .replace(ENDING, "").replace(SPACES, " ").trim()
        return plain.takeIf { it.any(Char::isLetterOrDigit) && !it.startsWith("-") && '=' !in it && "[[" !in it && (into in CYRILLIC || it.none { c -> c in 'Ѐ'..'ӿ' }) }
    }

    private val LINK = Regex("\\[\\[(?:[^\\]|]*\\|)?([^\\]|]*)]]")
    private val TAG = Regex("</?\\w+[^>]*>")
    /** What Russian Wiktionary writes after German words: "England  -s", "schreiben vt A" */
    private val ENDING = Regex("\\s+(?:-\\p{L}*|(?:vt|vi|vr|pl)(?: [A-Z])?)$")
    private val SPACES = Regex("\\s+")
    private val STRESS = Regex("\u0301")
    private val CYRILLIC = setOf("ru", "uk", "bg")

    // ---- CC-CEDICT's format ------------------------------------------------------------------------

    /** The words of [lines] like "銀行 银行 [yin2 hang2] /Bank (S)/", each spelled both ways */
    fun cedict(lines: Sequence<String>): Sequence<Word> = lines.flatMap { line ->
        val match = if (line.startsWith("#")) null else ENTRY.find(line)
        if (match == null) return@flatMap emptySequence()
        val (traditional, simplified, pinyin, text) = match.destructured
        val senses = text.split('/').mapNotNull(::sense).distinct()
        if (senses.isEmpty()) return@flatMap emptySequence()
        val reading = pinyin(pinyin)
        sequenceOf(simplified, traditional).distinct().map { Word(it, reading, senses) }
    }

    /** The glosses of one sense, without the examples and parts of speech HanDeDict has in them */
    private fun sense(text: String): List<String>? = text.substringBefore("; Bsp.:").replace(PART_OF_SPEECH, "").split("; ")
        .map { it.replace(SPACES, " ").trim() }.filter { it.isNotEmpty() && !it.startsWith("Bsp.:") }.takeIf { it.isNotEmpty() }

    private val ENTRY = Regex("^(\\S+) (\\S+) \\[([^\\]]*)] /(.*?)/?\\s*$")
    private val PART_OF_SPEECH = Regex("\\s*\\((?:u\\.E\\.|(?:S|V|Adj|Adv|Int|Eig|Fam|Pron|Präp|Konj|Num|Zähl|Part|Vorn|Pref|Suff)(?:, [^)]*)?)\\)")

    /** "nu:3 er2" as nǚ'ér, as CC-CEDICT's Yomitan dictionary writes it */
    internal fun pinyin(numbered: String): String {
        val out = StringBuilder()
        for (part in numbered.trim().split(SPACES)) {
            val syllable = part.replace("u:", "ü").replace("U:", "Ü").replace("v", "ü")
            val tone = syllable.lastOrNull()?.digitToIntOrNull() ?: 5
            val letters = syllable.trimEnd { it.isDigit() }.let { if (it == "r5") "r" else it }
            // A vowel at its start would read as the end of the one before
            if (out.isNotEmpty() && letters.firstOrNull()?.lowercaseChar() in setOf('a', 'e', 'o')) out.append('\'')
            out.append(marked(letters, tone))
        }
        return out.toString()
    }

    private fun marked(letters: String, tone: Int): String {
        if (tone !in 1..4) return letters
        val low = letters.lowercase()
        val at = when {
            'a' in low -> low.indexOf('a')
            'e' in low -> low.indexOf('e')
            "ou" in low -> low.indexOf('o')
            else -> low.indexOfLast { it in "iouü" }
        }
        if (at < 0) return letters
        val mark = charArrayOf('\u0304', '\u0301', '\u030C', '\u0300')[tone - 1]
        return java.text.Normalizer.normalize(letters.substring(0, at + 1) + mark + letters.substring(at + 1), java.text.Normalizer.Form.NFC)
    }
}
