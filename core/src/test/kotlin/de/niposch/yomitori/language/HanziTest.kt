package de.niposch.yomitori.language

import de.niposch.yomitori.KanjiDrawings
import de.niposch.yomitori.japanese.HandwrittenKanji
import de.niposch.yomitori.japanese.KanjiLevels
import de.niposch.yomitori.japanese.KanjiParts
import de.niposch.yomitori.japanese.KanjiStrokes
import de.niposch.yomitori.japanese.Radicals
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Chinese characters where Japanese has kanji: scripts/make-hanzi.py's files */
class HanziTest {
    private val before = ActiveLanguage.provider
    private val chinese = Language.of("zh")

    @Before
    fun learnChinese() {
        ActiveLanguage.provider = { chinese }
    }

    @After
    fun reset() {
        ActiveLanguage.provider = before
    }

    @Test
    fun listsTheCharactersByHskLevel() {
        val sections = KanjiLevels.sections(listOf("龘"))
        assertEquals((1..6).map { "HSK $it" } + listOf("HSK 7–9", KanjiLevels.TRADITIONAL, KanjiLevels.DECK), sections.map { it.name })
        assertEquals(List(6) { 300 } + 1200, sections.take(7).map { it.kanji.size })
        assertTrue("的" in sections[0].kanji.take(5))
        for (section in sections) for (character in section.kanji) assertEquals(section.name, KanjiLevels.sectionOf(character, inDeck = character == "龘"))
        assertEquals("HSK 1", KanjiLevels.sectionOf("学", inDeck = false))
        assertEquals(KanjiLevels.TRADITIONAL, KanjiLevels.sectionOf("學", inDeck = false))
    }

    @Test
    fun knowsPartsAndStrokes() {
        val parts = KanjiParts.of(chinese)!!
        assertEquals("讠(言) + 青", parts.line("请"))
        assertTrue("请" in parts.usedIn("青"))
        assertTrue("说" in parts.usedIn("言"))
        val strokes = KanjiStrokes.of(chinese)!!
        val please = strokes.get("请")!!
        assertEquals(10, please.strokes.size)
        assertEquals(listOf("讠" to "言", "青" to "青"), please.tree.parts.map { it.text to it.kanji })
        assertEquals((1..10).toList(), please.tree.parts.flatMap { it.strokes })
        assertTrue(KanjiDrawings.tree(please, interactive = false).contains("lang=\"zh\""))
        // Every simplified character of the levels can be written, and all but a few rare traditional ones
        val without = KanjiLevels.all.values.filter { !strokes.has(it.kanji) }
        assertTrue(without.toString(), without.size <= 5 && without.all { it.simplified != null })
        for (c in KanjiLevels.all.keys) {
            val s = strokes.get(c) ?: continue
            assertEquals(c, s.strokes.size, s.numbers.size)
            assertTrue(c, s.strokes.all { KanjiDrawings.bounds(it) != null })
        }
        assertNull(KanjiParts.of(Language.of("ko")))
        // Back to kanji's
        assertTrue("働" in KanjiParts.of(Language.JAPANESE)!!.usedIn("動"))
    }

    @Test
    fun findsCharactersByTheirParts() {
        val found = Radicals.search(setOf("讠", "日")).kanji
        assertTrue(found.toString(), "谢" !in found && "谐" in found)
        assertTrue("氵" in Radicals.named("water"))
        assertTrue("氵" in Radicals.named("shui"))
    }

    /** Each character drawn as its strokes go is found by where they start and end */
    @Test
    fun recognizesWrittenCharacters() {
        val strokes = KanjiStrokes.of(chinese)!!
        val point = Regex("(\\d+),(\\d+)")
        for (c in listOf("们", "国", "说", "这", "學", "马")) {
            val drawn = strokes.get(c)!!.strokes.map { path ->
                val points = point.findAll(path).map { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }.toList()
                HandwrittenKanji.Stroke(FloatArray(points.size) { points[it].first }, FloatArray(points.size) { points[it].second })
            }
            val found = HandwrittenKanji.compare(drawn)
            assertTrue("$c: $found", c in found.take(3))
        }
    }
}
