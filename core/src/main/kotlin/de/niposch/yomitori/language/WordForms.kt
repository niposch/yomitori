package de.niposch.yomitori.language

import de.niposch.yomitori.japanese.Grammar
import java.text.Normalizer

/**
 * A form of a word as a dictionary's entry for it says ([de.niposch.yomitori.dictionary.Yomitan.FormOf]):
 * [text], as it's [shown] (Russian with its stress), and what it is, each of [labels] in
 * Wiktionary's words ("first-person singular present indicative", "genitive/dative plural").
 */
data class WordForm(val text: String, val shown: String, val labels: List<String>)

/**
 * A word's forms, put together from the entries a dictionary has for them, as someone learning
 * the language looks for them: a verb's by tense and person ([tenses]), a noun's and an
 * adjective's by case, gender and number ([grids]), others by their name ([lines]).
 */
class Paradigm(val tenses: List<Tense>, val grids: List<Grid>, val lines: List<Line>, val main: List<Line>) {
    /**
     * A verb's forms of one tense or mood, what it's for ([info]) and whether it's a rare one
     * ([more]): by person (1 to 3) and number ("1s", "3p"), or without them ("", "s", "p").
     */
    class Tense(val name: String, val info: String, val more: Boolean, val cells: Map<String, List<String>>) {
        val byPerson: Boolean get() = cells.keys.any { it.length == 2 }
    }

    /** Rows of forms under [columns], each row with its name and what it's for */
    class Grid(val columns: List<String>, val rows: List<Row>)

    class Row(val name: String, val info: String, val cells: List<List<String>>)

    class Line(val name: String, val info: String, val forms: List<String>)

    val isEmpty: Boolean get() = tenses.isEmpty() && grids.isEmpty() && lines.isEmpty()
}

/**
 * Makes [Paradigm]s from the forms Wiktionary's dictionaries have. Their labels are as its
 * inflection tables' templates write them, different for each language, and among the forms are
 * dialect ones, old spellings and pronunciations: what each language's forms are called is
 * [LANGUAGES], and what isn't in there isn't shown. A form the same as the word itself has no
 * entry, so where a table lacks one it's the word.
 */
object WordForms {
    /** Whether [language]'s words have forms to show */
    fun has(language: Language): Boolean = language.code in LANGUAGES

    /**
     * The forms of [lemma] (written [shown]) in [language]; [kinds]: its parts of speech as its
     * entries have them ("v", "n masc"). [lookedUp]: the form it was found by, which is among them
     * even where there's a commoner one.
     */
    fun paradigm(language: Language, lemma: String, shown: String, kinds: List<String>, forms: List<WordForm>, lookedUp: String): Paradigm {
        val spec = LANGUAGES[language.code] ?: return Paradigm(emptyList(), emptyList(), emptyList(), emptyList())
        return Maker(spec, language.code, lemma, shown, kinds.map { it.substringBefore(' ') }.toSet(), kinds, forms, lookedUp).make()
    }

    /** What an inflection named by a form's [label] is for ("first-person singular imperfect indicative"), in a sentence or more; null if it isn't known */
    fun description(language: String, label: String): String? {
        val spec = LANGUAGES[language] ?: return null
        val parts = parts(label) ?: return null
        val tenses = spec.tenses.filter { t -> parts.any { it.rest in t.keys } }.map { it.name + ": " + it.info }
        val cases = parts.flatMap { it.cases }.distinct().mapNotNull { case -> CASES[case]?.let { case.replaceFirstChar(Char::uppercase) + ": " + caseInfo(spec, case, it) } }
        return (tenses + if (tenses.isEmpty()) cases else emptyList()).distinct().joinToString("\n").ifEmpty { null }
    }

    /** The tenses and cases of [language], as constructions to read about; "subjunctive" is es_subjunctive */
    fun points(language: Language): List<Grammar.Point> {
        val spec = LANGUAGES[language.code] ?: return emptyList()
        fun point(name: String, info: String, kind: String) =
            Grammar.Point("${language.code}_" + name.lowercase().replace(Regex("[^\\p{L}]+"), "_").trim('_'), name, null, info, kind, "", "", emptyList(), emptyList(), language.code)
        return (spec.tenses.map { point(it.name, it.info, "Verbs") } + spec.lines.filter { it !== PLURAL && it !== FEMININE }.map { line -> point(line.name, line.info, if ("v" in line.kinds) "Verbs" else "Adjectives") } +
            spec.nounCases.map { point(it.replaceFirstChar(Char::uppercase), caseInfo(spec, it, CASES.getValue(it)), "Cases") }).distinctBy { it.id }
    }

    /** The names of the tenses an inflection with [label] is of, as [points] has them */
    fun tenses(language: String, label: String): Set<String> {
        val parts = parts(label) ?: return emptySet()
        return LANGUAGES[language]?.tenses.orEmpty().filter { t -> parts.any { it.rest in t.keys } }.mapTo(HashSet()) { it.name }
    }

    /** Whether [form] is [other] as written: without the marks only dictionaries write */
    fun same(language: String, form: String, other: String): Boolean = plain(language, form) == plain(language, other)

    private fun plain(language: String, form: String): String {
        val lower = form.lowercase()
        return when (language) {
            "ru", "uk" -> Normalizer.normalize(Normalizer.normalize(lower, Normalizer.Form.NFD).replace("\u0301", ""), Normalizer.Form.NFC).let { if (language == "ru") it.replace('ё', 'е') else it }
            "it" -> Normalizer.normalize(lower, Normalizer.Form.NFD).replace(MARKS, "")
            else -> Normalizer.normalize(lower, Normalizer.Form.NFC)
        }
    }

    private val MARKS = Regex("[\u0300-\u036f]")

    // ---- Labels --------------------------------------------------------------------------------

    /** What a label says: whom, how many, which case and gender, and the [rest], which tells the tense */
    private class Parts(val persons: List<String>, val numbers: List<String>, val cases: List<String>, val genders: List<String>, val rest: Set<String>)

    private val PERSONS = mapOf("first-person" to "1", "second-person" to "2", "third-person" to "3")
    private val NUMBERS = mapOf("singular" to "s", "plural" to "p")
    private val GENDERS = listOf("masculine", "feminine", "neuter", "virile", "nonvirile")

    /** What doesn't change what a form is, or goes without saying */
    private val IGNORED = setOf(
        "indicative", "active", "formal", "informal", "imperfective", "perfective", "animate", "inanimate", "personal", "definite",
        "main-clause", "short", "Brazil", "degree", "positive", "imperfect-se", "second-person-semantically", "irregular", "reflexive", "voseo", "vos-form",
    )

    /** Forms with one of these aren't in the tables: with pronouns, for one region, or of another word */
    private val LEFT_OUT = setOf(
        "with-tú", "with-vos", "obsolete", "archaic", "dated", "alt-of", "alternative", "misspelling",
        "Flanders", "colloquial", "Traditional", "traditional", "dialectal", "nonstandard", "literary", "uncommon", "proscribed", "derogatory",
        "possessive", "pronoun", "subordinate-clause", "dependent-clause", "impersonal", "diminutive", "augmentative", "equivalent", "demonym",
        "possessed-single", "possessed-many", "relational", "form", "stressed", "unstressed", "short-form", "long-form", "Louisiana",
        "pronunciation-spelling", "abbreviation", "attributive", "combined",
    )

    /** A form with one of these is shown only where there's no other */
    private val DOUBTFUL = setOf("obsolete", "archaic", "dated", "alt-of", "alternative", "misspelling", "dialectal", "nonstandard", "proscribed", "pronunciation-spelling", "Louisiana", "rare", "uncommon", "voseo", "vos-form")

    /** What [label] says, once for each tense it's of ("present subjunctive/indicative" is of two); null for one that's left out */
    private fun parts(label: String): List<Parts>? {
        val persons = ArrayList<String>()
        val numbers = ArrayList<String>()
        val cases = ArrayList<String>()
        val genders = ArrayList<String>()
        var rests = listOf(emptySet<String>())
        for (word in label.split(' ')) {
            if (word in LEFT_OUT || word.startsWith("object-")) return null
            val options = word.split('/')
            when {
                // "first/third-person"
                word.endsWith("-person") -> options.mapNotNullTo(persons) { PERSONS[it.removeSuffix("-person") + "-person"] }
                options[0] in NUMBERS -> options.mapNotNullTo(numbers) { NUMBERS[it] }
                options[0] in CASES -> options.filterTo(cases) { it in CASES }
                options[0] in GENDERS -> options.filterTo(genders) { it in GENDERS }
                else -> rests = rests.flatMap { rest -> options.distinct().map { if (it in IGNORED) rest else rest + it } }
            }
        }
        return rests.distinct().map { Parts(persons, numbers, cases, genders, it) }
    }

    // ---- Tables --------------------------------------------------------------------------------

    private class Maker(
        val spec: Spec, val language: String, val lemma: String, val shown: String, val kinds: Set<String>, val tags: List<String>,
        forms: List<WordForm>, val lookedUp: String,
    ) {
        private val foreign = Language.of(language).script != Script.LATIN

        private class Form(val shown: String, val doubtful: Boolean, val labels: List<Pair<Set<String>, List<Parts>?>>)

        private val forms = forms.groupBy { it.shown }.values.mapNotNull { rows ->
            val text = tidy(rows[0].shown)
            // A romanization, too: jestʹ
            if (text.isEmpty() || text.any { it in NOT_WRITTEN } || foreign && text.any { it in 'a'..'z' }) return@mapNotNull null
            val labels = rows.flatMap { it.labels }.distinct()
            Form(text, labels.any { label -> label.split(' ').any { it in DOUBTFUL } }, labels.map { it.split(' ').toSet() to parts(it) })
        }

        /**
         * [written] without what's only a note (μιλάς (μιλείς → ομιλώ)), or an accent that says
         * nothing: Italian tables say where a word is stressed, which isn't written but at its end
         * (farèi), and a word of one syllable has no choice (бы́л).
         */
        private fun tidy(written: String): String {
            val form = written.substringBefore(" (").trim()
            if (language == "ru" || language == "uk") return if (form.count { it.lowercaseChar() in CYRILLIC_VOWELS } > 1) form else form.replace("\u0301", "")
            return if (language != "it") form
            else form.indices.joinToString("") { i ->
                if (i + 1 < form.length && form[i + 1].isLetter()) Normalizer.normalize(form[i].toString(), Normalizer.Form.NFD).take(1) else form[i].toString()
            }
        }

        /** The [forms] to show for one place in a table: the ordinary ones, the one looked up among them */
        private fun choose(forms: List<Form>, most: Int = spec.most): List<String> {
            var left = forms.distinctBy { plain(language, it.shown).takeIf { foreign } ?: it.shown }
            // With a pronoun or in other words (me voy, sois-toi, będę mówić) only where that's the form
            left.filter { ' ' !in it.shown }.ifEmpty { null }?.let { left = it }
            left.filter { !it.doubtful }.ifEmpty { null }?.let { left = it }
            left = left.filterNot { f -> left.any { f !== it && (f.shown.endsWith("'" + it.shown) || f.shown.startsWith(it.shown + "-")) } }
            if (language == "it") left = left.filterNot { f -> left.any { f !== it && it.shown == plain("it", f.shown) } }
            val first = left.take(most)
            val found = left.drop(most).firstOrNull { same(language, it.shown, lookedUp) }
            return (first + listOfNotNull(found)).map { it.shown }
        }

        /** Its first parts of speech, which it is before anything else */
        private val first = tags.map { it.substringBefore(' ') }.distinct().take(2)

        fun make(): Paradigm {
            val verb = "v" in kinds
            val noun = "n" in kinds || "name" in kinds
            val adjective = "adj" in kinds
            val tenses = if (verb) spec.tenses.mapNotNull(::tense) else emptyList()
            val grids = ArrayList<Paradigm.Grid>()
            val lines = ArrayList<Paradigm.Line>()
            if (adjective) (if (spec.adjectiveCases) adjectiveByCase() else if (spec.adjectiveGenders) adjectiveByGender() else null)?.let(grids::add)
            if (noun) (if (language == "sv") swedishNoun() else if (spec.nounCases.isNotEmpty()) nounByCase() else null)?.let(grids::add)
            if (language == "ko" && (verb || adjective)) speechLevels()?.let(grids::add)
            for (line in spec.lines) {
                if (line.kinds.none { it in kinds } || language == "en" && line.kinds.none { it in first }) continue
                // The adjective's table has these
                if (grids.isNotEmpty() && spec.adjectiveGenders && "n" in line.kinds) continue
                if (line === FEMININE && tags.none { "masc" in it.split(' ') }) continue
                val named = forms.filter { f -> f.labels.any { it.first in line.keys } }
                val found = named.filter { language == "de" && it.shown.startsWith("am ") }.take(1).map { it.shown }
                    .ifEmpty { choose(named, line.most) }
                    // Under another person's name, but the ending tells
                    .ifEmpty { if (language == "tr" && line.name == "Present") forms.filter { it.shown.endsWith("yor") }.minByOrNull { it.shown.length }?.let { listOf(it.shown) }.orEmpty() else emptyList() }
                if (found.isNotEmpty()) lines += Paradigm.Line(line.name, line.info, found)
            }
            // The other verb of the pair, which has the other aspect
            if (verb && spec.aspect) {
                val other = if (tags.any { it.startsWith("v") && "impf" in it.split(' ') }) "perfective" else if (tags.any { it.startsWith("v") && "pf" in it.split(' ') }) "imperfective" else null
                val partners = if (other == null) emptyList() else choose(forms.filter { f -> f.labels.any { it.first == setOf(other) } }, 3)
                if (partners.isNotEmpty()) lines.add(0, Paradigm.Line(other!!.replaceFirstChar(Char::uppercase) + " partner", if (other == "perfective") PERFECTIVE else IMPERFECTIVE, partners))
            }
            return Paradigm(tenses, grids, lines, main(tenses, grids, lines))
        }

        private fun tense(tense: Spec.Tense): Paradigm.Tense? {
            val cells = LinkedHashMap<String, MutableList<Form>>()
            for (form in forms) for ((words, parts) in form.labels) for (p in parts.orEmpty()) {
                // "Don't" for the polite you is the same as "do", which the tables leave out
                val rest = if ("negative" in p.rest && language == "es" && p.persons == listOf("3")) p.rest - "negative" else p.rest
                if (rest !in tense.keys || p.cases.isNotEmpty()) continue
                val persons = if (language == "pl" && "participle" !in rest) polishPerson(form.shown, tense.name) ?: continue
                else if (p.persons.isEmpty() && tense.all) listOf("1", "2", "3") else if (language == "nl" && p.persons == listOf("1", "2")) listOf("1") else p.persons
                if ("formal" in words && language == "nl") continue
                for (person in persons.ifEmpty { listOf("") }) for (number in p.numbers.ifEmpty { listOf("") }) {
                    if (tense.singular && number == "p") continue
                    val cell = cells.getOrPut(person + number) { ArrayList() }
                    if (cell.none { it === form }) cell += form
                }
            }
            if (cells.isEmpty()) return null
            val chosen = cells.mapValuesTo(LinkedHashMap()) { (cell, found) ->
                // Polish has two forms of the plural (byli, były)
                IRREGULAR["$language $lemma ${tense.name} $cell".trim()]?.let(::listOf) ?: choose(found, (tense.most ?: spec.most).let { if (language == "pl" && cell.endsWith("p")) minOf(it, 2) else it })
            }
            for (cell in CELLS) if (cell !in chosen) IRREGULAR["$language $lemma ${tense.name} $cell"]?.let { chosen[cell] = listOf(it) }
            chosen
            if ("" in chosen) {
                // One form for everyone; those for a person have a pronoun (yéndome), or are old (Swedish)
                chosen.keys.retainAll { it.isEmpty() }
            } else if (chosen.keys.any { it.length == 2 }) {
                chosen.keys.retainAll { it.length == 2 }
                for (cell in tense.lemma) if (cell !in chosen) chosen[cell] = listOf(shown)
            }
            return Paradigm.Tense(tense.name, tense.info, tense.more, chosen.toSortedMap(compareBy({ it.takeLast(1) == "p" }, { it })))
        }

        /** The Polish tables' persons are wrong, but the endings tell */
        private fun polishPerson(form: String, tense: String): List<String>? {
            val word = if (form.startsWith("będ")) form.substringBefore(' ') else form.substringAfterLast(' ')
            if (form.startsWith("niech")) return null
            return listOf(
                when {
                    word.endsWith("my") -> "1"
                    word.endsWith("cie") -> "2"
                    tense == "Imperative" -> "2"
                    word.endsWith("ę") || word.endsWith("m") -> "1"
                    word.endsWith("sz") || word.endsWith("ś") -> "2"
                    else -> "3"
                },
            )
        }

        private fun ofCase(case: String, number: String, genders: List<String>?): List<Form> = forms.filter { form ->
            form.labels.any { (_, parts) ->
                parts.orEmpty().any { p ->
                    p.persons.isEmpty() && (p.rest.isEmpty() || p.rest == INDEFINITE) && case in p.cases && number in p.numbers &&
                        (if (genders == null) p.genders.isEmpty() else p.genders.any { it in genders })
                }
            }
        }

        private fun nounByCase(): Paradigm.Grid? {
            // An adjective too: its table has them
            if ("adj" in kinds && spec.adjectiveCases) return null
            val cells = spec.nounCases.associateWith { case -> listOf("s", "p").map { choose(ofCase(case, it, null)) } }
            if (cells.values.sumOf { row -> row.count { it.isNotEmpty() } } < 2) return null
            val feminine = !lemma.endsWith("e") && tags.filter { it.startsWith("n ") }.all { "fem" in it.split(' ') }
            val numbers = listOf(0, 1).filter { n -> n == 0 || cells.values.any { it[1].isNotEmpty() } }
            // Only in the plural: the word itself is that
            if (cells.values.all { it[0].isEmpty() } && tags.any { "pl-only" in it }) return null
            return Paradigm.Grid(numbers.map { if (it == 0) "Singular" else "Plural" }, cells.map { (case, row) ->
                Paradigm.Row(case.replaceFirstChar(Char::uppercase), caseInfo(spec, case, CASES.getValue(case)), numbers.map { n ->
                    // dem Hause was for dem Haus
                    if (language == "de" && n == 0 && case == "dative" && row[0] == listOf(shown + "e")) listOf(shown)
                    // Wiktionary's table has them for the plural
                    else if (language == "de" && n == 0 && case != "nominative" && feminine && row[0] == cells.getValue("nominative")[1]) listOf(shown)
                    // Only German has plurals like the singular (die Lehrer)
                    else row[n].ifEmpty { if (n == 0 || language == "de") listOf(shown) else emptyList() }
                })
            })
        }

        private fun adjectiveByCase(): Paradigm.Grid? {
            val columns = listOf("Masculine" to listOf("masculine"), "Feminine" to listOf("feminine"), "Neuter" to listOf("neuter"))
            val rows = spec.nounCases.map { case ->
                val singular = columns.map { (_, genders) -> choose(ofCase(case, "s", genders).ifEmpty { ofAnyNumber(case, genders) }) }
                case to singular + listOf(choose(ofCase(case, "p", GENDERS).ifEmpty { ofCase(case, "p", null) }, if (language == "pl") 2 else 3))
            }
            if (rows.sumOf { (_, row) -> row.count { it.isNotEmpty() } } < 6) return null
            return Paradigm.Grid(columns.map { it.first } + "Plural", rows.map { (case, row) ->
                Paradigm.Row(case.replaceFirstChar(Char::uppercase), caseInfo(spec, case, CASES.getValue(case)), row.map { it.ifEmpty { listOf(shown) } })
            })
        }

        /** Russian's and Czech's have no number where there's a gender */
        private fun ofAnyNumber(case: String, genders: List<String>) = forms.filter { form ->
            form.labels.any { (_, parts) -> parts.orEmpty().any { p -> p.persons.isEmpty() && p.rest.isEmpty() && case in p.cases && p.numbers.isEmpty() && p.genders.any { it in genders } } }
        }

        private fun adjectiveByGender(): Paradigm.Grid? {
            fun find(number: String, gender: String?) = choose(forms.filter { form ->
                form.labels.any { (_, parts) ->
                    parts.orEmpty().any { p ->
                        p.persons.isEmpty() && p.cases.isEmpty() && p.rest.isEmpty() && (number in p.numbers || p.numbers.isEmpty() && number == "s") && if (gender == null) p.genders.isEmpty() else gender in p.genders
                    }
                }
            }, 1)
            val plural = find("p", null)
            val feminine = find("s", "feminine")
            if (plural.isEmpty() && feminine.isEmpty() && find("p", "feminine").isEmpty()) return null
            fun row(gender: String, singular: List<String>) = Paradigm.Row(gender.replaceFirstChar(Char::uppercase), "", listOf(singular, find("p", gender).ifEmpty { plural }.ifEmpty { singular }))
            return Paradigm.Grid(listOf("Singular", "Plural"), listOf(row("masculine", listOf(shown)), row("feminine", feminine.ifEmpty { listOf(shown) })))
        }

        private fun swedishNoun(): Paradigm.Grid? {
            fun find(vararg words: String) = choose(forms.filter { f -> f.labels.any { (set, _) -> set.containsAll(words.toList()) && "genitive" !in set && "possessive" !in set && "adj" !in set } }, 2)
            val the = find("definite", "singular", "nominative")
            val several = find("indefinite", "plural", "nominative")
            val these = find("definite", "plural", "nominative")
            // Two words written the same (hus): which forms are whose isn't said
            if (the.isEmpty() || the.size > 1 || these.size > 1) return null
            val columns = if (these.isEmpty()) listOf("Singular") else listOf("Singular", "Plural")
            fun row(name: String, info: String, singular: List<String>, plural: List<String>) = Paradigm.Row(name, info, listOf(singular, plural).take(columns.size))
            return Paradigm.Grid(columns, listOf(
                row("Indefinite", "“A” or “some”: en or ett before it, or nothing.", listOf(shown), several.ifEmpty { listOf(shown) }),
                row("Definite", "“The”, which Swedish puts at the end of the word.", the, these),
            ))
        }

        private fun speechLevels(): Paradigm.Grid? {
            val rows = KOREAN_LEVELS.mapNotNull { (name, info, keys) ->
                val cells = keys.map { key ->
                    // The honorific forms (예쁘시다) come after the plain ones, and alone where the plain one is the word itself
                    choose(forms.filter { f -> !(f.shown.endsWith("시다") && !lemma.endsWith("시다")) && f.labels.any { it.first in key } }, 1)
                }
                if (cells.all { it.isEmpty() }) null
                else Paradigm.Row(name, info, cells.mapIndexed { i, cell -> cell.ifEmpty { if (i == 3 && name == "Present" && "adj" in kinds) listOf(shown) else emptyList() } })
            }
            return if (rows.isEmpty()) null else Paradigm.Grid(listOf("Casual", "Polite", "Formal", "Plain"), rows)
        }

        /** The few forms the others follow from, as a dictionary gives them after the word */
        private fun main(tenses: List<Paradigm.Tense>, grids: List<Paradigm.Grid>, lines: List<Paradigm.Line>): List<Paradigm.Line> {
            val out = ArrayList<Paradigm.Line>()
            val kind = first.firstOrNull()
            if (kind == "v") for ((label, tense, cell) in spec.main) tenses.firstOrNull { it.name == tense }?.cells?.get(cell)?.let { out += Paradigm.Line(label, "", it.take(1)) }
            // Of what it is first: mice, not moused
            for ((name, label) in MAIN_LINES) if (name.endsWith(" partner") || spec.lines.any { it.name == name && kind in it.kinds }) lines.firstOrNull { it.name == name }?.let { out += Paradigm.Line(label, "", it.forms.take(2)) }
            // The plural, unless that's the word itself, and German's genitive
            if (kind == "n" && out.none { it.name == "plural" }) grids.firstOrNull()?.let { grid ->
                val plural = grid.columns.indexOf("Plural")
                if (plural > 0) grid.rows[0].cells[plural].take(1).ifEmpty { null }?.let { out += Paradigm.Line("plural", "", it) }
            }
            return out
        }
    }

    private val INDEFINITE = setOf("indefinite")

    private const val CYRILLIC_VOWELS = "аеёиоуыэюяіїє"
    private val CELLS = listOf("1s", "2s", "3s", "1p", "2p", "3p")

    /** Forms of the commonest verbs that their tables lack, have wrong, or have after a rare one */
    private val IRREGULAR = mapOf(
        "fr aller Past participle" to "allé", "fr pouvoir Past participle" to "pu", "es ser Imperative 2s" to "sé", "es ir Present 2s" to "vas",
        "it avere Present 1s" to "ho", "it avere Present 3s" to "ha", "it avere Present 2p" to "avete", "it avere Subjunctive 2p" to "abbiate",
        "nl zijn Present 2s" to "bent", "nl hebben Present 2s" to "hebt", "nl hebben Present 3s" to "heeft",
        "cs být Present 1s" to "jsem", "cs být Present 2s" to "jsi", "cs být Present 3s" to "je", "cs být Present 1p" to "jsme", "pl być Present 3s" to "jest",
        "pl iść Past 1s" to "szedłem, szłam", "pl iść Past 3s" to "szedł, szła, szło",
    )

    /** What only a note or a pronunciation has in it, not a word */
    private const val NOT_WRITTEN = "^*{}()[]:;,/0123456789ɑəɛɔʃʒŋɡɪʊʁɲðːˈˌ\u0303"

    /** The lines that [Paradigm.main] has too, and what they're called there */
    private val MAIN_LINES = listOf(
        "Plural" to "plural", "Past" to "past", "Past participle" to "participle", "Comparative" to "comparative", "Superlative" to "superlative",
        "Present" to "present", "Perfective partner" to "perfective", "Imperfective partner" to "imperfective", "Active (me-)" to "active",
    )

    private fun caseInfo(spec: Spec, case: String, info: String) = spec.caseInfo[case] ?: info

    // ---- Languages -----------------------------------------------------------------------------

    /** How a language's forms are labelled, and which are shown */
    private class Spec(
        val tenses: List<Tense> = emptyList(),
        val lines: List<Line> = emptyList(),
        /** The forms [Paradigm.main] has: what each is called there, its tense and its cell */
        val main: List<Triple<String, String, String>> = emptyList(),
        val nounCases: List<String> = emptyList(),
        val caseInfo: Map<String, String> = emptyMap(),
        val adjectiveCases: Boolean = false,
        val adjectiveGenders: Boolean = false,
        /** Whether verbs come in pairs, imperfective and perfective */
        val aspect: Boolean = false,
        /** How many forms a cell has at most */
        val most: Int = 2,
    ) {
        /**
         * [keys]: the labels, as sets of words. [all]: one without a person is for each.
         * [lemma]: the cells that are the word itself, if the table hasn't any. [singular]: without the plural forms.
         */
        class Tense(
            val name: String, keys: String, val info: String, val more: Boolean = false, val all: Boolean = false, lemma: String = "",
            val singular: Boolean = false, val most: Int? = null,
        ) {
            val keys = keys(keys)
            val lemma = lemma.split(' ').filter { it.isNotEmpty() }
        }

        /** Forms of words that are one of [kinds] and have one of the labels [keys] whole */
        class Line(val name: String, keys: String, val info: String, kinds: String, val most: Int = 1) {
            val keys = keys(keys)
            val kinds = kinds.split(' ')
        }
    }

    private fun keys(text: String): Set<Set<String>> = text.split('|').mapTo(HashSet()) { it.trim().split(' ').toSet() }

    private const val PERFECTIVE = "The verb for one whole, finished action; its present-looking forms mean the future."
    private const val IMPERFECTIVE = "The verb for an action going on, repeated or in general."

    /** What each case is for, where a language has nothing of its own to say */
    private val CASES = mapOf(
        "nominative" to "The subject: who or what does it. The form in dictionaries.",
        "genitive" to "Whose, or of what: “of the …”.",
        "dative" to "To or for whom: the receiver.",
        "accusative" to "The direct object: whom or what it’s done to.",
        "instrumental" to "With or by means of what.",
        "ablative" to "From where, or from what.",
        "locative" to "Where: in, on or at.",
        "prepositional" to "Only after some prepositions: about, in, on.",
        "vocative" to "Calling or addressing someone.",
    )

    private val SLAVIC_CASES = mapOf(
        "genitive" to "Whose, or of what; also after “not”, after numbers from five on, and after many prepositions.",
        "instrumental" to "With or by means of what; also what someone is or becomes.",
        "locative" to "Only after some prepositions: about, in, on.",
    )

    private const val COMMAND = "Telling someone to do it."
    private val COMPARISON = listOf(
        Spec.Line("Comparative", "comparative|comparative degree|comparative predicative|comparative predicative adverbial", "More so: “-er”.", "adj adv"),
        Spec.Line("Superlative", "superlative|superlative degree|superlative predicative|superlative predicative adverbial|superlative degree predicative", "The most so: “-est”.", "adj adv"),
    )
    private val PLURAL = Spec.Line("Plural", "plural", "More than one.", "n")
    private val FEMININE = Spec.Line("Feminine", "feminine|equivalent female|feminine singular", "For a woman, a girl or a female animal.", "n")

    private val LANGUAGES: Map<String, Spec> = mapOf(
        "fr" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually: je mange, “I eat” and “I’m eating”."),
                Spec.Tense("Imperfect", "imperfect", "How things were, or what used to happen or was going on in the past: “I was eating”, “I used to eat”."),
                Spec.Tense("Future", "future|future simple", "What will happen: “I will eat”. In speech, aller and the infinitive is as common: je vais manger."),
                Spec.Tense("Conditional", "conditional", "What would happen: “I would eat”. Also makes requests polite: je voudrais, “I’d like”."),
                Spec.Tense("Subjunctive", "present subjunctive", "After que with a wish, a need, a feeling or a doubt: il faut que je mange, “I have to eat”."),
                Spec.Tense("Imperative", "imperative", "$COMMAND The nous form is “let’s”."),
                Spec.Tense("Past participle", "past participle", "“Eaten”: with avoir or être it makes the usual past, j’ai mangé, “I ate”."),
                Spec.Tense("Present participle", "present gerund participle|present participle", "“Eating”; with en, “while” or “by” doing it: en mangeant."),
                Spec.Tense("Past historic", "past historic", "What happened, in books and stories. In speech the past participle with avoir or être is used instead.", more = true),
                Spec.Tense("Subjunctive imperfect", "imperfect subjunctive", "The subjunctive for the past in older or literary writing.", more = true),
            ),
            listOf(PLURAL, FEMININE),
            listOf(Triple("present", "Present", "1s"), Triple("participle", "Past participle", "")),
            adjectiveGenders = true, most = 1,
        ),
        "es" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually: hablo, “I speak”."),
                Spec.Tense("Preterite", "preterite", "What happened and was over: hablé, “I spoke”."),
                Spec.Tense("Imperfect", "imperfect", "How things were, or what used to happen or was going on in the past: hablaba, “I was speaking”, “I used to speak”."),
                Spec.Tense("Future", "future", "What will happen: “I will speak”; also a guess about now. In speech, ir a and the infinitive is commoner: voy a hablar."),
                Spec.Tense("Conditional", "conditional", "What would happen: “I would speak”."),
                Spec.Tense("Subjunctive", "present subjunctive", "After que with a wish, a feeling, a doubt or a request, and for what’s still to come after cuando: quiero que hables, “I want you to speak”."),
                Spec.Tense("Subjunctive imperfect", "imperfect subjunctive", "The subjunctive for the past, and after si for what isn’t so: si hablara, “if I spoke”. The forms in -ra and -se mean the same.", most = 2),
                Spec.Tense("Imperative", "imperative", "$COMMAND “Don’t” takes the subjunctive: no hables."),
                Spec.Tense("Gerund", "gerund", "“Speaking”; with estar, what’s going on: estoy hablando."),
                Spec.Tense("Past participle", "past participle", "“Spoken”; with haber, what has happened: he hablado.", most = 2),
            ),
            listOf(PLURAL, FEMININE),
            listOf(Triple("present", "Present", "1s"), Triple("past", "Preterite", "1s"), Triple("participle", "Past participle", "s")),
            adjectiveGenders = true, most = 1,
        ),
        "it" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually: parlo, “I speak”."),
                Spec.Tense("Imperfect", "imperfect", "How things were, or what used to happen or was going on in the past: “I was speaking”, “I used to speak”."),
                Spec.Tense("Future", "future", "What will happen: “I will speak”; also a guess about now."),
                Spec.Tense("Conditional", "conditional", "What would happen: “I would speak”. Also makes requests polite: vorrei, “I’d like”."),
                Spec.Tense("Subjunctive", "present subjunctive", "After che with an opinion, a wish, a feeling or a doubt: penso che parli, “I think he speaks”."),
                Spec.Tense("Subjunctive imperfect", "imperfect subjunctive", "The subjunctive for the past, and after se for what isn’t so: se parlassi, “if I spoke”."),
                Spec.Tense("Imperative", "imperative", "$COMMAND “Don’t” to one person is non and the infinitive: non parlare."),
                Spec.Tense("Gerund", "gerund", "“Speaking”; with stare, what’s going on: sto parlando."),
                Spec.Tense("Past participle", "past participle", "“Spoken”: with avere or essere it makes the usual past, ho parlato, “I spoke”."),
                Spec.Tense("Past historic", "past historic", "What happened long ago, in books and stories, and in speech in the south.", more = true),
            ),
            listOf(PLURAL, FEMININE),
            listOf(Triple("present", "Present", "1s"), Triple("participle", "Past participle", "")),
            adjectiveGenders = true, most = 1,
        ),
        "pt" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually: falo, “I speak”."),
                Spec.Tense("Preterite", "preterite", "What happened and was over: falei, “I spoke”."),
                Spec.Tense("Imperfect", "imperfect", "How things were, or what used to happen or was going on in the past: falava, “I was speaking”, “I used to speak”."),
                Spec.Tense("Future", "future", "What will happen: “I will speak”. In speech, ir and the infinitive is commoner: vou falar."),
                Spec.Tense("Conditional", "conditional", "What would happen: “I would speak”."),
                Spec.Tense("Subjunctive", "present subjunctive", "After que with a wish, a feeling or a doubt, and after talvez: quero que fales, “I want you to speak”."),
                Spec.Tense("Subjunctive imperfect", "imperfect subjunctive", "The subjunctive for the past, and after se for what isn’t so: se falasse, “if I spoke”."),
                Spec.Tense("Subjunctive future", "future subjunctive", "After quando and se for what may still happen: quando falares, “when you speak”.", lemma = "1s 3s"),
                Spec.Tense("Imperative", "imperative", COMMAND),
                Spec.Tense("Gerund", "gerund", "“Speaking”; with estar, what’s going on: estou falando."),
                Spec.Tense("Past participle", "past participle", "“Spoken”."),
                Spec.Tense("Personal infinitive", "infinitive", "The infinitive with an ending for who does it: para falarmos, “for us to speak”.", more = true, lemma = "1s 3s"),
                Spec.Tense("Pluperfect", "pluperfect", "What had happened before, in writing; in speech, tinha and the participle.", more = true),
            ),
            listOf(PLURAL, FEMININE),
            listOf(Triple("present", "Present", "1s"), Triple("past", "Preterite", "1s"), Triple("participle", "Past participle", "s")),
            adjectiveGenders = true, most = 1,
        ),
        "de" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, usually, or soon: ich gehe, “I go”, “I’m going”.", lemma = "1p 3p"),
                Spec.Tense("Preterite", "preterite", "What happened, mostly in writing; in speech with sein, haben, werden and the modal verbs."),
                Spec.Tense("Past participle", "past participle", "With haben or sein it makes the usual past in speech (ist gegangen, “went”); with werden, the passive."),
                Spec.Tense("Imperative", "imperative", COMMAND),
                Spec.Tense("Subjunctive II", "subjunctive subjunctive-ii|subjunctive II|rare subjunctive subjunctive-ii", "What would be, wishes and polite requests: ich ginge, “I would go”. Most verbs use würde and the infinitive instead."),
                Spec.Tense("Present participle", "present participle", "“Going”, used as an adjective.", more = true),
                Spec.Tense("Subjunctive I", "subjunctive subjunctive-i|subjunctive I", "What someone else said, in the news and in writing: er sagt, er gehe.", more = true, lemma = "1p 3p"),
            ),
            listOf(FEMININE) + COMPARISON,
            listOf(Triple("present", "Present", "3s"), Triple("past", "Preterite", "3s"), Triple("participle", "Past participle", "")),
            nounCases = listOf("nominative", "accusative", "dative", "genitive"),
            caseInfo = mapOf(
                "accusative" to "The direct object: whom or what it’s done to. Also after für, ohne, durch, and after in, auf, an for where to.",
                "dative" to "To or for whom. Also after mit, von, zu, bei, aus, nach, and after in, auf, an for where.",
                "genitive" to "Whose, or of what. Also after wegen, während, trotz.",
            ),
        ),
        "nl" to Spec(
            listOf(
                Spec.Tense("Present", "present|present main-clause", "What happens now, or usually: ik loop, “I walk”.", most = 1, lemma = "1p 2p 3p"),
                Spec.Tense("Past", "past", "What happened, or was going on: “I walked”, “I was walking”.", all = true),
                Spec.Tense("Past participle", "past participle", "With hebben or zijn it makes the usual past in speech: ik heb gelopen."),
                Spec.Tense("Imperative", "imperative|present imperative", COMMAND, singular = true),
                Spec.Tense("Present participle", "present participle", "“Walking”, used as an adjective.", more = true),
            ),
            listOf(PLURAL, Spec.Line("With -e", "definite positive", "Before de words, plurals, and after het or deze.", "adj")) + COMPARISON,
            listOf(Triple("past", "Past", "3s"), Triple("participle", "Past participle", "")),
        ),
        "sv" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, usually, or soon; the same for everyone: jag talar, “I speak”."),
                Spec.Tense("Past", "past|preterite", "What happened: “I spoke”."),
                Spec.Tense("Supine", "supine", "With har, what has happened: jag har talat, “I have spoken”."),
                Spec.Tense("Imperative", "imperative", COMMAND),
                Spec.Tense("Past participle", "past participle", "“Spoken”, used as an adjective."),
                Spec.Tense("Present participle", "past present participle|present participle", "“Speaking”, used as an adjective.", more = true),
                Spec.Tense("Passive present", "present passive", "What’s done to it: “is spoken”.", more = true),
                Spec.Tense("Passive past", "past passive|preterite passive", "What was done to it: “was spoken”.", more = true),
            ),
            listOf(
                Spec.Line("Neuter", "indefinite neuter positive singular|neuter singular", "With ett words.", "adj"),
                Spec.Line("Plural and definite", "definite positive plural|indefinite plural positive|definite plural", "With more than one, and after den, det, de.", "adj"),
            ) + COMPARISON,
            listOf(Triple("present", "Present", ""), Triple("past", "Past", ""), Triple("supine", "Supine", "")),
        ),
        "ru" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually. Only imperfective verbs have it."),
                Spec.Tense("Past", "past", "What happened: for a man, a woman, a neuter word, and several. The verb’s aspect says whether it was finished.", most = 3),
                Spec.Tense("Future", "future", "What will happen: imperfective verbs with буду, perfective ones by themselves."),
                Spec.Tense("Imperative", "imperative", "$COMMAND The longer form is for several people, or polite."),
                Spec.Tense("Active participle, present", "present participle", "“Who does it”, as an adjective, in writing.", more = true),
                Spec.Tense("Active participle, past", "past participle", "“Who did it”, as an adjective, in writing.", more = true),
                Spec.Tense("Passive participle, present", "present passive participle", "“Being done”, as an adjective, in writing.", more = true),
                Spec.Tense("Passive participle, past", "past passive participle", "“Done”, as an adjective.", more = true),
                Spec.Tense("Adverbial participle", "present participle adverbial|past participle adverbial", "“While doing” or “having done” it.", more = true),
            ),
            COMPARISON,
            listOf(Triple("I", "Present", "1s"), Triple("you", "Present", "2s"), Triple("I will", "Future", "1s")),
            nounCases = listOf("nominative", "genitive", "dative", "accusative", "instrumental", "prepositional"), caseInfo = SLAVIC_CASES,
            adjectiveCases = true, aspect = true,
        ),
        "uk" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually. Only imperfective verbs have it."),
                Spec.Tense("Past", "past", "What happened: for a man, a woman, a neuter word, and several. The verb’s aspect says whether it was finished.", most = 3),
                Spec.Tense("Future", "future", "What will happen. Imperfective verbs also make it with буду and the infinitive."),
                Spec.Tense("Imperative", "imperative", COMMAND),
                Spec.Tense("Passive participle", "past passive|past passive participle adjectival", "“Done”, as an adjective.", more = true),
                Spec.Tense("Adverbial participle", "present adverbial|past adverbial", "“While doing” or “having done” it.", more = true),
            ),
            COMPARISON,
            listOf(Triple("I", "Present", "1s"), Triple("you", "Present", "2s"), Triple("I will", "Future", "1s")),
            nounCases = listOf("nominative", "genitive", "dative", "accusative", "instrumental", "locative", "vocative"), caseInfo = SLAVIC_CASES,
            adjectiveCases = true, aspect = true,
        ),
        "pl" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually. Only imperfective verbs have it.", most = 1),
                Spec.Tense("Past", "past", "What happened: for a man, a woman and a neuter word; in the plural, with men among them or without. The verb’s aspect says whether it was finished."),
                Spec.Tense("Future", "future", "What will happen: imperfective verbs with będę, perfective ones by themselves."),
                Spec.Tense("Conditional", "conditional", "What would happen."),
                Spec.Tense("Imperative", "imperative", "$COMMAND With niech for someone else: niech mówi, “let him speak”."),
                Spec.Tense("Active participle", "participle adjectival", "“Who does it”, as an adjective.", more = true, singular = true),
                Spec.Tense("Passive participle", "passive participle adjectival", "“Done”, as an adjective.", more = true, singular = true),
                Spec.Tense("Adverbial participle", "participle adjectival contemporary|participle adverbial anterior", "“While doing” or “having done” it.", more = true),
            ),
            COMPARISON,
            listOf(Triple("I", "Present", "1s"), Triple("you", "Present", "2s"), Triple("I will", "Future", "1s")),
            nounCases = listOf("nominative", "genitive", "dative", "accusative", "instrumental", "locative", "vocative"), caseInfo = SLAVIC_CASES,
            adjectiveCases = true, aspect = true, most = 3,
        ),
        "cs" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually; of a perfective verb, what will happen."),
                Spec.Tense("Past participle", "past participle", "Makes the past, with jsem, jsi, jsme, jste: mluvil jsem, “I spoke”; for a man, a woman, a neuter word, and several."),
                Spec.Tense("Future", "future", "What will happen. Other imperfective verbs make it with budu and the infinitive."),
                Spec.Tense("Imperative", "present imperative|imperative", COMMAND),
                Spec.Tense("Passive participle", "passive participle", "“Done”, with být.", more = true),
            ),
            COMPARISON,
            listOf(Triple("I", "Present", "1s"), Triple("you", "Present", "2s"), Triple("past", "Past participle", "s")),
            nounCases = listOf("nominative", "genitive", "dative", "accusative", "vocative", "locative", "instrumental"), caseInfo = SLAVIC_CASES,
            adjectiveCases = true, aspect = true, most = 3,
        ),
        "el" to Spec(
            listOf(
                Spec.Tense("Present", "present", "What happens now, or usually; with θα, what will be going on.", lemma = "1s"),
                Spec.Tense("Past", "past|past simple", "What happened and was over: έγραψα, “I wrote”."),
                Spec.Tense("Imperfect", "imperfect", "What was going on or used to happen: έγραφα, “I was writing”."),
                Spec.Tense("Dependent", "dependent", "Only after θα, να, ας: θα γράψω, “I will write”; θέλω να γράψω, “I want to write”."),
                Spec.Tense("Imperative", "imperative", COMMAND),
                Spec.Tense("Passive present", "present passive", "What’s done to it, or what one does oneself.", more = true),
                Spec.Tense("Passive past", "past passive", "What was done to it.", more = true),
                Spec.Tense("Passive dependent", "dependent passive", "The passive after θα, να, ας.", more = true),
            ),
            COMPARISON,
            listOf(Triple("past", "Past", "1s"), Triple("with θα", "Dependent", "1s")),
            nounCases = listOf("nominative", "genitive", "accusative", "vocative"),
            caseInfo = mapOf(
                "genitive" to "Whose, or of what; also to whom: του είπα, “I told him”.",
                "accusative" to "The direct object: whom or what it’s done to; also after σε, από, με, για.",
            ),
            adjectiveCases = true,
        ),
        "tr" to Spec(
            lines = listOf(
                Spec.Line("Present", "third-person singular present continuous", "He, she or it is doing it: with -yor. Add -um for “I”, -sun for “you”.", "v"),
                Spec.Line("Aorist", "third-person singular aorist indicative", "Does it usually, or will (promises, offers).", "v"),
                Spec.Line("Past", "third-person singular past indicative simple", "Did it, as someone who knows. Add -m for “I”, -n for “you”.", "v"),
                Spec.Line("Future", "third-person singular future indicative", "Will do it.", "v"),
            ),
            nounCases = listOf("nominative", "accusative", "dative", "locative", "ablative", "genitive"),
            caseInfo = mapOf(
                "accusative" to "The direct object, if it’s a particular one: “the house”.",
                "dative" to "To where or to whom: “to the house”.",
                "locative" to "Where: “in the house”, “at home”.",
                "ablative" to "From where: “from the house”.",
            ),
        ),
        "ko" to Spec(
            lines = listOf(
                Spec.Line("-고", "formal conjunctive", "“And”, or “and then”.", "v adj"),
                Spec.Line("-아서/어서", "informal causative", "“So”, “because”, or “and then”.", "v adj"),
                Spec.Line("-(으)니까", "formal causative polite", "“Because”, “since”.", "v adj"),
                Spec.Line("-(으)면", "formal conditional", "“If” or “when”.", "v adj"),
                Spec.Line("-지만", "formal contrastive", "“But”, “although”.", "v adj"),
                Spec.Line("-는데", "informal contrastive", "Leads up to what’s said next: “…, and” or “…, but”.", "v adj"),
                Spec.Line("-아야/어야", "informal conditional", "“Only if”; with 하다 or 되다, “must”.", "v adj"),
                Spec.Line("-(으)려고", "formal motive-form", "“In order to”.", "v"),
                Spec.Line("-기", "informal noun-from-verb", "Makes a noun of it: “doing”.", "v adj"),
                Spec.Line("Before a noun, now", "formal present determiner|informal present determiner", "“That does it”, “that is so”.", "v adj"),
                Spec.Line("Before a noun, past", "formal past determiner", "“That did it”.", "v"),
                Spec.Line("Before a noun, future", "formal future determiner|informal future determiner", "“That will do it”, “to do”.", "v adj"),
            ),
        ),
        "en" to Spec(
            lines = listOf(
                Spec.Line("He, she, it", "third-person singular present indicative simple|third-person singular present", "The present for one other person or thing.", "v"),
                Spec.Line("Past", "past simple|past participle simple and|first/third-person singular past", "What happened.", "v"),
                Spec.Line("Past participle", "past participle|past participle simple and", "With have, what has happened; with be, what’s done to it.", "v"),
                Spec.Line("-ing", "present gerund participle and|present participle", "What’s going on, with be; or the doing of it.", "v"),
                PLURAL,
            ) + COMPARISON,
            most = 1,
        ),
        "id" to Spec(
            lines = listOf(
                Spec.Line("Active (me-)", "active", "Someone does it: the subject comes first.", "v"),
                Spec.Line("Passive (di-)", "passive", "It’s done to the subject.", "v"),
                Spec.Line("With ter-", "passive reflexive", "It happened by itself or by accident, or is done already.", "v"),
                Spec.Line("With -lah", "jussive", "A softer request.", "v"),
                PLURAL,
            ) + COMPARISON,
        ),
    )

    /** Korean's rows of speech levels: casual, polite, formal and plain, and what each row is */
    private val KOREAN_LEVELS: List<Triple<String, String, List<Set<Set<String>>>>> = listOf(
        Triple("Present", "What happens now, usually, or soon. Casual with friends, polite with most people, formal in public; plain in books and the news.", listOf(
            keys("informal non-past indicative/interrogative"), keys("informal non-past indicative/interrogative polite"), keys("formal non-past indicative polite"), keys("formal non-past indicative"),
        )),
        Triple("Past", "What happened.", listOf(
            keys("informal past indicative/interrogative"), keys("informal past indicative/interrogative polite"), keys("formal past indicative polite"), keys("formal past indicative"),
        )),
        Triple("With -겠-", "What the speaker means to do, or guesses.", listOf(
            keys("informal assertive"), keys("informal assertive polite"), keys("formal assertive polite"), keys("formal assertive"),
        )),
        Triple("Command", "Telling someone to do it.", listOf(
            keys("informal imperative/hortative"), keys("informal imperative/hortative polite form|informal imperative/hortative polite"), keys("formal imperative polite"), keys("formal imperative"),
        )),
        Triple("Let’s", "Suggesting to do it together.", listOf(emptySet(), emptySet(), keys("formal hortative polite"), keys("formal hortative"))),
    )
}
