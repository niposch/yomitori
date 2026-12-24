package de.niposch.yomitori.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeaningsTest {
    @Test
    fun wordsAreLowercaseWithoutAccents() {
        assertEquals(listOf("madchen", "fur", "strasse", "cafe"), Meanings.words("Mädchen für Straße, café"))
        assertEquals(listOf("to", "eat", "e", "g", "a", "meal"), Meanings.words("to eat (e.g. a meal)"))
        assertEquals(listOf("don", "t", "2nd"), Meanings.words("don't 2nd"))
        // Japanese separates words, and isn't one
        assertEquals(listOf("bachirusu", "a", "bacillus"), Meanings.words("バチルス [ローマ字](bachirusu) 〔桿菌〕 a bacillus"))
        assertEquals(emptyList<String>(), Meanings.words("食べる"))
    }

    @Test
    fun glossesOfTextAreItsLines() {
        assertEquals(listOf("schmeicheln", "lobhudeln"), Meanings.glosses("""["schmeicheln\nlobhudeln\n"]"""))
        assertEquals(listOf("to eat", "to have a meal"), Meanings.glosses("""["to eat", {"type": "text", "text": "to have a meal"}]"""))
        // An inflection of another term
        assertEquals(emptyList<String>(), Meanings.glosses("""[["食べる", ["past"]]]"""))
    }

    @Test
    fun glossesOfStructuredContentAreItsGlossListsWithoutExamples() {
        // As Jitendex and JMdict: a list marked "glossary" beside examples and notes
        val jitendex = """[{"type": "structured-content", "content": [{"tag": "span", "data": {"content": "part-of-speech-info"}, "content": "noun"},
            {"tag": "ul", "data": {"content": "glossary"}, "content": [{"tag": "li", "content": "meal"}, {"tag": "li", "content": ["food ", {"tag": "ruby", "content": ["食", {"tag": "rt", "content": "しょく"}]}]}]},
            {"tag": "div", "data": {"content": "example-sentence"}, "content": "A meal at home is the best."}]}]"""
        assertEquals(listOf("meal", "food 食"), Meanings.glosses(jitendex))
        // As Wiktionary's: "glosses", examples inside an item
        val wiktionary = """[{"type": "structured-content", "content": [{"tag": "ol", "data": {"content": "glosses"}, "content": [
            {"tag": "li", "content": [{"tag": "div", "content": "technische Oberschule"}, {"tag": "details", "data": {"content": "details-entry-examples"}, "content": "Beispiel"}]}]},
            {"tag": "div", "data": {"content": "backlink"}, "content": "Wiktionary"}]}]"""
        assertEquals(listOf("technische Oberschule"), Meanings.glosses(wiktionary))
        // Its labels in words, without the part of speech
        val labelled = """[{"type": "structured-content", "content": [{"tag": "ol", "data": {"content": "glosses"}, "content": [
            {"tag": "li", "content": [{"tag": "div", "content": [{"tag": "div", "data": {"content": "tags"}, "content": [
                {"tag": "span", "title": "transitive verb", "data": {"content": "tag", "category": "partOfSpeech"}, "content": "vt"},
                {"tag": "span", "title": "Spain", "data": {"content": "tag", "category": "variety"}, "content": "🇪🇸"},
                {"tag": "span", "title": "chess", "data": {"content": "tag", "category": "topic"}, "content": "chess"}]}, "to capture a piece"]}]}]}]}]"""
        assertEquals(listOf("(Spain, chess) to capture a piece"), Meanings.glosses(labelled))
        // Without gloss lists: each line of its text
        assertEquals(listOf("to be", "to exist"), Meanings.glosses("""[{"type": "structured-content", "content": [{"tag": "div", "content": "to be"}, {"tag": "div", "content": "to exist"}]}]"""))
    }

    @Test
    fun sensesAreALineEachWithTheirGlossesTogether() {
        val jitendex = """[{"type": "structured-content", "content": [{"tag": "ol", "content": [
            {"tag": "li", "data": {"content": "sense"}, "content": [{"tag": "ul", "data": {"content": "glossary"}, "content": {"tag": "li", "content": "to wait"}},
                {"tag": "div", "data": {"content": "extra-info"}, "content": {"tag": "div", "data": {"content": "example-sentence"}, "content": [
                    {"tag": "div", "data": {"content": "example-sentence-a"}, "content": {"tag": "span", "content": ["お", {"tag": "ruby", "content": ["待", {"tag": "rt", "content": "ま"}]}, "ちください。"]}},
                    {"tag": "div", "data": {"content": "example-sentence-b"}, "content": [{"tag": "span", "content": "Please wait."}, {"tag": "span", "data": {"content": "attribution-footnote"}, "content": "[1]"}]}]}}]},
            {"tag": "li", "data": {"content": "sense"}, "content": {"tag": "ul", "data": {"content": "glossary"}, "content": [{"tag": "li", "content": "to depend on"}, {"tag": "li", "content": "to need"}]}}]}]}]"""
        assertEquals(listOf("to wait", "to depend on; to need"), Meanings.senses(jitendex))
        val example = Meanings.example(jitendex)!!
        assertEquals("Please wait.", example.translation)
        assertTrue("待" in example.sentence.toString())
        // Plain glosses are one sense's, a text with lines keeps them, Wiktionary's list is of senses
        assertEquals(listOf("to reach; to arrive"), Meanings.senses("""["to reach", "to arrive"]"""))
        assertEquals(listOf("とどく【届く】\n(1)手が触れる"), Meanings.senses("""["とどく【届く】\n(1)手が触れる"]"""))
        assertEquals(listOf("eins", "zwei"), Meanings.senses("""[{"type": "structured-content", "content": {"tag": "ol", "data": {"content": "glosses"}, "content": [{"tag": "li", "content": "eins"}, {"tag": "li", "content": "zwei"}]}}]"""))
        assertEquals(emptyList<String>(), Meanings.senses("""[{"type": "image", "path": "a.png"}]"""))
        assertEquals(null, Meanings.example("""["to reach"]"""))
    }

    @Test
    fun latinLettersAsTheIndexSaysOrAsTheGlossesAre() {
        assertTrue(Meanings.inLatinLetters("en", emptyList()))
        assertTrue(Meanings.inLatinLetters("de", emptyList()))
        assertFalse(Meanings.inLatinLetters("ja", listOf("""["to eat"]""")))
        assertTrue(Meanings.inLatinLetters(null, listOf("""["essen, speisen"]""", """["食べる"]""")))
        assertFalse(Meanings.inLatinLetters(null, listOf("""["食べ物を口に入れて、かんで飲み込む。eat"]""")))
        assertFalse(Meanings.inLatinLetters(null, emptyList()))
    }

    @Test
    fun aSenseInAFewWords() {
        assertEquals("to depend on; to need", Meanings.brief("to depend on; to need"))
        assertEquals("a; b; c", Meanings.brief("a; b; c; d"))
        assertEquals("all", Meanings.usual(listOf("surname Du", "all")))
        assertEquals("surname Du", Meanings.usual(listOf("surname Du")))
        assertEquals("doctor", Meanings.brief("【醫生・医生】\ndoctor\nsurgeon"))
        assertEquals("fermentation", Meanings.brief("fermentation; ${"x".repeat(60)}"))
        assertEquals(60, Meanings.brief("y".repeat(80)).length)
        assertEquals("①一行目", Meanings.brief("①一行目\n②二行目"))
    }
}
