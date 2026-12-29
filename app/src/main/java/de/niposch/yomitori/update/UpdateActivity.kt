package de.niposch.yomitori.update

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import de.niposch.yomitori.BuildConfig
import de.niposch.yomitori.R
import de.niposch.yomitori.bird
import de.niposch.yomitori.dp
import de.niposch.yomitori.keepColumn

/**
 * Whether there's a newer Yomitori ([AppUpdates]), and the button that installs it. Other apps open
 * it too, when they need a newer one (docs/lookup-intent.md); it only looks then.
 */
class UpdateActivity : Activity() {
    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var action: Button
    private val changed: () -> Unit = ::show

    /** Android asking whether to install the update, or saying how that went. Yomitori is closed when it worked */
    private val installStatus = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    if (confirm != null) startActivity(confirm) else AppUpdates.installEnded(getString(R.string.update_not_installed))
                }
                PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> AppUpdates.installEnded(null)
                PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                    AppUpdates.installEnded(getString(R.string.update_other_key))
                else -> AppUpdates.installEnded(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: getString(R.string.update_not_installed))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        title = TextView(this).apply {
            setText(R.string.update_found_title)
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.look_ink))
        }
        status = TextView(this).apply { textSize = 16f }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        action = Button(this, null, 0, R.style.Yomitori_Button_Main)
        val auto = Switch(this).apply {
            setText(R.string.update_auto)
            textSize = 16f
            isChecked = AppUpdates.auto(this@UpdateActivity)
            setOnCheckedChangeListener { _, on -> AppUpdates.setAuto(this@UpdateActivity, on) }
            visibility = if (AppUpdates.possible) View.VISIBLE else View.GONE
        }
        val github = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.update_releases)
            setOnClickListener { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.RELEASES))) } }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(24f)
            setPadding(pad, pad, pad, pad)
            fun row(view: View, width: Int = MATCH_PARENT) = addView(view, LinearLayout.LayoutParams(width, WRAP_CONTENT).apply { bottomMargin = dp(16f) })
            addView(bird(), LinearLayout.LayoutParams(dp(108f), dp(96f)).apply {
                topMargin = dp(8f)
                bottomMargin = dp(20f)
            })
            addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(4f) })
            row(status)
            row(progress)
            row(action)
            row(auto)
            row(github, WRAP_CONTENT)
            keepColumn()
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        })
        val filter = IntentFilter(AppUpdates.ACTION_INSTALL_STATUS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) registerReceiver(installStatus, filter, RECEIVER_NOT_EXPORTED)
        // Android 11 and 12 have no such flag: only an app with a permission no other app can have may send it
        else registerReceiver(installStatus, filter, packageName + INSTALL_STATUS_PERMISSION, null)
        if (savedInstanceState == null) AppUpdates.check(this)
    }

    override fun onDestroy() {
        unregisterReceiver(installStatus)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        AppUpdates.listeners += changed
        show()
    }

    override fun onPause() {
        AppUpdates.listeners -= changed
        super.onPause()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        finish()
        return true
    }

    private fun show() {
        val state = AppUpdates.state
        val found = AppUpdates.found(this)
        val version = getString(R.string.update_installed, BuildConfig.VERSION_NAME)
        title.visibility = if (found != null) View.VISIBLE else View.GONE
        status.text = version + "\n" + when {
            !AppUpdates.possible -> getString(R.string.update_debug)
            state == AppUpdates.State.Checking -> getString(R.string.update_checking)
            state is AppUpdates.State.Downloading -> getString(R.string.update_downloading, (state.part * 100).toInt())
            state == AppUpdates.State.Installing -> getString(R.string.update_installing)
            state is AppUpdates.State.Failed -> getString(R.string.update_failed, state.message)
            found != null -> getString(R.string.update_found_version, found.versionName)
            AppUpdates.checkedAt(this) == 0L -> ""
            else -> getString(R.string.update_none, DateUtils.getRelativeTimeSpanString(AppUpdates.checkedAt(this)))
        }
        progress.visibility = if (state is AppUpdates.State.Downloading) View.VISIBLE else View.GONE
        if (state is AppUpdates.State.Downloading) progress.progress = (state.part * 100).toInt()
        action.visibility = if (AppUpdates.possible) View.VISIBLE else View.GONE
        action.isEnabled = state != AppUpdates.State.Checking && state !is AppUpdates.State.Downloading
        if (found != null) {
            action.text = getString(R.string.update_install, Formatter.formatShortFileSize(this, found.size))
            action.setOnClickListener { AppUpdates.install(this, found) }
        } else {
            action.setText(R.string.update_check)
            action.setOnClickListener { AppUpdates.check(this) }
        }
    }

    private companion object {
        const val INSTALL_STATUS_PERMISSION = ".permission.INSTALL_STATUS"
    }
}
