package io.github.kvth.hiroi.downloads

import android.annotation.SuppressLint
import android.content.Context
import android.text.format.Formatter
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import io.github.kvth.hiroi.R

/**
 * Things to download ([Downloads]), a row each with a box to tick, what it's for and its size, or
 * how far it is; [selected] are those ticked that aren't on the phone yet. [show] brings the rows
 * up to date without making them again.
 */
@SuppressLint("ViewConstructor")
class DownloadList(context: Context, private val ids: List<String>, ticked: Set<String>, private val onChange: () -> Unit) : LinearLayout(context) {

    private class Row(val box: CheckBox, val about: TextView, val bar: ProgressBar)

    private val items = Downloads.items(context)
    private val ticks = ticked.filterTo(LinkedHashSet()) { it in ids }
    private val rows = LinkedHashMap<String, Row>()

    init {
        orientation = VERTICAL
        val dp = resources.displayMetrics.density
        for (id in ids) {
            val item = items.getValue(id)
            val box = CheckBox(context).apply {
                text = item.name
                textSize = 18f
            }
            val about = TextView(context)
            val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
            val indent = (32 * dp).toInt()
            addView(box, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (8 * dp).toInt() })
            addView(about, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { marginStart = indent })
            addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { marginStart = indent })
            rows[id] = Row(box, about, bar)
        }
        show()
    }

    /** Those ticked that can be downloaded now */
    val selected: List<String>
        get() = ids.filter { id -> id in ticks && Downloads.state(context, id).let { it == Downloads.State.Missing || it is Downloads.State.Failed } }

    val selectedBytes: Long get() = selected.sumOf { items.getValue(it).bytes }

    fun show() {
        for ((id, row) in rows) {
            val item = items.getValue(id)
            val state = Downloads.state(context, id)
            val open = state == Downloads.State.Missing || state is Downloads.State.Failed
            row.box.setOnCheckedChangeListener(null)
            row.box.isEnabled = open
            row.box.isChecked = !open || id in ticks
            row.box.setOnCheckedChangeListener { _, on ->
                if (on) ticks += id else ticks -= id
                onChange()
            }
            row.about.text = when (state) {
                Downloads.State.Installed -> context.getString(R.string.download_installed, item.about)
                Downloads.State.Missing -> context.getString(R.string.download_missing, item.about, Formatter.formatShortFileSize(context, item.bytes))
                is Downloads.State.Failed -> context.getString(R.string.starter_failed, state.message)
                is Downloads.State.Working -> context.getString(
                    when (state.step) {
                        Downloads.Step.WAITING -> R.string.download_waiting
                        Downloads.Step.DOWNLOADING -> R.string.download_downloading
                        Downloads.Step.ADDING -> R.string.download_adding
                    },
                )
            }
            val working = state as? Downloads.State.Working
            row.bar.visibility = if (working != null) View.VISIBLE else View.GONE
            row.bar.isIndeterminate = working?.done == null
            working?.done?.let { row.bar.progress = (it * 1000).toInt() }
        }
    }
}
