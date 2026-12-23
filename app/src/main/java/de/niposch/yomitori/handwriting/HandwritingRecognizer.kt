package de.niposch.yomitori.handwriting

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import de.niposch.yomitori.japanese.HandwrittenKanji
import de.niposch.yomitori.ocr.PaddleScreenOcr
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Recognizes a character written by hand on the phone ([HandwrittenKanji]), with the models the app
 * reads pictures with and nothing to download. On a thread of its own; callbacks come on the main
 * thread.
 */
class HandwritingRecognizer(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val kanji = HandwrittenKanji { PaddleScreenOcr.character(app, it) }

    /** Counts what was asked for: only the newest is worth recognizing */
    private val asked = AtomicInteger()

    /** Loads the models ahead of the first stroke, which takes a moment */
    fun prepare() = worker.execute {
        try {
            HandwrittenKanji.load()
            PaddleScreenOcr.prepare(app)
        } catch (e: Exception) {
            // Recognizing says so
            Log.w(TAG, "Couldn't load the models", e)
        }
    }

    /**
     * What [strokes] may be as [read] has it (the kanji, or kana too), the likeliest first; nothing
     * is called if newer ones are asked for meanwhile
     */
    fun recognize(strokes: List<HandwrittenKanji.Stroke>, read: HandwrittenKanji.(List<HandwrittenKanji.Stroke>) -> List<String>, done: (List<String>) -> Unit, failed: (String) -> Unit) {
        val number = asked.incrementAndGet()
        worker.execute {
            if (number != asked.get()) return@execute
            val started = SystemClock.elapsedRealtime()
            val result = runCatching { kanji.read(strokes) }
            Log.d(TAG, "${strokes.size} strokes recognized in ${SystemClock.elapsedRealtime() - started} ms")
            main.post {
                if (number == asked.get()) result.fold(done) { failed(it.message ?: it.javaClass.simpleName) }
            }
        }
    }

    /** Drops what's being recognized: the strokes are gone */
    fun cancel() {
        asked.incrementAndGet()
    }

    fun close() {
        cancel()
        worker.shutdown()
    }

    private companion object {
        const val TAG = "YomitoriHandwriting"
    }
}
