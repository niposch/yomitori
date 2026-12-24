package de.niposch.yomitori.dictionary

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.Normalizer

/**
 * The words of a dictionary's definitions, for finding its terms by meaning: "eat" finds
 * 食べる in an English dictionary, "essen" in a German one. Languages aren't told apart: every
 * word of the definitions is lowercased and stripped of accents (für → fur, Straße → strasse),
 * the same for what's searched for.
 */
object Meanings {
    /** Structured content's lists of glosses: Jitendex's and JMdict's "glossary", Wiktionary's "glosses" */
    private val GLOSS_LISTS = setOf("glossary", "glosses")

    /** The one of them whose items are senses rather than one sense's glosses */
    private const val SENSE_LIST = "glosses"

    /** What's around the glosses in structured content, which isn't searched: examples, notes, forms, links… */
    private val ASIDES = listOf("example", "note", "attribution", "backlink", "forms", "ref", "info", "Etymology", "Grammar", "preamble", "synonym")

    /** Longer words are links and such */
    private const val LONGEST_WORD = 40

    /**
     * The glosses of [glossary] (a term bank row's JSON array), in their order: in structured
     * content the items of its gloss lists if it has any, else each line of its text; each line of
     * a text definition.
     */
    fun glosses(glossary: String): List<String> {
        val items = try {
            JSONArray(glossary)
        } catch (e: JSONException) {
            return emptyList()
        }
        val out = ArrayList<String>()
        for (i in 0 until items.length()) {
            when (val item = items.get(i)) {
                is String -> lines(item, out)
                is JSONObject -> when (item.optString("type")) {
                    "text" -> lines(item.optString("text"), out)
                    "structured-content" -> {
                        val before = out.size
                        listed(item.opt("content"), out)
                        if (out.size == before) lines(StringBuilder().also { text(item.opt("content"), it) }.toString(), out)
                    }
                }
                // [term, [rules]]: an inflection of another term, nothing to search
            }
        }
        return out
    }

    /**
     * The senses of [glossary], a line each: its glosses one after another ("to depend on; to
     * need"). A text on several lines, as a Japanese dictionary's, stays one with its lines.
     */
    fun senses(glossary: String): List<String> {
        val items = try {
            JSONArray(glossary)
        } catch (e: JSONException) {
            return emptyList()
        }
        val out = ArrayList<String>()
        // Plain glosses beside each other are one sense's
        val plain = ArrayList<String>()
        for (i in 0 until items.length()) {
            when (val item = items.get(i)) {
                is String -> plain += item.trim()
                is JSONObject -> when (item.optString("type")) {
                    "text" -> plain += item.optString("text").trim()
                    "structured-content" -> {
                        val before = out.size
                        listedSenses(item.opt("content"), out)
                        if (out.size == before) {
                            val lines = ArrayList<String>().also { lines(StringBuilder().also { text(item.opt("content"), it) }.toString(), it) }
                            if (lines.isNotEmpty()) out += lines.joinToString("\n")
                        }
                    }
                }
            }
        }
        plain.removeAll { it.isEmpty() }
        if (plain.any { '\n' in it }) out.addAll(0, plain) else if (plain.isNotEmpty()) out.add(0, plain.joinToString("; "))
        return out
    }

    private val HEADWORD = Regex("^【[^】\n]*】\n")

    /** The first of [senses] that's a meaning: CC-CEDICT begins 都 with "surname Du" and 个 with "used in 自个儿" */
    fun usual(senses: List<String>): String? = senses.firstOrNull { sense -> NO_MEANING.none { sense.replace(HEADWORD, "").startsWith(it) } } ?: senses.firstOrNull()

    private val NO_MEANING = listOf("surname ", "used in ", "variant of ", "old variant of ")

    /** The start of [sense] that fits on a line, whole glosses if it can be: "to depend on; to need" */
    fun brief(sense: String, longest: Int = 60): String {
        // CC-CEDICT's start with the word itself, on a line of its own: 【醫生・医生】
        val glosses = sense.replace(HEADWORD, "").substringBefore('\n').split("; ")
        var out = glosses.first()
        for (gloss in glosses.drop(1).take(2)) if (out.length + 2 + gloss.length <= longest) out += "; $gloss" else break
        return if (out.length <= longest) out else out.take(longest - 1).trimEnd() + "…"
    }

    /** Adds a line for each gloss list under [node], or for each item of a list of senses ([SENSE_LIST]) */
    private fun listedSenses(node: Any?, out: MutableList<String>) {
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) listedSenses(node.get(i), out)
            is JSONObject -> {
                val content = node.optJSONObject("data")?.optString("content")
                if (content in GLOSS_LISTS) {
                    val glosses = ArrayList<String>().also { listed(node, it) }
                    if (content == SENSE_LIST) out += glosses else if (glosses.isNotEmpty()) out += glosses.joinToString("; ")
                } else if (!aside(node)) {
                    listedSenses(node.opt("content"), out)
                }
            }
        }
    }

    /** An example sentence of a definition, as structured content, and its [translation]'s text ("" without one) */
    class Example(val sentence: Any, val translation: String)

    /** The first example sentence in [glossary], where Jitendex and JMdict mark them; null without one */
    fun example(glossary: String): Example? {
        if ("example-sentence-a" !in glossary) return null
        fun find(node: Any?, content: String): JSONObject? = when (node) {
            is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { find(node.get(it), content) }
            is JSONObject -> if (node.optJSONObject("data")?.optString("content") == content) node else find(node.opt("content"), content)
            else -> null
        }
        val items = try {
            JSONArray(glossary)
        } catch (e: JSONException) {
            return null
        }
        val example = find(items, "example-sentence") ?: return null
        val sentence = find(example.opt("content"), "example-sentence-a")?.opt("content") ?: return null
        val translation = StringBuilder().also { text(find(example.opt("content"), "example-sentence-b")?.opt("content"), it) }
        return Example(sentence, translation.toString().trim())
    }

    private fun lines(text: String, out: MutableList<String>) {
        for (line in text.split('\n')) if (line.isNotBlank()) out += line.trim()
    }

    private fun aside(node: JSONObject): Boolean {
        val content = node.optJSONObject("data")?.optString("content").orEmpty()
        return ASIDES.any { it in content }
    }

    /** Adds the items of the gloss lists under [node], each one gloss */
    private fun listed(node: Any?, out: MutableList<String>) {
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) listed(node.get(i), out)
            is JSONObject -> {
                if (node.optJSONObject("data")?.optString("content") in GLOSS_LISTS) {
                    val items = node.opt("content")
                    for (item in if (items is JSONArray) List(items.length()) { items.get(it) } else listOf(items)) {
                        val gloss = StringBuilder().also { text(item, it) }.toString().replace(SPACES, " ").trim()
                        if (gloss.isNotEmpty()) out += gloss
                    }
                } else if (!aside(node)) {
                    listed(node.opt("content"), out)
                }
            }
        }
    }

    /** The text under [node], without ruby readings, images and asides; block elements on lines of their own */
    private fun text(node: Any?, out: StringBuilder) {
        when (node) {
            is String -> out.append(node)
            is JSONArray -> for (i in 0 until node.length()) text(node.get(i), out)
            is JSONObject -> {
                val tag = node.optString("tag")
                if (tag == "rt" || tag == "rp" || tag == "img" || aside(node)) return
                if (node.optJSONObject("data")?.optString("content") == "tag") return label(node, out)
                if (tag == "br") out.append('\n')
                val block = tag in BLOCKS
                if (block) out.append('\n')
                text(node.opt("content"), out)
                if (block) out.append('\n') else if (tag == "td" || tag == "th") out.append(' ')
            }
        }
    }

    /** Wiktionary's label of a sense in full, "(Spain, colloquial) " for its flag and "col"; not the part of speech, which the word has */
    private fun label(node: JSONObject, out: StringBuilder) {
        if (node.optJSONObject("data")?.optString("category") == "partOfSpeech") return
        val label = node.optString("title").ifEmpty { node.opt("content") as? String ?: return }
        if (out.endsWith(") ")) out.setLength(out.length - 2) else out.append('(')
        if (!out.endsWith("(")) out.append(", ")
        out.append(label).append(") ")
    }

    private val SPACES = Regex("\\s+")

    private val BLOCKS = setOf("div", "p", "ul", "ol", "li", "table", "tr", "details", "summary")

    /**
     * The words of [text] as they're searched: lowercase, without accents (ß as ss), runs of
     * Latin letters and digits; anything else (Japanese, punctuation) separates them. ASCII is
     * taken as it is and Japanese skipped without looking further: definitions are long and many.
     */
    fun words(text: String): List<String> {
        val out = ArrayList<String>()
        val word = StringBuilder()
        fun end() {
            if (word.isNotEmpty() && word.length <= LONGEST_WORD) out += word.toString()
            word.setLength(0)
        }
        for (c in text) {
            when {
                c in 'a'..'z' || c in '0'..'9' -> word.append(c)
                c in 'A'..'Z' -> word.append(c + ('a' - 'A'))
                c < '\u0080' -> end()
                // CJK, kana and the rest up to the full-width forms, surrogates (𠮟): never Latin
                c >= '\u2E80' && c < '\uFF00' -> end()
                else -> if (!fold(c, word)) end()
            }
        }
        end()
        return out
    }

    /** Each character's [folded] form, once worked out ("" if it's no part of a word), by code */
    private val FOLDED = arrayOfNulls<String>(0x10000)

    /** Adds what's left of [c] without its accents, lowercase, to [word]; false if it's no Latin letter or digit */
    private fun fold(c: Char, word: StringBuilder): Boolean {
        val folded = FOLDED[c.code] ?: folded(c).also { FOLDED[c.code] = it }
        word.append(folded)
        return folded.isNotEmpty()
    }

    /** [c] without its accents, lowercase (ß as ss); "" if it's no Latin letter or digit */
    private fun folded(c: Char): String {
        val out = StringBuilder()
        for (d in Normalizer.normalize(c.toString(), Normalizer.Form.NFKD)) {
            val lower = d.lowercaseChar()
            when {
                Character.getType(d) == Character.NON_SPACING_MARK.toInt() -> {}
                lower == 'ß' -> out.append("ss")
                lower in 'a'..'z' || lower in '0'..'9' -> out.append(lower)
                lower.isLetter() && Character.UnicodeScript.of(lower.code) == Character.UnicodeScript.LATIN -> out.append(lower)
                else -> return out.toString()
            }
        }
        return out.toString()
    }

    /**
     * Whether a dictionary's definitions are in a language of Latin letters, as its index.json
     * says ([targetLanguage]) or, if it doesn't, as at least half of the letters of the glosses of
     * [sample] (some of its glossaries) are: English, German… not Japanese.
     */
    fun inLatinLetters(targetLanguage: String?, sample: List<String>): Boolean {
        if (!targetLanguage.isNullOrEmpty()) return targetLanguage.lowercase().substringBefore('-') !in CJK
        var latin = 0L
        var other = 0L
        for (glossary in sample) {
            for (gloss in glosses(glossary)) {
                for (c in gloss) {
                    if (!c.isLetter()) continue
                    if (Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN) latin++ else other++
                }
            }
        }
        return latin > 0 && latin >= other
    }

    private val CJK = setOf("ja", "jpn", "zh", "zho", "chi", "ko", "kor")
}
