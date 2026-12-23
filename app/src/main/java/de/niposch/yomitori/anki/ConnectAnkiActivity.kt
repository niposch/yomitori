package de.niposch.yomitori.anki

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import de.niposch.yomitori.R
import kotlin.concurrent.thread

/**
 * Connects AnkiDroid, over whatever is on screen: gets it if it isn't there, asks for its
 * permission, and makes the deck and the note type ([YomitoriCards]). Each step only shows if it's
 * needed, so usually it's just Android's question. Coming back from the Play Store, AnkiDroid or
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
            else -> setUp()
        }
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

    private fun setUp() {
        busy = true
        askedAt = 0
        dialog?.dismiss()
        val settings = AnkiSettings(this)
        val anki = AnkiDroidApi(this)
        thread(name = "yomitori-connect-anki") {
            val result = runCatching {
                YomitoriCards.setUp(anki, settings)
                settings.backend = "ankidroid"
            }
            runOnUiThread { if (!isDestroyed) result.fold({ connected(settings) }, ::failed) }
        }
    }

    private fun connected(settings: AnkiSettings) {
        Toast.makeText(applicationContext, getString(R.string.connect_done, settings.cardFormat.deck), Toast.LENGTH_LONG).show()
        val then = onConnected
        setResult(RESULT_OK)
        finish()
        then?.invoke()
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
        private var onConnected: (() -> Unit)? = null

        fun open(activity: Activity, onConnected: () -> Unit = {}) {
            this.onConnected = onConnected
            activity.startActivity(Intent(activity, ConnectAnkiActivity::class.java))
        }
    }
}
