package de.niposch.yomitori.anki

import de.niposch.yomitori.dictionary.TermEntry
import de.niposch.yomitori.dictionary.TermGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortMeaningTest {
    private fun sense(tag: String, vararg glosses: String) =
        """{"tag":"li","content":[{"tag":"span","data":{"content":"misc-info"},"content":"$tag"},{"tag":"ul","data":{"content":"glossary"},"content":[${glosses.joinToString { """{"tag":"li","content":"$it"}""" }}]},
            {"tag":"div","data":{"content":"xref"},"content":["See also ",{"tag":"a","content":"スパルタ教育"}]}]}"""

    private fun jitendex(vararg senses: String) = """[{"type":"structured-content","content":[{"tag":"span","data":{"content":"part-of-speech-info"},"content":"noun"},{"tag":"ol","content":[${senses.joinToString()}]}]}]"""

    private fun entry(glossary: String, dictionary: String = "Jitendex.org [2026-11-23]") = TermEntry("スパルタ", "", "", "", 0, glossary, 0, "", dictionary)
    private fun group(vararg entries: TermEntry) = TermGroup("スパルタ", "", "スパルタ", emptyList(), entries.toList(), emptyList())
    private fun html(term: TermGroup, marked: TermGroup? = null) = ShortMeaning.html(CardData(term, "スパルタ", 0, 4, marked = marked))

    @Test
    fun isOnlyWhatTheWordMeans() {
        val sparta = entry(jitendex(sense("", "Sparta (ancient Greek city-state)"), sense("abbr.", "hard education", "hard training", "Spartan education")))
        val html = html(group(sparta, entry("""["another dictionary's"]""", "Other")))
        assertTrue(html, html.endsWith("<li>Sparta (ancient Greek city-state)</li><li>hard education; hard training; Spartan education</li></ol>"))
        for (noise in listOf("Jitendex", "abbr", "noun", "See also", "another")) assertFalse(noise, noise in html)
    }

    @Test
    fun aSingleMeaningIsNoList() {
        assertEquals("to eat &#123;x}", html(group(entry("""["to eat {x}"]"""))))
        // The first dictionary that says something
        assertEquals("to eat", html(group(entry("[]", "Pictures"), entry("""["to eat"]"""))))
        assertEquals("", html(group()))
    }

    @Test
    fun onlyTheFirstOfManyUnlessMarked() {
        val many = entry(jitendex(*Array(9) { sense("", "sense $it") }))
        assertEquals(4, Regex("<li>").findAll(html(group(many))).count())
        assertEquals("sense 7", html(group(many), group(entry(jitendex(sense("", "sense 7"))))))
        assertEquals("a; b; c; d", ShortMeaning.shorten("a; b; c; d; e; f"))
        assertEquals("a (b; c; d; e; f); g", ShortMeaning.shorten("a (b; c; d; e; f); g"))
    }
}
