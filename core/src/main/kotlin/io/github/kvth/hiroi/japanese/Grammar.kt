package io.github.kvth.hiroi.japanese

/**
 * Finds grammar constructions (～たことがある, ～わけじゃない) in a sentence, by the patterns of
 * grammar.txt, so that they can be learned where they're met. A pattern has a construction's
 * inflected forms, and what must come before it, in it.
 */
object Grammar {
    /**
     * A construction: its [name], its meaning in [short], how it's formed ([formation]), what to
     * know about it ([note]), and an [example] with its [translation]. [id] is what settings keep.
     */
    class Point(
        val id: String,
        val name: String,
        val short: String,
        internal val pattern: Regex,
        val formation: String,
        val note: String,
        val example: String,
        val translation: String,
    )

    /** [point], from [start] to [end] in the text searched */
    data class Found(val point: Point, val start: Int, val end: Int)

    /** One form on the way from the dictionary form to the text ([steps]), and the inflection that made it (none for the first) */
    data class Step(val form: String, val inflection: String?)

    val points: List<Point> by lazy {
        val text = Grammar::class.java.getResourceAsStream("grammar.txt")!!.bufferedReader().use { it.readText() }
        parse(text)
    }

    internal fun parse(text: String): List<Point> = text.replace("\r\n", "\n").split("\n\n")
        .map { block -> block.lines().filter { it.isNotEmpty() && !it.startsWith("#") } }
        .filter { it.isNotEmpty() }
        .map { l ->
            require(l.size == 8) { "Not eight lines: $l" }
            Point(l[0], l[1], l[2], Regex(FORMS.entries.fold(l[3]) { p, (name, forms) -> p.replace("{$name}", forms) }), l[4], l[5], l[6], l[7])
        }

    /**
     * The constructions in [sentence], in order. Of those over each other the longest stays (of
     * equals, the one listed first); one may share its first or last character with the next
     * (寒くなって and てきた).
     */
    fun find(sentence: String): List<Found> {
        val all = points.flatMap { point -> point.pattern.findAll(sentence).map { Found(point, it.range.first, it.range.last + 1) } }
        val kept = mutableListOf<Found>()
        for (found in all.sortedByDescending { it.end - it.start }) {
            val covered = kept.any { other ->
                val inside = found.start >= other.start && found.end <= other.end
                minOf(found.end, other.end) - maxOf(found.start, other.start) > if (inside) 0 else 1
            }
            if (!covered) kept += found
        }
        return kept.sortedBy { it.start }
    }

    /**
     * The constructions of [sentence] to show for the word from [start] to [end] in it: up to
     * [max], none [known], those at the word or next to it first, then the nearest; each once.
     */
    fun near(sentence: String, start: Int, end: Int, known: Set<String> = emptySet(), max: Int = MAX_SHOWN): List<Found> = find(sentence)
        .filter { it.point.id !in known }
        .sortedBy { maxOf(it.start - end, start - it.end, 0) }
        .distinctBy { it.point.id }
        .take(max)

    /**
     * How [text] came from [word], one of its dictionary forms: 行く, 行きたい, 行きたくない,
     * 行きたくなかった; empty if it isn't inflected or isn't a form of it. [inflections]: those a
     * lookup found, as there can be several ways.
     */
    fun steps(text: String, word: String, inflections: List<String>): List<Step> {
        if (inflections.isEmpty()) return emptyList()
        val names = Deinflector.transformer.transforms.associate { it.id to it.name }
        // する verbs are listed under their noun
        val suru = inflections.first() == "する"
        val (from, wanted) = if (suru) word + "する" to inflections.drop(1) else word to inflections
        val result = Deinflector.transformer.transform(text)
            .firstOrNull { r -> r.text == from && r.trace.map { names[it.transform] ?: it.transform } == wanted } ?: return emptyList()
        if (result.trace.isEmpty()) return emptyList()
        return listOf(Step(from, null)) + result.trace.zip(wanted) { frame, name -> Step(frame.text, name) }
    }

    /** As many constructions as the results show: more would push the word away */
    const val MAX_SHOWN = 2

    private const val NEGATIVE = "なかったら|なかった|なければ|なくて|なく"

    /** What {ARU} and the like stand for in a pattern, longest forms first */
    private val FORMS = mapOf(
        // Not で after just anything (学校で), and not て as a word's own
        "TE" to "(?:(?<=[んい])で|(?<=[っいしけせえれめべねきちりぎみびげ来見着寝出似])て)",
        "STEM" to "[いきしちにみりぎじびえけせてねべめれげぜ見来着寝出似]",
        "ARU" to "(?:ありませんでした|ありません|ありました|あります|あったら|あった|あって|あれば|あろう|ある|$NEGATIVE|ない|ねえ|ねぇ)",
        "NAI" to "(?:ありませんでした|ありません|$NEGATIVE|ないで|ない|無かった|無い|ねえ|ねぇ)",
        "II" to "(?:よかったら|よかった|良かった|よければ|良ければ|よくない|よくて|よく|よい|良い|いい)",
        "IRU" to "(?:いませんでした|いません|いました|います|いなかった|いなければ|いない|いなく|いたら|いた|いて|いれば|いる|居る|居た)",
        "SURU" to "(?:しませんでした|しません|しましょう|しました|します|しなかった|しない|したら|したい|した|して|すれば|しよう|する)",
        "NARU" to "(?:なりませんでした|なりません|なりました|なります|ならなかった|ならない|なったら|なった|なって|なれば|なりそう|なる)",
        "DEKIRU" to "(?:でき|出来)(?:ませんでした|ません|ました|ます|なかった|ない|なく|たら|た|て|れば|る)",
        "SHIMAU" to "(?:しま|仕舞)(?:いませんでした|いました|います|わない|いそう|ったら|った|って|えば|おう|う)",
    )
}
