package de.niposch.yomitori.handover

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import de.niposch.yomitori.Embedded
import de.niposch.yomitori.R
import de.niposch.yomitori.bird
import de.niposch.yomitori.dp
import de.niposch.yomitori.keepColumn
import kotlin.concurrent.thread

/**
 * Takes over what the other app has set up ([HandOver]), if it's wanted: in Yomitori, what Kikitori
 * managed itself until now, which moves; in Kikitori, a copy of Yomitori's. RESULT_OK once it's here.
 */
class HandOverActivity : Activity() {
    private lateinit var page: LinearLayout
    private var offer: HandOver.Offer? = null
    private var bar: ProgressBar? = null
    private val changed: () -> Unit = ::show

    /** Kikitori keeps nothing double, Yomitori loses nothing */
    private val move get() = !Embedded.on

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = dp(32f)
            setPadding(pad, pad, pad, pad)
        }
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            fitsSystemWindows = true
            addView(page)
        })
        page.keepColumn(560)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Work.state !is State.Working) Work.state = State.Idle
        thread(name = "hand over offer") {
            val found = HandOver.offer(applicationContext)
            runOnUiThread {
                offer = found
                asked = true
                if (!isDestroyed) show()
            }
        }
    }

    private var asked = false

    override fun onStart() {
        super.onStart()
        Work.listeners += changed
        show()
    }

    override fun onStop() {
        Work.listeners -= changed
        super.onStop()
    }

    private fun show() {
        val state = Work.state
        val shown = bar
        if (state is State.Working && shown != null) {
            shown.progress = (state.done * 100).toInt()
            return
        }
        page.removeAllViews()
        bar = null
        val offer = offer
        when {
            state is State.Working -> {
                start(if (move) R.string.handover_moving else R.string.handover_copying)
                text(getString(R.string.handover_wait))
                bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { progress = (state.done * 100).toInt() }
                    .also { page.addView(it, below(24f)) }
            }
            state == State.Done -> {
                setResult(RESULT_OK)
                start(R.string.handover_done)
                text(getString(if (move) R.string.handover_done_moved else R.string.handover_done_copied))
                button(R.string.first_done, main = true) { finish() }
            }
            !asked -> start(R.string.handover_looking)
            offer == null || !offer.words -> {
                start(R.string.handover_nothing)
                text(getString(if (move) R.string.handover_nothing_kikitori else R.string.handover_nothing_yomitori))
                button(android.R.string.ok, main = true) { finish() }
            }
            else -> {
                start(if (move) R.string.handover_kikitori_has else R.string.handover_yomitori_has)
                val what = resources.getQuantityString(R.plurals.handover_dictionaries, offer.titles.size, offer.titles.size, Formatter.formatShortFileSize(this, offer.bytes))
                text(listOfNotNull(what, offer.anki?.let { getString(R.string.handover_anki, it) }).joinToString("\n"))
                text(getString(if (move) R.string.handover_move_text else R.string.handover_copy_text))
                if (state is State.Failed) text(getString(R.string.handover_failed, state.why))
                button(if (move) R.string.handover_move else R.string.handover_copy, main = true) { Work.start(this, offer, move) }
                button(if (move) R.string.handover_separate else R.string.handover_empty, main = false) {
                    setResult(RESULT_SEPARATE)
                    finish()
                }
            }
        }
    }

    private fun start(title: Int) {
        page.addView(bird(), LinearLayout.LayoutParams(dp(72f), dp(64f)).apply { bottomMargin = dp(16f) })
        page.addView(TextView(this).apply {
            setText(title)
            setTextAppearance(R.style.Yomitori_Text_Large)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun text(text: String) = page.addView(TextView(this).apply {
        this.text = text
        textSize = 16f
    }, below(16f))

    private fun button(label: Int, main: Boolean, onClick: () -> Unit) = page.addView(
        Button(this, null, 0, if (main) R.style.Yomitori_Button_Main else R.style.Yomitori_Button_Text).apply {
            setText(label)
            setOnClickListener { onClick() }
        }, below(if (main) 32f else 8f),
    )

    private fun below(top: Float) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) }

    private sealed interface State {
        data object Idle : State
        class Working(val done: Float) : State
        class Failed(val why: String) : State
        data object Done : State
    }

    /** What's under way, which outlives the screen; on the main thread only */
    private object Work {
        private val main = Handler(Looper.getMainLooper())
        val listeners = LinkedHashSet<() -> Unit>()
        var state: State = State.Idle
            set(value) {
                field = value
                listeners.toList().forEach { it() }
            }

        fun start(context: Context, offer: HandOver.Offer, move: Boolean) {
            if (state is State.Working) return
            state = State.Working(0f)
            val app = context.applicationContext
            thread(name = "hand over") {
                var told = -1
                val result = runCatching {
                    HandOver.take(app, offer, move) { done ->
                        val percent = (done * 100).toInt()
                        if (percent != told) {
                            told = percent
                            main.post { if (state is State.Working) state = State.Working(done) }
                        }
                    }
                    if (Embedded.on) Sharing.choose(app, own = true)
                }.onFailure { Log.w("YomitoriHandOver", "Couldn't take over", it) }
                main.post { state = result.fold({ State.Done }, { State.Failed(it.message ?: it.javaClass.simpleName) }) }
            }
        }
    }

    companion object {
        /** Nothing is taken: the two are set up separately */
        const val RESULT_SEPARATE = RESULT_FIRST_USER

        fun intent(context: Context) = Intent(context, HandOverActivity::class.java)
    }
}
