package de.niposch.yomitori

import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.language.ActiveLanguage
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import de.niposch.yomitori.anki.AnkiDroidApi
import de.niposch.yomitori.anki.AnkiSettings
import de.niposch.yomitori.anki.CardFormat
import de.niposch.yomitori.anki.DeckDuplicates
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.FoundUpdates
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.downloads.Downloads
import de.niposch.yomitori.downloads.DownloadsActivity
import de.niposch.yomitori.saved.SavedScreensActivity
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.stats.StatsActivity
import de.niposch.yomitori.update.AppUpdates
import de.niposch.yomitori.update.UpdateActivity
import java.util.concurrent.Executors

/**
 * What the home screen has under its search box while nothing is typed ([SearchActivity]): what
 * needs doing for Yomitori to work, if anything does, each in a card, and the rest of what Yomitori is
 * used for, a tile each. The searches made before follow it.
 */
class HomePanel(private val activity: Activity) {
    private val dictionaries by lazy { DictionaryDb.get(activity) }
    private val anki by lazy { AnkiSettings(activity) }
    private val notices = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val buttonSwitch = Switch(activity).apply {
        setText(R.string.floating_button)
        textSize = 16f
        setPadding(activity.dp(14f), activity.dp(12f), activity.dp(14f), activity.dp(12f))
        background = activity.cardBackground()
    }
    /** Which language is read, and a tap to read another */
    private val languageRow = TextView(activity).apply {
        textSize = 16f
        setTextColor(activity.themeColorOf(android.R.attr.textColorPrimary))
        setPadding(activity.dp(16f), activity.dp(14f), activity.dp(14f), activity.dp(14f))
        setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_chevron_down, 0)
        compoundDrawableTintList = android.content.res.ColorStateList.valueOf(activity.themeColorOf(android.R.attr.textColorSecondary))
        background = activity.cardBackground()
        text = activity.getString(R.string.home_language, Languages.label(ActiveLanguage.current))
        setOnClickListener { changeLanguage(activity) }
    }
    private val duplicatesBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    val view: LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(notices)
        addView(languageRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = activity.dp(8f) })
        addView(LinearLayout(activity).apply {
            // Only Japanese has the lists it's made of
            if (ActiveLanguage.current.isJapanese) tile(R.drawable.ic_kanji, R.string.kanji_title, R.color.look_tile_yellow) { KanjiActivity.intent(activity) }
            tile(R.drawable.ic_translate, R.string.translate_title, R.color.look_tile_teal) { TranslateActivity.intent(activity) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(LinearLayout(activity).apply {
            tile(R.drawable.ic_saved_screens, R.string.home_saved, R.color.look_tile_mint) { Intent(activity, SavedScreensActivity::class.java) }
            tile(R.drawable.ic_lookups, R.string.stats_title, R.color.look_tile_cream) { Intent(activity, StatsActivity::class.java) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = activity.dp(8f) })
        addView(buttonSwitch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = activity.dp(8f) })
        addView(duplicatesBox)
    }

    private fun LinearLayout.tile(icon: Int, label: Int, color: Int, open: () -> Intent) {
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = activity.dp(64f)
            setPadding(activity.dp(16f), 0, activity.dp(12f), 0)
            background = activity.cardBackground(color = color)
            setOnClickListener { activity.startActivity(open()) }
            addView(ImageView(activity).apply {
                setImageResource(icon)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(activity.dp(26f), activity.dp(26f)))
            addView(TextView(activity).apply {
                setText(label)
                textSize = 16f
                maxLines = 2
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(activity.getColor(R.color.look_ink))
                setPadding(activity.dp(12f), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (childCount > 0) marginStart = activity.dp(8f) })
    }

    /** How far the downloads are, while they go */
    private var progress: TextView? = null

    private fun overallDownloaded() = (Downloads.overall(activity) * 100).toInt()

    /** The downloads got further, or are done */
    val downloadsChanged: () -> Unit = {
        if (Downloads.working && Downloads.dictionariesAsked) downloadedHere = true
        val line = progress
        if (Downloads.working && line != null) line.text = activity.getString(R.string.home_downloads_progress, overallDownloaded()) else show()
    }

    /** A newer Yomitori may have been found */
    val updateChanged: () -> Unit = ::show

    /** Whether something still needs doing before Yomitori can look anything up */
    val needsSetup get() = !dictionaries.hasWords(enabledOnly = false)

    fun show() {
        notices.removeAllViews()
        progress = null
        showButtonSwitch()
        if (Downloads.working) {
            notice(R.drawable.ic_download, R.string.downloads_working, activity.getString(R.string.home_downloads_progress, overallDownloaded())) {
                activity.startActivity(Intent(activity, DownloadsActivity::class.java))
            }.also { progress = it.findViewById(R.id.home_card_summary) }
        } else if (downloadedHere && dictionaries.hasWords()) {
            notice(R.drawable.ic_done, R.string.home_downloads_done, activity.getString(R.string.home_downloads_done_summary)) {
                downloadedHere = false
                activity.startActivity(FirstRunActivity.intent(activity, FirstRunActivity.STEP_TRY))
            }
        }
        if (needsSetup && !Downloads.dictionariesWorking) {
            notice(R.drawable.ic_warning, R.string.home_dictionaries, activity.getString(R.string.home_dictionaries_summary)) {
                activity.startActivity(FirstRunActivity.intent(activity, FirstRunActivity.STEP_DICTIONARIES))
            }
        }
        if (!YomitoriAccessibilityService.isEnabled(activity)) {
            notice(R.drawable.ic_warning, R.string.home_service, activity.getString(R.string.home_service_summary)) {
                activity.startActivity(FirstRunActivity.intent(activity, FirstRunActivity.STEP_SERVICE))
            }
        } else if (!runsInBackground(activity)) {
            // With the service on, a phone that may stop Yomitori would switch it off again
            notice(R.drawable.ic_warning, R.string.home_background, activity.getString(R.string.home_background_summary)) {
                activity.startActivity(MainActivity.Pages.setup(activity))
            }
        }
        // Once, for who set Yomitori up before there was all of this
        val new = if (needsSetup || Downloads.working) emptyList() else Downloads.new(activity)
        if (new.isNotEmpty()) {
            val names = Downloads.items(activity).filterKeys { it in new }.values.joinToString(", ") { it.name }
            notice(R.drawable.ic_download, R.string.home_more, names) { activity.startActivity(Intent(activity, DownloadsActivity::class.java)) }
        }
        if (YomitoriAccessibilityService.instance?.hasAndroidButton() == true) {
            notice(R.drawable.ic_warning, R.string.home_android_button, activity.getString(R.string.home_android_button_summary)) {
                activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        AppUpdates.found(activity)?.let { update ->
            notice(R.drawable.ic_download, R.string.update_title, activity.getString(R.string.update_found, update.versionName)) {
                activity.startActivity(Intent(activity, UpdateActivity::class.java))
            }
        }
        val updates = FoundUpdates(activity).pending(dictionaries.dictionaries()).size
        if (updates > 0) {
            notice(R.drawable.ic_download, R.string.page_dictionaries, activity.resources.getQuantityString(R.plurals.settings_summary_updates, updates, updates)) {
                activity.startActivity(MainActivity.Pages.dictionaries(activity))
            }
        }
        showDuplicates()
    }

    /** Yomitori's button over other apps, on or off; with the service off, turning it on leads to that */
    private fun showButtonSwitch() {
        val enabled = YomitoriAccessibilityService.isEnabled(activity)
        buttonSwitch.setOnCheckedChangeListener(null)
        buttonSwitch.isChecked = enabled && FloatingButton.isShown(activity)
        buttonSwitch.setOnCheckedChangeListener { _, on ->
            FloatingButton.setShown(activity, on)
            if (on && !enabled) activity.startActivity(FirstRunActivity.intent(activity, FirstRunActivity.STEP_SERVICE))
        }
    }

    private fun notice(icon: Int, title: Int, summary: String, open: () -> Unit): View =
        activity.noticeCard(icon, activity.getString(title), summary, open).also { notices.addView(it, below()) }

    private fun below() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = activity.dp(8f) }

    /** The cards' deck's duplicates as last found ([checkDuplicates]), with the card format they were found for */
    private var duplicates: Pair<CardFormat, List<DeckDuplicates.Duplicate>>? = null

    private var checkingDuplicates = false

    /**
     * Asks Anki for the cards' deck's duplicates ([DeckDuplicates]), off the main thread, each
     * time the home screen shows, and shows the warning if there are any. When Anki can't be
     * reached, the warning stays as it was, and nothing is said.
     */
    fun checkDuplicates() {
        val format = anki.cardFormat
        if (!format.complete || checkingDuplicates) return
        checkingDuplicates = true
        ankiChecks.execute {
            val found = runCatching { DeckDuplicates.find(anki.client(DUPLICATES_TIMEOUT_MS), format) }
            activity.runOnUiThread {
                checkingDuplicates = false
                if (activity.isDestroyed) return@runOnUiThread
                found.fold({ duplicates = format to it }, { Log.i(TAG, "No duplicate check: ${it.message}") })
                showDuplicates()
            }
        }
    }

    /**
     * The home screen's warning: the words with more than one note in the cards' deck, as last
     * found for the card format as it is, a tap listing them; none while all of them were hidden.
     */
    private fun showDuplicates() {
        val box = duplicatesBox
        box.removeAllViews()
        val (format, all) = duplicates?.takeIf { it.first == anki.cardFormat } ?: run {
            box.visibility = View.GONE
            return
        }
        box.visibility = if (DeckDuplicates.unseen(all, hiddenDuplicates()).isEmpty()) View.GONE else View.VISIBLE
        if (box.visibility == View.GONE) return
        val words = all.take(DUPLICATES_NAMED).joinToString("、", transform = ::duplicateLabel) + if (all.size > DUPLICATES_NAMED) "…" else ""
        box.addView(activity.noticeCard(
            R.drawable.ic_warning, activity.getString(R.string.home_duplicates, format.deck),
            activity.resources.getQuantityString(R.plurals.home_duplicates_summary, all.size, all.size, words),
        ) { listDuplicates(format.deck, all) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = activity.dp(8f) })
    }

    /** A duplicate's word, with its context if it has one */
    private fun duplicateLabel(duplicate: DeckDuplicates.Duplicate) =
        if (duplicate.context.isEmpty()) duplicate.word else activity.getString(R.string.duplicates_with_context, duplicate.word, duplicate.context)

    /**
     * The duplicates, each with how many notes it has: a tap shows its notes in Anki, Show all
     * shows all of them; Hide hides the warning until another duplicate (or note of one) comes.
     */
    private fun listDuplicates(deck: String, all: List<DeckDuplicates.Duplicate>) {
        val items = all.map { duplicateLabel(it) + " · " + activity.resources.getQuantityString(R.plurals.duplicates_notes, it.ids.size, it.ids.size) }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.duplicates_title, deck))
            .setItems(items.toTypedArray()) { _, which -> browseNotes(all[which].ids) }
            .setNeutralButton(R.string.duplicates_browse_all) { _, _ -> browseNotes(all.flatMap { it.ids }) }
            .setNegativeButton(R.string.duplicates_hide) { _, _ ->
                duplicatesPrefs().edit().putStringSet(hiddenKey(), all.flatMap { it.ids }.mapTo(HashSet(), Long::toString)).apply()
                showDuplicates()
                Toast.makeText(activity, R.string.duplicates_hidden, Toast.LENGTH_LONG).show()
            }
            .setPositiveButton(R.string.duplicates_close, null)
            .show()
    }

    /**
     * Notes [ids] in Anki's card browser: AnkiDroid's when it's on this phone and reached directly
     * or at this phone's address, AnkiConnect's guiBrowse otherwise (as a result's ＋ Anki does).
     */
    private fun browseNotes(ids: List<Long>) {
        val query = "nid:" + ids.joinToString(",")
        val local = anki.ankiDroid || runCatching { Uri.parse(anki.url).host }.getOrNull() in setOf("127.0.0.1", "localhost")
        ankiChecks.execute {
            if (local && AnkiDroidApi.browse(activity, query, ids.first())) return@execute
            runCatching { anki.client().guiBrowse(query) }.exceptionOrNull()?.let { error ->
                activity.runOnUiThread { Toast.makeText(activity, activity.getString(R.string.anki_unreachable, error.message ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show() }
            }
        }
    }

    /** Where hidden duplicates are kept, apart from the settings and their backup */
    private fun duplicatesPrefs() = activity.getSharedPreferences(DUPLICATES_PREFS, Context.MODE_PRIVATE)

    /** The settings profile's hidden duplicates' key: each profile has its own cards' deck */
    private fun hiddenKey() = KEY_HIDDEN_DUPLICATES + activity.activeProfile()

    /** The notes of the duplicates last hidden */
    private fun hiddenDuplicates(): Set<Long> =
        duplicatesPrefs().getStringSet(hiddenKey(), null).orEmpty().mapNotNullTo(HashSet(), String::toLongOrNull)

    companion object {
        /** Asks for the language to read, and shows [activity] anew with it; one without dictionaries yet is set up first */
        fun changeLanguage(activity: Activity) = Languages.choose(activity) { language, new ->
            if (language == ActiveLanguage.current && !new) return@choose
            Languages.learn(activity, language)
            // Home once more, with that language's settings
            activity.startActivity(Intent(activity, SearchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            if (new) activity.startActivity(FirstRunActivity.intent(activity, FirstRunActivity.STEP_DICTIONARIES))
        }

        private const val TAG = "YomitoriHome"

        /** Dictionaries were downloaded since Yomitori was opened: the home screen offers to try it */
        private var downloadedHere = false

        /** Asking Anki for the cards' deck's duplicates */
        private val ankiChecks = Executors.newSingleThreadExecutor()

        /** Long enough to read a deck of thousands of notes */
        private const val DUPLICATES_TIMEOUT_MS = 30_000

        /** The duplicates the warning names; the list has all of them */
        private const val DUPLICATES_NAMED = 5

        private const val DUPLICATES_PREFS = "deck_duplicates"
        private const val KEY_HIDDEN_DUPLICATES = "hidden_"

        /**
         * Whether Android lets Yomitori run in the background: no battery optimisation for it, and not
         * restricted. Phones' own savers (realme's "Allow background activity") can't be asked.
         */
        fun runsInBackground(context: Context): Boolean =
            context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) &&
                !context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
    }
}
