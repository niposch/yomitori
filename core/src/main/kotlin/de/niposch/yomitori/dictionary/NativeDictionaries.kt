package de.niposch.yomitori.dictionary

import de.niposch.yomitori.dictionary.StarterDictionaries.Kind
import de.niposch.yomitori.dictionary.StarterDictionaries.Starter
import de.niposch.yomitori.dictionary.StarterDictionaries.startsWith

/**
 * The dictionaries that explain a language in another main language than English, the best there is
 * for each pair, and how much of the language each of them covers. None has every word, so the ones
 * in English stay beside them: they know the forms of words, and explain what these leave out.
 */
object NativeDictionaries {
    /**
     * How many percent of a language's 6,000 commonest words (the app's own frequency lists) each
     * dictionary has, measured in December 2026, and its size in tenths of a megabyte: "de 87 71".
     * Pairs under [LEAST] percent aren't worth a download.
     */
    private const val LEAST = 10

    /** WikDict's, made of the translations in all Wiktionaries; those it's sure enough of ([WordLists.WIKDICT_SCORE]) */
    private val WIKDICT = mapOf(
        "cs" to "de 89 49, fr 86 46, pl 76 41, ru 75 46, it 68 32, sv 66 31, es 65 33, fi 64 31, pt 63 31, nl 60 31, el 59 32, ja 56 28, bg 54 31, tr 53 26, da 51 25, zh 36 16, no 35 17, id 35 19",
        "de" to "fr 92 229, sv 90 184, es 87 164, ru 84 184, pl 84 157, it 83 157, cs 81 129, nl 80 145, pt 79 137, fi 74 145, el 74 124, tr 69 110, ja 65 112, bg 65 118, da 64 109, no 62 83, zh 47 57, id 40 76",
        "el" to "fr 89 79, de 81 73, pl 76 65, ru 71 72, es 71 64, it 69 64, pt 68 58, cs 66 51, fi 65 57, sv 64 53, nl 63 53, bg 61 50, ja 60 47, tr 58 43, da 57 41, id 43 31, zh 38 23, no 38 25",
        "es" to "fr 89 88, de 87 71, nl 85 55, pl 83 55, ru 79 60, pt 73 45, sv 72 45, it 68 45, fi 68 42, el 59 39, cs 59 36, ja 55 35, bg 54 37, tr 50 31, da 48 30, zh 41 21, no 39 20, id 33 21",
        "fr" to "de 94 161, ru 91 123, es 91 131, el 91 89, it 90 135, pt 89 96, nl 89 102, sv 87 90, pl 87 103, fi 87 97, cs 87 79, ja 76 79, da 76 62, bg 76 76, tr 73 66, no 63 41, zh 58 33, id 58 43",
        "id" to "fr 31 6, ru 23 4, pt 16 2, zh 15 3, sv 14 2, ja 13 2, nl 11 1, de 11 3, pl 10 1",
        "it" to "fr 86 88, de 85 61, pl 76 47, ru 71 54, pt 66 36, es 66 40, sv 64 34, cs 61 32, fi 60 36, nl 57 35, el 53 35, ja 52 30, bg 51 35, tr 45 29, da 44 26, zh 31 11, id 30 20, no 28 15",
        "ja" to "fr 31 30, de 31 22, ru 24 24, pl 20 17, zh 19 15, pt 19 16, sv 18 16, fi 18 16, es 17 17, nl 15 15, cs 15 14, it 14 14, el 13 16, tr 12 13, da 11 12, bg 11 15",
        "nl" to "fr 88 83, es 82 67, de 82 73, sv 67 50, ru 64 61, pt 64 49, pl 64 50, it 61 53, fi 58 49, cs 56 43, ja 55 41, da 53 37, tr 52 38, el 52 43, bg 51 44, no 44 23, id 37 27, zh 35 18",
        "pl" to "de 85 125, ru 84 129, fr 81 118, sv 79 91, es 75 109, cs 74 89, it 72 102, da 71 73, pt 67 90, nl 66 82, el 66 88, fi 64 90, bg 64 88, ja 62 74, tr 58 68, zh 52 34, no 44 44, id 41 47",
        "pt" to "fr 82 39, de 78 34, es 67 24, ru 65 29, sv 64 20, it 59 20, pl 58 21, nl 55 18, fi 54 18, ja 53 17, el 51 19, cs 49 16, da 46 14, tr 45 14, bg 45 17, zh 40 13, id 34 11, no 32 10",
        "ru" to "zh 91 128, fr 83 94, de 82 98, pl 81 84, fi 65 65, es 65 71, cs 65 62, sv 58 65, it 56 69, pt 54 64, tr 53 50, nl 49 59, el 48 60, ja 46 55, bg 43 59, da 41 47, no 36 31, id 29 35",
        "sv" to "de 90 109, fr 83 76, pl 82 62, fi 82 66, ru 76 71, es 76 63, pt 74 53, it 74 58, no 72 42, nl 71 52, da 67 45, cs 66 47, tr 65 43, ja 63 42, el 61 45, bg 61 45, id 43 25, zh 40 21",
        "tr" to "de 72 29, fi 68 26, ru 59 25, fr 58 23, sv 52 18, pl 49 17, pt 45 15, es 44 17, el 43 16, nl 42 15, ja 39 14, it 39 16, bg 39 15, cs 38 14, da 33 12, zh 30 9, no 27 9, id 25 9",
        "zh" to "fr 35 132, pl 23 104, de 22 124, ru 20 335, ja 17 96, pt 16 101, nl 10 97",
    )

    /** Wiktionaries' own, where WikDict has none or a smaller one */
    private val WIKTIONARY = mapOf(
        "ko" to "zh 92 73",
        "zh" to "ja 81 18, ko 53 10",
        "tr" to "ru 76 10",
        "uk" to "pl 67 18, ru 58 32, fr 33 30",
        "id" to "fr 63 7",
    )

    /** The translations a Wiktionary has for its own language's words: English's has the most */
    private val TRANSLATIONS = mapOf(
        "en" to "bg 82 20, cs 76 14, da 69 11, de 85 33, el 73 15, es 85 29, fa 43 6, fi 85 38, fr 85 30, hi 64 8, hu 77 18, id 54 6, it 82 22, ja 78 18, ko 70 11, " +
            "nl 79 18, no 58 7, pl 81 30, pt 84 23, ro 71 11, ru 85 33, sv 79 18, th 56 6, tr 70 12, uk 74 13, ar 73 11, vi 61 7, zh 72 25",
        "fr" to "ro 49 3, ar 47 5, uk 36 3, hu 35 2, ko 28 2, fa 25 1",
        "de" to "ro 59 7, hu 52 8, uk 37 9, fa 16 2, ar 19 2, ko 13 2, vi 10 2",
        "ru" to "uk 54 8, ro 36 3, hu 32 3, ko 27 2, ar 20 2, fa 18 2, hi 17 2, vi 15 2, th 15 1",
        "pl" to "uk 65 4, ar 52 1, hu 35 2, ro 20 1, ko 14 1, hi 11 1",
    )

    /** JMdict's translations, by the name its file and title have */
    private val JMDICT = mapOf("de" to "german 99 64", "ru" to "russian 93 35", "nl" to "dutch 83 31", "es" to "spanish 74 13", "fr" to "french 72 6")

    /** KANJIDIC's: the common kanji only */
    private val KANJIDIC = mapOf("es" to "spanish", "fr" to "french", "pt" to "portuguese")

    /** The National Institute of Korean Language's, which come with the app (scripts/make-korean-dictionaries.py) */
    private val KOREAN = mapOf("ja" to 89, "fr" to 88, "es" to 89, "ar" to 89, "vi" to 89, "th" to 89, "id" to 89, "ru" to 87)

    /** Codes some sources have for a language beside ours */
    private fun wiktionaryCode(code: String) = when (code) { "zh" -> "cmn"; "no" -> "nb"; else -> code }

    private class Known(val percent: Int, val bytes: Long)

    private fun Map<String, String>.known(language: String, into: String): Known? = this[language]?.split(", ")
        ?.firstOrNull { it.startsWith("$into ") }?.split(' ')?.let { (_, percent, size) -> Known(percent.toInt(), size.toLong() * 100_000) }?.takeIf { it.percent >= LEAST }

    private class Found(val starter: Starter, val percent: Int?)

    private fun words(name: String, language: String, into: String, url: String, bytes: Long, title: String, format: StarterDictionaries.Format = StarterDictionaries.Format.YOMITAN, unpacked: Long = bytes) =
        Starter(Kind.WORDS, name, url, bytes, true, startsWith(title), language, into, native = true, format = format, unpacked = unpacked)

    private fun find(language: String, into: String): List<Found> {
        if (into == "en" || into == language) return emptyList()
        if (language == "ja") {
            val words = JMDICT[into]?.split(' ')?.let { (name, percent, size) ->
                Found(words("JMdict", "ja", into, "$JMDICT_FILES/JMdict_$name.zip", size.toLong() * 100_000, "JMdict \\($name\\)"), percent.toInt())
            }
            val kanji = KANJIDIC[into]?.let { name ->
                Found(Starter(Kind.KANJI, "KANJIDIC", "$JMDICT_FILES/KANJIDIC_$name.zip", 300_000, true, startsWith("KANJIDIC \\($name\\)"), "ja", into, native = true), null)
            }
            return listOfNotNull(words ?: wikdict(language, into), kanji)
        }
        if (language == "zh") when (into) {
            "de" -> return listOf(Found(words("HanDeDict", "zh", "de", "https://raw.githubusercontent.com/gugray/HanDeDict/master/handedict.u8", 11_200_000, "HanDeDict", StarterDictionaries.Format.CEDICT, 62_000_000), 96))
            "fr" -> return listOf(Found(words("CFDICT", "zh", "fr", "https://chine.in/assets/cfdict/cfdict.u8", 3_500_000, "CFDICT", StarterDictionaries.Format.CEDICT), 99))
        }
        if (language == "ko") KOREAN[into]?.let {
            return listOf(Found(words("Korean Basic Dictionary", "ko", into, "${StarterDictionaries.ASSET}korean/$into.zip", 1_200_000, "Korean Basic Dictionary \\($into\\)"), it))
        }
        val found = WIKTIONARY.known(language, into)?.let {
            Found(words("Wiktionary", language, into, "$WIKTIONARY_FILES/$language/$into/wty-$language-$into.zip", it.bytes, "wty-$language-$into(?!-)"), it.percent)
        } ?: TRANSLATIONS.known(language, into)?.let {
            val name = "$language-${wiktionaryCode(into)}"
            Found(words("Wiktionary translations", language, into, "$WIKTIONARY_FILES/${name.replace('-', '/')}/wty-$name-gloss.zip", it.bytes, "wty-$name-gloss"), it.percent)
        } ?: wikdict(language, into)
        return listOfNotNull(found)
    }

    private fun wikdict(language: String, into: String): Found? = WIKDICT.known(language, into)?.let {
        Found(words("WikDict", language, into, "https://download.wikdict.com/dictionaries/sqlite/2/$language-$into.sqlite3", it.bytes, "WikDict \\($language-$into\\)", StarterDictionaries.Format.WIKDICT), it.percent)
    }

    /** Those that explain [language] in [into], if there are any */
    fun of(language: String, into: String): List<Starter> = find(language, into).map { it.starter }

    /**
     * How many percent of [language]'s common words are explained in [into]: 0 if there's no dictionary
     * for the two. Null if the question makes no sense: in English everything is, and a language isn't
     * translated into itself.
     */
    fun coverage(language: String, into: String): Int? =
        if (into == "en" || into == language) null else find(language, into).firstNotNullOfOrNull { it.percent } ?: 0

    private val TITLES = listOf(
        Regex("^WikDict \\(\\w+-(\\w+)\\)"), Regex("^wty-\\w+-(\\w+)"), Regex("^Wiktionary \\(\\w+-(\\w+)\\)"), Regex("^Korean Basic Dictionary \\((\\w+)\\)"), Regex("^(?:JMdict|KANJIDIC) \\((\\w+)\\)"),
    )
    private val NAMES = mapOf(
        "german" to "de", "russian" to "ru", "dutch" to "nl", "spanish" to "es", "french" to "fr", "portuguese" to "pt", "hungarian" to "hu", "swedish" to "sv", "slovenian" to "sl",
        "cmn" to "zh", "nb" to "no",
    )

    /** What the dictionary titled [title] is called where a meaning says where it's from: "WikDict", "Wiktionary" */
    fun source(title: String): String = if (title.startsWith("wty-")) "Wiktionary" else title.substringBefore(" (").substringBefore(" [").removeSuffix(".org")

    /** The language the definitions of the dictionary titled [title] are in, for one of these; JMdict's don't say it themselves */
    fun into(title: String): String? = when {
        title.startsWith("HanDeDict") -> "de"
        title.startsWith("CFDICT") -> "fr"
        title.startsWith("Jitendex") || title.startsWith("CC-CEDICT") -> "en"
        else -> TITLES.firstNotNullOfOrNull { it.find(title) }?.groupValues?.get(1)?.lowercase()?.let { NAMES[it] ?: it }
    }

    private const val JMDICT_FILES = "https://github.com/yomidevs/jmdict-yomitan/releases/latest/download"
    internal const val WIKTIONARY_FILES = "https://huggingface.co/datasets/daxida/wty-release/resolve/main/latest/dict"
}
