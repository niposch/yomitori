package io.github.kvth.hiroi.downloads

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import android.view.MenuItem
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kvth.hiroi.R
import io.github.kvth.hiroi.dictionary.StarterDictionaries

/**
 * Everything Hiroi can have on the phone to work without a connection ([Downloads]), on one page:
 * what's there, what isn't, and one button for what's ticked. It can be left while it works.
 */
class DownloadsActivity : Activity() {
    private lateinit var dictionaries: DownloadList
    private lateinit var others: DownloadList
    private val changed: () -> Unit = ::show

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_downloads)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        val ticked = savedInstanceState?.getStringArrayList(KEY_TICKED)?.toSet() ?: Downloads.preselected(this)
        dictionaries = DownloadList(this, StarterDictionaries.ALL.map { it.name }, ticked, ::showButton)
        others = DownloadList(this, listOf(Downloads.TRANSLATION, Downloads.HANDWRITING, Downloads.EXAMPLES), ticked, ::showButton)
        findViewById<LinearLayout>(R.id.downloads_dictionaries).addView(dictionaries)
        findViewById<LinearLayout>(R.id.downloads_others).addView(others)
        findViewById<Button>(R.id.downloads_start).setOnClickListener {
            askToNotify(this)
            Downloads.start(this, dictionaries.selected + others.selected)
        }
    }

    override fun onResume() {
        super.onResume()
        Downloads.listeners += changed
        Downloads.check()
        show()
    }

    override fun onPause() {
        Downloads.listeners -= changed
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_TICKED, ArrayList(dictionaries.selected + others.selected))
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        finish()
        return true
    }

    private fun show() {
        dictionaries.show()
        others.show()
        showButton()
    }

    private fun showButton() {
        val selected = dictionaries.selected + others.selected
        findViewById<Button>(R.id.downloads_start).apply {
            isEnabled = selected.isNotEmpty()
            text = getString(R.string.starter_download, Formatter.formatShortFileSize(context, dictionaries.selectedBytes + others.selectedBytes))
            visibility = if (selected.isEmpty() && (Downloads.working || complete())) android.view.View.GONE else android.view.View.VISIBLE
        }
        findViewById<TextView>(R.id.downloads_status).setText(
            when {
                Downloads.working -> R.string.downloads_leave
                complete() -> R.string.downloads_complete
                else -> R.string.downloads_intro
            },
        )
    }

    /** Whether nothing that's ticked to begin with is missing */
    private fun complete() = Downloads.preselected(this).isEmpty()

    companion object {
        private const val KEY_TICKED = "ticked"

        /** Asks whether Hiroi may notify, to say when the downloads are done, if Android asks for that; they go on either way */
        fun askToNotify(activity: Activity) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }
}
