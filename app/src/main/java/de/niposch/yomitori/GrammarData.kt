package de.niposch.yomitori

import android.content.Context
import android.util.Log
import de.niposch.yomitori.japanese.Grammar
import de.niposch.yomitori.japanese.SudachiWords
import java.io.File
import kotlin.concurrent.thread

/** What finding grammar in a sentence needs: Sudachi's dictionary, downloaded (Downloads), and the finder made with it, once for the app */
object GrammarData {
    /** Its version is in its name, so that a newer one is downloaded anew */
    internal fun file(context: Context) = File(context.applicationContext.noBackupFilesDir, "sudachi/small-20261015.dic")

    @Volatile
    private var finder: Grammar.Finder? = null
    private var loading = false

    fun isReady(context: Context) = file(context).isFile

    fun download(context: Context, onProgress: (Long, Long) -> Unit) {
        SudachiWords.download(file(context), onProgress)
        finder(context)
    }

    /** The finder; null if there's no dictionary, or while it loads, which the first call starts, so that no lookup waits for it */
    fun finder(context: Context): Grammar.Finder? {
        finder?.let { return it }
        val file = file(context)
        if (!file.isFile) return null
        synchronized(this) {
            if (loading) return null
            loading = true
        }
        thread(name = "grammar") {
            try {
                val began = System.currentTimeMillis()
                // The first sentence takes longest, as it reads the rules
                finder = Grammar.Finder(SudachiWords(file)).also { it.find("本を読んだことがある。") }
                Log.i(TAG, "Grammar loaded in ${System.currentTimeMillis() - began} ms")
            } catch (e: Throwable) {
                // Stays without grammar until the app starts again
                Log.w(TAG, "Loading the grammar failed", e)
                return@thread
            }
        }
        return null
    }

    private const val TAG = "YomitoriGrammar"
}
