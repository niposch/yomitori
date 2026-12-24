package de.niposch.yomitori.anki

import de.niposch.yomitori.language.ActiveLanguage
import android.content.Context
import de.niposch.yomitori.YOMITORI_VERSION
import de.niposch.yomitori.R
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.DictionarySettings
import de.niposch.yomitori.dictionary.Translator
import de.niposch.yomitori.dictionary.WordSplitter
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.japanese.Japanese
import de.niposch.yomitori.japanese.KanjiParts
import de.niposch.yomitori.japanese.KanjiStrokes
import de.niposch.yomitori.stats.WordComments
import de.niposch.yomitori.stats.get

/** Fields filled for a test word, as a card would get them but without media, to try out markers and templates. */
object FieldPreview {
    /** The fields filled, the word they're for, the template errors, and the media they'd need (left empty) */
    class Result(val word: String, val fields: Map<String, String>, val errors: List<String>, val media: List<String>)

    /**
     * Fills [fields] (names to values with markers) for the first word of [text] with [templates]
     * (null: Yomitan's default ones); null if there's no dictionary entry for it. Blocks: call it
     * off the main thread.
     */
    fun fill(context: Context, anki: AnkiSettings, text: String, fields: Map<String, String>, templates: String?): Result? {
        val db = DictionaryDb.get(context)
        val settings = DictionarySettings(context)
        val translator = Translator(db, { settings.frequencySort(db) }, { settings.grouping() }, { settings.kinds(db) }) { settings.options() }
        val start = text.indexOfFirst(ActiveLanguage.current::isText)
        val term = (if (start < 0) null else translator.lookUp(text, start))?.terms?.firstOrNull() ?: return null
        val data = CardData(
            term, text, start, start + term.source.length, documentTitle = context.getString(R.string.app_name),
            parse = WordSplitter(translator)::split,
            frequencySort = settings.frequencySort(db),
            kanjiParts = KanjiParts.of(ActiveLanguage.current),
            kanjiStrokes = KanjiStrokes.of(ActiveLanguage.current),
            aliases = settings.aliases,
            yomitoriVersion = YOMITORI_VERSION,
            exampleSources = anki.exampleSources,
            examplesPerSource = anki.examplesPerSource,
            sentenceParsing = settings.sentenceParsing,
            conjugationRows = anki.conjugationCardRows,
            // As if its first definition were marked, so {marked-glossary} shows something
            marked = MarkedGlossary.term(term, listOf(MarkedGlossary.Mark(0))),
            // The word's comment, else one as an example, so {comment} shows something
            comment = WordComments.get(context).get(term.expression, term.reading) ?: context.getString(R.string.comment_sample),
        )
        val format = CardFormat(deck = "Test", model = "Test", fields = fields)
        val note = YomitanRenderer(context, anki, format, templates).render(data, null, null)
        val media = List(note.requirements.length()) { note.requirements.getJSONObject(it).optString("type") }.distinct()
        return Result(term.source, note.fields, note.errors, media)
    }
}
