package de.niposch.yomitori.language

import de.niposch.yomitori.translation.TranslateDirection

/**
 * Which of the languages someone learns a text is in: by its script where that tells them apart
 * (Japanese beside Spanish), else by the small words every text is full of (Spanish beside German).
 */
object LanguageGuess {
    /** At least this part of a text's letters are its script's */
    private const val SHARE = 0.2

    /** At least this part of a text's words are its language's small ones */
    private const val SMALL = 0.12

    /** So many small words of another language than the one read a whole screen has to have, a text tapped */
    private const val ON_SCREEN = 8
    private const val IN_TEXT = 2

    /**
     * The one of [learned] that [text] is in; [current], the one read now, unless another is much
     * likelier. [screen]: it's all there is on the screen, some of it buttons and menus, which
     * need not be in the language of what's read.
     */
    fun of(text: String, learned: List<Language>, current: Language, screen: Boolean = false): Language {
        if (learned.size < 2) return current
        val letters = text.count(Char::isLetter)
        if (letters == 0) return current
        fun share(language: Language) = text.count { it.isLetter() && language.isText(it) }.toDouble() / letters
        // Kana are Japanese alone, kanji without any Chinese
        val kana = text.count { it in 'ぁ'..'ヿ' }
        val shares = learned.associateWith { language ->
            when {
                language.code == "zh" && kana > letters * KANA -> 0.0
                language.isJapanese && kana == 0 && letters >= SENTENCE && learned.any { it.code == "zh" } -> 0.0
                else -> share(language)
            }
        }
        val others = learned.filter { it.script != Script.LATIN && shares.getValue(it) >= SHARE }
        val best = others.maxOfOrNull { shares.getValue(it) }
        // A script of its own beats Latin letters, which are among every text
        val script = when {
            best == null -> Script.LATIN
            shares[current] == best -> current.script
            else -> others.first { shares[it] == best }.script
        }
        val group = learned.filter { it.script == script }
        if (group.isEmpty()) return current
        val stays = current.script == script
        if (stays && group.size == 1) return current
        val words = Words.of(text).map { text.substring(it).lowercase() }
        val small = group.associateWith { smallWords(words, it) }
        val likeliest = group.maxBy { small.getValue(it) }
        val count = small.getValue(likeliest)
        val sure = count >= (if (screen) ON_SCREEN else IN_TEXT) && count >= words.size * SMALL
        if (stays) return if (sure && count >= 2 * (small[current] ?: 0)) likeliest else current
        // From another script to Latin letters: a screen in Japanese has some too
        if (script == Script.LATIN && screen && !sure) return current
        return if (sure || group.size == 1) likeliest else group.first()
    }

    private fun smallWords(words: List<String>, language: Language) = words.count { it in TranslateDirection.COMMON[language.code].orEmpty() }

    /**
     * Whether [text] is clearly in another of [learned] than [current], and which: Latin letters
     * alone don't say so beside Japanese, whose apps have buttons in English.
     */
    fun elsewhere(text: String, learned: List<Language>, current: Language): Language? {
        val guess = of(text, learned, current).takeIf { it != current } ?: return null
        if (guess.script != Script.LATIN || current.script == Script.LATIN) return guess
        val words = Words.of(text).map { text.substring(it).lowercase() }
        return guess.takeIf { smallWords(words, it).let { small -> small >= IN_TEXT && small >= words.size * SMALL } }
    }

    private const val KANA = 0.05

    /** So many characters without kana are no Japanese sentence */
    private const val SENTENCE = 8
}
