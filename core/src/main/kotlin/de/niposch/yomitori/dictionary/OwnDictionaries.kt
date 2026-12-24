package de.niposch.yomitori.dictionary

import de.niposch.yomitori.dictionary.StarterDictionaries.Kind
import de.niposch.yomitori.dictionary.StarterDictionaries.Starter
import de.niposch.yomitori.dictionary.StarterDictionaries.startsWith

/**
 * The dictionaries that explain a language in itself, for who is far enough to read German about
 * German: each language's own Wiktionary, ready-made (wty) or, where nobody has it so, made of it
 * for the app, and for Korean the Korean Basic Dictionary (both by scripts/make-definitions.py).
 */
object OwnDictionaries {
    /**
     * How many percent of a language's 6,000 commonest words (the app's own frequency lists, JPDB's
     * for Japanese) its dictionary explains, measured in December 2026, and its size in tenths of a megabyte
     */
    private val WIKTIONARY = mapOf(
        "en" to "100 1116", "es" to "95 224", "fr" to "99 770", "de" to "97 554", "it" to "91 133", "pt" to "96 126", "ru" to "99 841", "nl" to "98 263",
        "tr" to "96 147", "pl" to "97 232", "el" to "94 378", "cs" to "92 85", "ja" to "85 145", "zh" to "63 87",
    )

    /** Those that come with the app */
    private val WITH_THE_APP = mapOf("sv" to "97 35", "ko" to "89 19", "id" to "85 24", "uk" to "32 13")

    private fun known(language: String) = (WIKTIONARY[language] ?: WITH_THE_APP[language])?.split(' ')?.map { it.toInt() }

    /** The one that explains [language] in itself */
    internal fun of(language: String): Starter? {
        val bytes = (known(language) ?: return null)[1] * 100_000L
        fun words(name: String, url: String, title: String) = Starter(Kind.WORDS, name, url, bytes, false, startsWith(title), language, language)
        return when (language) {
            "ko" -> words("Korean Basic Dictionary", "${StarterDictionaries.ASSET}definitions/ko.zip", "Korean Basic Dictionary \\(ko\\)")
            in WITH_THE_APP -> words("Wiktionary", "${StarterDictionaries.ASSET}definitions/$language.zip", "Wiktionary \\($language-$language\\)")
            else -> words("Wiktionary", "${NativeDictionaries.WIKTIONARY_FILES}/$language/$language/wty-$language-$language.zip", "wty-$language-$language(?!-)")
        }
    }

    /** How many percent of [language]'s common words are explained in itself */
    fun coverage(language: String): Int = known(language)?.first() ?: 0
}
