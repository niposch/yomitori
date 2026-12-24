package de.niposch.yomitori.language

import de.niposch.yomitori.WordFormsHtml
import de.niposch.yomitori.dictionary.TermEntry
import de.niposch.yomitori.dictionary.TermGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** On the forms Wiktionary's dictionaries have (word-forms.tsv, made from them) */
class WordFormsTest {
    private class Word(val shown: String, val kinds: List<String>, val forms: List<WordForm>)

    /** [WORD_FORMS] names a longer list, to print all its tables from (none in the repository) */
    private val rows = (System.getenv("WORD_FORMS")?.let { File(it).readText() } ?: javaClass.getResource("/language/word-forms.tsv")!!.readText())
        .lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }

    private fun word(language: String, lemma: String): Word {
        val own = rows.filter { it[0] == language && it[1] == lemma }
        val (itself, forms) = own.partition { it[2] == "=" }
        return Word(itself.first()[3].ifEmpty { lemma }, itself.map { it[4] }, forms.map { WordForm(it[2], it[3].ifEmpty { it[2] }, it[4].split('|')) })
    }

    private fun paradigm(language: String, lemma: String, lookedUp: String = lemma): Paradigm = word(language, lemma).let {
        WordForms.paradigm(Language.of(language), lemma, it.shown, it.kinds, it.forms, lookedUp)
    }

    private fun Paradigm.tense(name: String) = tenses.first { it.name == name }.cells.mapValues { it.value.joinToString(", ") }

    private fun html(language: String, lemma: String, lookedUp: String): WordFormsHtml {
        val word = word(language, lemma)
        val entries = word.kinds.map { TermEntry(lemma, word.shown, it, "", 0, "[]", 0, "", "Wiktionary", 0) }
        return WordFormsHtml.of(Language.of(language), TermGroup(lemma, word.shown, lookedUp, emptyList(), entries, emptyList()), word.forms)!!
    }

    private fun text(html: String) = html.replace(Regex("<[^>]*>"), "")

    @Test
    fun printsAllTables() {
        if (System.getenv("WORD_FORMS") == null) return
        File(System.getenv("WORD_FORMS") + ".out").printWriter().use { out ->
            for ((language, lemma) in rows.map { it[0] to it[1] }.distinct()) {
                val p = paradigm(language, lemma)
                out.println("== $language $lemma: " + text(html(language, lemma, lemma).line))
                for (t in p.tenses) out.println("   ${t.name}${if (t.more) "+" else ""}: " + t.cells.entries.joinToString(" | ") { (k, v) -> "$k ${v.joinToString(", ")}" })
                for (g in p.grids) { out.println("   [" + g.columns.joinToString(" | ") + "]"); for (r in g.rows) out.println("     ${r.name}: " + r.cells.joinToString(" | ") { it.joinToString(", ") }) }
                for (l in p.lines) out.println("   ${l.name}: ${l.forms}")
            }
        }
    }

    @Test
    fun verbsByTenseAndPerson() {
        val etre = paradigm("fr", "être")
        // Without those with a pronoun (me suis, m'en suis)
        assertEquals(mapOf("1s" to "suis", "2s" to "es", "3s" to "est", "1p" to "sommes", "2p" to "êtes", "3p" to "sont"), etre.tense("Present"))
        assertEquals(mapOf("" to "été"), etre.tense("Past participle"))
        assertEquals("fuera, fuese", paradigm("es", "ser").tense("Subjunctive imperfect")["1s"])
        // The same as the word, so the dictionary has no entry for them
        assertEquals(mapOf("1s" to "gehe", "2s" to "gehst", "3s" to "geht", "1p" to "gehen", "2p" to "geht", "3p" to "gehen"), paradigm("de", "gehen").tense("Present"))
        // Without the accents that only say where it's stressed
        assertEquals("andrò", paradigm("it", "andare").tense("Future")["1s"])
        // With them, which nobody writes but learners need
        assertEquals("говорю́", paradigm("ru", "говорить").tense("Present")["1s"])
        assertEquals(listOf("сказа́ть", "поговори́ть"), paradigm("ru", "говорить").lines.first { it.name == "Perfective partner" }.forms)
        // Its persons are wrong in Wiktionary's table
        assertEquals("mówiliśmy, mówiłyśmy", paradigm("pl", "mówić").tense("Past")["1p"])
        assertEquals("talar", paradigm("sv", "tala").tense("Present")[""])
    }

    @Test
    fun nounsAndAdjectivesByCaseAndGender() {
        fun Paradigm.row(name: String) = grids.single().rows.first { it.name == name }.cells.map { it.joinToString(", ") }
        assertEquals(listOf("Haus", "Häusern"), paradigm("de", "Haus").row("Dative"))
        assertEquals(listOf("Hauses", "Häuser"), paradigm("de", "Haus").row("Genitive"))
        assertEquals(listOf("belle", "belles"), paradigm("fr", "beau").row("Feminine"))
        assertEquals("Prepositional", paradigm("ru", "дом").grids.single().rows.last().name)
        assertEquals(listOf("evde", "evlerde"), paradigm("tr", "ev").row("Locative"))
        assertEquals("больша́я", paradigm("ru", "большой").row("Nominative")[1])
        // Two words written the same: whose forms are whose isn't known
        assertTrue(paradigm("sv", "hus").grids.isEmpty())
    }

    @Test
    fun otherFormsByName() {
        val eat = paradigm("ko", "먹다").grids.single().rows.first { it.name == "Past" }.cells.map { it.single() }
        assertEquals(listOf("먹었어", "먹었어요", "먹었습니다", "먹었다"), eat)
        assertEquals(listOf("took"), paradigm("en", "take").lines.first { it.name == "Past" }.forms)
        assertEquals(listOf("taken"), paradigm("en", "take").lines.first { it.name == "Past participle" }.forms)
        // The persons of Turkish verbs' tables can't be told apart
        assertEquals(listOf("geliyor"), paradigm("tr", "gelmek").lines.first { it.name == "Present" }.forms)
        assertTrue(paradigm("tr", "gelmek").tenses.isEmpty())
    }

    @Test
    fun saysWhatAWordIs() {
        assertEquals("noun, neuter (das) · plural Häuser", text(html("de", "Haus", "Häuser").line))
        assertEquals("verb · present geht · past ging · participle gegangen", text(html("de", "gehen", "ging").line))
        assertEquals("imperfective verb · I говорю́ · you говори́шь · I will бу́ду говори́ть · perfective сказа́ть, поговори́ть", text(html("ru", "говорить", "говорю").line))
        // A noun before it's a verb
        assertEquals("noun · verb · plural mice", text(html("en", "mouse", "mice").line))
    }

    @Test
    fun marksTheFormLookedUp() {
        val html = html("ru", "говорить", "Говорят").tables
        assertTrue(html, html.contains("<b class=\"looked-up\"><span lang=\"ru\">говоря́т</span></b>"))
        assertEquals(1, Regex("looked-up").findAll(html).count())
        // j’étais, not je étais
        assertTrue(text(html("fr", "être", "étais").tables).contains("j’ étais"))
        // One in the rarer tenses opens them
        assertTrue(html("fr", "être", "fut").tables.contains("<details class=\"conjugation-more\" open>"))
        assertFalse(html("fr", "être", "suis").tables.contains("<details class=\"conjugation-more\" open>"))
    }

    @Test
    fun saysWhatAFormIsFor() {
        assertTrue(WordForms.description("es", "first-person singular preterite indicative")!!.startsWith("Preterite: "))
        assertTrue(WordForms.description("de", "dative plural")!!.startsWith("Dative: "))
        assertNull(WordForms.description("de", "alternative"))
        assertNull(WordForms.description("ja", "dative plural"))
    }
}
