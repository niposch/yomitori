package de.niposch.yomitori.anki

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
        // Called as in Yomitan, so the marks find the other spellings in it (MarkSettings.FORMS_SCRIPT)
        "Glossary" to "{glossary-first-brief}",
        "MarkedGlossary" to "{marked-glossary-brief}",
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

    /** Without Anki's id="answer", which it scrolls to: past the reading and the sounds */
    val BACK = """
        <div class="word" lang="{{Language}}">{{furigana:Furigana}}</div>
        {{#PitchAccent}}<div class="pitch" lang="{{Language}}">{{PitchAccent}}</div>{{/PitchAccent}}
        <div class="audio">{{WordAudio}} {{SentenceAudio}}</div>
        <hr>
        {{#Sentence}}<div class="sentence" lang="{{Language}}">{{Sentence}}</div>{{/Sentence}}
        {{#SentenceTranslation}}<div class="translation">{{SentenceTranslation}}</div>{{/SentenceTranslation}}
        <div class="meaning">{{#MarkedGlossary}}{{MarkedGlossary}}{{/MarkedGlossary}}{{^MarkedGlossary}}{{Glossary}}{{/MarkedGlossary}}</div>
        {{#Picture}}<div class="picture">{{Picture}}</div>{{/Picture}}
        {{#Note}}<div class="note">{{Note}}</div>{{/Note}}
        {{#Source}}<div class="source">{{#Link}}<a href="{{Link}}">{{Source}}</a>{{/Link}}{{^Link}}{{Source}}{{/Link}}</div>{{/Source}}
    """.trimIndent()

    val CSS = """
        .card { font-family: sans-serif; font-size: 18px; line-height: 1.5; text-align: center; max-width: 640px; margin: 0 auto; padding: 12px; color: #2b2622; background: #fbf7f0; }
        .nightMode.card, .night_mode .card { color: #ece5da; background: #1d1a17; }
        .word { font-size: 40px; line-height: 1.4; margin-top: 12px; }
        .word rt { font-size: 15px; }
        .sentence { font-size: 21px; margin: 14px 0 4px; }
        .sentence b { color: #b5482f; }
        .nightMode .sentence b, .night_mode .sentence b { color: #f09a80; }
        .hint, .translation, .source, .pitch { opacity: 0.75; }
        .meaning, .note { text-align: left; }
        .meaning { margin-top: 14px; }
        .meaning img { max-width: 100%; }
        .picture img { max-width: 100%; max-height: 50vh; border-radius: 10px; margin-top: 12px; }
        .note { margin-top: 12px; }
        .source { font-size: 14px; margin-top: 12px; }
        .source a { color: inherit; }
        hr { border: 0; border-top: 1px solid currentColor; opacity: 0.2; margin: 14px 0; }
    """.trimIndent()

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
     * Points [settings] at a [deck] and note type [model] the user has already, whose [fields] are
     * filled as their names suggest; one filled by hand before for the same note type stays so.
     */
    fun useOwn(settings: AnkiSettings, deck: String, model: String, fields: List<String>) {
        val old = settings.cardFormat
        val filled = CardFormat.guessTemplates(fields).mapValuesTo(LinkedHashMap()) { (name, guess) -> old.fields[name].takeIf { old.model == model } ?: guess }
        // Without its first field Anki takes no note, and the word is what it's nearly always for
        fields.firstOrNull()?.let { if (filled[it].isNullOrBlank()) filled[it] = "{expression}" }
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
     * [language] is the code cards have, [languageName] its name in English.
     */
    fun setUp(anki: AnkiBackend, settings: AnkiSettings, kind: Kind = Kind.WORD, language: String = "ja", languageName: String = "Japanese") {
        val decks = anki.deckNames()
        val deck = decks.firstOrNull { it.equals(deck(languageName), ignoreCase = true) } ?: deck(languageName).also(anki::createDeck)
        val fields = fields(language, kind)
        val types = anki.modelNames()
        // One of that name with other fields is someone else's: it's left alone
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) NOTE_TYPE else "$NOTE_TYPE $it" }
            .first { it !in types || anki.modelFieldNames(it).let { has -> has.firstOrNull() == WORD && has.containsAll(fields.keys) } }
        anki.ensureNoteType(name, fields.keys.toList(), FRONT, BACK, CSS)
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
