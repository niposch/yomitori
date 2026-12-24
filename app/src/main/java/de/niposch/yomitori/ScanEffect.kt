package de.niposch.yomitori

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.util.Random
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the screen does as the overlay opens, inside [ScanFrame]'s glow: dots like a manga's
 * screentone, in the glow's colours. There are several to try out for now, chosen on the Scanner
 * page; one is to stay.
 */
enum class ScanEffect(val label: Int) {
    CLOUDS(R.string.scan_effect_clouds),
    MIST(R.string.scan_effect_mist),
    BREATH(R.string.scan_effect_breath),
    SPARKLE(R.string.scan_effect_sparkle),
    EVEN(R.string.scan_effect_even);

    companion object {
        private const val PREFS = "scan_effect"
        private const val KEY = "effect"

        /** The one chosen, for every profile */
        fun chosen(context: Context): ScanEffect {
            val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            return entries.firstOrNull { it.name == name } ?: CLOUDS
        }

        fun choose(context: Context, effect: ScanEffect) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, effect.name).apply()
    }
}

/** A texture over the whole screen, [draw]n as strongly as said: 0 is not at all, 1 is all of it */
abstract class ScanTexture {
    /** How strong it stays while OCR still reads */
    abstract val trace: Float

    /** How much longer than usual it takes to come and go */
    abstract val pace: Float

    /** Whether it moves by itself, as [draw]'s seconds go by, and not only as it comes and goes */
    abstract val moves: Boolean

    /** The screen is this big now */
    abstract fun size(w: Float, h: Float)
    abstract fun draw(canvas: Canvas, strength: Float, seconds: Float)
}

/**
 * Dots only where a cloud of noise is thick enough, bigger the thicker it is. The clouds grow and
 * shrink with the effect, and drift and change shape meanwhile; they're others at every scan.
 */
class CloudsTexture(private val dp: Float, private val from: Int, private val to: Int, private val effect: ScanEffect) : ScanTexture() {
    override val trace = 0.55f
    override val pace = if (effect == ScanEffect.BREATH) 2f else 1.5f // time for two breaths
    override val moves = true

    private val random = Random()
    private val noise = Noise(random)
    private var width = 0f
    private var height = 0f
    private val fine = effect == ScanEffect.SPARKLE

    // For each dot: where it is, how far from the edge (0) to the middle (1), and a number of its own
    private var xs = FloatArray(0)
    private var ys = FloatArray(0)
    private var depths = FloatArray(0)
    private var own = FloatArray(0)
    private var cell = 0f

    /** The dots by size, as x, y, x, y…, to draw each size at once */
    private var bySize = emptyArray<FloatArray>()
    private val counts = IntArray(SIZES)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun size(w: Float, h: Float) {
        // The same dots as before, not others in the middle of it
        if (w == width && h == height) return
        width = w
        height = h
        // No more dots on a tablet than are drawn in time
        cell = maxOf((if (fine) 12f else 15f) * dp, sqrt(w * h * 2 / MOST))
        val dots = ArrayList<FloatArray>()
        val deepest = min(w, h) / 2
        var row = 0
        var y = 0f
        while (y <= h) {
            var x = if (row % 2 == 0) 0f else cell / 2
            while (x <= w) {
                val number = random.nextFloat()
                // Sparkling ones stand further apart, and not in rows
                if (!fine || number < 0.45f) {
                    val off = if (fine) cell * 0.3f else 0f
                    dots += floatArrayOf(x + (random.nextFloat() - 0.5f) * off, y + (random.nextFloat() - 0.5f) * off, minOf(x, y, w - x, h - y).coerceAtLeast(0f) / deepest, random.nextFloat())
                }
                x += cell
            }
            y += cell / 2
            row++
        }
        xs = FloatArray(dots.size) { dots[it][0] }
        ys = FloatArray(dots.size) { dots[it][1] }
        depths = FloatArray(dots.size) { dots[it][2] }
        own = FloatArray(dots.size) { dots[it][3] }
        bySize = Array(SIZES) { FloatArray(dots.size * 2) }
        paint.shader = LinearGradient(0f, 0f, w, h, from, to, Shader.TileMode.CLAMP)
        paint.alpha = if (fine) 0xB0 else 0x80
    }

    override fun draw(canvas: Canvas, strength: Float, seconds: Float) {
        counts.fill(0)
        val wide = 1 / ((if (effect == ScanEffect.BREATH) 170f else 130f) * dp)
        // Two breaths while it's there, the clouds much bigger and smaller
        val swell = if (effect == ScanEffect.BREATH) 0.84f - 0.16f * sin((seconds / BREATH_SECONDS + 0.25f) * 2 * PI.toFloat()) else 1f
        val thin = 1 - COVER * sqrt(strength) * swell
        val drift = seconds * 0.22f
        val change = seconds * (if (fine) 0.7f else 0.5f)
        for (i in xs.indices) {
            var thick = noise.at(xs[i] * wide + drift, ys[i] * wide - drift * 0.6f, change)
            if (effect == ScanEffect.MIST) thick += 0.20f - 0.75f * depths[i]
            var size = ((thick - thin) / SOFT).coerceIn(0f, 1f)
            if (size == 0f) continue
            if (fine) size *= 0.15f + 0.85f * twinkle(seconds * 1.3f + own[i])
            val level = (size * SIZES).toInt().coerceAtMost(SIZES - 1)
            val at = counts[level]
            bySize[level][at] = xs[i]
            bySize[level][at + 1] = ys[i]
            counts[level] = at + 2
        }
        val biggest = cell * (if (fine) 0.42f else 0.56f)
        for (level in 0 until SIZES) if (counts[level] > 0) {
            paint.strokeWidth = biggest * (level + 1) / SIZES
            canvas.drawPoints(bySize[level], 0, counts[level], paint)
        }
    }

    /** A light that comes on briefly and goes, once in every whole [turn] */
    private fun twinkle(turn: Float): Float {
        val wave = sin(turn * PI.toFloat())
        return wave * wave * wave * wave
    }

    private companion object {
        const val MOST = 5000f
        const val SIZES = 16

        /** How far into the noise the clouds reach at their biggest: about half of the screen has dots then, most of them tiny */
        const val COVER = 0.54f

        /** From a cloud's rim, where dots are tiny, to where they're biggest */
        const val SOFT = 0.36f
        const val BREATH_SECONDS = 0.85f
    }
}

/** Smooth noise from 0 to 1, mostly around a half, in two sizes; [at] changes slowly along all three */
private class Noise(random: Random) {
    private val values = FloatArray(SIZE * SIZE * SIZE) { random.nextFloat() }

    fun at(x: Float, y: Float, z: Float): Float {
        val both = 0.7f * smooth(x, y, z) + 0.3f * smooth(x * 2.3f + 5.2f, y * 2.3f + 1.7f, z * 1.6f + 3.1f)
        // Averaging pulls it to the middle: out again, or there'd be hardly a cloud
        return (0.5f + (both - 0.5f) * 1.5f).coerceIn(0f, 1f)
    }

    private fun smooth(x: Float, y: Float, z: Float): Float {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val z0 = floor(z).toInt()
        val fx = ease(x - x0)
        val fy = ease(y - y0)
        val fz = ease(z - z0)
        fun plane(zi: Int) = mix(
            mix(value(x0, y0, zi), value(x0 + 1, y0, zi), fx),
            mix(value(x0, y0 + 1, zi), value(x0 + 1, y0 + 1, zi), fx),
            fy,
        )
        return mix(plane(z0), plane(z0 + 1), fz)
    }

    private fun value(x: Int, y: Int, z: Int) = values[((x and MASK) * SIZE + (y and MASK)) * SIZE + (z and MASK)]
    private fun ease(t: Float) = t * t * (3 - 2 * t)
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private companion object {
        const val SIZE = 16 // a power of two, for MASK
        const val MASK = SIZE - 1
    }
}

/**
 * A manga's screentone: dots that grow out of the glow at the edges inwards, smaller the further
 * in, and shrink back into it
 */
class EvenDotsTexture(private val dp: Float, private val from: Int, private val to: Int) : ScanTexture() {
    override val trace = 0.4f
    override val pace = 1f
    override val moves = false

    /** The dots as far from the edge as each other, as x, y, x, y…; the first are at the edge */
    private var rows: List<FloatArray> = emptyList()
    private var cell = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun size(w: Float, h: Float) {
        // No more dots on a tablet than are drawn in time
        cell = maxOf(CELL * dp, sqrt(w * h * 2 / MOST))
        val rows = List(ROWS) { ArrayList<Float>() }
        val deepest = min(w, h) / 2
        var row = 0
        var y = 0f
        while (y <= h) {
            var x = if (row % 2 == 0) 0f else cell / 2
            while (x <= w) {
                val depth = minOf(x, y, w - x, h - y).coerceAtLeast(0f) / deepest
                rows[(depth * ROWS).toInt().coerceIn(0, ROWS - 1)].apply { add(x); add(y) }
                x += cell
            }
            y += cell / 2
            row++
        }
        this.rows = rows.map { it.toFloatArray() }
        paint.shader = LinearGradient(0f, 0f, w, h, from, to, Shader.TileMode.CLAMP)
        paint.alpha = 0x73
    }

    override fun draw(canvas: Canvas, strength: Float, seconds: Float) {
        for ((i, dots) in rows.withIndex()) {
            val depth = i / (ROWS - 1f)
            val grown = ((strength * (1 + LAG) - depth * LAG)).coerceIn(0f, 1f)
            val size = cell * (0.62f - 0.40f * depth) * grown
            if (size < 0.5f || dots.isEmpty()) continue
            paint.strokeWidth = size
            canvas.drawPoints(dots, paint)
        }
    }

    private companion object {
        const val CELL = 12f
        const val MOST = 6000f
        const val ROWS = 14

        /** How much later the middle's dots grow than the edge's */
        const val LAG = 0.8f
    }
}
