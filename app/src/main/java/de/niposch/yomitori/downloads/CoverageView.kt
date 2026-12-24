package de.niposch.yomitori.downloads

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import de.niposch.yomitori.R
import de.niposch.yomitori.dictionary.NativeDictionaries
import de.niposch.yomitori.dp
import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.themeColorOf

/**
 * How much of the languages learned is explained in the user's main language: a bar for each, how much
 * that is in words, and that English fills the gaps. Nothing for who has everything explained in English.
 */
@SuppressLint("ViewConstructor")
class CoverageView(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
    }

    fun show(reading: List<Languages.Reading>) {
        removeAllViews()
        val known = reading.mapNotNull { each -> NativeDictionaries.coverage(each.language.code, each.target)?.let { each to it } }
        visibility = if (known.isEmpty()) GONE else VISIBLE
        for ((each, percent) in known) addView(LinearLayout(context).apply {
            orientation = VERTICAL
            isFocusable = true
            addView(TextView(context).apply {
                text = context.getString(R.string.coverage_pair, Languages.english(each.language), Languages.english(each.target))
                setTextColor(context.themeColorOf(android.R.attr.textColorPrimary))
            })
            addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                progress = percent
                progressTintList = ColorStateList.valueOf(context.themeColorOf(android.R.attr.colorAccent))
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            addView(TextView(context).apply { setText(level(percent)) })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = context.dp(12f) })
        val main = known.map { (each, _) -> each.target }.distinct().joinToString(", ", transform = Languages::english)
        if (known.isNotEmpty()) addView(TextView(context).apply { text = context.getString(R.string.coverage_about, main) })
    }

    private fun level(percent: Int) = when {
        percent >= 85 -> R.string.coverage_nearly_all
        percent >= 65 -> R.string.coverage_most
        percent >= 40 -> R.string.coverage_half
        percent > 0 -> R.string.coverage_some
        else -> R.string.coverage_none
    }
}
