package de.niposch.yomitori.dictionary

import java.io.File

/**
 * The dictionaries Yomitori offers to download and import, for someone who has none, for each
 * language in the order lookups use them: for Japanese the ones Yomitan recommends; for the others
 * Wiktionary's (wty, CC BY-SA 4.0), CC-CEDICT for Chinese, and a list of how common words are that
 * comes with the app (scripts/make-frequency-lists.py). For who speaks another language than
 * English best, the dictionaries in it come first ([NativeDictionaries]); for who wants a language
 * explained in itself, the one that does ([OwnDictionaries]).
 */
object StarterDictionaries {
    enum class Kind { WORDS, NAMES, KANJI, FREQUENCY }

    /** What a dictionary's file is: ready to import, or a word list to make one of ([WordLists]) */
    enum class Format { YOMITAN, WIKDICT, CEDICT }

    /**
     * A dictionary to download from [url], of about [bytes]; [recommended]: one to have without
     * further thought, the others for who wants more. [title] is what its title starts with, which
     * goes on with its date in some. [language]: the one it's for, by its code; [into]: the one its
     * definitions are in, where there are several to choose from. [native]: it explains in the user's
     * main language, or in [language] itself if they want that, beside one in English. [unpacked]: what arrives, if it's packed on the way. [id] tells it from all others.
     */
    data class Starter(
        val kind: Kind, val name: String, val url: String, val bytes: Long, val recommended: Boolean, private val title: Regex,
        val language: String = "ja", val into: String? = null, val native: Boolean = false, val format: Format = Format.YOMITAN, val unpacked: Long = bytes,
    ) {
        val id: String get() = if (language == "ja" && into == null) name else listOfNotNull(name, language, into).joinToString("-")

        /** Its file in the app's assets, if it comes with the app rather than being downloaded */
        val asset: String? get() = url.takeIf { it.startsWith(ASSET) }?.removePrefix(ASSET)

        fun isIn(installed: List<DictionaryInfo>) = installed.any(::isThis)

        internal fun isThis(info: DictionaryInfo) = title.find(info.title)?.range?.first == 0
    }

    internal fun startsWith(title: String) = Regex("^$title", RegexOption.IGNORE_CASE)

    internal const val ASSET = "asset:"

    private val JAPANESE = listOf(
        Starter(Kind.WORDS, "Jitendex", "https://github.com/stephenmk/stephenmk.github.io/releases/latest/download/jitendex-yomitan.zip", 38_900_000, true, startsWith("Jitendex")),
        Starter(Kind.NAMES, "JMnedict", "https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/JMnedict.zip", 11_400_000, true, startsWith("JMnedict")),
        Starter(Kind.KANJI, "KANJIDIC", "https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/KANJIDIC_english.zip", 700_000, true, startsWith("KANJIDIC(?! \\()")),
        Starter(Kind.FREQUENCY, "JPDB", "https://github.com/Kuuuube/yomitan-dictionaries/releases/download/yomitan-permalink/JPDB_v2.2_Frequency_Kana.zip", 6_000_000, true, startsWith("JPDB")),
        Starter(Kind.FREQUENCY, "BCCWJ", "https://github.com/Kuuuube/yomitan-dictionaries/releases/download/yomitan-permalink/BCCWJ_SUW_LUW_combined.zip", 18_700_000, false, startsWith("BCCWJ")),
        Starter(Kind.FREQUENCY, "Jiten", "https://api.jiten.moe/api/frequency-list/download?downloadType=yomitan", 5_000_000, false, startsWith("Jiten(?!dex)")),
    )

    /**
     * Wiktionary's dictionaries of each language's words, by the language of their definitions, and
     * how many tenths of a megabyte they are; those with too few words are left out. English
     * Wiktionary has by far the most.
     */
    private val WIKTIONARY = mapOf(
        "en" to "en 1116, fr 85, zh 56, pl 51, ru 51, el 48, ja 44, tr 29, de 21, ko 21, es 17, it 15, cs 11, pt 10, nl 9",
        "es" to "en 224, es 224, fr 65, el 40, zh 34, nl 27, pl 20, ru 11",
        "fr" to "en 112, fr 770, tr 35, zh 31, el 30, cs 20, nl 19, ru 17, pl 14, de 9",
        "de" to "en 174, de 554, fr 172, zh 57, ru 51, el 27, pl 25, cs 15, tr 10",
        "it" to "en 174, fr 200, it 133, el 35, tr 28, zh 27, pl 21",
        "ko" to "en 76, zh 73, ja 13, fr 11",
        "zh" to "en 215, zh 87, ja 18, fr 10, ko 10",
        "pt" to "en 117, pt 126, fr 52, zh 19",
        "ru" to "en 264, ru 841, fr 85, zh 77, pl 16, ko 10",
        "nl" to "en 87, nl 263, fr 26, zh 9",
        "sv" to "en 84, el 23, fr 21, de 17, zh 14, pl 11",
        "tr" to "en 179, tr 147, el 14, ru 10",
        "pl" to "en 222, pl 232, fr 16, de 14, ru 14, zh 12",
        "el" to "en 61, el 378, tr 66, pl 11, fr 9",
        "uk" to "en 100, ru 32, fr 30, pl 18",
        "cs" to "en 78, cs 85, fr 56, de 25, pl 16, ru 10",
        "id" to "en 41",
    )

    private fun wiktionary(language: String, into: String, bytes: Long, recommended: Boolean) = Starter(
        Kind.WORDS, "Wiktionary", "https://huggingface.co/datasets/daxida/wty-release/resolve/main/latest/dict/$language/$into/wty-$language-$into.zip",
        bytes, recommended, startsWith("wty-$language-$into(?!-)"), language, into,
    )

    /**
     * [language]'s, for someone who speaks [speaks] best: those in their language first, then the ones in
     * English, recommended as well, as they have the words and forms the others don't. The one that explains
     * the language in itself comes before them all if that's wanted ([own]), else after them, for who looks for it.
     */
    fun of(language: String, speaks: String = "en", own: Boolean = false): List<Starter> {
        val itself = OwnDictionaries.of(language)?.copy(recommended = own || language == "en", native = own)
        val native = listOfNotNull(itself?.takeIf { own }) + NativeDictionaries.of(language, speaks)
        if (language == "ja") return Kind.entries.flatMap { kind ->
            native.filter { it.kind == kind } + JAPANESE.filter { it.kind == kind } + listOfNotNull(itself?.takeIf { !own && it.kind == kind })
        }
        val sizes = WIKTIONARY[language]?.split(", ")?.associate { it.substringBefore(' ') to it.substringAfter(' ').toLong() * 100_000 } ?: return emptyList()
        val words = native + (listOf("en", speaks).distinct().filter { it in sizes && it != language }
            .map { wiktionary(language, it, sizes.getValue(it), recommended = it == "en" && language != "zh") } + listOfNotNull(itself)).filter { native.none { n -> n.id == it.id } }
        val chinese = if (language != "zh") emptyList() else listOf(
            Starter(Kind.WORDS, "CC-CEDICT", "https://github.com/MarvNC/cc-cedict-yomitan/releases/latest/download/CC-CEDICT.zip", 7_800_000, true, startsWith("CC-CEDICT(?! Hanzi)"), "zh"),
        )
        val hanzi = if (language != "zh") emptyList() else listOf(
            Starter(Kind.KANJI, "CC-CEDICT Hanzi", "https://github.com/MarvNC/cc-cedict-yomitan/releases/latest/download/CC-CEDICT.Hanzi.zip", 4_400_000, true, startsWith("CC-CEDICT Hanzi"), "zh"),
        )
        return words.filter { it.native } + chinese + words.filter { !it.native } + hanzi +
            Starter(Kind.FREQUENCY, "Word frequency", "${ASSET}frequency/$language.zip", 200_000, true, startsWith("Word frequency \\($language\\)"), language)
    }

    /** The one that explains [language] in itself, if there is one */
    fun own(language: String): Starter? = OwnDictionaries.of(language)

    /** The Japanese ones */
    val ALL = JAPANESE

    /**
     * Those of [of] ticked to begin with: the recommended ones that aren't [installed], but for one of a
     * kind that's there already in another dictionary (JMdict for words, say). One in the main language,
     * one in the language itself and one in English don't stand in for each other.
     */
    fun preselected(installed: List<DictionaryInfo>, of: List<Starter> = ALL): List<Starter> = of.filter { starter ->
        starter.recommended && !starter.isIn(installed) && (starter.native || installed.filter { NativeDictionaries.into(it.title) in listOf(null, "en") }.none {
            when (starter.kind) {
                Kind.WORDS -> it.terms > 0 && of.none { other -> other.kind == Kind.NAMES && other.isThis(it) }
                Kind.NAMES -> false
                Kind.KANJI -> it.kanji > 0
                Kind.FREQUENCY -> it.frequencies > 0
            }
        })
    }

    /**
     * Imports [starter] from [zip] into [db], before those that come after it in its language's, whichever
     * was downloaded first, for someone who speaks [speaks] best and wants the language explained in itself or not ([own]).
     */
    fun import(db: DictionaryDb, starter: Starter, zip: File, speaks: String = "en", own: Boolean = false, onProgress: (DictionaryDb.Progress) -> Unit): DictionaryInfo {
        // A damaged one's place and switches are the new one's
        db.damaged().firstOrNull(starter::isThis)?.let { return db.replace(it.id, zip, onProgress) }
        val info = db.import(zip, starter.language, onProgress)
        val all = of(starter.language, speaks, own)
        val later = all.drop(all.indexOfFirst { it.id == starter.id } + 1)
        val order = db.dictionaries()
        val at = order.indexOfFirst { other -> later.any { it.isThis(other) } }
        if (at in 0 until order.indexOfFirst { it.id == info.id }) db.moveTo(info.id, at)
        // Its place among those of its own language's profiles, which needn't be in use
        if (speaks != "en" || own) preferLanguage(db, starter.language, speaks, own)
        return info
    }

    /**
     * Puts [db]'s dictionaries that explain [language] in [speaks] before those in other languages, or the one
     * that explains it in itself before those too ([own]): the first one's meanings are what a result shows.
     * Dictionaries that aren't from here stay where they are.
     */
    fun preferLanguage(db: DictionaryDb, language: String, speaks: String, own: Boolean = false) {
        val wanted = of(language, speaks, own)
        // Those of the kind there are for any main language, and in English; the last put first is the first
        for (starter in wanted.filter { it.native }.ifEmpty { listOfNotNull(wanted.firstOrNull()) }.reversed()) {
            db.putBefore(language, starter::isThis) { other -> !starter.isThis(other) && other.language == language && isOffered(other, language, starter.kind) }
        }
    }

    /** Whether [info] is one of those offered to anyone who learns [language], of [kind] */
    private fun isOffered(info: DictionaryInfo, language: String, kind: Kind) =
        of(language, NativeDictionaries.into(info.title) ?: "en").any { it.kind == kind && it.isThis(info) }
}
