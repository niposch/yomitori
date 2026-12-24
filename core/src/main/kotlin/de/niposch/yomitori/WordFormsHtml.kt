package de.niposch.yomitori

import de.niposch.yomitori.anki.Html
import de.niposch.yomitori.dictionary.TermGroup
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.Paradigm
import de.niposch.yomitori.language.WordForm
import de.niposch.yomitori.language.WordForms

/**
 * What the results say about a word's grammar in the languages [WordForms] has, Japanese having
 * its [ConjugationTable]: a [line] under the word with what it is and the forms to learn with it
 * ("noun, neuter (das) · plural Häuser"), and its [tables], folded, which bold the form that was
 * looked up. A tense's or a case's name says what it's for when tapped.
 */
class WordFormsHtml private constructor(private val language: Language, private val lookedUp: String, private val kinds: List<String>, private val paradigm: Paradigm) {
    /** The line under the word; empty if there's nothing to say */
    val line: String get() {
        // A surname or a place written the same says little
        val told = kinds.filter { it.substringBefore(' ') != "name" }.ifEmpty { kinds }
        val parts = told.mapNotNull(::kind).distinct().take(MOST_KINDS).map(Html::escape) +
            paradigm.main.map { "<span class=\"form-label\">${Html.escape(it.name)}</span> ${it.forms.joinToString(", ") { form -> form(form) }}" }
        return parts.joinToString(" · ")
    }

    /** The closed row with the tables; empty without any */
    val tables: String get() = if (paradigm.isEmpty) "" else buildString {
        val name = if (paradigm.tenses.isNotEmpty() || "v" in kinds.map { it.substringBefore(' ') }) "Conjugation" else "Forms"
        append("<details class=\"form-tables\" ontoggle=\"conjugationsOpened(this)\"><summary>").append(name).append("</summary>")
        // The other verb of a pair is about the verb, not one of its forms: before them
        val (partners, lines) = paradigm.lines.partition { it.name.endsWith(" partner") }
        partners.forEach { block(it.name, it.info, it.forms) }
        val (more, common) = paradigm.tenses.partition { it.more }
        common.forEach { tense(it) }
        paradigm.grids.forEach { grid(it) }
        lines.forEach { block(it.name, it.info, it.forms) }
        if (more.isNotEmpty()) {
            append("<details class=\"conjugation-more\"").append(if (more.any { t -> t.cells.values.any { it.any(::found) } }) " open" else "").append("><summary>More forms</summary>")
            more.forEach { tense(it) }
            append("</details>")
        }
        append("</details>")
    }

    /** "n masc" as "noun, masculine", with its article where that's how it's learned */
    private fun kind(tags: String): String? {
        val words = tags.split(' ')
        val kind = KINDS[words[0]] ?: return null
        val aspect = when {
            words[0] != "v" -> ""
            "impf" in words && "pf" in words -> ""
            "impf" in words -> "imperfective "
            "pf" in words -> "perfective "
            else -> ""
        }
        if (words[0] != "n") return aspect + kind
        val genders = GENDERS.filter { (tag, _) -> tag in words }
        if (genders.isEmpty()) return kind
        val articles = genders.mapNotNull { (tag, _) -> ARTICLES[language.code]?.get(tag) }.distinct()
        return kind + ", " + genders.joinToString(" or ") { it.second } + if (articles.isEmpty()) "" else " (${articles.joinToString("/")})"
    }

    private fun found(form: String) = WordForms.same(language.code, form, lookedUp)

    private fun form(form: String): String = "<span lang=\"${language.code}\">${Html.escape(form)}</span>"

    private fun marked(form: String): String = if (found(form)) "<b class=\"looked-up\">${form(form)}</b>" else form(form)

    private fun StringBuilder.name(name: String, info: String, script: String) {
        if (info.isEmpty()) append(Html.escape(name))
        else append("<span class=\"form-name\" role=\"button\" tabindex=\"0\" aria-expanded=\"false\" onclick=\"$script(this)\">").append(Html.escape(name)).append("</span>")
    }

    /** A name, its [forms] after it (or [body] under it), and what it's for */
    private fun StringBuilder.block(name: String, info: String, forms: List<String>, body: String = "") {
        append("<div class=\"form-block\"><div class=\"form-line\">")
        name(name, info, "blockInfo")
        if (forms.isNotEmpty()) append(' ').append(forms.joinToString(", ") { marked(it) })
        append("</div>")
        if (info.isNotEmpty()) append("<div class=\"block-info\" hidden>").append(Html.escape(info)).append("</div>")
        append(body).append("</div>")
    }

    private fun StringBuilder.tense(tense: Paradigm.Tense) {
        if (!tense.byPerson) return block(tense.name, tense.info, tense.cells.values.flatten().distinct())
        val pronouns = PRONOUNS[language.code]
        block(tense.name, tense.info, emptyList(), buildString {
            append("<table class=\"conjugation-table persons\">")
            for (person in 1..3) {
                val cells = listOf("s", "p").map { tense.cells["$person$it"].orEmpty() }
                if (cells.all { it.isEmpty() }) continue
                append("<tr>")
                cells.forEachIndexed { i, forms ->
                    append("<td>")
                    if (forms.isNotEmpty()) {
                        pronouns?.get(person - 1 + 3 * i)?.let { append("<span class=\"pronoun\">").append(Html.escape(pronoun(it, forms[0]))).append("</span> ") }
                        append(forms.joinToString(", ") { marked(it) })
                    }
                    append("</td>")
                }
                append("</tr>")
            }
            append("</table>")
        })
    }

    /** je as j’ before a vowel */
    private fun pronoun(pronoun: String, form: String): String {
        if (pronoun != "je" || form.isEmpty()) return pronoun
        val start = form.lowercase()
        return if (start[0] in "aeiouyâàéèêëîïôûœæ" || start[0] == 'h' && ASPIRATED.none { start.startsWith(it) }) "j’" else pronoun
    }

    private fun StringBuilder.grid(grid: Paradigm.Grid) {
        append("<div class=\"form-grid\"><table class=\"conjugation-table\"><tr><th></th>")
        for (column in grid.columns) append("<th>").append(Html.escape(column)).append("</th>")
        append("</tr>")
        for (row in grid.rows) {
            append("<tr><th>")
            name(row.name, row.info, "formInfo")
            append("</th>")
            for (cell in row.cells) append("<td>").append(if (cell.isEmpty()) "–" else cell.joinToString(", ") { marked(it) }).append("</td>")
            append("</tr>")
            if (row.info.isNotEmpty()) append("<tr class=\"form-info\" hidden><td colspan=\"").append(grid.columns.size + 1).append("\">").append(Html.escape(row.info)).append("</td></tr>")
        }
        append("</table></div>")
    }

    companion object {
        /** What to say about [term]'s word, whose dictionaries' [forms] are given; null in a language without */
        fun of(language: Language, term: TermGroup, forms: List<WordForm>): WordFormsHtml? {
            if (!WordForms.has(language)) return null
            val kinds = term.entries.map { it.definitionTags }.filter { it.isNotEmpty() && "non-lemma" !in it.split(' ') }.distinct()
            val shown = term.reading.ifEmpty { term.expression }
            return WordFormsHtml(language, term.source, kinds, WordForms.paradigm(language, term.expression, shown, kinds, forms, term.source))
        }

        /** Opens and closes what a tense is for (a table's row has formInfo()), and puts the grammar of words that waited for it in their results */
        val SCRIPT = """
            function blockInfo(name) {
              var info = name.closest('.form-block').querySelector('.block-info'), show = info.hidden;
              info.hidden = !show; name.setAttribute('aria-expanded', show ? 'true' : 'false');
            }
            function setWordForms(word, line, tables) {
              document.querySelectorAll('.word-line, .word-forms').forEach(function (e) {
                if (e.dataset.word === word) e.innerHTML = e.classList.contains('word-line') ? line : tables;
              });
            }
        """.trimIndent()

        /** How many parts of speech the line has at most */
        private const val MOST_KINDS = 3

        private val KINDS = mapOf(
            "v" to "verb", "n" to "noun", "name" to "name", "adj" to "adjective", "adv" to "adverb", "pron" to "pronoun", "det" to "determiner", "prep" to "preposition",
            "conj" to "conjunction", "intj" to "interjection", "num" to "number", "ptcl" to "particle", "article" to "article", "phrase" to "phrase",
        )
        private val GENDERS = listOf("masc" to "masculine", "fem" to "feminine", "neut" to "neuter")
        private val ARTICLES = mapOf(
            "de" to mapOf("masc" to "der", "fem" to "die", "neut" to "das"),
            "fr" to mapOf("masc" to "un", "fem" to "une"),
            "it" to mapOf("masc" to "un", "fem" to "una"),
            "pt" to mapOf("masc" to "o", "fem" to "a"),
            "nl" to mapOf("masc" to "de", "fem" to "de", "neut" to "het"),
            "sv" to mapOf("neut" to "ett"),
            "el" to mapOf("masc" to "ο", "fem" to "η", "neut" to "το"),
        )

        /** I, you, he or she, we, you, they */
        private val PRONOUNS = mapOf(
            "fr" to listOf("je", "tu", "il/elle", "nous", "vous", "ils/elles"),
            "es" to listOf("yo", "tú", "él/usted", "nosotros", "vosotros", "ellos/ustedes"),
            "it" to listOf("io", "tu", "lui/lei", "noi", "voi", "loro"),
            "pt" to listOf("eu", "tu", "ele/você", "nós", "vós", "eles/vocês"),
            "de" to listOf("ich", "du", "er/sie/es", "wir", "ihr", "sie/Sie"),
            "nl" to listOf("ik", "jij", "hij/zij", "wij", "jullie", "zij"),
            "ru" to listOf("я", "ты", "он/она", "мы", "вы", "они"),
            "uk" to listOf("я", "ти", "він/вона", "ми", "ви", "вони"),
            "pl" to listOf("ja", "ty", "on/ona", "my", "wy", "oni/one"),
            "cs" to listOf("já", "ty", "on/ona", "my", "vy", "oni"),
            "el" to listOf("εγώ", "εσύ", "αυτός", "εμείς", "εσείς", "αυτοί"),
        )

        /** French verbs whose h keeps je whole */
        private val ASPIRATED = listOf("hach", "haï", "hai", "halèt", "halet", "hant", "harc", "hauss", "hérisse", "heurt", "hiss", "hoch", "hu", "hurl")
    }
}
