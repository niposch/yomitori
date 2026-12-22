package io.github.kvth.hiroi

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

/**
 * A soft glow round the screen's edges while the overlay is open, so its picture isn't taken for
 * the app: as it opens, a band of light runs down the screen once, then the glow stays, and
 * breathes once every few seconds, or when the screen is tapped as if the app were there
 * ([pulse]). Between those nothing is drawn again, and breathing only changes how strongly what's
 * drawn already shows, so it costs next to no battery. Still, with Android's animations off.
 */
@SuppressLint("ViewConstructor")
class ScanFrame(context: Context, private val color: Int) : View(context) {
    private val dp = resources.displayMetrics.density
    private val depth = 14 * dp
    private val edges = List(4) { Paint() }
    private val line = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * dp
        color = this@ScanFrame.color
    }
    private val band = Paint()
    private var sweep = -1f // how far down the band is, from 0 to 1; not there below 0
    private var sweeping: ValueAnimator? = null

    private val breathe = object : Runnable {
        override fun run() {
            pulse()
            postDelayed(this, EVERY_MS)
        }
    }

    init {
        alpha = REST
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** The glow, strong for a moment */
    fun pulse() {
        if (!ValueAnimator.areAnimatorsEnabled() || sweep >= 0f) return
        animate().alpha(1f).setDuration(PULSE_MS).withLayer().withEndAction {
            animate().alpha(REST).setDuration(PULSE_MS * 2).withLayer().withEndAction(null)
        }
    }

    // Nothing moves while the overlay is hidden
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        removeCallbacks(breathe)
        if (visibility != VISIBLE || !ValueAnimator.areAnimatorsEnabled()) return
        postDelayed(breathe, EVERY_MS)
        if (sweeping == null) sweeping = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SWEEP_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                val at = it.animatedValue as Float
                sweep = if (at < 1f) at else -1f
                alpha = if (at < 1f) 1f else REST
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(breathe)
        sweeping?.cancel()
        animate().cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val right = w.toFloat()
        val bottom = h.toFloat()
        val strong = color and 0xFFFFFF or (0x90 shl 24)
        val none = color and 0xFFFFFF
        edges[0].shader = LinearGradient(0f, 0f, 0f, depth, strong, none, Shader.TileMode.CLAMP)
        edges[1].shader = LinearGradient(0f, bottom, 0f, bottom - depth, strong, none, Shader.TileMode.CLAMP)
        edges[2].shader = LinearGradient(0f, 0f, depth, 0f, strong, none, Shader.TileMode.CLAMP)
        edges[3].shader = LinearGradient(right, 0f, right - depth, 0f, strong, none, Shader.TileMode.CLAMP)
        band.shader = LinearGradient(0f, 0f, 0f, BAND * dp, none, color and 0xFFFFFF or (0x50 shl 24), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, depth, edges[0])
        canvas.drawRect(0f, h - depth, w, h, edges[1])
        canvas.drawRect(0f, 0f, depth, h, edges[2])
        canvas.drawRect(w - depth, 0f, w, h, edges[3])
        canvas.drawRect(dp, dp, w - dp, h - dp, line)
        if (sweep >= 0f) {
            canvas.save()
            canvas.translate(0f, sweep * (h + BAND * dp) - BAND * dp)
            canvas.drawRect(0f, 0f, w, BAND * dp, band)
            canvas.restore()
        }
    }

    // Behind the round button, over the picture, it takes no touches
    override fun hasOverlappingRendering() = false

    private companion object {
        const val REST = 0.55f
        const val BAND = 120f
        const val SWEEP_MS = 650L
        const val PULSE_MS = 350L
        const val EVERY_MS = 6000L
    }
}
