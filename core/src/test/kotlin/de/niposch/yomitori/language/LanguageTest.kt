package de.niposch.yomitori.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageTest {
    private fun variants(code: String, text: String) = Language.of(code).variants(text).map { it.text }
    private fun deinflected(code: String, text: String) = Language.of(code).deinflect(text).map { it.text }

    @Test
    fun findsLanguagesByTheirCodes() {
        assertEquals("de", Language.find("de-AT")?.code)
        assertEquals("zh", Language.find("zh_Hant")?.code)
        assertEquals("id", Language.find("in")?.code)
        assertNull(Language.find("tlh"))
        assertNull(Language.find(null))
        assertEquals("ja", Language.of("tlh").code)
        for (language in Language.ALL) assertEquals(3, language.iso3.length)
    }

    @Test
    fun knowsItsScript() {
        fun text(code: String, text: String) = Language.of(code).hasText(text)
        assertTrue(text("de", "Straße"))
        assertFalse(text("de", "12:30 – 駅"))
        assertTrue(text("ru", "привет"))
        assertFalse(text("ru", "hello"))
        assertTrue(text("ko", "안녕"))
        assertFalse(text("ko", "漢字 kana"))
        assertTrue(text("zh", "汉字"))
        assertFalse(text("zh", "かな"))
        assertTrue(text("el", "γειά"))
        assertTrue(text("ja", "かな"))
    }

    @Test
    fun writesWordsAsDictionariesDo() {
        assertEquals(listOf("HAUS", "haus", "Haus"), variants("de", "HAUS"))
        assertTrue("Straße" in variants("de", "Strasse"))
        assertTrue("dass" in variants("de", "daß"))
        assertTrue("ıstanbul" in variants("tr", "Istanbul"))
        assertTrue("aujourd'hui" in variants("fr", "Aujourd’hui"))
        assertTrue("ещё" in variants("ru", "еще"))
        assertTrue("читать" in variants("ru", "чита́ть"))
        assertTrue("πρόσωπο" in variants("el", "πρόσωπό"))
        // An accent written apart is the letter with it
        assertTrue("é" in variants("es", "é"))
        assertEquals("tilde stays", listOf("año", "Año"), variants("es", "año"))
    }

    @Test
    fun takesInflectionsBack() {
        assertTrue("hablar" in deinflected("es", "hablaron"))
        assertTrue("jugar" in deinflected("es", "juega"))
        assertTrue("manger" in deinflected("fr", "mangeons"))
        assertTrue("run" in deinflected("en", "running"))
        assertTrue("look up" in deinflected("en", "looked it up"))
        assertTrue("rufe an" in deinflected("de", "rufe dich heute an"))
        assertTrue("먹다" in deinflected("ko", "먹었어요"))
        assertTrue("가다" in deinflected("ko", "갔습니다"))
        assertTrue("짓다" in deinflected("ko", "지을"))
        assertTrue("없다" in deinflected("ko", "없으면"))
        assertFalse("밦다" in deinflected("ko", "밥을"))
        assertEquals(listOf("mangiamo"), deinflected("it", "mangiamo"))
        assertTrue(Language.of("es").description("reflexive")!!.isNotEmpty())
    }

    @Test
    fun takesHangulApartAndPutsItTogether() {
        assertEquals("ㅇㅣㄹㄱㅇㅓㅇㅛ", Hangul.apart("읽어요"))
        for (word in listOf("읽어요", "갔습니다", "괜찮아", "학교에서", "닭", "의사", "없다", "ABC 가")) assertEquals(word, Hangul.together(Hangul.apart(word)))
    }

    @Test
    fun findsWordsBetweenSpaces() {
        val text = "L’homme, c'est-à-dire lui."
        assertEquals(listOf("L’homme", "c'est-à-dire", "lui"), Words.of(text).map { text.substring(it) })
        assertEquals(listOf(0, 2), Words.starts(text, 4))
        assertEquals(listOf(0), Words.starts(text, 0))
        assertEquals(emptyList<Int>(), Words.starts(text, 7))
        fun ends(at: Int) = Words.ends(text, at, text.length, 3, 80).map { text.substring(at, it) }
        assertEquals(listOf("L’homme", "L’"), ends(0))
        assertEquals(listOf("c'est-à-dire lui", "c'est-à-dire", "c'est-à", "c'est", "c'"), ends(9))
    }
}
