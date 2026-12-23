package de.niposch.yomitori.tools

import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.Translator
import java.io.File

/**
 * Writes the entries real dictionaries have for any part of some sentences, right words and wrong
 * ones, for WordSplitterTest to split them with: `split-words.tsv` in its resources, with the
 * expression, reading, rules, score, whether it's a name, and its frequencies (JSON, between spaces).
 *
 * Then run scripts/split-fixture-frequencies.py, which puts freely licensed frequencies in place of the dictionaries'.
 *
 * Usage: SplitFixture <folder ImportDictionaries made> <sentences, one a line> <out.tsv>
 */
fun main(args: Array<String>) {
    val folder = File(args[0])
    val db = DictionaryDb(File(folder, "dictionaries"), File(folder, "dictionaries.json"), rasterSize = ::rasterSize)
    val names = db.enabledDictionaries().filter { it.title.startsWith("JMnedict") }.mapTo(HashSet()) { it.title }
    val translator = Translator(db)
    val lines = sortedSetOf<String>()
    for (line in File(args[1]).readLines()) for (part in line.split('\t')) {
        val text = part.replace("|", "")
        for (i in text.indices) for (match in translator.matches(text, i)) {
            val entry = match.entry
            // One kana's names and rare kanji are hundreds, and never win
            if (match.source.length == 1 && match.source != entry.expression && match.meta.isEmpty()) continue
            val frequencies = match.meta.filter { it.mode == "freq" }.joinToString(" ") { it.data.replace(" ", "") }
            lines += listOf(entry.expression, entry.reading, entry.rules, entry.score, if (entry.dictionary in names) 1 else 0, frequencies).joinToString("\t")
        }
    }
    File(args[2]).writeText("# From Jitendex (https://jitendex.org, CC BY-SA 4.0, from JMdict), JMnedict (EDRDG, CC BY-SA 4.0), and frequencies to replace with scripts/split-fixture-frequencies.py; made by SplitFixture\n" + lines.joinToString("\n") + "\n")
    println("${lines.size} entries")
}
