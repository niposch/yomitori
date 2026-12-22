package de.niposch.yomitori.dictionary

import java.io.File

/**
 * The dictionaries Yomitori offers to download and import, for someone who has none: the ones
 * Yomitan recommends for Japanese, in the order lookups use them.
 */
object StarterDictionaries {
    enum class Kind { WORDS, NAMES, KANJI, FREQUENCY }

    /**
     * A dictionary to download from [url], of about [bytes]; [recommended]: one to have without
     * further thought, the others for who wants more. [title] is what its title starts with, which
     * goes on with its date in some.
     */
    data class Starter(val kind: Kind, val name: String, val url: String, val bytes: Long, val recommended: Boolean, private val title: Regex) {
        fun isIn(installed: List<DictionaryInfo>) = installed.any(::isThis)

        internal fun isThis(info: DictionaryInfo) = title.find(info.title)?.range?.first == 0
    }

    private fun startsWith(title: String) = Regex("^$title", RegexOption.IGNORE_CASE)

    val ALL = listOf(
        Starter(Kind.WORDS, "Jitendex", "https://github.com/stephenmk/stephenmk.github.io/releases/latest/download/jitendex-yomitan.zip", 38_900_000, true, startsWith("Jitendex")),
        Starter(Kind.NAMES, "JMnedict", "https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/JMnedict.zip", 11_400_000, true, startsWith("JMnedict")),
        Starter(Kind.KANJI, "KANJIDIC", "https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/KANJIDIC_english.zip", 700_000, true, startsWith("KANJIDIC")),
        Starter(Kind.FREQUENCY, "JPDB", "https://github.com/Kuuuube/yomitan-dictionaries/releases/download/yomitan-permalink/JPDB_v2.2_Frequency_Kana.zip", 6_000_000, true, startsWith("JPDB")),
        Starter(Kind.FREQUENCY, "BCCWJ", "https://github.com/Kuuuube/yomitan-dictionaries/releases/download/yomitan-permalink/BCCWJ_SUW_LUW_combined.zip", 18_700_000, false, startsWith("BCCWJ")),
        Starter(Kind.FREQUENCY, "Jiten", "https://api.jiten.moe/api/frequency-list/download?downloadType=yomitan", 5_000_000, false, startsWith("Jiten(?!dex)")),
    )

    /**
     * Those ticked to begin with: the recommended ones that aren't [installed], but for one of a
     * kind that's there already in another dictionary (JMdict for words, say)
     */
    fun preselected(installed: List<DictionaryInfo>): List<Starter> = ALL.filter { starter ->
        starter.recommended && !starter.isIn(installed) && installed.none {
            when (starter.kind) {
                Kind.WORDS -> it.terms > 0 && ALL.none { other -> other.kind == Kind.NAMES && other.isThis(it) }
                Kind.NAMES -> false
                Kind.KANJI -> it.kanji > 0
                Kind.FREQUENCY -> it.frequencies > 0
            }
        }
    }

    /**
     * Imports [starter] from [zip] into [db], before those that come after it in [ALL], whichever
     * was downloaded first.
     */
    fun import(db: DictionaryDb, starter: Starter, zip: File, onProgress: (DictionaryDb.Progress) -> Unit): DictionaryInfo {
        val info = db.import(zip, onProgress)
        val later = ALL.drop(ALL.indexOf(starter) + 1)
        val order = db.dictionaries()
        val at = order.indexOfFirst { other -> later.any { it.isThis(other) } }
        if (at in 0 until order.indexOfFirst { it.id == info.id }) db.moveTo(info.id, at)
        return info
    }
}
