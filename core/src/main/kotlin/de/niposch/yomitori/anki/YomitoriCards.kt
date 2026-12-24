package de.niposch.yomitori.anki

import java.security.MessageDigest

/**
 * The cards Yomitori sets up by itself: a note type of its own, for every language, and a deck for
 * each, so that cards work without choosing either or knowing what a field is.
 */
object YomitoriCards {
    const val NOTE_TYPE = "Yomitori"

    /** The field with the word, the note type's first */
    const val WORD = "Word"

    /** What a card asks: the word, with its sentence under it, or the sentence, the word bold in it */
    enum class Kind { WORD, SENTENCE }

    /** Not empty on a sentence card, as Lapis has it: one note type for both, and each note can be changed to the other in Anki */
    private const val SENTENCE_CARD = "IsSentenceCard"

    /**
     * The note type's fields and what fills them. Fields can't be added to it later without Anki
     * asking for a full sync, so there are some the cards don't show: to sort by, or for a
     * template of one's own.
     */
    fun fields(language: String = "ja", kind: Kind = Kind.WORD): Map<String, String> = linkedMapOf(
        WORD to "{expression}",
        "Reading" to "{reading}",
        "Furigana" to "{furigana-plain}",
        // The whole entry, folded away on the card. Called as in Yomitan, so the marks find the other spellings in it (MarkSettings.FORMS_SCRIPT)
        "Glossary" to "{glossary-first-brief}",
        // What the card shows: the meanings marked, else the main ones
        "MarkedGlossary" to "{short-meaning}",
        "Sentence" to "{cloze-prefix}<b>{cloze-body}</b>{cloze-suffix}",
        "SentenceTranslation" to "{sentence-translation}",
        "WordAudio" to "{audio}",
        "SentenceAudio" to "{sentence-audio}",
        "Picture" to "{screenshot-picture}",
        "PitchAccent" to "{pitch-accents}",
        "Frequency" to "{frequency-harmonic-rank}",
        "Hint" to CardFormat.HINT,
        "Note" to "{comment}",
        "Source" to "{document-title}",
        "Link" to "{url-plain}",
        // For the shapes of kanji: which language's font shows the card
        "Language" to language,
        SENTENCE_CARD to if (kind == Kind.SENTENCE) "x" else "",
    )

    /** What's asked ([Kind]); a sentence card without a sentence asks the word */
    val FRONT = """
        {{^IsSentenceCard}}<div class="word" lang="{{Language}}">{{Word}}</div>{{/IsSentenceCard}}
        {{#IsSentenceCard}}{{^Sentence}}<div class="word" lang="{{Language}}">{{Word}}</div>{{/Sentence}}{{/IsSentenceCard}}
        {{#Sentence}}<div class="sentence" lang="{{Language}}">{{Sentence}}</div>{{/Sentence}}
        {{#Hint}}<div class="hint">{{Hint}}</div>{{/Hint}}
    """.trimIndent()

    /**
     * The word and what it means, then the sentence; the whole entry only if it's opened. Without
     * Anki's id="answer", which it scrolls to: past the reading and the sounds.
     */
    val BACK = """
        <div class="word" lang="{{Language}}">{{furigana:Furigana}}</div>
        <div class="said">{{#PitchAccent}}<span class="pitch" lang="{{Language}}">{{PitchAccent}}</span> {{/PitchAccent}}{{WordAudio}}</div>
        <div class="meaning">{{#MarkedGlossary}}{{MarkedGlossary}}{{/MarkedGlossary}}{{^MarkedGlossary}}{{Glossary}}{{/MarkedGlossary}}</div>
        {{#Sentence}}<div class="context">
        <div class="sentence" lang="{{Language}}">{{Sentence}} {{SentenceAudio}}</div>
        {{#SentenceTranslation}}<div class="translation">{{SentenceTranslation}}</div>{{/SentenceTranslation}}
        </div>{{/Sentence}}
        {{#Picture}}<div class="picture">{{Picture}}</div>{{/Picture}}
        {{#Note}}<div class="note">{{Note}}</div>{{/Note}}
        {{#Source}}<div class="source">{{#Link}}<a href="{{Link}}">{{Source}}</a>{{/Link}}{{^Link}}{{Source}}{{/Link}}</div>{{/Source}}
        {{#MarkedGlossary}}{{#Glossary}}<details class="entry"><summary>Full entry</summary><div>{{Glossary}}</div></details>{{/Glossary}}{{/MarkedGlossary}}
    """.trimIndent()

    val CSS = """
        .card { font-family: sans-serif; font-size: 18px; line-height: 1.5; text-align: center; max-width: 560px; margin: 0 auto; padding: 16px; color: #2b2118; background: #fffdf6; }
        .nightMode.card, .night_mode .card { color: #fff3d6; background: #1c1510; }
        .word { font-size: 42px; line-height: 1.5; margin-top: 16px; }
        .word rt { font-size: 15px; opacity: 0.7; }
        .said { min-height: 8px; }
        .pitch { opacity: 0.7; }
        .meaning { font-size: 21px; margin: 8px 0 0; }
        .meaning li { margin: 2px 0; }
        .sentence { font-size: 20px; margin-top: 20px; }
        .sentence b { color: #c8321f; font-weight: 600; }
        .nightMode .sentence b, .night_mode .sentence b { color: #ffc43d; }
        .context { margin-top: 20px; padding-top: 4px; border-top: 1px solid rgba(128, 128, 128, 0.25); }
        .context .sentence { margin-top: 14px; }
        .translation, .hint { font-size: 16px; opacity: 0.7; margin-top: 4px; }
        .picture img { max-width: 100%; max-height: 40vh; border-radius: 12px; margin-top: 16px; }
        .note { font-size: 16px; margin-top: 14px; }
        .source, .entry { font-size: 13px; margin-top: 14px; opacity: 0.6; }
        .source a { color: inherit; text-decoration: none; }
        .entry[open] { opacity: 1; }
        .entry > div { font-size: 16px; text-align: left; overflow-wrap: anywhere; margin-top: 8px; }
        .entry img { max-width: 100%; }
        .replay-button { margin: 0 2px; vertical-align: middle; }
        .replay-button svg { width: 26px; height: 26px; }
    """.trimIndent()

    /** The card of a note type before any is made ([CardPreview]) */
    val TEMPLATE = CardPreview.Template(FRONT, BACK, CSS)

    /** Templates and styling earlier versions made ([hash]): a note type still with them gets today's; one changed by hand is its owner's */
    private val EARLIER = setOf("147c86d956d5ef8468875f407f9dbf425f741087e2ee144ad2e9ab4523dd4578")

    private fun hash(vararg parts: String) =
        MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\u0000").toByteArray()).joinToString("") { "%02x".format(it) }

    /** Whether [template] is as an earlier version of Yomitori made it */
    fun outdated(template: CardPreview.Template) = hash(template.front, template.back, template.css) in EARLIER

    /** The deck for cards of [language], its name in English */
    fun deck(language: String = "Japanese") = "Yomitori $language"

    /** Whether [format] fills this note type, so what it leaves empty is as meant, and nobody chose its fields */
    fun fills(format: CardFormat) = format.fields.keys.containsAll(fields().keys)

    /** Which kind [format] makes, if it [fills] this note type */
    fun kind(format: CardFormat): Kind? = if (!fills(format)) null else if (format.fields[SENTENCE_CARD].isNullOrBlank()) Kind.WORD else Kind.SENTENCE

    /** The field with the word in a note type with [fields]: the first called so, as "Vocabulary-Kanji" and Kaishi's "Word" are, else its first */
    fun wordField(fields: List<String>): String? {
        fun name(field: String) = field.lowercase().replace(Regex("[^a-z]"), "")
        return fields.firstOrNull { name(it) in WORD_NAMES }
            ?: fields.firstOrNull { field -> name(field).let { n -> WORD_PARTS.any { it in n } && OTHER_PARTS.none { it in n } } }
            ?: fields.firstOrNull()
    }

    /** The fields with the word, of all the note types in [anki] that have notes, and of Yomitori's */
    fun wordFields(anki: AnkiBackend): List<String> = anki.modelNames()
        .filter { it.startsWith(NOTE_TYPE) || anki.findNotes("\"note:${AnkiBackend.escape(it)}\"").isNotEmpty() }
        .mapNotNull { wordField(anki.modelFieldNames(it)) }.distinct()

    private val WORD_NAMES = setOf("expression", "word", "vocab", "vocabulary", "term", "vocabularykanji", "targetword")
    private val WORD_PARTS = listOf("expression", "word", "vocab")
    private val OTHER_PARTS = listOf(
        "reading", "kana", "furigana", "audio", "sound", "meaning", "english", "translation", "sentence", "example",
        "pos", "type", "note", "index", "pitch", "freq", "image", "picture",
    )

    /**
     * What fills the [fields] of note type [model]: as their names suggest, but as in [now] if that's
     * for the same note type and somebody chose what's in it.
     */
    fun ownFields(now: CardFormat, model: String, fields: List<String>): MutableMap<String, String> {
        val filled = CardFormat.guessTemplates(fields).toMutableMap()
        // Just a front and a back, as Anki's Basic: the back has room for the rest
        if (fields.size == 2 && fields[1].equals("Back", ignoreCase = true)) filled[fields[1]] = "{furigana}<br>{short-meaning}<br><br>{sentence}"
        // Without its first field Anki takes no note, and the word is what it's nearly always for
        fields.firstOrNull()?.let { if (filled[it].isNullOrBlank()) filled[it] = "{expression}" }
        if (now.model != model) return filled
        // Filled by its names before the short meaning was there, and never looked at since
        val untouched = fields.all { now.fields[it] == filled[it] || now.fields[it] == "{glossary}" && "{short-meaning}" in filled.getValue(it) }
        return if (untouched) filled else filled.mapValuesTo(LinkedHashMap()) { (name, guess) -> now.fields[name] ?: guess }
    }

    /** Whether a note type with [fields] says more about its cards than Yomitori's do: not Anki's Basic and its like */
    fun worthKeeping(fields: List<String>) = fields.size > 3

    /**
     * Points [settings] at a [deck] and note type [model] the user has already, whose [fields] are
     * filled as [ownFields] has them.
     */
    fun useOwn(settings: AnkiSettings, deck: String, model: String, fields: List<String>) {
        val old = settings.cardFormat
        val filled = ownFields(old, model, fields)
        settings.cardFormat = old.copy(
            deck = deck, model = model, fields = filled,
            // The field of another note type
            contextField = old.contextField.takeIf { old.model == model }.orEmpty(),
            longPressEdits = old.longPressEdits.takeIf { old.model == model },
        )
        settings.deck = deck
        settings.field = filled.entries.firstOrNull { it.value == "{expression}" }?.key ?: fields.firstOrNull().orEmpty()
    }

    /**
     * Makes the deck and the note type in [anki], those that aren't there yet, and points
     * [settings] at them. A deck chosen before for looking up which words have a note stays, if
     * [anki] has it. Can be run again: what's there is used, and a note type left half made is finished.
     * [language] is the code cards have, [languageName] its name in English; [into] is the deck, else one for that language.
     */
    fun setUp(anki: AnkiBackend, settings: AnkiSettings, kind: Kind = Kind.WORD, language: String = "ja", languageName: String = "Japanese", into: String = deck(languageName)) {
        val decks = anki.deckNames()
        val deck = decks.firstOrNull { it.equals(into, ignoreCase = true) } ?: into.also(anki::createDeck)
        val fields = fields(language, kind)
        val types = anki.modelNames()
        // One of that name with other fields is someone else's: it's left alone
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) NOTE_TYPE else "$NOTE_TYPE $it" }
            .first { it !in types || anki.modelFieldNames(it).let { has -> has.firstOrNull() == WORD && has.containsAll(fields.keys) } }
        anki.ensureNoteType(name, fields.keys.toList(), TEMPLATE, ::outdated)
        val old = settings.cardFormat
        settings.cardFormat = CardFormat(
            deck = deck,
            model = name,
            fields = fields,
            tags = old.tags,
            // Per deck: the note type is every language's, and "die" is a word in several
            duplicateScope = "deck",
            tagChoices = old.tagChoices,
        )
        if (!settings.enabled || settings.deck !in decks) {
            settings.deck = deck
            settings.field = WORD
        }
    }
}
