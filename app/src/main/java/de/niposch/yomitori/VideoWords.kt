package de.niposch.yomitori

import android.content.Context
import android.os.Bundle
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.DictionarySettings
import de.niposch.yomitori.dictionary.Meanings
import de.niposch.yomitori.dictionary.Translator
import de.niposch.yomitori.dictionary.WordSplitter
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.japanese.Grammar
import de.niposch.yomitori.japanese.Japanese
import de.niposch.yomitori.japanese.Morpheme
import de.niposch.yomitori.language.InflectionHints
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.PatternHints
import de.niposch.yomitori.marks.KnownWords
import java.util.stream.Collectors

/**
 * What's in a video's lines, for an app that says so before they're watched, as Kikitori does: the
 * words, how common they are and how well they're known, what they mean, and the grammar
 * (docs/lookup-intent.md). In the language given, which the settings profile in use is for. Not on the main thread: a whole video's lines take a moment.
 */
internal object VideoWords {
    /**
     * How well words are known, by their cards in Anki. [anki]: whether there's a collection to go by at
     * all. [of]: [NO_CARD], 0 for one never studied, or 1 to 6 as the dots of a result's Anki tag (NoteMemory's level + 1)
     */
    private class Knowledge(val anki: Boolean, val of: (word: String) -> Int)

    /** As of the last sync with Anki; a sync that found no words says nothing of them */
    private fun knowledge(context: Context): Knowledge {
        val levels = KnownWords.levels(context)?.takeIf { (KnownWords.syncInfo(context)?.words ?: 0) > 0 } ?: return Knowledge(anki = false) { NO_CARD }
        return Knowledge(anki = true, levels)
    }

    /**
     * How well [found] is known. A card may have it in kana where the dictionary has kanji (やっぱり, 矢っ張り):
     * that counts if the line has it in kana too, or 神 would be known by a card for 髪's かみ.
     */
    private fun Knowledge.of(line: String, found: WordSplitter.Found): Int {
        val level = of(found.expression)
        return if (level != NO_CARD || !Japanese.isKanaOnly(line.substring(found.start, found.end))) level else of(found.reading)
    }

    /** The dictionaries as they are now, and as the user has them set */
    private class Dictionaries(context: Context, val language: Language) {
        val db = DictionaryDb.get(context)
        val settings = DictionarySettings(context)
        val translator = Translator(db, { settings.frequencySort(db) }, { settings.grouping() }, { settings.kinds(db) }, { language }) { settings.options() }

        fun splitter(split: ((String) -> List<Morpheme>)? = null) = WordSplitter(translator, { language }) { split }
    }

    /** The words of [lines] that say something, names left out, an entry in each array for one in one line; null without a dictionary of words */
    fun words(context: Context, language: Language, lines: List<String>): Bundle? {
        val dictionaries = Dictionaries(context, language)
        if (!dictionaries.db.hasWords()) return null
        val split = if (language.isJapanese && lines.isNotEmpty() && GrammarData.isReady(context)) finder(context)?.split else null
        val splitter = dictionaries.splitter(split)
        // On all cores: someone waits for it
        val found = lines.indices.toList().parallelStream().map { i -> splitter.words(lines[i]).filter { !it.name }.map { i to it } }.collect(Collectors.toList()).flatten()
        val knowledge = knowledge(context)
        return Bundle().apply {
            putBoolean(Protocol.Key.ANKI, knowledge.anki)
            putIntArray(Protocol.Key.LINES, found.map { it.first }.toIntArray())
            putIntArray(Protocol.Key.STARTS, found.map { it.second.start }.toIntArray())
            putIntArray(Protocol.Key.ENDS, found.map { it.second.end }.toIntArray())
            putStringArray(Protocol.Key.WORDS, found.map { it.second.expression }.toTypedArray())
            putStringArray(Protocol.Key.READINGS, found.map { it.second.reading }.toTypedArray())
            putIntArray(Protocol.Key.RANKS, found.map { it.second.rank ?: 0 }.toIntArray())
            putIntArray(Protocol.Key.STATES, found.map { (i, word) -> knowledge.of(lines[i], word) }.toIntArray())
        }
    }

    /** What each of [words] means, in a few words: the first sense of the first dictionary that has it; "" where none does */
    fun meanings(context: Context, language: Language, words: Array<String>, readings: Array<String>): Bundle? {
        if (words.size != readings.size || words.size > MOST_MEANINGS) return null
        val translator = Dictionaries(context, language).translator
        return Bundle().apply {
            putStringArray(Protocol.Key.MEANINGS, Array(words.size) { i ->
                translator.lookUpWord(words[i], readings[i])?.terms?.firstOrNull()?.entries.orEmpty()
                    .firstNotNullOfOrNull { Meanings.usual(Meanings.senses(it.glossary)) }?.let(Meanings::brief).orEmpty()
            })
        }
    }

    /**
     * The grammar in [lines] that a lookup there would point out: not what's too plain, nor what "Got it"
     * was tapped on. Null without the download for it, which only Japanese needs, or if pointing it out is turned off.
     */
    fun grammar(context: Context, language: Language, lines: List<String>): Bundle? {
        val settings = DictionarySettings(context)
        if (!settings.grammar) return null
        val finder = when {
            language.isJapanese -> (if (GrammarData.isReady(context)) finder(context) else null) ?: return null
            language.code == "zh" -> PatternHints
            else -> {
                val splitter = Dictionaries(context, language).splitter()
                InflectionHints(language) { line -> splitter.words(line).map { InflectionHints.Word(it.start, it.end, it.inflections) } }
            }
        }
        val known = settings.knownGrammar
        val found: List<Pair<Int, Grammar.Found>> = lines.indices.toList().parallelStream().map { i -> finder.notable(lines[i], known).map { i to it } }.collect(Collectors.toList()).flatten()
        return Bundle().apply {
            putIntArray(Protocol.Key.LINES, found.map { it.first }.toIntArray())
            putIntArray(Protocol.Key.STARTS, found.map { it.second.start }.toIntArray())
            putIntArray(Protocol.Key.ENDS, found.map { it.second.end }.toIntArray())
            putStringArray(Protocol.Key.IDS, found.map { it.second.point.id }.toTypedArray())
            putStringArray(Protocol.Key.NAMES, found.map { it.second.point.name }.toTypedArray())
            putStringArray(Protocol.Key.MEANINGS, found.map { it.second.point.brief }.toTypedArray())
            putIntArray(Protocol.Key.LEVELS, found.map { it.second.point.level ?: 0 }.toIntArray())
        }
    }

    /** It loads in the background at first, which this waits for */
    private fun finder(context: Context): Grammar.Finder? {
        repeat(LOADING_TRIES) {
            GrammarData.finder(context)?.let { return it }
            Thread.sleep(LOADING_MS)
        }
        return null
    }

    private const val NO_CARD = -1
    private const val MOST_MEANINGS = 100
    private const val LOADING_TRIES = 60
    private const val LOADING_MS = 250L
}
