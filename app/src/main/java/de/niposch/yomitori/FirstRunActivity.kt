package de.niposch.yomitori

import de.niposch.yomitori.settings.ActiveProfile
import de.niposch.yomitori.settings.Profiles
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
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.downloads.DownloadList
import de.niposch.yomitori.downloads.Downloads
import de.niposch.yomitori.downloads.DownloadsActivity

/**
 * Setting Yomitori up, in four short steps, one on the screen at a time: the language to read and
 * the one it's explained in; its dictionaries, those
 * ticked downloaded and imported with one button; the accessibility service; a sentence to try
 * it on, after which the rest for offline use downloads in the background, if it stays ticked.
 * The next steps don't wait for the downloads, which a line under each step follows.
 * [MainActivity] opens it the first time, and later at the step that's still missing.
 */
class FirstRunActivity : Activity() {

    private val dictionaries by lazy { DictionaryDb.get(this) }

    /** The dictionaries of the language chosen in the first step, made anew for another */
    private lateinit var list: DownloadList
    private val changed: () -> Unit = ::downloadChanged

    private val extras by lazy { findViewById<CheckBox>(R.id.first_extras) }

    private var step = STEP_LANGUAGE

    /** Whether the dictionaries show one by one, to choose from, under the set that's ticked */
    private var choosing = false

    /** Whether the service was off when its step showed, so turning it on goes on to the next */
    private var waitingForService = false

    /** The default profile, which is what's set up; another one's once a language with its own is chosen */
    private var profile: ActiveProfile.Use? = null

    private fun useDefault() {
        profile?.release()
        profile = ActiveProfile.use(Profiles(this).default)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        useDefault()
        setContentView(R.layout.activity_first_run)
        (findViewById<View>(R.id.first_step).parent as View).keepColumn(560)
        listDictionaries(savedInstanceState?.getStringArrayList(KEY_TICKED)?.toSet())
        findViewById<View>(R.id.first_learn).setOnClickListener { Languages.choose(this) { language, _ -> learn(language) } }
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
            show(STEP_SERVICE)
        }
        // Ticked unless it would take mobile data
        extras.isChecked = savedInstanceState?.getBoolean(KEY_EXTRAS) ?: !getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        // A download that failed: back to the list, which says why
        findViewById<View>(R.id.first_downloads).setOnClickListener { if (Downloads.dictionariesFailed) show(STEP_DICTIONARIES) }
        findViewById<Button>(R.id.first_own_files).setOnClickListener { startActivity(MainActivity.Pages.dictionaries(this)) }
        findViewById<Button>(R.id.first_skip_dictionaries).setOnClickListener { show(STEP_SERVICE) }
        findViewById<Button>(R.id.first_open_accessibility).setOnClickListener {
            if (YomitoriAccessibilityService.isEnabled(this)) show(STEP_TRY) else open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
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
        findViewById<Button>(R.id.first_done).setOnClickListener {
            // In the background: the home screen and a notification say how far they are
            if (extras.visibility == View.VISIBLE && extras.isChecked) Downloads.start(this, missingExtras())
            finish()
        }
        show(savedInstanceState?.getInt(KEY_STEP) ?: intent.getIntExtra(KEY_STEP, STEP_LANGUAGE))
    }

    override fun onResume() {
        super.onResume()
        profile?.resume()
        Downloads.listeners += changed
        if (step == STEP_SERVICE && waitingForService && YomitoriAccessibilityService.isEnabled(this)) show(STEP_TRY) else show(step)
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
        outState.putBoolean(KEY_CHOOSING, choosing)
        outState.putBoolean(KEY_EXTRAS, extras.isChecked)
        outState.putStringArrayList(KEY_TICKED, ArrayList(list.selected))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (step > STEP_LANGUAGE) show(step - 1) else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun downloadChanged() {
        when (step) {
            STEP_DICTIONARIES -> showDictionaries()
            STEP_TRY -> showTry()
        }
        showDownloads()
    }

    private fun show(next: Int) {
        step = next
        for ((i, id) in listOf(R.id.first_step_language, R.id.first_step_dictionaries, R.id.first_step_service, R.id.first_step_try).withIndex()) {
            findViewById<View>(id).visibility = if (i == next) View.VISIBLE else View.GONE
        }
        findViewById<TextView>(R.id.first_step).text = getString(R.string.first_step, next + 1, STEPS)
        when (next) {
            STEP_LANGUAGE -> showLanguage()
            STEP_DICTIONARIES -> showDictionaries()
            STEP_SERVICE -> showService()
            STEP_TRY -> showTry()
        }
        showDownloads()
    }

    /** What's read, and what it's explained and translated in */
    private fun showLanguage() {
        findViewById<TextView>(R.id.first_learn_name).text = Languages.label(ActiveLanguage.current)
        findViewById<TextView>(R.id.first_speak_name).text = TargetLanguage.of(TranslationSettings(this).target).name
    }

    private fun learn(language: Language) {
        Languages.startWith(this, language)
        useDefault()
        languageChanged()
    }

    private fun chooseSpoken() {
        val settings = TranslationSettings(this)
        val languages = TargetLanguage.ALL.filter { it.code != ActiveLanguage.current.code }
        AlertDialog.Builder(this)
            .setTitle(R.string.first_speak)
            .setSingleChoiceItems(languages.map { it.name }.toTypedArray(), languages.indexOfFirst { it.code == settings.target }) { dialog, which ->
                dialog.dismiss()
                settings.target = languages[which].code
                languageChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Other dictionaries for what was chosen, those recommended ticked */
    private fun languageChanged() {
        choosing = false
        listDictionaries(null)
        showLanguage()
    }

    private fun listDictionaries(ticked: Set<String>?) {
        list = DownloadList(this, Downloads.dictionaries(this), ticked ?: Downloads.preselected(this), ::showDictionaries)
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
        val recommended = selected.toSet() == Downloads.preselected(this).filterTo(HashSet()) { id -> Downloads.dictionaries(this).any { group -> id in group.ids } }
        findViewById<View>(R.id.first_set).visibility = if (short) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.first_set_title).setText(if (recommended) R.string.first_set_recommended else R.string.first_set_own)
        findViewById<TextView>(R.id.first_set_about).text = if (recommended) getString(if (ActiveLanguage.current.isJapanese) R.string.first_set_about else R.string.first_set_about_other) else list.selectedNames.joinToString(", ")
        findViewById<View>(R.id.first_choose).visibility = if (short) View.VISIBLE else View.GONE
        findViewById<ImageView>(R.id.first_choose_arrow).rotation = if (choosing) 180f else 0f
        list.visibility = if (choosing || !short) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.first_download).text =
            if (selected.isEmpty()) getString(R.string.first_next) else getString(R.string.starter_download, Formatter.formatShortFileSize(this, list.selectedBytes))
        findViewById<View>(R.id.first_own_files).visibility = if (own) View.VISIBLE else View.GONE
        findViewById<View>(R.id.first_skip_dictionaries).visibility = if (own) View.VISIBLE else View.GONE
    }

    /** What Yomitori can use offline besides the dictionaries, and isn't on the phone or on its way */
    private fun missingExtras(): Set<String> = Downloads.others().flatMap { it.ids }.filterTo(LinkedHashSet()) { it in Downloads.preselected(this) }

    private fun showTry() {
        findViewById<TextView>(R.id.first_try_sentence).text = TrySentences.of(ActiveLanguage.current)
        val missing = missingExtras()
        extras.visibility = if (missing.isEmpty()) View.GONE else View.VISIBLE
        val items = Downloads.items(this).filterKeys { it in missing }.values
        extras.text = getString(R.string.first_extras, items.joinToString(", ") { it.name }, Formatter.formatShortFileSize(this, items.sumOf { it.bytes }))
        val ready = dictionaries.hasDictionaries()
        findViewById<View>(R.id.first_service_off).visibility = if (YomitoriAccessibilityService.isEnabled(this)) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.first_try_text).setText(
            when {
                ready -> R.string.first_try_text
                Downloads.dictionariesWorking -> R.string.first_try_later
                else -> R.string.first_try_none
            },
        )
        findViewById<View>(R.id.first_try_sentence).alpha = if (ready) 1f else 0.4f
    }

    /** How far the downloads are, under every step but the first, whose list says it */
    private fun showDownloads() {
        val working = Downloads.dictionariesWorking
        val failed = Downloads.dictionariesFailed
        val view = findViewById<View>(R.id.first_downloads)
        view.visibility = if (step != STEP_DICTIONARIES && step != STEP_LANGUAGE && (working || failed || dictionaries.hasDictionaries())) View.VISIBLE else View.GONE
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
        findViewById<Button>(R.id.first_open_accessibility).setText(if (on) R.string.first_next else R.string.first_open_settings)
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
        private const val STEPS = 4

        /** The profile that's the default one again once this is closed: a language set up for another app's text ([LookUpTextActivity]) isn't what's read elsewhere */
        const val EXTRA_BACK_TO = "back_to"
        private const val KEY_STEP = "step"
        private const val KEY_TICKED = "ticked"
        private const val KEY_CHOOSING = "choosing"
        private const val KEY_EXTRAS = "extras"

        fun intent(context: Context, step: Int = STEP_LANGUAGE): Intent = Intent(context, FirstRunActivity::class.java).putExtra(KEY_STEP, step)
    }
}
