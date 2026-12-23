package de.niposch.yomitori.japanese

import de.niposch.yomitori.japanese.HandwrittenKanji.Stroke
import kotlin.math.abs
import kotlin.math.hypot

/**
 * How far strokes written by hand are from each kana as it's written (kana-strokes.txt, a resource
 * next to this class, from KanjiVG). The text recognition alone takes many kana for a kanji
 * (む for も, え for 元); it's the way the pen went that tells them apart. The pen's whole way is
 * compared, also between the strokes, so strokes run together are no trouble.
 */
internal object HandwrittenKana {
    /** Each step along the pen's way: where it is, and which way it's going */
    private class Way(val x: FloatArray, val y: FloatArray, val dx: FloatArray, val dy: FloatArray)

    private class Kana(val kana: String, val strokes: Int, val way: Way)

    private const val STEPS = 48

    /** How many steps one may be ahead of the other */
    private const val AHEAD = 4

    /** What going another way counts, and each stroke more or less */
    private const val TURNED = 0.12f
    private const val STROKE = 0.02f

    private val all: List<Kana> by lazy {
        HandwrittenKana::class.java.getResourceAsStream("kana-strokes.txt")!!.bufferedReader().useLines { lines ->
            lines.filter { !it.startsWith("#") && '\t' in it }.map { line ->
                val (kana, drawn) = line.split('\t')
                val strokes = drawn.split('|').map { stroke ->
                    val points = stroke.split(' ').map { it.split(',') }
                    Stroke(FloatArray(points.size) { points[it][0].toFloat() }, FloatArray(points.size) { points[it][1].toFloat() })
                }
                Kana(kana, strokes.size, way(strokes))
            }.toList()
        }
    }

    /** Reads the kana ahead of the first one written */
    fun load() {
        all
    }

    /** Each kana, big, with its distance from [strokes]: under 0.1 for one written neatly */
    fun distances(strokes: List<Stroke>): Map<String, Float> {
        val written = way(strokes)
        return all.associate { it.kana to distance(written, it.way) + STROKE * abs(it.strokes - strokes.size) }
    }

    /** The pen's way in [STEPS] steps as long as each other, in the middle of a box of 1 as big as fits */
    private fun way(strokes: List<Stroke>): Way {
        val x = strokes.flatMap { it.x.asList() }.toFloatArray()
        val y = strokes.flatMap { it.y.asList() }.toFloatArray()
        val size = maxOf(x.max() - x.min(), y.max() - y.min(), 1f)
        val midX = (x.max() + x.min()) / 2
        val midY = (y.max() + y.min()) / 2
        val along = FloatArray(x.size)
        for (i in 1 until x.size) along[i] = along[i - 1] + hypot(x[i] - x[i - 1], y[i] - y[i - 1])
        val wayX = FloatArray(STEPS)
        val wayY = FloatArray(STEPS)
        var i = 0
        for (step in 0 until STEPS) {
            val to = along.last() * step / (STEPS - 1)
            while (i < x.size - 2 && along[i + 1] < to) i++
            val next = minOf(i + 1, x.size - 1)
            val length = along[next] - along[i]
            val part = if (length == 0f) 0f else ((to - along[i]) / length).coerceIn(0f, 1f)
            wayX[step] = (x[i] + (x[next] - x[i]) * part - midX) / size
            wayY[step] = (y[i] + (y[next] - y[i]) * part - midY) / size
        }
        val dx = FloatArray(STEPS)
        val dy = FloatArray(STEPS)
        for (step in 0 until STEPS) {
            val a = maxOf(step - 1, 0)
            val b = minOf(step + 1, STEPS - 1)
            val length = hypot(wayX[b] - wayX[a], wayY[b] - wayY[a])
            if (length == 0f) continue
            dx[step] = (wayX[b] - wayX[a]) / length
            dy[step] = (wayY[b] - wayY[a]) / length
        }
        return Way(wayX, wayY, dx, dy)
    }

    /** How far apart the two are at each step on average, with either [AHEAD] steps ahead at most (dynamic time warping) */
    private fun distance(a: Way, b: Way): Float {
        val offsets = 2 * AHEAD + 1
        var costs = FloatArray(offsets) { if (it == AHEAD) 0f else Float.POSITIVE_INFINITY }
        for (i in 0 until STEPS) {
            val now = FloatArray(offsets) { Float.POSITIVE_INFINITY }
            for (k in 0 until offsets) {
                val j = i + k - AHEAD
                if (j !in 0 until STEPS) continue
                var before = costs[k]
                if (i > 0 && k + 1 < offsets) before = minOf(before, costs[k + 1])
                if (k > 0) before = minOf(before, now[k - 1])
                now[k] = before + hypot(a.x[i] - b.x[j], a.y[i] - b.y[j]) + TURNED * (1 - a.dx[i] * b.dx[j] - a.dy[i] * b.dy[j])
            }
            costs = now
        }
        return costs[AHEAD] / STEPS
    }
}
