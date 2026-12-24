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
import android.os.SystemClock
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import android.view.animation.AccelerateDecelerateInterpolator

/**
 * A glow round the screen's edges, as round as its corners are, while the overlay is open, so its
 * picture isn't taken for the app. As it opens, a texture comes up over the screen once and sinks
 * back ([ScanEffect]); while OCR still reads ([scanning]) less of it stays, and the glow stays
 * strong. Then the glow breathes once every few seconds, or when the screen is tapped as if the app
 * were there ([pulse]). Between those nothing is drawn again, and breathing only changes how
 * strongly what's drawn already shows, so it costs next to no battery. Still, with Android's
 * animations off.
 */
@SuppressLint("ViewConstructor")
class ScanFrame(
    context: Context,
    effect: ScanEffect = ScanEffect.chosen(context),
    /** The effect is over, or there's none with Android's animations off */
    private val onDone: () -> Unit = {},
) : View(context) {
    private val dp = resources.displayMetrics.density

    // The icon's colours
    private val yellow = context.getColor(R.color.brand_yellow)
    private val red = context.getColor(R.color.brand_red)

    /** The screen's corners' radii, from the top left clockwise */
    private val corners = FloatArray(4)
    private val rings = List(RINGS) { Path() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val texture: ScanTexture =
        if (effect == ScanEffect.EVEN) EvenDotsTexture(dp, yellow, red) else CloudsTexture(dp, yellow, red, effect)
    private var started = 0L
    private var strength = 0f // the texture's
    private var playing: ValueAnimator? = null // the effect's part that's moving; null before it starts
    private var over = false // the effect
    private var held = false // the texture stays until OCR is done

    /** While OCR reads the screen */
    var scanning = false
        set(value) {
            val done = field && !value
            field = value
            if (!done || !isAttachedToWindow) return
            if (held) leave() else if (over) rest()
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
        if (!ValueAnimator.areAnimatorsEnabled() || !over || scanning) return
        animate().alpha(1f).setDuration(PULSE_MS).withLayer().withEndAction { rest() }
    }

    private fun rest() {
        animate().alpha(REST).setDuration(PULSE_MS * 2).withLayer().withEndAction(null)
    }

    // Nothing moves while the overlay is hidden
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        removeCallbacks(breathe)
        if (visibility != VISIBLE) {
            if (playing != null && !over) stop()
            return
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            over = true
            post(onDone)
            return
        }
        postDelayed(breathe, EVERY_MS)
        if (playing == null) play()
    }

    private fun play() {
        animate().cancel()
        alpha = 1f
        started = SystemClock.uptimeMillis()
        fade(1f, RISE_MS) {
            fade(texture.trace, SETTLE_MS) {
                if (scanning) {
                    held = true
                    invalidate()
                } else leave()
            }
        }
    }

    private fun leave() {
        held = false
        fade(0f, LEAVE_MS) { done() }
    }

    private fun done() {
        over = true
        if (!scanning) rest()
        onDone()
    }

    /** Hidden while it plays: the rest isn't seen, nor played later */
    private fun stop() {
        playing?.cancel()
        held = false
        strength = 0f
        invalidate()
        done()
    }

    private fun fade(to: Float, millis: Long, then: () -> Unit) {
        playing = ValueAnimator.ofFloat(strength, to).apply {
            duration = (millis * texture.pace).toLong()
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                strength = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) then()
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(breathe)
        scanning = false
        playing?.cancel()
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
        texture.size(w, h)
        for ((i, path) in rings.withIndex()) round(path, (i + 1) * RING * dp / 2)
        ring.shader = LinearGradient(0f, 0f, w, h, yellow, red, Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        // Under the glow, which it doesn't change
        if (strength > 0f) texture.draw(canvas, strength, (SystemClock.uptimeMillis() - started) / 1000f)
        if (held && texture.moves) postInvalidateOnAnimation()
        for ((i, path) in rings.withIndex()) {
            // All from the edge, each reaching further in: together they fade smoothly, without seams
            ring.strokeWidth = (i + 1) * RING * dp
            ring.alpha = if (i == 1) 255 else 16
            canvas.drawPath(path, ring)
        }
    }

    // Behind the round button, over the picture, it takes no touches
    override fun hasOverlappingRendering() = false

    private companion object {
        const val REST = 0.75f

        /** The glow is of so many lines, each so much (dp) wider than the last */
        const val RINGS = 18
        const val RING = 1.2f

        /** The texture comes up, sinks to a trace of itself, and goes once OCR is done; some take longer ([ScanTexture.pace]) */
        const val RISE_MS = 260L
        const val SETTLE_MS = 420L
        const val LEAVE_MS = 380L
        const val PULSE_MS = 350L
        const val EVERY_MS = 6000L
    }
}
