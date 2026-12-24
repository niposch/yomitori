package de.niposch.yomitori.language

import de.niposch.yomitori.japanese.Grammar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HintsTest {
    private fun names(sentence: String) = PatternHints.find(sentence).map { it.point.name }

    @Test
    fun findsChineseConstructions() {
        val sentence = "如果你太累的话，就休息一会儿。"
        val found = PatternHints.find(sentence).single { it.point.name.startsWith("如果") }
        assertEquals("如果你太累的话，就", sentence.substring(found.start, found.end))
        assertEquals("HSK 3", found.point.levelName)
        // In traditional characters too
        assertTrue(names("雖然下雨，但是我去了。").any { it.startsWith("虽然") })
        // 越来越 isn't 越……越……
        assertEquals(1, PatternHints.find("天气越来越冷了。").count { "越" in it.point.name })
        assertEquals(emptyList<String>(), names("你好。"))
    }

    @Test
    fun findsNearlyAllInTheirOwnExamples() {
        val missed = PatternHints.points.filter { point -> PatternHints.find(point.example).isEmpty() }
        assertTrue(missed.joinToString { it.name }, missed.size <= 5)
    }

    @Test
    fun findsKoreanEndings() {
        val korean = Language.of("ko")
        val names = korean.deinflect("오면").flatMap { it.inflections }
        assertTrue(names.toString(), InflectionHints.of(korean, names).any { it.name == "-(으)면" && it.short == "if, when" })
        assertEquals("but, however, though", korean.description("-지만"))
    }

    @Test
    fun findsTensesOnlyWhereSure() {
        val spanish = Language.of("es")
        fun hints(vararg ways: String) = InflectionHints(spanish) { listOf(InflectionHints.Word(0, it.length, ways.map(::listOf))) }.find("hablara").map { it.point.name }
        assertEquals(listOf("Subjunctive imperfect"), hints("first-person singular imperfect subjunctive"))
        assertEquals(emptyList<String>(), hints("third-person singular present subjunctive", "third-person singular present indicative"))
        assertEquals(emptyList<String>(), hints("third-person singular present indicative"))
        // Both in one label (supporte, hissent)
        val french = InflectionHints(Language.of("fr")) { listOf(InflectionHints.Word(0, 8, listOf(listOf("first/third-person singular present indicative/subjunctive")))) }
        assertEquals(emptyList<String>(), french.find("supporte").map { it.point.name })
    }

    @Test
    fun everyIdIsUniqueInAllLanguages() {
        val points = Language.ALL.flatMap { language -> Grammar.pointsOf(language).onEach { assertEquals(language.code, it.language) } }
        assertEquals(points.size, points.map { it.id }.distinct().size)
        for (language in Language.ALL) assertNotNull(language.code, Grammar.pointsOf(language).firstOrNull())
        // Easiest first
        assertEquals("N5", Grammar.pointsOf(Language.JAPANESE).first().levelName)
    }
}
