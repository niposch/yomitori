package de.niposch.yomitori

import de.niposch.yomitori.language.ActiveLanguage

/** The word a place in a text is in: the cursor's, in the field being typed in, or a tap's */
object FieldCursor {
    /**
     * The character of [text] the [cursor] is at: the one after it, as a cursor put at a word's
     * start or in it is; at the end of the text, or before what isn't the language's text, the one before it,
     * as when typing. Null if neither is its text.
     */
    fun character(text: String, cursor: Int): Int? {
        if (cursor < 0 || cursor > text.length) return null
        val language = ActiveLanguage.current
        if (cursor < text.length && language.isText(text[cursor])) return cursor
        if (cursor > 0 && language.isText(text[cursor - 1])) return cursor - 1
        return null
    }

    /** The text around [character] without punctuation or spaces, which no word goes over: enough to split into words; empty on one of those */
    fun stretch(text: String, character: Int): IntRange {
        if (character !in text.indices || !text[character].isLetterOrDigit()) return IntRange.EMPTY
        var from = character
        var to = character
        while (from > 0 && text[from - 1].isLetterOrDigit()) from--
        while (to < text.lastIndex && text[to + 1].isLetterOrDigit()) to++
        return from..to
    }

    /** The word [character] is in, of [words] (as [ScreenWords] has them); null if it's in none */
    fun word(words: List<IntRange>, character: Int): IntRange? = words.firstOrNull { character in it }
}
