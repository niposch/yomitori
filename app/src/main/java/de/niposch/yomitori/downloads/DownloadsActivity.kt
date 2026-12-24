package de.niposch.yomitori.downloads

import android.view.View
import de.niposch.yomitori.sideBySide
import de.niposch.yomitori.keepColumn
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
import de.niposch.yomitori.R
import de.niposch.yomitori.settings.Languages

/**
 * Everything Yomitori can have on the phone to work without a connection ([Downloads]), on one page:
 * what's there, what isn't, and one button for what's ticked. It can be left while it works.
 */
class DownloadsActivity : Activity() {
    private lateinit var dictionaries: DownloadList
    private lateinit var others: DownloadList
    private val reading by lazy { Languages.reading(this) }
    private val changed: () -> Unit = ::show

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_downloads)
        Downloads.offered(this)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        // Beside each other, the lists have their own column
        if (!sideBySide) (findViewById<View>(R.id.downloads_ring).parent as View).keepColumn()
        val ticked = savedInstanceState?.getStringArrayList(KEY_TICKED)?.toSet() ?: Downloads.preselected(this, reading)
        dictionaries = DownloadList(this, Downloads.dictionaries(reading), ticked, ::showButton)
        others = DownloadList(this, Downloads.others(reading), ticked, ::showButton)
        findViewById<LinearLayout>(R.id.downloads_dictionaries).addView(dictionaries)
        findViewById<LinearLayout>(R.id.downloads_others).addView(others)
        findViewById<Button>(R.id.downloads_start).setOnClickListener {
            val selected = dictionaries.selected + others.selected
            if (selected.isEmpty()) return@setOnClickListener finish()
            askToNotify(this)
            Downloads.start(this, selected)
        }
    }

    override fun onResume() {
        super.onResume()
        Downloads.listeners += changed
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

    /** At the top, how much is there, or how far what's going is, and the button for what's ticked: Done with nothing ticked */
    private fun showButton() {
        val selected = dictionaries.selected + others.selected
        val groups = Downloads.dictionaries(reading) + Downloads.others(reading)
        // One of a kind is enough
        val there = groups.count { group -> group.ids.any { Downloads.state(this, it) == Downloads.State.Installed } }
        val working = Downloads.working
        val overall = Downloads.overall(this)
        findViewById<ProgressRing>(R.id.downloads_ring).show(if (working) overall.coerceAtMost(0.99f) else there.toFloat() / groups.size)
        findViewById<TextView>(R.id.downloads_heading).text = when {
            working -> getString(R.string.downloads_heading_working, (overall * 100).toInt())
            there == groups.size -> getString(R.string.downloads_heading_complete)
            else -> getString(R.string.downloads_heading, there, groups.size)
        }
        findViewById<TextView>(R.id.downloads_status).setText(
            when {
                working -> R.string.downloads_leave
                there == groups.size -> R.string.downloads_complete
                else -> R.string.downloads_intro
            },
        )
        findViewById<Button>(R.id.downloads_start).text =
            if (selected.isEmpty()) getString(R.string.first_done)
            else getString(if (working) R.string.downloads_more else R.string.starter_download, Formatter.formatShortFileSize(this, dictionaries.selectedBytes + others.selectedBytes))
    }

    companion object {
        private const val KEY_TICKED = "ticked"

        /** Asks whether Yomitori may notify, to say when the downloads are done, if Android asks for that; they go on either way */
        fun askToNotify(activity: Activity) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }
}
