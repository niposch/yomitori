package de.niposch.yomitori.japanese

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GrammarTest {
    @get:Rule
    val temp = TemporaryFolder()

    private companion object {
        val finder by lazy { Grammar.Finder(SudachiWords(File(System.getProperty("yomitori.sudachi")))) }
    }

    private fun names(sentence: String) = finder.find(sentence).map { it.point.id to sentence.substring(it.start, it.end) }

    private fun ids(sentence: String) = names(sentence).map { it.first }

    @Test
    fun everyConstructionIsFoundInItsOwnExamples() {
        assertTrue(Grammar.points.size > 540)
        assertEquals(Grammar.points.size, Grammar.points.map { it.id }.toSet().size)
        val missed = Grammar.points.flatMap { point -> point.examples.filter { point.id !in ids(it) }.map { point.id } }
        // The small dictionary splits these examples otherwise than the one jplens uses
        assertEquals(setOf("tomo", "jg3_018", "jg2_080"), missed.toSet())
    }

    @Test
    fun findsInflectedForms() {
        assertEquals(listOf("takotogaaru" to "たことがありません"), names("日本に行ったことがありません"))
        assertEquals(listOf("nakereba" to "なければならなかった"), names("食べなければならなかった"))
        assertEquals("nakereba" to "なきゃ", names("もう行かなきゃ").last())
        assertTrue("wake_dewanai" to "わけじゃない" in names("行きたくなかったわけじゃない。"))
        assertTrue("ba_hodo" in ids("見れば見るほど好きになる"))
    }

    @Test
    fun leavesOutWhatOnlyLooksLikeOne() {
        assertEquals(emptyList<String>(), ids("昨日買った本を読んだ。"))
        assertEquals(emptyList<String>(), ids("彼女は若い頃美しかった"))
        // Yomitori's changes to the rules
        assertTrue("noda" !in ids("頭が痛いので、休みます。"))
        assertTrue("noni" !in ids("需要に応えるのに十分な製品がある。"))
        assertTrue("wo_motte" !in ids("彼は能力を持っている。"))
    }

    @Test
    fun showsThoseAtTheWordFirstAndNoneKnownOrPlain() {
        val sentence = "薬を飲まなければならないから、日本に行ったことがない。"
        fun near(word: String, known: Set<String> = emptySet(), max: Int = 1) =
            sentence.indexOf(word).let { finder.near(sentence, it, it + word.length, known, max) }.map { it.point.id }
        assertEquals(listOf("nakereba"), near("飲まなければ"))
        assertEquals(listOf("takotogaaru"), near("行った"))
        assertEquals(listOf("nakereba"), near("行った", known = setOf("takotogaaru")))
        assertEquals(listOf("takotogaaru", "nakereba"), near("行った", max = 2))
        assertEquals(emptyList<String>(), finder.near("猫が好きだ。", 0, 1).map { it.point.id })
    }

    @Test
    fun saysLongMeaningsInShort() {
        assertTrue(Grammar.points.all { it.brief.isNotEmpty() && it.short.startsWith(it.brief) })
        assertTrue(Grammar.points.count { it.brief.length > 90 } < 25)
    }

    @Test
    fun aDamagedDownloadIsRefused() {
        val zip = temp.newFile("small.zip").apply { writeText("not it") }
        val to = File(temp.root, "small.dic")
        assertThrows(IOException::class.java) { SudachiWords.unpack(zip, to, "00") }
        assertTrue(!to.exists())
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
