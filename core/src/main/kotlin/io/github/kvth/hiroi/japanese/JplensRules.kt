package io.github.kvth.hiroi.japanese

/**
 * A word of a sentence as Sudachi splits it: its [surface] in the text, from [start], its
 * dictionary form ([lemma]), the usual way to write that ([norm]), and its six parts of speech,
 * the last of which is its inflected form ("連用形-促音便").
 */
class Morpheme(val surface: String, val lemma: String, val norm: String, val pos: List<String>, val start: Int) {
    val end get() = start + surface.length
    val form get() = pos.getOrElse(5) { "" }
    val punctuation get() = pos.first() in PUNCTUATION

    private companion object {
        val PUNCTUATION = setOf("補助記号", "記号", "空白")
    }
}

/**
 * The rule language of jplens's grammar rules, ported from its jplens/jlearn/grammar.py
 * (https://github.com/charlie-1206/jplens, Apache-2.0; changed: Kotlin, and only what finding needs).
 * A sequence has an element for each word, with spaces between:
 *
 *     て|で:接続助詞 しまう    て or で, a conjunctive particle, then しまう
 *     :動詞;連用形 すぎる      any verb in its 連用形, then すぎる
 *     か も しれる?           ? at the end: may be left out
 *     ば * ほど               * is any word but punctuation
 *     ~過ぎる:動詞            a compound that ends so (食べ過ぎる); 動詞~直す: after a verb's stem only
 *     =ず:助動詞              =: the text's own form only
 *     よう に !思う|見える     !: the next word is none of these
 *     じゃ:助動詞 $           $: the sentence's end, or punctuation
 *
 * Words match by their surface, dictionary form or usual spelling. An alternative without a part
 * of speech has that of the next one to its right. An element of only a part of speech is what's
 * around a construction, not a part of it.
 */
internal class JplensSequence(sequence: String, private val split: (String) -> List<Morpheme>) {
    private class Alternative(
        val word: String?,
        val pos: String,
        val form: String,
        val any: Boolean = false,
        val suffix: String = "",
        val surfaceOnly: Boolean = false,
        val afterVerb: Boolean = false,
    ) {
        val hasText get() = word != null || suffix.isNotEmpty() || any
    }

    private enum class Kind { WORD, NOT, END }

    private class Element(val alternatives: List<Alternative>, val optional: Boolean, val kind: Kind) {
        val context = kind == Kind.WORD && alternatives.none { it.hasText }
    }

    private val elements = sequence.split(' ').filter { it.isNotEmpty() }.map(::element)

    private fun element(text: String): Element {
        if (text == "$") return Element(emptyList(), false, Kind.END)
        val not = text.startsWith("!") && text.length > 1
        var raw = if (not) text.drop(1) else text
        val optional = raw.endsWith("?") && raw.length > 1
        if (optional) raw = raw.dropLast(1)
        var pos = ""
        var form = ""
        val alternatives = raw.split('|').reversed().map { part ->
            val a = alternative(part)
            if (a.pos.isNotEmpty() || a.form.isNotEmpty()) {
                pos = a.pos
                form = a.form
                a
            } else if (!a.any) {
                Alternative(a.word, pos, form, false, a.suffix, a.surfaceOnly, a.afterVerb)
            } else {
                a
            }
        }
        return Element(alternatives.reversed(), optional, if (not) Kind.NOT else Kind.WORD)
    }

    private fun alternative(text: String): Alternative {
        if (text == "*") return Alternative(null, "", "", any = true)
        val form = text.substringAfter(';', "")
        val rest = text.substringBefore(';')
        val pos = rest.substringAfter(':', "")
        val word = rest.substringBefore(':')
        return when {
            word.startsWith("~") -> Alternative(null, pos, form, suffix = word.drop(1))
            word.startsWith("動詞~") && word.length > 3 -> Alternative(null, pos, form, suffix = word.drop(3), afterVerb = true)
            word.startsWith("=") -> Alternative(word.drop(1), pos, form, surfaceOnly = true)
            else -> Alternative(word.ifEmpty { null }, pos, form)
        }
    }

    private fun matches(a: Alternative, m: Morpheme): Boolean {
        if (a.any) return !m.punctuation
        if (a.suffix.isNotEmpty()) {
            if (!endsWith(a, m)) return false
        } else if (a.word != null && a.word != m.surface && (a.surfaceOnly || a.word != m.lemma && a.word != m.norm)) {
            return false
        }
        return (a.pos.isEmpty() || a.pos in m.pos) && m.form.startsWith(a.form)
    }

    private fun endsWith(a: Alternative, m: Morpheme) = listOf(m.lemma, m.norm).any { word ->
        word.endsWith(a.suffix) && word != a.suffix && (!a.afterVerb || isStem(word.dropLast(a.suffix.length)))
    }

    /** Whether [head] is a verb's 連用形: 読み, 食べ, 見, but not 夕 or 両 */
    private fun isStem(head: String): Boolean = head.last() in STEM_ENDS ||
        split(head).singleOrNull()?.let { it.pos.first() == "動詞" && it.form.startsWith("連用形") } == true

    private fun matches(e: Element, m: Morpheme) = e.alternatives.any { matches(it, m) }

    /** The end of a match of the elements from [e] on at word [at], and [core] with its own words added; null if there's none */
    private fun matchAt(words: List<Morpheme>, e: Int, at: Int, core: List<Int>): Pair<Int, List<Int>>? {
        val element = elements.getOrNull(e) ?: return at to core
        val word = words.getOrNull(at)
        when (element.kind) {
            Kind.END -> return if (word == null || word.punctuation) matchAt(words, e + 1, at, core) else null
            Kind.NOT -> return if (word != null && matches(element, word)) null else matchAt(words, e + 1, at, core)
            Kind.WORD -> {
                if (word != null && matches(element, word)) {
                    matchAt(words, e + 1, at + 1, if (element.context) core else core + at)?.let { return it }
                }
                return if (element.optional) matchAt(words, e + 1, at, core) else null
            }
        }
    }

    /** A match: its words from [first] to before [end], and how many of them are given by their text */
    class Match(val first: Int, val end: Int, val exact: Int)

    fun find(words: List<Morpheme>): List<Match> = words.indices.mapNotNull { start ->
        val (end, core) = matchAt(words, 0, start, emptyList()) ?: return@mapNotNull null
        when {
            end == start -> null
            core.isEmpty() -> Match(start, end, 0)
            else -> Match(core.min(), core.max() + 1, core.size)
        }
    }

    private companion object {
        val STEM_ENDS = "いきぎしじちぢにひびぴみりえけげせぜてでねへべぺめれ".toSet()
    }
}
