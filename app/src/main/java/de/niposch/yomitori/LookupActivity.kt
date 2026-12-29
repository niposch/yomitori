package de.niposch.yomitori

import de.niposch.yomitori.downloads.Downloads
import de.niposch.yomitori.ocr.PaddleScreenOcr
import de.niposch.yomitori.settings.languageName
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.LanguageGuess
import de.niposch.yomitori.language.Words
import de.niposch.yomitori.settings.Languages
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Insets
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.text.Selection
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.Log
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.niposch.yomitori.anki.Furigana
import de.niposch.yomitori.anki.YomitanNoteData
import de.niposch.yomitori.audio.MediaPause
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.downloads.DownloadsActivity
import de.niposch.yomitori.dictionary.DictionarySettings
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.marks.KnownWords
import de.niposch.yomitori.marks.MarkSettings
import de.niposch.yomitori.marks.MarkStyle
import de.niposch.yomitori.marks.MarkedTextView
import de.niposch.yomitori.marks.MarksActivity
import de.niposch.yomitori.ocr.ScreenOcr
import de.niposch.yomitori.saved.SavedScreens
import de.niposch.yomitori.saved.Snapshot
import de.niposch.yomitori.settings.ActiveProfile
import de.niposch.yomitori.settings.KeepOpenSettings
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.settings.RecentApps
import de.niposch.yomitori.settings.copy
import de.niposch.yomitori.settings.profilePreferences
import de.niposch.yomitori.share.FileTransfer
import de.niposch.yomitori.share.ShareMenu
import de.niposch.yomitori.share.ShareTargets
import de.niposch.yomitori.stats.LookupHistory
import de.niposch.yomitori.stats.get
import de.niposch.yomitori.translation.Lfm2Translation
import de.niposch.yomitori.translation.ScreenTranslation
import de.niposch.yomitori.translation.TranslatedBoxes
import de.niposch.yomitori.translation.TranslationService
import de.niposch.yomitori.translation.TranslationSettings
import de.niposch.yomitori.translation.TranslationStrip
import de.niposch.yomitori.translation.Translations
import java.io.File
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Transparent screen over the current app: tap a text box, then tap a word in it to look it up in
 * the imported dictionaries, or select text to copy it or send it to a dictionary app.
 */
class LookupActivity : Activity() {

    private lateinit var overlay: OverlayView
    private lateinit var panel: SheetPanel
    private lateinit var scroll: ScrollView
    private lateinit var textView: MarkedTextView
    private lateinit var editor: EditText // the panel's text being corrected, in its place
    private lateinit var alternatives: LinearLayout // what OCR thought a character beside the cursor might be, to put in its place
    private var editing = false
    private var hiddenForEdit: List<View> = emptyList() // what showed before, and shows again after
    private var editedAll: String? = null // all boxes' text as corrected, for translating and sharing it
    private lateinit var resultsScroll: ScrollView
    private lateinit var resultsList: LinearLayout

    // The panel is a sheet over the bottom of the screen ([placeSheet]): a box's icons in a row
    // that scrolls (Copy, Select all, Translate, Share, Correct, Join, Read again, Hide), the round
    // button at its right end; then the word looked up in short ([preview]), or, pulled up
    // ([sheetFull]), the box's text, its translation and the results. Done, while the text is corrected.
    private lateinit var actions: LinearLayout
    private lateinit var sheetMenuButton: ImageButton // ⋯, what else can be done with the sheet's text ([showSheetMenu])
    private var sheetFull = false // pulled up: stays so for the next word, until slid down
    private var sheetMax = false // pulled up further, over all of the screen
    private var allShown = false // all boxes' text ([showAll]), which gets more room than one box's
    private var sheetFullBeforeAll: Boolean? = null // what [sheetFull] was before all boxes' text pulled it up, for the next box
    private lateinit var preview: LinearLayout
    private lateinit var sheetBody: FrameLayout // [preview] and [panelContent]

    /** How far the sheet is pulled up: the word in short, the box's text and the results too, or over all of the screen */
    private enum class SheetLevel { SHORT, FULL, MAX }

    /** Where the sheet rests, or is on its way to */
    private val sheetLevel get() = if (aside) SheetLevel.MAX else if (!sheetFull) SheetLevel.SHORT else if (sheetMax) SheetLevel.MAX else SheetLevel.FULL

    /** While it moves: the highest it goes or comes from, which it's laid out as meanwhile, the rest of it below the screen */
    private var movingLevel: SheetLevel? = null
    private val laidOut get() = if (compact) SheetLevel.SHORT else maxOf(sheetLevel, movingLevel ?: SheetLevel.SHORT)

    /** With a tablet's room on its side, the sheet is a panel there, as high as the screen, and always shows all of it */
    private val aside by lazy { goesAside() }

    /** On a tablet on its side; on a phone too over a video, whose other lines at the side can then be tapped, where across the bottom it would cover them */
    private fun goesAside() = sideBySide || CaptureStore.moment != null && resources.configuration.run { screenWidthDp >= PHONE_ASIDE_DP && screenWidthDp > screenHeightDp }

    private var sheetOnLeft = false // which side that is: not the one of the word tapped ([keepClear])
    private var fullHeight = 0 // of the sheet the last time it was laid out as [SheetLevel.FULL]
    private lateinit var previewHead: TextView
    private var previewHeadFull: CharSequence = "" // the preview's line with its mark's rule's name
    private var previewHeadShort: CharSequence = "" // without the name, for when the line wouldn't fit with it
    private lateinit var tabsButton: TextView // the results' tabs: the one chosen and how many results it has, tapped the others
    private var resultTabs: List<Pair<String, Int>> = emptyList() // each tab and its results, All ("") first; empty with none to choose
    private var selectedTab = ""
    private lateinit var previewSpeaker: ImageButton
    private lateinit var previewAnki: TextView
    private lateinit var previewDownloads: TextView // instead of it where there are no dictionaries yet
    private var liftAnimation: ValueAnimator? = null
    private lateinit var buttons: LinearLayout
    private lateinit var joinDoneButton: ImageButton // while joining, in place of the others
    private lateinit var translateBoxButton: ImageButton
    private lateinit var boxActions: List<View>
    private lateinit var ownButtons: Map<SheetTool, ImageButton>
    private lateinit var sheetTools: LinearLayout // those chosen, and the apps the sentence can go to ([showSheetTools])
    private lateinit var misread: LinearLayout // what else OCR may have seen in the word ([showMisread])
    private lateinit var misreadRow: View

    // Join: a tap on a box joins it onto the one in the panel, until Done ([setJoining]), as the line above the row says
    private var joining = false
    private lateinit var joinHint: TextView
    private var resultsShown: View? = null // what's under the panel's text, shown once joining is done ([showResults])

    // The round button's icons, in a tray it's the end of, out while no box is shown ([showTray])
    private lateinit var tray: BarTray
    private var trayIcons: List<ImageButton> = emptyList()
    private var trayLaidOut: OverlayPlaces.Fit? = null // its icons' size and how many show, as it's laid out
    private var trayScroll: HorizontalScrollView? = null // its icons' row, scrolled back to the round button whenever the tray shows ([scrollTrayHome])
    private var trayFromHome = 0 // how far the row is scrolled from the round button, px, kept when it's laid out again
    private var statsShown = false // the panel shows the screen's stats, instead of nothing, until a box is tapped
    private lateinit var marksButton: ImageButton
    private lateinit var furiganaButton: ImageButton
    private lateinit var translateButton: ImageButton
    private lateinit var closeButton: ImageButton
    private lateinit var wordsButton: ImageButton
    private lateinit var saveButton: ImageButton
    private lateinit var captureAgainButton: ImageButton
    private lateinit var ocrOnlyButton: ImageButton
    private lateinit var compareButton: ImageButton
    private lateinit var profileButton: ImageButton
    private lateinit var languageButton: ImageButton
    private lateinit var languageChip: TextView
    private lateinit var moreButton: ImageButton // ⋯, all of them with their names ([showMoreMenu])
    private lateinit var statsButton: ImageButton

    // Save: the file the screen was saved to (by Save, not kept as recent), until a tap on Save again or Undo removes it
    private var savedFile: File? = null
    private lateinit var undoBar: LinearLayout
    private lateinit var undoText: TextView
    private val hideUndo = Runnable { undoBar.visibility = View.GONE }

    // OCR only: the app's own text left out, every box OCR's. Null: as set for the app ([ocrOnlyApps])
    private var ocrOnlyHere: Boolean? = null
    private var ocrRead: List<TextBlock>? = null // what OCR read on [ocrReadOf], to scan it again without the app's text
    private var ocrReadOf: Bitmap? = null
    private var ocrMillis: Long? = null // how long OCR took on this screen
    private var comparing = false // a replayed screen's boxes outlined against those saved with it

    // Translate: every box's text translated over it, as Google Lens does, or those held for it ([refreshScreenTranslation])
    private val translatedBoxes = TranslatedBoxes()
    private var screenTranslating by translatedBoxes::all
    private var screenSlowly = false // by LFM2 (文A held), else by the services in their order
    private var screenTranslationsSlowly = false // whether screenTranslations are LFM2's
    @Volatile private var screenGeneration = 0 // a new one when Translate stops or changes how: what was asked before isn't translated any more
    private val screenTranslator: ExecutorService = Executors.newFixedThreadPool(SCREEN_TRANSLATIONS_AT_ONCE)

    // Every box translated by LFM2 in the background, one after another, as soon as the overlay opens
    // ([translateInBackground]): what's waiting, the box tapped first, and what was asked for this screen
    private val backgroundTranslator: ExecutorService = Executors.newSingleThreadExecutor()
    private val backgroundQueue = ArrayDeque<String>()
    private val backgroundAsked = HashSet<String>()
    private var backgroundRunning = false
    private val screenTranslations = HashMap<String, String>() // a box's text and its translation, while the overlay is open
    private val screenTranslatedBy = HashMap<String, String>() // and the type of the service that made it
    private val translatingTexts = HashSet<String>() // being translated
    private val untranslated = HashSet<String>() // no service had a translation, until Translate is tapped again
    private var screenTranslationTold = false // that it couldn't translate, or is downloading, once per Translate
    private var translationScreenOf: Bitmap? = null // the frozen screen the overlay has a copy of with readable pixels

    // The app the overlay opened an activity of since it was last in front ("": unknown), for whether it's kept open ([leftOpenHere])
    private var startedInto: String? = null
    // When the overlay was last in front (uptime millis): an app in front since was switched to ([LeftOpen.shownUntil])
    private var resumedAt = 0L

    private lateinit var lookup: DictionaryLookup
    private lateinit var resultsWebFrame: FrameLayout
    private var shownBlock: TextBlock? = null // the box whose text the panel shows, for the on-screen highlight
    private var lookedUp: Pair<Int, Int>? = null // the looked-up word in the panel's text, whose sentence is translated
    private var shownFound: Lookup.Found? = null // its results
    private var steppedTo: Pair<Int, Int>? = null // the word a swipe went to ([stepWord]) until its results are back, or without any
    private var picked: Pair<Int, Int>? = null // what the highlight's handles were dragged to, in the panel's text ([dragHandle]), or Select all
    private var handleDragging = false

    /** A finger sliding over [block]'s text from character [from]: what it has crossed so far ([slideOver]) */
    private class Slide(val block: TextBlock, val from: Int) {
        var range: Pair<Int, Int>? = null

        /** Held rather than swiped: the word under the finger, which stays selected, once it's known ([holdText]) */
        var word: Pair<Int, Int>? = null
    }
    private var slide: Slide? = null
    private var slideSpent = false // the finger did something else on the text, and selects nothing until it's lifted

    // While a handle is dragged ([dragHandle]): the word to look up once the lookup under way is
    // back, and whether the word last found counts as looked up when that is
    private var slideWanted: Pair<Int, Int>? = null // where, and how far a word may reach
    private var slideLooking = false
    private var slideCounts = false

    // While a finger slides, the panel shows only the word under it in brief ([setCompact]): what it
    // shows otherwise is hidden, and the lookup last shown in brief is shown in full once it's lifted
    private lateinit var brief: TextView
    private lateinit var panelContent: LinearLayout
    private var compact = false
    private var briefOutcome: Lookup? = null
    private var panelSource = R.string.scope_box // where the panel's text is from: a box or all boxes
    private lateinit var translation: TranslationStrip // the box's text translated, with Translate in its row

    private val dp by lazy { resources.displayMetrics.density }
    private var systemBars = Insets.NONE
    private var hasText = false
    private lateinit var root: FrameLayout
    private lateinit var translationPill: TextView // over a translated screen, the way back ([showTranslationPill])
    private lateinit var frame: ScanFrame // round the screen while the overlay is open
    private lateinit var badge: OverlayBadge // the screen in short, until a box is tapped; tapped, its icons
    private val places by lazy { OverlayPlaces(this) }
    private var barFrom = 0f to 0f // where the round button and its tray were when a finger started to drag them
    private var dragging = false // the badge or the panel, which then stays where the finger has it
    private val scanner: ExecutorService = Executors.newSingleThreadExecutor() // OCR, apart from lookups
    private var readBlocks: List<TextBlock> = emptyList() // the boxes as read with the screen, before fixes
    private var fixes = BoxFixes() // areas read and boxes removed by hand
    private var scanning = false
        set(value) {
            field = value
            if (::frame.isInitialized) frame.scanning = value
        }
    private var pendingTap: Pair<Int, Int>? = null // a tap outside the boxes while scanning
    private var pendingClose = false // and with nothing open: the overlay closes if there turns out to be no text near it
    private var pendingSave = false // Save tapped while scanning: saved once the scan is done
    private var pendingShare = false // Save held while scanning: sent to an app once the scan is done
    private var shownScreenshot: Bitmap? = null // CaptureStore's when this screen was shown
    private var shownMoment: Moment? = null // and what an app sent with its text
    private val saver: ExecutorService = Executors.newSingleThreadExecutor()
    private var captureGeneration = 0 // tells a scan's result from an older capture's, or the same screen's before OCR only was switched
    private var screenNumber = 0 // tells the screen shown from one shown before it in the same overlay
    private val marker: ExecutorService = Executors.newSingleThreadExecutor() // words from Anki to mark
    private var markGeneration = 0

    /** Each box's text in words with their readings, as the dictionaries split it ([refreshReadings]) */
    private val parsed = HashMap<String, List<List<Furigana.Segment>>>()
    private var readingGeneration = 0
    private var panelReadingsFor: String? = null // the panel text its furigana are for
    private var markStats: MarkStats? = null // null: nothing to mark (not synced, or off here)
    private var marksAvailable = false // synced at least once, so the Marks button has something to switch
    private val onKnownWordsChanged: () -> Unit = { refreshMarks() }
    private val history by lazy { LookupHistory.get(this) }

    // A word looked up often enough, or with a card added now, is marked or no longer marked as looked up
    private val onHistoryChanged: () -> Unit = { runOnUiThread { if (!isDestroyed) refreshMarks() } }
    /** Where a box was tapped last on this screen */
    private var lastTap: Pair<Int, Int>? = null
    private var panelMarksFor: String? = null // the panel text the marks in it are for

    /** The settings profile for the app the screen is from, while the overlay is open */
    private lateinit var profile: ActiveProfile.Use

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        latest = WeakReference(this)
        val captured = Profiles(this).forApp(CaptureStore.sourcePackage)
        profile = ActiveProfile.use(profileHere())
        if (profile.profile != captured) CaptureStore.makeBoxes()
        screenTranslating = keepTranslating
        screenSlowly = keepTranslating && keepSlowly
        keepTranslating = false
        keepSlowly = false
        translatedBoxes.restore(keepHeld)
        keepHeld = emptySet()
        rememberApp()
        // Edge-to-edge is the default from Android 15 on, but still has to be requested on 14.
        @Suppress("DEPRECATION")
        window.setDecorFitsSystemWindows(false)
        lookup = DictionaryLookup(
            this,
            // The page's or book's title, else the app's name (a saved screen's may be from another phone)
            { CaptureStore.source.title ?: CaptureStore.replay?.saved?.appLabel ?: CaptureStore.pictureLabel ?: appLabel(CaptureStore.sourcePackage) },
            { CaptureStore.screenshot },
            ::selectedText,
            { CaptureStore.source.copy(url = CaptureStore.pageUrl) },
            onSwipe = ::stepWord,
            moment = { CaptureStore.moment },
        ) {
            // The box tapped (around the boxes joined into it); all boxes ("All") are the whole screen
            shownBlock?.bounds
        }
        // The preview's + Anki says what the first result's card button says, once Anki was asked
        lookup.onCard = { index, label, enabled ->
            if (index == 0 && ::previewAnki.isInitialized) {
                previewAnki.text = label
                previewAnki.isEnabled = enabled
                previewAnki.alpha = if (enabled) 1f else 0.6f
                previewAnki.visibility = if (previewSpeaker.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            }
        }
        // The results' tabs, chosen with the sheet's icon rather than a line of them over the results
        lookup.onTabs = { tabs, selected ->
            resultTabs = tabs.takeIf { it.size > 1 }.orEmpty()
            selectedTab = selected
            showTabsButton()
        }
        setContentView(buildContent())
        // The phone turned under the overlay: what it shows is no longer where it was
        if (screenTurned()) return finish()
        shownScreenshot = CaptureStore.screenshot
        shownMoment = CaptureStore.moment
        showStatusBar()
        newScreen()
        showScreen()
        startScan()
        if (!tapAgain() && !showSelection() && !showCursorWord()) showHint()
        KnownWords.listeners += onKnownWordsChanged
        history.listeners += onHistoryChanged
        refreshMarks()
        KnownWords.syncIfDue(this)
    }

    /**
     * The profile for what's shown: the one chosen or said for it, else that of the language the
     * scanner is set to, else the app's, if it has one of its own, else that of the language learned
     * that the screen's text is in ([LanguageGuess]).
     */
    private fun profileHere(): Int {
        CaptureStore.profile?.let { return it }
        return profileFor(CaptureStore.blocks)
    }

    /** The profile for a screen with [blocks] on it, by the scanner's language, its app or its text */
    private fun profileFor(blocks: List<TextBlock>): Int {
        val profiles = Profiles(this)
        val app = CaptureStore.sourcePackage
        profiles.scannerLanguage?.let { code -> profiles.forLanguage(code, app)?.let { return it } }
        val usual = profiles.forApp(app)
        if (app != null && app in profiles.get(usual)?.apps.orEmpty()) return usual
        val learned = Languages.learned(this)
        if (learned.size < 2) return usual
        val text = blocks.joinToString("\n") { it.text }.take(GUESS_CHARACTERS)
        return profiles.forLanguage(LanguageGuess.of(text, learned, Language.of(profiles.language(usual)), screen = true).code, app) ?: usual
    }

    /**
     * Which languages a picture's text may be in, if it's for the text to say: all those learned,
     * with the scanner set to find it out, no profile for the app, and too little text of the app's to tell by
     */
    private fun languagesHere(): List<Language>? {
        val profiles = Profiles(this)
        val learned = Languages.learned(this)
        val app = CaptureStore.sourcePackage
        return learned.takeIf {
            it.size > 1 && CaptureStore.profile == null && profiles.scannerLanguage == null &&
                (app == null || app !in profiles.get(profiles.forApp(app))?.apps.orEmpty()) &&
                CaptureStore.blocks.sumOf { block -> block.text.count(Char::isLetter) } < SOME_TEXT
        }
    }

    /** OCR has read what's in the pictures: whether that's in another language than the one read now, in which it's read again */
    private fun languageRead(tap: Pair<Int, Int>?): Boolean {
        if (CaptureStore.profile != null || hasText) return false
        return readAs(profileFor(readBlocks), tap)
    }

    /** What's shown is in profile [id]'s language, found out by itself: read in it, unless it is already */
    private fun readAs(id: Int, tap: Pair<Int, Int>?): Boolean {
        if (id == profile.profile) return false
        CaptureStore.read(id, byHand = false)
        keepTap = tap
        recreate()
        return true
    }

    /** Reads the screen in [language] instead, and looks up what was tapped there last ([at]); [byHand]: it's what's read from now on */
    private fun readIn(language: Language, at: Pair<Int, Int>?, byHand: Boolean) {
        val profiles = Profiles(this)
        val id = profiles.forLanguage(language.code, null) ?: return
        CaptureStore.read(id, byHand)
        // A video's line is in its own language, which says nothing of what's read elsewhere
        if (byHand && CaptureStore.moment == null) {
            profiles.default = id
            profiles.scannerLanguage = language.code
        }
        keepTap = at
        recreate()
    }

    /** The place tapped before the language changed ([readIn]), tapped again */
    private fun tapAgain(): Boolean {
        val (x, y) = keepTap ?: return false
        keepTap = null
        val block = overlay.blockAt(x, y)
        if (block != null) showBlock(block, x, y) else if (scanning) pendingTap = x to y
        return block != null
    }

    /** The language found out by itself, for every screen, or one of those learned for all of them. A video's line has its own, changed for it alone. */
    private fun changeLanguage() {
        val learned = Languages.learned(this)
        val profiles = Profiles(this)
        val auto = CaptureStore.moment == null
        val names = (if (auto) listOf(getString(R.string.language_auto)) else emptyList()) + learned.map(Languages::label)
        val languages = (if (auto) listOf(null) else emptyList()) + learned
        val chosen = if (auto) languages.indexOfFirst { it?.code == profiles.scannerLanguage } else languages.indexOf(ActiveLanguage.current)
        AlertDialog.Builder(this)
            .setTitle(R.string.language_button)
            .setSingleChoiceItems(names.toTypedArray(), chosen) { dialog, which ->
                dialog.dismiss()
                val language = languages[which]
                when {
                    language != null -> readIn(language, lastTap, byHand = true)
                    profiles.scannerLanguage != null || CaptureStore.profileByHand -> {
                        profiles.scannerLanguage = null
                        CaptureStore.forgetProfile()
                        keepTap = lastTap
                        recreate()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Back over its app as it was left: nothing new to show
        if (intent.getBooleanExtra(EXTRA_CAME_BACK, false)) return
        setIntent(intent)
        // A screen from an app with another profile: its settings, from the start
        if (profileHere() != profile.profile) return recreate()
        // The sheet is made for its place
        if (goesAside() != aside) return recreate()
        // Another screen starts in Japanese, unless it's to go on as the one before (scrolled, read
        // again) or it's a picture opened to be translated
        translatedBoxes.clear()
        if (keepTranslating) {
            screenTranslating = true
            screenSlowly = keepSlowly
        }
        keepTranslating = false
        keepSlowly = false
        if (keepHeld.isNotEmpty()) translatedBoxes.restore(keepHeld)
        keepHeld = emptySet()
        rememberApp()
        place()
        overlay.blocks = CaptureStore.blocks
        shownScreenshot = CaptureStore.screenshot
        shownMoment = CaptureStore.moment
        showStatusBar()
        newScreen()
        showScreen()
        startScan()
        if (!showSelection() && !showCursorWord()) showHint()
        refreshMarks()
        KnownWords.syncIfDue(this)
    }

    /** Whether the live screen the overlay is on was read upright and is on its side now, or the other way round */
    private fun screenTurned(): Boolean {
        if (CaptureStore.notLive) return false
        val picture = CaptureStore.screenshot ?: return false
        val screen = windowManager.maximumWindowMetrics.bounds
        return (picture.width > picture.height) != (screen.width() > screen.height())
    }

    /** The status bar, unless it was hidden in the app that sent its text: it would cover what's at the app's top */
    private fun showStatusBar() {
        val bars = window.insetsController ?: return
        bars.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (shownMoment?.hideStatusBar == true) bars.hide(WindowInsets.Type.statusBars()) else bars.show(WindowInsets.Type.statusBars())
    }

    /** Another screen in the overlay: not saved yet, read as set for its app, with its own OCR */
    private fun newScreen() {
        screenNumber++
        lastTap = null
        savedFile = null
        pendingShare = false
        undoBar.removeCallbacks(hideUndo)
        undoBar.visibility = View.GONE
        ocrOnlyHere = null
        ocrRead = null
        ocrReadOf = null
        ocrMillis = null
        statsShown = false
        synchronized(backgroundQueue) {
            backgroundQueue.clear()
            backgroundAsked.clear()
        }
    }

    override fun onStart() {
        super.onStart()
        showing = true
        leftOpen = null
        YomitoriAccessibilityService.instance?.sheetShows(panel.visibility == View.VISIBLE)
    }

    override fun onResume() {
        super.onResume()
        startedInto = null
        resumedAt = SystemClock.uptimeMillis()
        inFront = WeakReference(this)
        profile.resume()
        // Not over a saved screen: the video playing then isn't the one it's from
        if (!CaptureStore.notLive && profilePreferences(PREFS).getBoolean(KEY_PAUSE_MEDIA, false)) MediaPause.hold(this) else MediaPause.release(this)
    }

    override fun onPause() {
        if (inFront?.get() === this) inFront = null
        super.onPause()
    }

    override fun onStop() {
        if (!isFinishing && !isChangingConfigurations) {
            leftOpen = leftOpenHere()
            if (leftOpen != null) YomitoriAccessibilityService.instance?.overlayLeft()
        }
        profile.release()
        // Opening again with another profile's settings decides in onResume
        if (!isChangingConfigurations) MediaPause.release(this)
        showing = false
        YomitoriAccessibilityService.instance?.sheetShows(false)
        // The keyboard Yomitori hid for the capture may show again, for the app it belongs to.
        YomitoriAccessibilityService.instance?.restoreKeyboard()
        super.onStop()
    }

    // Every startActivity of the overlay's comes through here
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        startedInto = intent.`package` ?: intent.component?.packageName ?: packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName ?: ""
        super.startActivityForResult(intent, requestCode, options)
    }

    /**
     * What brings the overlay back when it's switched away from (Home, Recents, another app) and
     * its app comes to the front again, if Keep open is on for that app ([KeepOpenSettings]):
     * not for a saved screen or a picture, which have no app below, nor when the overlay itself
     * opened that app (a link opened in the browser it's over) or one it can't tell (a chooser).
     */
    private fun leftOpenHere(): LeftOpen? {
        val app = sourceApp() ?: return null
        if (CaptureStore.notLive || YomitoriAccessibilityService.instance == null) return null
        val settings = KeepOpenSettings(this, profile.profile)
        if (!settings.isOnFor(app)) return null
        // The resolver's or a chooser's ("android"): what's picked in it may be the app
        if (startedInto.let { it == app || it == "android" || it == "" }) return null
        return LeftOpen(
            app, SystemClock.uptimeMillis(), settings.limitMillis, frozen = overlay.frozen != null, translating = screenTranslating,
            slowly = screenTranslating && screenSlowly, held = translatedBoxes.heldTexts.toSet(),
            shownUntil = resumedAt, taskId = taskId, activity = WeakReference(this),
        )
    }

    /**
     * Out of correcting the text (keeping it: there's no cancelling), back from results looked up
     * in a definition to those they're from, from a box to the overview, the stats and the round
     * button's icons closed, else as usual
     */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            editing -> applyEdit()
            joining -> setJoining(false)
            ::lookup.isInitialized && lookup.back() -> {}
            // Away at once, however far it's pulled up; again before it's gone, the scanner too
            hasText && !sheetClosing -> closeSheet()
            statsShown -> closeStats()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    /**
     * Gone at once, as it opens: sliding down, its glowing edge would run over the screen like a scan
     * line. Android slides some closed tasks whatever they ask for, so there's nothing left to see of it.
     */
    override fun finish() {
        window.decorView.alpha = 0f
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    /** Closed for the next one to open ([closeBehind]) */
    private var replaced = false

    override fun onDestroy() {
        lookup.close()
        translation.close()
        screenTranslator.shutdownNow()
        backgroundTranslator.shutdownNow()
        scanner.shutdownNow()
        saver.shutdown() // a save under way finishes
        marker.shutdownNow()
        KnownWords.listeners -= onKnownWordsChanged
        history.listeners -= onHistoryChanged
        profile.release()
        if (isFinishing) CaptureStore.releaseMoment(shownMoment)
        // What the next one opens on isn't this one's to let go
        if (isFinishing && !replaced) {
            leftOpen = null
            CaptureStore.onClosed?.invoke()
            CaptureStore.onClosed = null
            // ~10 MB; not a new capture's, which a scroll of the app below has taken by now (scrollApp)
            if (shownScreenshot == null || CaptureStore.screenshot === shownScreenshot) CaptureStore.releasePixels()
        }
        super.onDestroy()
    }

    private fun buildContent(): FrameLayout {
        // The sheet goes on behind the navigation bar ([SheetPanel.footColor])
        root = FrameLayout(this).apply { clipChildren = false }
        // A double tap zooms: the tap outside the boxes before it isn't remembered for when images are read
        overlay = OverlayView(
            this, CaptureStore.blocks, ::showBlock, ::onEmptyTap, ::scrollApp, ::holdBlock,
            onHoldText = ::holdText,
            onHoldEmpty = ::holdScreen,
            onDoubleTap = {
                pendingTap = null
                pendingClose = false
            },
            onSlide = ::slideOver,
            onSlideEnd = ::slideEnded,
            onHandle = ::dragHandle,
            onHandleEnd = ::handleLetGo,
        )
        root.addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        textView = MarkedTextView(this).apply {
            setTextIsSelectable(true)
            textSize = 22f
            setLineSpacing(0f, 1.2f)
            onSelection = ::textSelected
            wordAt = { at -> parsed[text.toString()]?.let { FieldCursor.word(ScreenWords.of(it).words, at) } }
        }
        listenForWordTaps()
        // Where its cursor goes, what OCR thought the characters beside it might be instead ([showAlternatives])
        editor = object : EditText(this) {
            override fun onSelectionChanged(selStart: Int, selEnd: Int) {
                super.onSelectionChanged(selStart, selEnd)
                if (::alternatives.isInitialized) showAlternatives()
            }
        }.apply {
            textSize = 22f
            setLineSpacing(0f, 1.2f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            visibility = View.GONE
        }
        scroll = textScrollView()
        // Its text fades out over the results rather than running into them
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.setFadingEdgeLength((24 * dp).toInt())
        // Smaller once results show under it: the word looked up stays in sight
        scroll.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom -> if (bottom - top != oldBottom - oldTop) scroll.post(::showWordInText) }
        scroll.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(textView)
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        })
        translation = TranslationStrip(this, ::translationContext, offer = false, source = ::translationSource)

        resultsList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (8 * dp).toInt(), 0, 0)
        }
        // As high whatever the results are ([sizeSheet]): the sheet stays still from word to word
        resultsWebFrame = FrameLayout(this)
        resultsWebFrame.addView(lookup.web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        resultsWebFrame.visibility = View.GONE
        resultsScroll = ScrollView(this)
        resultsScroll.addView(resultsList)
        resultsScroll.visibility = View.GONE

        // In the colour buttons' words have
        val iconTint = Button(this, null, android.R.attr.borderlessButtonStyle).textColors
        // Icons only: holding one shows its name, unless a long press does something else
        fun icon(drawable: Int, label: Int, onClick: () -> Unit) =
            ImageButton(this).apply {
                setImageResource(drawable)
                contentDescription = getString(label)
                tooltipText = contentDescription
                background = themeDrawable(android.R.attr.selectableItemBackgroundBorderless)
                imageTintList = iconTint
                setOnClickListener { onClick() }
            }
        // The round button's icons, in the tray beside it ([showTray])
        // Tapped, on or off; held, their menus
        marksButton = icon(R.drawable.ic_marks, R.string.marks_button) { toggleMarks() }.apply {
            setOnLongClickListener { showMarksMenu(); true }
        }
        furiganaButton = icon(R.drawable.ic_furigana, R.string.furigana_button) { toggleFurigana() }.apply {
            setOnLongClickListener { showFuriganaMenu(); true }
        }
        wordsButton = icon(R.drawable.ic_word_brackets, R.string.words_button) { toggleWords() }.apply {
            setOnLongClickListener { showWordsMenu(); true }
        }
        // Held, by LFM2
        translateButton = icon(R.drawable.ic_translate, R.string.translate_screen) { toggleScreenTranslation() }.apply {
            if (Lfm2Translation.inApk) setOnLongClickListener { toggleScreenTranslation(slowly = true); true }
        }
        closeButton = icon(R.drawable.ic_cross, R.string.close_scanner) { finish() }
        // Held, the screen sent to an app
        saveButton = icon(R.drawable.ic_saved_screens, R.string.save_screen) { saveScreen() }.apply {
            setOnLongClickListener { shareScreen(); true }
        }
        captureAgainButton = icon(R.drawable.ic_capture_again, R.string.capture_again) { captureAgain() }
        // Held, its menu: this screen and the app apart
        ocrOnlyButton = icon(R.drawable.ic_ocr_only, R.string.ocr_only) { toggleOcrOnly() }.apply {
            setOnLongClickListener { showOcrOnlyMenu(); true }
        }
        compareButton = icon(R.drawable.ic_compare, R.string.compare) { toggleCompare() }
        profileButton = icon(R.drawable.ic_profile, R.string.profile_button) { showProfileMenu() }
        languageButton = icon(R.drawable.ic_language, R.string.language_button) { changeLanguage() }
        moreButton = icon(R.drawable.ic_more, R.string.more_buttons) { showMoreMenu() }
        statsButton = icon(R.drawable.ic_stats, R.string.stats_button) { toggleStats() }
        // Dragged by any part of it, the round button along with it
        tray = BarTray(this).apply {
            onStart = ::startBarDrag
            onDrag = ::dragBar
            onDrop = ::dropBar
            keepFromBackGesture()
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(themeColor(android.R.attr.colorBackground))
                cornerRadius = OverlayBadge.SIZE_DP * dp / 2
            }
            elevation = 8 * dp
            isClickable = true // taps between its icons don't reach the boxes
            visibility = View.GONE
        }

        // The results' tabs in short, instead of a line of them over the results
        tabsButton = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(iconTint)
            val pad = (10 * dp).toInt()
            setPadding(pad, 0, pad, 0)
            background = themeDrawable(android.R.attr.selectableItemBackgroundBorderless)
            visibility = View.GONE
            maxWidth = (160 * dp).toInt()
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { showTabsMenu(it) }
        }
        // What's done often; the rest in ⋯, with its name
        translateBoxButton = icon(R.drawable.ic_translate, R.string.translate_box) { translateShown() }
        ownButtons = mapOf(
            SheetTool.TRANSLATE to translateBoxButton,
            SheetTool.COPY to icon(R.drawable.ic_copy, R.string.copy) { ShareMenu.copy(this, barText()) },
            SheetTool.CORRECT to icon(R.drawable.ic_edit, R.string.edit_text) { startEdit() },
            SheetTool.SHARE to icon(R.drawable.ic_share, R.string.share) { showShareMenu() },
        )
        sheetTools = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        showSheetTools()
        joinDoneButton = icon(R.drawable.ic_done, R.string.join_done) { setJoining(false) }
        sheetMenuButton = icon(R.drawable.ic_more, R.string.more_buttons) { showSheetMenu() }
        // Which language the word is looked up in, and a tap for another, with more than one learned
        languageChip = TextView(this).apply {
            val auto = CaptureStore.moment == null && Profiles(context).scannerLanguage == null
            text = SpannableStringBuilder(ActiveLanguage.current.code.uppercase()).apply {
                if (auto) append("\n").append(getString(R.string.language_auto_short), RelativeSizeSpan(0.7f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            setLineSpacing(0f, 0.85f)
            contentDescription = getString(if (auto) R.string.language_now_auto else R.string.language_now, languageName())
            tooltipText = contentDescription
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(iconTint)
            background = themeDrawable(android.R.attr.selectableItemBackgroundBorderless)
            setOnClickListener { changeLanguage() }
        }
        actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val size = (44 * dp).toInt()
            addView(sheetTools, LinearLayout.LayoutParams(WRAP_CONTENT, size))
            addView(FrameLayout(context).apply { addView(tabsButton, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT)) }, LinearLayout.LayoutParams(0, size, 1f))
            if (ActiveLanguage.learned().size > 1) addView(languageChip, LinearLayout.LayoutParams(size, size))
            for (button in listOf(joinDoneButton, sheetMenuButton, icon(R.drawable.ic_cross, R.string.close_sheet) { closeSheet() })) addView(button, LinearLayout.LayoutParams(size, size))
        }
        // Hidden while boxes are joined, but for Done
        boxActions = listOf(sheetTools, languageChip, sheetMenuButton)

        // While the text is corrected: what a character may be instead, OCR thought; Done, which puts it in the box ([applyEdit])
        alternatives = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        buttons = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            visibility = View.GONE
        }
        buttons.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(alternatives)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        buttons.addView(icon(R.drawable.ic_done, R.string.edit_done) { applyEdit() }, LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()))

        // Pulled up, all of it; slid down, the word in short, then closed
        val handle = FrameLayout(this).apply {
            contentDescription = getString(R.string.panel_handle)
            addView(View(this@LookupActivity).apply {
                background = GradientDrawable().apply {
                    setColor(getColor(R.color.brand_yellow))
                    cornerRadius = 2 * dp
                }
            }, FrameLayout.LayoutParams((36 * dp).toInt(), (4 * dp).toInt(), Gravity.CENTER))
            setOnClickListener { if (sheetMax) setSheetMax(false) else sheetUp() }
        }

        joinHint = TextView(this).apply {
            textSize = 15f
            setText(R.string.join_hint)
            setTextColor(themeColor(android.R.attr.colorAccent))
            setPadding(0, (6 * dp).toInt(), 0, 0)
            visibility = View.GONE
        }
        misread = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        misreadRow = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
            visibility = View.GONE
            addView(misread)
        }
        panelContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(translation.view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(resultsScroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(resultsWebFrame, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        // The word looked up in short: a line with its headword, reading, mark, audio and + Anki; its
        // conjugation, its first meaning; tapped or pulled up, all of it
        previewHead = TextView(this).apply {
            textSize = 16f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(themeColor(android.R.attr.textColorPrimary))
            // Narrower once + Anki shows: the rule's name again only if it still fits
            addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ -> if (right - left != oldRight - oldLeft) post { fitPreviewHead() } }
        }
        previewSpeaker = iconButton(R.drawable.ic_volume, R.string.preview_audio) { lookup.playAudio(0) }.apply {
            imageTintList = ColorStateList.valueOf(themeColor(android.R.attr.colorAccent))
        }
        previewAnki = chip { lookup.addCard(0) }
        previewDownloads = chip(::openDownloads).apply { setText(R.string.open_downloads) }
        brief = TextView(this).apply {
            textSize = 16f
            setTextColor(themeColor(android.R.attr.textColorPrimary))
            minLines = 3
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (2 * dp).toInt(), 0, (8 * dp).toInt())
            // Never lower for the next word, so the sheet doesn't go up and down ([showHint] ends that)
            addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ -> if (bottom - top > minimumHeight) minimumHeight = bottom - top }
        }
        preview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(this@LookupActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(previewHead, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(previewSpeaker, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                for (chip in listOf(previewAnki, previewDownloads)) addView(chip, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = (4 * dp).toInt() })
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(brief, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            visibility = View.GONE
            setOnClickListener { setSheetFull(true) }
        }

        // One over the other, for the one to fade into the other as the sheet is pulled up
        sheetBody = FrameLayout(this).apply {
            addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(panelContent, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        panel = SheetPanel(this).apply {
            content = panelContent
            // A text being corrected isn't closed by a finger slipping on it
            movesByContent = { !editing }
            onMoved = ::fadeSheet
            orientation = LinearLayout.VERTICAL
            isClickable = true // keep taps on the panel from reaching the overlay
            setOnClickListener { if (!hasText) closeStats() }
            elevation = 8 * dp
            background = GradientDrawable().apply {
                setColor(themeColor(android.R.attr.colorBackground))
                val r = 24 * dp
                val foot = if (aside) r else 0f
                cornerRadii = floatArrayOf(r, r, r, r, foot, foot, foot, foot)
            }
            // At the side there's nothing to pull
            if (!aside) addView(handle, LinearLayout.LayoutParams(MATCH_PARENT, (24 * dp).toInt()))
            addView(actions, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(joinHint, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(misreadRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(sheetBody, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        root.addView(panel)
        // Its height changes with what it shows, and with it the room it has to move in
        panel.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (laidOut == SheetLevel.FULL && hasText && !editing) fullHeight = bottom - top
            if (bottom - top != oldBottom - oldTop) positionPanel()
        }
        listenForSheetDrags()
        badge = OverlayBadge(
            this,
            themeColor(android.R.attr.colorBackground),
            themeColor(android.R.attr.textColorPrimary),
            themeColor(android.R.attr.textColorSecondary),
            themeColor(android.R.attr.colorAccent),
        ).apply {
            // Every box's text; with none, the stats, which say why
            setOnClickListener {
                if (this@LookupActivity.overlay.blocks.isEmpty()) toggleStats() else showAll()
            }
            // Held, it closes Yomitori; dragged, it and its tray go along, and stay where they're let go
            setOnLongClickListener { finish(); true }
            draggable(::startBarDrag, ::dragBar, ::dropBar)
            keepFromBackGesture()
        }
        // The badge over the tray it's the end of
        root.addView(tray, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        root.addView(badge, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        frame = ScanFrame(this).also { it.scanning = scanning }
        root.addView(frame, root.indexOfChild(tray), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        translationPill = TextView(this).apply {
            setText(R.string.showing_translation)
            textSize = 15f
            setTextColor(themeColor(android.R.attr.textColorPrimary))
            val padX = (20 * dp).toInt()
            val padY = (12 * dp).toInt()
            setPadding(padX, padY, padX, padY)
            background = GradientDrawable().apply {
                setColor(themeColor(android.R.attr.colorBackground))
                cornerRadius = 24 * dp
            }
            elevation = 8 * dp
            visibility = View.GONE
            setOnClickListener { showJapanese() }
        }
        root.addView(translationPill, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        undoBar = buildUndoBar()
        root.addView(undoBar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        place()

        root.setOnApplyWindowInsetsListener { _, insets ->
            systemBars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            overlay.liveBars = insets.getInsets(WindowInsets.Type.systemBars())
            place()
            insets
        }
        root.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) place()
        }
        return root
    }

    /** The panel's text's: as high as [sizeSheet] says, or as the text is, but only so much of the screen */
    private fun textScrollView(): ScrollView = object : ScrollView(this) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val most = if (laidOut == SheetLevel.MAX || editing) TEXT_MOST_LARGE else TEXT_MOST
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec((resources.displayMetrics.heightPixels * most).toInt(), MeasureSpec.AT_MOST))
        }
    }

    /** The word looked up scrolled to in the panel's text, if it's out of sight there */
    private fun showWordInText() {
        val (start, end) = lookedUp ?: steppedTo ?: return
        val layout = textView.layout ?: return
        if (!hasText || editing || end > textView.length() || scroll.height == 0) return
        val top = textView.top + textView.totalPaddingTop + layout.getLineTop(layout.getLineForOffset(start))
        val bottom = textView.top + textView.totalPaddingTop + layout.getLineBottom(layout.getLineForOffset(end))
        if (top < scroll.scrollY || bottom > scroll.scrollY + scroll.height) scroll.scrollTo(0, maxOf(0, (top + bottom - scroll.height) / 2))
    }

    /**
     * A plain tap on a character looks up the word it's in ([lookUpTapped]); long-press still selects text.
     * A quick swipe sideways goes to the next word (to the left) or the one before ([stepWord]).
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun listenForWordTaps() {
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (!hasText) {
                    closeStats()
                    return true
                }
                val offset = textView.characterAt(e.x, e.y)
                // Run after the TextView has handled the tap, which would clear our selection.
                if (offset >= 0) textView.post { lookUpTapped(offset) }
                return false
            }
        })
        // Where and when a finger came down, for a swipe: as far and as quick as over the results
        // (ResultsHtml), not by its speed as it's lifted, which is none if it stopped a moment before
        val swipeFrom = PointF()
        var swipeAt = 0L
        textView.setOnTouchListener { _, event ->
            taps.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    swipeFrom.set(event.rawX, event.rawY)
                    swipeAt = event.eventTime
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - swipeFrom.x
                    // Not while selecting text by hand
                    val selecting = textView.hasSelection() && textView.selectionStart.let { it to textView.selectionEnd } != (steppedTo ?: lookedUp)
                    if (event.eventTime - swipeAt <= SWIPE_MS && abs(dx) >= SWIPE_DP * dp && abs(dx) >= 2 * abs(event.rawY - swipeFrom.y) && !selecting) stepWord(next = dx < 0)
                }
            }
            // The hint isn't selectable, so take its touches ourselves, or the tap's end never arrives.
            !hasText
        }
    }

    /** The stats in the panel closed, uncovering what's under them */
    private fun closeStats() {
        statsShown = false
        showHint()
    }

    /**
     * The results shown stay until the new ones are there; with none, "Looking up…" if it takes a
     * moment. [quiet]: the caller selects the word itself.
     * [selected]: what a finger slid over ([slideEnded]) stays selected, and the word ends in it.
     * [until]: the word ends there at the latest.
     */
    private fun lookUpAt(offset: Int, quiet: Boolean = false, selected: Pair<Int, Int>? = null, until: Int? = null, onResult: (Lookup) -> Unit = ::showLookup) {
        if (!hasText) return
        tapped = null
        // A slide's lookup it replaces won't be back
        slideLooking = false
        slideWanted = null
        slideCounts = false
        steppedTo = null
        picked = selected
        selected?.let { (start, end) ->
            textView.requestFocus()
            selectInText(start, end)
            highlightOnScreen(start, end)
        }
        // Selected from the tap on, and more of it once the word is known, rather than nothing in between
        if (!quiet && selected == null && offset < textView.length()) selectTapped(offset)
        textView.removeCallbacks(lookingUp)
        textView.postDelayed(lookingUp, LOOKING_UP_MS)
        // A word counts once per screen in the lookup history; one a web page wrote furigana over is read as it says
        lookup.lookUp(textView.text.toString(), offset, screen = captureGeneration, page = shownBlock?.pageMarkup() ?: PageMarkup(), until = until ?: selected?.second ?: textView.text.length, onResult = onResult)
    }

    /** The word the tapped character at [offset] is in, looked up; swiping, or the handles, choose a part of it */
    private fun lookUpTapped(offset: Int) {
        val tap = Any()
        tapped = tap
        if (offset < textView.length()) selectTapped(offset)
        lookup.wordAt(textView.text.toString(), offset) { word ->
            if (tapped !== tap || isDestroyed) return@wordAt
            if (word == null) return@wordAt lookUpAt(offset) { outcome -> showLookup(outcome, wordTapped(offset)) }
            val all = word.first to word.last + 1
            lookUpAt(word.first, until = word.last + 1) { outcome ->
                // Only a part before the tap has an entry (で of でした): what there is from the tap on
                if (word.first < offset && (outcome as? Lookup.Found)?.result?.let { it.end > offset } != true) lookUpAt(offset) { showLookup(it, all) } else showLookup(outcome, all)
            }
        }
    }

    /** The word at [offset] as far as it's known before it's looked up: between its spaces, or a character where there are none */
    private fun wordTapped(offset: Int): Pair<Int, Int> =
        (if (ActiveLanguage.current.spaced) Words.tapped(textView.text, offset) else null)?.let { it.first to it.last + 1 } ?: (offset to offset + 1)

    private fun selectTapped(offset: Int) {
        val (start, end) = wordTapped(offset)
        showSentence(start, end)
        selectInText(start, end)
    }

    /** Of a box's text, only the sentence [start] to [end] is in: the rest is on the screen above. All boxes' text stays as it is. */
    private fun showSentence(start: Int, end: Int) {
        val text = textView.text.toString()
        val block = shownBlock
        textView.part = if (block == null || allShown || joining || text != block.text || start !in 0 until end || end > text.length) null
        else YomitanNoteData.sentence(text, start, end, sentenceParsing())
    }

    /** Yomitori selects [start] to [end] in the text itself, rather than you by hand ([textSelected]) */
    private fun selectInText(start: Int, end: Int) {
        selecting = true
        Selection.setSelection(textView.text as Spannable, start, end)
        selecting = false
    }

    private var selecting = false

    /**
     * Characters selected in the text by hand (held, or its handles dragged): once they stay so a
     * moment, exactly those are looked up, as those a finger slides over on the picture are. The
     * selection stays, for Android's menu over it.
     */
    private fun textSelected(start: Int, end: Int) {
        if (selecting) return
        textView.removeCallbacks(lookUpSelection)
        if (hasText && !joining && start in 0 until end && (start to end) != (picked ?: lookedUp)) textView.postDelayed(lookUpSelection, SELECTED_MS)
    }

    private val lookUpSelection = Runnable {
        val range = textView.selectionStart to textView.selectionEnd
        val text = textView.text
        if (!hasText || editing || range.first !in 0 until range.second || range.second > text.length) return@Runnable
        val from = (range.first until range.second).firstOrNull { text[it].isLetterOrDigit() } ?: return@Runnable
        lookUpAt(from, quiet = true, selected = range)
    }

    /** The last tap, while its word is being found; null once something else is looked up or shown */
    private var tapped: Any? = null

    private val lookingUp = Runnable { if (hasText && resultsShown == null) showResultsText(getString(R.string.looking_up)) }

    /**
     * The next word in the panel's text after the one looked up, or the one before it, looked up
     * as a tap on it would be: the words as the dictionaries split the text, as for its furigana.
     * At the first or last word, it stays there.
     */
    private fun stepWord(next: Boolean) {
        if (!hasText || editing) return
        val text = textView.text.toString()
        val segments = parsed[text] ?: return lookup.parse(text) { segments ->
            parsed[text] = segments
            if (hasText && textView.text.toString() == text) stepWord(next)
        }
        val to = ScreenWords.of(segments).step((steppedTo ?: lookedUp)?.takeIf { it.second <= text.length }, next)
        if (to == null) {
            textView.performHapticFeedback(HapticFeedbackConstants.REJECT)
            return
        }
        lookUpAt(to.first, quiet = true, until = to.last + 1)
        // Where it is shows at once, and stays for the next swipe if the word has no results (a particle)
        steppedTo = to.first to to.last + 1
        showSentence(to.first, to.last + 1)
        textView.requestFocus()
        selectInText(to.first, to.last + 1)
        highlightOnScreen(to.first, to.last + 1)
    }

    /**
     * A finger sliding over [block]'s text at screen point ([x], [y]): the characters it has
     * crossed are highlighted on the picture. Nothing else changes until it's lifted
     * ([slideEnded]), so the sheet doesn't come up over the text being selected.
     */
    private fun slideOver(block: TextBlock, x: Int, y: Int) {
        // Joining takes taps only
        if (joining || slideSpent) return
        // Over a translation there's no Japanese under the finger: the box's own text back, to select from next
        if (translatedOver(block)) return showOwnText(block)
        val under = slide ?: Slide(block, CharacterLocator.characterAt(block, x, y) ?: return).also {
            slide = it
            overlay.handles = false
        }
        val swept = CharacterLocator.sweptTo(block, under.from, x, y) ?: return
        val range = under.word?.let { minOf(it.first, swept.first) to maxOf(it.second, swept.second) } ?: swept
        if (range == under.range) return
        under.range = range
        overlay.highlight = OverlayView.Highlight(block.lineRects(range.first, range.second), block.isVertical())
        overlay.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
    }

    /**
     * A finger held on [block] at screen point ([x], [y]): the word there is selected, and as the
     * finger drags on, all it crosses ([slideOver]), as holding text does elsewhere on Android.
     * On a translation, the box's own text comes back instead. False if holding translates
     * ([ScannerSettings.holdTranslates]).
     */
    private fun holdText(block: TextBlock, x: Int, y: Int): Boolean {
        if (joining) return true
        if (ScannerSettings(this).holdTranslates) return false
        if (translatedOver(block)) {
            showOwnText(block)
            return true
        }
        val under = CharacterLocator.characterAt(block, x, y)
        // On punctuation or a space, the closest character of a word
        val at = under?.let { u -> block.text.indices.filter { block.text[it].isLetterOrDigit() }.minByOrNull { abs(it - u) } ?: u }
        if (at == null) {
            // It doesn't say where its characters are: its text in the sheet, to select there
            slideSpent = true
            showBlockText(block)
            return true
        }
        val held = Slide(block, at)
        slide = held
        overlay.handles = false
        fun select(range: Pair<Int, Int>) {
            held.range = range
            overlay.highlight = OverlayView.Highlight(block.lineRects(range.first, range.second), block.isVertical())
        }
        select(at to at + 1)
        fun word(segments: List<List<Furigana.Segment>>) {
            val word = ScreenWords.of(segments).words.firstOrNull { at in it } ?: return
            if (slide !== held) return
            held.word = word.first to word.last + 1
            val range = held.range ?: return
            select(minOf(range.first, word.first) to maxOf(range.second, word.last + 1))
        }
        parsed[block.text]?.let(::word) ?: lookup.parse(block.text) { segments ->
            parsed[block.text] = segments
            word(segments)
        }
        return true
    }

    /** [block]'s translation off it, the finger on it selecting nothing until it's lifted */
    private fun showOwnText(block: TextBlock) {
        slideSpent = true
        holdBlock(block)
    }

    /**
     * The finger [lifted]: what it crossed is selected in the box's sheet, and the word it starts
     * with looked up, no longer than what's selected. On one character only, it was a tap.
     * Given up instead, the highlight is the word's looked up before.
     */
    private fun slideEnded(lifted: Boolean) {
        val ended = slide
        slide = null
        slideSpent = false
        val range = ended?.range
        when {
            range == null -> {}
            !lifted -> (picked ?: lookedUp)?.let { highlightOnScreen(it.first, it.second) } ?: run { overlay.highlight = null }
            range.second - range.first == 1 && ended.word == null -> showBlock(ended.block, range.first, tap = true)
            else -> {
                showBlock(ended.block, null, lookupFollows = true)
                textView.post { if (shownBlock === ended.block) lookUpAt(range.first, selected = range) }
            }
        }
    }

    /** [until]: the word found ends there at the latest, for the handles' selection ([dragHandle]) */
    private fun slideLookUp(offset: Int, until: Int = textView.text.length) {
        slideLooking = true
        lookup.lookUp(textView.text.toString(), offset, page = shownBlock?.pageMarkup() ?: PageMarkup(), until = until) { outcome ->
            slideLooking = false
            val before = lookedUp
            // Over punctuation or a gap in the text, the word it was on stays; lifted by now, it's shown in full.
            // What the handles chose shows, found or not
            if (outcome is Lookup.Found || shownFound == null || picked != null) showLookup(outcome) else if (!compact) briefOutcome?.let(::showLookup)
            if (!compact) briefOutcome = null
            // Felt as the finger moves from word to word, as it hides them
            if (outcome is Lookup.Found && lookedUp != before) overlay.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
            val wanted = slideWanted
            slideWanted = null
            when {
                wanted != null -> slideLookUp(wanted.first, wanted.second)
                slideCounts -> countShown()
            }
        }
    }

    /** The finger lifted: the word it stopped on counts as looked up, once its lookup is back */
    private fun briefEnded() {
        if (!compact) return
        if (slideLooking) slideCounts = true else countShown()
        // The lookup under way shows in full when it's back
        setCompact(false, showBrief = !slideLooking)
    }

    /**
     * The panel in brief while a finger slides ([on]): only the word under it, the first meanings
     * of its first result ([ResultBrief]), which take less room over the page and less time than
     * the results, for each word it passes. Back to all of it, with the lookup shown in brief
     * shown in full if [showBrief].
     */
    private fun setCompact(on: Boolean, showBrief: Boolean = true) {
        if (compact == on) return
        compact = on
        placeSheet()
        if (on) {
            briefOutcome = null
            shownFound?.let(::showBrief)
        } else if (showBrief) {
            briefOutcome?.let(::showLookup)
            briefOutcome = null
        }
    }

    /**
     * The word looked up in short, in the sheet ([preview]): a line with its headword, its reading
     * and a dot in the colour of its mark with its rule's name, if it's marked ([markOf]); how it's conjugated, if
     * it is (食べさせられた « causative « passive « past); its first meanings; the grammar it's in; how many other words
     * pulling the sheet up shows. 🔊 and + Anki are its results' first one's.
     */
    private fun showBrief(found: Lookup.Found) {
        val result = ResultBrief.of(found.result) ?: return showPreviewMessage(getString(R.string.no_match_short))
        val secondary = ForegroundColorSpan(themeColor(android.R.attr.textColorSecondary))
        val term = found.result.terms.firstOrNull()
        val mark = markOf(found.result.start, found.result.end)
        fun head(named: Boolean) = SpannableStringBuilder().apply {
            append(result.headword, RelativeSizeSpan(1.6f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (result.reading.isNotEmpty()) append("  ").append(result.reading, ForegroundColorSpan(themeColor(android.R.attr.textColorSecondary)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            mark?.let {
                append("  ").append("●", ForegroundColorSpan(it.color or 0xFF000000.toInt()), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (named) markName(it.rule)?.let { name -> append(" ").append(name, ForegroundColorSpan(themeColor(android.R.attr.textColorSecondary)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            }
        }
        previewHeadFull = head(named = true)
        previewHeadShort = head(named = false)
        previewHead.maxLines = 1
        previewDownloads.visibility = View.GONE
        fitPreviewHead()
        brief.text = SpannableStringBuilder().apply {
            term?.inflections?.takeIf { it.isNotEmpty() }?.let { names ->
                append(term.source + " « " + names.joinToString(" « "), RelativeSizeSpan(0.85f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(themeColor(android.R.attr.textColorSecondary)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append("\n")
            }
            if (result.meaning.isNotEmpty()) append(result.meaning)
            found.grammar?.let {
                append("\n")
                val from = length
                append(getString(R.string.preview_grammar, it.name, it.brief))
                setSpan(ForegroundColorSpan(themeColor(android.R.attr.colorAccent)), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(RelativeSizeSpan(0.9f), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val others = found.result.terms.size - 1
            val more = if (others > 0) resources.getQuantityString(R.plurals.preview_more, others, others) else getString(R.string.preview_all)
            append("\n")
            append(more, secondary, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(RelativeSizeSpan(0.8f), length - more.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        previewSpeaker.visibility = if (term != null) View.VISIBLE else View.GONE
        // As it was until Anki says what this word's card button says, rather than gone and back
        previewAnki.isEnabled = false
        if (term == null) previewAnki.visibility = View.GONE
    }

    /**
     * The mark on [start] to [end] in the panel's text, the one covering most of it: by where the
     * words are in the text, not on the screen, where a neighbour's mark may touch the word's.
     */
    private fun markOf(start: Int, end: Int): MarkedTextView.Mark? =
        textView.marks.filter { it.start < end && start < it.end }.maxByOrNull { minOf(it.end, end) - maxOf(it.start, start) }

    /** A mark's rule's name, as the marks' page has it */
    private fun markName(rule: String): String? =
        if (rule == MarkSettings.LOOKED_UP) getString(R.string.preview_looked_up)
        else MarkSettings(this).rules.firstOrNull { it.id == rule }?.name?.takeIf { it.isNotBlank() }

    /**
     * The preview's line with its mark's rule's name if it fits on it beside 🔊 and + Anki, else
     * with only the dot, rather than the line cut short; with the name until it's laid out.
     */
    private fun fitPreviewHead() {
        val room = previewHead.width - previewHead.totalPaddingLeft - previewHead.totalPaddingRight
        val fits = room <= 0 || android.text.Layout.getDesiredWidth(previewHeadFull, previewHead.paint) <= room
        val text = if (fits) previewHeadFull else previewHeadShort
        previewHead.text = text
    }

    /**
     * The tabs' icon, while the results show (the sheet pulled up) with more than one tab: the
     * tab chosen and how many results it has, or all of them for All. With results in short, only
     * for a tab chosen in ⋯, as the way back.
     */
    private fun showTabsButton() {
        if (!::tabsButton.isInitialized) return
        val counts = resultTabs.toMap()
        val shown = resultTabs.isNotEmpty() && panelContent.visibility == View.VISIBLE && hasText && !editing && !joining &&
            (selectedTab.isNotEmpty() || DictionarySettings(this).allDetails)
        tabsButton.visibility = if (shown) View.VISIBLE else View.GONE
        if (!shown) return
        val tab = selectedTab.takeIf { it in counts } ?: ""
        val count = counts[tab] ?: 0
        tabsButton.text = (if (tab.isEmpty()) getString(R.string.tabs_all) else tab) + " " + count
        tabsButton.contentDescription = getString(R.string.tabs_button, if (tab.isEmpty()) getString(R.string.tabs_all) else tab, count)
        tabsButton.tooltipText = tabsButton.contentDescription
    }

    /** The results' tabs to choose from, each with how many results it has, the one chosen ticked */
    private fun showTabsMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        for ((i, pair) in resultTabs.withIndex()) {
            val (tab, count) = pair
            val name = tab.ifEmpty { getString(R.string.tabs_all) }
            menu.menu.add(0, i, i, "$name  $count").isChecked = tab == selectedTab
        }
        menu.menu.setGroupCheckable(0, true, true)
        menu.setOnMenuItemClickListener { item ->
            resultTabs.getOrNull(item.itemId)?.let { (tab, _) -> lookup.selectTab(tab) }
            true
        }
        menu.show()
    }

    /** A yellow button in the preview's line, not there to begin with */
    private fun chip(onClick: () -> Unit) = TextView(this).apply {
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(getColor(R.color.brand_ink))
        val padX = (14 * dp).toInt()
        val padY = (7 * dp).toInt()
        setPadding(padX, padY, padX, padY)
        background = GradientDrawable().apply {
            setColor(getColor(R.color.brand_yellow))
            cornerRadius = 18 * dp
        }
        visibility = View.GONE
        setOnClickListener { onClick() }
    }

    private fun openDownloads() = startActivity(Intent(this, DownloadsActivity::class.java))

    /** The preview with [text] instead of a word: nothing found, or looking it up; [downloads]: with the button to them */
    private fun showPreviewMessage(text: CharSequence, downloads: Boolean = false) {
        previewHead.maxLines = if (downloads) 3 else 1
        previewDownloads.visibility = if (downloads) View.VISIBLE else View.GONE
        previewHeadFull = text
        previewHeadShort = text
        previewHead.text = text
        brief.text = ""
        previewSpeaker.visibility = View.GONE
        previewAnki.visibility = View.GONE
    }

    private fun countShown() {
        slideCounts = false
        shownFound?.let { lookup.countLookedUp(it, captureGeneration) }
    }

    private fun showLookup(outcome: Lookup) = showLookup(outcome, null)

    /** [meant]: the word tapped, which is marked if nothing's found for it */
    private fun showLookup(outcome: Lookup, meant: Pair<Int, Int>?) {
        textView.removeCallbacks(lookingUp)
        shownFound = outcome as? Lookup.Found
        // The new results say which tabs they have; until then, those of the ones before stay
        if (outcome is Lookup.Message) {
            resultTabs = emptyList()
            showTabsButton()
        }
        if (compact) briefOutcome = outcome
        when (outcome) {
            is Lookup.Message -> {
                lookedUp = null
                showPreviewMessage(outcome.text, outcome.downloads)
                if (compact) return
                showResultsText(outcome.text, outcome.downloads)
                // The word it's about, for Copy and the next swipe too
                (picked ?: steppedTo ?: meant)?.takeIf { it.second <= textView.length() }?.let { (start, end) ->
                    if (picked == null) steppedTo = start to end
                    showSentence(start, end)
                    textView.requestFocus()
                    selectInText(start, end)
                    highlightOnScreen(start, end)
                    showWordInText()
                }
            }
            is Lookup.Found -> {
                lookedUp = outcome.result.start to outcome.result.end
                steppedTo = null
                // Select the matched word so Copy and Look up act on it. The selection only shows
                // while the text has focus, which it lacks when the tap was on a box.
                textView.requestFocus()
                showSentence(outcome.result.start, outcome.result.end)
                val (start, end) = picked ?: (outcome.result.start to outcome.result.end)
                selectInText(start, end)
                highlightOnScreen(start, end)
                // The results and the translation once the finger is lifted, in the sheet pulled up or
                // not: its audio and + Anki are theirs
                showBrief(outcome)
                if (compact) return
                showResults(resultsWebFrame)
                lookup.show(outcome)
                showWordInText()
            }
        }
        showMisread()
        refreshTranslation()
    }

    /** What the translation strip translates: the panel's text (a box, boxes joined, or all boxes). Nothing while it shows the stats. */
    private fun translationSource(): String? =
        if (!hasText) null else textView.text.toString().let { text ->
            // The sentence shown, or all of the box while its translation is drawn over it
            val part = textView.part?.takeIf { shownBlock?.let(::translatedOver) != true }
            part?.let { text.substring(it.first, it.second) } ?: text
        }.trim().takeIf { it.isNotEmpty() }

    /** The text the box is in, for DeepL: all boxes' */
    private fun translationContext(): String? {
        if (!hasText) return null
        return allBoxesText().trim().takeIf { it != translationSource() }?.take(TRANSLATION_CONTEXT_MAX)
    }

    /** How the sentence around the looked-up word is cut out, as the profile's sentence parsing says */
    private fun sentenceParsing() = DictionarySettings(this).sentenceParsing

    /** The translation strip for the panel's text now: hidden until Translate is tapped, unless translating is automatic */
    private fun refreshTranslation() = translation.refresh()

    /** The text of all boxes, a line each, the same line once where boxes repeat it; as corrected, if it was. */
    private fun allBoxesText(): String {
        editedAll?.let { return it }
        return boxTexts().joinToString("\n")
    }

    /** All boxes' texts, the same once where boxes one after the other repeat it */
    private fun boxTexts(): List<String> {
        val texts = mutableListOf<String>()
        for (block in overlay.blocks) if (texts.lastOrNull() != block.text) texts += block.text
        return texts
    }

    /** Where each box's text ends in [allBoxesText] as the boxes have it */
    private fun boxEnds(): List<Int> {
        var at = -1
        return boxTexts().map { text -> (at + 1 + text.length).also { at = it } }
    }

    private fun showResultsText(text: CharSequence, downloads: Boolean = false) {
        resultsList.removeAllViews()
        resultsList.addView(TextView(this).apply {
            setTextIsSelectable(true)
            textSize = 16f
            this.text = text
        })
        if (downloads) resultsList.addView(chip(::openDownloads).apply {
            setText(R.string.open_downloads)
            visibility = View.VISIBLE
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = (12 * dp).toInt() })
        showResults(resultsScroll)
        resultsScroll.scrollTo(0, 0)
    }

    /**
     * Under the panel's text: [results] (the results, or a message instead), or neither if null.
     * Not while boxes are being joined, which leaves the panel small, off the boxes to tap; they
     * show once that's done.
     */
    private fun showResults(results: View?) {
        resultsShown = results
        resultsWebFrame.visibility = if (results === resultsWebFrame && !joining) View.VISIBLE else View.GONE
        resultsScroll.visibility = if (results === resultsScroll && !joining) View.VISIBLE else View.GONE
        sizeSheet()
    }

    /** Marks the matched characters in the box over the app too, where their positions are known. */
    private fun highlightOnScreen(start: Int, end: Int) {
        overlay.highlight = shownBlock?.let { OverlayView.Highlight(it.lineRects(start, end), it.isVertical()) }
        showHandles()
        shownBlock?.let { keepClear(it, overlay.highlight?.lines.orEmpty()) }
        placeSheet()
    }

    /** The app's name, e.g. for the card's {document-title}; the package name if it can't be read. */
    private fun appLabel(packageName: String?): String {
        if (packageName == null) return ""
        return runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString() }
            .getOrDefault(packageName)
    }

    /** The room the badge and the panel have: the screen, clear of the system bars */
    private fun room(): Rect {
        val margin = (8 * dp).toInt()
        val screen = windowManager.currentWindowMetrics.bounds
        val width = root.width.takeIf { it > 0 } ?: screen.width()
        val height = root.height.takeIf { it > 0 } ?: screen.height()
        return Rect(systemBars.left + margin, systemBars.top + margin, width - systemBars.right - margin, height - systemBars.bottom - margin)
    }

    /**
     * The panel across the bottom of the screen, above the navigation bar (a tablet's no wider than
     * is good to read), or at its side ([aside]), the badge where it goes; not while one is being dragged.
     */
    private fun place() {
        if (dragging) return
        panel.side = if (!aside) 0 else if (sheetOnLeft) -1 else 1
        panel.layoutParams = if (aside) {
            val gap = (ASIDE_GAP_DP * dp).toInt()
            FrameLayout.LayoutParams((ASIDE_DP * dp).toInt(), WRAP_CONTENT, Gravity.TOP or if (sheetOnLeft) Gravity.LEFT else Gravity.RIGHT).apply {
                setMargins(systemBars.left + gap, systemBars.top + gap, systemBars.right + gap, systemBars.bottom + gap)
            }
        } else {
            FrameLayout.LayoutParams(if (isTablet) (TABLET_SHEET_DP * dp).toInt() else MATCH_PARENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                // From edge to edge, as below it: only what's in it keeps clear of a camera at the side
                setMargins(0, systemBars.top, 0, systemBars.bottom)
            }
        }
        val pad = (16 * dp).toInt()
        if (aside) panel.setPadding(pad, (8 * dp).toInt(), pad, pad)
        else if (isTablet) panel.setPadding(pad, 0, pad, (4 * dp).toInt())
        else panel.setPadding(pad + systemBars.left, 0, pad + systemBars.right, (4 * dp).toInt())
        positionPanel()
        placeBar()
    }

    /** How far down the panel goes: to the bottom; to the top while its text is corrected, above the keyboard */
    private fun panelY(): Float {
        if (aside) return 0f
        if (editing) return (8 * dp)
        val height = root.height.takeIf { it > 0 } ?: windowManager.currentWindowMetrics.bounds.height()
        return maxOf(0, height - systemBars.bottom - systemBars.top - panel.height).toFloat()
    }

    /** The panel at the side goes to the other one if it's to open, or is, over [lines] of [block] (all of it, if there are none) */
    private fun keepClear(block: TextBlock, lines: List<RectF>) {
        if (!aside) return
        val word = overlay.shown(areaOf(block, lines))
        val width = root.width.takeIf { it > 0 } ?: windowManager.currentWindowMetrics.bounds.width()
        val now = sheetOnLeft.takeIf { hasText && panel.visibility == View.VISIBLE && !sheetClosing }
        val onLeft = SheetSide.onLeft(word.left, word.right, width, ((ASIDE_DP + 2 * ASIDE_GAP_DP) * dp).toInt(), now)
        if (onLeft == sheetOnLeft) return
        sheetOnLeft = onLeft
        place()
    }

    /** Where [lines] of [block] are on the screen as captured, or all of it if there are none */
    private fun areaOf(block: TextBlock, lines: List<RectF>): Rect =
        if (lines.isEmpty()) Rect(block.bounds) else Rect().also { r -> lines.forEach { r.union(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) } }

    private fun positionPanel() {
        if (dragging) return
        // On its way: to where it now belongs, without a jump
        if (panel.gliding) panel.glideElsewhere(restPlace()) else panel.place = restPlace()
        placeSheet()
    }

    /** Where the sheet rests, though it may be laid out higher still, on its way down there */
    private fun restPlace(): Float = if (!hasText || editing || laidOut == sheetLevel || compact) panelY() else placeOf(sheetLevel)

    /** How far down the sheet's top is at [level] */
    private fun placeOf(level: SheetLevel): Float {
        val room = sheetRoom()
        return when (level) {
            SheetLevel.SHORT -> room - (sheetBody.top + preview.height + panel.paddingBottom)
            SheetLevel.FULL -> room - (fullHeight.takeIf { it > 0 } ?: (room * 2 / 3).toInt())
            SheetLevel.MAX -> 0f
        }.coerceAtLeast(0f)
    }

    private fun sheetRoom(): Float {
        val height = root.height.takeIf { it > 0 } ?: windowManager.currentWindowMetrics.bounds.height()
        return (height - systemBars.bottom - systemBars.top).toFloat()
    }

    /** The sheet at [level] from now on: it glides there, from where it is and as fast as it's moving ([velocity]) */
    private fun moveSheet(level: SheetLevel, velocity: Float = 0f) {
        movingLevel = maxOf(laidOut, level)
        sheetFull = level != SheetLevel.SHORT
        sheetMax = level == SheetLevel.MAX
        panel.glideOnceLaidOut(velocity, ::restPlace) {
            movingLevel = null
            placeSheet()
        }
        placeSheet()
    }

    /**
     * The sheet follows a finger up and down, showing what it's pulled up to on the way. Let go,
     * it goes on to the next level the way it was flung or pulled ([SheetLevel]), else to the
     * nearest; below the word in short it closes (back to the round button, as Back does).
     */
    private fun listenForSheetDrags() {
        var start = 0f
        var moved = 0f
        fun levels() = hasText && !editing
        panel.onDragStart = { up ->
            dragging = true
            moved = 0f
            start = panel.place
            if (levels()) {
                movingLevel = maxOf(laidOut, if (up && sheetLevel == SheetLevel.SHORT) SheetLevel.FULL else if (up) SheetLevel.MAX else SheetLevel.SHORT)
                placeSheet()
            }
        }
        panel.onDrag = { dy ->
            moved = dy
            val to = (start + dy).coerceAtLeast(if (levels()) 0f else panelY())
            if (levels() && laidOut == SheetLevel.FULL && to < placeOf(SheetLevel.FULL)) {
                movingLevel = SheetLevel.MAX
                placeSheet()
            }
            panel.place = to
        }
        panel.onDrop = { velocity ->
            dragging = false
            val now = panel.place
            // Null: closed
            val stops: List<Pair<SheetLevel?, Float>> = buildList {
                if (levels()) {
                    add(SheetLevel.MAX to 0f)
                    add(SheetLevel.FULL to placeOf(SheetLevel.FULL))
                    if (hasPreview) add(SheetLevel.SHORT to placeOf(SheetLevel.SHORT))
                } else {
                    add(sheetLevel to panelY())
                }
                add(null to sheetRoom())
            }
            fun next(up: Boolean) = if (up) stops.lastOrNull { it.second < now - 1 } ?: stops.first() else stops.firstOrNull { it.second > now + 1 } ?: stops.last()
            val nearest = stops.minByOrNull { abs(it.second - now) }!!
            val stop = when {
                abs(velocity) > FLING_DP * dp -> next(up = velocity < 0)
                nearest.first == (if (levels()) sheetLevel else stops.first().first) && abs(moved) > SHEET_STEP_DP * dp -> next(up = moved < 0)
                else -> nearest
            }
            val level = stop.first
            when {
                level == null -> panel.glideTo(root.height.toFloat(), velocity) {
                    movingLevel = null
                    if (hasText) leaveBox() else closeStats()
                }
                levels() -> {
                    sheetFullBeforeAll = null
                    moveSheet(level, velocity)
                }
                else -> panel.glideTo(panelY(), velocity)
            }
        }
    }

    /** Between the word in short and all of it, the one fades into the other as the sheet moves */
    private fun fadeSheet() {
        if (!::sheetBody.isInitialized) return
        val moving = movingLevel != null && laidOut != SheetLevel.SHORT && hasText && !editing && hasPreview
        val short = placeOf(SheetLevel.SHORT)
        val full = placeOf(SheetLevel.FULL)
        val up = if (moving && short > full) ((short - panel.place) / (short - full)).coerceIn(0f, 1f) else 1f
        panelContent.alpha = ((up - 0.1f) / 0.5f).coerceIn(0f, 1f)
        if (laidOut != SheetLevel.SHORT || !hasText || editing) {
            preview.alpha = (1 - up / 0.4f).coerceIn(0f, 1f)
            // Not to be tapped once it's gone
            if (hasText && !editing) preview.visibility = if (preview.alpha > 0f) View.VISIBLE else View.INVISIBLE
        } else {
            preview.alpha = 1f
        }
    }

    /** Pulled up ([on]): the box's text, its translation and all results, for this word and the next; else the word in short */
    private fun setSheetFull(on: Boolean) {
        if (!hasText) return
        sheetFullBeforeAll = null
        moveSheet(if (!on) SheetLevel.SHORT else if (sheetFull) sheetLevel else SheetLevel.FULL)
    }

    /** Over all of the screen, or back to its usual height */
    private fun setSheetMax(on: Boolean) {
        if (hasText) moveSheet(if (on) SheetLevel.MAX else SheetLevel.FULL)
    }

    /** Whether there's a word to show in short: not before one is tapped in all boxes' text */
    private val hasPreview get() = !allShown || lookedUp != null

    private fun sheetUp() {
        if (sheetFull) setSheetMax(true) else setSheetFull(true)
    }

    /** The sheet down and away from wherever it is, back to the round button; the next word is in short again */
    private fun closeSheet() {
        if (!hasText || sheetClosing) return
        panel.glideTo(root.height.toFloat()) {
            movingLevel = null
            sheetFullBeforeAll = null
            sheetFull = false
            sheetMax = false
            leaveBox()
        }
    }

    /**
     * The box's sheet closed: back to the overview, for another box. A video's line is all there is
     * to look up, so the overlay closes with it and the video goes on.
     */
    private fun leaveBox() {
        if (shownMoment == null) return showHint()
        finish()
    }

    /** Whether the sheet is on its way out of the screen, after which nothing of it shows */
    private val sheetClosing get() = panel.goal?.let { it >= root.height } == true

    /**
     * How high the sheet and its parts are, which is up to how it shows, not to the word: over all
     * of the screen, or a set part of it for all boxes' text; a box's text as high as it is. The
     * results get a set height too, so another word moves nothing.
     */
    private fun sizeSheet() {
        if (!::sheetBody.isInitialized || !::panel.isInitialized) return
        val screen = root.height.takeIf { it > 0 } ?: windowManager.currentWindowMetrics.bounds.height()
        val open = hasText && !editing && laidOut != SheetLevel.SHORT
        val max = open && laidOut == SheetLevel.MAX
        val large = max || open && allShown
        val results = resultsWebFrame.visibility == View.VISIBLE || resultsScroll.visibility == View.VISIBLE
        fun size(view: View, height: Int, weight: Float = 0f) {
            val params = view.layoutParams as? LinearLayout.LayoutParams ?: return
            if (params.height == height && params.weight == weight) return
            params.height = height
            params.weight = weight
            view.layoutParams = params
        }
        // At the side it's as high for a word in short, while a finger slides over the text
        val tall = max || aside && hasText && !editing
        panel.layoutParams?.let {
            val gaps = if (aside) (2 * ASIDE_GAP_DP * dp).toInt() else 0
            val height = if (tall) screen - systemBars.top - systemBars.bottom - gaps else WRAP_CONTENT
            if (it.height != height) {
                it.height = height
                panel.layoutParams = it
            }
        }
        when {
            tall -> size(sheetBody, 0, 1f)
            large -> size(sheetBody, (screen * ALL_HEIGHT).toInt())
            else -> size(sheetBody, WRAP_CONTENT)
        }
        panelContent.layoutParams.let {
            val height = if (large) MATCH_PARENT else WRAP_CONTENT
            if (it.height != height) {
                it.height = height
                panelContent.layoutParams = it
            }
        }
        if (open && allShown) size(scroll, 0, if (results) 2f else 1f) else size(scroll, WRAP_CONTENT)
        for (view in listOf(resultsScroll, resultsWebFrame)) {
            if (large) size(view, 0, if (allShown) 3f else 1f) else size(view, (screen * RESULTS_HEIGHT).toInt())
        }
    }

    /**
     * The sheet as it is now: a box's icons, then its word in short, or pulled up (or while its
     * text is corrected, or the stats show) the box's text, its translation and the results; and
     * the frozen screen moved up so the box tapped shows above it ([liftScreen]).
     */
    private fun placeSheet() {
        if (!::panel.isInitialized) return
        val full = !hasText || editing || laidOut != SheetLevel.SHORT
        panelContent.visibility = if (full) View.VISIBLE else View.GONE
        showTabsButton()
        preview.visibility = if (!hasText || editing) View.GONE else if (full) View.INVISIBLE else View.VISIBLE
        actions.visibility = if (hasText && !editing) View.VISIBLE else View.GONE
        // Over the glow round the screen all the way down, as it is on its sides; at the top, above the keyboard, there's screen below it
        panel.footColor = if (editing || aside) null else themeColor(android.R.attr.colorBackground)
        misreadRow.visibility = if (hasText && !editing && !joining && misread.childCount > 0) View.VISIBLE else View.GONE
        sizeSheet()
        // Over all of the screen, the picture behind it stays as it is
        if (!sheetMax && !dragging) liftScreen()
        fadeSheet()
    }

    /**
     * The frozen screen moved up just so far that the box tapped (its word, with its handles)
     * shows above the sheet, not further than puts it at the top; back down without a box. While
     * the sheet is open, a finger outside the boxes moves it further ([OverlayView.maxLift]).
     */
    private fun liftScreen() {
        val block = shownBlock
        val open = hasText && block != null && overlay.frozen != null && panel.visibility == View.VISIBLE && !editing && panel.height > 0 && !aside // which covers no word
        overlay.maxLift = if (open) root.height * MAX_LIFT else 0f
        if (!open) return animateLift(0f)
        val area = areaOf(block!!, overlay.highlight?.lines.orEmpty())
        val at = IntArray(2).also(root::getLocationOnScreen)
        // Where it is on the screen as it is, not moved up
        val shown = overlay.shown(area).apply { offset(-at[0], -at[1] + overlay.lift.toInt()) }
        val gap = (12 * dp).toInt() + if (overlay.handles) (2 * OverlayView.HANDLE_KNOB * dp).toInt() else 0
        val sheetTop = panel.top + restPlace()
        val most = (shown.top - room().top).toFloat().coerceAtLeast(0f)
        animateLift((shown.bottom + gap - sheetTop).coerceIn(0f, most))
    }

    private fun animateLift(to: Float) {
        // Even if it's there already: it may be on its way elsewhere
        liftAnimation?.cancel()
        val from = overlay.lift
        if (abs(to - from) < 1f) return
        liftAnimation = ValueAnimator.ofFloat(from, to).apply {
            duration = 200
            addUpdateListener { overlay.lift = it.animatedValue as Float }
            start()
        }
    }

    /**
     * The round button and its tray, one bar with the round button at its right end, where it was
     * dragged to, else in the bottom right corner, where the thumb is. All of it is in the room
     * there is now, however wide it is and however the screen changed since ([OverlayPlaces]).
     */
    private fun placeBar() {
        if (dragging || !::badge.isInitialized) return
        layOutTray()
        val room = room()
        val (fx, fy) = places.bar
        moveBar(room.left + OverlayPlaces.at(fx, room.width(), barWidth()), room.top + OverlayPlaces.at(fy, room.height(), badgeSize()))
        placeTranslationPill()
    }

    private fun badgeSize() = (OverlayBadge.SIZE_DP * dp).toInt()

    private fun barWidth() = tray.measuredWidth

    private fun moveBar(x: Float, y: Float) {
        tray.x = x
        tray.y = y
        badge.x = x + barWidth() - badgeSize()
        badge.y = y
    }

    private fun startBarDrag() {
        dragging = true
        barFrom = tray.x to tray.y
    }

    /** The bar [dx] and [dy] from where it was, but not out of its room */
    private fun dragBar(dx: Float, dy: Float) {
        val room = room()
        moveBar(
            room.left + OverlayPlaces.within(barFrom.first + dx - room.left, room.width(), barWidth()),
            room.top + OverlayPlaces.within(barFrom.second + dy - room.top, room.height(), badgeSize()),
        )
    }

    private fun dropBar() {
        dragging = false
        val room = room()
        val (fx, fy) = places.bar
        places.bar = OverlayPlaces.fraction(tray.x - room.left, room.width(), barWidth(), fx) to
            OverlayPlaces.fraction(tray.y - room.top, room.height(), badgeSize(), fy)
        // What waited for the finger, such as the screen's size changing meanwhile
        place()
    }

    /** The way back from a translated screen: at the top, or under the bar if that's there */
    private fun placeTranslationPill() {
        val top = systemBars.top + (8 * dp).toInt()
        val under = tray.y + badgeSize() + 8 * dp
        val params = translationPill.layoutParams as FrameLayout.LayoutParams
        val margin = if (tray.y < top + 56 * dp && under < room().bottom - 56 * dp) under.toInt() else top
        if (params.topMargin == margin) return
        params.topMargin = margin
        translationPill.layoutParams = params
    }

    /** The panel while a box's text (or the stats) shows; the badge while no box's does, with its icons beside it. */
    private fun showPanelOrBadge() {
        val shown = hasText || statsShown
        if (shown && panel.visibility != View.VISIBLE) {
            // Up from below the screen
            movingLevel = null
            panel.place = root.height.toFloat()
            panel.glideOnceLaidOut(target = ::restPlace)
        } else if (shown && sheetClosing) {
            // Something else to show on its way out: up again from where it is
            movingLevel = null
            panel.glideOnceLaidOut(target = ::restPlace)
        }
        if (!shown) {
            movingLevel = null
            panel.stop()
        }
        panel.visibility = if (shown) View.VISIBLE else View.GONE
        if (showing) YomitoriAccessibilityService.instance?.sheetShows(shown)
        badge.visibility = if (hasText) View.GONE else View.VISIBLE
        val trayShown = !hasText
        if (trayShown && tray.visibility != View.VISIBLE) scrollTrayHome()
        tray.visibility = if (trayShown) View.VISIBLE else View.GONE
        // Only shown is it known how wide the bar is
        placeBar()
        // One shape with its tray, without a shadow over it
        badge.outlineProvider = if (tray.visibility == View.VISIBLE) null else ViewOutlineProvider.BACKGROUND
    }

    /**
     * No box shown: the round button, with its icons beside it, and the stats in the
     * panel if they're asked for; nothing else covers the screen.
     */
    private fun showHint() {
        setJoining(false)
        overlay.selected = null
        brief.minimumHeight = 0
        // The next word comes up in an empty sheet, not in this one's
        showPreviewMessage("")
        if (statsShown) setPanelText(statsText(), isText = false)
        else setPanelText("", isText = false)
        updateBadge()
        showTray()
    }

    /**
     * The round button's icons that apply here, in a row from it ([placeBar]): those that switch
     * something on shown on while it is. Holding one shows its name.
     */
    private fun showTray() {
        val screenshot = CaptureStore.screenshot != null
        usable = ScannerButton.entries.filter {
            when (it) {
                ScannerButton.MARKS -> marksAvailable
                ScannerButton.OCR_ONLY -> screenshot
                ScannerButton.SAVE -> CaptureStore.replay == null
                ScannerButton.READ_AGAIN -> canCaptureAgain()
                ScannerButton.LANGUAGE -> ActiveLanguage.learned().size > 1
                ScannerButton.PROFILE -> sourceApp() != null && CaptureStore.profile == null
                // Readings are written over characters that don't say them
                ScannerButton.FURIGANA -> ActiveLanguage.current.hasKanji
                else -> true
            }
        }
        val bar = ScannerSettings(this).bar
        val shown = usable.filter { it in bar }.map(::trayButton) + listOfNotNull(compareButton.takeIf { CaptureStore.replay != null })
        showToggle(translateButton, screenTranslating, R.string.translate_screen, R.string.translate_screen_off)
        val marks = MarkSettings(this)
        showToggle(furiganaButton, marks.furiganaOnScreen, R.string.furigana_button, R.string.furigana_button)
        showToggle(wordsButton, marks.wordsOnScreen, R.string.words_button, R.string.words_button)
        showToggle(marksButton, marks.marksOnScreen(CaptureStore.sourcePackage), R.string.marks_button, R.string.marks_button)
        showToggle(ocrOnlyButton, ocrOnly(), R.string.ocr_only, R.string.ocr_only)
        showToggle(compareButton, comparing, R.string.compare, R.string.compare_off)
        showToggle(statsButton, statsShown, R.string.stats_button, R.string.stats_button)
        val saved = savedFile != null || pendingSave
        saveButton.setImageResource(if (savedFile != null) R.drawable.ic_saved else R.drawable.ic_saved_screens)
        showToggle(saveButton, saved, R.string.save_screen, R.string.save_screen_undo)
        if (shown != trayIcons) {
            trayIcons = shown
            trayLaidOut = null
        }
        showPanelOrBadge()
    }

    /** The round button's icons that apply to this screen, beside it or not */
    private var usable: List<ScannerButton> = emptyList()

    private fun trayButton(button: ScannerButton): ImageButton = when (button) {
        ScannerButton.TRANSLATE -> translateButton
        ScannerButton.FURIGANA -> furiganaButton
        ScannerButton.BRACKETS -> wordsButton
        ScannerButton.READ_AGAIN -> captureAgainButton
        ScannerButton.SAVE -> saveButton
        ScannerButton.MARKS -> marksButton
        ScannerButton.OCR_ONLY -> ocrOnlyButton
        ScannerButton.STATS -> statsButton
        ScannerButton.LANGUAGE -> languageButton
        ScannerButton.PROFILE -> profileButton
    }

    /**
     * ⋯, beside the round button: every one of its buttons that applies here, with its name and
     * what it does, to tap as its icon is; Options is what holding the icon opens. Then the
     * scanner's settings, which say which icons show beside the round button.
     */
    private fun showMoreMenu() {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, (8 * dp).toInt(), pad, 0)
        }
        val dialog = AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(list) })
            .setNeutralButton(R.string.more_scanner) { _, _ ->
                Profiles(this).edited = profile.profile
                startActivity(MainActivity.Pages.scanner(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
            .setNegativeButton(R.string.close, null)
            .create()
        val marks = MarkSettings(this)
        for (button in usable) {
            val on = when (button) {
                ScannerButton.TRANSLATE -> screenTranslating
                ScannerButton.FURIGANA -> marks.furiganaOnScreen
                ScannerButton.BRACKETS -> marks.wordsOnScreen
                ScannerButton.MARKS -> marks.marksOnScreen(CaptureStore.sourcePackage)
                ScannerButton.OCR_ONLY -> ocrOnly()
                ScannerButton.STATS -> statsShown
                else -> false
            }
            list.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = themeDrawable(android.R.attr.selectableItemBackground)
                setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
                addView(scannerButtonText(context, button, on), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                if (button in WITH_OPTIONS) addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                    setText(R.string.more_options)
                    setOnClickListener {
                        dialog.dismiss()
                        trayButton(button).performLongClick()
                    }
                })
                setOnClickListener {
                    dialog.dismiss()
                    trayButton(button).performClick()
                }
            })
        }
        dialog.show()
    }

    /**
     * The tray's icons in a row left from the round button (which is over its right end), the first
     * nearest: [TRAY_VISIBLE] of them at most showing, whole, fewer and smaller where the room is
     * narrow ([OverlayPlaces.fit]), and the rest as the row is scrolled, fading where it goes on;
     * past them, always there, ⋯ and Close. Scrolled as far from the round button as it was, so an
     * icon tapped that changes which icons there are stays where it was.
     */
    private fun layOutTray() {
        val size = badgeSize()
        val fit = OverlayPlaces.fit(room().width(), size, minOf(TRAY_VISIBLE, trayIcons.size), (TRAY_ICON_DP * dp).toInt(), (TRAY_ICON_MIN_DP * dp).toInt())
        if (trayLaidOut == fit) return
        trayLaidOut = fit
        val icon = fit.icon
        tray.removeAllViews()
        tray.setPadding(fit.end, 0, 0, 0)
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        for (view in trayIcons.reversed()) {
            (view.parent as? ViewGroup)?.removeView(view)
            row.addView(view, LinearLayout.LayoutParams(icon, icon))
        }
        val scroller = HorizontalScrollView(this).apply {
            defaultFocusHighlightEnabled = false
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            setFadingEdgeLength(icon / 2)
            addView(row)
        }
        tray.addView(closeButton, LinearLayout.LayoutParams(icon, size))
        tray.addView(moreButton, LinearLayout.LayoutParams(icon, size))
        tray.addView(scroller, LinearLayout.LayoutParams(icon * fit.shown, size))
        // The tray as thick as the round button, which ends it
        tray.addView(View(this), LinearLayout.LayoutParams(size, size))
        tray.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        tray.row = scroller
        trayScroll = scroller
        scrollTray(trayFromHome)
    }

    /** The tray's row scrolled back to the round button, the most used icons showing */
    private fun scrollTrayHome() {
        trayFromHome = 0
        scrollTray(0)
    }

    /** The tray's row scrolled [fromHome] pixels from the round button, once it's laid out; then how far it's scrolled is kept as it's scrolled */
    private fun scrollTray(fromHome: Int) {
        val scroller = trayScroll ?: return
        scroller.setOnScrollChangeListener(null)
        scroller.post {
            if (scroller !== trayScroll) return@post
            val most = maxOf(0, (scroller.getChildAt(0)?.width ?: 0) - scroller.width)
            fun toHome(x: Int) = most - x
            scroller.scrollTo(toHome(fromHome.coerceIn(0, most)), 0)
            trayFromHome = toHome(scroller.scrollX)
            scroller.setOnScrollChangeListener { _, x, _, _, _ -> trayFromHome = toHome(x) }
        }
    }

    /** Furigana, tapped: over the screen's text or not, a box's text as it was ([showFuriganaMenu]); held, its menu */
    private fun toggleFurigana() {
        val settings = MarkSettings(this)
        settings.furiganaOnScreen = !settings.furiganaOnScreen
        refreshReadings(tell = ScannerButton.FURIGANA.takeIf { settings.furiganaOnScreen })
        if (!settings.furiganaOnScreen) say(getString(R.string.furigana_hidden))
        showTray()
    }

    /** Brackets, tapped: under the screen's words or not, a box's text as it was ([showWordsMenu]); held, its menu */
    private fun toggleWords() {
        val settings = MarkSettings(this)
        settings.wordsOnScreen = !settings.wordsOnScreen
        refreshReadings(tell = ScannerButton.BRACKETS.takeIf { settings.wordsOnScreen })
        if (!settings.wordsOnScreen) say(getString(R.string.words_hidden))
        showTray()
    }

    /**
     * Marks, tapped: off over the screen, a box's text and the round button's ring keeping them;
     * or on, as they were ([MarkSettings.onScreenWhenOn]), marking switched on (here too) if it
     * was off. Held, its menu.
     */
    private fun toggleMarks() {
        val settings = MarkSettings(this)
        val app = CaptureStore.sourcePackage
        if (settings.marksOnScreen(app)) {
            settings.onScreenWhenOn = settings.onScreen
            settings.onScreen = MarkSettings.ON_SCREEN_NONE
            overlay.marksOnScreen = MarkSettings.ON_SCREEN_NONE
            showTray()
            return
        }
        if (settings.onScreen == MarkSettings.ON_SCREEN_NONE) settings.onScreen = settings.onScreenWhenOn
        overlay.marksOnScreen = settings.onScreen
        if (settings.isOffFor(app)) {
            settings.enabled = true
            if (app != null) settings.setOffFor(app, false)
            refreshMarks()
        }
        showTray()
    }

    /** Whether the round button is in the bottom half: the stats and the Undo bar go to the other side, away from it and its icons */
    private fun badgeBelow(): Boolean {
        val size = OverlayBadge.SIZE_DP * dp
        return badge.y + size / 2 > room().exactCenterY()
    }

    /** Stats, on the round button: shown in the panel, or closed */
    private fun toggleStats() {
        statsShown = !statsShown
        showHint()
    }

    /**
     * What the round button sums up, in full: the boxes and where they're from, the characters
     * in them and how many are marked (with each rule's share), how the screen was read, a saved
     * screen's date and what changed since, the profile, boxes hidden, and Compare's counts.
     */
    private fun statsText(): CharSequence {
        val blocks = overlay.blocks
        val count = blocks.size
        val boxes = when {
            count == 0 && scanning -> getString(R.string.hint_none_scanning, languageName())
            count == 0 -> getString(R.string.hint_none, languageName())
            else -> {
                // Where they're from, those there are
                val from = listOf(
                    R.string.stats_from_app to blocks.count { !it.ocr },
                    R.string.stats_from_ocr to blocks.count { it.ocr && it.area == null },
                    R.string.stats_from_areas to blocks.count { it.area != null },
                ).filter { it.second > 0 }.joinToString(", ") { (label, n) -> getString(label, n) }
                listOfNotNull(
                    resources.getQuantityString(R.plurals.stats_boxes, count, count) + ": " + from,
                    getString(R.string.stats_scanning).takeIf { scanning },
                ).joinToString(" · ")
            }
        }
        val characters = blocks.sumOf { block -> block.text.count(ActiveLanguage.current::isText) }
        val read = getString(
            when {
                CaptureStore.picture -> R.string.stats_read_picture
                ocrOnly() -> R.string.stats_read_ocr_only
                CaptureStore.screenshot == null -> R.string.stats_read_app
                CaptureStore.via == CaptureStore.VIA_ASSISTANT -> R.string.stats_read_assistant
                else -> R.string.stats_read_both
            },
        ) + (ocrMillis?.let { " · " + getString(R.string.stats_ocr_time, it / 1000.0) } ?: "")
        val replay = CaptureStore.replay?.let { replay ->
            val saved = replay.saved
            val appBoxes = blocks.count { !it.ocr }
            listOfNotNull(
                getString(R.string.replay_hint, saved.appLabel ?: "?", DateUtils.formatDateTime(this, saved.savedAt.toInstant().toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)),
                when {
                    !replay.reread -> getString(R.string.replay_as_saved)
                    appBoxes != replay.savedBoxes -> getString(R.string.replay_changed, replay.savedBoxes, appBoxes)
                    else -> null
                },
            ).joinToString(" · ")
        }
        // With more than one profile, which one's settings the overlay uses here
        val profiles = Profiles(this)
        val profileName = profiles.list().takeIf { it.size > 1 }?.let { getString(R.string.profile_subtitle, profiles.get(profile.profile)?.name) }
        val hidden = fixes.removed.size.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.stats_hidden, it, it) }
        val lines = listOfNotNull(
            boxes,
            resources.getQuantityString(R.plurals.stats_characters, characters, characters).takeIf { count > 0 },
        )
        val out = SpannableStringBuilder(withCoverage(lines.joinToString("\n")))
        for (line in listOfNotNull(read, replay, profileName, hidden, comparisonText())) out.append('\n').append(line)
        return out
    }

    /** The badge with the boxes now, how much of them is marked, and whether images are read or boxes translated */
    private fun updateBadge() {
        val count = overlay.blocks.size
        val stats = markStats?.takeIf { marksAvailable && it.total > 0 }
        badge.show(
            percent = stats?.let { percent(it.rules.sumOf { rule -> rule.chars }, it.total) },
            boxes = count,
            segments = stats?.let { s -> s.rules.map { OverlayBadge.Segment(it.color, it.chars.toFloat() / s.total) } }.orEmpty(),
            scanning = scanning || translatingTexts.isNotEmpty(),
            ocrOnly = ocrOnly(),
        )
        val text = badgeText(count)
        badge.contentDescription = getString(R.string.badge_actions, text)
    }

    /** [button], which switches something on and off, shown [on] in a circle of the accent colour, saying what a tap does */
    private fun showToggle(button: ImageButton, on: Boolean, offLabel: Int, onLabel: Int) {
        button.contentDescription = getString(if (on) onLabel else offLabel)
        button.tooltipText = button.contentDescription
        button.background = if (on) {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(themeColor(android.R.attr.colorAccent) and 0x00FFFFFF or 0x33000000)
            }
        } else themeDrawable(android.R.attr.selectableItemBackgroundBorderless)
    }

    /** The hint in short, for TalkBack: the boxes found (or that there are none yet) and how much of their text is marked. */
    private fun badgeText(count: Int): String {
        val parts = mutableListOf(
            when {
                count > 0 -> resources.getQuantityString(R.plurals.chip_boxes, count, count) + if (scanning) "…" else ""
                scanning -> getString(R.string.hint_none_scanning, languageName())
                else -> getString(R.string.hint_none, languageName())
            },
        )
        val stats = markStats
        if (marksAvailable && stats != null && stats.total > 0) {
            parts += getString(R.string.chip_marked, percent(stats.rules.sumOf { it.chars }, stats.total))
        }
        if (screenTranslating) {
            parts += getString(
                when {
                    translatingTexts.isNotEmpty() -> if (screenSlowly) R.string.chip_translating_lfm2 else R.string.chip_translating
                    screenSlowly -> R.string.chip_translated_lfm2
                    else -> R.string.chip_translated
                },
            )
        } else if (translatingTexts.isNotEmpty()) parts += getString(if (screenTranslationsSlowly) R.string.chip_translating_lfm2 else R.string.chip_translating)
        return parts.joinToString(" · ")
    }

    /**
     * The hint plus how much of the screen's Japanese text is marked, in characters, as AnkiMark's
     * popup shows it for a page: in total with its number of different words (notes), then a line
     * per rule with its colour, name, words and share, and the words marked as looked up often.
     */
    private fun withCoverage(hint: String): CharSequence {
        val stats = markStats
        val out = SpannableStringBuilder(hint)
        fun swatch(color: Int) {
            val start = out.length
            out.append("■")
            out.setSpan(ForegroundColorSpan(color), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.append(" ")
        }
        if (marksAvailable) {
            out.append('\n')
            when {
                stats == null -> out.append(getString(R.string.marks_off_here))
                stats.total == 0 -> out.append(getString(R.string.marks_none))
                else -> {
                    val known = stats.rules.sumOf { it.chars }
                    out.append(getString(R.string.marks_coverage, percent(known, stats.total), stats.unique))
                    for (rule in stats.rules) {
                        out.append('\n')
                        swatch(rule.color)
                        val words = resources.getQuantityString(R.plurals.marks_rule_words, rule.words, rule.words)
                        out.append(getString(R.string.marks_rule_share, rule.name, words, percent(rule.chars, stats.total)))
                    }
                }
            }
        }
        // The words you keep looking up that aren't in Anki, whether Anki is set up or not
        stats?.lookedUp?.let { lookedUp ->
            out.append('\n')
            swatch(lookedUp.color)
            out.append(getString(R.string.marks_looked_up_short, lookedUp.words))
        }
        return out
    }

    private fun percent(part: Int, total: Int): String {
        val p = part * 100.0 / total
        return if (p > 0 && p < 1) "<1%" else "${Math.round(p)}%"
    }

    /**
     * Per enabled rule that marks any: its name, colour, the Japanese characters it marks and its different words (notes);
     * [lookedUp]: the words marked as looked up often (not in Anki), if any.
     */
    private class MarkStats(val total: Int, val unique: Int, val rules: List<RuleStats>, val lookedUp: LookedUpStats?)

    private class RuleStats(val name: String, val color: Int, val chars: Int, val words: Int)

    /** The words marked as looked up often enough ([MarkSettings.lookedUpMin]) */
    private class LookedUpStats(val color: Int, val words: Int)

    /**
     * Finds the words from Anki in every box (off the main thread: the word list may need
     * reading first), then marks them on screen and in the panel.
     */
    private fun refreshMarks() {
        refreshReadings()
        refreshScreenTranslation()
        val generation = ++markGeneration
        val blocks = overlay.blocks
        val app = CaptureStore.sourcePackage
        marker.execute {
            val settings = MarkSettings(this)
            val available = KnownWords.syncInfo(this) != null
            val matcher = if (settings.isOffFor(app)) null else KnownWords.matcher(this, settings)
            val rules = settings.rules.filter { it.enabled }
            val colors = settings.markColors
            val marks = mutableListOf<OverlayView.Mark>()
            var stats: MarkStats? = null
            if (matcher != null) {
                val chars = HashMap<String, Int>()
                val notes = HashMap<String, MutableSet<Long>>()
                val lookedUp = HashSet<String>()
                for (block in blocks) {
                    val vertical = block.isVertical()
                    for (m in matcher.find(block.text)) {
                        val rule = m.entry.ruleId
                        if (rule == MarkSettings.LOOKED_UP) {
                            lookedUp += m.word
                        } else {
                            chars[rule] = (chars[rule] ?: 0) + block.text.substring(m.start, m.end).count(ActiveLanguage.current::isText)
                            notes.getOrPut(rule) { HashSet() } += m.entry.noteId
                        }
                        val lines = block.lineRects(m.start, m.end)
                        if (lines.isNotEmpty()) marks += OverlayView.Mark(lines, colors[rule] ?: continue, block, vertical)
                    }
                }
                stats = MarkStats(
                    total = blocks.sumOf { block -> block.text.count(ActiveLanguage.current::isText) },
                    unique = notes.values.flatten().toSet().size,
                    rules = rules.filter { (chars[it.id] ?: 0) > 0 }.map { RuleStats(it.name, it.argb, chars.getValue(it.id), notes.getValue(it.id).size) },
                    lookedUp = lookedUp.takeIf { it.isNotEmpty() }?.let { LookedUpStats(colors.getValue(MarkSettings.LOOKED_UP), it.size) },
                )
            }
            val style = MarkStyle.of(settings)
            val onScreen = settings.onScreen
            runOnUiThread {
                if (generation != markGeneration || isDestroyed) return@runOnUiThread
                marksAvailable = available
                markStats = stats
                overlay.markStyle = style
                overlay.marksOnScreen = onScreen
                overlay.marks = marks
                if (hasText) markPanel() else showHint()
            }
        }
    }

    /**
     * The overlay's furigana and words bracketed one by one, as Furigana and Brackets say
     * ([MarkSettings.furiganaOnScreen], [MarkSettings.wordsOnScreen]): each box with character positions
     * split into words, one box after the other so a tap's lookup needn't wait for all, then
     * the readings over their kanji, but those of the words you have in Anki (if only for the
     * others) and where the page has its own (a web page's <ruby>). [tell]: the button
     * that was tapped for it, so what came of it is said, also when there's nothing to show.
     */
    private fun refreshReadings(tell: ScannerButton? = null) {
        val generation = ++readingGeneration
        val settings = MarkSettings(this)
        val mode = settings.furigana
        val furigana = settings.furiganaOnScreen
        val split = settings.wordsOnScreen
        if (!furigana && !split) {
            overlay.readings = emptyList()
            overlay.words = emptyList()
            return
        }
        val blocks = overlay.blocks.filter { it.characters != null && it.hasText() }
        val app = CaptureStore.sourcePackage
        fun show(all: Boolean) = marker.execute {
            val matcher = if (!furigana || mode != MarkSettings.FURIGANA_UNKNOWN || settings.isOffFor(app)) null else KnownWords.matcher(this, settings)
            val readings = mutableListOf<OverlayView.Reading>()
            val words = mutableListOf<OverlayView.Word>()
            for (block in blocks) {
                val segments = parsed[block.text] ?: continue
                val known = matcher?.find(block.text).orEmpty().filter { it.entry.ruleId != MarkSettings.LOOKED_UP }.map { it.start until it.end }
                val screen = ScreenWords.of(segments, known, block.textRubies())
                val vertical = block.isVertical()
                if (furigana) {
                    for (ruby in screen.rubies) block.lineRects(ruby.start, ruby.end).takeIf { it.isNotEmpty() }?.let { readings += OverlayView.Reading(it, ruby.reading, vertical) }
                }
                if (split) for (word in screen.words) block.lineRects(word.first, word.last + 1).takeIf { it.isNotEmpty() }?.let { words += OverlayView.Word(it, vertical) }
            }
            runOnUiThread {
                if (generation != readingGeneration || isDestroyed) return@runOnUiThread
                overlay.readings = readings
                overlay.words = words
                if (tell != null && all) tellReadings(tell, if (tell == ScannerButton.FURIGANA) readings.size else words.size)
            }
        }
        val texts = blocks.map { it.text }.distinct().filter { it !in parsed }
        fun parseFrom(i: Int) {
            if (generation != readingGeneration || isDestroyed) return
            if (i == texts.size) return show(all = true)
            lookup.parse(texts[i]) { words ->
                parsed[texts[i]] = words
                parseFrom(i + 1)
            }
        }
        // The readings there are already, while the rest are found
        if (texts.isNotEmpty() && texts.size < blocks.size) show(all = false)
        parseFrom(0)
    }

    /** Says that [button] is on now, or why nothing shows for it, with [count] readings or words found */
    private fun tellReadings(button: ScannerButton, count: Int) {
        val furigana = button == ScannerButton.FURIGANA
        val on = getString(if (furigana) R.string.furigana_shown else R.string.words_shown)
        val why = when {
            !DictionaryDb.get(this).hasWords() -> R.string.readings_no_dictionaries
            count == 0 -> if (furigana) R.string.furigana_none else R.string.words_none
            overlay.blocks.any(::translatedOver) -> R.string.readings_translated
            else -> null
        }
        say(listOfNotNull(on, why?.let(::getString)).joinToString(". "))
    }

    private var said: Toast? = null

    /** [text] for a moment, in place of what was said before */
    private fun say(text: String) {
        said?.cancel()
        said = Toast.makeText(this, text, Toast.LENGTH_SHORT).also { it.show() }
    }

    /** Furigana and words in the panel's text as Furigana and Brackets say for it ([MarkSettings.furiganaInText], [MarkSettings.wordsInText]), the page's own readings too */
    private fun panelReadings() {
        val text = textView.text.toString()
        val settings = MarkSettings(this)
        val mode = settings.furigana
        val furigana = settings.furiganaInText
        val split = settings.wordsInText
        textView.furigana = hasText && furigana
        textView.splitWords = hasText && split
        if (!hasText || text != panelReadingsFor) {
            textView.rubies = emptyList()
            textView.words = emptyList()
            panelReadingsFor = null
        }
        if (!hasText || (!furigana && !split)) return
        val given = shownBlock?.textRubies().orEmpty()
        val app = CaptureStore.sourcePackage
        lookup.parse(text) { segments ->
            marker.execute {
                val matcher = if (!furigana || mode != MarkSettings.FURIGANA_UNKNOWN || settings.isOffFor(app)) null else KnownWords.matcher(this, settings)
                val known = matcher?.find(text).orEmpty().filter { it.entry.ruleId != MarkSettings.LOOKED_UP }.map { it.start until it.end }
                val screen = ScreenWords.of(segments, known, given)
                runOnUiThread {
                    if (isDestroyed || !hasText || textView.text.toString() != text) return@runOnUiThread
                    // The page's own readings, which the panel doesn't show otherwise
                    textView.rubies = if (!furigana) emptyList()
                    else (given + screen.rubies).map { MarkedTextView.Ruby(it.start, it.end, it.reading) }
                    textView.words = if (split) screen.words else emptyList()
                    panelReadingsFor = text
                }
            }
        }
    }

    /** Furigana held: which ([MarkSettings.FURIGANA_MODES]), and whether a box's text has them, each applied right away */
    private fun showFuriganaMenu() {
        val settings = MarkSettings(this)
        val content = menuContent()
        val labels = mapOf(
            MarkSettings.FURIGANA_UNKNOWN to R.string.furigana_unknown,
            MarkSettings.FURIGANA_ALL to R.string.furigana_all,
        )
        val group = RadioGroup(this)
        for ((mode, label) in labels) {
            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                setText(label)
                isChecked = settings.furigana == mode
                setOnCheckedChangeListener { _, on ->
                    if (!on) return@setOnCheckedChangeListener
                    settings.furigana = mode
                    refreshReadings()
                    panelReadings()
                }
            })
        }
        content.addView(group)
        content.addView(CheckBox(this).apply {
            setText(R.string.furigana_on_screen)
            isChecked = settings.furiganaOnScreen
            setOnCheckedChangeListener { _, on ->
                settings.furiganaOnScreen = on
                refreshReadings()
                showTray()
            }
        })
        content.addView(CheckBox(this).apply {
            setText(R.string.in_box_text)
            isChecked = settings.furiganaInText
            setOnCheckedChangeListener { _, on ->
                settings.furiganaInText = on
                panelReadings()
            }
        })
        AlertDialog.Builder(this)
            .setTitle(R.string.furigana_button)
            .setView(content)
            .setPositiveButton(R.string.done, null)
            .show()
    }

    /** Brackets held: whether the screen's words and a box's text's are bracketed one by one, each applied right away */
    private fun showWordsMenu() {
        val settings = MarkSettings(this)
        val content = menuContent()
        content.addView(CheckBox(this).apply {
            setText(R.string.words_on_screen)
            isChecked = settings.wordsOnScreen
            setOnCheckedChangeListener { _, on ->
                settings.wordsOnScreen = on
                refreshReadings()
                showTray()
            }
        })
        content.addView(CheckBox(this).apply {
            setText(R.string.in_box_text)
            isChecked = settings.wordsInText
            setOnCheckedChangeListener { _, on ->
                settings.wordsInText = on
                panelReadings()
            }
        })
        AlertDialog.Builder(this)
            .setTitle(R.string.words_button)
            .setView(content)
            .setPositiveButton(R.string.done, null)
            .show()
    }

    /** A round button icon's menu's column of switches */
    private fun menuContent() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (20 * dp).toInt()
        setPadding(pad, (8 * dp).toInt(), pad, 0)
    }

    /** Marks the words from Anki in the panel's text too, which also covers boxes without character positions. */
    private fun markPanel() {
        val text = textView.text.toString()
        // Kept while they're found again for the same text, so they don't flash
        if (!hasText || text != panelMarksFor) {
            textView.marks = emptyList()
            panelMarksFor = null
        }
        if (!hasText) return
        val app = CaptureStore.sourcePackage
        marker.execute {
            val marks = KnownWords.marksIn(this, text, app)
            val style = MarkStyle.of(MarkSettings(this))
            runOnUiThread {
                if (isDestroyed || !hasText || textView.text.toString() != text) return@runOnUiThread
                textView.markStyle = style
                textView.marks = marks
                panelMarksFor = text
                // The word in short with its mark, now that it's known
                shownFound?.let(::showBrief)
            }
        }
    }

    /** The app the screen is from goes first in the lists of apps to pick from; a saved screen's isn't opened over it. */
    private fun rememberApp() {
        val app = CaptureStore.sourcePackage ?: return
        if (CaptureStore.replay == null && app != packageName) RecentApps(this).add(app)
    }

    /** The app the screen is from, unless it's Yomitori's own or unknown */
    private fun sourceApp(): String? = CaptureStore.sourcePackage?.takeIf { it != packageName }

    /**
     * Which profile the app the screen is from uses, as the Profiles page's Apps… but from here:
     * picking one lists the app in it, and a new one starts as a copy of the profile in use. The
     * overlay then opens again with the profile's settings.
     */
    private fun showProfileMenu() {
        val app = sourceApp() ?: return
        val label = CaptureStore.replay?.saved?.appLabel ?: appLabel(app)
        val profiles = Profiles(this)
        val all = profiles.list()
        // The default one says so, unless its name does ("Default")
        val names = all.map {
            if (it.id == profiles.default && !it.name.contains(Profiles.DEFAULT_NAME, ignoreCase = true)) getString(R.string.profile_default_name, it.name) else it.name
        } + getString(R.string.profile_new)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.profile_for_app, label))
            .setSingleChoiceItems(names.toTypedArray(), all.indexOfFirst { it.id == profile.profile }) { dialog, which ->
                dialog.dismiss()
                val chosen = all.getOrNull(which) ?: return@setSingleChoiceItems askNewProfile(app, label)
                profiles.setApps(chosen.id, chosen.apps + app)
                if (chosen.id != profile.profile) recreate()
            }
            .setNeutralButton(R.string.profile_open_settings) { _, _ ->
                profiles.edited = profile.profile
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Adds a profile for [app], named after it ([label]) and a copy of the one in use, and opens the overlay again with it. */
    private fun askNewProfile(app: String, label: String) {
        val from = Profiles(this).get(profile.profile) ?: return
        val input = EditText(this).apply {
            setText(label)
            setSelection(text.length)
            setHint(R.string.profile_name_hint)
            isSingleLine = true
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.profile_add_title)
            .setMessage(getString(R.string.profile_copy_of, from.name))
            .setView(FrameLayout(this).apply {
                val pad = (20 * dp).toInt()
                setPadding(pad, 0, pad, 0)
                addView(input)
            })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { return@setPositiveButton }
                val created = Profiles.copy(this, from.id, name)
                Profiles(this).setApps(created.id, setOf(app))
                recreate()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Switches for the marks, like AnkiMark's popup: everywhere, and for the app the text came
     * from; then which boxes over the screen show theirs ([MarkSettings.onScreen]), if any.
     */
    private fun showMarksMenu() {
        val settings = MarkSettings(this)
        val app = CaptureStore.sourcePackage
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, (8 * dp).toInt(), pad, 0)
        }
        content.addView(CheckBox(this).apply {
            setText(R.string.marks_on)
            isChecked = settings.enabled
            setOnCheckedChangeListener { _, on ->
                settings.enabled = on
                refreshMarks()
                showTray()
            }
        })
        if (app != null) content.addView(CheckBox(this).apply {
            text = getString(R.string.marks_on_in, appLabel(app))
            isChecked = app !in settings.excludedApps
            setOnCheckedChangeListener { _, on ->
                settings.setOffFor(app, !on)
                refreshMarks()
                showTray()
            }
        })
        content.addView(TextView(this).apply {
            setText(R.string.marks_on_screen)
            setPadding(0, (12 * dp).toInt(), 0, 0)
        })
        val labels = mapOf(
            MarkSettings.ON_SCREEN_ALL to R.string.marks_on_screen_all,
            MarkSettings.ON_SCREEN_NOT_OCR to R.string.marks_on_screen_not_ocr,
            MarkSettings.ON_SCREEN_TAPPED to R.string.marks_on_screen_tapped,
            MarkSettings.ON_SCREEN_NONE to R.string.marks_on_screen_none,
        )
        val group = RadioGroup(this)
        for ((mode, label) in labels) {
            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                setText(label)
                isChecked = settings.onScreen == mode
                setOnCheckedChangeListener { _, on ->
                    if (!on) return@setOnCheckedChangeListener
                    settings.onScreen = mode
                    this@LookupActivity.overlay.marksOnScreen = mode
                    showTray()
                }
            })
        }
        content.addView(group)
        AlertDialog.Builder(this)
            .setTitle(R.string.marks_button)
            .setView(content)
            .setNeutralButton(R.string.marks_sync) { _, _ -> syncMarks() }
            .setNegativeButton(R.string.marks_settings) { _, _ -> startActivity(Intent(this, MarksActivity::class.java).putExtra(MarksActivity.EXTRA_PROFILE, profile.profile).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .setPositiveButton(R.string.done, null)
            .show()
    }

    private fun syncMarks() {
        Toast.makeText(this, R.string.marks_syncing, Toast.LENGTH_SHORT).show()
        KnownWords.sync(this) { result ->
            val message = result.fold(
                { getString(R.string.marks_synced, it.words, it.notes) },
                { getString(R.string.marks_sync_failed, it.message ?: it.javaClass.simpleName) },
            )
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            if (!isDestroyed) refreshMarks()
        }
    }

    private fun showBlock(block: TextBlock, x: Int, y: Int) {
        if (joining) {
            if (block !== shownBlock) joinBlock(block)
            return
        }
        lastTap = x to y
        // In another of the languages learned: the screen is read again in that one
        if (!CaptureStore.profileByHand && Profiles(this).scannerLanguage == null) {
            val language = LanguageGuess.of(block.text, ActiveLanguage.learned(), ActiveLanguage.current)
            if (language != ActiveLanguage.current && Profiles(this).forLanguage(language.code, null) != null) return readIn(language, x to y, byHand = false)
        }
        // Its translation over it: the English under the finger isn't the text's, so nothing's looked up
        if (translatedOver(block)) return showBlockText(block)
        // A box without character positions may cover a picture (Instagram describes whole posts):
        // while its text is being read, look up what's under the tap when that's done.
        pendingClose = false
        if (scanning && block.characters == null) pendingTap = x to y
        // Look the tapped word up right away when the app reported where its characters are.
        val offset = CharacterLocator.characterAt(block, x, y)
        Log.d(TAG, "Tapped character $offset in a box")
        if (offset == null) showBlockText(block) else showBlock(block, offset, tap = true)
    }

    /** [block]'s text in the sheet pulled up, to tap a word in: none is known from the screen, so there's nothing in short */
    private fun showBlockText(block: TextBlock) {
        showBlock(block, null)
        val before = sheetFull
        setSheetFull(true)
        sheetFullBeforeAll = before
        showPreviewMessage(getString(R.string.preview_all))
    }

    /** [block] in the panel, and the word from [offset] in its text looked up, or with [tap] the one [offset] is in; the results shown stay until those are there ([lookupFollows]) */
    private fun showBlock(block: TextBlock, offset: Int?, tap: Boolean = false, lookupFollows: Boolean = offset != null) {
        translateInBackground(first = block.text)
        overlay.selected = block
        keepClear(block, if (offset != null && offset < block.text.length) block.lineRects(offset, offset + 1) else emptyList())
        setPanelText(block.text, isText = true, keepResults = lookupFollows)
        shownBlock = block
        showBoxActions()
        showBoxTranslation()
        // Marked from the tap on, until the word there is known
        if (offset != null && offset < block.text.length) {
            val (start, end) = wordTapped(offset)
            overlay.highlight = OverlayView.Highlight(block.lineRects(start, end), block.isVertical())
        }
        // After the TextView has its text, which the selection needs.
        if (offset != null) textView.post { if (tap) lookUpTapped(offset) else lookUpAt(offset) }
    }

    /** Whether [block] shows its translation over it (Translate, or held), now or once it's back */
    private fun translatedOver(block: TextBlock) =
        translatedBoxes.shows(block.text) && block.text !in untranslated && (block.text in screenTranslations || block.text in translatingTexts)

    /**
     * The panel's box shows its translation over it: the panel shows it too, the one drawn on the
     * box (no service asked again), once it's back. 文A in the row hides it, as it does any.
     */
    private fun showBoxTranslation() {
        val block = shownBlock ?: return
        if (!translatedBoxes.shows(block.text) || textView.text.toString() != block.text) return
        val translated = screenTranslations[block.text] ?: return
        translationSource()?.let { translation.showTranslation(it, translated) }
    }

    /**
     * The text selected in the app, if there's any in a box: that box, and the word the selection
     * starts with looked up, as a tap on it would. Whether there was.
     */
    private fun showSelection(): Boolean {
        val block = overlay.blocks.firstOrNull { !it.ocr && it.selection != null } ?: return false
        val offset = block.selection!!.first - block.textOffset
        if (offset !in block.text.indices) return false
        // One character tapped in another app stands for the word it's in
        showBlock(block, offset, tap = CaptureStore.moment != null)
        return true
    }

    /**
     * The field being typed in, if it has Japanese text: its box, and the word the cursor is in
     * looked up ([FieldCursor]), once the text around it is split into words. Whether there was one.
     */
    private fun showCursorWord(): Boolean {
        val block = overlay.blocks.firstOrNull { !it.ocr && it.cursor != null && it.hasText() } ?: return false
        val at = FieldCursor.character(block.text, block.cursor!! - block.textOffset) ?: return false
        showBlock(block, null)
        // The lookup says why
        if (!lookup.splits()) return true.also { lookUpAt(at) }
        // The words around it are enough in a long text
        val from = maxOf(0, at - CURSOR_CONTEXT)
        val to = minOf(block.text.length, at + CURSOR_CONTEXT)
        lookup.parse(block.text.substring(from, to)) { segments ->
            // Unless another box was tapped meanwhile
            if (isDestroyed || shownBlock !== block) return@parse
            val word = FieldCursor.word(ScreenWords.of(segments).words, at - from)
            lookUpAt(from + (word?.first ?: (at - from)), until = word?.let { from + it.last + 1 })
        }
        return true
    }

    /** The round button tapped: all boxes' text in the sheet, pulled up, one after the other, each box's end marked */
    private fun showAll() {
        setJoining(false)
        overlay.selected = null
        val text = allBoxesText()
        if (text.isEmpty()) return
        setPanelText(text, isText = true)
        allShown = true
        // Where each box ends, but in the text as corrected by hand, whose lines needn't be the boxes'
        if (editedAll == null) textView.boxEnds = boxEnds()
        // Pulled up, the text being what's asked for; the next box as the sheet was
        val before = sheetFull
        setSheetFull(true)
        sheetFullBeforeAll = before
        // Slid down before a word is tapped: no word's preview, the last one's gone
        showPreviewMessage(getString(R.string.preview_all))
        panelSource = R.string.scope_all
        refreshTranslation()
    }

    /** The sheet's icons for what it shows: only Done while joining; Translate on while the box shows its translation. */
    private fun showBoxActions() {
        joinDoneButton.visibility = if (joining) View.VISIBLE else View.GONE
        boxActions.forEach { it.visibility = if (joining) View.GONE else View.VISIBLE }
        val translated = shownBlock?.let(::translatedOver) ?: translation.shown.isNullOrEmpty().not()
        showToggle(translateBoxButton, translated, R.string.translate_box, R.string.translate_box_off)
        placeSheet()
    }

    /**
     * ⋯, in the sheet: the few things done now and then that nothing else on it does. Join, if
     * there's another box; all boxes' text; the results' tabs, if there are any; how much shows;
     * and which buttons are beside it ([SheetButtons]).
     */
    private fun showSheetMenu() {
        val menu = PopupMenu(this, sheetMenuButton)
        val actions = ArrayList<() -> Unit>()
        fun add(label: CharSequence, action: () -> Unit) = menu.menu.add(0, actions.size, actions.size, label).also { actions += action }
        if (shownBlock != null && overlay.blocks.size > 1) add(getString(R.string.menu_join)) { setJoining(true) }
        if (!allShown) add(getString(R.string.menu_all_text)) { showAll() }
        if (resultTabs.isNotEmpty() && panelContent.visibility == View.VISIBLE) {
            add(getString(R.string.menu_dictionary, selectedTab.ifEmpty { getString(R.string.tabs_all) })) { showTabsMenu(sheetMenuButton) }
        }
        val settings = DictionarySettings(this)
        add(getString(R.string.all_details)) {
            settings.allDetails = !settings.allDetails
            showTabsButton()
            // The word again, as it's shown now
            lookedUp?.let { (start, end) -> lookUpAt(start, quiet = true, until = end) }
        }.apply {
            isCheckable = true
            isChecked = settings.allDetails
        }
        add(getString(R.string.sheet_buttons_menu)) { SheetButtons.choose(this) { showSheetTools() } }
        menu.setOnMenuItemClickListener { item ->
            actions[item.itemId]()
            true
        }
        menu.show()
    }

    /** The sheet's buttons as chosen ([SheetButtons]): icons, and a pill with its name for each app the sentence goes to */
    private fun showSheetTools() {
        sheetTools.removeAllViews()
        val size = (44 * dp).toInt()
        val chosen = SheetButtons.chosen(this)
        for (button in chosen) when (button) {
            is SheetButton.Own -> sheetTools.addView(ownButtons.getValue(button.tool), LinearLayout.LayoutParams(size, size))
            is SheetButton.To -> sheetTools.addView(TextView(this).apply {
                text = button.target.name
                textSize = 13f
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(themeColor(android.R.attr.colorAccent))
                val padX = (10 * dp).toInt()
                val padY = (5 * dp).toInt()
                setPadding(padX, padY, padX, padY)
                // As much as the icons, ⋯ and ✕ leave, between them; the tab gets what's left
                val pills = chosen.count { it is SheetButton.To }
                val room = resources.displayMetrics.widthPixels - 32 * dp - (chosen.size - pills + 2) * size
                maxWidth = minOf(96 * dp, room / pills - 6 * dp).toInt()
                background = GradientDrawable().apply {
                    setStroke((1 * dp).toInt(), themeColor(android.R.attr.colorAccent))
                    cornerRadius = 14 * dp
                }
                contentDescription = getString(R.string.share_to, button.target.name)
                tooltipText = contentDescription
                setOnClickListener { ShareTargets.send(this@LookupActivity, button.target, sentText()) }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = (6 * dp).toInt() })
        }
    }

    /** What the sheet's buttons send to an app: what's selected by hand, else the word's sentence, else the panel's text */
    private fun sentText(): String {
        val text = textView.text.toString()
        picked?.takeIf { it.second <= text.length }?.let { (start, end) -> return text.substring(start, end) }
        val (start, end) = (lookedUp ?: steppedTo)?.takeIf { it.second <= text.length } ?: return text.trim()
        val (from, to) = YomitanNoteData.sentence(text, start, end, sentenceParsing())
        return text.substring(from, to).trim().ifEmpty { text.trim() }
    }

    /**
     * Under the sheet's buttons, for a word OCR read: the word with a character it may have
     * misread as what else it might be (特つ for 待つ), each a tap that corrects the box and looks
     * the word up again; and as OCR read it, once corrected. Nothing where OCR was sure.
     */
    private fun showMisread() {
        misread.removeAllViews()
        val block = shownBlock
        val word = lookedUp
        if (block != null && word != null && hasText && textView.text.toString() == block.text) {
            val read = block.original ?: block
            val others = read.look?.alternatives.orEmpty()
            val chips = LinkedHashMap<String, String>() // the word (or the character), and the text with it
            if (read.text.length == block.text.length) for (i in word.first until minOf(word.second, block.text.length)) {
                for (other in listOf(read.text[i].toString()) + others.getOrNull(read.textOffset + i).orEmpty()) {
                    if (other.length != 1 || other == block.text[i].toString() || !ActiveLanguage.current.isText(other[0])) continue
                    val text = block.text.replaceRange(i, i + 1, other)
                    // Of a long word, only the character, for more to fit
                    chips[if (word.second - word.first > SHORT_WORD) other else text.substring(word.first, word.second)] = text
                }
            }
            if (chips.isNotEmpty()) misread.addView(TextView(this).apply {
                setText(R.string.misread)
                textSize = 14f
                setTextColor(themeColor(android.R.attr.textColorSecondary))
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = (8 * dp).toInt() })
            for ((label, text) in chips.entries.take(MAX_MISREAD)) misread.addView(chip(label, getString(R.string.misread_as, label)) {
                if (shownBlock === block) showCorrected(block, block.editedTo(text))
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
        }
        placeSheet()
    }

    /** [label] in a round frame, to tap: another way to read a character or a word */
    private fun chip(label: String, description: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 20f
        isSingleLine = true
        setTextColor(themeColor(android.R.attr.colorAccent))
        val padX = (12 * dp).toInt()
        val padY = (4 * dp).toInt()
        setPadding(padX, padY, padX, padY)
        background = GradientDrawable().apply {
            setStroke((1 * dp).toInt(), themeColor(android.R.attr.colorAccent))
            cornerRadius = 14 * dp
        }
        contentDescription = description
        setOnClickListener { onClick() }
    }

    /** What the bar's Copy copies: what's selected (the highlight's handles dragged), else the word looked up, else the panel's text */
    private fun barText(): String {
        val text = textView.text.toString()
        val (start, end) = (picked ?: lookedUp ?: steppedTo)?.takeIf { it.second <= text.length } ?: return text.trim()
        return text.substring(start, end)
    }

    /**
     * Translate, in the bar: the box's translation drawn over it, or its text again, as holding
     * it does ([holdBlock]); the panel shows it too. All boxes' text is translated in the panel.
     */
    private fun translateShown() {
        val block = shownBlock ?: return translation.toggle().also { showBoxActions() }
        holdBlock(block)
        showBoxActions()
    }

    /** The highlight's handles, where a finger can choose what's looked up and selected: in a box that says where its characters are */
    private fun showHandles() {
        overlay.handles = shownBlock?.characters != null && textView.text.toString() == shownBlock?.text &&
            overlay.highlight?.lines?.isNotEmpty() == true && !joining && !editing
    }

    /**
     * A handle of the highlight dragged to screen point ([x], [y]): what's selected starts (or
     * ends) between the characters nearest it, a character at least, and the word there is looked
     * up, as long as it is at most, so a shorter one than the longest (日本 in 日本語) or one
     * starting elsewhere can be chosen. Shown in brief as a slide's words are, in full once it's
     * let go ([handleLetGo]).
     */
    private fun dragHandle(start: Boolean, x: Int, y: Int) {
        val block = shownBlock ?: return
        val text = textView.text.toString()
        if (text != block.text) return
        val boundary = CharacterLocator.boundaryAt(block, x, y) ?: return
        val (from, to) = picked ?: lookedUp ?: return
        val range = if (start) minOf(boundary, to - 1) to to else from to maxOf(boundary, from + 1)
        if (!handleDragging) {
            handleDragging = true
            slideLooking = false
            slideWanted = null
            slideCounts = false
            setCompact(true)
            placeSheet()
        }
        if (range == picked) return
        picked = range
        textView.requestFocus()
        selectInText(range.first, range.second)
        highlightOnScreen(range.first, range.second)
        overlay.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
        if (slideLooking) slideWanted = range else slideLookUp(range.first, range.second)
    }

    /** The handle let go: the word it chose counts as looked up, shown in full ([briefEnded]) */
    private fun handleLetGo() {
        if (!handleDragging) return
        handleDragging = false
        briefEnded()
        placeSheet()
    }

    /**
     * Join, in a box's row ([on]): a tap on another box joins it onto the end of this one
     * ([joinBlock]), and the next onto that, until Join (a tick meanwhile) is tapped again, Back,
     * or the panel shows something else. The other boxes are outlined with a +, and the panel has
     * only the text and the translation meanwhile, not the results, to cover fewer of them.
     */
    private fun setJoining(on: Boolean) {
        if (joining == on || (on && shownBlock == null)) return
        joining = on
        overlay.joining = on
        joinHint.visibility = if (on) View.VISIBLE else View.GONE
        showResults(resultsShown)
        showBoxActions()
        showHandles()
    }

    /**
     * A box tapped while joining: joined onto the end of the box the panel shows, as one box
     * ([joinedWith]), which the panel then shows, with the word looked up in it again, so its
     * sentence can go on into the box joined; translated if either was. Boxes stay joined until
     * the screen is read again.
     */
    private fun joinBlock(block: TextBlock) {
        val shown = overlay.selected?.takeIf { it === shownBlock }
        if (shown == null || shown === block) return showBlock(block, null)
        val word = lookedUp?.first?.takeIf { textView.text.toString() == shown.text }
        val joined = shown.joinedWith(block)
        translatedBoxes.madeFrom(joined.text, listOf(shown.text, block.text))
        overlay.join(shown, block, joined)
        editedAll = null
        showBlock(joined, word)
        refreshMarks()
    }

    /**
     * A box held: its translation drawn over it, or its text again ([TranslatedBoxes]), the other
     * way from the rest of the screen; translated by LFM2 where it can, else by the services.
     * Translated, the panel shows its translation too, if it's the panel's box. Tried again if no
     * service could translate it before.
     */
    private fun holdBlock(block: TextBlock) {
        translatedBoxes.hold(block.text)
        untranslated -= block.text
        screenTranslationTold = false
        refreshScreenTranslation()
        if (block === shownBlock) showBoxTranslation()
        updateBadge()
    }

    /**
     * The panel's text as a field to correct it in (OCR read a character wrong, or the text has
     * a typo), the cursor after the looked-up word, the keyboard up: a tap puts the cursor there,
     * looking nothing up. The pencil becomes a tick, which puts it in the box ([applyEdit]), as Back
     * and the round button do; there's no cancelling. The panel goes to the top, above the
     * keyboard, with only the text, the round button and the tick while it's corrected.
     */
    private fun startEdit() {
        if (!hasText || editing) return
        setJoining(false)
        editing = true
        val text = textView.text.toString()
        editor.setText(text)
        editor.setSelection(lookedUp?.second?.takeIf { it <= text.length } ?: text.length)
        hiddenForEdit = listOf(textView, translation.view, resultsScroll, resultsWebFrame).filter { it.visibility == View.VISIBLE }
        hiddenForEdit.forEach { it.visibility = View.GONE }
        editor.visibility = View.VISIBLE
        buttons.visibility = View.VISIBLE
        showAlternatives()
        showHandles()
        placeSheet()
        positionPanel()
        editor.requestFocus()
        editor.post { getSystemService(InputMethodManager::class.java).showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT) }
    }

    /**
     * While an OCR box's text is corrected: what OCR thought each character beside the cursor
     * might be instead ([TextLook.alternatives]), the character and then those, each a tap putting it
     * in the character's place (未 for 末), and what OCR read, to put it back. Only while the text
     * is as long as it was read, so its characters are still where OCR read them.
     */
    private fun showAlternatives() {
        alternatives.removeAllViews()
        val block = shownBlock ?: return
        val look = block.look ?: return
        val text = editor.text
        if (!editing || text.length != block.text.length) return
        val cursor = editor.selectionStart.coerceIn(0, text.length)
        for (i in listOf(cursor - 1, cursor).filter { it in text.indices }) {
            // What OCR read too, so a character put in its place can be put back
            val others = (listOf(block.text[i].toString()) + look.alternatives.getOrNull(block.textOffset + i).orEmpty()).filter { it != text[i].toString() }.distinct()
            if (look.alternatives.getOrNull(block.textOffset + i).isNullOrEmpty()) continue
            if (others.isEmpty()) continue
            alternatives.addView(TextView(this).apply {
                this.text = getString(R.string.alternatives_of, text[i].toString())
                textSize = 15f
                setTextColor(themeColor(android.R.attr.textColorSecondary))
                setPadding((8 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            })
            for (other in others) alternatives.addView(chip(other, getString(R.string.alternative_put, other, text[i].toString())) {
                editor.text.replace(i, i + 1, other)
                editor.setSelection((i + other.length).coerceAtMost(editor.text.length))
                showAlternatives()
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
        }
    }

    /** Out of correcting the text, as it was before */
    private fun endEdit() {
        if (!editing) return
        editing = false
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(editor.windowToken, 0)
        editor.clearFocus()
        editor.visibility = View.GONE
        buttons.visibility = View.GONE
        hiddenForEdit.forEach { it.visibility = View.VISIBLE }
        hiddenForEdit = emptyList()
        showHandles()
        positionPanel()
        placeSheet()
    }

    /**
     * The text as corrected: the box's, as one with it ([editedTo]), which the panel then shows,
     * with the word looked up again where it is now. All boxes' text is only corrected for
     * translating and sharing it; the boxes stay as they are.
     */
    private fun applyEdit() {
        val text = editor.text.toString()
        val before = textView.text.toString()
        endEdit()
        if (text.isBlank() || text == before) return
        val block = shownBlock ?: return showAllEdited(text)
        showCorrected(block, block.editedTo(text))
    }

    /** [new] in [old]'s place, in the panel, with the word looked up in [old] looked up again where it is in it */
    private fun showCorrected(old: TextBlock, new: TextBlock) {
        val word = lookedUp?.first?.takeIf { textView.text.toString() == old.text }
        translatedBoxes.madeFrom(new.text, listOf(old.text))
        overlay.replace(old, new)
        editedAll = null
        showBlock(new, word?.let { TextEdit.of(old.text, new.text).offset(it) }?.takeIf { it < new.text.length })
        refreshMarks()
    }

    private fun showAllEdited(text: String?) {
        editedAll = text
        showAll()
    }

    /**
     * A replayed screen's boxes corrected by hand when it was saved: corrected again, where one
     * is shown as it was read then (its text, the app's or OCR's, where it was).
     */
    private fun correctAsSaved() {
        val saved = CaptureStore.replay?.savedBlocks.orEmpty().filter { it.original != null }
        for (corrected in saved) {
            val read = corrected.original!!
            val block = overlay.blocks.firstOrNull { !it.byHand() && it.text == read.text && it.ocr == read.ocr && Rect.intersects(it.bounds, read.bounds) } ?: continue
            overlay.replace(block, block.editedTo(corrected.text))
        }
    }

    /** The boxes read with the screen, as fixed by hand ([fixes]) */
    private fun showFixed() {
        overlay.showBlocks(fixes.applied(readBlocks))
        translateInBackground()
        editedAll = null
        refreshMarks()
        if (comparing) showComparison()
    }

    /**
     * What the Share menu offers: the looked-up word, its sentence, the panel's text (a box or
     * all), the selection; and which it starts with (the selection, else as set, [ShareMenu.start]).
     */
    private fun shareScopes(): Pair<List<ShareMenu.Scope>, Int> {
        val text = textView.text.toString()
        val word = (lookedUp ?: steppedTo)?.takeIf { it.second <= text.length }
        val selection = selectedText()
        val sentence = word?.let { (s, e) -> YomitanNoteData.sentence(text, s, e, sentenceParsing()).let { (a, b) -> text.substring(a, b).trim() } }.orEmpty()
        val scopes = listOf(
            ShareMenu.Scope(getString(R.string.scope_word), word?.let { text.substring(it.first, it.second) }.orEmpty()),
            ShareMenu.Scope(getString(R.string.scope_sentence), sentence),
            ShareMenu.Scope(getString(panelSource), text.trim()),
            ShareMenu.Scope(getString(R.string.scope_selection), selection),
            // As the panel shows it, else translated once chosen
            ShareMenu.Scope(getString(R.string.scope_translation), translation.shown.orEmpty()) { translation.translation(it) },
        )
        val start = when (ShareMenu.start(this)) {
            ShareMenu.Start.WORD -> 0
            ShareMenu.Start.SENTENCE -> 1
            ShareMenu.Start.BOX -> 2
            ShareMenu.Start.TRANSLATION -> 4
        }
        val chosen = when {
            selection.isNotEmpty() -> 3
            // No word, and so no sentence of it
            start < 2 && scopes[start].text.isEmpty() -> 2
            else -> start
        }
        return scopes to chosen
    }

    private fun showShareMenu() {
        val (scopes, chosen) = shareScopes()
        ShareMenu.show(this, scopes, chosen, restart = ::showShareMenu)
    }

    /** [avoid]: the box the text is from, which the panel keeps off even when it was dragged somewhere for the app */
    private fun setPanelText(text: CharSequence, isText: Boolean, keepResults: Boolean = false) {
        if (editing) endEdit()
        hasText = isText
        lookup.cancel()
        shownBlock = null
        lookedUp = null
        shownFound = null
        steppedTo = null
        picked = null
        // The lookup a slide waited for is cancelled
        slide = null
        slideWanted = null
        slideLooking = false
        slideCounts = false
        panelSource = R.string.scope_box
        overlay.highlight = null
        overlay.handles = false
        textView.removeCallbacks(lookingUp)
        textView.removeCallbacks(lookUpSelection)
        tapped = null
        allShown = false
        sheetMax = false
        if (!keepResults) showResults(null)
        // Kanji need the size, words in letters more room for the sentence
        textView.textSize = if (!isText) 16f else if (ActiveLanguage.current.spaced) 18f else 22f
        // The stats aren't selectable, so a tap on them reaches the panel, which closes them.
        textView.setTextIsSelectable(isText)
        textView.text = text
        textView.boxEnds = emptyList()
        // The tabs as the next results have them
        if (!keepResults) resultTabs = emptyList()
        // Those of the word before stay until the next one is known, so the sheet doesn't jump
        if (!keepResults) misread.removeAllViews()
        sheetFullBeforeAll?.let { sheetFull = it }
        sheetFullBeforeAll = null
        // A box's text closes the stats
        if (isText) statsShown = false
        showBoxActions()
        markPanel()
        // After the word tapped is looked up, which is posted next: its lookup needn't wait for these
        textView.post { textView.post { panelReadings() } }
        refreshTranslation()
        showPanelOrBadge()
        scroll.scrollTo(0, 0)
        positionPanel()
    }

    /**
     * Outside every box: the sheet closed, or the stats; with neither open, the overlay, if it's
     * well away from the text, as a tap just beside a word was meant for the word. While images are
     * still being scanned there may be text there yet, so it's remembered until they are.
     */
    private fun onEmptyTap(x: Int, y: Int) {
        // Another line of the video's: the app sends it, and it takes this one's place
        if (shownMoment?.tapped(this, x, y) == true) return
        when {
            scanning -> {
                pendingTap = x to y
                pendingClose = !hasText && !statsShown
                if (!hasText && statsShown) closeStats()
            }
            hasText -> leaveBox()
            statsShown -> closeStats()
            overlay.awayFromText(x, y) -> return overlay.ifOnlyTap(::finish)
        }
        // Tapped as if the app were there: it says it isn't
        frame.pulse()
    }

    /** A finger held well away from the text: the whole screen translated, or in Japanese again */
    private fun holdScreen() {
        if (joining) return
        if (overlay.blocks.any { it.hasText() }) toggleScreenTranslation()
        else Toast.makeText(this, getString(if (scanning) R.string.hint_none_scanning else R.string.hint_none, languageName()), Toast.LENGTH_SHORT).show()
    }

    /** Whether the app below can be read again: not a saved screen's or a picture's, and only with the accessibility service */
    private fun canCaptureAgain() = !CaptureStore.notLive && YomitoriAccessibilityService.instance != null

    /**
     * The screen read again as the app shows it now, on the round button: the overlay closes and
     * opens again on it, as after a scroll ([YomitoriAccessibilityService.captureAgainAndShow]).
     */
    private fun captureAgain() {
        val service = YomitoriAccessibilityService.instance ?: return
        keepTranslating = screenTranslating
        keepSlowly = screenSlowly
        keepHeld = translatedBoxes.heldTexts.toSet()
        service.captureAgainAndShow()
        finish()
    }

    /**
     * Two fingers dragged over the screen: the overlay closes, the accessibility service scrolls
     * the app below as one finger would, and opens the overlay again on the screen as it is then.
     * A saved screen has no app below. False if the overlay stays.
     */
    private fun scrollApp(scroll: AppScroll): Boolean {
        val service = YomitoriAccessibilityService.instance
        when {
            CaptureStore.replay != null -> Toast.makeText(this, R.string.scroll_saved_screen, Toast.LENGTH_SHORT).show()
            CaptureStore.moment != null -> return false
            CaptureStore.picture -> Toast.makeText(this, R.string.scroll_picture, Toast.LENGTH_SHORT).show()
            service == null -> Toast.makeText(this, R.string.scroll_needs_service, Toast.LENGTH_LONG).show()
            else -> {
                // The screen scrolled to is translated too
                keepTranslating = screenTranslating
                keepSlowly = screenSlowly
                keepHeld = translatedBoxes.heldTexts.toSet()
                service.scrollAndShow(scroll)
                finish()
                return true
            }
        }
        return false
    }

    /**
     * The screen frozen (or the picture), with the picture's bigger copy to zoom into, dimmed if
     * that's on, and its boxes as the setting says
     */
    private fun showScreen() {
        val prefs = profilePreferences(PREFS)
        overlay.dim = if (prefs.getBoolean(KEY_DIM, false)) OverlayView.DIM else 0
        overlay.boxStyle = OverlayView.BoxStyle.of(prefs.getString(KEY_BOXES, null))
        overlay.underline = ScannerSettings(this).underline
        overlay.frozen = frozenScreen()
        overlay.detail = CaptureStore.pictureDetail.takeIf { overlay.frozen != null }
    }

    /**
     * The screenshot taken when Yomitori was triggered, to show while the overlay is open (unless
     * that's turned off). Not one of a different screen size (the phone turned since), nor a black
     * one: apps that forbid screenshots give that, and there the live screen is better.
     */
    private fun frozenScreen(): Bitmap? {
        // A saved screen or a picture is always shown: there's no app below
        if (!CaptureStore.notLive && !profilePreferences(PREFS).getBoolean(KEY_FREEZE, true)) return null
        val picture = CaptureStore.screenshot ?: return null
        val screen = windowManager.currentWindowMetrics.bounds
        if (picture.width != screen.width() || picture.height != screen.height()) return null
        return picture.takeUnless { ScreenOcr.isBlack(it) }
    }

    /**
     * Reads the screenshot in the background as soon as the overlay opens, on its own thread so
     * lookups don't wait. Japanese lines from images are added as dashed boxes when it's done, and
     * the app's boxes OCR doesn't find on screen go (see [ScreenOcr.scan]): only for the
     * accessibility service, whose views say where their characters are if they draw them (the
     * assistant's never do), and not for a saved screen shown as it was saved. [find]: whether
     * to find out first which language a picture is in ([languagesHere]).
     */
    private fun startScan(keepFixes: Boolean = false, find: Boolean = true) {
        scanning = false
        pendingTap = null
        pendingClose = false
        if (!keepFixes) {
            pendingSave = false
            pendingShare = false
        }
        comparing = false
        showComparison()
        // The app's boxes at once, OCR's as they come
        translateInBackground()
        val generation = ++captureGeneration
        editedAll = null
        // As read, without the app's text with OCR only; with what was fixed by hand when it was saved, if it was
        val ocrOnly = ocrOnly()
        readBlocks = if (ocrOnly) emptyList() else overlay.blocks
        if (!keepFixes) fixes = CaptureStore.replay?.let { BoxFixes.fromSaved(it.savedBlocks, it.savedRemoved) } ?: BoxFixes()
        if (!fixes.isEmpty() || ocrOnly) overlay.showBlocks(fixes.applied(readBlocks))
        val screenshot = CaptureStore.screenshot ?: return run {
            overlay.sweep = null
            correctAsSaved()
            keepRecent()
        }
        scanning = true
        val appText = readBlocks
        val ignored = CaptureStore.ignored
        val check = !ocrOnly && CaptureStore.via == CaptureStore.VIA_ACCESSIBILITY && CaptureStore.replay?.reread != false
        // Read already, before OCR only was switched
        val read = ocrRead?.takeIf { ocrReadOf === screenshot }
        // Read meanwhile: a light sweeping over the pictures, then the lines found glowing
        overlay.sweep = if (read == null) sweepAreas(screenshot) else null
        val onFound = { lines: List<Rect> ->
            runOnUiThread {
                if (generation == captureGeneration && !isDestroyed && scanning) {
                    // Not the app's own text, which has its boxes already
                    overlay.found = lines.filter { line ->
                        ignored.none { it.contains(line.centerX(), line.centerY()) } &&
                            appText.none { !it.ocr && it.bounds.contains(line.centerX(), line.centerY()) }
                    }
                }
            }
        }
        // What reads the script, if it was left out of the setup
        if (PaddleScreenOcr.isMissing(this, ActiveLanguage.current)) {
            Downloads.startReading(this)
            say(getString(R.string.ocr_missing, languageName()))
        }
        val languages = if (find && read == null) languagesHere() else null
        val usual = ActiveLanguage.current
        scanner.execute {
            val started = SystemClock.elapsedRealtime()
            val language = languages?.let { runCatching { PaddleScreenOcr.language(this, screenshot, it, usual, onFound) }.onFailure { e -> Log.e(TAG, "OCR failed", e) }.getOrNull() }
            if (language != null && language != usual) {
                runOnUiThread {
                    if (generation != captureGeneration || isDestroyed) return@runOnUiThread
                    val tap = pendingTap
                    val close = pendingClose
                    val id = Profiles(this).forLanguage(language.code, CaptureStore.sourcePackage)
                    // Something is looked up already in the language it was opened in, or it's to be saved as soon as it's read: read in that one
                    if (id == null || hasText || pendingSave || pendingShare || CaptureStore.profile != null || !readAs(id, tap)) {
                        startScan(keepFixes = true, find = false)
                        pendingTap = tap
                        pendingClose = close
                    }
                }
                return@execute
            }
            val scan = runCatching { ScreenOcr.scan(this, screenshot, appText, ignored, check, read, onFound) }.onFailure { Log.e(TAG, "OCR failed", it) }
                .getOrDefault(ScreenOcr.Scan(appText, emptyList()))
            val took = SystemClock.elapsedRealtime() - started
            Log.d(TAG, "OCR took $took ms: ${scan.newLines.size} new lines, ${scan.appText.size} app boxes of ${appText.size} (left out: not on screen; more: split into paragraphs)")
            runOnUiThread {
                if (generation != captureGeneration || isDestroyed) return@runOnUiThread
                if (read == null && scan.lines != null) {
                    ocrRead = scan.lines
                    ocrReadOf = screenshot
                    ocrMillis = took
                }
                val read = scan.newLines.map { it.text }
                scanDone(scan, languageFound = languages != null)
                // Its small kana read big (つて) put right, before most taps; a box shown already stays as it is
                if (read.isNotEmpty()) lookup.smallKana(read) { fixed ->
                    if (generation == captureGeneration && !isDestroyed && fixed != read) smallKanaFixed(scan.newLines.map { it.text }.zip(fixed).filter { (was, now) -> was != now }.toMap())
                }
            }
        }
    }

    /** Where OCR's sweep goes while it reads ([OverlayView.sweep]): over the pictures the app said it shows, else all of the screen */
    private fun sweepAreas(screenshot: Bitmap): List<Rect> =
        CaptureStore.source.pictures.map { Rect(it.left, it.top, it.right, it.bottom) }
            .filter { it.width() >= MIN_SWEEP_DP * dp && it.height() >= MIN_SWEEP_DP * dp }
            .ifEmpty { listOf(Rect(0, 0, screenshot.width, screenshot.height)) }

    /** OCR's boxes with the texts in [fixed] (as read, to as they should be, as long) */
    private fun smallKanaFixed(fixed: Map<String, String>) {
        readBlocks = readBlocks.map { block -> fixed[block.text]?.takeIf { block.ocr && block !== shownBlock }?.let { block.copy(text = it) } ?: block }
        overlay.showBlocks(fixes.applied(readBlocks))
        refreshMarks()
        keepRecent()
    }

    /** [languageFound]: whether the pictures have said already which language they're in ([languagesHere]) */
    private fun scanDone(scan: ScreenOcr.Scan, languageFound: Boolean) {
        scanning = false
        overlay.sweep = null
        val changed = scan.newLines.isNotEmpty() || scan.appText != readBlocks
        readBlocks = scan.appText + scan.newLines
        overlay.showBlocks(fixes.applied(readBlocks))
        correctAsSaved()
        if (changed) editedAll = null
        if (changed) refreshMarks()
        if (pendingSave) {
            pendingSave = false
            saveNow()
        }
        if (pendingShare) {
            pendingShare = false
            shareNow()
        }
        keepRecent()
        if (comparing) showComparison()
        val tap = pendingTap
        pendingTap = null
        val close = pendingClose
        pendingClose = false
        if (scan.newLines.isNotEmpty() && !languageFound && languageRead(tap)) return
        val hit = tap?.let { (x, y) -> overlay.blockAt(x, y) }?.takeIf { it.ocr }
        when {
            hit != null -> showBlock(hit, tap.first, tap.second) // tapped an image while it was being read
            !hasText -> {
                showHint() // new count, no more "looking"
                if (close && !statsShown && tap != null && overlay.awayFromText(tap.first, tap.second)) overlay.ifOnlyTap(::finish)
            }
        }
    }

    /**
     * Saves the screen as captured (Yomitori's Saved screens), once OCR has read it all. Tapped
     * again once it's saved (or while it waits for OCR), the saved screen is removed again, as
     * Undo does.
     */
    private fun saveScreen() {
        when {
            savedFile != null -> unsave()
            pendingSave -> pendingSave = false
            scanning -> {
                pendingSave = true
                Toast.makeText(this, R.string.save_screen_waiting, Toast.LENGTH_SHORT).show()
            }
            else -> saveNow()
        }
        showTray()
    }

    /**
     * The screen sent to an app from the share sheet, as the file Save would save (as Saved
     * screens exports one), once OCR has read it all; not kept among the saved screens. Saved
     * already, the saved file.
     */
    private fun shareScreen() {
        val saved = savedFile
        when {
            saved != null -> send { app -> FileTransfer.sendFile(app, saved.name).also { saved.copyTo(it, overwrite = true) } }
            scanning -> {
                pendingShare = true
                Toast.makeText(this, R.string.share_screen_waiting, Toast.LENGTH_SHORT).show()
            }
            else -> shareNow()
        }
    }

    private fun shareNow() {
        val snapshot = snapshot()
        send { app -> SavedScreens(app).write(snapshot) { name -> FileTransfer.sendFile(app, name) } }
    }

    /** The file [write] writes (in the background) sent to an app, if the screen is still shown */
    private fun send(write: (Context) -> File) {
        val app = applicationContext
        val screen = screenNumber
        saver.execute {
            val sent = runCatching { write(app) }.onFailure { Log.e(TAG, "Sending the screen failed", it) }
            runOnUiThread {
                sent.fold(
                    { if (screen == screenNumber && !isDestroyed) FileTransfer.send(this, it) },
                    { error -> Toast.makeText(app, app.getString(R.string.save_screen_send_failed, error.message ?: error.javaClass.simpleName), Toast.LENGTH_SHORT).show() },
                )
            }
        }
    }

    /**
     * The screen Save saved removed from the saved screens again. A picture isn't then saved by
     * itself either (savePicture), as it was before Save.
     */
    private fun unsave() {
        val file = savedFile ?: return
        savedFile = null
        undoBar.removeCallbacks(hideUndo)
        undoBar.visibility = View.GONE
        savedPicture?.takeIf { it.file == file }?.picture?.get()?.let { savedPicture = SavedPicture(it, null) }
        saver.execute { SavedScreens(applicationContext).delete(listOf(file)) }
        Toast.makeText(this, R.string.save_screen_removed, Toast.LENGTH_SHORT).show()
        if (!hasText) showTray()
    }

    /** A bar at the bottom for a few seconds after Save, with Undo ([unsave]) */
    private fun buildUndoBar(): LinearLayout {
        undoText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
        }
        val undo = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.undo)
            setTextColor(UNDO_COLOR)
            setOnClickListener { unsave() }
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val pad = (16 * dp).toInt()
            setPadding(pad, (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(0xF0303036.toInt())
                cornerRadius = 8 * dp
            }
            elevation = 12 * dp
            isClickable = true
            addView(undoText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(undo)
            visibility = View.GONE
        }
    }

    private fun showUndo(message: String) {
        undoText.text = message
        val margin = (12 * dp).toInt()
        val atTop = badgeBelow()
        val width = if (isTablet) (UNDO_TABLET_DP * dp).toInt() else MATCH_PARENT
        // The same on both sides, as a different margin would push it out of the middle and off the screen
        val side = maxOf(systemBars.left, systemBars.right) + margin
        undoBar.layoutParams = FrameLayout.LayoutParams(width, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or if (atTop) Gravity.TOP else Gravity.BOTTOM).apply {
            if (atTop) setMargins(side, systemBars.top + margin, side, 0)
            else setMargins(side, 0, side, systemBars.bottom + margin)
        }
        undoBar.visibility = View.VISIBLE
        undoBar.removeCallbacks(hideUndo)
        undoBar.postDelayed(hideUndo, UNDO_MS)
    }

    /** Whether the screen is read with OCR only, leaving the app's own text out: as chosen for it, else as set for the app */
    private fun ocrOnly(): Boolean =
        CaptureStore.screenshot != null && (ocrOnlyHere ?: (sourceApp()?.let { it in ocrOnlyApps() } ?: false))

    /** The apps whose screens are read with OCR only */
    private fun ocrOnlyApps(): Set<String> = getSharedPreferences(PREFS, MODE_PRIVATE).getStringSet(KEY_OCR_ONLY_APPS, null).orEmpty()

    /**
     * OCR only, on the round button: this screen read with OCR only, or with the app's text again,
     * at once (what OCR read is read again without it, [rescan]), and the app's screens from then on.
     */
    private fun toggleOcrOnly() {
        val on = !ocrOnly()
        ocrOnlyHere = on
        sourceApp()?.let { app ->
            val apps = ocrOnlyApps().toMutableSet()
            if (on) apps += app else apps -= app
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putStringSet(KEY_OCR_ONLY_APPS, apps).apply()
        }
        rescan()
    }

    /**
     * OCR only held: this screen read with OCR only, or with the app's text too, at once
     * ([rescan]), and whether the app's screens always are, each on its own.
     */
    private fun showOcrOnlyMenu() {
        val app = sourceApp()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, (8 * dp).toInt(), pad, 0)
        }
        val here = CheckBox(this).apply {
            setText(R.string.ocr_only_here)
            isChecked = ocrOnly()
        }
        content.addView(here)
        val always = app?.let {
            CheckBox(this).apply {
                text = getString(R.string.ocr_only_app, CaptureStore.replay?.saved?.appLabel ?: appLabel(it))
                isChecked = it in ocrOnlyApps()
            }
        }
        always?.let(content::addView)
        content.addView(TextView(this).apply {
            setText(R.string.ocr_only_note)
            setPadding(0, (8 * dp).toInt(), 0, 0)
        })
        here.setOnCheckedChangeListener { _, on ->
            ocrOnlyHere = on
            rescan()
        }
        always?.setOnCheckedChangeListener { _, on ->
            val apps = ocrOnlyApps().toMutableSet()
            if (on) apps += app else apps -= app
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putStringSet(KEY_OCR_ONLY_APPS, apps).apply()
            if (here.isChecked != on) here.isChecked = on else rescan()
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.ocr_only)
            .setView(content)
            .setPositiveButton(R.string.done, null)
            .show()
    }

    /**
     * The screen read again, after OCR only was switched: from the boxes as captured, the app's
     * left out with OCR only, and what OCR read, which isn't read again. Boxes hidden and areas
     * read stay; joined and corrected ones are as captured again.
     */
    private fun rescan() {
        if (editing) endEdit()
        overlay.blocks = CaptureStore.blocks
        startScan(keepFixes = true)
        refreshMarks()
        showHint()
    }

    private fun saveNow() {
        val snapshot = snapshot()
        val app = applicationContext
        val screen = screenNumber
        val picture = CaptureStore.screenshot?.takeIf { CaptureStore.picture }
        // Not saved by itself as well (savePicture)
        if (picture != null && savedPicture?.picture?.get() !== picture) savedPicture = SavedPicture(picture, null)
        saver.execute {
            // A picture saved already (by itself, or with Save before): saved again in its place
            val previous = picture?.let { p -> savedPicture?.takeIf { it.picture.get() === p }?.file }
            val saved = runCatching {
                SavedScreens(app).save(snapshot).also { saved ->
                    if (picture == null) return@also
                    previous?.delete()
                    savedPicture = SavedPicture(picture, saved.file)
                }
            }.onFailure { Log.e(TAG, "Saving the screen failed", it) }
            runOnUiThread {
                saved.fold(
                    {
                        val message = app.resources.getQuantityString(R.plurals.save_screen_saved, it.boxes, it.boxes)
                        // Saved for a screen shown since: it stays saved, with nothing to undo here
                        if (screen != screenNumber || isDestroyed) return@runOnUiThread Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
                        savedFile = it.file
                        showUndo(message)
                        if (!hasText) showTray()
                    },
                    { error -> Toast.makeText(app, app.getString(R.string.save_screen_failed, error.message ?: error.javaClass.simpleName), Toast.LENGTH_SHORT).show() },
                )
            }
        }
    }

    /**
     * Keeps the screen among the recent ones, if that's on (Saved screens): once per capture, when
     * OCR is done, not a replayed one.
     */
    private fun keepRecent() {
        if (CaptureStore.picture) return savePicture()
        if (CaptureStore.notLive || lastKept === CaptureStore.blocks) return
        if (!getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(SavedScreens.KEEP_RECENT, false)) return
        lastKept = CaptureStore.blocks
        val snapshot = snapshot()
        val app = applicationContext
        saver.execute { runCatching { SavedScreens(app, recent = true).save(snapshot) }.onFailure { Log.w(TAG, "Keeping the screen failed", it) } }
    }

    /**
     * Saves a picture opened in Yomitori (picked, shared or photographed) among the saved screens, if
     * that's on: once, when OCR is done, if it found text. Save saves it again in its place.
     */
    private fun savePicture() {
        val picture = CaptureStore.screenshot ?: return
        if (savedPicture?.picture?.get() === picture || overlay.blocks.isEmpty()) return
        if (!getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(SavedScreens.SAVE_PICTURES, true)) return
        savedPicture = SavedPicture(picture, null)
        val snapshot = snapshot()
        val app = applicationContext
        saver.execute {
            runCatching { SavedScreens(app).save(snapshot) }
                .onSuccess { saved -> if (savedPicture?.picture?.get() === picture) savedPicture = SavedPicture(picture, saved.file) }
                .onFailure { Log.w(TAG, "Saving the picture failed", it) }
        }
    }

    /** The screen as captured, with the boxes OCR found so far, to save */
    private fun snapshot(): Snapshot {
        val screen = windowManager.currentWindowMetrics.bounds
        val picture = CaptureStore.screenshot
        return Snapshot(
            // As captured, not as joined by hand
            blocks = overlay.blocks.flatMap { it.captured() },
            screenshot = picture,
            width = picture?.width ?: screen.width(),
            height = picture?.height ?: screen.height(),
            source = CaptureStore.source,
            ignored = CaptureStore.ignored,
            sourcePackage = CaptureStore.sourcePackage,
            appLabel = CaptureStore.pictureLabel ?: CaptureStore.sourcePackage?.let(::appLabel),
            assistUrl = CaptureStore.assistUrl,
            via = CaptureStore.via,
            ocrDone = !scanning,
            tree = CaptureStore.tree,
            // A photo's pixels take several megabytes saved losslessly, a screen's few
            lossy = CaptureStore.picture,
            removed = fixes.removed.toList(),
        )
    }

    /**
     * Translate, on the round button: every box's text translated and drawn over it, as Google
     * Lens does ([refreshScreenTranslation]), or the screen as it is again, whichever boxes were
     * held. Held ([slowly]), by LFM2, better and slower, also over the services' translations;
     * held again, the screen as it is. Boxes no service could translate are tried again.
     */
    private fun toggleScreenTranslation(slowly: Boolean = false) {
        if (slowly && !(screenTranslating && screenSlowly)) {
            Lfm2Translation.unavailable(this)?.let { return Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        }
        val on = if (slowly) !(screenTranslating && screenSlowly) else !screenTranslating
        // On, off or another way: no box held any more, and translated, it shows
        translatedBoxes.clear()
        screenTranslating = on
        if (on) screenSlowly = slowly
        // What was being translated isn't, LFM2's especially: it would keep the processor busy for a while
        screenGeneration++
        translatingTexts.clear()
        untranslated.clear()
        screenTranslationTold = false
        refreshScreenTranslation()
        showHint()
    }

    /**
     * Every box's text that's a sentence (not a label) translated by LFM2 in the background, one
     * after another, as the overlay opens and as OCR adds boxes, unless Firefox's models were picked ([TranslationSettings.lfm2]) or
     * LFM2 can't run here; [first]'s text (the box tapped) before the others waiting. Firefox's
     * models then give way to its translations ([Translations.cachedLfm2]), and those on the
     * screen are replaced as they come ([backgroundTranslated]).
     */
    private fun translateInBackground(first: String? = null) {
        if (!TranslationSettings(this).lfm2 || Lfm2Translation.unavailable(this) != null) return
        // Sentences, not labels: LFM2 translates a button's word worse than Firefox's models (保存: "Preservation")
        val texts = overlay.blocks.map { ScreenTranslation.source(it.text) }
            .filter { text -> ActiveLanguage.current.hasText(text) && (text.length >= BACKGROUND_MIN_LENGTH || text.any { it in SENTENCE_MARKS }) }.distinct()
        val start: Boolean
        synchronized(backgroundQueue) {
            for (text in texts) if (backgroundAsked.add(text)) backgroundQueue.addLast(text)
            first?.let(ScreenTranslation::source)?.takeIf { backgroundQueue.remove(it) }?.let(backgroundQueue::addFirst)
            start = !backgroundRunning && backgroundQueue.isNotEmpty()
            if (start) backgroundRunning = true
        }
        if (!start) return
        backgroundTranslator.execute {
            while (true) {
                val text = synchronized(backgroundQueue) { backgroundQueue.removeFirstOrNull().also { if (it == null) backgroundRunning = false } } ?: break
                if (isDestroyed) break
                val translated = runCatching { Translations(this).translate(text, listOf(TranslationService("lfm2"))) }
                    .onFailure { Log.w(TAG, "LFM2 couldn't translate a box in the background", it) }.getOrNull() ?: continue
                runOnUiThread { if (!isDestroyed) backgroundTranslated(text, translated.text) }
            }
        }
    }

    /**
     * LFM2's translation of a box's [text] back from the background: drawn over the boxes with
     * that text instead of Firefox's, if the screen shows theirs, and in the panel if it shows that box.
     */
    private fun backgroundTranslated(text: String, lfm2: String) {
        val boxes = overlay.blocks.map { it.text }.filter { ScreenTranslation.source(it) == text }
        var changed = false
        // Not instead of a service's, such as DeepL's
        for (box in boxes) if (screenTranslatedBy[box] == "firefox") {
            screenTranslations[box] = lfm2
            screenTranslatedBy[box] = "lfm2"
            changed = true
        }
        if (changed && translatedBoxes.any()) showScreenTranslations()
        translation.translatedByLfm2(text, lfm2)
        shownBlock?.takeIf { it.text in boxes && translatedOver(it) }?.let { showBoxTranslation() }
    }

    /**
     * While the screen is translated, or boxes are held for their translation ([TranslatedBoxes]):
     * those boxes' texts not translated yet sent to the translation services, in their order (a
     * few at a time), or to LFM2 (文A held, or boxes held where it can), each drawn over its box
     * as soon as it's back. Translations are kept while the overlay is open, for boxes read
     * again, joined, corrected or held again.
     */
    private fun refreshScreenTranslation() {
        translateBoxes()
        showTranslationPill()
    }

    /** While a translation shows over the screen, the way back at its top: "Translated · Show Japanese" */
    private fun showTranslationPill() {
        val shown = overlay.blocks.any { translatedOver(it) }
        translationPill.visibility = if (shown && !editing) View.VISIBLE else View.GONE
    }

    /** Every box's own text again, and whatever was being translated left */
    private fun showJapanese() {
        translatedBoxes.clear()
        screenGeneration++
        translatingTexts.clear()
        refreshScreenTranslation()
        if (hasText) showBoxActions() else showTray()
        updateBadge()
    }

    private fun translateBoxes() {
        if (!translatedBoxes.any()) {
            overlay.translations = null
            overlay.pending = emptySet()
            return
        }
        // LFM2 for the screen only when asked for (文A held), as it takes about a second a box;
        // for boxes held, a few, unless Firefox's models were picked
        val slowly = if (screenTranslating) screenSlowly else TranslationSettings(this).lfm2 && Lfm2Translation.unavailable(this) == null
        if (screenTranslationsSlowly != slowly) {
            screenGeneration++
            screenTranslations.clear()
            screenTranslatedBy.clear()
            translatingTexts.clear()
            screenTranslationsSlowly = slowly
        }
        val inPlace = TranslationSettings(this).services.filter { it.inPlace }
        val services = if (slowly) listOf(TranslationService("lfm2")) else inPlace.filter { it.type != "lfm2" }
        if (services.isEmpty()) {
            translatedBoxes.clear()
            overlay.translations = null
            Toast.makeText(this, if (inPlace.isEmpty()) R.string.translation_no_services else R.string.translation_lfm2_not_screen, Toast.LENGTH_LONG).show()
            return
        }
        readableScreen()
        showScreenTranslations()
        val all = overlay.blocks.map { it.text }.distinct()
        val texts = all.filter { translatedBoxes.shows(it) && it !in screenTranslations && it !in translatingTexts && it !in untranslated }
        // DeepL: several boxes in one request, with the screen's text around them, which it doesn't count
        val deepl = services.first().type == "deepl"
        val context = if (deepl) all.joinToString("\n") { ScreenTranslation.source(it) }.take(TRANSLATION_CONTEXT_MAX) else null
        val generation = screenGeneration
        for (chunk in texts.chunked(if (deepl) DEEPL_BOXES_AT_ONCE else 1)) {
            translatingTexts += chunk
            screenTranslator.execute {
                if (generation != screenGeneration) return@execute
                val sources = chunk.associateWith { ScreenTranslation.source(it) }
                val results = runCatching {
                    Translations(this).translateAll(sources.values.toList(), services, context = context, screen = !slowly) { downloading ->
                        runOnUiThread { tellOnce(downloading) }
                    }
                }
                runOnUiThread {
                    if (isDestroyed || generation != screenGeneration) return@runOnUiThread
                    for ((text, source) in sources) screenTranslated(text, results.fold({ it.getValue(source) }, { Result.failure(it) }))
                }
            }
        }
        showPending()
        if (texts.isNotEmpty()) updateBadge()
    }

    /** The translations back for the boxes that show theirs, over them */
    private fun showScreenTranslations() {
        val shown = screenTranslations.filterKeys(translatedBoxes::shows)
        if (overlay.translations != shown) overlay.translations = shown
    }

    /** Boxes held for their translation, blanked until it's back */
    private fun showPending() {
        overlay.pending = translatingTexts.filter { it in translatedBoxes.heldTexts && translatedBoxes.shows(it) }.toSet()
    }

    /** A box's text translated, or not by any service: drawn over the boxes with that text, or left as it is */
    private fun screenTranslated(text: String, result: Result<Translations.Translated>) {
        translatingTexts -= text
        result.fold(
            {
                screenTranslations[text] = it.text
                screenTranslatedBy[text] = it.service.type
            },
            { error ->
                Log.w(TAG, "Couldn't translate a box", error)
                untranslated += text
                tellOnce(getString(R.string.translate_screen_failed, error.message ?: error.javaClass.simpleName))
            },
        )
        if (translatedBoxes.any()) showScreenTranslations()
        showPending()
        showTranslationPill()
        if (shownBlock?.text == text) showBoxTranslation()
        updateBadge()
    }

    /** [message] as a toast, the first time this Translate has something to say */
    private fun tellOnce(message: String) {
        if (isDestroyed || screenTranslationTold) return
        screenTranslationTold = true
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /**
     * The frozen screen with pixels that can be read (Android's screenshot is a hardware bitmap),
     * for the colours of the app's text under its translation: copied once a screen, off the main
     * thread, before the translations it's for.
     */
    private fun readableScreen() {
        val frozen = overlay.frozen
        if (frozen === translationScreenOf) return
        translationScreenOf = frozen
        overlay.translationScreen = null
        if (frozen == null) return
        screenTranslator.execute {
            val copy = runCatching { if (frozen.config == Bitmap.Config.HARDWARE) frozen.copy(Bitmap.Config.ARGB_8888, false) else frozen }.getOrNull()
            runOnUiThread { if (!isDestroyed && overlay.frozen === frozen) overlay.translationScreen = copy }
        }
    }

    private fun toggleCompare() {
        comparing = !comparing
        // Its counts and the boxes' texts are in the stats
        if (comparing) statsShown = true
        showComparison()
        showHint()
    }

    /** A replayed screen's boxes and those saved with it, the app's and OCR's (null while OCR isn't done, or wasn't when it was saved) */
    private fun comparisons(): Pair<BoxComparison, BoxComparison?>? {
        val replay = CaptureStore.replay ?: return null
        // As read with the screen, not from areas by hand
        val now = overlay.blocks.flatMap { it.captured() }.filterNot { it.fromArea() }.map { it.screenBlock() }
        val saved = replay.savedBlocks.filterNot { it.fromArea() }.map { it.screenBlock() }
        val app = BoxComparison.of(saved.filterNot { it.ocr }, now.filterNot { it.ocr })
        val ocr = if (scanning || !replay.savedOcrDone) null else BoxComparison.of(saved.filter { it.ocr }, now.filter { it.ocr })
        return app to ocr
    }

    /** Outlines what differs from when the replayed screen was saved, while comparing */
    private fun showComparison() {
        val replay = CaptureStore.replay
        if (!comparing || replay == null) {
            overlay.gone = emptyList()
            overlay.flagged = emptyMap()
            return
        }
        // Made from the overlay's boxes, so its boxes lead back to them
        val shown = IdentityHashMap<ScreenBlock, TextBlock>()
        val now = overlay.blocks.flatMap { it.captured() }.filterNot { it.fromArea() }.map { block -> block.screenBlock().also { shown[it] = block } }
        // OCR's boxes once OCR is done, and was when the screen was saved (the app's and OCR's never match each other)
        val ocrDone = !scanning && replay.savedOcrDone
        val comparison = BoxComparison.of(replay.savedBlocks.filterNot { it.fromArea() }.map { it.screenBlock() }.filter { !it.ocr || ocrDone }, now.filter { !it.ocr || ocrDone })
        overlay.gone = comparison.gone.map { it.bounds.rect() }
        overlay.flagged = comparison.added.mapNotNull { shown[it] }.associateWith { OverlayView.ADDED } +
            comparison.changed.mapNotNull { (_, block) -> shown[block] }.associateWith { OverlayView.CHANGED }
    }

    /** What differs from when the replayed screen was saved, for the hint, while comparing */
    private fun comparisonText(): String? {
        if (!comparing) return null
        val (app, ocr) = comparisons() ?: return null
        val replay = CaptureStore.replay!!
        fun line(text: String) = text.replace('\n', ' ').let { if (it.length > 40) it.take(39) + "…" else it }
        fun describe(name: Int, comparison: BoxComparison) = buildList {
            add(getString(R.string.compare_counts, getString(name), comparison.same.size, comparison.changed.size, comparison.gone.size, comparison.added.size))
            comparison.changed.take(MAX_LISTED).forEach { (saved, now) -> add("~ ${line(saved.text)} → ${line(now.text)}") }
            comparison.gone.take(MAX_LISTED).forEach { add("− ${line(it.text)}") }
            comparison.added.take(MAX_LISTED).forEach { add("+ ${line(it.text)}") }
        }
        val ocrLines = when {
            ocr != null -> describe(R.string.compare_ocr, ocr)
            !replay.savedOcrDone -> listOf(getString(R.string.compare_ocr_unsaved))
            else -> listOf(getString(R.string.compare_ocr_pending))
        }
        return (listOf(getString(R.string.compare_legend)) + describe(R.string.compare_app, app) + ocrLines).joinToString("\n")
    }

    /**
     * What the user selected in the panel, for {popup-selection-text} and Share: empty while the
     * selection is the looked-up word, which a lookup selects itself (as in Yomitan, where it's
     * only what the user selected in the popup).
     */
    private fun selectedText(): String {
        val text = textView.text
        val start = minOf(textView.selectionStart, textView.selectionEnd)
        val end = maxOf(textView.selectionStart, textView.selectionEnd)
        val word = (lookedUp ?: steppedTo)?.takeIf { it.second <= text.length }
        return if (start >= 0 && start < end && (start to end) != word) text.subSequence(start, end).toString() else ""
    }

    private fun themeDrawable(attr: Int) = obtainStyledAttributes(intArrayOf(attr)).let { attrs ->
        try {
            attrs.getDrawable(0)
        } finally {
            attrs.recycle()
        }
    }

    private fun themeColor(attr: Int): Int {
        val attrs = obtainStyledAttributes(intArrayOf(attr))
        try {
            return attrs.getColor(0, Color.WHITE)
        } finally {
            attrs.recycle()
        }
    }

    companion object {
        /** How many characters on either side of the cursor are split into words to find the one it's in */
        private const val CURSOR_CONTEXT = 40

        private const val TAG = "YomitoriLookup"
        /** The name Hiroi gave it, which its settings exports have too */
        const val PREFS = "hiroi"

        /** Show the screen as it was when Yomitori was triggered, not the live one */
        const val KEY_FREEZE = "freeze_screen"

        /** Dim the screen behind the boxes, so they stand out */
        const val KEY_DIM = "dim_screen"

        /** How the boxes show on the screen ([OverlayView.BoxStyle]) */
        const val KEY_BOXES = "box_style"

        /** Pause the video or music playing while the overlay is open ([MediaPause]) */
        const val KEY_PAUSE_MEDIA = "pause_media"

        /** The apps whose screens OCR only reads, the app's own text left out */
        private const val KEY_OCR_ONLY_APPS = "ocr_only_apps"

        /** The round button's icons: their size, and how many to a row */
        private const val TRAY_ICON_DP = 48
        /** A box's text is translated by LFM2 in the background if it's this long, or has one of these */
        private const val BACKGROUND_MIN_LENGTH = 12
        private const val SENTENCE_MARKS = "。、！？!?…"

        /** How many of the round button's icons show at once, the rest as their row is scrolled */
        private const val TRAY_VISIBLE = 3

        /** The round button's icons that open a menu when they're held */
        private val WITH_OPTIONS = setOf(ScannerButton.FURIGANA, ScannerButton.BRACKETS, ScannerButton.MARKS, ScannerButton.OCR_ONLY)

        private const val TRAY_ICON_MIN_DP = 32

        /** How long Undo shows after Save, and its colour on the dark bar */
        private const val UNDO_MS = 5000L

        /** On a tablet: how wide the bar with Undo is, the sheet, the panel at the side, and how far that is from the edges */
        private const val UNDO_TABLET_DP = 480
        private const val TABLET_SHEET_DP = 640
        private const val ASIDE_DP = 420
        private const val ASIDE_GAP_DP = 16

        /** How wide a phone's screen has to be for a sheet at the side to leave as much free */
        private const val PHONE_ASIDE_DP = 700
        private const val UNDO_COLOR = 0xFFA9C4FF.toInt()

        /** How many boxes' texts Translate sends to the services at once */
        private const val SCREEN_TRANSLATIONS_AT_ONCE = 3

        /** How many boxes' texts go to DeepL in one request: the first are back soon, with few requests */
        private const val DEEPL_BOXES_AT_ONCE = 10

        /** At most this much of the text around what's translated goes to DeepL with it */
        private const val TRANSLATION_CONTEXT_MAX = 4000

        /** Translate was on when the app below was scrolled, so the overlay opening again translates the screen too */
        @Volatile
        private var keepTranslating = false

        /** And by LFM2 (文A held) */
        @Volatile
        private var keepSlowly = false
        /** The boxes held for their translation, or back to their text, then ([TranslatedBoxes]): held again on the screen read */
        @Volatile
        private var keepHeld: Set<String> = emptySet()

        /** Where the screen was tapped, while it's read again in another language ([readIn]) */
        private var keepTap: Pair<Int, Int>? = null

        /** So much of a screen's text says which language it's in */
        private const val GUESS_CHARACTERS = 4000

        /** So many letters say what language a screen is in; with fewer it's a picture OCR has yet to read */
        private const val SOME_TEXT = 40

        /** The overlay coming back over its app as it was left ([cameBack]) */
        private const val EXTRA_CAME_BACK = "de.niposch.yomitori.CAME_BACK"

        /**
         * The overlay switched away from while Keep open is on for its [app] ([KeepOpenSettings]),
         * [at] uptime millis, to come back when that app is in front again within [limitMillis]
         * ([YomitoriAccessibilityService]). [frozen]: it showed the screen as it was, so it comes back
         * as it was; else the app may have moved on, and its screen is read again, [translating] if
         * Translate was on ([slowly]: by LFM2), with the boxes [held] that were.
         *
         * [at] is onStop, which may come seconds after the overlay was switched away from, when its
         * app can be in front again: an app other than [app] in front since [shownUntil], the
         * overlay's last onResume, was switched to. [taskId] and [activity]: the overlay left.
         */
        class LeftOpen(
            val app: String, val at: Long, val limitMillis: Long?, val frozen: Boolean, val translating: Boolean, val slowly: Boolean, val held: Set<String>,
            val shownUntil: Long, val taskId: Int, val activity: WeakReference<Activity>,
        ) {
            fun expired(now: Long) = limitMillis != null && now - at > limitMillis
        }

        /** Set while the overlay is switched away from with Keep open on, until it shows again or closes */
        @Volatile
        var leftOpen: LeftOpen? = null
            private set

        /** [left] isn't waited for any longer */
        fun forget(left: LeftOpen) {
            if (leftOpen === left) leftOpen = null
        }

        /**
         * The overlay back over its app as it was left, frozen screen, box and results and all: its
         * task brought to the front. Opened as the assistant, that task is the assistant's, which an
         * intent from elsewhere doesn't go to: it would open a second overlay, on the screen anew.
         *
         * Not by [ActivityManager.AppTask.moveToFront]: that goes the way of a task picked in
         * Recents, which puts the home screen in front first, so the overlay came back over the
         * launcher with its app behind, and closing it showed the launcher. Nor as a move the user
         * made ([ActivityManager.MOVE_TASK_NO_USER_ACTION]): the app below isn't left, and a video
         * isn't sent to picture-in-picture.
         */
        fun cameBack(context: Context, left: LeftOpen) {
            leftOpen = null
            val activities = context.getSystemService(ActivityManager::class.java)
            val task = activities.appTasks.firstOrNull {
                try {
                    it.taskInfo?.taskId == left.taskId
                } catch (e: IllegalArgumentException) {
                    false // gone meanwhile
                }
            }
            if (task != null) {
                try {
                    return activities.moveTaskToFront(left.taskId, ActivityManager.MOVE_TASK_NO_USER_ACTION)
                } catch (e: SecurityException) {
                    return task.moveToFront() // without REORDER_TASKS
                }
            }
            context.startActivity(plainIntent(context).putExtra(EXTRA_CAME_BACK, true))
        }

        /**
         * The overlay [left] closed for the screen read again to open in another, as on Read again
         * ([captureAgain]): opened as the assistant, the new one wouldn't go to its task, and it
         * would stay behind
         */
        fun closeLeft(left: LeftOpen) {
            left.activity.get()?.takeUnless { it.isFinishing }?.finish()
        }

        /** The next screen the overlay opens on is translated as [left]'s was */
        fun translateNext(left: LeftOpen) {
            keepTranslating = left.translating
            keepSlowly = left.slowly
            keepHeld = left.held
        }

        /** A swipe sideways over the panel's text to the next word or the one before: at least this far (dp), within this long (ms) */
        private const val SWIPE_DP = 48
        private const val SWIPE_MS = 500

        /** The panel let go this far (dp) past the top or bottom edge goes away */
        /** Pictures smaller than this (dp) either way get no sweep while OCR reads */
        private const val MIN_SWEEP_DP = 48

        /** How far (dp) the sheet is dragged to pull it up or slide it down a step */
        private const val SHEET_STEP_DP = 48

        /** How fast (dp a second) it's flung a step, however far */
        private const val FLING_DP = 500

        /** The sheet's results' height, of the screen */
        private const val RESULTS_HEIGHT = 0.4f

        /** The height of all boxes' text with the results, of the screen */
        private const val ALL_HEIGHT = 0.58f

        /** A box's text takes this much of the screen at most; more over all of it, and while it's corrected */
        private const val TEXT_MOST = 0.2f
        private const val TEXT_MOST_LARGE = 0.32f

        /** "Looking up…" shows only for a lookup that takes longer */
        /** How long characters selected by hand stay the same before they're looked up */
        private const val SELECTED_MS = 300L
        private const val LOOKING_UP_MS = 400L

        /** How far up, of the screen's height, a finger can move the frozen screen while the sheet is open */
        private const val MAX_LIFT = 0.7f
        /** What a word OCR may have misread can be corrected to with a tap: this many at most ([showMisread]) */
        private const val MAX_MISREAD = 5
        /** Shown as a whole word there up to this many characters */
        private const val SHORT_WORD = 3

        /** How many boxes of each kind of difference the comparison lists by their text */
        private const val MAX_LISTED = 10

        /** The characters of a rule's name in the hint's line of marks, … included */

        /** The capture last kept among the recent screens, so it's kept once */
        @Volatile
        private var lastKept: Any? = null

        /** The picture saved last and its file (null while it's being saved), which saving it again replaces */
        private class SavedPicture(picture: Bitmap, val file: File?) {
            val picture = WeakReference(picture)
        }

        @Volatile
        private var savedPicture: SavedPicture? = null

        /** Whether the overlay is open showing the screen frozen as it was, which a new trigger keeps. */
        fun keepsFrozen(context: Context) = showing && CaptureStore.screenshot != null &&
            (CaptureStore.notLive || context.profilePreferences(PREFS).getBoolean(KEY_FREEZE, true))

        /** The overlay in front of everything, resumed: the assistant triggered again closes it ([closeInFront]) */
        private var inFront: WeakReference<LookupActivity>? = null

        /**
         * Closes the overlay if it's in front, as holding the round button does: the power button
         * held again leaves Yomitori. Left with Home (Keep open), it isn't, and comes back instead.
         */
        fun closeInFront(): Boolean {
            val shown = inFront?.get()?.takeUnless { it.isFinishing } ?: return false
            shown.finish()
            return true
        }

        /** True while the overlay is on screen; captures then skip Yomitori's own windows. */
        @Volatile
        var showing = false
            private set

        /**
         * Opens the overlay. Without telling the app below that the user is leaving it
         * (onUserLeaveHint), on which a video app shrinks its video to picture-in-picture. Without
         * an animation: the overlay is there at once on the same screen, where a tablet would slide
         * it up, and its glowing upper edge with it, like a second scan line.
         *
         * One left behind another app closes for it ([closeBehind]).
         */
        fun intent(context: Context): Intent {
            closeBehind(context)
            return plainIntent(context)
        }

        /** The overlay opened last */
        private var latest: WeakReference<LookupActivity>? = null

        /**
         * Closes an overlay that another app was opened over, for the next to open anew: brought to
         * the front again, Android would first show its picture of it as it was left, with the
         * lookup before, until the new one is drawn. Not one [context] was opened from, in its task.
         */
        private fun closeBehind(context: Context) {
            val left = latest?.get() ?: return
            if (showing || left.isFinishing || left.isDestroyed || (context as? Activity)?.taskId == left.taskId) return
            left.replaced = true
            left.finishAndRemoveTask()
        }

        private fun plainIntent(context: Context): Intent =
            Intent(context, LookupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_NO_ANIMATION)

        /** The overlay on a picture ([CaptureStore.showPicture]): OCR reads it, and with [translate] each box is translated over it */
        fun showPicture(context: Context, translate: Boolean) {
            keepTranslating = translate
            keepSlowly = false
            context.startActivity(intent(context))
        }
    }
}
