package de.niposch.yomitori.downloads

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import de.niposch.yomitori.R
import de.niposch.yomitori.cardBackground
import de.niposch.yomitori.dp
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.themeColorOf

/**
 * Things to download ([Downloads]), a card for each of the [groups] with what it's for: the thing
 * itself, or, where there are several to choose from, a row each. Each has a box to tick, a tick
 * once it's on the phone, or how far it is; [selected] are those ticked that aren't on the phone
 * yet. [show] brings the cards up to date without making them again.
 */
@SuppressLint("ViewConstructor")
class DownloadList(context: Context, private val groups: List<Downloads.Group>, ticked: Set<String>, private val onChange: () -> Unit) : LinearLayout(context) {

    /** An item's views; [prefix]: what its line says before its size */
    private class Row(val prefix: String, val about: TextView, val box: CheckBox, val there: ImageView, val percent: TextView, val bar: ProgressBar)

    private val items = Downloads.items(context)
    private val ids = groups.flatMap { it.ids }
    private val ticks = ticked.filterTo(LinkedHashSet()) { it in ids }
    private val rows = LinkedHashMap<String, Row>()

    init {
        orientation = VERTICAL
        // Whose they are, if they're for more than one language
        val several = groups.distinctBy { it.language }.size > 1
        var language: Language? = null
        for (group in groups) {
            if (several && group.language != language) addView(TextView(context).apply {
                text = Languages.label(group.language)
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(context.themeColorOf(android.R.attr.textColorPrimary))
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(if (language == null) 8f else 20f) })
            language = group.language
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                background = context.cardBackground()
                val pad = context.dp(14f)
                setPadding(pad, context.dp(10f), context.dp(8f), context.dp(10f))
            }
            val about = context.getString(group.about)
            val only = group.ids.singleOrNull()
            // With which one it is, for who knows them
            val name = only?.let(items::getValue)?.takeIf { it.starter != null }?.name
            val title = context.getString(group.title) + name?.let { " · $it" }.orEmpty()
            if (only != null) {
                card.addView(row(only, title, about, 16f))
            } else {
                card.addView(TextView(context).apply {
                    text = title
                    textSize = 16f
                    setTextColor(context.themeColorOf(android.R.attr.textColorPrimary))
                })
                card.addView(TextView(context).apply {
                    text = about
                    setPadding(0, 0, 0, context.dp(4f))
                })
                for (id in group.ids) card.addView(row(id, items.getValue(id).name, items.getValue(id).about, 15f))
            }
            addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(8f) })
        }
        show()
    }

    private fun row(id: String, title: String, prefix: String, size: Float): View {
        val about = TextView(context)
        val box = CheckBox(context).apply { contentDescription = title }
        val there = ImageView(context).apply {
            setImageResource(R.drawable.ic_done)
            imageTintList = ColorStateList.valueOf(context.themeColorOf(android.R.attr.colorAccent))
            contentDescription = context.getString(R.string.download_there)
        }
        val percent = TextView(context).apply { setTextColor(context.themeColorOf(android.R.attr.colorAccent)) }
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        rows[id] = Row(prefix, about, box, there, percent, bar)
        val center = { FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER) }
        return LinearLayout(context).apply {
            orientation = VERTICAL
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(TextView(context).apply {
                        text = title
                        textSize = size
                        setTextColor(context.themeColorOf(android.R.attr.textColorPrimary))
                    })
                    addView(about)
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(FrameLayout(context).apply {
                    addView(box, center())
                    addView(there, FrameLayout.LayoutParams(context.dp(24f), context.dp(24f), Gravity.CENTER))
                    addView(percent, center())
                }, LayoutParams(context.dp(52f), context.dp(44f)))
            })
            addView(bar)
            setOnClickListener { if (box.visibility == View.VISIBLE) box.toggle() }
        }
    }

    /** Those ticked that can be downloaded now */
    val selected: List<String>
        get() = ids.filter { id -> id in ticks && Downloads.state(context, id).let { it == Downloads.State.Missing || it is Downloads.State.Failed } }

    val selectedBytes: Long get() = selected.sumOf { items.getValue(it).bytes }

    /** The names of those ticked */
    val selectedNames: List<String> get() = selected.map { items.getValue(it).name }

    fun show() {
        for ((id, row) in rows) {
            val state = Downloads.state(context, id)
            val open = state == Downloads.State.Missing || state is Downloads.State.Failed
            val working = state as? Downloads.State.Working
            row.box.setOnCheckedChangeListener(null)
            row.box.visibility = if (open) View.VISIBLE else View.GONE
            row.box.isChecked = id in ticks
            row.box.setOnCheckedChangeListener { _, on ->
                if (on) ticks += id else ticks -= id
                onChange()
            }
            row.there.visibility = if (state == Downloads.State.Installed) View.VISIBLE else View.GONE
            row.percent.visibility = if (working != null) View.VISIBLE else View.GONE
            row.percent.text = working?.overall?.takeIf { it > 0 }?.let { context.getString(R.string.download_percent, (it * 100).toInt()) }.orEmpty()
            row.about.text = when (state) {
                Downloads.State.Installed -> row.prefix
                Downloads.State.Missing -> context.getString(R.string.download_missing, row.prefix, Formatter.formatShortFileSize(context, items.getValue(id).bytes))
                is Downloads.State.Failed -> context.getString(R.string.starter_failed, state.message)
                is Downloads.State.Working -> context.getString(
                    when (state.step) {
                        Downloads.Step.WAITING -> R.string.download_waiting
                        Downloads.Step.DOWNLOADING -> R.string.download_downloading
                        Downloads.Step.ADDING -> R.string.download_adding
                    },
                )
            }
            row.bar.visibility = if (working != null) View.VISIBLE else View.GONE
            row.bar.isIndeterminate = working?.done == null
            working?.done?.let { row.bar.progress = (it * 1000).toInt() }
        }
    }
}
