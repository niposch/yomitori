package io.github.kvth.hiroi

import io.github.kvth.hiroi.japanese.Japanese

/** The word a place in a text is in: the cursor's, in the field being typed in, or a tap's */
object FieldCursor {
    /**
     * The character of [text] the [cursor] is at: the one after it, as a cursor put at a word's
     * start or in it is; at the end of the text, or before what isn't Japanese, the one before it,
     * as when typing. Null if neither is Japanese.
     */
    fun character(text: String, cursor: Int): Int? {
        if (cursor < 0 || cursor > text.length) return null
        if (cursor < text.length && Japanese.isJapanese(text[cursor])) return cursor
        if (cursor > 0 && Japanese.isJapanese(text[cursor - 1])) return cursor - 1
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

    /** Where the word [character] is in starts, of [words] (as [ScreenWords] has them); [character] if it's in none */
    fun wordStart(words: List<IntRange>, character: Int): Int = words.firstOrNull { character in it }?.first ?: character
}
