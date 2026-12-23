package de.niposch.yomitori

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Where the overlay's bar (the round button and its icons) was dragged to, over any app. It's kept
 * as a fraction of the room it can move in: 0 against the left or the top, 1 against the right or
 * the bottom. So whatever the screen's size, the way it's held and the bar's width are by the next
 * time, it's in the like place, and all of it on the screen.
 */
class OverlayPlaces(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Across and down; at the bottom right until it's dragged elsewhere */
    var bar: Pair<Float, Float>
        get() = prefs.getFloat(BAR_X, 1f) to prefs.getFloat(BAR_Y, 1f)
        set(value) = prefs.edit().putFloat(BAR_X, value.first).putFloat(BAR_Y, value.second).apply()

    /** How the bar is laid out: its icons' size, how many of them show beside ⋯ and Close, and the space at its end */
    data class Fit(val icon: Int, val shown: Int, val end: Int)

    companion object {
        private const val PREFS = "overlay_places"
        private const val BAR_X = "bar_x"
        private const val BAR_Y = "bar_y"

        /** [x] where something [size] long is all within [room]; at its start if it's longer */
        fun within(x: Float, room: Int, size: Int): Float = x.coerceIn(0f, maxOf(0, room - size).toFloat())

        /** Where [fraction] of the way along [room] is for something [size] long */
        fun at(fraction: Float, room: Int, size: Int): Float =
            within((if (fraction.isNaN()) 1f else fraction.coerceIn(0f, 1f)) * (room - size), room, size)

        /** The fraction ([at]) of the way [x] is; as it was ([before]) where there's no way to go */
        fun fraction(x: Float, room: Int, size: Int, before: Float): Float =
            if (room <= size) before else (x / (room - size)).coerceIn(0f, 1f)

        /**
         * The bar in a [room] so wide: the round button ([badge]), up to [icons] icons, ⋯ and Close,
         * each [largest] if there's the room, else smaller, down to [smallest], then fewer of the
         * icons, the rest scrolled to; smaller still only where not even ⋯ and Close would fit.
         */
        fun fit(room: Int, badge: Int, icons: Int, largest: Int, smallest: Int): Fit {
            // The last icon as far from the bar's end as from its sides: half of what the round button is bigger by
            fun size(shown: Int) = ((room - badge - badge / 2f) / (shown + 1.5f)).toInt().coerceAtMost(largest)
            var shown = icons
            while (shown > 0 && size(shown) < smallest) shown--
            val icon = size(shown).coerceAtLeast(1)
            return Fit(icon, shown, maxOf(0, (badge - icon) / 2))
        }
    }
}

/** The bar's icons, dragged by any part of them; but a finger along a [row] that has more icons than show scrolls it */
@SuppressLint("ViewConstructor")
class BarTray(context: Context) : LinearLayout(context) {
    var onStart: () -> Unit = {}
    var onDrag: (dx: Float, dy: Float) -> Unit = { _, _ -> }
    var onDrop: () -> Unit = {}
    var row: View? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var scrolls = false

    override fun onInterceptTouchEvent(event: MotionEvent) = follow(event)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        follow(event)
        return true
    }

    private fun follow(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                scrolls = row?.let { event.x >= it.left && event.x < it.right && (it.canScrollHorizontally(1) || it.canScrollHorizontally(-1)) } == true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && hypot(dx, dy) > slop && !(scrolls && abs(dx) > abs(dy))) {
                    dragging = true
                    onStart()
                }
                if (dragging) onDrag(dx, dy)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                onDrop()
                return true
            }
        }
        return dragging
    }
}

/** Dragged from the screen's edge, it isn't taken for Android's Back */
fun View.keepFromBackGesture() {
    addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
        systemGestureExclusionRects = listOf(Rect(0, 0, right - left, bottom - top))
    }
}

/**
 * Touches that drag this view about: a tap clicks it, a long press that doesn't move long-clicks
 * it, and moving further than a tap would starts a drag, reported in pixels the finger moved on the
 * screen since it went down, then [onDrop] when it lifts.
 */
@SuppressLint("ClickableViewAccessibility")
fun View.draggable(onStart: () -> Unit, onDrag: (dx: Float, dy: Float) -> Unit, onDrop: () -> Unit) {
    val slop = ViewConfiguration.get(context).scaledTouchSlop
    var downX = 0f
    var downY = 0f
    var dragging = false
    var longPressed = false
    val longPress = Runnable {
        longPressed = true
        isPressed = false
        performLongClick()
    }
    setOnTouchListener { _, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                longPressed = false
                isPressed = true
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && !longPressed && hypot(dx, dy) > slop) {
                    dragging = true
                    removeCallbacks(longPress)
                    isPressed = false
                    onStart()
                }
                if (dragging) onDrag(dx, dy)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                isPressed = false
                when {
                    dragging -> onDrop()
                    !longPressed && event.actionMasked == MotionEvent.ACTION_UP -> performClick()
                }
            }
        }
        true
    }
}
