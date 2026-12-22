package io.github.kvth.hiroi.dictionary

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.Formatter
import android.util.Log
import io.github.kvth.hiroi.R
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Imports and deletes run one at a time, and outlive the screen that started them. */
object DictionaryWorker {
    val executor: ExecutorService = Executors.newSingleThreadExecutor()
}

/**
 * The one download of the [StarterDictionaries], whichever screen started it: it goes on when
 * that screen is turned or left, and the screen showing then follows it with [listener].
 */
object StarterDownload {
    sealed interface State {
        data object Idle : State

        /** Going, with what it's doing and how far that is in thousandths, if known */
        data class Working(val text: String, val permille: Int?) : State

        data class Failed(val message: String) : State
    }

    private val main = Handler(Looper.getMainLooper())

    /** Read and changed on the main thread only */
    var state: State = State.Idle
        private set

    /** Told on the main thread each time [state] changes */
    var listener: (() -> Unit)? = null

    fun start(context: Context) {
        if (state is State.Working) return
        val app = context.applicationContext
        set(State.Working(app.getString(R.string.import_copying), null))
        DictionaryWorker.executor.execute {
            val end = try {
                install(app)
                State.Idle
            } catch (e: Exception) {
                Log.w("HiroiImport", "Starter dictionaries failed: ${e.message}", e)
                State.Failed(e.message ?: e.javaClass.simpleName)
            }
            main.post { set(end) }
        }
    }

    private fun install(app: Context) {
        var shown = 0L
        var known: Boolean? = null
        fun size(bytes: Long) = Formatter.formatShortFileSize(app, bytes)
        fun show(text: String, done: Long, total: Long) {
            val now = SystemClock.elapsedRealtime()
            val determinate = total > 0
            // A few times a second at most, as some work tells it after each 64 kB
            if (now - shown < 100 && determinate == known) return
            shown = now
            known = determinate
            val permille = if (determinate) (done * 1000 / total).toInt().coerceIn(0, 1000) else null
            main.post { set(State.Working(text, permille)) }
        }
        StarterDictionaries.install(
            DictionaryDb.get(app), app.cacheDir,
            onDownload = { starter, done, total ->
                val text = if (total > 0) app.getString(R.string.updates_downloading_of, starter.name, size(done), size(total))
                else app.getString(R.string.updates_downloading, starter.name, size(done))
                show(text, done, total)
            },
            onImport = { starter, progress -> show(app.getString(R.string.starter_importing, starter.name), progress.done, progress.total) },
        )
    }

    private fun set(next: State) {
        state = next
        listener?.invoke()
    }
}
