package de.niposch.yomitori.anki

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.niposch.yomitori.R
import de.niposch.yomitori.cardBackground
import de.niposch.yomitori.dp
import de.niposch.yomitori.keepColumn
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.marks.KnownWords
import de.niposch.yomitori.marks.MarkSettings
import de.niposch.yomitori.settings.ActiveProfile
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.settings.languageName
import de.niposch.yomitori.themeColorOf
import kotlin.concurrent.thread

/**
 * Sets cards up, a question a page: whether there's a deck already, which one, and how the cards
 * look, shown as they'll be. What AnkiDroid needs before that (to be there, its permission) comes
 * as a page only if it's missing, and coming back from the Play Store, AnkiDroid or Android's
 * settings goes on by itself. Back is always the page before.
 */
class ConnectAnkiActivity : Activity() {
    private enum class Page { START, DECK, LOOK }

    /** How new cards look: Yomitori's asking the word or the sentence, or as those in the deck */
    private enum class Look { WORD, SENTENCE, OWN }

    /** A deck there is, with how many notes it has */
    private class Deck(val name: String, val notes: Int)

    /** The note type the chosen deck's cards have */
    private class Own(val model: String, val fields: List<String>, val template: CardPreview.Template)

    private var page = Page.START
    /** The first page: how cards look, for someone who has them set up and wants others in the same deck */
    private val first get() = if (intent.getBooleanExtra(EXTRA_LOOK, false)) Page.LOOK else Page.START

    /** Whether they said they have a deck, so the decks are asked for before the look */
    private var hasDeck = false
    /** The deck chosen; null: a new one of Yomitori's */
    private var deck: String? = null
    private var look: Look? = null

    /** Android's question is up: coming back to the front changes nothing until its answer */
    private var asking = false
    private var askedAt = 0L
    /** Counts what's shown, so an answer from AnkiDroid for a page left meanwhile is dropped */
    private var shown = 0

    private lateinit var column: LinearLayout

    /** The settings profile of the screen it was opened from, and so the language the cards are for */
    private lateinit var profile: ActiveProfile.Use

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profile = ActiveProfile.use(savedInstanceState?.getInt(KEY_PROFILE) ?: activeProfile())
        actionBar?.setDisplayHomeAsUpEnabled(true)
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24f), dp(16f), dp(24f), dp(24f))
            keepColumn(560)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isVerticalScrollBarEnabled = false
            addView(column, MATCH_PARENT, WRAP_CONTENT)
        })
        page = first
        if (first == Page.LOOK) AnkiSettings(this).cardFormat.let {
            deck = it.deck
            look = when (YomitoriCards.kind(it)) {
                YomitoriCards.Kind.WORD -> Look.WORD
                YomitoriCards.Kind.SENTENCE -> Look.SENTENCE
                null -> Look.OWN
            }
        }
        savedInstanceState?.let {
            page = Page.valueOf(it.getString(KEY_PAGE)!!)
            hasDeck = it.getBoolean(KEY_HAS_DECK)
            deck = it.getString(KEY_DECK)
            look = it.getString(KEY_LOOK)?.let(Look::valueOf)
            asking = it.getBoolean(KEY_ASKING)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PAGE, page.name)
        outState.putBoolean(KEY_HAS_DECK, hasDeck)
        outState.putString(KEY_DECK, deck)
        outState.putString(KEY_LOOK, look?.name)
        outState.putBoolean(KEY_ASKING, asking)
        outState.putInt(KEY_PROFILE, profile.profile)
    }

    override fun onResume() {
        super.onResume()
        profile.resume()
        if (!asking) show(page)
    }

    override fun onStop() {
        // Hidden: settings read meanwhile aren't this screen's
        profile.release()
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) onConnected = null
        profile.release()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            page == first -> finish()
            page == Page.LOOK && hasDeck -> show(Page.DECK)
            else -> show(Page.START)
        }
    }

    /** The arrow at the top is Back */
    override fun onNavigateUp(): Boolean {
        @Suppress("DEPRECATION") onBackPressed()
        return true
    }

    /** [next], or what AnkiDroid needs before it */
    private fun show(next: Page) {
        page = next
        when {
            next == Page.START -> showStart()
            !AnkiDroidApi.appInstalled(this) -> need(R.string.connect_get_title, getString(R.string.connect_get_text), R.string.connect_get) { openStore() }
            // Its API can be turned off in its settings
            !AnkiDroidApi.installed(this) -> need(R.string.connect_api_title, getString(R.string.connect_api_text), R.string.connect_open_ankidroid) { openAnkiDroid() }
            !AnkiDroidApi.hasPermission(this) -> need(R.string.connect_allow_title, getString(R.string.connect_allow_text), R.string.connect_allow) {
                asking = true
                askedAt = SystemClock.elapsedRealtime()
                requestPermissions(arrayOf(AnkiDroidApi.PERMISSION), REQUEST_PERMISSION)
            }
            next == Page.DECK -> work({ anki ->
                anki.deckNames().map { Deck(it, anki.findNotes(AnkiBackend.deckQuery(it)).size) }
            }, ::showDecks)
            else -> work({ anki ->
                deck?.let { anki.modelIn(it) }?.let { Own(it, anki.modelFieldNames(it), anki.template(it)) }
            }, ::showLook)
        }
    }

    private fun showStart() {
        clear()
        title(R.string.connect_start_title)
        choice(getString(R.string.connect_new), getString(R.string.connect_new_about)) { goOn(false) }
        choice(getString(R.string.connect_have), getString(R.string.connect_have_about)) { goOn(true) }
    }

    private fun goOn(hasDeck: Boolean) {
        this.hasDeck = hasDeck
        deck = null
        look = null
        show(if (hasDeck) Page.DECK else Page.LOOK)
    }

    private fun showDecks(decks: List<Deck>) {
        clear()
        title(R.string.connect_deck_title)
        // Anki's own, which is always there, only if it's used
        val filled = decks.filter { it.notes > 0 || it.name != "Default" }
        // Someone who has decks, but not on this phone yet
        if (decks.none { it.notes > 0 }) {
            text(getString(R.string.connect_empty))
            button(R.string.connect_sync) { AnkiDroidApi.sync(this) }
        }
        val new = YomitoriCards.deck(languageName)
        for (deck in filled) choice(deck.name.replace("::", " › "), resources.getQuantityString(R.plurals.connect_notes, deck.notes, deck.notes)) { choose(deck.name) }
        if (filled.none { it.name.equals(new, ignoreCase = true) }) choice(getString(R.string.connect_new_deck), new) { choose(null) }
    }

    private fun choose(deck: String?) {
        this.deck = deck
        look = null
        show(Page.LOOK)
    }

    /** The cards as they'll be, with a word everyone knows; [own]: like those in the deck, if it has any */
    private fun showLook(own: Own?) {
        clear()
        title(R.string.connect_look_title)
        val looks = listOfNotNull(Look.OWN.takeIf { own != null }, Look.WORD, Look.SENTENCE)
        val now = look?.takeIf { it in looks }
            ?: if (own != null && YomitoriCards.worthKeeping(own.fields)) Look.OWN
            else if (YomitoriCards.kind(AnkiSettings(this).cardFormat) == YomitoriCards.Kind.SENTENCE) Look.SENTENCE else Look.WORD
        val pills = LinearLayout(this)
        val preview = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            // Only to be looked at: a deck's own links and scripts do nothing here
            settings.javaScriptEnabled = false
            settings.blockNetworkLoads = true
            isFocusable = false
            isVerticalScrollBarEnabled = false
        }
        val change = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.connect_fields_change)
            setOnClickListener { use(Look.OWN, own, change = true) }
        }
        val labels = looks.map { each ->
            TextView(this).apply {
                setText(when (each) { Look.OWN -> R.string.connect_look_own; Look.WORD -> R.string.connect_look_word; Look.SENTENCE -> R.string.connect_look_sentence })
                gravity = Gravity.CENTER
                textSize = 15f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                minHeight = dp(48f)
                setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            }
        }
        fun select(chosen: Look) {
            look = chosen
            for ((each, label) in looks.zip(labels)) {
                label.isSelected = each == chosen
                label.background = cardBackground(24f, if (each == chosen) R.color.brand_yellow else R.color.look_card)
                label.setTextColor(if (each == chosen) getColor(R.color.brand_ink) else themeColorOf(android.R.attr.textColorPrimary))
            }
            change.visibility = if (chosen == Look.OWN) View.VISIBLE else View.GONE
            preview.loadDataWithBaseURL(null, previewOf(chosen, own), "text/html", "utf-8", null)
        }
        for ((each, label) in looks.zip(labels)) {
            label.setOnClickListener { select(each) }
            pills.addView(label, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginEnd = if (each == looks.last()) 0 else dp(8f) })
        }
        column.addView(pills, spaced(16f))
        preview.minimumHeight = dp(280f)
        // A card on the page, whatever its own colours
        column.addView(FrameLayout(this).apply {
            fun rounded() = GradientDrawable().apply { cornerRadius = dp(20f).toFloat() }
            background = rounded()
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            // Over the card, which would cover its corners
            foreground = rounded().apply { setStroke(dp(2f), getColor(R.color.look_card)) }
            addView(preview, MATCH_PARENT, WRAP_CONTENT)
        }, spaced(16f))
        text(getString(R.string.connect_look_about), 14f)
        main(R.string.connect_use) { use(look!!, own, change = false) }
        column.addView(change, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        select(now)
    }

    private fun previewOf(look: Look, own: Own?): String {
        val sample = CardPreview.sample(language)
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        if (look == Look.OWN && own != null) {
            return CardPreview.page(own.template, CardPreview.fill(YomitoriCards.ownFields(AnkiSettings(this).cardFormat, own.model, own.fields), sample), night)
        }
        val kind = if (look == Look.SENTENCE) YomitoriCards.Kind.SENTENCE else YomitoriCards.Kind.WORD
        return CardPreview.page(YomitoriCards.TEMPLATE, CardPreview.fill(YomitoriCards.fields(language, kind), sample), night)
    }

    /** Makes what isn't there yet and points the settings at it; with [change], what fills the fields is looked at next */
    private fun use(look: Look, own: Own?, change: Boolean) {
        val settings = AnkiSettings(this)
        val into = deck ?: YomitoriCards.deck(languageName)
        work({ anki ->
            if (look == Look.OWN && own != null) YomitoriCards.useOwn(settings, into, own.model, own.fields)
            else YomitoriCards.setUp(anki, settings, if (look == Look.SENTENCE) YomitoriCards.Kind.SENTENCE else YomitoriCards.Kind.WORD, language, languageName, into)
            settings.backend = "ankidroid"
        }) { connected(settings, change) }
    }

    private fun connected(settings: AnkiSettings, change: Boolean) {
        Toast.makeText(applicationContext, getString(R.string.connect_done, settings.cardFormat.deck), Toast.LENGTH_LONG).show()
        // What the user knows from any deck, read right away
        val app = applicationContext
        thread(name = "yomitori-word-fields") {
            runCatching { MarkSettings(app).useEveryDeck(YomitoriCards.wordFields(AnkiDroidApi(app))) }.onFailure { Log.w(TAG, "Finding the words' fields failed", it) }
            KnownWords.sync(app)
        }
        val then = onConnected
        finish()
        then?.invoke(change)
    }

    /** Asks AnkiDroid, off the main thread, and shows what it says, or that it couldn't be asked */
    private fun <T> work(ask: (AnkiDroidApi) -> T, onDone: (T) -> Unit) {
        clear()
        column.addView(ProgressBar(this), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(64f) })
        val mine = shown
        val anki = AnkiDroidApi(this)
        thread(name = "yomitori-connect-anki") {
            val result = runCatching { ask(anki) }
            runOnUiThread { if (!isDestroyed && !isFinishing && mine == shown) result.fold(onDone, ::failed) }
        }
    }

    /** Nearly always an AnkiDroid never opened, which has no collection yet; opened, this tries again */
    private fun failed(error: Throwable) {
        Log.w(TAG, "Setting up AnkiDroid failed", error)
        need(R.string.connect_failed_title, getString(R.string.connect_failed_text, error.message ?: error.javaClass.simpleName), R.string.connect_open_ankidroid) { openAnkiDroid() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        asking = false
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) return show(page)
        // Said no just now: the page that asks is still there. Android didn't even ask: only its settings can allow it
        if (SystemClock.elapsedRealtime() - askedAt > NOT_ASKED_MS || shouldShowRequestPermissionRationale(AnkiDroidApi.PERMISSION)) return show(page)
        need(R.string.connect_denied_title, getString(R.string.connect_denied_text), R.string.open_app_info) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    // What the pages are made of

    private fun clear() {
        shown++
        column.removeAllViews()
        (column.parent as ScrollView).scrollTo(0, 0)
    }

    private fun spaced(top: Float) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun title(text: Int) = column.addView(TextView(this, null, 0, R.style.Yomitori_Text_Large).apply {
        setText(text)
        isAccessibilityHeading = true
    }, spaced(8f))

    private fun text(text: String, size: Float = 17f) = column.addView(TextView(this).apply {
        this.text = text
        textSize = size
    }, spaced(12f))

    private fun main(label: Int, onClick: () -> Unit) = column.addView(Button(this, null, 0, R.style.Yomitori_Button_Main).apply {
        setText(label)
        setOnClickListener { onClick() }
    }, spaced(20f))

    private fun button(label: Int, onClick: () -> Unit) = column.addView(Button(this).apply {
        setText(label)
        setOnClickListener { onClick() }
    }, spaced(12f))

    /** An answer to the page's question: a card to tap */
    private fun choice(title: String, about: String, onClick: () -> Unit) = column.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = cardBackground()
        setPadding(dp(20f), dp(16f), dp(20f), dp(16f))
        addView(TextView(context).apply {
            text = title
            textSize = 18f
            setTextColor(themeColorOf(android.R.attr.textColorPrimary))
        })
        addView(TextView(context).apply { text = about })
        setOnClickListener { onClick() }
    }, spaced(12f))

    /** Something to do before the setup can go on */
    private fun need(title: Int, text: String, label: Int, onClick: () -> Unit) {
        clear()
        title(title)
        text(text)
        main(label, onClick)
    }

    private fun openStore() {
        if (!open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${AnkiDroidApi.ANKIDROID}")))) {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${AnkiDroidApi.ANKIDROID}")))
        }
    }

    private fun openAnkiDroid() {
        packageManager.getLaunchIntentForPackage(AnkiDroidApi.ANKIDROID)?.let(::open)
    }

    private fun open(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    companion object {
        /** The language cards are made for, the profile's: its code, and its name in English for the deck's */
        private val language get() = ActiveLanguage.current.code
        private val languageName get() = languageName()

        private const val TAG = "YomitoriAnki"
        private const val REQUEST_PERMISSION = 1
        private const val EXTRA_LOOK = "look"
        private const val KEY_PAGE = "page"
        private const val KEY_HAS_DECK = "has_deck"
        private const val KEY_DECK = "deck"
        private const val KEY_LOOK = "look"
        private const val KEY_ASKING = "asking"
        private const val KEY_PROFILE = "profile"
        /** Refused sooner than anyone could: Android no longer asks */
        private const val NOT_ASKED_MS = 400

        /** What to do once connected, for who opened it last; forgotten once it's closed */
        private var onConnected: ((change: Boolean) -> Unit)? = null

        /**
         * [look]: cards are set up already, and only how they look is to change. [onConnected]'s change says that
         * the user wants to change what fills the note type's fields first.
         */
        fun open(activity: Activity, look: Boolean = false, onConnected: (change: Boolean) -> Unit = {}) {
            this.onConnected = onConnected
            activity.startActivity(Intent(activity, ConnectAnkiActivity::class.java).putExtra(EXTRA_LOOK, look))
        }
    }
}
