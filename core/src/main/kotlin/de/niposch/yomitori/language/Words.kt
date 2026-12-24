package de.niposch.yomitori.language

/** The words of text that has spaces between them ([Language.spaced]) */
object Words {
    /** What can be inside a word between its letters: l'homme, don't, well-known, col·legi */
    private const val JOINERS = "'’ʼ‘-‐‑·"

    private fun isPart(c: Char) = c.isLetterOrDigit() || when (Character.getType(c).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK -> true
        else -> false
    }

    /** Whether [i] of [text] is in a word: a letter, digit or accent, or a joiner between two */
    private fun inWord(text: CharSequence, i: Int): Boolean =
        i in text.indices && (isPart(text[i]) || text[i] in JOINERS && i > 0 && i < text.length - 1 && isPart(text[i - 1]) && isPart(text[i + 1]))

    /** The word [at] is in, its joined parts with it; null if it's in none */
    fun around(text: CharSequence, at: Int): IntRange? {
        if (!inWord(text, at)) return null
        var from = at
        var to = at
        while (inWord(text, from - 1)) from--
        while (inWord(text, to + 1)) to++
        return from..to
    }

    /** The word a tap at [at] means before anything's known of it: all of it but what's elided before the tap (Anthropic of d'Anthropic) */
    fun tapped(text: CharSequence, at: Int): IntRange? {
        val word = around(text, at) ?: return null
        val from = (word.first until at).lastOrNull { text[it] in APOSTROPHES } ?: return word
        return from + 1..word.last
    }

    private const val APOSTROPHES = "'’ʼ‘"

    /** All of [text]'s words, in their order */
    fun of(text: CharSequence): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var i = 0
        while (i < text.length) {
            val word = around(text, i)
            if (word != null) out += word
            i = (word?.last ?: i) + 1
        }
        return out
    }

    /**
     * Where a word a tap at [at] means may start: at the whole word's start, else after each
     * joiner before the tap (homme of l'homme, if no dictionary has all of it). Empty in no word.
     */
    fun starts(text: CharSequence, at: Int): List<Int> {
        val word = around(text, at) ?: return emptyList()
        return listOf(word.first) + (word.first until at).filter { text[it] in JOINERS }.map { it + 1 }
    }

    /**
     * Where a phrase from [start] on may end (exclusive), the furthest first: after each part of
     * its first word, and after each word that follows with nothing but a space between, [most]
     * words and [length] characters at most, up to [until].
     */
    fun ends(text: CharSequence, start: Int, until: Int, most: Int, length: Int): List<Int> {
        val out = mutableListOf<Int>()
        var at = start
        for (n in 0 until most) {
            val word = around(text, at) ?: break
            for (i in maxOf(at, word.first)..word.last) if (text[i] in JOINERS) {
                // l' with its apostrophe, and well of well-known without the hyphen
                out += if (text[i] in "-‐‑·") i else i + 1
            }
            out += word.last + 1
            at = word.last + 1
            var gap = at
            while (gap < text.length && text[gap].isWhitespace()) gap++
            if (gap == at || gap >= text.length) break
            at = gap
        }
        return out.filter { it in start + 1..until && it - start <= length }.distinct().sortedDescending()
    }
}
