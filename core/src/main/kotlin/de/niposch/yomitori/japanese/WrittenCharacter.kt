package de.niposch.yomitori.japanese

/**
 * The characters words are written with, kana and kanji, as handwriting recognition takes them:
 * several are written the same way (ロ and 口, へ and ヘ, つ and っ), so one stands for all of them
 * ([of]) until the character before says which it is ([forms]).
 */
internal object WrittenCharacter {
    /** Kana and the kanji (or the other kana) written the same: the kana, then the other */
    private val twins = listOf("ロ口", "エ工", "カ力", "タ夕", "ト卜", "ニ二", "ハ八", "ー一", "へヘ", "べベ", "ぺペ", "りリ", "ノ丿", "ム厶", "ヨ彐", "ヒ匕", "メ乂")
        .associate { it.substring(0, 1) to it.substring(1) }
    private val kanaOf = twins.entries.associate { (kana, other) -> other to kana }

    /** Kanji much like a kana, but not the same: only the kana's strokes count for both */
    private val alike = mapOf("才" to "オ", "千" to "チ")

    /** Twins that are no word or part of one on their own, or hardly: they come after their kana */
    private const val RARE = "卜丿厶彐匕乂"

    private const val BIG = "あいうえおつやゆよわアイウエオツヤユヨワカケ"
    private const val LITTLE = "ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ"

    /** What [candidate], a recognizer's, is: the one that stands for all those written the same; null if it's neither kana nor kanji */
    fun of(candidate: String): String? {
        val text = candidate.trim()
        val little = if (text.length == 1) LITTLE.indexOf(text) else -1
        val big = if (little >= 0) BIG.substring(little, little + 1) else text
        val character = if (big.length == 1 && isKana(big[0])) big else WrittenKanji.of(big)?.takeIf(::isInWords) ?: return null
        return kanaOf[character] ?: character
    }

    /** The kana whose strokes [character] ([of]) has */
    fun shapeOf(character: String): String = alike[character] ?: character

    /**
     * What [character] ([of]) may be after [before] (null at the start), the likeliest first: the
     * katakana after katakana, ー after any kana, else the kanji, or the hiragana; a small kana
     * after the big one, or before it if it's written [small], and none at the start of a word.
     */
    fun forms(character: String, before: Char?, small: Boolean): List<String> {
        val twin = twins[character]
        val both = when {
            twin == null -> listOf(character)
            twin in RARE -> listOf(character, twin)
            character == "ー" -> if (before != null && isKana(before)) listOf(character, twin) else listOf(twin, character)
            else -> {
                val afterKatakana = before != null && isKatakana(before)
                // へ's twin is the katakana, ロ's the kanji
                if (isKatakana(character[0]) == afterKatakana) listOf(character, twin) else listOf(twin, character)
            }
        }
        if (before == null) return both
        return both.flatMap { form ->
            val little = BIG.indexOf(form).takeIf { it >= 0 }?.let { LITTLE.substring(it, it + 1) }
            // ヵ, ヶ and ゎ are rare: only when written small
            if (little == null || !small && little in "ヵヶゎヮ") listOf(form) else if (small) listOf(little, form) else listOf(form, little)
        }
    }

    /** Not radicals and strokes, nor the kanji beyond Unicode's first plane, which fonts may not have */
    private fun isInWords(kanji: String) = kanji.length == 1 && (kanji[0] in "々〆〇" || kanji[0] in '\u3400'..'\u9fff' || kanji[0] in '\uf900'..'\ufaff')

    private fun isKatakana(c: Char) = c in 'ァ'..'ヺ' || c == 'ー'

    private fun isKana(c: Char) = c in 'ぁ'..'ゖ' || isKatakana(c)
}
