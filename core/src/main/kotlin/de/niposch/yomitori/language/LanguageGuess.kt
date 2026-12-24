package de.niposch.yomitori.language

import de.niposch.yomitori.translation.TranslateDirection
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

/**
 * Which of the languages someone learns a text is in: by its script where that tells them apart
 * (Japanese beside Spanish), else by its words and letters (Spanish beside German, Ukrainian beside Russian).
 */
object LanguageGuess {
    /** At least this part of a text's letters are its script's */
    private const val SHARE = 0.2

    /** At least this part of a text's words are its language's small ones */
    private const val SMALL = 0.12

    /** So many small words of another language than the one read a whole screen has to have, a text tapped */
    private const val ON_SCREEN = 8
    private const val IN_TEXT = 2

    /** By how much another language of the same script has to be likelier than the one read ([scores]), for a whole screen and for a text tapped */
    private const val SURE_ON_SCREEN = 15.0
    private const val SURE_IN_TEXT = 4.0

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
        val scores = if (group.size > 1) scores(text, group) else emptyMap()
        val likeliest = group.maxBy { scores[it] ?: 0.0 }
        // The small words two languages share (Russian's and Ukrainian's на, не, у) say nothing of which it is, the other words and the letters do
        if (stays) return if (scores.getValue(likeliest) - scores.getValue(current) >= (if (screen) SURE_ON_SCREEN else SURE_IN_TEXT)) likeliest else current
        // From another script to Latin letters: a screen in Japanese has some too
        if (script == Script.LATIN && screen) {
            val words = Words.of(text).map { text.substring(it).lowercase() }
            val count = group.maxOf { smallWords(words, it) }
            if (count < ON_SCREEN || count < words.size * SMALL) return current
        }
        return likeliest
    }

    private fun small(language: Language) = TranslateDirection.COMMON[language.code].orEmpty()

    private fun smallWords(words: List<String>, language: Language) = small(language).let { small -> words.count { it in small } }

    private val commonWords = ConcurrentHashMap<String, Map<String, Int>>()

    /** The commonest words of [language], if it has an alphabet, by how common they are (scripts/make-common-words.py) */
    private fun commonWords(language: Language): Map<String, Int> {
        if (!commonWords.containsKey(language.code)) prepare(listOf(language))
        return commonWords.getValue(language.code)
    }

    /** Loads the words of [languages] that aren't yet, in one go through their file: ahead of the first [of], which waits for them otherwise */
    fun prepare(languages: List<Language>) {
        val missing = languages.map { it.code }.filterTo(HashSet()) { !commonWords.containsKey(it) }
        if (missing.isEmpty()) return
        LanguageGuess::class.java.getResourceAsStream("common-words.txt")!!.bufferedReader().use { reader ->
            while (missing.isNotEmpty()) {
                val line = reader.readLine() ?: break
                val code = line.substringBefore(' ')
                if (!missing.remove(code)) continue
                val words = HashMap<String, Int>()
                line.split(' ').forEachIndexed { i, word -> if (i > 0) words[word] = i - 1 }
                commonWords[code] = words
            }
        }
        for (code in missing) commonWords[code] = emptyMap()
    }

    /** What an unknown word counts as, by rank; what the commonest do; and a small one */
    private const val NO_WORD = 40_000
    private const val FIRST = 20.0
    private const val SMALL_WORD = 3.0

    /** What a letter the language hasn't counts against it */
    private const val FOREIGN_LETTER = 3.0

    /** What follows an elided article has at least so many letters */
    private const val ELIDED = 3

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

    /**
     * The one of [learned] that [text], all there is to read in a picture, is in: by its script,
     * then by the small words and the letters only some languages have, of which a few words
     * have enough; [usual] if nothing says so. [surest]: the one whose recognizer was surest of it,
     * which tells a few Chinese characters from Japanese ones.
     */
    fun inPicture(text: String, learned: List<Language>, usual: Language, surest: Language = usual): Language {
        val letters = text.count(Char::isLetter)
        if (letters == 0) return usual
        val kana = text.count { it in 'ぁ'..'ヿ' && it != '・' && it != 'ー' }
        fun share(language: Language) = when {
            language.code == "zh" && kana > letters * KANA -> 0.0
            language.isJapanese && kana == 0 && text.lineSequence().any { it.count(Char::isLetter) >= SENTENCE } && learned.any { it.code == "zh" } -> 0.0
            else -> text.count { it.isLetter() && language.isText(it) }.toDouble() / letters
        }
        val shares = learned.filter { it.script != Script.LATIN }.associateWith(::share)
        val most = shares.values.maxOrNull() ?: 0.0
        val group = if (most >= IN_PICTURE) shares.filterValues { it == most }.keys.toList() else learned.filter { it.script == Script.LATIN }
        if (group.isEmpty()) return usual
        val scores = scores(text, group)
        val best = scores.values.max()
        fun best(language: Language) = scores[language] == best
        return surest.takeIf { it.hasKanji && best(it) } ?: usual.takeIf(::best) ?: group.first(::best)
    }

    /** How likely [text] is in each of [group], languages of one script, by its words and the letters only some of them have */
    private fun scores(text: String, group: List<Language>): Map<Language, Double> {
        // uscita of l'uscita, but don't and I've as they are
        val words = Words.of(text).map { text.substring(it).lowercase().replace('’', '\'') }.map { word -> word.substringAfterLast('\'').takeIf { it.length >= ELIDED } ?: word }
        val accents = text.lowercase().filter { it in ALL_LETTERS }
        // How likely each language's words are, as its commoner ones are the likelier (by Zipf's law)
        prepare(group)
        fun score(language: Language): Double {
            val own = LETTERS[language.code].orEmpty()
            val ranks = commonWords(language)
            return -words.sumOf { word -> if (word in small(language)) SMALL_WORD else ln((ranks[word] ?: NO_WORD) + FIRST) } - accents.count { it !in own } * FOREIGN_LETTER
        }
        return group.associateWith(::score)
    }

    /** Whether [text], read in a picture, has enough of [language]'s script to be in it, though there may be Latin letters beside it */
    fun isIn(text: String, language: Language): Boolean = text.count { it.isLetter() && language.isText(it) } >= text.count(Char::isLetter) * IN_PICTURE && language.hasText(text)

    private const val IN_PICTURE = 0.08

    /** The letters a language has that others of its script haven't */
    private val LETTERS = mapOf(
        "es" to "áéíóúüñ¿¡", "fr" to "àâæçéèêëîïôœùûüÿ", "de" to "äöüß", "it" to "àèéìíîòóù", "pt" to "áâãàçéêíóôõúü",
        "nl" to "éëïöüè", "sv" to "åäöé", "tr" to "çğıöşüâîû", "pl" to "ąćęłńóśźż", "cs" to "áčďéěíňóřšťúůýž",
        "ru" to "ыэъё", "uk" to "іїєґ",
    )
    private val ALL_LETTERS = LETTERS.values.flatMap { it.toList() }.toSet()

    private const val KANA = 0.05

    /** So many characters without kana are no Japanese sentence */
    private const val SENTENCE = 8
}
