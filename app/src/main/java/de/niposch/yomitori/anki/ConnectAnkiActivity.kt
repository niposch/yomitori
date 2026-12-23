package de.niposch.yomitori.anki

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.graphics.Typeface
import android.os.SystemClock
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.Log
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.niposch.yomitori.R
import de.niposch.yomitori.dp
import de.niposch.yomitori.themeColorOf
import kotlin.concurrent.thread

/**
 * Connects AnkiDroid, over whatever is on screen: gets it if it isn't there, asks for its
 * permission, and then which cards: Yomitori's own ([YomitoriCards]), which it makes, or a deck and
 * note type there already. Each step only shows if it's needed. Coming back from the Play Store, AnkiDroid or
 * Android's settings, it goes on by itself.
 */
class ConnectAnkiActivity : Activity() {
    private var dialog: AlertDialog? = null
    /** Android's question is up, or the deck and note type are being made: coming back to the front changes nothing */
    private var busy = false
    private var askedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Turned while Android's question is up: its answer comes to the new one
        busy = savedInstanceState?.getBoolean(KEY_ASKING) == true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ASKING, busy && askedAt > 0)
    }

    override fun onResume() {
        super.onResume()
        if (!busy) goOn()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        if (isFinishing) onConnected = null
        super.onDestroy()
    }

    private fun goOn() {
        when {
            !AnkiDroidApi.appInstalled(this) -> ask(R.string.connect_get_title, getString(R.string.connect_get_text), R.string.connect_get) { openStore() }
            // Its API can be turned off in its settings
            !AnkiDroidApi.installed(this) -> ask(R.string.connect_api_title, getString(R.string.connect_api_text), R.string.connect_open_ankidroid) { openAnkiDroid() }
            !AnkiDroidApi.hasPermission(this) -> {
                busy = true
                askedAt = SystemClock.elapsedRealtime()
                requestPermissions(arrayOf(AnkiDroidApi.PERMISSION), REQUEST_PERMISSION)
            }
            else -> chooseCards()
        }
    }

    /** What kind of cards: one of Yomitori's, for who has none yet, or the user's own */
    private fun chooseCards() {
        val now = AnkiSettings(this).cardFormat
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8f), 0, 0)
        }
        fun row(title: Int, about: Int, chosen: Boolean, onClick: () -> Unit) = rows.addView(TextView(this).apply {
            text = SpannableStringBuilder(getString(title)).apply {
                if (chosen) append(" ✓")
                setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val end = length
                append("\n").append(getString(about))
                setSpan(RelativeSizeSpan(0.85f), end, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            textSize = 17f
            setTextColor(themeColorOf(android.R.attr.textColorPrimary))
            setPadding(dp(24f), dp(12f), dp(24f), dp(12f))
            setBackgroundResource(TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
            setOnClickListener { onClick() }
        })
        val kind = YomitoriCards.kind(now)
        row(R.string.connect_word_cards, R.string.connect_word_cards_about, kind == YomitoriCards.Kind.WORD) { setUp(YomitoriCards.Kind.WORD) }
        row(R.string.connect_sentence_cards, R.string.connect_sentence_cards_about, kind == YomitoriCards.Kind.SENTENCE) { setUp(YomitoriCards.Kind.SENTENCE) }
        row(R.string.connect_own_cards, R.string.connect_own_cards_about, now.complete && kind == null, ::chooseNoteType)
        show(AlertDialog.Builder(this).setTitle(R.string.connect_kind_title).setView(ScrollView(this).apply { addView(rows) }))
    }

    /** The note types there are, those with the most notes first, each with how many */
    private fun chooseNoteType() = work({ anki ->
        anki.modelNames().map { it to anki.findNotes("\"note:${AnkiBackend.escape(it)}\"").size }.sortedByDescending { it.second }
    }) { types ->
        val labels = types.map { (name, notes) -> if (notes == 0) name else "$name  ·  ${resources.getQuantityString(R.plurals.connect_notes, notes, notes)}" }
        show(AlertDialog.Builder(this).setTitle(R.string.connect_note_type_title).setItems(labels.toTypedArray()) { _, which -> chooseDeck(types[which].first) })
    }

    /** The decks there are, those that have cards of note type [model] first */
    private fun chooseDeck(model: String) = work({ anki ->
        val used = anki.decksWith(model)
        Triple(anki.deckNames().sortedByDescending { used[it] ?: 0 }, anki.modelFieldNames(model), Unit)
    }) { (decks, fields) ->
        show(AlertDialog.Builder(this).setTitle(R.string.connect_deck_title).setItems(decks.toTypedArray()) { _, which ->
            val settings = AnkiSettings(this)
            YomitoriCards.useOwn(settings, decks[which], model, fields)
            settings.backend = "ankidroid"
            connected(settings, own = true)
        })
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        busy = false
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) return goOn()
        // Said no just now: that's the answer. Android didn't even ask: only its settings can allow it
        if (SystemClock.elapsedRealtime() - askedAt > NOT_ASKED_MS || shouldShowRequestPermissionRationale(AnkiDroidApi.PERMISSION)) return finish()
        busy = true // until the button: resuming would ask again, to no avail
        ask(R.string.connect_denied_title, getString(R.string.connect_denied_text), R.string.open_app_info) {
            busy = false
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    private fun setUp(kind: YomitoriCards.Kind) {
        val settings = AnkiSettings(this)
        work({ anki ->
            YomitoriCards.setUp(anki, settings, kind)
            settings.backend = "ankidroid"
        }) { connected(settings, own = false) }
    }

    /** Asks AnkiDroid, off the main thread, and shows what it says, or that it couldn't be asked */
    private fun <T> work(ask: (AnkiDroidApi) -> T, onDone: (T) -> Unit) {
        busy = true
        askedAt = 0
        dialog?.dismiss()
        val anki = AnkiDroidApi(this)
        thread(name = "yomitori-connect-anki") {
            val result = runCatching { ask(anki) }
            runOnUiThread { if (!isDestroyed) result.fold(onDone, ::failed) }
        }
    }

    private fun connected(settings: AnkiSettings, own: Boolean) {
        Toast.makeText(applicationContext, getString(R.string.connect_done, settings.cardFormat.deck), Toast.LENGTH_LONG).show()
        val then = onConnected
        finish()
        then?.invoke(own)
    }

    private fun show(builder: AlertDialog.Builder) {
        dialog?.dismiss()
        // Until it's answered: coming back to the front, it's still there
        busy = true
        dialog = builder.setNegativeButton(R.string.connect_later) { _, _ -> finish() }.setOnCancelListener { finish() }.show()
    }

    /** Nearly always an AnkiDroid never opened, which has no collection yet; opened, this tries again */
    private fun failed(error: Throwable) {
        Log.w(TAG, "Setting up AnkiDroid failed", error)
        ask(R.string.connect_failed_title, getString(R.string.connect_failed_text, error.message ?: error.javaClass.simpleName), R.string.connect_open_ankidroid) {
            busy = false
            openAnkiDroid()
        }
    }

    private fun ask(title: Int, text: String, button: Int, onButton: () -> Unit) {
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(button) { _, _ -> onButton() }
            .setNegativeButton(R.string.connect_later) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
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
        private const val TAG = "YomitoriAnki"
        private const val REQUEST_PERMISSION = 1
        private const val KEY_ASKING = "asking"
        /** Refused sooner than anyone could: Android no longer asks */
        private const val NOT_ASKED_MS = 400

        /** What to do once connected, for who opened it last; forgotten once it's closed */
        private var onConnected: ((own: Boolean) -> Unit)? = null

        /** [onConnected]: own says whether it's a deck and note type of the user's own, whose fields were guessed */
        fun open(activity: Activity, onConnected: (own: Boolean) -> Unit = {}) {
            this.onConnected = onConnected
            activity.startActivity(Intent(activity, ConnectAnkiActivity::class.java))
        }
    }
}
