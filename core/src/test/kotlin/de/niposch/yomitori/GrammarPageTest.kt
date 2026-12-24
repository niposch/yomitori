package de.niposch.yomitori

import de.niposch.yomitori.japanese.Grammar
import de.niposch.yomitori.language.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarPageTest {
    private val page = GrammarPage(Language.JAPANESE, Grammar.pointsOf(Language.JAPANESE))
    private val look = GrammarPage.Look(ResultsHtml.Colors("#000000", "#666666", "#0055AA", "#FFFFFF"), "#EEEEEE", listOf("#111111", "#222222"))

    private fun found(query: String) = page.search(query).map { it.id }

    @Test
    fun hasEveryConstructionByLevel() {
        assertEquals(listOf("N5", "N4", "N3", "N2", "N1", "Speech"), page.levels)
        assertEquals(Grammar.points.map { it.id }.toSet(), page.entries.flatMap { it.ids }.toSet())
        // Two rules for one construction are one card
        assertEquals(listOf("monono", "monono-na"), page.entries.single { "monono" in it.ids }.ids)
        val html = page.html(emptySet(), null, look)
        for (entry in page.entries) assertTrue(entry.id, "data-id=\"${entry.id}\"" in html)
        assertTrue("showLevel(\"N5\")" in html)
        assertTrue("showLevel(\"N2\")" in page.html(emptySet(), "N2", look))
        assertTrue("showLevel(\"N5\")" in page.html(emptySet(), "B1", look))
    }

    @Test
    fun otherLanguagesHaveTheirLevelsOrKindsOfForms() {
        fun page(code: String) = Language.of(code).let { GrammarPage(it, Grammar.pointsOf(it)) }
        assertEquals("HSK 1", page("zh").levels.first())
        assertTrue("Cases" in page("de").levels)
        // Without levels, there's nothing to choose
        assertEquals(listOf("Endings"), page("ko").levels)
        assertFalse("<nav>" in page("ko").html(emptySet(), null, look))
        for (language in Language.ALL) {
            val html = page(language.code).html(emptySet(), null, look)
            assertFalse(language.code, "<p></p>" in html || "<p class=\"formation\"></p>" in html)
        }
    }

    @Test
    fun everyExampleHasItsTranslation() {
        assertEquals(emptyList<String>(), Grammar.points.filter { it.example.isEmpty() || it.translation.isEmpty() }.map { it.id })
    }

    @Test
    fun marksTheConstructionInItsExample() {
        val html = page.html(emptySet(), null, look)
        assertTrue("英国へ行っ<b>たことがあります</b>か。" in html)
        // だり isn't what it's called, but たり is
        assertTrue("休みの日は本を読んだり映画を見<b>たり</b>します。" in html)
    }

    @Test
    fun marksAFormWhereItsFileSays() {
        val french = Language.of("fr")
        assertTrue("Il <b>pleuvait</b> à verse." in GrammarPage(french, Grammar.pointsOf(french)).html(emptySet(), null, look))
    }

    @Test
    fun hasANoteBelowIfThereIsOne() {
        assertFalse("id=\"note\"" in page.html(emptySet(), null, look))
        assertTrue("<p id=\"note\">Update &amp; see</p>" in page.html(emptySet(), null, look, note = "Update & see"))
    }

    @Test
    fun aCardSaysItInEnglishAndExplainsItOpened() {
        val html = page.html(emptySet(), null, look)
        assertTrue(html.replace("&#39;", "'").contains("<span class=\"short cut\">let's ~</span></summary><p class=\"whole\">to suggest or invite doing something together"))
        assertTrue("<span class=\"short cut\">probably ~</span></summary><p class=\"whole\">conjecture (probably ~), or seeking confirmation" in html)
    }

    @Test
    fun whatIsKnownComesLastAndTicked() {
        val html = page.html(setOf("mashou"), null, look)
        assertTrue("<details class=\"known\" data-id=\"mashou\"" in html)
        assertTrue(html.indexOf("data-id=\"mashou\"") > html.indexOf("data-id=\"yo_ne\""))
        // One rule of a card's is enough, and all of them are the card's to take back
        assertEquals("setKnown([\"monono\"]);", page.knownScript(setOf("monono-na")))
    }

    @Test
    fun findsByNameRomajiAndMeaning() {
        assertEquals("tai", found("たい").first())
        assertEquals("tai", found("tai").first())
        assertEquals("tai", found("〜たい").first())
        assertTrue("takotogaaru" in found("ことがある"))
        assertTrue("tai" in found("want to"))
        assertTrue("okage" in found("Thanks"))
        assertFalse("tai" in found("want zebra"))
        assertEquals(emptyList<String>(), found("zebra"))
        assertEquals("setFound(null);", page.foundScript(" "))
        assertEquals("setFound([]);", page.foundScript("zebra"))
    }
}
