package de.niposch.yomitori.anki

/**
 * What a note type's cards will look like, before there is one: its templates filled as Anki fills
 * them, with a word everyone learning the language knows. Without scripts, so a note type that
 * builds its cards with them shows only what's there without.
 */
object CardPreview {
    /** A note type's first card */
    class Template(val front: String, val back: String, val css: String)

    /** A word to show cards with; [sentence] has it between two | */
    class Sample(val language: String, val word: String, val reading: String, val furigana: String, val meaning: String, val sentence: String, val translation: String)

    private val SAMPLES = listOf(
        Sample("ja", "食べる", "たべる", "食[た]べる", "to eat", "毎日ご飯を|食べる|。", "I eat rice every day."),
        Sample("de", "lesen", "", "lesen", "to read", "Ich |lese| jeden Abend.", "I read every evening."),
        Sample("es", "comer", "", "comer", "to eat", "Vamos a |comer| juntos.", "Let's eat together."),
        Sample("fr", "manger", "", "manger", "to eat", "On va |manger| ensemble.", "We're going to eat together."),
        Sample("ko", "먹다", "", "먹다", "to eat", "저는 매일 밥을 |먹어요|.", "I eat rice every day."),
        Sample("zh", "吃", "chī", "吃", "to eat", "我每天|吃|米饭。", "I eat rice every day."),
        Sample("en", "read", "", "read", "to look at and understand writing", "I |read| every evening.", ""),
    )

    fun sample(language: String): Sample = SAMPLES.firstOrNull { it.language == language } ?: SAMPLES.first()

    /** [fields] (names to values with markers) filled with [sample]; what it has nothing for is empty, as on a card */
    fun fill(fields: Map<String, String>, sample: Sample): Map<String, String> {
        val (before, body, after) = sample.sentence.split('|')
        fun value(marker: String): String = when {
            marker == "expression" -> sample.word
            marker == "reading" -> sample.reading
            marker == "furigana-plain" -> sample.furigana
            marker == "furigana" -> ExampleSentences.rubyHtml(sample.furigana)
            marker == "cloze-prefix" -> before
            marker == "cloze-body" -> body
            marker == "cloze-suffix" -> after
            marker == "sentence" || marker.startsWith("sentence-furigana") -> before + body + after
            marker == "sentence-translation" -> sample.translation
            marker == "audio" || marker == "sentence-audio" -> "[sound:]"
            // The marked ones are empty as long as nothing is marked
            marker == ShortMeaning.MARKER || marker.startsWith("glossary") || marker.startsWith("single-glossary") -> sample.meaning
            else -> ""
        }
        return fields.mapValues { (_, template) -> AnkiMarkers.MARKER.replace(template) { value(it.groupValues[1]) } }
    }

    /** The front of [template] and under a line what its back adds, as a page; [night] as AnkiDroid's dark theme */
    fun page(template: Template, fields: Map<String, String>, night: Boolean): String {
        val front = render(template.front, fields)
        // Most backs begin with the front again, which is above already
        val back = render(template.back.replace(FRONT_SIDE, ""), fields).replaceFirst(LEADING_LINE, "")
        val classes = if (night) "card card1 nightMode night_mode" else "card card1"
        // Below the note type's own styles, so its card is all there is of the page, however long
        return "<!DOCTYPE html><html class=\"mobile android${if (night) " night-mode" else ""}\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">" +
            "<style>.card { font-family: sans-serif; font-size: 20px; text-align: center; color: black; background-color: white; } .nightMode.card { color: white; background-color: #303030; }\n" +
            "${template.css}\nbody { margin: 0; padding: 12px; } .preview-line { border: 0; border-top: 2px dashed; opacity: 0.25; margin: 18px 0; } .preview-sound { font-size: 15px; opacity: 0.6; }</style></head>" +
            "<body class=\"$classes\">$front<hr class=\"preview-line\">$back</body></html>"
    }

    /** [template] as Anki fills it: {{Field}}, {{#Field}}…{{/Field}}, {{^Field}}…{{/Field}} and the filters for furigana */
    fun render(template: String, fields: Map<String, String>): String {
        var out = template.replace(COMMENT, "")
        // From the inside out: a condition with none in it, until there are no more
        while (true) {
            val next = CONDITION.replace(out) { m ->
                val shown = fields[m.groupValues[2].trim()].isNullOrBlank() == (m.groupValues[1] == "^")
                if (shown) m.groupValues[3] else ""
            }
            if (next == out) break
            out = next
        }
        return FIELD.replace(out) { m ->
            val parts = m.groupValues[1].split(':').map { it.trim() }
            val value = fields[parts.last()].orEmpty()
            when {
                "furigana" in parts.dropLast(1) -> ExampleSentences.rubyHtml(value)
                "kana" in parts.dropLast(1) -> value.replace(READING, "$2")
                "kanji" in parts.dropLast(1) -> value.replace(READING, "$1")
                "type" in parts.dropLast(1) -> ""
                else -> value
            }
        }.replace(SOUND, "<span class=\"preview-sound\">▶</span>")
    }

    private val FRONT_SIDE = Regex("\\{\\{\\s*FrontSide\\s*\\}\\}")
    private val LEADING_LINE = Regex("^\\s*<hr[^>]*>")
    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val CONDITION = Regex("\\{\\{([#^])([^{}]+)\\}\\}((?:(?!\\{\\{[#^]).)*?)\\{\\{/\\2\\}\\}", RegexOption.DOT_MATCHES_ALL)
    private val FIELD = Regex("\\{\\{([^{}#^/][^{}]*)\\}\\}")
    private val READING = Regex(" ?([^ >]+?)\\[(.+?)]")
    private val SOUND = Regex("\\[sound:[^\\]]*]")
}
