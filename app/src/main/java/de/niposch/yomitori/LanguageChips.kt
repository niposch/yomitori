package de.niposch.yomitori

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.Languages

/** The languages learned, side by side, the one read now in colour: a tap reads another ([onChosen]). At the end, a way to change which they are. */
class LanguageChips(private val activity: Activity, private val onChosen: (Language) -> Unit) : HorizontalScrollView(activity) {
    private val learned = Languages.learned(activity)
    val several = learned.size > 1

    init {
        isHorizontalScrollBarEnabled = false
        val row = LinearLayout(activity)
        for (language in learned) {
            val current = language == ActiveLanguage.current
            row.chip(language.name, if (current) R.color.brand_yellow else R.color.look_card, current) { if (!current) onChosen(language) }
                .apply { contentDescription = Languages.label(language) }
        }
        row.chip(activity.getString(if (several) R.string.languages_edit else R.string.languages_add), R.color.look_card, false) { HomePanel.changeLanguages(activity) }
        addView(row)
    }

    private fun LinearLayout.chip(name: String, color: Int, current: Boolean, open: () -> Unit) = TextView(activity).apply {
        text = name
        textSize = 15f
        gravity = Gravity.CENTER
        isSelected = current
        minimumHeight = activity.dp(40f)
        if (current) setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (current) activity.getColor(R.color.brand_ink) else activity.themeColorOf(android.R.attr.textColorPrimary))
        setPadding(activity.dp(16f), 0, activity.dp(16f), 0)
        background = activity.cardBackground(20f, color)
        setOnClickListener { open() }
        this@chip.addView(this, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = activity.dp(8f) })
    }
}
