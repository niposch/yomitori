package de.niposch.yomitori

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import kotlin.math.abs

/**
 * Rows that are put in another order by dragging their handles, inside a [ScrollView], which
 * scrolls along at its edges. A tap on a handle offers up and down instead, for a screen reader
 * too. [onMoved] gets where a row was and where it's to be; the rows are to be filled in again then.
 */
@SuppressLint("ViewConstructor")
class DragList(private val activity: Activity, private val onMoved: (from: Int, to: Int) -> Unit) : LinearLayout(activity) {
    private var dragged: View? = null
    private var from = 0
    private var to = 0
    private var fingerY = 0f
    private var startY = 0f
    private var startScroll = 0

    init {
        orientation = VERTICAL
    }

    private val scroller: ScrollView? get() = generateSequence(parent) { it.parent }.firstNotNullOfOrNull { it as? ScrollView }

    /** Adds [content] as a row, with its handle at the end */
    @SuppressLint("ClickableViewAccessibility")
    fun addRow(content: LinearLayout) {
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        var moved = false
        content.addView(activity.iconButton(R.drawable.ic_drag, activity.getString(R.string.drag_to_move)) { handle -> askWhere(content, handle) }.apply {
            // A long press starts a drag like any other, rather than show the tooltip
            tooltipText = null
            setOnTouchListener { handle, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        parent.requestDisallowInterceptTouchEvent(true)
                        handle.isPressed = true
                        moved = false
                        fingerY = event.rawY
                        startY = event.rawY
                    }
                    MotionEvent.ACTION_MOVE -> {
                        fingerY = event.rawY
                        if (!moved && abs(fingerY - startY) > slop) {
                            moved = true
                            start(content)
                        }
                        if (moved) follow()
                    }
                    MotionEvent.ACTION_UP -> {
                        handle.isPressed = false
                        if (moved) drop() else handle.performClick()
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        handle.isPressed = false
                        to = from
                        if (moved) drop()
                    }
                }
                true
            }
        })
        addView(content, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun askWhere(row: View, handle: View) {
        val at = indexOfChild(row)
        PopupMenu(activity, handle).apply {
            if (at > 0) menu.add(0, -1, 0, R.string.dictionary_up)
            if (at < childCount - 1) menu.add(0, 1, 1, R.string.dictionary_down)
            setOnMenuItemClickListener { onMoved(at, at + it.itemId); true }
            show()
        }
    }

    private fun start(row: View) {
        dragged = row
        from = indexOfChild(row)
        to = from
        startScroll = scroller?.scrollY ?: 0
        row.background = activity.cardBackground(12f)
        row.translationZ = context.dp(6f).toFloat()
        postOnAnimation(edgeScroll)
    }

    /** The row under the finger, and the others out of its way */
    private fun follow() {
        val row = dragged ?: return
        val wanted = fingerY - startY + (scroller?.scrollY ?: 0) - startScroll
        row.translationY = wanted.coerceIn(-row.top.toFloat(), (height - row.bottom).toFloat())
        val middle = row.top + row.translationY + row.height / 2f
        val target = (0 until childCount).minBy { i -> getChildAt(i).let { abs(it.top + it.height / 2f - middle) } }
        if (target == to) return
        to = target
        for (i in 0 until childCount) {
            val other = getChildAt(i)
            if (other === row) continue
            val shift = when (i) {
                in (from + 1)..to -> -row.height
                in to until from -> row.height
                else -> 0
            }
            other.animate().translationY(shift.toFloat()).setDuration(120).start()
        }
    }

    private val edgeScroll = object : Runnable {
        private val seen = Rect()
        override fun run() {
            if (dragged == null) return
            val scroll = scroller ?: return
            val top = IntArray(2).also(scroll::getLocationOnScreen)[1]
            seen.set(0, top, 0, top + scroll.height)
            val edge = context.dp(40f)
            val by = when {
                fingerY < seen.top + edge -> -context.dp(5f)
                fingerY > seen.bottom - edge -> context.dp(5f)
                else -> 0
            }
            if (by != 0) {
                scroll.scrollBy(0, by)
                follow()
            }
            postOnAnimation(this)
        }
    }

    private fun drop() {
        dragged = null
        for (i in 0 until childCount) getChildAt(i).apply {
            animate().cancel()
            translationY = 0f
            translationZ = 0f
        }
        getChildAt(from)?.background = null
        // Once the touch is over, as the rows are made anew
        if (to != from) post { onMoved(from, to) }
    }
}
