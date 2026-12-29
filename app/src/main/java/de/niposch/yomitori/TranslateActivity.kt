package de.niposch.yomitori

import de.niposch.yomitori.settings.languageName
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.LanguageGuess
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.niposch.yomitori.audio.AudioPlayer
import de.niposch.yomitori.audio.AudioSettings
import de.niposch.yomitori.settings.ActiveProfile
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.translation.TargetLanguage
import de.niposch.yomitori.translation.TranslateDirection
import de.niposch.yomitori.translation.TranslationHistory
import de.niposch.yomitori.translation.TranslationServices
import de.niposch.yomitori.translation.TranslationSettings
import de.niposch.yomitori.translation.Translations
import java.util.concurrent.Executors

/**
 * Translate, as DeepL's app does: text typed, pasted, selected in another app ("Yomitori translate"
 * in its selection menu, which can also put the translation in its place), shared, or sent with
 * Android's Translate, between Japanese and one other language, either way as the text tells
 * ([TranslateDirection]), translated once typing pauses. With the services in their order, or
 * each one's translation at once. Japanese can be heard and its words looked up (on the search
 * page, with furigana). A picture, picked or photographed, opens in the overlay, read with OCR
 * and translated over each box as the screen is. What was translated is kept to go back to
 * ([TranslationHistory]).
 */
class TranslateActivity : Activity() {
    private lateinit var input: EditText
    private lateinit var direction: Button
    private lateinit var swap: View
    private lateinit var listen: View
    private lateinit var lookUp: View
    private lateinit var compare: CheckBox
    private lateinit var results: LinearLayout
    private lateinit var historyView: LinearLayout
    private lateinit var scroll: ScrollView

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(3)
    private val dp by lazy { resources.displayMetrics.density }
    private val translateSoon = Runnable { translate() }
    private val player by lazy { AudioPlayer(this) }
    private val history by lazy { de.niposch.yomitori.settings.TranslationHistory(this) }
    private val secondary by lazy { themeColor(android.R.attr.textColorSecondary) }

    /** Tells a translation's answer from an older one's */
    private var generation = 0

    /** While Yomitori puts text in the box itself, which isn't typing */
    private var settingText = false

    /** The text this visit put in the history last, which typing on from (or back to) replaces */
    private var remembered: String? = null

    /** The first translation shown, which ⇄ turns around */
    private var firstTranslation: String? = null

    /** Another app's selection that can be replaced by its translation (PROCESS_TEXT, not read-only) */
    private var replaceable = false

    /** The profile in use when the page was opened, for as long as it's open */
    private lateinit var profile: ActiveProfile.Use

    override fun onNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        profile = ActiveProfile.use(activeProfile())
        setTitle(R.string.translate_title)
        val pad = (16 * dp).toInt()

        direction = small("") { chooseLanguage() }.apply { isAllCaps = false }
        swap = iconButton(R.drawable.ic_swap, R.string.translate_swap) { swapAround() }
        val settingsButton = iconButton(R.drawable.ic_settings, R.string.translation_title) { startActivity(MainActivity.Pages.translation(this)) }
        val languageRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(direction, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(swap)
            addView(settingsButton)
        }

        input = EditText(this).apply {
            hint = getString(R.string.translate_hint, languageName())
            textSize = 20f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    showDirection()
                    if (settingText) return
                    // Translated once typing pauses (and the IME has committed its conversion)
                    main.removeCallbacks(translateSoon)
                    main.postDelayed(translateSoon, TRANSLATE_DELAY_MS)
                }
            })
        }

        listen = iconButton(R.drawable.ic_volume, R.string.translate_listen) { speak(input.text.toString().trim()) }
        lookUp = iconButton(R.drawable.ic_book, R.string.translate_look_up) { startActivity(SearchActivity.intent(this, input.text.toString().trim())) }
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(R.drawable.ic_paste, R.string.translate_paste) { paste() })
            if (!Embedded.on) addView(iconButton(R.drawable.ic_image, R.string.picture_title) { pickPicture() })
            if (!Embedded.on) addView(iconButton(R.drawable.ic_camera, R.string.camera_title) { startActivity(CameraActivity.intent(this@TranslateActivity, translate = true)) })
            addView(View(this@TranslateActivity), LinearLayout.LayoutParams(0, 0, 1f))
            addView(listen)
            addView(lookUp)
            addView(iconButton(R.drawable.ic_cross, R.string.search_clear) { setInput("") })
        }

        compare = CheckBox(this).apply {
            setText(R.string.translate_compare)
            setOnCheckedChangeListener { _, checked ->
                if (TranslationSettings(this@TranslateActivity).compare == checked) return@setOnCheckedChangeListener
                TranslationSettings(this@TranslateActivity).compare = checked
                translate()
            }
        }

        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        historyView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(LinearLayout(this@TranslateActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, pad)
                keepColumn()
                addView(languageRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(actions, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(compare, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                addView(results, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(historyView, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            })
        }
        // The insets become the frame's padding, so the content keeps its own.
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
        showDirection()
        if (!takeIntent(intent)) {
            translate()
            input.requestFocus()
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        profile.resume()
        // The services may have changed in the settings meanwhile
        showCompare()
    }

    override fun onStop() {
        // Hidden: settings read meanwhile aren't this screen's
        profile.release()
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacks(translateSoon)
        worker.shutdownNow()
        player.release()
        profile.release()
        super.onDestroy()
    }

    /**
     * Text or a picture from another app: selected (PROCESS_TEXT), sent with Android's Translate,
     * shared, or handed over by Yomitori itself (the overlay's translation). False if there's none.
     */
    private fun takeIntent(intent: Intent): Boolean {
        replaceable = false
        val text = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> {
                replaceable = !intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val picture = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (picture != null && intent.type?.startsWith("image/") == true) {
                    openPicture(picture)
                    return true
                }
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            }
            else -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
        }?.toString()?.trim()
        if (text.isNullOrEmpty()) return false
        setInput(text)
        hideKeyboard()
        return true
    }

    /** Puts [text] in the box, not typed, and translates it right away */
    private fun setInput(text: String) {
        settingText = true
        input.setText(text)
        input.setSelection(input.text.length)
        settingText = false
        remembered = null
        translate()
    }

    /** "日本語 → English" as the text goes, and the buttons for Japanese typed */
    private fun showDirection() {
        val text = input.text.toString().trim()
        val other = TranslationSettings(this).pageLanguage
        val source = TranslateDirection.sourceOf(text, other, own)
        val names = listOf(source, if (source == own) other else own).map(::languageName)
        direction.text = getString(R.string.translate_direction, names[0], names[1])
        direction.contentDescription = getString(R.string.translate_direction_description, names[0], names[1], languageName())
        val japanese = text.isNotEmpty() && source == own
        listen.visibility = if (japanese && own == ActiveLanguage.current.code) View.VISIBLE else View.GONE
        lookUp.visibility = if (japanese) View.VISIBLE else View.GONE
    }

    private fun languageName(code: String) = Language.of(code).name

    /** The language read, which the page translates from and into */
    private val own: String
        get() {
            val read = ActiveLanguage.current
            // Text in another of the languages learned is translated from that one
            val guess = LanguageGuess.of(input.text.toString(), ActiveLanguage.learned(), read)
            return if (guess.code == TranslationSettings(this).pageLanguage) read.code else guess.code
        }

    /** The language Japanese is translated into and from here */
    private fun chooseLanguage() {
        val settings = TranslationSettings(this)
        val languages = TargetLanguage.ALL.filter { it.code != own }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.translate_language, languageName()))
            .setSingleChoiceItems(languages.map { it.name }.toTypedArray(), languages.indexOfFirst { it.code == settings.pageLanguage }) { dialog, which ->
                settings.pageLanguage = languages[which].code
                dialog.dismiss()
                showDirection()
                translate()
            }
            .show()
    }

    /** The translation in the box, to translate it back: the other way round */
    private fun swapAround() {
        val translation = firstTranslation ?: return
        setInput(translation)
    }

    private fun showCompare() {
        val settings = TranslationSettings(this)
        compare.visibility = if (settings.services.filter { it.inPlace }.distinct().size > 1) View.VISIBLE else View.GONE
        compare.isChecked = settings.compare
    }

    /**
     * Translates the box's text: with the services in their order (the first that has a
     * translation), or with each of them at once. Nothing typed shows the history.
     */
    private fun translate() {
        main.removeCallbacks(translateSoon)
        val generation = ++generation
        val text = input.text.toString().trim()
        results.removeAllViews()
        firstTranslation = null
        swap.isEnabled = false
        if (text.isEmpty()) return showHistory()
        historyView.removeAllViews()
        val settings = TranslationSettings(this)
        val other = settings.pageLanguage
        val source = TranslateDirection.sourceOf(text, other, own)
        val target = if (source == own) other else own
        val services = settings.services.filter { it.inPlace }.distinct()
        if (services.isEmpty()) {
            results.addView(TextView(this).apply {
                setText(R.string.translation_no_services)
                setPadding(0, (12 * dp).toInt(), 0, 0)
            })
            return
        }
        // Each service on its own, or all of them in their order as one
        val asked = if (settings.compare && services.size > 1) services.map { listOf(it) } else listOf(services)
        asked.forEachIndexed { i, list ->
            val block = ResultBlock(if (asked.size > 1) TranslationServices.label(this, list.single(), withDetail = false) else null)
            results.addView(block.view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            fun run() {
                block.working(getString(R.string.translation_translating))
                worker.execute {
                    val result = runCatching {
                        Translations(this).translate(text, list, target, source) { downloading ->
                            runOnUiThread { if (generation == this.generation) block.working(downloading) }
                        }
                    }
                    runOnUiThread {
                        if (generation != this.generation || isDestroyed) return@runOnUiThread
                        result.fold(
                            { translated ->
                                block.show(translated.text, getString(R.string.translate_by, TranslationServices.label(this, translated.service, withDetail = false)), target)
                                if (i == 0 || firstTranslation == null) {
                                    firstTranslation = translated.text
                                    swap.isEnabled = true
                                    remember(TranslationHistory.Entry(text, translated.text, source, target))
                                }
                            },
                            { error -> block.failed(error.message ?: error.javaClass.simpleName) { run() } },
                        )
                    }
                }
            }
            run()
        }
    }

    /** [entry] first in the history; typed on from the last one this visit kept (or back to it), it takes its place */
    private fun remember(entry: TranslationHistory.Entry) {
        val last = remembered
        val typedOn = last != null && (entry.text.startsWith(last) || last.startsWith(entry.text))
        history.add(entry, replacing = last.takeIf { typedOn })
        remembered = entry.text
    }

    /** A translation in the results: which service it's from, the text, and what can be done with it */
    private inner class ResultBlock(private val service: String?) {
        private val header = TextView(this@TranslateActivity).apply {
            textSize = 13f
            setTextColor(secondary)
        }
        private val body = TextView(this@TranslateActivity).apply {
            textSize = 20f
            setTextIsSelectable(true)
            setPadding(0, (2 * dp).toInt(), 0, 0)
        }
        private val buttons = LinearLayout(this@TranslateActivity).apply { gravity = Gravity.CENTER_VERTICAL }
        val view = LinearLayout(this@TranslateActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (12 * dp).toInt(), 0, 0)
            addView(header)
            addView(body)
            addView(buttons)
        }

        fun working(message: String) {
            header.text = service ?: ""
            header.visibility = if (service == null) View.GONE else View.VISIBLE
            body.text = message
            body.setTextColor(secondary)
            body.setOnClickListener(null)
            buttons.removeAllViews()
        }

        /** [translation] into [target], [from] where it's from (a service, the history) */
        fun show(translation: String, from: String, target: String) {
            header.visibility = View.VISIBLE
            header.text = from
            body.text = translation
            body.setTextColor(themeColor(android.R.attr.textColorPrimary))
            buttons.removeAllViews()
            if (replaceable) buttons.addView(small(getString(R.string.translate_replace)) { replaceWith(translation) })
            buttons.addView(iconButton(R.drawable.ic_copy, R.string.translate_copy) { copy(translation) })
            buttons.addView(iconButton(R.drawable.ic_share, R.string.translate_share) { share(translation) })
            if (target == own) {
                buttons.addView(iconButton(R.drawable.ic_volume, R.string.translate_listen) { speak(translation) })
                buttons.addView(iconButton(R.drawable.ic_book, R.string.translate_look_up) { startActivity(SearchActivity.intent(this@TranslateActivity, translation)) })
            }
        }

        fun failed(message: String, retry: () -> Unit) {
            header.visibility = View.GONE
            body.text = getString(R.string.translation_failed, message)
            body.setTextColor(secondary)
            body.setOnClickListener { retry() }
            buttons.removeAllViews()
        }
    }

    /** What was translated here before, newest first: a tap shows it again (without asking a service), a long press forgets it */
    private fun showHistory() {
        historyView.removeAllViews()
        val entries = history.entries()
        if (entries.isEmpty()) {
            historyView.addView(TextView(this).apply {
                text = getString(R.string.translate_intro, languageName())
                textSize = 16f
                setPadding(0, (16 * dp).toInt(), 0, 0)
            })
            return
        }
        historyView.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (16 * dp).toInt(), 0, 0)
            addView(TextView(this@TranslateActivity).apply {
                setText(R.string.translate_history)
                setTextAppearance(R.style.Yomitori_Text_Medium)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(small(getString(R.string.translate_history_clear)) {
                AlertDialog.Builder(this@TranslateActivity)
                    .setMessage(R.string.translate_history_clear_confirm)
                    .setPositiveButton(R.string.translate_history_clear) { _, _ ->
                        history.clear()
                        showHistory()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            })
        })
        for (entry in entries) {
            historyView.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
                background = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).run { getDrawable(0).also { recycle() } }
                addView(TextView(this@TranslateActivity).apply {
                    text = entry.text
                    textSize = 16f
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(TextView(this@TranslateActivity).apply {
                    text = entry.translation
                    setTextColor(secondary)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
                setOnClickListener { showStored(entry) }
                setOnLongClickListener {
                    AlertDialog.Builder(this@TranslateActivity)
                        .setMessage(entry.text)
                        .setPositiveButton(R.string.translate_history_remove) { _, _ ->
                            history.remove(entry.text)
                            showHistory()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    true
                }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    /** A translation from the history in the box and the results, as it was then */
    private fun showStored(entry: TranslationHistory.Entry) {
        main.removeCallbacks(translateSoon)
        generation++
        settingText = true
        input.setText(entry.text)
        input.setSelection(input.text.length)
        settingText = false
        remembered = entry.text
        historyView.removeAllViews()
        results.removeAllViews()
        val block = ResultBlock(null)
        results.addView(block.view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        block.show(entry.translation, getString(R.string.translate_from_history), entry.target)
        firstTranslation = entry.translation
        swap.isEnabled = true
        history.add(entry)
        hideKeyboard()
    }

    private fun paste() {
        val text = getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        if (text.isNullOrEmpty()) {
            Toast.makeText(this, R.string.translate_nothing_copied, Toast.LENGTH_SHORT).show()
            return
        }
        setInput(text)
        hideKeyboard()
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.translate_title), text))
        // Android 13 on says so itself
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private fun share(text: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    /** The other app's selection becomes [translation], and back to it */
    private fun replaceWith(translation: String) {
        setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, translation))
        finish()
    }

    private fun speak(text: String) {
        if (text.isEmpty()) return
        player.speak(text, AudioSettings(this).volume) {
            runOnUiThread { Toast.makeText(this, getString(R.string.audio_no_tts, languageName()), Toast.LENGTH_LONG).show() }
        }
    }

    private fun pickPicture() {
        val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(pick, REQUEST_PICTURE)
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(this, R.string.translate_picture_failed, Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PICTURE && resultCode == RESULT_OK) data?.data?.let(::openPicture)
    }

    /** [uri]'s picture in the overlay: OCR reads it and Translate draws each box's translation over it, as on a screen */
    /** [uri]'s picture in the overlay, translated; a saved screen (.yomitori.webp) goes to Saved screens and opens from there */
    private fun openPicture(uri: Uri) = worker.execute {
        val saved = OpenActivity.isSavedScreen(this, uri)
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (saved) OpenActivity.importSaved(this, listOf(uri)) else Pictures.open(this, uri, translate = true, worker)
        }
    }

    private fun small(text: String, onClick: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        this.text = text
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        setOnClickListener { onClick() }
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun themeColor(attr: Int): Int = obtainStyledAttributes(intArrayOf(attr)).run { getColor(0, Color.GRAY).also { recycle() } }

    companion object {
        private const val REQUEST_PICTURE = 1

        /** Translated once typing pauses this long */
        private const val TRANSLATE_DELAY_MS = 800L

        /** The page with [text] to translate, if any */
        fun intent(context: Context, text: String? = null): Intent =
            Intent(context, TranslateActivity::class.java).apply { if (text != null) putExtra(Intent.EXTRA_TEXT, text) }
    }
}
