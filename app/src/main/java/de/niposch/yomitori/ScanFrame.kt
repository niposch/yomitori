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
 * picture isn't taken for the app. As it opens, a texture comes up over the screen once and sinks
 * back ([ScanEffect]); while OCR still reads ([scanning]) a trace of it stays, without moving, and the
 * glow stays strong. Then the glow breathes once every few seconds, or when the screen is tapped as if the app were there ([pulse]). Between those nothing is drawn
 * again, and breathing only changes how strongly what's drawn already shows, so it costs next to
 * no battery. Still, with Android's animations off.
 */
@SuppressLint("ViewConstructor")
class ScanFrame(
    context: Context,
    effect: ScanEffect = ScanEffect.chosen(context),
    /** Whether what's under it is in the same window, not the live app's */
    overPicture: () -> Boolean = { true },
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
    private val screen = Path()
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val trail = Paint()
    private val line = Paint()
    private var sweep = -1f // how far down the line is, from 0 to 1; not there below 0
    private val texture: ScanTexture? = when (effect) {
        ScanEffect.PAPER -> PaperTexture(dp, context.getColor(R.color.brand_cream), context.getColor(R.color.brand_ink))
        ScanEffect.DOTS -> DotsTexture(dp, yellow, red)
        ScanEffect.WAVES -> WavesTexture(dp, yellow, red)
        ScanEffect.PAUSE -> PauseTexture(overPicture)
        ScanEffect.LINE -> null
    }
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
        if (texture == null) sweepDown() else fade(1f, RISE_MS) {
            fade(TRACE, SETTLE_MS) { if (scanning) held = true else leave() }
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
        sweep = -1f
        invalidate()
        done()
    }

    private fun fade(to: Float, millis: Long, then: () -> Unit) = run(strength, to, millis, { strength = it }, then)

    private fun sweepDown() = run(0f, 1f, SWEEP_MS, { sweep = it }) {
        sweep = -1f
        invalidate()
        done()
    }

    private fun run(from: Float, to: Float, millis: Long, set: (Float) -> Unit, then: () -> Unit) {
        playing = ValueAnimator.ofFloat(from, to).apply {
            duration = millis
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                set(it.animatedValue as Float)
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
        round(screen, 0f)
        texture?.size(w, h)
        for ((i, path) in rings.withIndex()) round(path, (i + 1) * RING * dp / 2)
        ring.shader = LinearGradient(0f, 0f, w, h, yellow, red, Shader.TileMode.CLAMP)
        trail.shader = LinearGradient(0f, 0f, 0f, TRAIL * dp, yellow and 0xFFFFFF, yellow and 0xFFFFFF or (0x99 shl 24), Shader.TileMode.CLAMP)
        line.shader = LinearGradient(0f, 0f, w, 0f, yellow, red, Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        // Under the glow, which it doesn't change
        if (strength > 0f) texture?.draw(canvas, strength)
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

        /** The texture comes up, sinks to a trace of itself, and goes once OCR is done */
        const val RISE_MS = 260L
        const val SETTLE_MS = 420L
        const val LEAVE_MS = 380L
        const val TRACE = 0.4f
        const val PULSE_MS = 350L
        const val EVERY_MS = 6000L
    }
}
