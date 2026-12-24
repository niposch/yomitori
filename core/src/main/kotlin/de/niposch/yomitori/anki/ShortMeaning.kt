package de.niposch.yomitori.anki

import de.niposch.yomitori.dictionary.Meanings
import de.niposch.yomitori.dictionary.TermEntry

/**
 * {short-meaning}: what a word means and nothing else, for a card that's read in a second. The
 * meanings marked in the results if any are, else the first dictionary's first few; without the
 * dictionary's name, tags, examples, references or styles. Several are a numbered list.
 */
object ShortMeaning {
    const val MARKER = "short-meaning"

    /** Senses of a word nobody marked any of: かける has dozens, and the usual ones come first */
    private const val MOST_SENSES = 4

    /** Glosses of a sense: "hard education; hard training; Spartan education" */
    private const val MOST_GLOSSES = 4

    /** Styled here, as the note type can be anyone's: Anki's own centres everything, which a list isn't readable in */
    private const val LIST = "<ol class=\"short-meaning\" style=\"display: inline-block; text-align: left; margin: 0; padding-left: 1.3em;\">"

    /** The meanings as HTML, "" if there's none */
    fun html(data: CardData): String {
        val senses = data.marked?.let { senses(it.entries) }?.takeIf { it.isNotEmpty() }
            ?: data.term.full().entries.groupBy { it.dictionary }.values.firstNotNullOfOrNull { entries -> senses(entries).takeIf { it.isNotEmpty() } }?.take(MOST_SENSES)
            ?: return ""
        return senses.singleOrNull()?.let(::line) ?: senses.joinToString("", LIST, "</ol>") { "<li>${line(it)}</li>" }
    }

    private fun senses(entries: List<TermEntry>) = entries.flatMap { Meanings.senses(it.glossary) }.map(::shorten).distinct()

    /** [sense] with its first glosses only; a "; " in brackets is a gloss's own, and a text on several lines stays as it is */
    fun shorten(sense: String): String {
        if ('\n' in sense) return sense
        var depth = 0
        var glosses = 1
        for ((i, c) in sense.withIndex()) when (c) {
            '(', '[' -> depth++
            ')', ']' -> depth--
            ';' -> if (depth <= 0 && glosses++ == MOST_GLOSSES) return sense.substring(0, i)
        }
        return sense
    }

    /** With no { left that Yomitan would take for a marker */
    private fun line(sense: String) = Html.escape(sense).replace("\n", "<br>").replace("{", "&#123;")
}
