package de.niposch.yomitori.ocr

import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.LanguageGuess
import de.niposch.yomitori.language.Script
import java.util.concurrent.ExecutorService

/**
 * Reads a picture whose language isn't known: some of its lines with the recognizer of every
 * language learned ([readers]), and all of it with the one surest of them: Korean read by the
 * recognizer for Japanese is a few signs it's not sure of.
 */
class AnyScript(private val readers: Map<Language, PaddleOcr>, private val workers: ExecutorService? = null) {
    /** The [language] a picture is in, its [lines] and which language's reader [read] them */
    class Result(val language: Language, val lines: List<OcrLine>, val read: Language)

    /** What a reader made of the sample: how sure it was of it, and its text */
    internal class Sample(val language: Language, val sureness: Float, val text: String)

    /** [usual]: the language if the picture doesn't say */
    fun read(picture: Picture, lines: PaddleOcr.Lines, usual: Language): Result {
        // Languages with one recognizer are read once
        val readings = readers.entries.sortedByDescending { it.key == usual }.distinctBy { it.value }.map { it.key to it.value.Reading(picture, lines) }
        if (readings.size > 1) readings.flatMap { (_, reading) -> reading.sampled.map { reading to it } }.inOrder(workers) { (reading, i) -> reading.line(i) }
        val samples = if (readings.size > 1) samples(readings) else emptyList()
        val script = choose(samples, usual)
        val (reader, reading) = readings.first { readers[it.first] === readers[script] }
        val read = reading.finish()
        return Result(LanguageGuess.inPicture(read.joinToString("\n") { it.text }, readers.keys.toList(), usual, script), read, reader)
    }

    private fun samples(readings: List<Pair<Language, PaddleOcr.Reading>>) = readings.map { (language, reading) -> sample(language, reading) }

    private fun sample(language: Language, reading: PaddleOcr.Reading): Sample {
        var sum = 0f
        var all = 0f
        val text = StringBuilder()
        for (i in reading.sampled) {
            val length = reading.length(i)
            val line = reading.line(i)
            all += length
            val characters = line?.text?.count { !it.isWhitespace() } ?: 0
            if (line == null || characters == 0) continue
            // A letter or two of a whole line it may be sure of, but didn't read the line
            sum += length * line.confidence * (characters / (length * FEW)).coerceAtMost(1f)
            if (line.confidence >= SURE) text.append(line.text).append('\n')
        }
        return Sample(language, if (all > 0) sum / all else 0f, text.toString())
    }

    /** The language whose reader reads the picture, from what each made of the sample */
    internal fun choose(samples: List<Sample>, usual: Language): Language {
        // All read Latin letters too, and take Cyrillic ones for them: a recognizer for another script
        // counts only where it reads that script
        val best = samples.filter { it.language.script == Script.LATIN || LanguageGuess.isIn(it.text, it.language) }
            .maxByOrNull { it.sureness + if (it.language == usual) STAY else 0f } ?: return usual
        return LanguageGuess.inPicture(best.text, readers.keys.toList(), best.language)
    }

    private companion object {
        const val STAY = 0.01f
        const val SURE = 0.5f

        /** A line has at least so many characters for its thickness */
        const val FEW = 0.4f
    }
}
