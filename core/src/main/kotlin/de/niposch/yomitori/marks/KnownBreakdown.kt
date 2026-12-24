package de.niposch.yomitori.marks

/** How well a word is known by its cards in Anki, in words a learner has for it; the levels ([NoteMemory.LEVEL_DAYS]) two by two */
enum class Knowledge {
    /** No card studied yet */
    NEW,

    /** Forgotten within three weeks without a review, or in (re)learning steps */
    LEARNING,

    /** Remembered for three weeks to six months */
    KNOWN,

    /** Remembered for more than six months */
    WELL_KNOWN;

    companion object {
        fun of(memory: NoteMemory?): Knowledge = when {
            memory == null -> NEW
            memory.learning || memory.level == null || memory.level < 2 -> LEARNING
            memory.level < 4 -> KNOWN
            else -> WELL_KNOWN
        }
    }
}

/** The words of the notes in Anki by how well they're known, for the Anki page and its lists */
class KnownBreakdown(
    /** Best known first, alike ones as Anki had them: the order cards were added in */
    val words: List<Word>,
) {
    /** A word with the memory of its best known note; null for one not studied yet */
    data class Word(val word: String, val memory: NoteMemory?) {
        val knowledge get() = Knowledge.of(memory)
    }

    val known get() = count(Knowledge.KNOWN) + count(Knowledge.WELL_KNOWN)
    val due = words.filter { it.memory?.due == true }
    val hard = words.filter { it.memory?.hard == true }
    val recent = words.filter { it.memory?.recent == true }

    fun of(knowledge: Knowledge) = words.filter { it.knowledge == knowledge }

    fun count(knowledge: Knowledge) = words.count { it.knowledge == knowledge }

    companion object {
        /** [dict]: the words in the notes' fields, without other spellings a script adds, so each counts once */
        fun of(dict: Map<String, List<RuleNote>>, memory: Map<Long, NoteMemory>): KnownBreakdown {
            val order = compareBy<NoteMemory?>({ Knowledge.of(it) }, { it?.level ?: -1 })
            val words = dict.map { (word, notes) -> Word(word, notes.map { memory[it.noteId] }.maxWithOrNull(order)) }
            return KnownBreakdown(words.sortedWith { a, b -> order.compare(b.memory, a.memory) })
        }
    }
}
