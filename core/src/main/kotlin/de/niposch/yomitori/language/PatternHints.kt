package de.niposch.yomitori.language

import de.niposch.yomitori.japanese.Grammar
import org.json.JSONArray

/**
 * Finds Chinese constructions (如果……就……, 对 N 感兴趣) in a sentence, as Grammar.Finder does
 * Japanese ones, but by their characters alone. What they are and what's said of each is Chinese
 * Zero to Hero's, made into expressions by scripts/make-chinese-grammar.py.
 */
object PatternHints : Grammar.Hints() {
    private val rules: List<Pair<Grammar.Point, Regex>> by lazy { read("zh-grammar.json", "zh") }

    /** Easiest first */
    val points: List<Grammar.Point> by lazy { rules.map { it.first } }

    override fun find(sentence: String): List<Grammar.Found> {
        val hits = rules.flatMap { (point, pattern) -> pattern.findAll(sentence).map { Grammar.Found(point, it.range.first, it.range.last + 1) } }
        return hits.filter { hit -> hits.none { it !== hit && covers(it, hit) } }.sortedWith(compareBy({ it.start }, { -it.end }))
    }

    /** Of two at the same characters the harder one stays: it says more of what they are */
    private fun covers(other: Grammar.Found, hit: Grammar.Found): Boolean {
        if (other.start > hit.start || other.end < hit.end) return false
        if (other.start != hit.start || other.end != hit.end) return true
        val level = hit.point.level ?: 0
        val otherLevel = other.point.level ?: 0
        return otherLevel > level || otherLevel == level && other.point.id < hit.point.id
    }

    /** The constructions of [file], each with what finds it */
    internal fun read(file: String, language: String): List<Pair<Grammar.Point, Regex>> {
        val all = JSONArray(PatternHints::class.java.getResourceAsStream(file)!!.bufferedReader().use { it.readText() })
        return (0 until all.length()).map { i ->
            val one = all.getJSONObject(i)
            Grammar.Point(
                one.getString("id"), one.getString("name"), if (one.has("level")) one.getInt("level") else null, one.getString("meaning"), "",
                one.getString("example"), one.getString("translation"), emptyList(), emptyList(), language,
            ) to Regex(one.optString("find"))
        }
    }
}
