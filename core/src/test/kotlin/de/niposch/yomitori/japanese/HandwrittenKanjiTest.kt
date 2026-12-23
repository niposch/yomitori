package de.niposch.yomitori.japanese

import de.niposch.yomitori.japanese.HandwrittenKanji.Stroke
import de.niposch.yomitori.ocr.PaddleOcr.Guess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The strokes compared (kanjirecog) and the two recognizers' candidates together; PaddleOcrModelsTest reads drawings with the real model */
class HandwrittenKanjiTest {
    private fun stroke(vararg points: Pair<Int, Int>) = Stroke(FloatArray(points.size) { points[it].first.toFloat() }, FloatArray(points.size) { points[it].second.toFloat() })

    private fun guesses(vararg texts: String) = texts.mapIndexed { i, text -> Guess(text, 0.9f / (i + 1)) }

    private val ten = listOf(stroke(10 to 50, 90 to 48), stroke(50 to 10, 51 to 95))
    private val river = listOf(stroke(20 to 10, 18 to 60, 5 to 95), stroke(50 to 15, 50 to 80), stroke(85 to 8, 85 to 98))

    @Test
    fun comparesWhereStrokesStartAndEnd() {
        assertTrue(HandwrittenKanji.compare(ten).toString(), "十" in HandwrittenKanji.compare(ten).take(5))
        assertTrue(HandwrittenKanji.compare(ten.reversed()).toString(), "十" in HandwrittenKanji.compare(ten.reversed()).take(5))
        assertTrue(HandwrittenKanji.compare(river).toString(), "川" in HandwrittenKanji.compare(river).take(5))
    }

    @Test
    fun strokesMayLeaveTheBox() {
        val outside = ten.map { s -> Stroke(FloatArray(s.x.size) { s.x[it] - 300 }, FloatArray(s.y.size) { s.y[it] - 300 }) }
        assertEquals(HandwrittenKanji.compare(ten), HandwrittenKanji.compare(outside))
    }

    @Test
    fun takesTheRecognizersInTurnsWithoutRepeats() {
        val compared = WrittenKanji.of(HandwrittenKanji.compare(ten))
        val both = HandwrittenKanji { guesses("犇", "ア", compared[0], "轟") }.of(ten)
        assertEquals(listOf("犇", compared[0]), both.take(2))
        assertEquals(both.distinct(), both)
        assertTrue("轟" in both)
    }

    private val mouth = listOf(stroke(10 to 10, 10 to 90), stroke(10 to 10, 90 to 10, 90 to 90), stroke(10 to 90, 90 to 90))

    @Test
    fun theCharacterBeforeTellsWhatIsWrittenTheSame() {
        val written = HandwrittenKanji { guesses("口", "日") }
        assertEquals(listOf("口", "ロ"), written.charactersOf(mouth).take(2))
        assertEquals(listOf("口", "ロ"), written.charactersOf(mouth, before = '入').take(2))
        assertEquals(listOf("ロ", "口"), written.charactersOf(mouth, before = 'テ').take(2))
        val line = listOf(stroke(10 to 50, 90 to 48))
        assertEquals(listOf("一", "ー"), HandwrittenKanji { guesses("ー") }.charactersOf(line).take(2))
        assertEquals(listOf("ー", "一"), HandwrittenKanji { guesses("一") }.charactersOf(line, before = 'ら').take(2))
    }

    @Test
    fun aKanaWrittenSmallIsASmallOne() {
        val tsu = listOf(stroke(10 to 30, 40 to 20, 70 to 18, 90 to 35, 85 to 60, 50 to 80))
        val written = HandwrittenKanji { guesses("つ") }
        assertEquals(listOf("っ", "つ"), written.charactersOf(tsu, before = 'か', box = 300f).take(2))
        assertEquals(listOf("つ", "っ"), written.charactersOf(tsu, before = 'か', box = 100f).take(2))
        // No word starts with one
        assertTrue("っ" !in written.charactersOf(tsu, box = 300f))
    }

    @Test
    fun aDotOrNothingIsNoTrouble() {
        assertEquals(emptyList<String>(), HandwrittenKanji { error("nothing to read") }.of(emptyList()))
        HandwrittenKanji { emptyList() }.of(listOf(stroke(40 to 40)))
        assertEquals(emptyList<String>(), HandwrittenKanji { error("nothing to read") }.charactersOf(emptyList()))
        HandwrittenKanji { emptyList() }.charactersOf(listOf(stroke(40 to 40)))
        val picture = HandwrittenKanji.picture(listOf(stroke(40 to 40)))
        assertEquals(96 to 48, picture.width to picture.height)
        assertTrue(picture[48, 24] and 0xff < 0x40)
        assertEquals(0xffffffff.toInt(), picture[0, 0])
    }
}
