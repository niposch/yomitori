package de.niposch.yomitori.anki

import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.ConjugationTable
import de.niposch.yomitori.settings.KeyValueStore

/**
 * Where to find Anki and which deck/field holds the words. Lookups check Anki once both are chosen.
 * [openAnkiDroid] reaches AnkiDroid on the phone, where there is one.
 */
class AnkiSettings(
    private val prefs: KeyValueStore,
    private val openAnkiDroid: () -> AnkiBackend = { throw UnsupportedOperationException("No AnkiDroid here") },
) {

    /** How Yomitori reaches Anki: "ankiconnect" ([url]) or "ankidroid" (AnkiDroid on this phone, directly). */
    var backend: String
        get() = prefs.getString("backend", null)?.takeIf { it in BACKENDS } ?: "ankiconnect"
        set(value) = prefs.edit().putString("backend", value).apply()

    /**
     * Where nothing about Anki was chosen yet, AnkiDroid it is, without AnkiConnect's address and
     * key to wonder about. Kept, so that what's chosen next stays with it; anyone who has a deck, a
     * card format or an address has used AnkiConnect, the default before, and stays with that.
     */
    fun startWithAnkiDroid() {
        if (prefs.getString("backend", null) == null && prefs.getString("url", null) == null && deck.isEmpty() && !cardFormat.complete) backend = "ankidroid"
    }

    val ankiDroid get() = backend == "ankidroid"

    /** Which Anki the marks' cached notes came from: they're read again for another. */
    val source get() = if (ankiDroid) "ankidroid" else url

    var url: String
        get() = prefs.getString("url", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_URL
        set(value) = prefs.edit().putString("url", value.trim()).apply()

    var apiKey: String
        get() = prefs.getString("key", null).orEmpty()
        set(value) = prefs.edit().putString("key", value.trim()).apply()

    var deck: String
        get() = prefs.getString("deck", null).orEmpty()
        set(value) = prefs.edit().putString("deck", value).apply()

    var field: String
        get() = prefs.getString("field", null).orEmpty()
        set(value) = prefs.edit().putString("field", value).apply()

    val enabled get() = deck.isNotEmpty() && field.isNotEmpty()

    /** How cards made from the overlay look (see CardFormat). */
    var cardFormat: CardFormat
        get() = prefs.getString("card_format", null)?.let { runCatching { CardFormat.fromJson(it) }.getOrNull() } ?: CardFormat()
        set(value) = prefs.edit().putString("card_format", value.toJson()).apply()

    /** Yomitan's Anki card templates (Handlebars) the fields are rendered with; null for Yomitan's default ones. */
    var fieldTemplates: String?
        get() = prefs.getString("field_templates", null)
        set(value) = prefs.edit().putString("field_templates", value).apply()

    /** Yomitan's "compact" glossary layout: {glossary} without the list around single definitions' entries. */
    var compactGlossaries: Boolean
        get() = prefs.getBoolean("compact_glossaries", false)
        set(value) = prefs.edit().putBoolean("compact_glossaries", value).apply()

    /** Yomitan's "compact tags": a definition's tags left out where they repeat the previous definition's. */
    var compactTags: Boolean
        get() = prefs.getBoolean("compact_tags", false)
        set(value) = prefs.edit().putBoolean("compact_tags", value).apply()

    /** Whether a long-pressed ＋ Anki's dialog opens with More open, as it was left */
    var cardEditsOpen: Boolean
        get() = prefs.getBoolean("card_edits_open", false)
        set(value) = prefs.edit().putBoolean("card_edits_open", value).apply()

    /** A card's link to a video opens it where the line is ([VideoLink]), and Yomitori's cards show the time; off, from its start */
    var videoTime: Boolean
        get() = prefs.getBoolean("video_time", false)
        set(value) = prefs.edit().putBoolean("video_time", value).apply()

    /** Fill {audio} with word audio from JapanesePod101, as Yomitan's default audio source does. */
    var wordAudio: Boolean
        get() = prefs.getBoolean("word_audio", true)
        set(value) = prefs.edit().putBoolean("word_audio", value).apply()

    /** How {screenshot} is stored: "png" or "jpeg" as Yomitan's screenshot format, or "webp" (lossy) or "webp-lossless" */
    var screenshotFormat: String
        get() = prefs.getString("screenshot_format", null)?.takeIf { it in SCREENSHOT_FORMATS } ?: "webp"
        set(value) = prefs.edit().putString("screenshot_format", value).apply()

    /** JPEG or lossy WebP quality, 0–100 (Yomitan's default is 92) */
    var screenshotQuality: Int
        get() = prefs.getInt("screenshot_quality", 92)
        set(value) = prefs.edit().putInt("screenshot_quality", value.coerceIn(0, 100)).apply()

    /**
     * Take the dictionaries' stylesheets out of new cards and keep them in Yomitori, to add to the
     * note type's Styling once ([NoteTypeStyles]), as anki-yomitan-css-dedup does for old notes.
     */
    var dedupStyles: Boolean
        get() = prefs.getBoolean("dedup_styles", false)
        set(value) = prefs.edit().putBoolean("dedup_styles", value).apply()

    /**
     * With [dedupStyles], Yomitori puts the stylesheets into the card format's note type's Styling
     * itself whenever they change. Desktop Anki and AnkiDroid (directly) can; AnkiConnect Android can't.
     */
    var updateNoteTypeCss: Boolean
        get() = prefs.getBoolean("update_note_type_css", false)
        set(value) = prefs.edit().putBoolean("update_note_type_css", value).apply()

    /** The sources {example-sentence} takes the first example of, in this order ([ExampleSentences]) */
    var exampleSources: List<String>
        get() {
            val available = ExampleSentences.sources(ActiveLanguage.current)
            return prefs.getString("example_sources", null)?.split(',')?.filter { it in available } ?: available
        }
        set(value) = prefs.edit().putString("example_sources", value.joinToString(",")).apply()

    /** How many examples of each source a list of them has ({tatoeba-sentences}, {example-sentences}), [EXAMPLES_PER_SOURCES] */
    var examplesPerSource: Int
        get() = prefs.getInt("examples_per_source", EXAMPLES_PER_SOURCE).coerceIn(EXAMPLES_PER_SOURCES)
        set(value) = prefs.edit().putInt("examples_per_source", value.coerceIn(EXAMPLES_PER_SOURCES)).apply()

    /** The rows {conjugations} puts on cards ([ConjugationTable.CARD_ROWS]'s keys); [ConjugationTable.CARD_DEFAULT] until chosen */
    var conjugationCardRows: Set<String>
        get() = prefs.getString("conjugation_card_rows", null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet() ?: ConjugationTable.CARD_DEFAULT
        set(value) = prefs.edit().putString("conjugation_card_rows", value.joinToString("\n")).apply()

    /** [timeoutMs]: for AnkiConnect; AnkiDroid's own API has none. */
    fun client(timeoutMs: Int = 3000): AnkiBackend =
        if (ankiDroid) openAnkiDroid() else AnkiConnect(url, apiKey.ifEmpty { null }, timeoutMs)

    companion object {
        /** How many examples of each source a list of them has, unless chosen otherwise, and how many it can have */
        const val EXAMPLES_PER_SOURCE = 2
        val EXAMPLES_PER_SOURCES = 1..5

        /** AnkiConnect Android on the same phone; desktop Anki's AnkiConnect uses the same port */
        const val DEFAULT_URL = "http://127.0.0.1:8765"

        val SCREENSHOT_FORMATS = listOf("webp", "webp-lossless", "png", "jpeg")

        /** The formats that have a quality */
        val LOSSY_SCREENSHOT_FORMATS = setOf("webp", "jpeg")

        val BACKENDS = listOf("ankiconnect", "ankidroid")
    }
}
