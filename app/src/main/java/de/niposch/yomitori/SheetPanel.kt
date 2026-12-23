package de.niposch.yomitori

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AnimationUtils
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.exp

/**
 * The sheet at the bottom of the overlay, as a finger moves it: from anywhere on it, as far as
 * what's under the finger doesn't scroll that way itself. Let go, it glides on as fast as the
 * finger was, and comes to rest like a spring without bouncing ([glideTo]). Where it may rest is
 * up to [LookupActivity].
 */
@SuppressLint("ViewConstructor")
class SheetPanel(context: Context) : LinearLayout(context) {
    /** A finger starts to move it, [up] or down */
    var onDragStart: (up: Boolean) -> Unit = {}

    /** The finger moved so far down (up: below 0) since then, in px */
    var onDrag: (dy: Float) -> Unit = {}

    /** Let go, moving so fast down, in px a second */
    var onDrop: (velocity: Float) -> Unit = {}

    /** What scrolls: a finger that comes down there moves the sheet only down, once it's scrolled to its top */
    var content: View? = null

    /** Whether it moves from there at all */
    var movesByContent: () -> Boolean = { true }

    /** Its place, down from the top of its room, was changed */
    var onMoved: () -> Unit = {}

    var place: Float
        get() = if (side == 0) translationY else translationX * side
        set(value) {
            if (side == 0) translationY = value else translationX = value * side
            onMoved()
        }

    /** At the left (-1) or right (1) of the screen, it comes from there, and no finger moves it; 0: from the bottom */
    var side = 0
        set(value) {
            if (field == value) return
            val at = place
            field = value
            translationX = 0f
            translationY = 0f
            place = at
        }

    /**
     * The colour it goes on in below its own bottom, behind the navigation bar to the screen's
     * edge; null while it doesn't stand on it. Its parent mustn't clip its children.
     */
    var footColor: Int? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private val foot = Paint()

    init {
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        foot.color = footColor ?: return
        // As far as is needed wherever it is
        canvas.drawRect(0f, height.toFloat(), width.toFloat(), height.toFloat() + rootView.height, foot)
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val fastest = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var startY = 0f
    private var dragging = false
    private var velocity: VelocityTracker? = null

    override fun onInterceptTouchEvent(event: MotionEvent) = follow(event)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val was = dragging
        if (follow(event) || was) return true
        return super.onTouchEvent(event)
    }

    /** Whether the finger moves the sheet */
    private fun follow(event: MotionEvent): Boolean {
        if (side != 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - downY
                if (!dragging && abs(dy) > slop && abs(dy) > abs(event.rawX - downX) && mayMove(up = dy < 0)) {
                    dragging = true
                    isPressed = false
                    // From here on, rather than a jump by what it took to start
                    startY = event.rawY
                    stop()
                    onDragStart(dy < 0)
                }
                if (dragging) onDrag(event.rawY - startY)
            }
        }
        // Where it is on the screen, as the sheet moves along
        velocity?.let {
            val there = MotionEvent.obtain(event).apply { offsetLocation(event.rawX - event.x, event.rawY - event.y) }
            it.addMovement(there)
            there.recycle()
        }
        val moving = dragging
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            velocity?.computeCurrentVelocity(1000, fastest)
            val speed = velocity?.yVelocity ?: 0f
            velocity?.recycle()
            velocity = null
            dragging = false
            if (moving) onDrop(if (event.actionMasked == MotionEvent.ACTION_UP) speed else 0f)
        }
        return moving
    }

    private fun mayMove(up: Boolean): Boolean {
        val content = content?.takeIf { it.isShown && it.alpha > 0f } ?: return true
        val at = IntArray(2)
        fun under(view: View): Boolean {
            view.getLocationOnScreen(at)
            return view.isShown && downX >= at[0] && downX < at[0] + view.width && downY >= at[1] && downY < at[1] + view.height
        }
        fun scrolled(view: View): Boolean = under(view) &&
            (view.canScrollVertically(-1) || view is ViewGroup && (0 until view.childCount).any { scrolled(view.getChildAt(it)) })
        return !under(content) || !up && movesByContent() && !scrolled(content)
    }

    // Gliding: where to, from where and how fast since when
    private var target = 0f
    private var from = 0f
    private var speed = 0f
    private var since = 0L
    private var onEnd: (() -> Unit)? = null
    private var waiting: ViewTreeObserver.OnPreDrawListener? = null

    /** Whether it's on its way to where it rests, or about to be */
    var gliding = false
        private set

    /** Where it's on its way to; null at rest, or while that isn't known yet */
    val goal: Float? get() = target.takeIf { gliding && waiting == null }

    private val step = object : Runnable {
        override fun run() {
            if (!gliding) return
            val t = (AnimationUtils.currentAnimationTimeMillis() - since) / 1000f
            val fade = exp(-STIFFNESS * t)
            val b = speed + STIFFNESS * (from - target)
            val at = target + (from - target + b * t) * fade
            if (abs(at - target) < 0.5f && abs(speedNow()) < 40f) {
                place = target
                end()
            } else {
                // Not past where it rests at the top: there's nothing of it below
                place = if (from >= target) at.coerceAtLeast(target) else at
                postOnAnimation(this)
            }
        }
    }

    /** How fast it moves, critically damped, so it never swings */
    private fun speedNow(): Float {
        if (!gliding || waiting != null) return 0f
        val t = (AnimationUtils.currentAnimationTimeMillis() - since) / 1000f
        return (speed - STIFFNESS * (speed + STIFFNESS * (from - target)) * t) * exp(-STIFFNESS * t)
    }

    private fun end() {
        gliding = false
        val then = onEnd
        onEnd = null
        then?.invoke()
    }

    /** On to [target], at [velocity] to begin with, then [then], unless it's stopped or sent elsewhere before */
    fun glideTo(target: Float, velocity: Float = 0f, then: (() -> Unit)? = null) {
        stop()
        this.target = target
        from = place
        speed = velocity
        since = AnimationUtils.currentAnimationTimeMillis()
        onEnd = then
        gliding = true
        if (!ValueAnimator.areAnimatorsEnabled()) {
            place = target
            return end()
        }
        postOnAnimation(step)
    }

    /** [glideTo], once it's laid out again: only then is known how high it is, and so [target] */
    fun glideOnceLaidOut(velocity: Float = 0f, target: () -> Float, then: (() -> Unit)? = null) {
        stop()
        gliding = true
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (waiting === this) glideTo(target(), velocity, then)
                return true
            }
        }
        waiting = listener
        viewTreeObserver.addOnPreDrawListener(listener)
        invalidate()
    }

    /** It's to rest at [target] after all, as its height changed on the way */
    fun glideElsewhere(target: Float) {
        if (waiting != null || !gliding || abs(target - this.target) < 0.5f) return
        glideTo(target, speedNow(), onEnd)
    }

    fun stop() {
        gliding = false
        onEnd = null
        removeCallbacks(step)
        waiting?.let(viewTreeObserver::removeOnPreDrawListener)
        waiting = null
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private companion object {
        /** Of the spring, a second: at rest after about a third of one */
        const val STIFFNESS = 19f
    }
}
