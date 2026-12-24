package de.niposch.yomitori.japanese

import de.niposch.yomitori.language.InflectionHints
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.PatternHints
import de.niposch.yomitori.language.WordForms
import org.json.JSONArray

/**
 * Finds grammar constructions (～たことがある, ～わけじゃない) in a sentence, so that they can be
 * learned where they're met. The rules and what's said of each are jplens's (jplens-grammar.json,
 * made by scripts/jplens-grammar.py), with a few it lacks (grammar-more.json), and find them among the words Sudachi splits it into.
 * Other languages have theirs too ([pointsOf]), found in other ways ([PatternHints], [InflectionHints]).
 */
object Grammar {
    /**
     * A construction: its [name], its meaning in [short], how it's formed ([formation]), and an
     * [example] with its [translation] (each empty if it has none). [id] is what settings keep, the only
     * one in all languages, and [level] its JLPT level, 5 to 1, or a Chinese one's HSK level, 1 to 6
     * (null: none, as characters' ways of speaking, and all of the other languages').
     */
    class Point(
        val id: String,
        val name: String,
        val level: Int?,
        val short: String,
        val formation: String,
        val example: String,
        val translation: String,
        internal val sequences: List<String>,
        internal val examples: List<String>,
        /** The code of the language it's of */
        val language: String = "ja",
    ) {
        /** [level] as learners call it: N3, HSK 2 */
        val levelName: String? = level?.let { if (language == "zh") "HSK $it" else "N$it" }

        /** [short] without its explanations, if it's long: for a line above the results */
        val brief: String = if (short.length <= BRIEF) short else BREAK.split(short, 2).first().trim().takeIf { it.length >= 8 } ?: short
    }

    /** [point], from [start] to [end] in the text searched */
    data class Found(val point: Point, val start: Int, val end: Int)

    /** One form on the way from the dictionary form to the text ([steps]), and the inflection that made it (none for the first) */
    data class Step(val form: String, val inflection: String?)

    val points: List<Point> by lazy { read("jplens-grammar.json") + read("grammar-more.json") }

    /** The constructions of [language] there's something to say about, the easiest level's first; empty if there are none */
    fun pointsOf(language: Language): List<Point> = when (language.code) {
        "ja" -> byLevel
        "zh" -> PatternHints.points
        "ko" -> InflectionHints.koreanEndings
        else -> WordForms.points(language)
    }

    private val byLevel by lazy { points.sortedByDescending { it.level ?: 0 } }

    private fun read(file: String): List<Point> {
        val rules = JSONArray(Grammar::class.java.getResourceAsStream(file)!!.bufferedReader().use { it.readText() })
        return (0 until rules.length()).map { i ->
            val rule = rules.getJSONObject(i)
            val examples = rule.getJSONArray("examples").let { e -> (0 until e.length()).map(e::getString) }
            // "独身どころか、…（Far from being single, …）"
            val translated = EXAMPLE.matchEntire(rule.optString("example"))?.groupValues
            Point(
                rule.getString("id"), rule.getString("name"), if (rule.isNull("level")) null else rule.getInt("level"),
                rule.getString("meaning"), rule.getString("formation"), translated?.get(1) ?: examples.first(), translated?.get(2).orEmpty(),
                rule.getJSONArray("seqs").let { s -> (0 until s.length()).map(s::getString) }, examples,
            )
        }
    }

    /** What finds a language's constructions in a sentence */
    abstract class Hints {
        /** The constructions in [sentence], in order, without those inside a longer one */
        abstract fun find(sentence: String): List<Found>

        /**
         * The constructions of [sentence] to show for the word from [start] to [end] in it: up to
         * [max], none [known] or too plain to learn from ([QUIET]), those at the word or next to
         * it first; of those the longest, which says most (なければならない before て), then the
         * nearest; each once.
         */
        fun near(sentence: String, start: Int, end: Int, known: Set<String> = emptySet(), max: Int = MAX_SHOWN): List<Found> = find(sentence)
            .filter { it.point.id !in known && it.point.id !in QUIET }
            .sortedWith(compareBy({ distance(it, start, end) > 0 }, { it.start - it.end }, { distance(it, start, end) }))
            .distinctBy { it.point.id }
            .take(max)

        /** The constructions of [sentence] worth pointing out, in order: none [known] or too plain to learn from ([QUIET]); each once */
        fun notable(sentence: String, known: Set<String> = emptySet()): List<Found> = find(sentence)
            .filter { it.point.id !in known && it.point.id !in QUIET }
            .distinctBy { it.point.id }

        private fun distance(found: Found, start: Int, end: Int) = maxOf(found.start - end, start - found.end, 0)
    }

    /** What finds Japanese constructions, with [split] for a sentence's words; made once, as it reads all the rules */
    class Finder(val split: (String) -> List<Morpheme>) : Hints() {
        private val rules = points.map { point -> point to point.sequences.map { JplensSequence(it, split) } }

        /**
         * The constructions in [sentence], in order, without those inside a longer one (なければ
         * in なければならない); of those at the same words the harder one stays, then the more exact.
         */
        override fun find(sentence: String): List<Found> {
            val words = split(sentence)
            val hits = rules.flatMap { (point, sequences) -> sequences.flatMap { it.find(words) }.map { point to it } }
            return hits.filter { hit -> hits.none { covers(it, hit) } }
                .sortedWith(compareBy({ it.second.first }, { -it.second.end }))
                .map { (point, match) -> Found(point, words[match.first].start, words[inflectedEnd(words, match.end) - 1].end) }
                .distinct()
        }

        /** The [end] of a construction's words with the endings of its last one: なければなら and its なかった */
        private fun inflectedEnd(words: List<Morpheme>, end: Int): Int {
            if (words[end - 1].pos.first() !in INFLECTED) return end
            var i = end
            while (i < words.size && words[i].pos.first() == "助動詞" && words[i].lemma in ENDINGS) i++
            return i
        }

        private fun covers(other: Pair<Point, JplensSequence.Match>, hit: Pair<Point, JplensSequence.Match>): Boolean {
            val (point, match) = hit
            val (otherPoint, by) = other
            if (point === otherPoint || by.first > match.first || by.end < match.end) return false
            if (by.first != match.first || by.end != match.end) return true
            val level = point.level ?: NO_LEVEL
            val otherLevel = otherPoint.level ?: NO_LEVEL
            return otherLevel < level || otherLevel == level && by.exact > match.exact
        }
    }

    /**
     * How [text] came from [word], one of its dictionary forms: 行く, 行きたい, 行きたくない,
     * 行きたくなかった; empty if it isn't inflected or isn't a form of it. [inflections]: those a
     * lookup found, as there can be several ways.
     */
    fun steps(text: String, word: String, inflections: List<String>): List<Step> {
        if (inflections.isEmpty()) return emptyList()
        val names = Deinflector.transformer.transforms.associate { it.id to it.name }
        // する verbs are listed under their noun
        val suru = inflections.first() == "する"
        val (from, wanted) = if (suru) word + "する" to inflections.drop(1) else word to inflections
        val result = Deinflector.transformer.transform(text)
            .firstOrNull { r -> r.text == from && r.trace.map { names[it.transform] ?: it.transform } == wanted } ?: return emptyList()
        if (result.trace.isEmpty()) return emptyList()
        return listOf(Step(from, null)) + result.trace.zip(wanted) { frame, name -> Step(frame.text, name) }
    }

    /** As many constructions as the results show: more would push the word away */
    const val MAX_SHOWN = 2

    /** Particles and phrases that explain themselves: が, よね, だけ, 誰か, が好き, より */
    private val QUIET = setOf(
        "ga_contrast", "yo_ne", "sa", "zo_ze", "wa_fem", "dake", "jg4_062", "jg5_002", "jg5_011", "jg5_027", "jg5_029", "jg5_030",
        "jg5_051", "jg5_052", "jg5_053", "jg5_057", "jg5_058", "jg5_088", "jg5_091", "jg5_092", "jg5_094", "jg5_095", "jg5_096",
    )

    private const val BRIEF = 60
    private val BREAK = Regex(" \\(|; | / ")

    private val INFLECTED = setOf("動詞", "形容詞", "助動詞")
    private val ENDINGS = setOf("ない", "ます", "た", "ん", "ぬ")

    /** Sorts after the JLPT's levels, 5 to 1 */
    private const val NO_LEVEL = 6

    private val EXAMPLE = Regex("(.+?)（([^（）]*)）")
}
