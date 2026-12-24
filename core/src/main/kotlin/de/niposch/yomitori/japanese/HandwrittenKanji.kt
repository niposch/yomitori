package de.niposch.yomitori.japanese

import com.leafdigital.kanji.InputStroke
import com.leafdigital.kanji.KanjiInfo
import com.leafdigital.kanji.KanjiList
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.ocr.PaddleOcr.Guess
import de.niposch.yomitori.ocr.Picture
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What a character written by hand may be, from two recognizers that make up for each other:
 *
 * - the text recognition's ([read]: PaddleOcr.character), which reads the strokes drawn as a small
 *   picture. It copes with strokes run together and any stroke order, but doesn't know some of the
 *   rarer kanji (凩, 閊).
 * - kanjirecog (com.leafdigital.kanji), which compares where each stroke starts and ends with
 *   KanjiVG's kanji of as many strokes. It knows the rarer ones.
 *
 * Of 500 drawings by people, the right kanji was in the first five of one or the other for all.
 *
 * [charactersOf] finds kana as well, with [HandwrittenKana] to tell them from kanji.
 */
class HandwrittenKanji(private val read: (Picture) -> List<Guess>) {
    /** A stroke's points, in the order they were written */
    class Stroke(val x: FloatArray, val y: FloatArray)

    /** The kanji [strokes] may be, the likeliest first: the two recognizers' in turns */
    fun of(strokes: List<Stroke>): List<String> {
        val written = strokes.filter { it.x.isNotEmpty() }
        if (written.isEmpty()) return emptyList()
        val seen = WrittenKanji.of(read(picture(written)).map { it.text })
        val compared = WrittenKanji.of(compare(written))
        return (0 until max(seen.size, compared.size)).flatMap { listOfNotNull(seen.getOrNull(it), compared.getOrNull(it)) }.distinct()
    }

    /**
     * The kana or kanji [strokes] may be, the likeliest first, to write a word one at a time:
     * [before] is the character it comes after, if any, and [box] the height of the box it's
     * written in. They tell apart what's written the same: ロ and 口, ー and 一 by the character
     * before, つ and っ by the size. The other one always comes right after.
     */
    fun charactersOf(strokes: List<Stroke>, before: Char? = null, box: Float = 0f): List<String> {
        val written = strokes.filter { it.x.isNotEmpty() }
        if (written.isEmpty()) return emptyList()
        val seen = HashMap<String, Float>()
        for (guess in read(picture(written))) {
            val character = WrittenCharacter.of(guess.text) ?: continue
            seen[character] = max(seen[character] ?: 0f, guess.probability)
        }
        val far = HandwrittenKana.distances(written)
        // Not the kana that neither look nor were written like it: among the likeliest for 猫 otherwise
        val possible = (seen.keys + far.keys).filter { c -> (far[c] ?: 0f) < FAR || (seen[c] ?: 0f) > SEEN }
        val likely = possible.associateWith { c ->
            ln((seen[c] ?: 0f) + UNSEEN) - KANA_WEIGHT * (far[WrittenCharacter.shapeOf(c)] ?: FAR).coerceAtMost(FAR)
        }
        val size = maxOf(written.maxOf { it.x.max() } - written.minOf { it.x.min() }, written.maxOf { it.y.max() } - written.minOf { it.y.min() })
        fun forms(characters: List<String>) = characters.flatMap { WrittenCharacter.forms(it, before, small = size < SMALL * box) }.distinct()
        val ranked = forms(likely.entries.sortedByDescending { it.value }.map { it.key })
        val compared = forms(WrittenKanji.of(compare(written)).mapNotNull { WrittenCharacter.of(it) }).iterator()
        // A kanji of kanjirecog's after every two, for those the text recognition doesn't know
        return ranked.chunked(2).flatMap { it + listOfNotNull(if (compared.hasNext()) compared.next() else null) }.distinct()
    }

    companion object {
        /** The picture's height is the text recognizer's own; twice as wide as high, it read best */
        private const val HEIGHT = 48
        private const val WIDTH = 96
        private const val MARGIN = 0.1f
        private const val PEN = 2.5f

        /** How likely what the text recognition didn't see is still */
        private const val UNSEEN = 1e-3f

        /** From this on, the text recognition alone makes a kana worth offering */
        private const val SEEN = 0.01f

        /**
         * What the distance from a kana counts ([HandwrittenKana]), against the logarithm of the text
         * recognition's probability, and the distance from which on it's no kana: with these, simple
         * kanji (十, 刀) stay before the kana like them (ナ, カ) as well.
         */
        private const val KANA_WEIGHT = 60f
        private const val FAR = 0.2f

        /** Written smaller than this much of the box, a kana is a small one */
        private const val SMALL = 0.45f

        /** KanjiVG's kanji by how their strokes start and end, read once (it takes a moment) */
        private val kanji by lazy { KanjiList(HandwrittenKanji::class.java.getResourceAsStream("written-strokes.xml")!!) }

        /** Make Me a Hanzi's Chinese characters the same way (scripts/make-hanzi.py) */
        private val hanzi by lazy { KanjiList(Language::class.java.getResourceAsStream("hanzi-written.xml")!!) }

        private val list get() = if (ActiveLanguage.current.code == "zh") hanzi else kanji

        /** Reads what's needed ahead of the first kanji */
        fun load() {
            list
            if (ActiveLanguage.current.code != "zh") HandwrittenKana.load()
        }

        internal fun compare(strokes: List<Stroke>): List<String> {
            // kanjirecog takes no coordinates under 0, which a stroke leaving the box has
            val left = strokes.minOf { it.x.min() }
            val top = strokes.minOf { it.y.min() }
            val drawn = KanjiInfo("?")
            for (s in strokes) drawn.addStroke(InputStroke(s.x.first() - left, s.y.first() - top, s.x.last() - left, s.y.last() - top))
            drawn.finish()
            return list.getTopMatches(drawn, KanjiInfo.MatchAlgorithm.SPANS, null).map { it.kanji.kanji }
        }

        /** [strokes] in black on white, in the middle, as big as fits */
        internal fun picture(strokes: List<Stroke>): Picture {
            val left = strokes.minOf { it.x.min() }
            val right = strokes.maxOf { it.x.max() }
            val top = strokes.minOf { it.y.min() }
            val bottom = strokes.maxOf { it.y.max() }
            val scale = HEIGHT * (1 - 2 * MARGIN) / maxOf(right - left, bottom - top, 1f)
            val dx = WIDTH / 2f - (left + right) / 2 * scale
            val dy = HEIGHT / 2f - (top + bottom) / 2 * scale
            val ink = FloatArray(WIDTH * HEIGHT)
            for (s in strokes) for (i in s.x.indices) {
                val from = max(i - 1, 0)
                line(ink, s.x[from] * scale + dx, s.y[from] * scale + dy, s.x[i] * scale + dx, s.y[i] * scale + dy)
            }
            return Picture(WIDTH, HEIGHT, IntArray(ink.size) { i ->
                val grey = ((1 - ink[i]) * 255).roundToInt()
                0xff000000.toInt() or (grey shl 16) or (grey shl 8) or grey
            })
        }

        /** A line with round ends: each pixel as dark as the pen covers it */
        private fun line(ink: FloatArray, x0: Float, y0: Float, x1: Float, y1: Float) {
            val reach = PEN / 2 + 1
            val length = (x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0)
            for (y in (minOf(y0, y1) - reach).toInt().coerceAtLeast(0)..(maxOf(y0, y1) + reach).toInt().coerceAtMost(HEIGHT - 1)) {
                for (x in (minOf(x0, x1) - reach).toInt().coerceAtLeast(0)..(maxOf(x0, x1) + reach).toInt().coerceAtMost(WIDTH - 1)) {
                    val px = x + 0.5f
                    val py = y + 0.5f
                    val along = if (length == 0f) 0f else (((px - x0) * (x1 - x0) + (py - y0) * (y1 - y0)) / length).coerceIn(0f, 1f)
                    val distance = hypot(px - x0 - along * (x1 - x0), py - y0 - along * (y1 - y0))
                    val covered = (PEN / 2 + 0.5f - distance).coerceIn(0f, 1f)
                    if (covered > ink[y * WIDTH + x]) ink[y * WIDTH + x] = covered
                }
            }
        }
    }
}
