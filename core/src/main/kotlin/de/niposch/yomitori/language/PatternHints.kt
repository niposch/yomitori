package de.niposch.yomitori.language

import de.niposch.yomitori.japanese.Grammar

/**
 * Finds Chinese constructions (如果……就……, 对 N 感兴趣) in a sentence, as Grammar.Finder does
 * Japanese ones, but by their characters alone. What they are and what's said of each is Chinese
 * Zero to Hero's, with the expressions that find them (grammar/zh.md, [GrammarFiles]).
 */
object PatternHints : Grammar.Hints() {
    private val rules = GrammarFiles.Made("zh") { entries -> entries.map { Grammar.point(it, "zh") to it.find.map(::Regex) } }

    /** Easiest first */
    val points: List<Grammar.Point> get() = rules.get().map { it.first }

    override fun find(sentence: String): List<Grammar.Found> {
        val hits = rules.get().flatMap { (point, patterns) -> patterns.flatMap { it.findAll(sentence) }.map { Grammar.Found(point, it.range.first, it.range.last + 1) } }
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
}
