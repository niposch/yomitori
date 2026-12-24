package de.niposch.yomitori

import android.content.Context
import android.util.Log
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.GrammarFiles
import de.niposch.yomitori.update.AppUpdates
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Keeps what's said of grammar up to date ([GrammarFiles.update]) while the app is used: a look a day at most, a few hundred bytes unless there's something new */
object GrammarUpdates {
    private val looking = AtomicBoolean()

    /** Uses the files taken before; those taken by an earlier version of the app go, as its own are newer */
    fun start(context: Context) {
        val all = File(context.noBackupFilesDir, "grammar")
        val folder = File(all, context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString())
        GrammarFiles.useFolder(folder)
        thread(name = "grammar files") { all.listFiles { f -> f != folder }?.forEach { it.deleteRecursively() } }
    }

    /** Looks for newer files for the language in use, in the background, if it's time; not if the app isn't to look for updates by itself */
    fun look(context: Context) {
        if (!AppUpdates.auto(context) || !looking.compareAndSet(false, true)) return
        val language = ActiveLanguage.current.code
        thread(name = "grammar files") {
            try {
                for (code in listOf(language, GrammarFiles.FORMS)) if (GrammarFiles.update(code)) Log.i(TAG, "Newer grammar for $code")
            } catch (e: Exception) {
                // Offline, or the file is broken: what's there stays
                Log.i(TAG, "No newer grammar: $e")
            } finally {
                looking.set(false)
            }
        }
    }

    private const val TAG = "YomitoriGrammar"
}
