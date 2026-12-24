package de.niposch.yomitori.handwriting

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import de.niposch.yomitori.R
import de.niposch.yomitori.iconButton
import de.niposch.yomitori.japanese.HandwrittenKanji
import de.niposch.yomitori.language.ActiveLanguage

/**
 * A box to write a kanji (or a radical) in with a finger, as dictionary apps have: after each
 * stroke, the kanji it may be show in a row above it, the likeliest first ([HandwrittenKanji]: no
 * kana, letters or words), and tapping one hands it to [onCandidate] and marks it, the strokes
 * staying for another to be tried. Stroke order and count don't matter. Beside the box: undo
 * the last stroke, and clear the box for the next kanji.
 *
 * With [word], it writes a word instead, a character at a time, kana too ([Word]).
 */
@SuppressLint("ViewConstructor")
class HandwritingPad(
    private val activity: Activity,
    private val word: Word? = null,
    private val onCandidate: (String) -> Unit,
) {
    /**
     * The word being written: the likeliest character is in it while it's drawn already ([guess];
     * null once the box is empty again), so for the word's last one nothing needs tapping. A
     * candidate tapped takes its place and empties the box for the next.
     */
    interface Word {
        /** The character before the one being drawn; null at the start */
        val before: Char?

        fun guess(text: String?)

        /** Deletes the character before the cursor: the box is empty already */
        fun delete()

        /** The word is written */
        fun done()
    }

    private val dp = activity.resources.displayMetrics.density

    /** Chinese has no kana, and its characters another name */
    private val chinese = ActiveLanguage.current.code == "zh"
    private val primary = themeColor(android.R.attr.textColorPrimary)
    private val secondary = themeColor(android.R.attr.textColorSecondary)
    private val accent = themeColor(android.R.attr.colorAccent)
    private val recognizer = HandwritingRecognizer(activity)

    /** Shown over the box: why recognizing failed */
    private var message: String? = null

    private val ink = InkView()

    private val status = TextView(activity).apply {
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(secondary)
        setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), 0)
        // Touches go through to the box
        isClickable = false
        isFocusable = false
    }

    private val candidates = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private val candidateScroll = HorizontalScrollView(activity).apply {
        isHorizontalScrollBarEnabled = false
        minimumHeight = (48 * dp).toInt()
        addView(candidates, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
    }

    /** The candidate tapped last, until the strokes change */
    private var chosen: String? = null

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(candidateScroll, LinearLayout.LayoutParams(MATCH_PARENT, (48 * dp).toInt()))
        val box = FrameLayout(activity).apply {
            addView(ink, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(activity.iconButton(R.drawable.ic_undo, R.string.handwriting_undo) { ink.undo() }, LinearLayout.LayoutParams(WRAP_CONTENT, 0, 1f))
            if (word == null) {
                addView(activity.iconButton(R.drawable.ic_close, R.string.handwriting_clear) { ink.clear() }, LinearLayout.LayoutParams(WRAP_CONTENT, 0, 1f))
            } else {
                addView(activity.iconButton(R.drawable.ic_backspace, R.string.handwriting_delete) { if (ink.isEmpty) word.delete() else ink.clear() }, LinearLayout.LayoutParams(WRAP_CONTENT, 0, 1f))
                addView(activity.iconButton(R.drawable.ic_search, R.string.search_title) { word.done() }, LinearLayout.LayoutParams(WRAP_CONTENT, 0, 1f))
            }
        }
        val height = (activity.resources.displayMetrics.heightPixels * HEIGHT_OF_SCREEN).toInt().coerceAtLeast((MIN_HEIGHT_DP * dp).toInt())
        addView(LinearLayout(activity).apply {
            addView(box, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(buttons, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }, LinearLayout.LayoutParams(MATCH_PARENT, height))
    }

    /** Gets the recognizer ready */
    fun start() {
        showStatus()
        recognizer.prepare()
    }

    fun close() = recognizer.close()

    /** Empties the box for the next character, what was drawn being in the word or not wanted any more */
    fun next() {
        recognizer.cancel()
        ink.empty()
        chosen = null
        showCandidates(emptyList())
        showStatus(null)
    }

    /** [message] over the box, or the hint to write there while it's empty */
    private fun showStatus(message: String? = this.message) {
        this.message = message
        status.text = message ?: activity.getString(if (word != null) R.string.handwriting_hint_word else if (chinese) R.string.handwriting_hint_hanzi else R.string.handwriting_hint).takeIf { ink.isEmpty }
        status.visibility = if (status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /** What's written in the box, as candidates above it */
    private fun recognize() {
        chosen = null
        val strokes = ink.strokes()
        if (strokes.isEmpty()) {
            recognizer.cancel()
            showCandidates(emptyList())
            word?.guess(null)
            return
        }
        val before = word?.before
        val box = ink.height.toFloat()
        recognizer.recognize(
            strokes,
            read = { if (word == null || chinese) of(it) else charactersOf(it, before, box) },
            done = { characters ->
                if (message != null) showStatus(null)
                // The likeliest is in the word already
                if (word != null) chosen = characters.firstOrNull()
                showCandidates(characters.take(MAX_SHOWN))
                word?.guess(chosen)
            },
            failed = { error -> showStatus(activity.getString(R.string.handwriting_failed, error)) },
        )
    }

    private fun showCandidates(texts: List<String>) {
        candidates.removeAllViews()
        for (text in texts) {
            candidates.addView(TextView(activity).apply {
                this.text = text
                textSize = 26f
                gravity = Gravity.CENTER
                minWidth = (48 * dp).toInt()
                setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0)
                setBackgroundResource(selectableBackground())
                setOnClickListener {
                    chosen = text
                    markChosen()
                    onCandidate(text)
                    if (word != null) next()
                }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        markChosen()
        candidateScroll.scrollTo(0, 0)
    }

    /** The candidate tapped last in the accent colour, the others as usual */
    private fun markChosen() {
        for (i in 0 until candidates.childCount) {
            val view = candidates.getChildAt(i) as TextView
            val isChosen = view.text == chosen
            view.setTextColor(if (isChosen) accent else primary)
            view.isSelected = isChosen
        }
    }

    private fun selectableBackground(): Int {
        val attrs = activity.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        try {
            return attrs.getResourceId(0, 0)
        } finally {
            attrs.recycle()
        }
    }

    private fun themeColor(attr: Int): Int {
        val attrs = activity.obtainStyledAttributes(intArrayOf(attr))
        try {
            return attrs.getColor(0, Color.GRAY)
        } finally {
            attrs.recycle()
        }
    }

    /** The box: a frame with a dashed cross to center the character on, and the strokes written so far */
    private inner class InkView : View(activity) {
        /** Each stroke's points as written and as drawn */
        private inner class Stroke {
            val points = mutableListOf<PointF>()
            val path = Path()
        }

        private val written = mutableListOf<Stroke>()
        private var current: Stroke? = null

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5 * dp
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = primary
        }
        private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1 * dp
            color = secondary
            alpha = 0x80
        }
        private val guidePaint = Paint(framePaint).apply {
            alpha = 0x40
            pathEffect = DashPathEffect(floatArrayOf(6 * dp, 6 * dp), 0f)
        }
        private val frame = RectF()

        val isEmpty get() = written.isEmpty() && current == null

        /** The strokes for the recognizer */
        fun strokes(): List<HandwrittenKanji.Stroke> = written.map { stroke ->
            HandwrittenKanji.Stroke(FloatArray(stroke.points.size) { stroke.points[it].x }, FloatArray(stroke.points.size) { stroke.points[it].y })
        }

        fun undo() {
            if (written.isEmpty()) return
            written.removeAt(written.lastIndex)
            changed()
        }

        fun clear() {
            if (isEmpty) return
            empty()
            changed()
        }

        /** Without telling anyone */
        fun empty() {
            written.clear()
            current = null
            invalidate()
        }

        private fun changed() {
            invalidate()
            showStatus()
            recognize()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    current = Stroke().also {
                        it.path.moveTo(event.x, event.y)
                        it.points += PointF(event.x, event.y)
                    }
                    if (message == null) status.visibility = View.GONE
                }
                MotionEvent.ACTION_MOVE -> {
                    val stroke = current ?: return true
                    // The points between frames too, for smooth curves
                    for (i in 0 until event.historySize) add(stroke, event.getHistoricalX(i), event.getHistoricalY(i))
                    add(stroke, event.x, event.y)
                }
                MotionEvent.ACTION_UP -> {
                    val stroke = current ?: return true
                    add(stroke, event.x, event.y)
                    current = null
                    written += stroke
                    invalidate()
                    recognize()
                }
                MotionEvent.ACTION_CANCEL -> {
                    current = null
                    invalidate()
                }
            }
            return true
        }

        private fun add(stroke: Stroke, x: Float, y: Float) {
            stroke.path.lineTo(x, y)
            stroke.points += PointF(x, y)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val inset = framePaint.strokeWidth / 2
            frame.set(inset, inset, width - inset, height - inset)
            canvas.drawRoundRect(frame, 8 * dp, 8 * dp, framePaint)
            canvas.drawLine(width / 2f, 0f, width / 2f, height.toFloat(), guidePaint)
            canvas.drawLine(0f, height / 2f, width.toFloat(), height / 2f, guidePaint)
            for (stroke in written) canvas.drawPath(stroke.path, strokePaint)
            current?.let { canvas.drawPath(it.path, strokePaint) }
        }
    }

    private companion object {
        /** The box's height, of the screen's */
        const val HEIGHT_OF_SCREEN = 0.3f

        /** The least it's high, for a phone on its side: room for the buttons */
        const val MIN_HEIGHT_DP = 144

        /** The most kanji shown above the box */
        const val MAX_SHOWN = 10
    }
}
