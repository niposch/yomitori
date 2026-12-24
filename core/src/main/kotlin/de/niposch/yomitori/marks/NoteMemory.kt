package de.niposch.yomitori.marks

import de.niposch.yomitori.anki.AnkiBackend
import org.json.JSONArray

/**
 * How well a note's word is known, as the sync's searches found it: the [level] of its weakest
 * studied card's FSRS stability (the days until its chance of recall falls to 90%), or its
 * interval [byInterval] when Anki has no FSRS data, and what else the searches found. A note with
 * several cards is as known as its weakest; new cards don't count.
 */
data class NoteMemory(
    /** An index into [LEVEL_DAYS]; null when no studied card has one (all new) */
    val level: Int?,
    val byInterval: Boolean = false,
    /** A card is due now (or overdue) */
    val due: Boolean = false,
    /** A card is in its learning or relearning steps */
    val learning: Boolean = false,
    /** A card's chance of recall now is below [RECALL_LOW], or with [recallVeryLow] below [RECALL_VERY_LOW] */
    val recallLow: Boolean = false,
    val recallVeryLow: Boolean = false,
    /** A card's FSRS difficulty is above [HARD] */
    val hard: Boolean = false,
    /** A card was studied for the first time in the last [RECENT_DAYS] days */
    val recent: Boolean = false,
) {
    fun toJson(): JSONArray = JSONArray().put(level ?: -1).put(
        listOf(byInterval, due, learning, recallLow, recallVeryLow, hard, recent).withIndex().sumOf { (i, on) -> if (on) 1 shl i else 0 },
    )

    /** What a tapped Anki tag says first, in the results */
    fun title(): String = when (Knowledge.of(this)) {
        Knowledge.NEW -> "You haven't studied this word yet"
        Knowledge.LEARNING -> "You're still learning this word"
        Knowledge.KNOWN -> "You know this word"
        Knowledge.WELL_KNOWN -> "You know this word well"
    }

    /** What it says of the word's memory under [title]: how long it lasts */
    fun details(): String {
        val level = level?.let { "Without a review, you'd remember it for ${LEVEL_SPANS[it]}." }
        return level.orEmpty()
    }

    /** What else there is to say of it, in a word or three each */
    fun states(): List<String> = listOfNotNull(
        "Time to review".takeIf { due },
        "Fading".takeIf { recallLow },
        "Hard for you".takeIf { hard },
    )

    companion object {
        /**
         * Where each level starts, in days: under a week, 1–3 weeks, 3 weeks–2 months (Anki's
         * mature from 21 days), 2–6 months, 6 months–1 year, a year or more. Each roughly doubles,
         * as intervals grow, so a review that goes well moves a card about one level up.
         */
        val LEVEL_DAYS = listOf(0, 7, 21, 60, 180, 365)
        private val LEVEL_SPANS = listOf("less than a week", "1 to 3 weeks", "3 weeks to 2 months", "2 to 6 months", "6 months to a year", "a year or more")
        /** Where each level but the first starts, for the scale under them */
        val LEVEL_STARTS = listOf("1 week", "3 weeks", "2 months", "6 months", "1 year")
        const val RECALL_LOW = 0.85
        const val RECALL_VERY_LOW = 0.7
        const val HARD = 0.7
        const val RECENT_DAYS = 30

        fun fromJson(a: JSONArray): NoteMemory {
            val flags = a.getInt(1)
            fun flag(i: Int) = flags and (1 shl i) != 0
            return NoteMemory(a.getInt(0).takeIf { it in LEVEL_DAYS.indices }, flag(0), flag(1), flag(2), flag(3), flag(4), flag(5), flag(6))
        }

        /** The searches for the levels, lowest first: by FSRS stability (prop:s), or by interval, without new cards (whose interval is 0) */
        fun levelSearches(byInterval: Boolean): List<String> = LEVEL_DAYS.indices.map { i ->
            val prop = if (byInterval) "ivl" else "s"
            listOfNotNull(
                "-is:new".takeIf { byInterval },
                LEVEL_DAYS[i].takeIf { it > 0 }?.let { "prop:$prop>=$it" },
                LEVEL_DAYS.getOrNull(i + 1)?.let { "prop:$prop<$it" },
            ).joinToString(" ")
        }

        /**
         * The memory of the notes [ids] (those under [base], the marks' base filter), by note: a
         * search per level, the lowest a note is found in counting, then is:due, is:learn, those first studied lately and, with
         * FSRS, recall and difficulty. About 12 searches over the deck, however many notes; 15
         * without FSRS data (the stability searches find nothing, or Anki doesn't know them), which
         * skips recall and difficulty. A failing search counts as finding nothing. Notes nothing
         * was found for (new ones) are left out.
         */
        fun search(client: AnkiBackend, base: String, ids: Set<Long>): Map<Long, NoteMemory> {
            if (ids.isEmpty()) return emptyMap()
            fun find(search: String): Set<Long> =
                runCatching { client.findNotes(MarkSettings.ruleQuery(base, search)!!) }.getOrDefault(emptyList()).filterTo(HashSet()) { it in ids }
            fun levels(byInterval: Boolean): Map<Long, Int> {
                val out = HashMap<Long, Int>()
                levelSearches(byInterval).forEachIndexed { level, search -> for (id in find(search)) out.putIfAbsent(id, level) }
                return out
            }
            var byInterval = false
            var levels = levels(false)
            if (levels.isEmpty()) {
                byInterval = true
                levels = levels(true)
            }
            val due = find("is:due")
            val learning = find("is:learn")
            val recent = find("introduced:$RECENT_DAYS")
            val recallLow = if (byInterval) emptySet() else find("prop:r<$RECALL_LOW")
            val recallVeryLow = if (byInterval || recallLow.isEmpty()) emptySet() else find("prop:r<$RECALL_VERY_LOW")
            val hard = if (byInterval) emptySet() else find("prop:d>$HARD")
            val out = HashMap<Long, NoteMemory>()
            for (id in ids) {
                val memory = NoteMemory(levels[id], byInterval, id in due, id in learning, id in recallLow, id in recallVeryLow, id in hard, id in recent)
                if (memory.level != null || memory.due || memory.learning) out[id] = memory
            }
            return out
        }
    }
}
