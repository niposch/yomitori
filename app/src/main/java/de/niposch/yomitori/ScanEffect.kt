package de.niposch.yomitori

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import java.util.Random
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What the screen does as the overlay opens, inside [ScanFrame]'s glow. There are several to try
 * out for now, chosen on the Scanner page; one is to stay.
 */
enum class ScanEffect(val label: Int) {
    DOTS(R.string.scan_effect_dots),
    PAPER(R.string.scan_effect_paper),
    WAVES(R.string.scan_effect_waves),
    PAUSE(R.string.scan_effect_pause),
    LINE(R.string.scan_effect_line);

    companion object {
        private const val PREFS = "scan_effect"
        private const val KEY = "effect"

        /** The one chosen, for every profile */
        fun chosen(context: Context): ScanEffect {
            val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            return entries.firstOrNull { it.name == name } ?: DOTS
        }

        fun choose(context: Context, effect: ScanEffect) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, effect.name).apply()
    }
}

/** A texture over the whole screen, [draw]n as strongly as said: 0 is not at all, 1 is all of it */
abstract class ScanTexture {
    /** The screen is this big now */
    abstract fun size(w: Float, h: Float)
    abstract fun draw(canvas: Canvas, strength: Float)
}

/** Washi laid over the screen: a warm sheet with long fibres in it, that the text shows through */
class PaperTexture(private val dp: Float, private val cream: Int, private val ink: Int) : ScanTexture() {
    private val area = RectF()
    private val sheet = Paint().apply { color = cream }
    private val fibres = Paint().apply { shader = BitmapShader(tile(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }

    override fun size(w: Float, h: Float) = area.set(0f, 0f, w, h)

    override fun draw(canvas: Canvas, strength: Float) {
        sheet.alpha = (0x4D * strength).toInt()
        canvas.drawRect(area, sheet)
        fibres.alpha = (0xFF * strength).toInt()
        canvas.drawRect(area, fibres)
    }

    /** Light and dark fibres, so they show on light and dark apps; those over an edge go on at the other side */
    private fun tile(): Bitmap {
        val size = (TILE * dp).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val random = Random(7) // the same sheet every time
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val path = Path()
        repeat(FIBRES) { i ->
            // Every fourth is long; each bends a little to one side
            val length = (if (i % 4 == 0) 34 + random.nextFloat() * 30 else 5 + random.nextFloat() * 9) * dp
            val bend = (random.nextFloat() - 0.5f) * length * 0.7f
            val x = random.nextFloat() * size
            val y = random.nextFloat() * size
            val angle = random.nextFloat() * 360
            path.rewind()
            path.moveTo(-length / 2, 0f)
            path.cubicTo(-length / 6, bend, length / 6, bend, length / 2, bend * 0.2f)
            val light = i % 8 < 4
            paint.color = if (light) cream else ink
            paint.alpha = if (light) 0x70 else 0x30
            paint.strokeWidth = (0.6f + random.nextFloat() * 0.5f) * dp
            for (dx in -1..1) for (dy in -1..1) {
                canvas.save()
                canvas.translate(x + dx * size, y + dy * size)
                canvas.rotate(angle)
                canvas.drawPath(path, paint)
                canvas.restore()
            }
        }
        return bitmap
    }

    private companion object {
        const val TILE = 160f
        const val FIBRES = 120
    }
}

/**
 * A manga's screentone: dots that grow out of the glow at the edges inwards, smaller the further
 * in, and shrink back into it
 */
class DotsTexture(private val dp: Float, private val from: Int, private val to: Int) : ScanTexture() {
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

    override fun draw(canvas: Canvas, strength: Float) {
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

/** Seigaiha, the waves on Japanese cloth and pottery, in the glow's colours: they come up a little and sink again */
class WavesTexture(private val dp: Float, private val from: Int, private val to: Int) : ScanTexture() {
    private val area = RectF()
    private val paint = Paint()
    private val tile = BitmapShader(tile(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

    override fun size(w: Float, h: Float) {
        area.set(0f, 0f, w, h + RISE * dp)
        paint.shader = ComposeShader(LinearGradient(0f, 0f, w, h, from, to, Shader.TileMode.CLAMP), tile, BlendMode.DST_IN)
    }

    override fun draw(canvas: Canvas, strength: Float) {
        paint.alpha = (0x80 * strength).toInt()
        canvas.save()
        canvas.translate(0f, (1 - strength) * RISE * dp - RISE * dp)
        canvas.drawRect(area, paint)
        canvas.restore()
    }

    /** One fan and the halves beside it, each row over the one above, drawn as opaque lines on nothing */
    private fun tile(): Bitmap {
        val r = (RADIUS * dp).toInt().toFloat()
        val bitmap = Bitmap.createBitmap((2 * r).toInt(), r.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.CLEAR }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * dp
            color = Color.WHITE
        }
        // Rows are half a radius apart, and every other one half a fan to the side
        for (row in 0..4) {
            val y = row * r / 2
            for (i in -1..2) {
                val x = i * 2 * r + if (row % 2 == 0) 0f else r
                canvas.drawCircle(x, y, r, clear)
                for (ring in 1..3) canvas.drawCircle(x, y, r * ring / 3 - line.strokeWidth / 2, line)
            }
        }
        return bitmap
    }

    private companion object {
        const val RADIUS = 26f
        const val RISE = 10f
    }
}

/**
 * The screen held for a moment: its colours go, but not how light or dark they are, so text stays
 * as readable, and come back. Over the live app instead of its picture there are no colours to
 * take in this window, so a thin grey goes over it ([overPicture]).
 */
class PauseTexture(private val overPicture: () -> Boolean) : ScanTexture() {
    private val area = RectF()
    private val grey = Paint().apply {
        color = Color.GRAY
        blendMode = BlendMode.SATURATION
    }
    private val veil = Paint().apply { color = Color.GRAY }

    override fun size(w: Float, h: Float) = area.set(0f, 0f, w, h)

    override fun draw(canvas: Canvas, strength: Float) {
        if (overPicture()) {
            grey.alpha = (0xFF * strength).toInt()
            canvas.drawRect(area, grey)
        }
        // A little of it over the picture too, for one that's black and white already
        veil.alpha = ((if (overPicture()) 0x2E else 0x59) * strength).toInt()
        canvas.drawRect(area, veil)
    }
}
