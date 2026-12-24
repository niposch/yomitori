package de.niposch.yomitori.anki

import de.niposch.yomitori.settings.MemoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YomitoriCardsTest {
    /** An AnkiDroid with [decks] and note [types] (their fields), which keeps what's made in it */
    private class Anki(val decks: MutableList<String> = mutableListOf("Default"), val types: MutableMap<String, List<String>> = mutableMapOf()) : AnkiBackend {
        val ensured = mutableListOf<String>()
        override fun deckNames() = decks.toList()
        override fun modelNames() = types.keys.toList()
        override fun modelFieldNames(model: String) = types.getValue(model)
        override fun createDeck(name: String) { decks += name }
        override fun ensureNoteType(name: String, fields: List<String>, template: CardPreview.Template, outdated: (CardPreview.Template) -> Boolean) {
            ensured += name
            types.putIfAbsent(name, fields)
        }
        override fun canAddNotes(notes: List<AnkiBackend.NewNote>) = notes.map { true }
        override fun addNote(note: AnkiBackend.NewNote) = 1L
        override fun updateNoteFields(id: Long, fields: Map<String, String>) {}
        override fun replaceNoteTags(id: Long, tags: List<String>) {}
        override fun changeDeck(id: Long, deck: String) {}
        override fun storeMediaFile(name: String, data: ByteArray) = name
        override fun findNotes(query: String) = emptyList<Long>()
        override fun notesInfo(ids: List<Long>, batch: Int) = emptyList<AnkiBackend.Note>()
        override fun notesModTime(ids: List<Long>) = null
        override fun guiBrowse(query: String) {}
        override fun modelStyling(model: String) = ""
        override fun updateModelStyling(model: String, css: String) {}
    }

    private val settings = AnkiSettings(MemoryStore())

    @Test
    fun setsUpAnEmptyAnki() {
        val anki = Anki()
        YomitoriCards.setUp(anki, settings)
        assertEquals(listOf("Default", "Yomitori Japanese"), anki.decks)
        assertTrue(settings.cardFormat.complete)
        assertTrue(YomitoriCards.fills(settings.cardFormat))
        assertEquals("Yomitori Japanese" to "Word", settings.deck to settings.field)
        // Again, nothing is made twice
        YomitoriCards.setUp(anki, settings)
        assertEquals(2, anki.decks.size)
        assertEquals(setOf("Yomitori"), anki.types.keys)
    }

    @Test
    fun startsWithAnkiDroidUnlessAnkiConnectWasUsed() {
        settings.startWithAnkiDroid()
        assertTrue(settings.ankiDroid)
        val used = AnkiSettings(MemoryStore()).apply { deck = "Kaishi" }
        used.startWithAnkiDroid()
        assertFalse(used.ankiDroid)
    }

    @Test
    fun aLanguageHasADeckOfItsOwnButTheSameNoteType() {
        val anki = Anki()
        YomitoriCards.setUp(anki, settings)
        val german = AnkiSettings(MemoryStore())
        YomitoriCards.setUp(anki, german, language = "de", languageName = "German")
        assertEquals("Yomitori German", german.cardFormat.deck)
        assertEquals("de", german.cardFormat.fields["Language"])
        assertEquals(setOf("Yomitori"), anki.types.keys)
    }

    @Test
    fun someoneElsesNoteTypeOfThatNameIsLeftAlone() {
        val anki = Anki(types = mutableMapOf("Yomitori" to listOf("Front", "Back")))
        YomitoriCards.setUp(anki, settings)
        assertEquals("Yomitori 2", settings.cardFormat.model)
        assertEquals(listOf("Yomitori 2"), anki.ensured)
    }

    @Test
    fun theDeckChosenForLookupsStaysIfItIsThere() {
        settings.deck = "Kaishi"
        settings.field = "Word"
        YomitoriCards.setUp(Anki(mutableListOf("Default", "Kaishi")), settings)
        assertEquals("Kaishi", settings.deck)
        YomitoriCards.setUp(Anki(), settings)
        assertEquals("Yomitori Japanese", settings.deck)
    }

    @Test
    fun cardsGoIntoTheDeckChosen() {
        val anki = Anki(mutableListOf("Default", "Mining"))
        YomitoriCards.setUp(anki, settings, into = "Mining")
        assertEquals("Mining", settings.cardFormat.deck)
        assertEquals(listOf("Default", "Mining"), anki.decks)
    }

    @Test
    fun onlyACardNobodyChangedIsOutdated() {
        assertFalse(YomitoriCards.outdated(YomitoriCards.TEMPLATE))
        assertFalse(YomitoriCards.outdated(CardPreview.Template("{{Word}}", "{{Glossary}}", "")))
    }

    @Test
    fun aSentenceCardIsTheSameNoteType() {
        val anki = Anki()
        YomitoriCards.setUp(anki, settings)
        assertEquals(YomitoriCards.Kind.WORD, YomitoriCards.kind(settings.cardFormat))
        YomitoriCards.setUp(anki, settings, YomitoriCards.Kind.SENTENCE)
        assertEquals(YomitoriCards.Kind.SENTENCE, YomitoriCards.kind(settings.cardFormat))
        assertEquals(setOf("Yomitori"), anki.types.keys)
    }

    @Test
    fun aNoteTypeOfOnesOwnIsFilledByItsFieldsNames() {
        // As Kaishi 1.5k has them
        val kaishi = listOf(
            "Word", "Word Reading", "Word Meaning", "Word Furigana", "Word Audio", "Sentence", "Sentence Meaning",
            "Sentence Furigana", "Sentence Audio", "Notes", "Pitch Accent", "Pitch Accent Notes", "Frequency", "Picture",
        )
        YomitoriCards.useOwn(settings, "Mining", "Kaishi 1.5k", kaishi)
        assertEquals(
            listOf(
                "{expression}", "{reading}", "{short-meaning}", "{furigana-plain}", "{audio}", "{sentence}", "{sentence-translation}",
                "{sentence-furigana}", "{sentence-audio}", "{comment}", "{pitch-accent-positions}", "", "{frequency-harmonic-rank}", "{screenshot}",
            ),
            settings.cardFormat.fields.values.toList(),
        )
        assertEquals("Mining" to "Word", settings.deck to settings.field)
        // What was changed by hand stays when it's chosen again
        settings.cardFormat = settings.cardFormat.copy(fields = settings.cardFormat.fields + ("Notes" to "{hint}"))
        YomitoriCards.useOwn(settings, "Other", "Kaishi 1.5k", kaishi)
        assertEquals("{hint}", settings.cardFormat.fields["Notes"])
        // Filled by its names before there was the short meaning, it gets it; changed by hand, it stays
        val before = CardFormat.guessTemplates(kaishi).mapValues { (_, v) -> if (v == "{short-meaning}") "{glossary}" else v }
        assertEquals("{short-meaning}", YomitoriCards.ownFields(CardFormat(model = "K", fields = before), "K", kaishi)["Word Meaning"])
        assertEquals("{glossary}", YomitoriCards.ownFields(CardFormat(model = "K", fields = before + ("Notes" to "")), "K", kaishi)["Word Meaning"])
        // Anki's Basic has all of it on its back
        assertTrue("{short-meaning}" in YomitoriCards.ownFields(CardFormat(), "Basic", listOf("Front", "Back")).getValue("Back"))
        // A first field that says nothing gets the word
        YomitoriCards.useOwn(settings, "Other", "Mine", listOf("Id", "Meaning"))
        assertEquals("{expression}", settings.cardFormat.fields["Id"])
        assertEquals("Id", settings.field)
    }

    @Test
    fun findsTheFieldWithTheWord() {
        assertEquals("Word", YomitoriCards.wordField(listOf("Word", "Word Reading", "Sentence")))
        assertEquals("Vocabulary-Kanji", YomitoriCards.wordField(listOf("Core-Index", "Vocabulary-Kana", "Vocabulary-Kanji", "Expression-Audio")))
        assertEquals("VocabKanji", YomitoriCards.wordField(listOf("Id", "VocabReading", "VocabKanji")))
        assertEquals("Front", YomitoriCards.wordField(listOf("Front", "Back")))
    }

    @Test
    fun theTemplatesUseOnlyFieldsThereAre() {
        val fields = YomitoriCards.fields().keys + "FrontSide"
        for (template in listOf(YomitoriCards.FRONT, YomitoriCards.BACK)) {
            val used = Regex("\\{\\{[#^/]?(?:furigana:)?(\\w+)\\}\\}").findAll(template).map { it.groupValues[1] }.toSet()
            assertEquals(emptySet<String>(), used - fields)
        }
        assertFalse(YomitoriCards.fills(CardFormat(fields = mapOf("Word" to "{expression}"))))
    }
}
