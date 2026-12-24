package de.niposch.yomitori.anki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardPreviewTest {
    private fun render(template: String, vararg fields: Pair<String, String>) = CardPreview.render(template, mapOf(*fields))

    @Test
    fun fillsATemplateAsAnkiDoes() {
        assertEquals("a", render("{{A}}", "A" to "a"))
        assertEquals("<ruby><rb>食</rb><rt>た</rt></ruby>べる", render("{{furigana:F}}", "F" to "食[た]べる"))
        assertEquals("たべる 食べる", render("{{kana:F}} {{kanji:F}}", "F" to "食[た]べる"))
        assertEquals("yes", render("{{#A}}{{^B}}yes{{/B}}{{/A}}{{^A}}no{{/A}}", "A" to "a", "B" to ""))
        assertEquals("$1 \\", render("{{#A}}{{A}}{{/A}}", "A" to "$1 \\"))
        assertEquals("", render("{{Tags}}<!-- {{A}} -->", "A" to "a"))
    }

    @Test
    fun showsYomitorisCardsInEachLanguage() {
        for (language in listOf("ja", "de", "xx")) for (kind in YomitoriCards.Kind.entries) {
            val sample = CardPreview.sample(language)
            val page = CardPreview.page(YomitoriCards.TEMPLATE, CardPreview.fill(YomitoriCards.fields(language, kind), sample), night = false)
            assertFalse(page, "{{" in page)
            assertTrue(page, sample.meaning in page && sample.translation in page)
        }
        assertEquals("ja", CardPreview.sample("xx").language)
    }

    @Test
    fun theBackShowsTheFrontOnce() {
        val page = CardPreview.page(CardPreview.Template("{{Front}}", "{{FrontSide}}\n<hr id=answer>\n{{Back}}", ""), mapOf("Front" to "question", "Back" to "answer!"), night = true)
        assertEquals(1, Regex("question").findAll(page).count())
        assertFalse("id=answer" in page)
    }
}
