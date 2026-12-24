package de.niposch.yomitori.dictionary

import de.niposch.yomitori.anki.Furigana
import de.niposch.yomitori.japanese.Japanese
import de.niposch.yomitori.japanese.Morpheme
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.Words
import kotlin.math.ln

/**
 * Splits running text into the dictionaries' words. Yomitan's parser takes the longest word at
 * each place in turn, so one that happens to be in a dictionary takes the start of the next
 * (待つ | のや | めて for 待つ | の | やめて); here the words that fit together best are taken: the
 * fewest and the most common, by the frequency dictionaries ([cost]). [morphemes]: Sudachi's
 * split, where its dictionary is there, whose edges the words then keep to ([OFF_EDGE]).
 */
class WordSplitter(
    private val translator: Translator,
    private val language: () -> Language = { ActiveLanguage.current },
    private val morphemes: () -> ((String) -> List<Morpheme>)? = { null },
) {
    /** A word up to [end], or a character that's in none ([known] false); [found]: false for a [FUNCTION_WORDS] one no dictionary has (でした) */
    private class Word(val end: Int, val cost: Double, val known: Boolean, val found: Boolean = false, val match: Translator.Match? = null)

    /** [text] in words with their readings; text no word starts in is one until the next word */
    fun split(text: String): List<List<Furigana.Segment>> {
        val language = language()
        if (language.spaced) return spaced(text)
        val out = mutableListOf<List<Furigana.Segment>>()
        val unmatched = StringBuilder()
        fun flush() {
            if (unmatched.isEmpty()) return
            out += listOf(Furigana.Segment(unmatched.toString(), null))
            unmatched.clear()
        }
        for (stretch in stretches(text)) {
            val part = text.substring(stretch)
            var at = 0
            for (word in if (language.hasText(part)) best(part, edges(part)).second else listOf(Word(part.length, 0.0, known = false))) {
                val source = part.substring(at, word.end)
                if (!word.known) {
                    unmatched.append(source)
                } else {
                    flush()
                    // Read as a lookup of it is
                    val term = if (word.found && source.any(Japanese::isKanji)) translator.lookUp(part, at, definitions = false, until = word.end)?.terms?.firstOrNull { it.source == source } else null
                    out += term?.let { Furigana.forSource(source, it.expression, it.reading) } ?: listOf(Furigana.Segment(source, null))
                }
                at = word.end
            }
        }
        flush()
        return out
    }

    /** [text] in the words between its spaces, those with an apostrophe or hyphen in as many as the dictionaries have them (l' | homme, aujourd'hui) */
    private fun spaced(text: String): List<List<Furigana.Segment>> {
        val out = mutableListOf<List<Furigana.Segment>>()
        fun add(from: Int, to: Int) { if (from < to) out += listOf(Furigana.Segment(text.substring(from, to), null)) }
        var at = 0
        for (word in Words.of(text)) {
            add(at, word.first)
            at = word.first
            while (at <= word.last) {
                val joined = (at..word.last).any { !text[it].isLetterOrDigit() }
                val end = if (!joined) null else translator.lookUp(text, at, definitions = false, until = word.last + 1)?.takeIf { it.terms.isNotEmpty() && it.start == at }?.end
                add(at, end ?: (word.last + 1))
                at = end ?: (word.last + 1)
            }
        }
        add(at, text.length)
        return out
    }

    /**
     * A dictionary's word in a text, from [start] to [end] there, in its dictionary form and with
     * its [rank] by the frequency dictionaries (null: in none of them). [name]: only a dictionary of names has it,
     * or it's a name in one of words. [inflections]: of each word it may be, in languages with spaces.
     */
    class Found(
        val start: Int, val end: Int, val expression: String, val reading: String, val rank: Int?, val name: Boolean,
        val inflections: List<List<String>> = emptyList(),
    )

    /** The words of [text] that say something, in order: without particles, the copula and the like, and what no dictionary has */
    fun words(text: String): List<Found> = if (language().spaced) spacedWords(text) else stretches(text).flatMap { stretch ->
        val part = text.substring(stretch)
        if (!language().hasText(part)) return@flatMap emptyList()
        var at = 0
        best(part, edges(part), onlyFromEdges = true).second.mapNotNull { word ->
            val start = at
            at = word.end
            val match = word.match ?: return@mapNotNull null
            if (match.source in FUNCTION_WORDS && match.entry.expression == match.source) return@mapNotNull null
            val inKana = Japanese.isKanaOnly(match.source) && !Japanese.isKanaOnly(match.entry.expression)
            Found(stretch.first + start, stretch.first + word.end, match.entry.expression, match.entry.reading.ifEmpty { match.entry.expression }, rank(match, inKana)?.toInt(), match.name)
        }
    }

    /** [words] in a language with spaces, as a lookup of each finds it first */
    private fun spacedWords(text: String): List<Found> {
        val language = language()
        val out = mutableListOf<Found>()
        for (word in Words.of(text)) {
            var at = word.first
            while (at <= word.last) {
                val terms = translator.lookUp(text, at, definitions = false, until = word.last + 1)?.takeIf { it.start == at }?.terms.orEmpty()
                val first = terms.firstOrNull() ?: break
                val end = at + first.source.length
                val same = terms.filter { it.source == first.source }
                val kinds = first.entries.flatMap { it.definitionTags.split(' ').take(1) }.toSet()
                // Mark at the start of a sentence is a mark; in one, he's a person
                val capital = text[at].isUpperCase() && language.code != "de" && at > 0 && text.substring(0, at).trimEnd().lastOrNull()?.let { it.isLetterOrDigit() || it == ',' } == true
                val name = kinds == setOf("name") || capital && same.any { term -> term.entries.any { it.definitionTags.startsWith("name") } }
                if (kinds.none { it in SAYS_LITTLE } && language.hasText(first.source)) {
                    val rank = first.meta.mapNotNull { Yomitan.frequency(it, first.reading)?.value }.filter { it > 0 }.minOrNull()?.toInt()
                    out += Found(at, end, first.expression, first.reading.ifEmpty { first.expression }, rank, name, same.map { it.inflections })
                }
                at = maxOf(end, at + 1)
            }
        }
        return out
    }

    /**
     * [text] as OCR read it, with the kana it read big that are small (つて for って, じやん for
     * じゃん), where the words fit together much better so. As long as [text].
     */
    fun smallKana(text: String): String {
        if (!language().isJapanese) return text
        val out = StringBuilder(text)
        for (stretch in stretches(text)) {
            var part = text.substring(stretch)
            val places = part.indices.filter { maybeSmall(part, it) }
            if (places.isEmpty()) continue
            var cost = best(part, null).first
            // All of them, as one read big makes no word of the other (ちよつと), then each
            for (tried in (listOf(places) + places.map(::listOf)).distinct()) {
                val other = StringBuilder(part)
                for (place in tried) other[place] = SMALL[part[place]] ?: continue
                if (other.toString() == part) continue
                val (otherCost, words) = best(other.toString(), null)
                if (otherCost + tried.sumOf { if (part[it] == 'つ') SMALL_BETTER else 2 * SMALL_BETTER } > cost || !tried.all { fits(other, words, it) }) continue
                part = other.toString()
                cost = otherCost
            }
            out.replace(stretch.first, stretch.last + 1, part)
        }
        return out.toString()
    }

    /** Whether the small kana at [place] is inside one of [words]; only って, っけ and っぽい start with one, and none ends with っ */
    private fun fits(text: CharSequence, words: List<Word>, place: Int): Boolean {
        val i = words.indexOfFirst { it.end > place }
        val word = words[i]
        val start = if (i == 0) 0 else words[i - 1].end
        if (!word.known || text[place] == 'っ' && word.end == place + 1) return false
        return start < place || STARTING_SMALL.any { text.startsWith(it, place) } && word.end - start <= 3
    }

    private fun maybeSmall(text: String, i: Int): Boolean {
        if (i == 0 || text[i] !in SMALL) return false
        return if (text[i] == 'つ') text.getOrNull(i + 1)?.let { it in DOUBLED || Japanese.isKanji(it) && Japanese.isKanji(text[i - 1]) } ?: true else text[i - 1] in I_ROW
    }

    /** The runs of [text] that words are in, and what's between them */
    private fun stretches(text: String): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var from = 0
        for (i in 1..text.length) {
            if (i < text.length && inWord(text, i) == inWord(text, i - 1)) continue
            out += from until i
            from = i
        }
        return out.filter { !it.isEmpty() }
    }

    private fun inWord(text: String, i: Int) = text[i].isLetterOrDigit() || language().isText(text[i]) || text[i] == '〜' || text[i] == '～'

    /** Where Sudachi's words start in [text], and its end; null without it */
    private fun edges(text: String): Set<Int>? = morphemes()?.let { split ->
        split(text).mapTo(HashSet()) { it.start }.also { it += text.length }
    }

    /** The cheapest way through [text], with what it costs. [onlyFromEdges]: words are looked for only where [edges] has one start, in half the time */
    private fun best(text: String, edges: Set<Int>?, onlyFromEdges: Boolean = false): Pair<Double, List<Word>> {
        val costs = DoubleArray(text.length + 1) { Double.MAX_VALUE }
        val from = IntArray(text.length + 1)
        val by = arrayOfNulls<Word>(text.length + 1)
        costs[0] = 0.0
        val language = language()
        val functionWords = if (language.isJapanese) FUNCTION_WORDS else emptySet()
        for (i in text.indices) {
            if (costs[i] == Double.MAX_VALUE) continue
            fun offer(word: Word) {
                val cost = costs[i] + word.cost + if (edges != null && word.end !in edges) OFF_EDGE else 0.0
                if (cost < costs[word.end]) {
                    costs[word.end] = cost
                    from[word.end] = i
                    by[word.end] = word
                }
            }
            offer(Word(i + 1, UNKNOWN, known = false))
            for (word in functionWords) if (text.startsWith(word, i)) offer(Word(i + word.length, FUNCTION_COST, known = true))
            if (onlyFromEdges && edges != null && i !in edges) continue
            for ((source, matches) in translator.matches(text, i).groupBy { it.source }) {
                if (source.isEmpty() || source.length == 1 && !language.isText(text[i])) continue
                val likeliest = matches.minBy(::cost)
                offer(Word(i + source.length, cost(likeliest), known = true, found = true, match = likeliest))
            }
        }
        val words = mutableListOf<Word>()
        var at = text.length
        while (at > 0) {
            words += by[at]!!
            at = from[at]
        }
        return costs[text.length] to words.asReversed()
    }

    /** How unlikely [match] is, about as the logarithm of how many words there are to one of it */
    private fun cost(match: Translator.Match): Double {
        val word = match.entry.expression
        // Particles, the copula and the like, which frequency lists count otherwise or leave out
        if (match.source in FUNCTION_WORDS && word == match.source) return FUNCTION_COST - 0.1
        val inKana = Japanese.isKanaOnly(match.source) && !Japanese.isKanaOnly(word)
        val rank = rank(match, inKana) ?: if (match.entry.score >= COMMON_SCORE) COMMON_RANK else UNRANKED
        var cost = PER_WORD + ln(rank + 10.0) + match.inflections.size * PER_INFLECTION
        // Of 都 dōu and the surname 都 Dū, all
        if (language().code == "zh" && match.entry.reading.any(Char::isUpperCase)) cost += SURNAME
        // One kana read as a word of its own (け as 毛) nearly always belongs to the word beside it
        if (match.source.length == 1 && inKana) cost += RARE
        if (match.inflections.isNotEmpty() && (CLIPPED.containsMatchIn(match.source) || "kansai-ben" in match.inflections)) cost += RARE
        // Found without its っ or ー (すっごい)
        if (match.transformed.length != match.source.length) cost += RARE / 2
        if (match.name) cost += RARE / 2
        // Two scripts of kana read as one (ムは as 無派)
        if (mixesKana(match.source) && !mixesKana(word)) cost += RARE
        // A phrase (気がある) begins with a word that may be the end of another (空気がある)
        if (PHRASE.containsMatchIn(word)) cost += RARE / 2
        return cost
    }

    private fun mixesKana(s: String) = Japanese.isKanaOnly(s) && s.any { it in 'ァ'..'ヺ' } && s.any { it in 'ぁ'..'ゖ' }

    /** Its place by the frequency dictionaries; [inKana]: a word with kanji written without, counted so where the dictionary does */
    private fun rank(match: Translator.Match, inKana: Boolean): Double? {
        val values = match.meta.mapNotNull { Yomitan.frequency(it, match.entry.reading) }.mapNotNull { f -> f.value?.let { it to ('㋕' in f.display) } }.filter { it.first > 0 }
        if (values.isEmpty()) return null
        if (!inKana) return values.minOf { it.first }.toDouble()
        return values.filter { it.second }.minOfOrNull { it.first }?.toDouble() ?: (values.minOf { it.first } * KANA_RARER)
    }

    private companion object {
        const val PER_WORD = 2.3
        const val PER_INFLECTION = 1.2
        const val SURNAME = 0.1
        const val UNRANKED = 300_000.0
        const val KANA_RARER = 20.0
        const val UNKNOWN = 18.0

        /** An entry's score from which Jitendex means it's a common word, and the rank it's then taken to have */
        const val COMMON_SCORE = 100
        const val COMMON_RANK = 5_000.0
        const val FUNCTION_COST = 5.0
        val FUNCTION_WORDS = (
            "は が を に で と も の へ や か な ね よ ぞ ぜ さ わ だ って から まで だけ しか けど のに ので より など なら でも とか たり " +
                "です でした だった だろう でしょう でしょ だろ じゃない じゃん じゃ んだ のだ んです のです かな かも っけ っぽい らしい みたい よう ため て た"
        ).split(' ').toSet()
        const val OFF_EDGE = 12.0

        /** Wiktionary's kinds of words that hold a sentence together rather than say something, or are a part of a word */
        val SAYS_LITTLE = setOf("pron", "prep", "postp", "prep_phrase", "det", "conj", "art", "article", "ptcl", "particle", "num", "suf", "suffix", "pref", "prefix", "infix", "intj", "character", "symbol", "punct")
        const val RARE = 6.0

        /** Forms a verb or adjective has, but next to never: the start of いい, よ or って after its て */
        val CLIPPED = Regex("[てで](い|よ|って)$")
        val STARTING_SMALL = listOf("って", "っけ", "っぽ")
        const val SMALL_BETTER = 2.5
        val PHRASE = Regex("[^ぁ-ん][をがに][^をがに]")
        val SMALL = mapOf('つ' to 'っ', 'や' to 'ゃ', 'ゆ' to 'ゅ', 'よ' to 'ょ', 'ツ' to 'ッ', 'ヤ' to 'ャ', 'ユ' to 'ュ', 'ヨ' to 'ョ')
        const val DOUBLED = "かきくけこさしすせそたちつてとぱぴぷぺぽカキクケコサシスセソタチツテトパピプペポ"
        const val I_ROW = "きしちにひみりぎじびぴキシチニヒミリギジビピ"
    }
}
