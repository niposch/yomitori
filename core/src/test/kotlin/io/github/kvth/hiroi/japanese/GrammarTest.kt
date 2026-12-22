package io.github.kvth.hiroi.japanese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarTest {
    private fun names(sentence: String) = Grammar.find(sentence).map { it.point.id to sentence.substring(it.start, it.end) }

    private fun ids(sentence: String) = names(sentence).map { it.first }

    @Test
    fun everyConstructionIsFoundInItsOwnExample() {
        assertTrue(Grammar.points.size > 100)
        assertEquals(Grammar.points.size, Grammar.points.map { it.id }.toSet().size)
        val missed = Grammar.points.filter { point -> Grammar.find(point.example).none { it.point === point } }.map { it.id }
        assertEquals(emptyList<String>(), missed)
        assertTrue(Grammar.points.none { '{' in it.pattern.pattern && Regex("\\{[A-Z]+\\}").containsMatchIn(it.pattern.pattern) })
    }

    @Test
    fun findsInflectedForms() {
        assertEquals(listOf("ta-koto-ga-aru" to "ことがありません"), names("日本に行ったことがありません"))
        assertEquals(listOf("wake-ja-nai" to "わけじゃない"), names("行きたくなかったわけじゃない。"))
        assertEquals(listOf("nakereba-naranai" to "なければならなかった"), names("食べなければならなかった"))
        assertEquals(listOf("nakereba-naranai"), ids("もう行かなきゃ"))
        assertEquals(listOf("te-miru", "te-kudasai"), ids("食べてみてください"))
    }

    @Test
    fun leavesOutWhatOnlyLooksLikeOne() {
        assertEquals(emptyList<String>(), ids("昨日買った本を読んだ。"))
        assertEquals(emptyList<String>(), ids("コーヒーが飲みたいな").filter { it == "mitai" })
        assertEquals(emptyList<String>(), ids("彼女は若い頃美しかった"))
        assertEquals(emptyList<String>(), ids("学校で遊ぶ"))
        // 話しかける, not しか
        assertEquals(emptyList<String>(), ids("二度と話しかけない"))
    }

    @Test
    fun showsThoseAtTheWordFirstAndNoneKnown() {
        val sentence = "薬を飲まなければならないから、日本に行ったことがない。"
        fun near(word: String, known: Set<String> = emptySet(), max: Int = 1) =
            sentence.indexOf(word).let { Grammar.near(sentence, it, it + word.length, known, max) }.map { it.point.id }
        assertEquals(listOf("nakereba-naranai"), near("飲まなければ"))
        assertEquals(listOf("ta-koto-ga-aru"), near("行った"))
        assertEquals(listOf("nakereba-naranai"), near("行った", known = setOf("ta-koto-ga-aru")))
        assertEquals(listOf("ta-koto-ga-aru", "nakereba-naranai"), near("行った", max = 2))
    }

    @Test
    fun takesAFormApart() {
        fun steps(text: String, word: String) = Deinflector.deinflect(text).first { it.text == word && it.inflections.isNotEmpty() }
            .let { Grammar.steps(text, word, it.inflections) }.map { it.form }
        assertEquals(listOf("行く", "行きたい", "行きたくない", "行きたくなかった"), steps("行きたくなかった", "行く"))
        assertEquals(listOf("勉強する", "勉強した"), steps("勉強した", "勉強"))
        assertEquals(emptyList<Grammar.Step>(), Grammar.steps("行く", "行く", emptyList()))
    }
}
