package de.niposch.yomitori.marks

import org.junit.Assert.assertEquals
import org.junit.Test

class KnownBreakdownTest {
    private fun notes(vararg ids: Long) = ids.map { RuleNote("mature", it) }

    @Test
    fun countsAWordOnceByItsBestKnownNote() {
        val memory = mapOf(1L to NoteMemory(0, due = true), 2L to NoteMemory(3), 3L to NoteMemory(5, hard = true), 4L to NoteMemory(1, recent = true))
        val breakdown = KnownBreakdown.of(linkedMapOf("人" to notes(1, 2), "猫" to notes(3), "犬" to notes(4), "鳥" to notes(9)), memory)
        assertEquals(listOf("猫", "人", "犬", "鳥"), breakdown.words.map { it.word })
        assertEquals(listOf(1, 1, 1, 1), Knowledge.entries.map(breakdown::count))
        assertEquals(2, breakdown.known)
        // The note that counts isn't due
        assertEquals(emptyList<String>(), breakdown.due.map { it.word })
        assertEquals(listOf("猫"), breakdown.hard.map { it.word })
        assertEquals(listOf("犬"), breakdown.recent.map { it.word })
    }

    @Test
    fun theLevelsTwoByTwo() {
        assertEquals(
            listOf(Knowledge.LEARNING, Knowledge.LEARNING, Knowledge.KNOWN, Knowledge.KNOWN, Knowledge.WELL_KNOWN, Knowledge.WELL_KNOWN),
            NoteMemory.LEVEL_DAYS.indices.map { Knowledge.of(NoteMemory(it)) },
        )
        assertEquals(Knowledge.NEW, Knowledge.of(null))
        assertEquals("being relearned", Knowledge.LEARNING, Knowledge.of(NoteMemory(4, learning = true)))
    }
}
