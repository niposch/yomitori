package de.niposch.yomitori

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.util.Random
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Small dots over the screen as it's scanned, in the glow's colours, that light up here and there:
 * only where a cloud of noise is thick enough, bigger the thicker it is. The clouds grow and shrink
 * with the effect, and drift and change shape meanwhile; they're others at every scan.
 */
class Sparkle(private val dp: Float, private val from: Int, private val to: Int) {
    private val random = Random()
    private val noise = Noise(random)
    private var width = 0f
    private var height = 0f

    // For each dot: where it is, and a number of its own, for when it lights up
    private var xs = FloatArray(0)
    private var ys = FloatArray(0)
    private var own = FloatArray(0)
    private var cell = 0f

    /** The dots by size, as x, y, x, y…, to draw each size at once */
    private var bySize = emptyArray<FloatArray>()
    private val counts = IntArray(SIZES)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    /** The screen is this big now */
    fun size(w: Float, h: Float) {
        // The same dots as before, not others in the middle of it
        if (w == width && h == height) return
        width = w
        height = h
        // No more dots on a tablet than are drawn in time
        cell = maxOf(CELL * dp, sqrt(w * h * 2 / MOST))
        val dots = ArrayList<FloatArray>()
        var row = 0
        var y = 0f
        while (y <= h) {
            var x = if (row % 2 == 0) 0f else cell / 2
            while (x <= w) {
                // Far apart, and not in rows
                if (random.nextFloat() < KEPT) {
                    val off = cell * 0.3f
                    dots += floatArrayOf(x + (random.nextFloat() - 0.5f) * off, y + (random.nextFloat() - 0.5f) * off, random.nextFloat())
                }
                x += cell
            }
            y += cell / 2
            row++
        }
        xs = FloatArray(dots.size) { dots[it][0] }
        ys = FloatArray(dots.size) { dots[it][1] }
        own = FloatArray(dots.size) { dots[it][2] }
        bySize = Array(SIZES) { FloatArray(dots.size * 2) }
        paint.shader = LinearGradient(0f, 0f, w, h, from, to, Shader.TileMode.CLAMP)
        paint.alpha = 0xB0
    }

    /** As strongly as said, 0 being not at all and 1 all of it, so many [seconds] after it began */
    fun draw(canvas: Canvas, strength: Float, seconds: Float) {
        counts.fill(0)
        val wide = 1 / (CLOUD * dp)
        val thin = 1 - COVER * sqrt(strength)
        val drift = seconds * 0.22f
        val change = seconds * 0.7f
        for (i in xs.indices) {
            val thick = noise.at(xs[i] * wide + drift, ys[i] * wide - drift * 0.6f, change)
            var size = ((thick - thin) / SOFT).coerceIn(0f, 1f)
            if (size == 0f) continue
            size *= 0.15f + 0.85f * twinkle(seconds * 1.3f + own[i])
            val level = (size * SIZES).toInt().coerceAtMost(SIZES - 1)
            val at = counts[level]
            bySize[level][at] = xs[i]
            bySize[level][at + 1] = ys[i]
            counts[level] = at + 2
        }
        val biggest = cell * 0.42f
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
        /** From one dot's place to the next's, and how many of the places have one */
        const val CELL = 12f
        const val KEPT = 0.45f

        /** About how wide a cloud is */
        const val CLOUD = 130f
        const val MOST = 5000f
        const val SIZES = 16

        /** How far into the noise the clouds reach at their biggest: about half of the screen has dots then, most of them tiny */
        const val COVER = 0.54f

        /** From a cloud's rim, where dots are tiny, to where they're biggest */
        const val SOFT = 0.36f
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
