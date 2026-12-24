package de.niposch.yomitori.share

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.niposch.yomitori.R
import de.niposch.yomitori.anki.WrapLayout
import de.niposch.yomitori.cardBackground
import de.niposch.yomitori.dp
import de.niposch.yomitori.settings.profilePreferences
import de.niposch.yomitori.themeColorOf

/**
 * The panel's Share menu: which text (the word, its sentence, the box or all boxes, the
 * selection, the translation) and where it goes: the clipboard, Android's share sheet, or a share
 * target. Which text it starts with, and the places and their order, are the user's
 * ([ShareTargets.edit]), changed from the menu itself or in the settings.
 */
object ShareMenu {
    /** The texts it can start with; a selection made by hand comes before any of them */
    enum class Start(val label: Int) {
        WORD(R.string.scope_word),
        SENTENCE(R.string.scope_sentence),
        BOX(R.string.scope_box),
        TRANSLATION(R.string.scope_translation),
    }

    private const val KEY_START = "start"

    fun start(context: Context): Start =
        context.profilePreferences(ShareTargets.PREFS).getString(KEY_START, null)?.let { name -> Start.entries.firstOrNull { it.name == name } } ?: Start.SENTENCE

    fun setStart(context: Context, start: Start) {
        context.profilePreferences(ShareTargets.PREFS).edit().putString(KEY_START, start.name).apply()
    }

    /**
     * A text the menu offers, e.g. "Sentence" and the sentence. One with [fetch] is offered without
     * its text, and asks [fetch] for it when it's chosen (the translation, translated then).
     */
    class Scope(val label: String, var text: String, val fetch: ((onText: (Result<String>) -> Unit) -> Unit)? = null)

    /** [restart] opens it anew, starting with what it's now set to */
    fun show(activity: Activity, scopes: List<Scope>, chosen: Int, restart: () -> Unit) {
        val offered = scopes.filter { it.text.isNotBlank() || it.fetch != null }.distinctBy { it.text.ifBlank { it } }
        if (offered.none { it.text.isNotBlank() }) return
        val wanted = scopes.getOrNull(chosen)
        var scope = offered.firstOrNull { it === wanted } ?: offered.firstOrNull { it.text == wanted?.text } ?: offered[0]
        val wide = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        lateinit var dialog: AlertDialog
        /** The menu once more, as it's been changed to, with the same text chosen */
        fun again() = show(activity, scopes, scopes.indexOf(scope), restart)

        val preview = TextView(activity).apply {
            maxLines = if (wide) 2 else 4
            ellipsize = TextUtils.TruncateAt.END
            textSize = 15f
            setTextColor(activity.themeColorOf(android.R.attr.textColorSecondary))
            setPadding(activity.dp(4f), activity.dp(12f), activity.dp(4f), activity.dp(12f))
        }
        val tiles = TileGrid(activity)
        fun showScope() {
            val shown = scope
            preview.text = shown.text.ifBlank { activity.getString(R.string.translation_translating) }
            for (i in 0 until tiles.childCount) tiles.getChildAt(i).apply { isEnabled = shown.text.isNotBlank(); alpha = if (isEnabled) 1f else 0.4f }
            if (shown.text.isBlank()) shown.fetch?.invoke { result ->
                result.onSuccess { shown.text = it }
                if (!dialog.isShowing || scope !== shown) return@invoke
                result.fold(
                    { showScope() },
                    { preview.text = activity.getString(R.string.translation_failed, it.message ?: it.javaClass.simpleName) },
                )
            }
        }
        for (target in ShareTargets.menu(activity)) tiles.addView(tile(activity, target).apply {
            setOnClickListener {
                dialog.dismiss()
                when (target.type) {
                    ShareTarget.COPY.type -> copy(activity, scope.text)
                    ShareTarget.SHEET.type -> ShareTargets.shareSheet(activity, scope.text)
                    else -> ShareTargets.send(activity, target, scope.text)
                }
            }
            // The short way to its prompt
            if (!target.own) setOnLongClickListener {
                dialog.dismiss()
                ShareTargets.change(activity, target) { again() }
                true
            }
        })
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(20f), activity.dp(if (wide) 14f else 20f), activity.dp(20f), activity.dp(4f))
            addView(chips(activity, offered.map { it.label }, offered.indexOf(scope)) {
                scope = offered[it]
                showScope()
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(preview)
            addView(tiles, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        dialog = AlertDialog.Builder(activity)
            // Whatever doesn't fit is scrolled to, and Cancel stays in sight
            .setView(ScrollView(activity).apply { addView(content) })
            .setNeutralButton(R.string.share_customize) { _, _ ->
                val before = start(activity)
                ShareTargets.edit(activity) { if (start(activity) != before) restart() else again() }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.show()
        showScope()
    }

    /** [labels] next to each other, in as many rows as they need, the [chosen] one in colour; a tap chooses another */
    fun chips(activity: Activity, labels: List<String>, chosen: Int, onChosen: (Int) -> Unit): ViewGroup = WrapLayout(activity).apply {
        spacing = activity.dp(6f)
        fun mark(which: Int) {
            for (i in 0 until childCount) (getChildAt(i) as TextView).apply {
                isSelected = i == which
                setTextColor(if (isSelected) activity.getColor(R.color.brand_ink) else activity.themeColorOf(android.R.attr.textColorPrimary))
                background = activity.cardBackground(20f, if (isSelected) R.color.brand_yellow else R.color.look_card)
            }
        }
        labels.forEachIndexed { i, label ->
            addView(TextView(activity).apply {
                text = label
                textSize = 14f
                isSingleLine = true
                gravity = Gravity.CENTER
                minHeight = activity.dp(40f)
                setPadding(activity.dp(12f), 0, activity.dp(12f), 0)
                setOnClickListener {
                    if (isSelected) return@setOnClickListener
                    mark(i)
                    onChosen(i)
                }
            })
        }
        mark(chosen)
    }

    private fun tile(activity: Activity, target: ShareTarget) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(activity.dp(4f), activity.dp(12f), activity.dp(4f), activity.dp(10f))
        background = activity.cardBackground(16f)
        addView(icon(activity, target), LinearLayout.LayoutParams(activity.dp(28f), activity.dp(28f)))
        addView(TextView(activity).apply {
            text = ShareTargets.label(activity, target)
            textSize = 13f
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(activity.themeColorOf(android.R.attr.textColorPrimary))
            setPadding(0, activity.dp(6f), 0, 0)
        })
    }

    /** The icon of the app [target] opens in; for one in the browser, its first letter */
    fun icon(activity: Activity, target: ShareTarget): View {
        val own = when (target.type) {
            ShareTarget.COPY.type -> R.drawable.ic_copy
            ShareTarget.SHEET.type -> R.drawable.ic_share
            else -> null
        }
        val app = if (own == null) ShareTargets.appIcon(activity, target) else null
        return if (own == null && app == null) TextView(activity).apply {
            text = target.name.take(1).uppercase()
            textSize = 15f
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(activity.getColor(R.color.brand_ink))
            background = activity.cardBackground(14f, R.color.brand_yellow)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        } else ImageView(activity).apply {
            if (own != null) {
                setImageResource(own)
                setColorFilter(activity.themeColorOf(android.R.attr.colorAccent))
            } else {
                setImageDrawable(app)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    /** Tiles as wide as each other, in even rows of as many as fit */
    private class TileGrid(context: Context) : ViewGroup(context) {
        private val gap = context.dp(8f)
        private var columns = 1

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val fit = ((width + gap) / (context.dp(LEAST_DP) + gap)).coerceAtLeast(1)
            val rows = (childCount + fit - 1) / fit
            columns = if (rows == 0) 1 else (childCount + rows - 1) / rows
            val each = MeasureSpec.makeMeasureSpec((width - gap * (columns - 1)) / columns, MeasureSpec.EXACTLY)
            var height = 0
            for (first in 0 until childCount step columns) {
                val row = (first until minOf(first + columns, childCount)).map(::getChildAt)
                row.forEach { it.measure(each, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)) }
                val tallest = row.maxOf { it.measuredHeight }
                row.forEach { it.measure(each, MeasureSpec.makeMeasureSpec(tallest, MeasureSpec.EXACTLY)) }
                height += tallest + if (first > 0) gap else 0
            }
            setMeasuredDimension(width, height)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            var y = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val column = i % columns
                if (i > 0 && column == 0) y += getChildAt(i - 1).measuredHeight + gap
                val x = column * (child.measuredWidth + gap)
                child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
            }
        }

        private companion object {
            const val LEAST_DP = 72f
        }
    }

    fun copy(activity: Activity, text: String) {
        activity.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.app_name), text))
        // Android 13+ shows its own clipboard confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(activity, R.string.copied, Toast.LENGTH_SHORT).show()
    }
}
