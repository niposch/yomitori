package de.niposch.yomitori.language

/** What the words around a word say about it, where one spelling is several words or forms */
object Context {
    /** The forms of the verbs that go before a past participle: avoir commis, had found */
    private val AUXILIARIES = mapOf(
        "fr" to "avoir ayant ai as a avons avez ont avais avait avions aviez avaient aurai auras aura aurons aurez auront aurais aurait aurions auriez auraient aie ait ayons ayez aient eu eut eurent eût",
        "es" to "haber habiendo he has ha hemos habéis han había habías habíamos habíais habían habré habrás habrá habremos habréis habrán habría habrías habríamos habríais habrían haya hayas hayamos hayáis hayan hubiera hubieras hubiéramos hubieran hubiese hubiesen",
        "it" to "avere aver avendo ho hai ha abbiamo avete hanno avevo avevi aveva avevamo avevate avevano avrò avrai avrà avremo avrete avranno avrei avresti avrebbe avremmo avreste avrebbero abbia abbiate abbiano avessi avesse avessimo aveste avessero",
        "pt" to "ter tendo tenho tens tem temos têm tinha tinhas tínhamos tinham terei terá teremos terão teria teriam tenha tenham tivesse tivessem haver havia haviam",
        "en" to "have has had having haven't hasn't hadn't i've you've we've they've been be is are was were being",
    ).mapValues { (_, words) -> words.split(' ').toSet() }

    /** What may be between the two: n'a jamais commis */
    private val BETWEEN = mapOf(
        "fr" to "pas jamais plus rien déjà toujours bien encore tout aussi peut-être souvent vraiment beaucoup trop mal été",
        "it" to "già mai sempre ancora anche più appena",
        "pt" to "já sempre ainda nunca",
        "en" to "not never already always just also ever only recently been",
    ).mapValues { (_, words) -> words.split(' ').toSet() }

    private const val MOST_BETWEEN = 2

    /** Whether the word at [start] in [text] is likely a past participle: it's after avoir, haber, have… */
    fun afterAuxiliary(language: String, text: CharSequence, start: Int): Boolean {
        val auxiliaries = AUXILIARIES[language] ?: return false
        var at = start
        for (n in 0..MOST_BETWEEN) {
            var end = at
            while (end > 0 && text[end - 1].isWhitespace()) end--
            // Nothing but a space between
            if (end == at || end == 0) return false
            val word = Words.around(text, end - 1) ?: return false
            val whole = text.substring(word).lowercase().replace('’', '\'')
            // d'avoir, n'a, l'ont, but English's haven't as it is
            val part = if (language == "en") whole else whole.substringAfterLast('\'')
            if (part in auxiliaries) return true
            if (part !in BETWEEN[language].orEmpty()) return false
            at = word.first
        }
        return false
    }

    /**
     * Of what a dictionary says a form is of one word ([labels]: "past participle", "first-person
     * singular past historic"), the likeliest: what's said and written most.
     */
    fun likeliest(labels: List<String>, participle: Boolean): String = labels.minBy { label ->
        when {
            participle && isParticiple(label) -> 0
            UNUSUAL.any { it in label } -> 9
            // "present indicative/subjunctive": the first of them
            "present indicative" in label -> 1
            "historic" in label || "voseo" in label -> 6
            "subjunctive" in label -> 5
            "imperative" in label -> 4
            isParticiple(label) -> 2
            "present" in label && "participle" !in label -> 1
            else -> 3
        }
    }

    fun isParticiple(label: String) = "past participle" in label || label == "participle"

    /**
     * Whether a form that's all of [labels] can be of a word that's a [kind] ("n", "v masc"), as far
     * as they tell: a "past active indicative" is a verb's, a "genitive plural" none. True if they don't.
     */
    fun canBe(labels: List<String>, kind: String): Boolean {
        val part = kind.substringBefore(' ')
        if (labels.isEmpty() || part !in INFLECTED) return true
        val words = labels.map { label -> label.split(' ', '/', '-').toSet() }
        return when {
            words.all { each -> each.any { it in OF_VERBS } && "participle" !in each } -> part == "v"
            words.all { each -> each.any { it in OF_NOUNS } && each.none { it in OF_VERBS || it == "participle" } } -> part != "v"
            else -> true
        }
    }

    private val INFLECTED = setOf("n", "name", "adj", "v")
    private val OF_VERBS = setOf("past", "present", "future", "preterite", "imperfect", "supine", "infinitive", "imperative", "indicative", "subjunctive", "conditional", "person")
    private val OF_NOUNS = setOf("nominative", "genitive", "dative", "accusative", "instrumental", "locative", "prepositional", "vocative", "definite", "indefinite")

    private val UNUSUAL = listOf("obsolete", "archaic", "dated", "alt", "misspelling", "dialectal", "rare")

    /**
     * Whether [word] is only written together (d'avoir, n'est, qu'elle), so that its parts say
     * more than a dictionary's "de + avoir". What means something of its own (c'est) isn't.
     */
    fun isElided(language: String, word: String): Boolean = language == "fr" && ELIDED.matches(word.lowercase().replace('’', '\''))

    private val ELIDED = Regex("(?!c'est$|d'y$)(?:[ldjnmtsc]|(?:jus|lors|puis)?qu)'[aeiouyhàâéèêëîïôœæ].*")
}
