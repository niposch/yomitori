package de.niposch.yomitori

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import de.niposch.yomitori.settings.profilePreferences

/** What the overlay's icons do, by the round button: a name and a line about each, for its menu and the Scanner page */
enum class ScannerButton(val icon: Int, val label: Int, val about: Int) {
    TRANSLATE(R.drawable.ic_translate, R.string.translate_screen, R.string.about_translate),
    FURIGANA(R.drawable.ic_furigana, R.string.furigana_button, R.string.about_furigana),
    BRACKETS(R.drawable.ic_word_brackets, R.string.words_button, R.string.about_brackets),
    READ_AGAIN(R.drawable.ic_capture_again, R.string.capture_again, R.string.about_capture_again),
    SAVE(R.drawable.ic_saved_screens, R.string.save_screen, R.string.about_save),
    MARKS(R.drawable.ic_marks, R.string.marks_button, R.string.about_marks),
    OCR_ONLY(R.drawable.ic_ocr_only, R.string.ocr_only, R.string.about_ocr_only),
    STATS(R.drawable.ic_stats, R.string.stats_button, R.string.about_stats),
    LANGUAGE(R.drawable.ic_language, R.string.language_button, R.string.about_language),
    PROFILE(R.drawable.ic_profile, R.string.profile_button, R.string.about_profile),
}

/** How the overlay looks and is used, as the Scanner page sets it; each profile has its own, with the overlay's other settings */
class ScannerSettings(context: Context) {
    private val prefs = context.profilePreferences(LookupActivity.PREFS)
    private val shared = context.getSharedPreferences("scan_effect", Context.MODE_PRIVATE)

    /** A faint line under the text that was found */
    var underline: Boolean
        get() = prefs.getBoolean("underline_found", true)
        set(value) = prefs.edit().putBoolean("underline_found", value).apply()

    /**
     * Dots sparkle over the screen as it's scanned; the glow round it is there either way. One for
     * every profile, unlike the others: turned off, they'd still come up in another language's app
     */
    var sparkle: Boolean
        get() = shared.getBoolean("sparkle", true)
        set(value) = shared.edit().putBoolean("sparkle", value).apply()

    /** Holding text translates its box; else it selects the word under the finger, as elsewhere on Android */
    var holdTranslates: Boolean
        get() = prefs.getBoolean("hold_translates", false)
        set(value) = prefs.edit().putBoolean("hold_translates", value).apply()

    /** The icons beside the round button; all of them are in its menu */
    var bar: Set<ScannerButton>
        get() = prefs.getStringSet("bar", null)?.let { names -> ScannerButton.entries.filterTo(LinkedHashSet()) { it.name in names } } ?: DEFAULT_BAR
        set(value) = prefs.edit().putStringSet("bar", value.mapTo(HashSet()) { it.name }).apply()

    private companion object {
        val DEFAULT_BAR = setOf(ScannerButton.TRANSLATE, ScannerButton.FURIGANA, ScannerButton.LANGUAGE)
    }
}

/** [button]'s icon, name and what it does, side by side; its name says if it's [on] */
fun scannerButtonText(context: Context, button: ScannerButton, on: Boolean = false): View {
    val dp = context.resources.displayMetrics.density
    return LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        val color = TextView(context).textColors
        addView(ImageView(context).apply {
            setImageResource(button.icon)
            imageTintList = color
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams((24 * dp).toInt(), (24 * dp).toInt()).apply { marginEnd = (16 * dp).toInt() })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = context.getString(button.label).let { if (on) context.getString(R.string.more_on, it) else it }
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(context).apply { setText(button.about) })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }
}
