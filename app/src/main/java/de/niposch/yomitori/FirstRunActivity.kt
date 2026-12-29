package de.niposch.yomitori

import de.niposch.yomitori.anki.AnkiSettings
import de.niposch.yomitori.anki.ConnectAnkiActivity
import de.niposch.yomitori.settings.ActiveProfile
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.settings.preferences
import de.niposch.yomitori.translation.TranslationSettings
import de.niposch.yomitori.translation.TargetLanguage
import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.ActiveLanguage
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.downloads.CoverageView
import de.niposch.yomitori.downloads.DownloadList
import de.niposch.yomitori.downloads.Downloads
import de.niposch.yomitori.downloads.DownloadsActivity

/**
 * Setting Yomitori up in short steps, one on the screen at a time: the language to read and the
 * one it's explained in; its dictionaries, those
 * ticked downloaded and imported with one button; the accessibility service; a sentence to try
 * it on; everything else there is to download, if any of it is missing; and Anki, unless it's
 * connected already.
 * The next steps don't wait for the downloads, which a line under each step follows.
 * [MainActivity] opens it the first time, and later at the step that's still missing.
 */
class FirstRunActivity : Activity() {

    private val dictionaries by lazy { DictionaryDb.get(this) }

    /** The dictionaries of the language chosen in the first step, made anew for another */
    private lateinit var list: DownloadList
    private lateinit var more: DownloadList

    /** Whether there was anything else to download as the setup began */
    private var hasMore = false

    /** Whether Anki wasn't connected as the setup began: its last step tells of it, and it's as well left */
    private var asksAnki = false
    private val changed: () -> Unit = ::downloadChanged

    private var step = STEP_LANGUAGE

    /** Whether the languages to read were chosen, now or before. Until then none is ticked, though Japanese is what's read */
    private var picked = false

    /** Whether the dictionaries show one by one, to choose from, under the set that's ticked */
    private var choosing = false

    /** Whether the service was off when its step showed, so turning it on goes on to the next */
    private var waitingForService = false

    /** The languages set up: those asked for ([EXTRA_LANGUAGES]), else all that are learned */
    private val reading: List<Languages.Reading>
        get() {
            val asked = intent.getStringArrayExtra(EXTRA_LANGUAGES)
            return Languages.reading(this).filter { asked == null || it.language.code in asked }
        }

    private val coverage by lazy { CoverageView(this) }

    /** The default profile, which is what's tried; another one's once a language with its own is chosen */
    private var profile: ActiveProfile.Use? = null

    private fun useDefault() {
        profile?.release()
        profile = ActiveProfile.use(Profiles(this).default)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        useDefault()
        if (savedInstanceState == null && !dictionaries.hasWords()) Languages.preselectSpoken(this)
        picked = savedInstanceState?.getBoolean(KEY_PICKED)
            ?: (intent.getIntExtra(KEY_STEP, STEP_LANGUAGE) != STEP_LANGUAGE || dictionaries.hasWords() || Languages.learned(this).any { !it.isJapanese })
        setContentView(R.layout.activity_first_run)
        findViewById<LinearLayout>(R.id.first_coverage).addView(coverage)
        // Who comes from another app has chosen there, and hasn't seen the languages' step
        if (intent.getIntExtra(KEY_STEP, STEP_LANGUAGE) == STEP_DICTIONARIES) findViewById<LinearLayout>(R.id.first_dictionaries_coverage).addView(CoverageView(this).apply { show(reading) })
        (findViewById<View>(R.id.first_step).parent as View).keepColumn(560)
        listDictionaries(savedInstanceState?.getStringArrayList(KEY_TICKED)?.toSet())
        findViewById<View>(R.id.first_learn).setOnClickListener { Languages.choose(this, fresh = !picked) {
                picked = true
                intent.removeExtra(EXTRA_LANGUAGES)
                useDefault()
                languageChanged()
            } }
        findViewById<View>(R.id.first_speak).setOnClickListener { chooseSpoken() }
        for (id in listOf(R.id.first_learn, R.id.first_speak)) findViewById<View>(id).background = cardBackground()
        findViewById<Button>(R.id.first_language_next).setOnClickListener { show(STEP_DICTIONARIES) }
        choosing = savedInstanceState?.getBoolean(KEY_CHOOSING) ?: false
        findViewById<View>(R.id.first_set).background = cardBackground()
        findViewById<View>(R.id.first_choose).setOnClickListener {
            choosing = !choosing
            showDictionaries()
        }
        findViewById<Button>(R.id.first_download).setOnClickListener {
            if (list.selected.isNotEmpty()) {
                DownloadsActivity.askToNotify(this)
                Downloads.start(this, list.selected)
            }
            goOn()
        }
        hasMore = savedInstanceState?.getBoolean(KEY_MORE) ?: moreToGet()
        asksAnki = savedInstanceState?.getBoolean(KEY_ANKI) ?: !AnkiSettings(this).cardFormat.complete
        // Nothing ticked if it would take mobile data
        val metered = savedInstanceState == null && getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        listMore(if (metered) emptySet() else savedInstanceState?.getStringArrayList(KEY_TICKED)?.toSet())
        // A download that failed: back to the list, which says why
        findViewById<View>(R.id.first_downloads).setOnClickListener { if (Downloads.dictionariesFailed) show(STEP_DICTIONARIES) }
        findViewById<Button>(R.id.first_own_files).setOnClickListener { startActivity(MainActivity.Pages.dictionaries(this)) }
        findViewById<Button>(R.id.first_skip_dictionaries).setOnClickListener { goOn() }
        findViewById<Button>(R.id.first_open_accessibility).setOnClickListener {
            if (YomitoriAccessibilityService.isEnabled(this)) show(STEP_TRY) else AccessibilitySettings.open(this)
        }
        findViewById<Button>(R.id.first_greyed_out).setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage(R.string.first_greyed_out_text)
                .setPositiveButton(R.string.open_app_info) { _, _ ->
                    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        findViewById<Button>(R.id.first_skip_service).setOnClickListener { show(STEP_TRY) }
        findViewById<Button>(R.id.first_done).setOnClickListener { if (steps.last() == STEP_TRY) finish() else show(after(STEP_TRY)) }
        findViewById<Button>(R.id.first_more_download).setOnClickListener {
            // In the background: the home screen and a notification say how far they are
            Downloads.start(this, more.selected)
            afterMore()
        }
        findViewById<Button>(R.id.first_skip_more).setOnClickListener { afterMore() }
        findViewById<Button>(R.id.first_anki_set_up).setOnClickListener { ConnectAnkiActivity.open(this) { if (!isDestroyed) finish() } }
        findViewById<Button>(R.id.first_skip_anki).setOnClickListener { finish() }
        show(savedInstanceState?.getInt(KEY_STEP) ?: intent.getIntExtra(KEY_STEP, STEP_LANGUAGE))
    }

    override fun onResume() {
        super.onResume()
        profile?.resume()
        Downloads.listeners += changed
        if (!Embedded.on && step == STEP_SERVICE && waitingForService && YomitoriAccessibilityService.isEnabled(this)) show(STEP_TRY) else show(step)
    }

    override fun onStop() {
        profile?.release()
        super.onStop()
    }

    override fun onDestroy() {
        profile?.release()
        val before = intent.getIntExtra(EXTRA_BACK_TO, -1)
        if (isFinishing && before >= 0) Profiles(this).default = before
        super.onDestroy()
    }

    override fun onPause() {
        Downloads.listeners -= changed
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_STEP, step)
        outState.putBoolean(KEY_PICKED, picked)
        outState.putBoolean(KEY_CHOOSING, choosing)
        outState.putBoolean(KEY_MORE, hasMore)
        outState.putBoolean(KEY_ANKI, asksAnki)
        outState.putStringArrayList(KEY_TICKED, ArrayList(list.selected + more.selected))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        steps.lastOrNull { it < step }?.let(::show) ?: @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** The steps there are for this phone, in their order. In Kikitori the languages are chosen before, unless it's all set up again */
    private val steps get() = if (Embedded.on) listOfNotNull(STEP_LANGUAGE.takeIf { intent.getIntExtra(KEY_STEP, STEP_LANGUAGE) == STEP_LANGUAGE }, STEP_DICTIONARIES, STEP_MORE.takeIf { hasMore }, STEP_ANKI.takeIf { asksAnki })
    else listOfNotNull(STEP_LANGUAGE, STEP_DICTIONARIES, STEP_SERVICE, STEP_TRY, STEP_MORE.takeIf { hasMore }, STEP_ANKI.takeIf { asksAnki })

    private fun after(step: Int) = steps.first { it > step }

    /** The step after this one, or the end */
    private fun goOn() = steps.firstOrNull { it > step }?.let(::show) ?: finish()

    private fun afterMore() = if (asksAnki) show(STEP_ANKI) else finish()

    private fun downloadChanged() {
        when (step) {
            STEP_DICTIONARIES -> showDictionaries()
            STEP_TRY -> showTry()
            STEP_MORE -> showMore()
        }
        showDownloads()
    }

    private fun show(next: Int) {
        step = next
        for ((i, id) in listOf(R.id.first_step_language, R.id.first_step_dictionaries, R.id.first_step_service, R.id.first_step_try, R.id.first_step_more, R.id.first_step_anki).withIndex()) {
            findViewById<View>(id).visibility = if (i == next) View.VISIBLE else View.GONE
        }
        findViewById<TextView>(R.id.first_step).text = getString(R.string.first_run_step, steps.count { it <= next }, steps.size)
        when (next) {
            STEP_LANGUAGE -> showLanguage()
            STEP_DICTIONARIES -> showDictionaries()
            STEP_SERVICE -> showService()
            STEP_TRY -> showTry()
            STEP_MORE -> showMore()
        }
        showDownloads()
    }

    /** What's read, and what it's explained and translated in */
    private fun showLanguage() {
        findViewById<TextView>(R.id.first_learn_name).text = if (picked) reading.joinToString("\n") { Languages.label(it.language) } else getString(R.string.first_choose_language)
        findViewById<TextView>(R.id.first_speak_name).text = TargetLanguage.of(reading.first().target).name
        coverage.visibility = if (picked) View.VISIBLE else View.GONE
        if (picked) coverage.show(reading)
        findViewById<Button>(R.id.first_language_next).apply {
            isEnabled = picked
            alpha = if (picked) 1f else 0.4f
        }
    }

    private fun chooseSpoken() {
        val languages = TargetLanguage.ALL.filter { target -> reading.size > 1 || target.code != reading.first().language.code }
        AlertDialog.Builder(this)
            .setTitle(R.string.first_speak)
            .setSingleChoiceItems(languages.map { it.name }.toTypedArray(), languages.indexOfFirst { it.code == reading.first().target }) { dialog, which ->
                dialog.dismiss()
                Languages.speak(this, reading, languages[which].code)
                languageChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Other dictionaries for what was chosen, those recommended ticked */
    private fun languageChanged() {
        choosing = false
        listDictionaries(null)
        hasMore = moreToGet()
        listMore(if (getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) emptySet() else null)
        show(STEP_LANGUAGE)
    }

    /** Whether anything besides the dictionaries isn't on the phone */
    private fun moreToGet() = Downloads.others(reading).any { group -> group.ids.none { Downloads.state(this, it) == Downloads.State.Installed } }

    private fun listMore(ticked: Set<String>?) {
        more = DownloadList(this, Downloads.others(reading), ticked ?: Downloads.preselected(this, reading), ::showMore)
        findViewById<LinearLayout>(R.id.first_more_list).apply {
            removeAllViews()
            addView(more)
        }
    }

    private fun listDictionaries(ticked: Set<String>?) {
        list = DownloadList(this, Downloads.dictionaries(reading), ticked ?: Downloads.preselected(this, reading), ::showDictionaries)
        findViewById<LinearLayout>(R.id.first_dictionary_list).apply {
            removeAllViews()
            addView(list)
        }
    }

    private fun showDictionaries() {
        list.show()
        val selected = list.selected
        val own = selected.isNotEmpty() && !Downloads.dictionariesWorking
        // The set in short; once they're on their way or there, or one failed, each of them
        val short = own && !Downloads.dictionariesFailed
        val recommended = selected.toSet() == Downloads.preselected(this, reading).filterTo(HashSet()) { id -> Downloads.dictionaries(reading).any { group -> id in group.ids } }
        findViewById<View>(R.id.first_set).visibility = if (short) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.first_set_title).setText(if (recommended) R.string.first_set_recommended else R.string.first_set_own)
        findViewById<TextView>(R.id.first_set_about).text = if (recommended) getString(if (reading.all { it.language.isJapanese }) R.string.first_set_about else R.string.first_set_about_other) else list.selectedNames.joinToString(", ")
        findViewById<View>(R.id.first_choose).visibility = if (short) View.VISIBLE else View.GONE
        findViewById<ImageView>(R.id.first_choose_arrow).rotation = if (choosing) 180f else 0f
        list.visibility = if (choosing || !short) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.first_download).text =
            if (selected.isEmpty()) getString(R.string.first_run_next) else getString(R.string.starter_download, Formatter.formatShortFileSize(this, list.selectedBytes))
        findViewById<View>(R.id.first_own_files).visibility = if (own) View.VISIBLE else View.GONE
        findViewById<View>(R.id.first_skip_dictionaries).visibility = if (own) View.VISIBLE else View.GONE
    }

    /** What there is besides the dictionaries: translation, and for Japanese the better one, example sentences, grammar */
    private fun showMore() {
        Downloads.offered(this)
        more.show()
        val selected = more.selected
        findViewById<Button>(R.id.first_more_download).text =
            if (selected.isEmpty()) getString(if (asksAnki) R.string.first_run_next else R.string.first_done) else getString(R.string.starter_download, Formatter.formatShortFileSize(this, more.selectedBytes))
        findViewById<View>(R.id.first_skip_more).visibility = if (selected.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showTry() {
        findViewById<TextView>(R.id.first_try_sentence).text = TrySentences.of(ActiveLanguage.current)
        findViewById<Button>(R.id.first_done).setText(if (steps.last() == STEP_TRY) R.string.first_done else R.string.first_run_next)
        val ready = dictionaries.hasWords()
        findViewById<View>(R.id.first_service_off).visibility = if (YomitoriAccessibilityService.isEnabled(this)) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.first_try_text).setText(
            when {
                ready -> R.string.first_try_text
                Downloads.dictionariesWorking -> R.string.first_try_later
                else -> R.string.first_try_none
            },
        )
        // Nothing to try it on before there are words to find: it comes once they're there
        findViewById<View>(R.id.first_try_sentence).visibility = if (ready) View.VISIBLE else View.GONE
    }

    /** How far the downloads are, under every step but the first, whose list says it */
    private fun showDownloads() {
        val working = Downloads.dictionariesWorking
        val failed = Downloads.dictionariesFailed
        val view = findViewById<View>(R.id.first_downloads)
        view.visibility = if (step != STEP_DICTIONARIES && step != STEP_LANGUAGE && (working || failed || dictionaries.hasWords())) View.VISIBLE else View.GONE
        val overall = (Downloads.overall(this) * 100).toInt()
        findViewById<TextView>(R.id.first_status).text = when {
            working -> getString(R.string.first_downloads_working, overall)
            failed -> getString(R.string.first_downloads_failed)
            else -> getString(R.string.first_downloads_done)
        }
        findViewById<ProgressBar>(R.id.first_progress).apply {
            visibility = if (working) View.VISIBLE else View.GONE
            progress = overall
        }
    }

    private fun showService() {
        val on = YomitoriAccessibilityService.isEnabled(this)
        waitingForService = !on
        findViewById<TextView>(R.id.first_service_text).setText(if (on) R.string.first_service_on else R.string.first_service_text)
        findViewById<Button>(R.id.first_open_accessibility).setText(if (on) R.string.first_run_next else R.string.first_open_settings)
        val others = if (on) View.GONE else View.VISIBLE
        findViewById<View>(R.id.first_greyed_out).visibility = others
        findViewById<View>(R.id.first_skip_service).visibility = others
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        }
    }

    companion object {
        const val STEP_LANGUAGE = 0
        const val STEP_DICTIONARIES = 1
        const val STEP_SERVICE = 2
        const val STEP_TRY = 3
        private const val STEP_MORE = 4
        private const val STEP_ANKI = 5

        /** The profile that's the default one again once this is closed: a language set up for another app's text ([LookUpTextActivity]) isn't what's read elsewhere */
        const val EXTRA_BACK_TO = "back_to"

        /** The codes of the languages to set up, rather than all that are learned */
        const val EXTRA_LANGUAGES = "languages"
        private const val KEY_STEP = "step"
        private const val KEY_TICKED = "ticked"
        private const val KEY_CHOOSING = "choosing"
        private const val KEY_PICKED = "picked"
        private const val KEY_MORE = "more"
        private const val KEY_ANKI = "anki"

        /** [languages]: just those of the ones learned; null for all */
        fun intent(context: Context, step: Int = STEP_LANGUAGE, languages: List<Language>? = null): Intent = Intent(context, FirstRunActivity::class.java).putExtra(KEY_STEP, step)
            .putExtra(EXTRA_LANGUAGES, languages?.map { it.code }?.toTypedArray())
    }
}
