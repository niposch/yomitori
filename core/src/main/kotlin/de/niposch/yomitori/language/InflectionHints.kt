package de.niposch.yomitori.language

import de.niposch.yomitori.japanese.Grammar

/**
 * Constructions that are in a word's form: Korean endings (-(으)면, -자마자), with what Wiktionary
 * says of them (scripts/make-korean-grammar.py), and the other languages' tenses ([WordForms]). A
 * word's form is known by looking it up, which is what [words] does.
 */
class InflectionHints(private val language: Language, private val words: (String) -> List<Word>) : Grammar.Hints() {
    /** A word from [start] to [end] in a sentence, and the [inflections] of each way to read it */
    class Word(val start: Int, val end: Int, val inflections: List<List<String>>)

    override fun find(sentence: String): List<Grammar.Found> = words(sentence).flatMap { word ->
        // Only what it surely is: Spanish habla is a present, and a command
        val points = word.inflections.map { of(language, it) }
        points.firstOrNull().orEmpty().filter { point -> points.all { point in it } }.map { Grammar.Found(it, word.start, word.end) }
    }

    companion object {
        val koreanEndings: List<Grammar.Point> by lazy { PatternHints.read("ko-grammar.json", "ko").map { it.first } }

        private val endingsByName by lazy { koreanEndings.associateBy { it.name } }

        /** What's in the plainest sentence, so nothing to point out: the present, the past, a command */
        private val PLAIN = setOf("Present", "Past", "Preterite", "Past participle", "Imperative", "Infinitive")

        private val tenses = HashMap<String, Map<String, Grammar.Point>>()

        private fun tensesOf(language: Language) = synchronized(tenses) { tenses.getOrPut(language.code) { WordForms.points(language).filter { it.formation == "Verbs" }.associateBy { it.name } } }

        /** The constructions worth pointing out in a word with [inflections] */
        fun of(language: Language, inflections: List<String>): List<Grammar.Point> =
            if (language.code == "ko") inflections.mapNotNull { endingsByName[it] }.distinct()
            // One label may be of several (French mange: present or subjunctive), of which the plain one is meant
            else inflections.map { WordForms.tenses(language.code, it) }.filter { it.none(PLAIN::contains) }.flatten().distinct().mapNotNull { tensesOf(language)[it] }
    }
}
