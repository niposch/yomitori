package de.niposch.yomitori.marks

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import de.niposch.yomitori.R
import de.niposch.yomitori.dp
import de.niposch.yomitori.themeColorOf
import java.text.NumberFormat

/** The words a line of [knownWordsView] counts, which [KnownWordsActivity] lists */
enum class WordGroup(val title: Int, val about: Int, val color: Int? = null, val words: (KnownBreakdown) -> List<KnownBreakdown.Word>) {
    WELL_KNOWN(R.string.known_well, R.string.known_well_about, R.color.known_well, { it.of(Knowledge.WELL_KNOWN) }),
    KNOWN(R.string.known_known, R.string.known_known_about, R.color.known_known, { it.of(Knowledge.KNOWN) }),
    LEARNING(R.string.known_learning, R.string.known_learning_about, R.color.known_learning, { it.of(Knowledge.LEARNING) }),
    NEW(R.string.known_new, R.string.known_new_about, R.color.known_new, { it.of(Knowledge.NEW) }),
    DUE(R.string.known_due, R.string.known_due_about, words = { it.due }),
    RECENT(R.string.known_recent, R.string.known_recent_about, words = { it.recent }),
    HARD(R.string.known_hard, R.string.known_hard_about, words = { it.hard }),
}

/**
 * How many of the words in Anki are known: the number, a bar with a part for each [Knowledge], and a
 * line for each with how many it has, then what's due, begun lately and hard. A line [open]s its words.
 */
fun Context.knownWordsView(breakdown: KnownBreakdown, open: (WordGroup) -> Unit): View = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val numbers = NumberFormat.getIntegerInstance()
    val total = breakdown.words.size
    addView(TextView(context).apply {
        text = resources.getQuantityString(R.plurals.known_count, breakdown.known, numbers.format(breakdown.known))
        setTextAppearance(R.style.Yomitori_Text_Large)
    })
    addView(TextView(context).apply { text = resources.getQuantityString(R.plurals.known_of, total, numbers.format(total)) })
    val groups = WordGroup.entries.map { it to it.words(breakdown).size }
    val parts = groups.filter { (group, count) -> group.color != null && count > 0 }
    addView(LinearLayout(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        background = GradientDrawable().apply { cornerRadius = dp(8f).toFloat() }
        clipToOutline = true
        for ((i, part) in parts.withIndex()) {
            // However few there are, there's something of them to see
            addView(View(context).apply { setBackgroundColor(getColor(part.first.color!!)) }, LinearLayout.LayoutParams(0, MATCH_PARENT, maxOf(part.second.toFloat(), total * 0.015f)).apply {
                if (i > 0) marginStart = dp(2f)
            })
        }
    }, LinearLayout.LayoutParams(MATCH_PARENT, dp(16f)).apply { topMargin = dp(12f); bottomMargin = dp(8f) })
    for ((group, count) in groups) {
        // The four of the bar are always there; the others only with something to say
        if (group.color == null && count == 0) continue
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
            minimumHeight = dp(48f)
            setBackgroundResource(TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
            if (count > 0) setOnClickListener { open(group) }
            addView(View(context).apply {
                if (group.color != null) background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(getColor(group.color)) }
            }, LinearLayout.LayoutParams(dp(12f), dp(12f)).apply { marginEnd = dp(14f) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    setText(group.title)
                    textSize = 16f
                    setTextColor(themeColorOf(android.R.attr.textColorPrimary))
                })
                addView(TextView(context).apply { setText(group.about); textSize = 13f })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                text = numbers.format(count)
                textSize = 18f
                setTextColor(themeColorOf(android.R.attr.textColorPrimary))
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12f); marginEnd = dp(6f) })
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_right)
                alpha = 0.5f
                visibility = if (count > 0) View.VISIBLE else View.INVISIBLE
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(18f), dp(18f)))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
}
