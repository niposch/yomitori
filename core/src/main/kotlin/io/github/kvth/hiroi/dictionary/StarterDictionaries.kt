package io.github.kvth.hiroi.dictionary

import java.io.File

/**
 * The dictionaries Hiroi downloads and imports at the press of a button, for someone who has none:
 * the ones Yomitan recommends for Japanese, one for each thing lookups need. A dictionary of the
 * same kind that's there already, whichever it is, counts as that one.
 */
object StarterDictionaries {
    enum class Kind { WORDS, KANJI, FREQUENCY }

    /** A dictionary to download from [url], of about [bytes] */
    data class Starter(val kind: Kind, val name: String, val url: String, val bytes: Long)

    val ALL = listOf(
        Starter(Kind.WORDS, "Jitendex", "https://github.com/stephenmk/stephenmk.github.io/releases/latest/download/jitendex-yomitan.zip", 38_900_000),
        Starter(Kind.KANJI, "KANJIDIC", "https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/KANJIDIC_english.zip", 700_000),
        Starter(Kind.FREQUENCY, "JPDB", "https://github.com/Kuuuube/yomitan-dictionaries/releases/download/yomitan-permalink/JPDB_v2.2_Frequency_Kana.zip", 6_000_000),
    )

    /** Those of [ALL] of a kind that none of [installed] is */
    fun missing(installed: List<DictionaryInfo>): List<Starter> = ALL.filter { starter ->
        installed.none {
            when (starter.kind) {
                Kind.WORDS -> it.terms > 0
                Kind.KANJI -> it.kanji > 0
                Kind.FREQUENCY -> it.frequencies > 0
            }
        }
    }

    /**
     * Downloads and imports the [missing] ones into [db], one after the other, each through a file
     * in [folder]. One that fails ends it with its exception; those before it stay, so trying
     * again goes on from there. [onDownload] gets the bytes so far and the total (-1 if unknown),
     * [onImport] how far the import is.
     */
    fun install(
        db: DictionaryDb,
        folder: File,
        onDownload: (Starter, Long, Long) -> Unit,
        onImport: (Starter, DictionaryDb.Progress) -> Unit,
        download: (String, File, (Long, Long) -> Unit) -> Unit = DictionaryUpdates::download,
    ) {
        for (starter in missing(db.dictionaries())) {
            val zip = File(folder, "starter.zip")
            try {
                onDownload(starter, 0, starter.bytes)
                download(starter.url, zip) { done, total -> onDownload(starter, done, total) }
                db.import(zip) { onImport(starter, it) }
            } finally {
                zip.delete()
            }
        }
    }
}
