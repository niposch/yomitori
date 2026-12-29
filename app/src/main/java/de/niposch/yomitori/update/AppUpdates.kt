package de.niposch.yomitori.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.util.Log
import de.niposch.yomitori.AppUpdate
import de.niposch.yomitori.BuildConfig
import de.niposch.yomitori.R
import de.niposch.yomitori.VerifiedDownload
import java.io.File
import java.net.UnknownHostException
import java.util.concurrent.Executors

/**
 * Yomitori's own updates, from its releases on GitHub ([AppUpdate]): looked for when its
 * home screen opens, at most once an hour, if that's on, and downloaded and installed only when asked for
 * ([UpdateActivity]). Android installs an update only if it's signed with the same key. A debug
 * build doesn't look for any: the releases aren't updates to it. Its state is read and changed on
 * the main thread only.
 */
object AppUpdates {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class Downloading(val part: Float) : State

        /** Handed to Android, which asks whether to install it */
        data object Installing : State
        data class Failed(val message: String) : State
    }

    val possible get() = !BuildConfig.DEBUG && !BuildConfig.EMBEDDED

    /** What Android tells about the installation, to whoever shows it ([UpdateActivity]) */
    const val ACTION_INSTALL_STATUS = "de.niposch.yomitori.action.INSTALL_STATUS"

    private const val TAG = "YomitoriUpdate"
    private const val PREFS = "app_update"
    private const val KEY_AUTO = "auto"
    private const val KEY_CHECKED = "checked"
    private const val KEY_FOUND = "found"

    /** A day was too long: whoever opened Yomitori shortly before a release heard of it a day later */
    private const val AGAIN_MS = 60 * 60 * 1000L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    var state: State = State.Idle
        private set(value) {
            field = value
            listeners.toList().forEach { it() }
        }

    /** Told on the main thread each time the state changes */
    val listeners = LinkedHashSet<() -> Unit>()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether updates are looked for without being asked to */
    fun auto(context: Context) = prefs(context).getBoolean(KEY_AUTO, true)

    fun setAuto(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_AUTO, on).apply()

    /** When updates were last looked for, in ms; 0 for never */
    fun checkedAt(context: Context) = prefs(context).getLong(KEY_CHECKED, 0)

    /** The newer version found, until it's installed */
    fun found(context: Context): AppUpdate? {
        if (!possible) return null
        val json = prefs(context).getString(KEY_FOUND, null) ?: return null
        return runCatching { AppUpdate.parse(json, BuildConfig.RELEASES) }.getOrNull()?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
    }

    /** Looks for an update if that's on and it's been an hour; one that fails says nothing and is tried again later */
    fun checkIfDue(context: Context) {
        if (!possible || !auto(context) || state != State.Idle) return
        if (System.currentTimeMillis() - checkedAt(context) in 0 until AGAIN_MS) return
        check(context, quiet = true)
    }

    fun check(context: Context, quiet: Boolean = false) {
        if (!possible || busy) return
        val app = context.applicationContext
        state = State.Checking
        run(app, quiet) {
            val latest = AppUpdate.latest(BuildConfig.RELEASES)
            prefs(app).edit().putString(KEY_FOUND, latest.json()).putLong(KEY_CHECKED, System.currentTimeMillis()).apply()
            main.post { state = State.Idle }
        }
    }

    private val busy get() = state == State.Checking || state is State.Downloading

    /** Downloads [update] and hands it to Android */
    fun install(context: Context, update: AppUpdate) {
        if (busy) return
        val app = context.applicationContext
        state = State.Downloading(0f)
        run(app, quiet = false) {
            val file = File(app.cacheDir, "update.apk")
            try {
                VerifiedDownload.download(update.apk, file, update.sha256) { done, _ ->
                    val part = (done.toFloat() / update.size.coerceAtLeast(1)).coerceIn(0f, 1f)
                    main.post { if (state is State.Downloading) state = State.Downloading(part) }
                }
                main.post { state = State.Installing }
                handOver(app, file)
            } finally {
                file.delete()
            }
        }
    }

    private fun handOver(app: Context, file: File) {
        val installer = app.packageManager.packageInstaller
        // One given up on before keeps its copy of the APK otherwise
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(file.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("yomitori", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out, 1 shl 16) }
                session.fsync(out)
            }
            // Mutable, as Android adds how it went
            val status = PendingIntent.getBroadcast(
                app, id, Intent(ACTION_INSTALL_STATUS).setPackage(app.packageName), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            session.commit(status.intentSender)
        }
    }

    /** Android's answer: null if the user said no */
    fun installEnded(error: String?) {
        state = if (error == null) State.Idle else State.Failed(error)
    }

    private fun run(app: Context, quiet: Boolean, task: () -> Unit) = worker.execute {
        try {
            task()
        } catch (e: Exception) {
            Log.w(TAG, "Updating Yomitori failed", e)
            val offline = generateSequence<Throwable>(e) { it.cause }.any { it is UnknownHostException }
            val message = if (offline) app.getString(R.string.download_offline) else e.message ?: e.javaClass.simpleName
            main.post { state = if (quiet) State.Idle else State.Failed(message) }
        }
    }
}
