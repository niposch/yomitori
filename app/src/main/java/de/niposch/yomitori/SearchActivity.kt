package de.niposch.yomitori

import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.translation.TranslationSettings
import de.niposch.yomitori.translation.TargetLanguage
import de.niposch.yomitori.settings.languageName
import de.niposch.yomitori.dictionary.WordsWith
import de.niposch.yomitori.language.Words
import de.niposch.yomitori.language.ActiveLanguage
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.DictionarySettings
import de.niposch.yomitori.dictionary.LookupResult
import de.niposch.yomitori.dictionary.Meanings
import de.niposch.yomitori.dictionary.ResultTabs
import de.niposch.yomitori.dictionary.Wildcard
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.downloads.Downloads
import de.niposch.yomitori.update.AppUpdates
import de.niposch.yomitori.handover.HandOver
import de.niposch.yomitori.handover.HandOverActivity
import de.niposch.yomitori.handwriting.HandwritingPad
import de.niposch.yomitori.japanese.Japanese
import de.niposch.yomitori.japanese.Romaji
import de.niposch.yomitori.japanese.TextVariants
import de.niposch.yomitori.marks.KnownWords
import de.niposch.yomitori.marks.MarkSettings
import de.niposch.yomitori.marks.MarkStyle
import de.niposch.yomitori.marks.MarkedTextView
import de.niposch.yomitori.settings.ActiveProfile
import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.LanguageGuess
import de.niposch.yomitori.language.Script
import de.niposch.yomitori.settings.SearchHistory
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.settings.profilePreferences
import de.niposch.yomitori.translation.TranslationStrip
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Searches the dictionaries, like Yomitan's search page: results for the text typed, from its
 * first Japanese character, as it is typed. The text is shown below the search box too, with
 * furigana over its words as Yomitan's scanning parser finds them, where tapping a character
 * looks up the word starting there. Selected text from other apps can be sent here ("Yomitori search" in the selection menu). While
 * nothing is typed, it's the home screen: the rest of Yomitori ([HomePanel]) and the searches made before. As in Akebi: a word typed comes with the
 * words it's the start of; wildcards (* and ?) find words with text anywhere in them; a link
 * (yomitori://word) opens one word; and new text on the clipboard is searched when the page comes
 * to the front, with Undo. Its options have which dictionaries to search, while the page is open. A
 * tile's word is searched when it's tapped, and Back goes back through the searches made
 * ([SearchSteps]) before it leaves the page. What can't be typed is drawn, on a pad in the
 * keyboard's place ([startDrawing]).
 */
class SearchActivity : Activity() {

    private lateinit var lookup: DictionaryLookup
    private lateinit var input: EditText
    private lateinit var queryView: MarkedTextView
    private lateinit var queryScroll: ScrollView
    private lateinit var message: TextView
    private lateinit var hint: ScrollView
    private lateinit var historyList: LinearLayout
    private lateinit var translation: TranslationStrip
    private lateinit var containing: Button
    private lateinit var pasted: LinearLayout
    private lateinit var home: HomePanel
    private lateinit var header: View
    private lateinit var content: View
    private lateinit var clear: View
    private lateinit var camera: View
    private lateinit var draw: ImageButton
    private lateinit var padPlace: FrameLayout
    private lateinit var scopeRow: LinearLayout
    private lateinit var scopeLabel: TextView
    private lateinit var chips: LanguageChips

    /** On a tablet on its side, home stays at the left, with the results beside it */
    private val beside by lazy { sideBySide }
    private var nothingYet: View? = null // what's at the right before anything is searched

    private val main = Handler(Looper.getMainLooper())
    private val marker = Executors.newSingleThreadExecutor()
    private val searchSoon = Runnable { search() }

    private val prefs by lazy { profilePreferences(LookupActivity.PREFS) }
    private val history by lazy { SearchHistory(this) }

    /**
     * A search that found something, kept in the history once its results have shown a while
     * ([rememberSoon]), or when another search follows that isn't it typed on or back, or the page is left.
     */
    private var pending: SearchHistory.Entry? = null
    private val rememberSoon = Runnable { pending?.let { remember(it) } }

    /** Whether the search under way was asked for outright (the keyboard's search key, a tap, another app), so it's kept right away */
    private var rememberNow = false

    /** The query this visit put in the history last, which typing on from replaces */
    private var remembered: String? = null

    /** Typed romaji is searched as kana (taberu → たべる, TEREBI → テレビ), like Yomitan's search box. */
    private var romaji: Boolean
        get() = prefs.getBoolean("search_romaji", true)
        set(value) = prefs.edit().putBoolean("search_romaji", value).apply()

    /**
     * The term dictionaries searched, by title ([DictionaryLookup.scope]); null for all those
     * turned on. Only while the page is open: leaving it searches all of them again.
     */
    private var scope: Set<String>?
        get() = lookup.scope
        set(value) {
            lookup.scope = value
            showScope()
        }

    /** The app the text came from, for a card's {document-title}; empty when typed here. */
    private var source = ""

    /** The profile in use when the search was opened (the overlay's, the settings pages'), for as long as it's open */
    private lateinit var profile: ActiveProfile.Use

    /** The default profile and its language as the page was made, and whether the page is that one's */
    private var madeFor: Pair<Int, String>? = null
    private var madeForDefault = false

    /** The profile the page is to have once it's made again: another language was chosen, or is that of the text searched */
    private var next: Int? = null

    /** The profile of the language [text] is in, if it's another one learned than the one read here */
    private fun profileFor(text: String): Int? {
        val guess = LanguageGuess.of(text, ActiveLanguage.learned(), ActiveLanguage.current)
        return if (guess == ActiveLanguage.current) null else Profiles(this).forLanguage(guess.code, null)
    }

    /** Reads [language] from now on, with what's searched searched in it */
    private fun read(language: Language) {
        next = Languages.learn(this, language)
        recreate()
    }

    private fun home() = Profiles(this).let { it.default to it.language(it.default) }

    /** New text on the clipboard is searched when the page comes to the front ([pasteClipboard]) */
    private var autoPaste: Boolean
        get() = prefs.getBoolean("search_auto_paste", true)
        set(value) = prefs.edit().putBoolean("search_auto_paste", value).apply()

    /**
     * Whether the box has text handed over (by another app, a link, the clipboard) rather than
     * typed: its question marks are no wildcards then (本当？). Typing in it makes it typed.
     */
    private var handed = false

    /** While Yomitori puts text in the box itself, which isn't typing */
    private var settingText = false

    /** Where characters are drawn into the box instead of typed; made when it's first opened (it loads its models) */
    private var pad: HandwritingPad? = null
    private val drawing get() = padPlace.visibility == View.VISIBLE

    /** Where in the box the likeliest character for what's on the pad is, until it's sure ([keepGuess]) */
    private var guess: IntRange? = null

    /** The guess in the accent colour, as in the row above the pad; a line under it would make 日 look like 旦 */
    private val guessColor by lazy { ForegroundColorSpan(themeColorOf(android.R.attr.colorAccent)) }

    /** Whether the search shown was for a text with a [guess]: the next takes its place */
    private var guessSearched = false

    /** While the pad changes the box's text */
    private var padWrites = false

    /** The word a link asked for (yomitori://word), with its reading, while the box has it */
    private var linked: Pair<String, String>? = null

    /** The text the page came with (another app's, a link's), which the clipboard doesn't replace on that visit */
    private var cameWithText = false

    /** When the page came to the front last: text copied since was copied here, so it's not searched */
    private var resumedAt = 0L

    /** The searches made on this visit, which Back goes back through */
    private val steps = SearchSteps()

    /** While a search gone back to is shown again ([goTo]), which is no new step */
    private var stepping = false

    /** Where the results of the search gone back to were scrolled, to scroll them there once they show */
    private var returnScroll: Int? = null

    /** What the box had before the clipboard's text, for Undo */
    private var beforePaste: String? = null
    private val hidePasted = Runnable { pasted.visibility = View.GONE }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profile = ActiveProfile.use(savedInstanceState?.getInt(STATE_PROFILE, -1)?.takeIf { it >= 0 && Profiles(this).get(it) != null } ?: activeProfile())
        // Text handed over is searched in the language it's in
        if (savedInstanceState == null) handedText(intent)?.let(::profileFor)?.let {
            profile.release()
            profile = ActiveProfile.use(it)
        }
        madeFor = home()
        madeForDefault = profile.profile == Profiles(this).default
        lookup = DictionaryLookup(this, { source }, { null })
        lookup.onTileSearch = { word, reading -> searchWord(word, reading) }
        val pad = dp(16f)

        input = EditText(this).apply {
            hint = if (ActiveLanguage.current.isJapanese) getString(R.string.search_box_hint) else getString(R.string.search_hint_other, languageName(), TargetLanguage.of(TranslationSettings(this@SearchActivity).target).name)
            textSize = 17f
            isSingleLine = true
            background = null
            setPadding(dp(10f), 0, 0, 0)
            // Tapped again after a search, the next word typed takes the last one's place
            setSelectAllOnFocus(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, action, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (action == EditorInfo.IME_ACTION_SEARCH || enter) {
                    main.removeCallbacks(searchSoon)
                    rememberNow = true
                    search()
                    hideKeyboard()
                    true
                } else {
                    false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!settingText) handed = false
                    if (!padWrites) dropGuess()
                    showBoxButton()
                    // Search as you type, once typing pauses (and the IME has committed its conversion).
                    rememberNow = false
                    main.removeCallbacks(searchSoon)
                    main.postDelayed(searchSoon, if (guess != null) DRAWN_DELAY_MS else SEARCH_DELAY_MS)
                }
            })
        }
        // What was typed gone, or, with nothing typed, the camera: the other way to look something up
        clear = iconButton(R.drawable.ic_cross, getString(R.string.search_clear)) {
            input.setText("")
            input.requestFocus()
            if (!drawing) showKeyboard()
        }
        draw = iconButton(R.drawable.ic_kanji_writing, getString(R.string.handwriting_draw)) {
            if (drawing) {
                stopDrawing()
                input.requestFocus()
                showKeyboard()
            } else {
                startDrawing()
            }
        }
        padPlace = FrameLayout(this).apply { visibility = View.GONE }
        camera = iconButton(R.drawable.ic_camera, getString(R.string.camera_title)) { startActivity(CameraActivity.intent(this)) }
        val box = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = cardBackground(28f)
            addView(ImageView(this@SearchActivity).apply {
                setImageResource(R.drawable.ic_search)
                alpha = 0.6f
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginStart = pad })
            addView(input, LinearLayout.LayoutParams(0, dp(54f), 1f))
            // Kanji, kana and Chinese characters are what it knows
            if (ActiveLanguage.current.hasKanji && !Embedded.on) addView(draw)
            addView(clear)
            if (!Embedded.on) addView(camera)
        }
        val options = iconButton(R.drawable.ic_tune, getString(R.string.search_options)) { showOptions(it) }
        val searchRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(box, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(options)
        }
        // The bird, Yomitori's name and Settings, on a band of colour ([BandLayout]), while nothing is typed
        header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(BandLayout.WIRE_DP))
            addView(bird(), LinearLayout.LayoutParams(dp(36f), dp(32f)).apply {
                gravity = Gravity.BOTTOM
                marginEnd = dp(10f)
            })
            addView(TextView(this@SearchActivity).apply {
                setText(R.string.app_name)
                textSize = 21f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(themeColorOf(android.R.attr.textColorPrimary))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(iconButton(R.drawable.ic_settings, getString(R.string.settings_title)) { startActivity(MainActivity.Pages.settings(this@SearchActivity)) })
        }

        chips = LanguageChips(this, ::read)

        // "Only in Jitendex, 大辞林" while dictionaries are chosen, with All to search them all again
        scopeLabel = TextView(this).apply {
            textSize = 14f
            alpha = 0.7f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { chooseScope() }
        }
        scopeRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(scopeLabel, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(this@SearchActivity, null, android.R.attr.borderlessButtonStyle).apply {
                setText(R.string.search_scope_all)
                isAllCaps = false
                setOnClickListener {
                    scope = null
                    search()
                }
            })
        }

        // "Pasted from the clipboard", with Undo, for a while after the clipboard's text was searched
        pasted = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(TextView(this@SearchActivity).apply {
                setText(R.string.search_pasted)
                textSize = 14f
                alpha = 0.7f
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(this@SearchActivity, null, android.R.attr.borderlessButtonStyle).apply {
                setText(R.string.search_pasted_undo)
                isAllCaps = false
                setOnClickListener { undoPaste() }
            })
        }

        // Words with the text searched in them, not only at their start (*十分*), as Akebi's "Find containing"
        containing = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            isAllCaps = false
            minHeight = 0
            minimumHeight = 0
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 0)
            visibility = View.GONE
            setOnClickListener {
                (tag as? String)?.let { word ->
                    hideKeyboard()
                    searchFor("*$word*")
                }
            }
        }

        queryView = MarkedTextView(this).apply {
            textSize = 22f
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val offset = queryView.characterAt(e.x, e.y)
                if (offset >= 0) {
                    hideKeyboard()
                    rememberNow = true
                    // The word it's in, unless the text changed meanwhile
                    val text = queryView.text.toString()
                    lookup.wordAt(text, offset) { word ->
                        if (isDestroyed || queryView.text.toString() != text) return@wordAt
                        val start = word?.first ?: offset
                        steps.show(step(at = start), lookup.scrollY)
                        returnScroll = null
                        lookUpAt(start)
                    }
                }
                return true
            }
        })
        queryView.setOnTouchListener { _, event -> taps.onTouchEvent(event); true }
        val maxQueryHeight = (resources.displayMetrics.heightPixels * 0.25f).toInt()
        queryScroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(
                widthMeasureSpec,
                MeasureSpec.makeMeasureSpec(maxQueryHeight, MeasureSpec.AT_MOST),
            )
        }
        queryScroll.addView(queryView)
        queryScroll.visibility = View.GONE
        // Translates what was searched
        translation = TranslationStrip(this) { queryView.text.toString().trim().takeIf(ActiveLanguage.current::hasText) }

        message = TextView(this).apply {
            textSize = 16f
            setPadding(0, dp(8f), 0, 0)
        }

        // While nothing is typed: the rest of Yomitori, then the searches made before
        home = HomePanel(this)
        historyList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hint = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(this@SearchActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(12f), pad / 2, pad)
                addView(home.view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(historyList, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16f) })
            })
        }

        var results: View? = null
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad / 2, 0)
            // Takes the focus from the box once a search is done
            isFocusableInTouchMode = true
            defaultFocusHighlightEnabled = false
            fun LinearLayout.row(view: View) = addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = pad / 4 })
            addView(searchRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = pad / 2 })
            addView(chips, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = pad / 2 })
            row(scopeRow)
            row(pasted)
            val found = if (!beside) this else LinearLayout(this@SearchActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad * 2, pad, pad * 2, 0)
                keepColumn(RESULTS_DP, resources.configuration.screenWidthDp - HOME_DP)
            }
            found.row(queryScroll)
            found.row(containing)
            found.row(translation.view)
            found.row(message)
            found.addView(FrameLayout(this@SearchActivity).apply {
                addView(lookup.web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                if (beside) {
                    nothingYet = ImageView(this@SearchActivity).apply {
                        setImageResource(R.drawable.ic_search)
                        alpha = 0.12f
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }.also { addView(it, FrameLayout.LayoutParams(dp(96f), dp(96f), Gravity.CENTER)) }
                } else {
                    addView(hint, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                }
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            if (beside) {
                addView(hint, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                results = found
            } else {
                keepColumn()
            }
            addView(padPlace, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        // The insets become the frame's padding, so the content keeps its own.
        setContentView(BandLayout(this, header, content.takeIf { beside }).apply {
            fitsSystemWindows = true
            val right = results
            if (right == null) addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            else addView(LinearLayout(this@SearchActivity).apply {
                addView(content, LinearLayout.LayoutParams(dp(HOME_DP.toFloat()), MATCH_PARENT))
                addView(paneLine(), LinearLayout.LayoutParams(dp(1f), MATCH_PARENT))
                addView(right, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
        this.content = content
        showBoxButton()
        show(Shown.Hint)
        // Kept when the page is made again (turning the phone), not when it's left
        scope = savedInstanceState?.getStringArrayList(STATE_SCOPE)?.toSet()
        val shown = savedInstanceState?.getString(STATE_STEPS)?.let {
            steps.restore(it)
            steps.current
        }
        if (shown != null) {
            source = sourceApp()
            goTo(shown)
        } else {
            takeText(intent)
        }
        if (savedInstanceState?.getBoolean(STATE_DRAWING) == true) startDrawing(goOn = true)
        if (savedInstanceState == null) openFirstRun()
    }

    /** The first time Yomitori is opened with nothing set up yet, its setup, once: the home screen leads back to them */
    private fun openFirstRun() {
        val prefs = getSharedPreferences(FIRST_RUN_PREFS, MODE_PRIVATE)
        if (intent.action != Intent.ACTION_MAIN || prefs.getBoolean(KEY_FIRST_RUN, false)) return
        prefs.edit().putBoolean(KEY_FIRST_RUN, true).apply()
        if (!home.needsSetup || YomitoriAccessibilityService.isEnabled(this)) return
        if (Embedded.on || HandOver.other(this) == null) return startActivity(FirstRunActivity.intent(this))
        // Kikitori may have been set up by itself, before Yomitori was here
        thread(name = "hand over offer") {
            val offer = HandOver.offer(applicationContext)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                startActivity(FirstRunActivity.intent(this))
                if (offer?.words == true) startActivity(HandOverActivity.intent(this))
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        scope?.let { outState.putStringArrayList(STATE_SCOPE, ArrayList(it)) }
        outState.putInt(STATE_PROFILE, next ?: profile.profile)
        outState.putString(STATE_STEPS, steps.save(lookup.scrollY))
        outState.putBoolean(STATE_DRAWING, drawing)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeText(intent)
    }

    /** Back from the pad, as from the keyboard; from results looked up in a definition to those they're from, else to the search before, else as usual */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::padPlace.isInitialized && drawing) {
            hideKeyboard()
            return
        }
        if (::lookup.isInitialized && lookup.back()) return
        val before = steps.back()
        if (before != null) goTo(before) else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /**
     * Shows [step], a search made before, again as it was: its text in the box, its word if it
     * was a tile's, the character tapped if one was, the results scrolled where they were left.
     */
    private fun goTo(step: SearchSteps.Step) {
        hideKeyboard()
        linked = step.word.takeIf { it.isNotEmpty() }?.let { it to step.reading }
        settingText = true
        input.setText(step.query)
        input.setSelection(input.text.length)
        settingText = false
        handed = step.handed
        main.removeCallbacks(searchSoon)
        rememberNow = false
        stepping = true
        search()
        stepping = false
        returnScroll = step.scroll.takeIf { it > 0 }
        if (step.at >= 0 && step.at < queryView.text.length) lookUpAt(step.at)
    }

    /** The search the page has now, [at] the character of the query tapped, if one was ([SearchSteps.Step]) */
    private fun step(at: Int = -1) = SearchSteps.Step(
        input.text.toString().trim(), linked?.first.orEmpty(), linked?.second.orEmpty(), handed, at,
    )

    /** A tile's [word] (with its [reading]), tapped: it's searched, only that word showing, as a link to it does */
    private fun searchWord(word: String, reading: String) {
        hideKeyboard()
        linked = word to reading
        searchFor(word, handed = true)
    }

    override fun onResume() {
        super.onResume()
        // Another language was chosen, or set up, since this page was made for the default profile's
        if (madeForDefault && home() != madeFor) return recreate()
        profile.resume()
        resumedAt = System.currentTimeMillis()
        Downloads.listeners += home.downloadsChanged
        AppUpdates.listeners += home.updateChanged
        AppUpdates.checkIfDue(this)
        home.show()
        home.checkDuplicates()
        if (hint.visibility == View.VISIBLE) showHistory()
        // Dictionaries turned off or deleted meanwhile aren't searched; with none left, all are
        scope?.let { chosen ->
            val on = DictionaryDb.get(this).enabledDictionaries().mapTo(HashSet()) { it.title }
            val kept = chosen.filterTo(HashSet()) { it in on }
            if (kept != chosen) {
                scope = kept.ifEmpty { null }
                search()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android lets an app read the clipboard only while it has the focus
        if (hasFocus) pasteClipboard()
    }

    override fun onPause() {
        Downloads.listeners -= home.downloadsChanged
        AppUpdates.listeners -= home.updateChanged
        cameWithText = false
        super.onPause()
    }

    override fun onStop() {
        pending?.let { remember(it) }
        // Hidden: settings read meanwhile aren't this screen's
        profile.release()
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacks(searchSoon)
        main.removeCallbacks(rememberSoon)
        main.removeCallbacks(hidePasted)
        marker.shutdownNow()
        lookup.close()
        profile.release()
        translation.close()
        pad?.close()
        super.onDestroy()
    }

    /**
     * Text selected in another app (PROCESS_TEXT), linked to (yomitori://search?q=…, or one word:
     * yomitori://word?term=…&reading=…) or handed over by Yomitori itself (EXTRA_QUERY).
     */
    private fun takeText(intent: Intent) {
        val link = intent.data?.takeIf { it.scheme == "yomitori" || it.scheme == "hiroi" }
        val word = link?.takeIf { it.host == "word" }?.getQueryParameter("term")?.trim()?.takeIf { it.isNotEmpty() }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) ?: intent.getStringExtra(EXTRA_QUERY)
            ?: link?.getQueryParameter("q") ?: word
        source = sourceApp()
        if (text.isNullOrBlank()) {
            // With nothing to search yet, what to do about it shows rather than the keyboard
            if (home.needsSetup || drawing) return
            input.requestFocus()
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            return
        }
        cameWithText = true
        linked = word?.let { it to link?.getQueryParameter("reading").orEmpty().trim() }
        searchFor(text.toString().trim(), handed = true)
        inItsLanguage(text.toString())
    }

    /** The page made again in the language of [text], just searched, if it's another one learned */
    private fun inItsLanguage(text: String) {
        next = profileFor(text) ?: return
        main.post(::recreate)
    }

    /** The text [intent] hands over, if any */
    private fun handedText(intent: Intent): String? {
        val link = intent.data?.takeIf { it.scheme == "yomitori" || it.scheme == "hiroi" }
        return intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString() ?: intent.getStringExtra(EXTRA_QUERY)
            ?: link?.getQueryParameter("q") ?: link?.getQueryParameter("term")
    }

    /**
     * Puts [text] in the search box and searches it, kept in the history once it finds something;
     * [handed]: it's not typed ([handed]).
     */
    private fun searchFor(text: String, handed: Boolean = false) {
        settingText = true
        input.setText(text)
        input.setSelection(input.text.length)
        settingText = false
        this.handed = handed
        main.removeCallbacks(searchSoon)
        rememberNow = true
        search()
    }

    /**
     * Searches what was copied since the page last looked, if it's Japanese (and not marked as
     * sensitive, as passwords are) and it's on ([autoPaste]): not when the page came with text
     * of its own, nor what was copied on the page itself. "Pasted from the clipboard" says so for
     * a while, with Undo.
     */
    private fun pasteClipboard() {
        if (!autoPaste || cameWithText) return
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        val description = clipboard.primaryClipDescription ?: return
        val seen = prefs.getLong("search_paste_seen", -1L)
        val time = description.timestamp
        if (time <= seen) return
        prefs.edit().putLong("search_paste_seen", time).apply()
        // The first time, only something just copied; never something copied here
        if (seen < 0 && System.currentTimeMillis() - time > FIRST_PASTE_MS || time > resumedAt) return
        if (!description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) && !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) return
        if (android.os.Build.VERSION.SDK_INT >= 33 && description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: return
        if (text.isEmpty() || text.length > MAX_PASTED || ActiveLanguage.learned().none { it.hasText(text) } || text == input.text.toString().trim()) return
        beforePaste = input.text.toString()
        linked = null
        searchFor(text, handed = true)
        hideKeyboard()
        pasted.visibility = View.VISIBLE
        main.removeCallbacks(hidePasted)
        main.postDelayed(hidePasted, PASTED_SHOWN_MS)
        inItsLanguage(text)
    }

    /** Puts back what the box had before the clipboard's text, and forgets that search */
    private fun undoPaste() {
        val before = beforePaste ?: return
        beforePaste = null
        main.removeCallbacks(hidePasted)
        pasted.visibility = View.GONE
        val text = input.text.toString().trim()
        forgetPending()
        steps.forgetCurrent()
        history.remove(text)
        if (remembered == text) remembered = null
        if (before.isEmpty()) {
            settingText = true
            input.setText("")
            settingText = false
            handed = false
        } else {
            searchFor(before)
        }
    }

    /**
     * Searches the box's text (as kana, if typed in romaji), from its first Japanese character;
     * text in Latin letters that isn't romaji by meaning (eat, essen), and romaji that finds
     * nothing too. Without the characters that show nothing (Spotify's between every two).
     */
    private fun search() {
        val typed = Japanese.withoutInvisible(input.text.toString()).trim()
        val language = ActiveLanguage.current
        val text = if (language.isJapanese && romaji && Romaji.hasRomaji(typed)) Romaji.toKana(typed) else typed
        queryView.text = text
        queryView.highlight = null
        queryView.marks = emptyList()
        queryView.rubies = emptyList()
        queryView.furigana = false
        if (text.isEmpty()) queryScroll.visibility = View.GONE
        // The search shown before is kept, unless this is it typed on or back
        if (guessSearched) forgetPending()
        pending?.let { if (text.isEmpty() || !(text.startsWith(it.query) || it.query.startsWith(text))) remember(it) else forgetPending() }
        val first = text.indexOfFirst(language::isText)
        val wildcard = Wildcard.parse(text, questionMarks = !handed)
        if (linked?.first != text) linked = null
        if (!stepping) {
            steps.show(step(), lookup.scrollY, instead = guessSearched)
            returnScroll = null
        }
        guessSearched = guess != null
        containing.visibility = View.GONE
        when {
            text.isEmpty() -> {
                lookup.cancel()
                rememberNow = false
                show(Shown.Hint)
            }
            wildcard != null && wildcard.literal.isEmpty() -> {
                lookup.cancel()
                rememberNow = false
                show(Shown.Message, getString(R.string.search_wildcard_empty))
            }
            wildcard != null -> lookUpWildcard(wildcard)
            // A word of the language, or of its meaning in English, which may look alike (Hangul doesn't); more of them are a sentence
            language.spaced && linked == null && !(language.script == Script.HANGUL && first >= 0) && Words.of(typed).size in 1..FEW_WORDS -> lookUpLatin(typed, kana = text.takeIf { first >= 0 })
            // Latin letters only: English, German… or romaji that's all kana now
            !language.hasText(typed) && Meanings.words(typed).isNotEmpty() ->
                lookUpLatin(typed, kana = text.takeIf { first == 0 && it.none { c -> c in 'a'..'z' || c in 'A'..'Z' } })
            first < 0 -> {
                lookup.cancel()
                rememberNow = false
                show(Shown.Message, getString(R.string.search_not_japanese, languageName()))
            }
            linked != null -> {
                val (word, reading) = linked!!
                searching()
                lookup.lookUpWord(word, reading) { showOutcome(text, it, 0) }
                showFurigana(text)
            }
            else -> {
                // From the Latin letters right before it (Tシャツ, ＣＤを), or from it if they're no word with it
                var start = first
                while (!language.spaced && start > 0 && TextVariants.isLatin(text[start - 1])) start--
                lookUpAt(start, fallback = first, complete = true)
                showFurigana(text)
            }
        }
        translation.refresh()
        markQuery(text)
    }

    /** The box's end: Clear with something typed, else the camera */
    private fun showBoxButton() {
        val typed = input.text.isNotEmpty()
        clear.visibility = if (typed) View.VISIBLE else View.GONE
        camera.visibility = if (typed) View.GONE else View.VISIBLE
    }

    /** How to search: romaji, the clipboard, which dictionaries; and what else can be typed */
    private fun showOptions(anchor: View) {
        PopupMenu(this, anchor).apply {
            if (ActiveLanguage.current.isJapanese) menu.add(0, 1, 0, R.string.search_romaji).setCheckable(true).isChecked = romaji
            menu.add(0, 2, 1, R.string.search_auto_paste).setCheckable(true).isChecked = autoPaste
            menu.add(0, 3, 2, R.string.search_scope)
            menu.add(0, 4, 3, R.string.search_tips)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> {
                        romaji = !romaji
                        search()
                    }
                    2 -> autoPaste = !autoPaste
                    3 -> chooseScope()
                    4 -> AlertDialog.Builder(this@SearchActivity)
                        .setTitle(R.string.search_tips)
                        .setMessage(R.string.search_tips_text)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
                true
            }
        }.show()
    }

    /** The line naming the dictionaries searched, while they aren't all of them */
    private fun showScope() {
        val scope = scope
        scopeRow.visibility = if (scope == null) View.GONE else View.VISIBLE
        if (scope == null) return
        val aliases = DictionarySettings(this).aliases
        val names = DictionaryDb.get(this).enabledDictionaries().filter { it.title in scope }.map { aliases[it.title] ?: it.title }
        scopeLabel.text = getString(R.string.search_scope_only, names.joinToString(", "))
    }

    /** Lets the user choose the dictionaries to search, once their tabs are known (read from their files, so not here) */
    private fun chooseScope() {
        val db = DictionaryDb.get(this)
        val settings = DictionarySettings(this)
        marker.execute {
            val titles = db.enabledDictionaries().filter { it.terms > 0 }.map { it.title }
            val tabs = runCatching { settings.tabs(db) }.getOrDefault(emptyMap())
            val aliases = settings.aliases
            runOnUiThread { if (!isDestroyed) showScopeChoice(titles, tabs, aliases) }
        }
    }

    /**
     * The term dictionaries turned on, [titles], each to tick, with the result tabs that have more
     * than one of them ([tabs]) first, which tick all of theirs. Search searches those ticked;
     * none, or all, is all the dictionaries, as All dictionaries is.
     */
    private fun showScopeChoice(titles: List<String>, tabs: Map<String, String>, aliases: Map<String, String>) {
        if (titles.size < 2) {
            Toast.makeText(this, R.string.search_scope_one, Toast.LENGTH_SHORT).show()
            return
        }
        val groups = titles.groupBy { tabs[it] ?: ResultTabs.JAPANESE }.toList().filter { (_, members) -> members.size in 2 until titles.size }
        val labels = groups.map { (tab, members) ->
            getString(R.string.search_scope_group, tab, members.size)
        } + titles.map { aliases[it] ?: it }
        val scope = scope
        val checked = BooleanArray(labels.size) { i -> i >= groups.size && scope != null && titles[i - groups.size] in scope }
        fun place(title: String) = groups.size + titles.indexOf(title)
        fun groupsFollow(list: android.widget.ListView?) = groups.forEachIndexed { g, (_, members) ->
            checked[g] = members.all { checked[place(it)] }
            list?.setItemChecked(g, checked[g])
        }
        groupsFollow(null)
        AlertDialog.Builder(this)
            .setTitle(R.string.search_scope)
            .setMultiChoiceItems(labels.toTypedArray(), checked) { dialog, which, isChecked ->
                val list = (dialog as AlertDialog).listView
                if (which < groups.size) for (title in groups[which].second) {
                    checked[place(title)] = isChecked
                    list.setItemChecked(place(title), isChecked)
                }
                groupsFollow(list)
            }
            .setPositiveButton(R.string.search_scope_search) { _, _ ->
                val chosen = titles.filterIndexedTo(HashSet()) { i, _ -> checked[groups.size + i] }
                this.scope = chosen.takeIf { it.isNotEmpty() && it.size < titles.size }
                search()
            }
            .setNeutralButton(R.string.search_scope_all) { _, _ ->
                this.scope = null
                search()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Looks up the word at [offset], or at [fallback] if there's none there; [complete]: with the
     * words the text from there may be the start of first ([DictionaryLookup.lookUpCompleting]).
     */
    private fun lookUpAt(offset: Int, fallback: Int = offset, complete: Boolean = false) {
        val text = queryView.text.toString()
        searching()
        val onResult = { outcome: Lookup ->
            if (outcome !is Lookup.Found && fallback != offset) lookUpAt(fallback, complete = complete) else showOutcome(text, outcome, 0)
        }
        if (complete) lookup.lookUpCompleting(text, offset) { outcome ->
            onResult(outcome)
            if (outcome is Lookup.Found && queryView.text.toString() == text) {
                showContaining(text.substring(outcome.result.start, outcome.result.end.coerceAtMost(text.length)))
            }
        } else {
            lookup.lookUp(text, offset, onResult = onResult)
        }
    }

    /** "Words containing …" for [word], the word found in what was typed (kana and kanji, not too long), which searches *[word]* */
    private fun showContaining(word: String) {
        if (word.length !in 1..MAX_CONTAINING || !WordsWith.searched(word)) return
        containing.tag = word
        containing.text = getString(R.string.search_containing, word)
        containing.visibility = View.VISIBLE
    }

    /**
     * Text in Latin letters, in sections: the word [kana] (the query typed as romaji) is all of,
     * the words of its meaning, and what it might have been meant as. The query box shows it as typed.
     */
    private fun lookUpLatin(query: String, kana: String?) {
        queryView.text = query
        searching()
        lookup.lookUpLatin(query, kana, correctRomaji = romaji && ActiveLanguage.current.isJapanese) { outcome ->
            // The only word it can be shows in full, not as a tile to tap
            val only = (outcome as? Lookup.Found)?.result?.terms?.singleOrNull()
            // A form (hablara) as in a sentence: with how it's made and what it's for
            if (only != null && kana != null && ActiveLanguage.current.spaced && only.inflections.isNotEmpty() && queryView.text.toString() == query) lookup.lookUp(kana, 0) { full ->
                showOutcome(query, if (full is Lookup.Found) full else outcome, 0, whole = true)
            } else if (only != null && queryView.text.toString() == query) lookup.lookUpWord(only.expression, only.reading) { full ->
                showOutcome(query, if (full is Lookup.Found) full else outcome, 0, whole = true)
            } else {
                showOutcome(query, outcome, 0)
            }
        }
    }

    /** Words the wildcards match ([Wildcard]); the longest text without them is highlighted. */
    private fun lookUpWildcard(wildcard: Wildcard) {
        val text = queryView.text.toString()
        searching()
        lookup.lookUpWildcard(wildcard) { showOutcome(text, it, wildcard.start) }
    }

    /** [outcome] of looking up in [text], unless it changed meanwhile; the result's text starts at [shift] in it. */
    private fun showOutcome(text: String, outcome: Lookup, shift: Int, whole: Boolean = false) {
        if (queryView.text.toString() != text) return
        when (outcome) {
            is Lookup.Message -> {
                rememberNow = false
                show(Shown.Message, outcome.text)
            }
            is Lookup.Found -> {
                val start = outcome.result.start + shift
                val end = outcome.result.end + shift
                queryView.highlight = start to end
                // One word, all of it found, is in the box and the results already
                queryScroll.visibility = if (whole || start <= 0 && end >= text.length) View.GONE else View.VISIBLE
                show(Shown.Results)
                lookup.show(outcome)
                returnScroll?.let { lookup.scrollTo(it) }
                returnScroll = null
                found(text, outcome.result)
            }
        }
    }

    /** [result] found for [text]: kept in the history now if the search was asked for outright, else once it has shown a while */
    private fun found(text: String, result: LookupResult) {
        val first = result.terms.firstOrNull()
        val entry = SearchHistory.Entry(text, first?.expression.orEmpty(), first?.reading.orEmpty(), ActiveLanguage.current.code)
        forgetPending()
        if (rememberNow) {
            rememberNow = false
            history.add(entry)
            remembered = entry.query
            if (beside) showHistory()
        } else {
            pending = entry
            // A guess is kept once it's sure ([keepGuess])
            if (guess == null) main.postDelayed(rememberSoon, REMEMBER_DELAY_MS)
        }
    }

    /**
     * Puts [entry] in the history, instead of the query this visit kept last if it's that typed
     * on (たべ, then たべさせ), and not at all if it's that typed back.
     */
    private fun remember(entry: SearchHistory.Entry) {
        forgetPending()
        val last = remembered
        when {
            last == null || !(entry.query.startsWith(last) || last.startsWith(entry.query)) -> history.add(entry)
            entry.query.length >= last.length -> history.add(entry, replacing = last)
            else -> return
        }
        remembered = entry.query
        if (beside && !isDestroyed) showHistory()
    }

    private fun forgetPending() {
        main.removeCallbacks(rememberSoon)
        pending = null
    }

    /** The searches made before, each to search again or remove, and a button that removes them all */
    private fun showHistory() {
        historyList.removeAllViews()
        val entries = history.list()
        if (entries.isEmpty()) return
        historyList.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@SearchActivity).apply {
                setText(R.string.search_history)
                textSize = 14f
                alpha = 0.7f
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(this@SearchActivity, null, android.R.attr.borderlessButtonStyle).apply {
                setText(R.string.search_history_clear)
                isAllCaps = false
                setOnClickListener { confirmClearHistory() }
            })
        })
        for (entry in entries) historyList.addView(historyRow(entry), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** [entry]'s query, with the word it found under it if that's another; tapping it searches it again */
    private fun historyRow(entry: SearchHistory.Entry): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        // The one whose results are beside it
        if (beside && entry.query == input.text.toString().trim()) background = cardBackground()
        else setBackgroundResource(TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
        if (beside) setPadding(dp(12f), 0, 0, 0)
        setOnClickListener {
            hideKeyboard()
            searchFor(entry.query)
            val language = Language.find(entry.language)?.takeIf { it != ActiveLanguage.current && it in ActiveLanguage.learned() }
            if (language != null) read(language)
        }
        addView(LinearLayout(this@SearchActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6f), 0, dp(6f))
            addView(TextView(this@SearchActivity).apply {
                text = entry.query
                textSize = 18f
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            // Whose word it is, if there are several
            val language = Language.find(entry.language)?.takeIf { it != ActiveLanguage.current }
            if (language != null && chips.several) addView(TextView(this@SearchActivity).apply {
                text = Languages.english(language)
                textSize = 13f
                alpha = 0.7f
            })
            val word = listOf(entry.word, entry.reading).filter { it.isNotEmpty() }.distinct().joinToString("・")
            if (entry.word.isNotEmpty() && entry.word != entry.query) addView(TextView(this@SearchActivity).apply {
                text = getString(R.string.search_history_found, word)
                textSize = 14f
                alpha = 0.7f
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(iconButton(R.drawable.ic_cross, getString(R.string.search_history_remove, entry.query)) {
            history.remove(entry.query)
            if (remembered == entry.query) remembered = null
            showHistory()
        }.apply {
            alpha = 0.4f
            setPadding(dp(15f), dp(15f), dp(15f), dp(15f))
        })
    }

    private fun confirmClearHistory() {
        AlertDialog.Builder(this)
            .setMessage(R.string.search_history_clear_confirm)
            .setPositiveButton(R.string.search_history_clear) { _, _ ->
                history.clear()
                remembered = null
                showHistory()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Readings over the query's words, once they're found (after its results). */
    private fun showFurigana(text: String) {
        queryView.furigana = true
        lookup.parse(text) { words ->
            if (queryView.text.toString() != text) return@parse
            val rubies = mutableListOf<MarkedTextView.Ruby>()
            var offset = 0
            for (segment in words.flatten()) {
                segment.reading?.let { rubies += MarkedTextView.Ruby(offset, offset + segment.text.length, it) }
                offset += segment.text.length
            }
            queryView.rubies = rubies
        }
    }

    /** The words you have in Anki, marked in the query as in the overlay's panel. */
    private fun markQuery(text: String) {
        if (text.isEmpty()) return
        marker.execute {
            val marks = KnownWords.marksIn(this, text)
            val style = MarkStyle.of(MarkSettings(this))
            runOnUiThread {
                if (isDestroyed || queryView.text.toString() != text) return@runOnUiThread
                queryView.markStyle = style
                queryView.marks = marks
            }
        }
    }

    private enum class Shown { Hint, Message, Results }

    /** What's shown stays until the new results are there; without results, "Looking up…" if it takes a moment */
    private fun searching() {
        message.removeCallbacks(lookingUp)
        message.postDelayed(lookingUp, LOOKING_UP_MS)
    }

    private val lookingUp = Runnable { if (lookup.web.visibility != View.VISIBLE) show(Shown.Message, getString(R.string.looking_up)) }

    private fun show(what: Shown, text: String = "") {
        message.removeCallbacks(lookingUp)
        message.text = text
        message.visibility = if (what == Shown.Message) View.VISIBLE else View.GONE
        lookup.web.visibility = if (what == Shown.Results) View.VISIBLE else View.INVISIBLE
        hint.visibility = if (what == Shown.Hint || beside) View.VISIBLE else View.GONE
        header.visibility = hint.visibility
        // Without effect since Android 15, where the band itself is behind the status bar
        @Suppress("DEPRECATION")
        window.statusBarColor = getColor(if (header.visibility == View.VISIBLE) R.color.look_band else R.color.look_paper)
        nothingYet?.visibility = if (what == Shown.Hint) View.VISIBLE else View.GONE
        if (hint.visibility == View.VISIBLE) showHistory()
    }

    private fun showKeyboard() {
        getSystemService(InputMethodManager::class.java).showSoftInput(input, 0)
    }

    /**
     * The pad in the keyboard's place: what's drawn goes where the cursor is, or, once a search is
     * done, in the place of its text, as typing does. [goOn]: after its text, the page being made
     * again while drawing.
     */
    private fun startDrawing(goOn: Boolean = false) {
        val typing = input.hasFocus()
        input.showSoftInputOnFocus = false
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken, 0)
        input.requestFocus()
        if (goOn) input.post { input.setSelection(input.text.length) } else if (!typing) input.selectAll()
        if (pad == null) pad = HandwritingPad(this, drawn, ::putDrawn).also {
            padPlace.addView(it.view, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8f) })
            it.start()
        }
        padPlace.visibility = View.VISIBLE
        draw.setImageResource(R.drawable.ic_keyboard)
        getString(R.string.handwriting_keyboard).let {
            draw.contentDescription = it
            draw.tooltipText = it
        }
    }

    /** The pad away, with what it has drawn kept */
    private fun stopDrawing() {
        if (!drawing) return
        keepGuess()
        pad?.next()
        padPlace.visibility = View.GONE
        input.showSoftInputOnFocus = true
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        draw.setImageResource(R.drawable.ic_kanji_writing)
        getString(R.string.handwriting_draw).let {
            draw.contentDescription = it
            draw.tooltipText = it
        }
    }

    /** The word in the box, as the pad writes it */
    private val drawn = object : HandwritingPad.Word {
        override val before get() = input.text.getOrNull((guess?.first ?: minOf(input.selectionStart, input.selectionEnd)) - 1)

        override fun guess(text: String?) {
            // Nothing recognized yet, nothing to take back
            if (text != null || guess != null) write(text.orEmpty(), sure = false)
        }

        override fun delete() {
            val start = minOf(input.selectionStart, input.selectionEnd)
            val end = maxOf(input.selectionStart, input.selectionEnd)
            when {
                start < end -> input.text.delete(start, end)
                start > 0 -> input.text.delete(Character.offsetByCodePoints(input.text, start, -1), start)
            }
        }

        override fun done() {
            keepGuess()
            main.removeCallbacks(searchSoon)
            rememberNow = true
            search()
            hideKeyboard()
        }
    }

    /** The candidate tapped, [text], for what's on the pad: it's sure now */
    private fun putDrawn(text: String) {
        write(text, sure = true)
        keepGuess()
    }

    /** [text] in the guess's place, or at the cursor: as the guess, unless it's [sure] */
    private fun write(text: String, sure: Boolean) {
        val at = guess ?: (minOf(input.selectionStart, input.selectionEnd) until maxOf(input.selectionStart, input.selectionEnd))
        if (at.first < 0) return
        val box = input.text
        val end = at.first + text.length
        guess = if (sure || text.isEmpty()) null else at.first until end
        if (box.substring(at.first, at.last + 1) != text) {
            padWrites = true
            box.replace(at.first, at.last + 1, text)
            padWrites = false
        }
        input.setSelection(end)
        if (guess != null) box.setSpan(guessColor, at.first, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** What was guessed is meant: a search for it is one like any other, kept in the history once it has shown a while */
    private fun keepGuess() {
        guess = null
        input.text.removeSpan(guessColor)
        // Unless another candidate was tapped than the one searched, which the next search then replaces
        val text = input.text.toString().trim()
        if (steps.current?.query == text) guessSearched = false
        if (pending?.query == text) {
            main.removeCallbacks(rememberSoon)
            main.postDelayed(rememberSoon, REMEMBER_DELAY_MS)
        }
    }

    /** The box's text changed otherwise: what's on the pad has nothing to do with it any more */
    private fun dropGuess() {
        // A search shown for the guess was one all the same: ✕ after it keeps it for Back and the history
        if (guess != null) guessSearched = false
        guess = null
        input.text.removeSpan(guessColor)
        pad?.next()
    }

    private fun hideKeyboard() {
        stopDrawing()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken, 0)
        if (::content.isInitialized) content.requestFocus()
    }

    /** The app that sent the page here, if not Yomitori itself, for a card's {document-title} */
    private fun sourceApp(): String = referrer?.host?.takeIf { it != packageName }?.let(::appLabel).orEmpty()

    private fun appLabel(packageName: String): String =
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString() }.getOrDefault(packageName)

    companion object {
        /** What's typed is looked up as a word or phrase, and by its meaning, up to this many words */
        private const val FEW_WORDS = 3

        /** On a tablet on its side: how wide home is, and at most the results beside it, in dp */
        private const val HOME_DP = 420
        private const val RESULTS_DP = 760

        private const val SEARCH_DELAY_MS = 300L

        /** The same while a character is drawn: longer than between two strokes */
        private const val DRAWN_DELAY_MS = 700L

        /** "Looking up…" shows only for a search that takes longer */
        private const val LOOKING_UP_MS = 400L

        /** How long a search's results show before it's kept in the history, unless it's asked for outright */
        private const val REMEMBER_DELAY_MS = 2000L

        /** Clipboard text longer than this is no search */
        private const val MAX_PASTED = 300

        /** How long "Pasted from the clipboard" and its Undo show */
        private const val PASTED_SHOWN_MS = 15_000L

        /** The first time, the clipboard is searched only if its text was copied this recently */
        private const val FIRST_PASTE_MS = 10 * 60 * 1000L

        /** The longest word "Words containing" is offered for */
        private const val MAX_CONTAINING = 8
        const val EXTRA_QUERY = "de.niposch.yomitori.QUERY"

        /** The dictionaries chosen ([scope]), kept while the page is made again */
        private const val STATE_SCOPE = "scope"

        /** The searches Back goes back through ([steps]), kept while the page is made again */
        private const val STATE_STEPS = "steps"

        /** The profile the page is made with again */
        private const val STATE_PROFILE = "profile"

        /** Whether the pad is open, kept while the page is made again */
        private const val STATE_DRAWING = "drawing"

        /** Whether the first run was opened by itself already ([openFirstRun]) */
        private const val FIRST_RUN_PREFS = "first_run"
        private const val KEY_FIRST_RUN = "shown"

        fun intent(context: Context, query: String? = null): Intent =
            Intent(context, SearchActivity::class.java).apply { if (query != null) putExtra(EXTRA_QUERY, query) }
    }
}
