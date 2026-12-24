package de.niposch.yomitori

/**
 * Finds which character of a text block was tapped, from the character positions captured with
 * it (see AccessibilityCapture.characterBounds). Standard text views and most Compose text report
 * them, and so do Chrome and WebViews; for apps that don't (games, some custom views) this gives null, and the user taps
 * the word in the panel instead.
 */
object CharacterLocator {
    /** Index into [block]'s text of the character at screen point ([x], [y]) ([CharacterHit]): never a space, a tap on one is meant for the word beside it. */
    fun characterAt(block: TextBlock, x: Int, y: Int): Int? {
        val characters = block.characters ?: return null
        val boxes = characters.mapIndexed { i, box -> box?.takeUnless { block.text.getOrNull(i - block.textOffset)?.isWhitespace() == true }?.boxF() }
        val best = CharacterHit.at(boxes, x.toFloat(), y.toFloat()) ?: return null
        val offset = best - block.textOffset
        return offset.takeIf { it in block.text.indices }
    }

    /**
     * The place between two characters of [block]'s text nearest to screen point ([x], [y]), 0
     * to its length ([CharacterHit.boundaryAt]), for a selection's handle dragged there.
     */
    fun boundaryAt(block: TextBlock, x: Int, y: Int): Int? =
        ownCharacters(block)?.let { CharacterHit.boundaryAt(it, x.toFloat(), y.toFloat(), block.isVertical()) }

    /** What a finger that came down on character [from] of [block]'s text selects at screen point ([x], [y]) ([CharacterHit.swept]) */
    fun sweptTo(block: TextBlock, from: Int, x: Int, y: Int): Pair<Int, Int>? =
        ownCharacters(block)?.let { CharacterHit.swept(it, from, x.toFloat(), y.toFloat(), block.isVertical()) }

    /** Where each character of [block]'s own text is */
    private fun ownCharacters(block: TextBlock): List<BoxF?>? =
        block.characters?.let { characters -> block.text.indices.map { characters.getOrNull(block.textOffset + it)?.boxF() } }
}
