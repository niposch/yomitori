package de.niposch.yomitori

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import android.view.animation.AccelerateDecelerateInterpolator

/**
 * A glow round the screen's edges, as round as its corners are, while the overlay is open, so its
 * picture isn't taken for the app. As it opens, a line of light runs down the screen, once however
 * long OCR reads it: until it's done ([scanning]) the glow stays strong. Then it breathes once every
 * few seconds, or when the screen is tapped as if the app were there ([pulse]). Between those nothing is drawn
 * again, and breathing only changes how strongly what's drawn already shows, so it costs next to
 * no battery. Still, with Android's animations off.
 */
@SuppressLint("ViewConstructor")
class ScanFrame(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density

    // The icon's colours
    private val yellow = context.getColor(R.color.brand_yellow)
    private val red = context.getColor(R.color.brand_red)

    /** The screen's corners' radii, from the top left clockwise */
    private val corners = FloatArray(4)
    private val rings = List(RINGS) { Path() }
    private val screen = Path()
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val trail = Paint()
    private val line = Paint()
    private var sweep = -1f // how far down the line is, from 0 to 1; not there below 0
    private var sweeping: ValueAnimator? = null

    /** While OCR reads the screen */
    var scanning = false
        set(value) {
            val done = field && !value
            field = value
            if (done && sweep < 0f && isAttachedToWindow) rest()
        }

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
        if (!ValueAnimator.areAnimatorsEnabled() || sweep >= 0f || scanning) return
        animate().alpha(1f).setDuration(PULSE_MS).withLayer().withEndAction { rest() }
    }

    private fun rest() {
        animate().alpha(REST).setDuration(PULSE_MS * 2).withLayer().withEndAction(null)
    }

    // Nothing moves while the overlay is hidden
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        removeCallbacks(breathe)
        if (visibility != VISIBLE) sweeping?.end()
        if (visibility != VISIBLE || !ValueAnimator.areAnimatorsEnabled()) return
        postDelayed(breathe, EVERY_MS)
        if (sweeping == null) sweepDown()
    }

    private fun sweepDown() {
        animate().cancel()
        alpha = 1f
        sweeping = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SWEEP_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                sweep = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    sweep = -1f
                    invalidate()
                    if (!scanning) rest()
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(breathe)
        scanning = false
        sweeping?.cancel()
        animate().cancel()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val positions = intArrayOf(RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT, RoundedCorner.POSITION_BOTTOM_RIGHT, RoundedCorner.POSITION_BOTTOM_LEFT)
            for ((i, position) in positions.withIndex()) corners[i] = insets.getRoundedCorner(position)?.radius?.toFloat() ?: 0f
            shape()
        }
        return super.onApplyWindowInsets(insets)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = shape()

    private fun shape() {
        if (width == 0 || height == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        fun round(path: Path, inset: Float) {
            path.rewind()
            path.addRoundRect(RectF(inset, inset, w - inset, h - inset), FloatArray(8) { (corners[it / 2] - inset).coerceAtLeast(0f) }, Path.Direction.CW)
        }
        round(screen, 0f)
        for ((i, path) in rings.withIndex()) round(path, (i + 1) * RING * dp / 2)
        ring.shader = LinearGradient(0f, 0f, w, h, yellow, red, Shader.TileMode.CLAMP)
        trail.shader = LinearGradient(0f, 0f, 0f, TRAIL * dp, yellow and 0xFFFFFF, yellow and 0xFFFFFF or (0x99 shl 24), Shader.TileMode.CLAMP)
        line.shader = LinearGradient(0f, 0f, w, 0f, yellow, red, Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        for ((i, path) in rings.withIndex()) {
            // All from the edge, each reaching further in: together they fade smoothly, without seams
            ring.strokeWidth = (i + 1) * RING * dp
            ring.alpha = if (i == 1) 255 else 16
            canvas.drawPath(path, ring)
        }
        if (sweep < 0f) return
        val w = width.toFloat()
        canvas.save()
        canvas.clipPath(screen)
        canvas.translate(0f, sweep * (height + TRAIL * dp) - TRAIL * dp)
        canvas.drawRect(0f, 0f, w, TRAIL * dp, trail)
        canvas.drawRect(0f, (TRAIL - LINE) * dp, w, TRAIL * dp, line)
        canvas.restore()
    }

    // Behind the round button, over the picture, it takes no touches
    override fun hasOverlappingRendering() = false

    private companion object {
        const val REST = 0.75f

        /** The glow is of so many lines, each so much (dp) wider than the last */
        const val RINGS = 18
        const val RING = 1.2f
        const val TRAIL = 200f
        const val LINE = 4f
        const val SWEEP_MS = 1100L
        const val PULSE_MS = 350L
        const val EVERY_MS = 6000L
    }
}
