package de.niposch.yomitori

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.Toast
import de.niposch.yomitori.settings.profilePreferences
import de.niposch.yomitori.share.ShareTarget
import de.niposch.yomitori.share.ShareTargets

/** What the lookup sheet's own buttons do */
enum class SheetTool(val label: Int) {
    TRANSLATE(R.string.translate_box),
    COPY(R.string.copy),
    CORRECT(R.string.edit_text),
    SHARE(R.string.share),
}

/** A button at the sheet's top: one of its own, or one that sends the word's sentence straight [To] a share target (ChatGPT, DeepL, an app) */
sealed interface SheetButton {
    val key: String

    data class Own(val tool: SheetTool) : SheetButton {
        override val key get() = tool.name
    }

    data class To(val target: ShareTarget) : SheetButton {
        override val key get() = "to:" + target.name
    }
}

/** Which buttons the sheet has, chosen in its ⋯ or in the Results settings; each profile has its own */
object SheetButtons {
    /** As many as fit beside ⋯ and ✕ */
    private const val MAX = 5
    private const val KEY = "sheet_buttons"

    private fun all(context: Context): List<SheetButton> =
        SheetTool.entries.map { SheetButton.Own(it) } + ShareTargets.load(context).distinctBy { it.name }.map { SheetButton.To(it) }

    fun chosen(context: Context): List<SheetButton> {
        val keys = context.profilePreferences(LookupActivity.PREFS).getStringSet(KEY, null) ?: return SheetTool.entries.map { SheetButton.Own(it) }
        return all(context).filter { it.key in keys }.take(MAX)
    }

    /** Asks which, up to [MAX]; the share targets can be added to from there. [onChanged] after each change. */
    fun choose(activity: Activity, onChanged: () -> Unit = {}) {
        val all = all(activity)
        val keys = chosen(activity).mapTo(LinkedHashSet()) { it.key }
        val names = all.map {
            when (it) {
                is SheetButton.Own -> activity.getString(it.tool.label)
                is SheetButton.To -> activity.getString(R.string.share_to, it.target.name)
            }
        }
        val ticked = BooleanArray(all.size) { all[it].key in keys }
        AlertDialog.Builder(activity)
            .setTitle(R.string.sheet_buttons)
            .setMultiChoiceItems(names.toTypedArray(), ticked) { dialog, which, on ->
                if (on && keys.size >= MAX) {
                    // In the dialog's own list too, which ticks it again otherwise
                    ticked[which] = false
                    (dialog as AlertDialog).listView.setItemChecked(which, false)
                    Toast.makeText(activity, activity.getString(R.string.sheet_buttons_full, MAX), Toast.LENGTH_SHORT).show()
                } else {
                    if (on) keys += all[which].key else keys -= all[which].key
                    activity.profilePreferences(LookupActivity.PREFS).edit().putStringSet(KEY, HashSet(keys)).apply()
                    onChanged()
                }
            }
            .setNeutralButton(R.string.share_add_target) { _, _ -> ShareTargets.edit(activity, onChanged) { choose(activity, onChanged) } }
            .setPositiveButton(R.string.done, null)
            .show()
    }
}
