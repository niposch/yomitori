package io.github.kvth.hiroi

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import io.github.kvth.hiroi.dictionary.DictionaryDb
import io.github.kvth.hiroi.dictionary.StarterDictionaries
import io.github.kvth.hiroi.dictionary.StarterDictionaries.Kind
import io.github.kvth.hiroi.dictionary.StarterDownload
import io.github.kvth.hiroi.dictionary.get

/**
 * Setting Hiroi up, in three short steps, one on the screen at a time: the dictionaries,
 * downloaded and imported with one button; the accessibility service; a sentence to try it on.
 * [MainActivity] opens it the first time, and later at the step that's still missing.
 */
class FirstRunActivity : Activity() {

    private val dictionaries by lazy { DictionaryDb.get(this) }

    private var step = STEP_DICTIONARIES

    /** Whether the service was off when its step showed, so turning it on goes on to the next */
    private var waitingForService = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_first_run)
        findViewById<Button>(R.id.first_download).setOnClickListener {
            if (missing().isEmpty()) show(STEP_SERVICE) else StarterDownload.start(this)
        }
        findViewById<Button>(R.id.first_own_files).setOnClickListener { startActivity(MainActivity.Pages.dictionaries(this)) }
        findViewById<Button>(R.id.first_skip_dictionaries).setOnClickListener { show(STEP_SERVICE) }
        findViewById<Button>(R.id.first_open_accessibility).setOnClickListener {
            if (HiroiAccessibilityService.isEnabled(this)) show(STEP_TRY) else open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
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
        findViewById<Button>(R.id.first_done).setOnClickListener { finish() }
        show(savedInstanceState?.getInt(KEY_STEP) ?: intent.getIntExtra(KEY_STEP, STEP_DICTIONARIES))
    }

    override fun onResume() {
        super.onResume()
        StarterDownload.listener = ::downloadChanged
        if (step == STEP_SERVICE && waitingForService && HiroiAccessibilityService.isEnabled(this)) show(STEP_TRY) else show(step)
    }

    override fun onPause() {
        StarterDownload.listener = null
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_STEP, step)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (step > STEP_DICTIONARIES) show(step - 1) else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun missing() = StarterDictionaries.missing(dictionaries.dictionaries())

    private fun downloadChanged() {
        if (step != STEP_DICTIONARIES) return
        // Done: on to the next step by itself
        if (StarterDownload.state == StarterDownload.State.Idle && missing().isEmpty()) show(STEP_SERVICE) else showDictionaries()
    }

    private fun show(next: Int) {
        step = next
        for ((i, id) in listOf(R.id.first_step_dictionaries, R.id.first_step_service, R.id.first_step_try).withIndex()) {
            findViewById<View>(id).visibility = if (i == next) View.VISIBLE else View.GONE
        }
        findViewById<TextView>(R.id.first_step).text = getString(R.string.first_step, next + 1, STEPS)
        when (next) {
            STEP_DICTIONARIES -> showDictionaries()
            STEP_SERVICE -> showService()
            STEP_TRY -> findViewById<View>(R.id.first_service_off).visibility =
                if (HiroiAccessibilityService.isEnabled(this)) View.GONE else View.VISIBLE
        }
        keepScreenOn()
    }

    private fun showDictionaries() {
        val missing = missing()
        val state = StarterDownload.state
        val working = state as? StarterDownload.State.Working
        findViewById<TextView>(R.id.first_dictionary_list).text = StarterDictionaries.ALL.joinToString("\n") { starter ->
            val label = getString(when (starter.kind) {
                Kind.WORDS -> R.string.starter_words
                Kind.KANJI -> R.string.starter_kanji
                Kind.FREQUENCY -> R.string.starter_frequency
            })
            (if (starter in missing) "•  " else "✓  ") + label
        }
        findViewById<Button>(R.id.first_download).apply {
            isEnabled = working == null
            text = when {
                missing.isEmpty() -> getString(R.string.first_next)
                state is StarterDownload.State.Failed -> getString(R.string.starter_retry)
                else -> getString(R.string.starter_download, Formatter.formatShortFileSize(this@FirstRunActivity, missing.sumOf { it.bytes }))
            }
        }
        val others = if (working == null && missing.isNotEmpty()) View.VISIBLE else View.GONE
        findViewById<View>(R.id.first_own_files).visibility = others
        findViewById<View>(R.id.first_skip_dictionaries).visibility = others
        findViewById<ProgressBar>(R.id.first_progress).apply {
            visibility = if (working != null) View.VISIBLE else View.GONE
            isIndeterminate = working?.permille == null
            working?.permille?.let { progress = it }
        }
        findViewById<TextView>(R.id.first_status).text = when (state) {
            is StarterDownload.State.Working -> state.text
            is StarterDownload.State.Failed -> getString(R.string.starter_failed, state.message)
            StarterDownload.State.Idle -> ""
        }
        keepScreenOn()
    }

    private fun showService() {
        val on = HiroiAccessibilityService.isEnabled(this)
        waitingForService = !on
        findViewById<TextView>(R.id.first_service_text).setText(if (on) R.string.first_service_on else R.string.first_service_text)
        findViewById<Button>(R.id.first_open_accessibility).setText(if (on) R.string.first_next else R.string.first_open_settings)
        val others = if (on) View.GONE else View.VISIBLE
        findViewById<View>(R.id.first_greyed_out).visibility = others
        findViewById<View>(R.id.first_skip_service).visibility = others
    }

    /** While downloading, as a phone that sleeps may stop it */
    private fun keepScreenOn() {
        if (StarterDownload.state is StarterDownload.State.Working) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        }
    }

    companion object {
        const val STEP_DICTIONARIES = 0
        const val STEP_SERVICE = 1
        const val STEP_TRY = 2
        private const val STEPS = 3
        private const val KEY_STEP = "step"

        fun intent(context: Context, step: Int = STEP_DICTIONARIES): Intent = Intent(context, FirstRunActivity::class.java).putExtra(KEY_STEP, step)
    }
}
