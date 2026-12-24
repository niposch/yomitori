package de.niposch.yomitori.tools

import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.DictionarySettings
import de.niposch.yomitori.dictionary.FrequencySort
import de.niposch.yomitori.dictionary.Translator
import de.niposch.yomitori.dictionary.Yomitan
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import java.io.File

/**
 * Looks words up as the app would, to try a language's rules and dictionaries on the computer:
 * [args] are a folder to keep the imported dictionaries in, a folder with their zips (wty-es-en.zip,
 * cedict.zip…), the repository's frequency lists and a file of lines "es | Lo [buscaron] ayer | buscar":
 * the word tapped is in brackets, then the word it should find first (none: only shown).
 */
fun main(args: Array<String>) {
    val (kept, zips, frequencies, cases) = args.map(::File)
    val out = java.io.PrintStream(System.out, true, "UTF-8")
    var wrong = 0
    for ((code, lines) in cases.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { l -> l.split("|").map(String::trim) }.groupBy { it[0] }) {
        val language = Language.of(code)
        ActiveLanguage.provider = { language }
        val db = DictionaryDb(File(kept, code), File(kept, "$code.json"), { 0 }, { mapOf(0 to code) }) { null }
        val wanted = if (code == "zh") listOf("cedict.zip") else listOf("wty-$code-en.zip")
        for (zip in wanted.map { File(zips, it) } + File(frequencies, "$code.zip")) {
            val started = System.currentTimeMillis()
            runCatching { db.import(zip, code) {} }.onSuccess { out.println("$code: ${it.title}, ${it.terms} terms, on: ${it.enabled}, in ${System.currentTimeMillis() - started} ms") }
        }
        val sort = db.dictionaries().firstOrNull { it.frequencies > 0 }?.let { FrequencySort(it.title, true) }
        val translator = Translator(db, { sort })
        for (line in lines) {
            val at = line[1].indexOf('[')
            val text = line[1].replace("[", "").replace("]", "")
            val started = System.nanoTime()
            val result = translator.lookUp(text, at)
            val ms = (System.nanoTime() - started) / 1_000_000
            val first = result?.terms?.firstOrNull()
            val expected = line.getOrNull(2)?.takeIf { it.isNotEmpty() }
            val right = expected == null || first?.expression == expected
            if (!right) wrong++
            out.println("${if (right) "  " else "✗ "}$code ${line[1]} → " + result?.terms.orEmpty().take(4).joinToString(" · ") { t ->
                "${t.expression}${if (t.reading != t.expression) "【${t.reading}】" else ""} (${t.source}${if (t.inflections.isEmpty()) "" else ": " + t.inflections.joinToString(" ‹ ")})"
            } + (if (right) "" else ", not $expected") + " [$ms ms]")
            if (right && first != null) out.println("      " + Yomitan.glossaryItems(first.entries.first().glossary).joinToString(" ").replace('\n', ' ').take(140))
        }
    }
    out.println(if (wrong == 0) "All as expected" else "$wrong not as expected")
}
