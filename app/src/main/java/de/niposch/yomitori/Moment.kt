package de.niposch.yomitori

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import de.niposch.yomitori.anki.RecordedAudio
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * What a video app sent with the line it had looked up ([LookUpTextActivity]): the video's frame and
 * the line said aloud. Either may still be on its way, or null: not sent, or not usable.
 */
class Moment(
    private val picture: Future<Bitmap?>?,
    private val audio: Future<RecordedAudio?>?,
    /** The app has no status bar, which stays so under the overlay */
    val hideStatusBar: Boolean = false,
    /** Where the app has more text to tap, in screen coordinates, and whom to tell of a tap there: the app then sends that text */
    private val more: List<Rect> = emptyList(),
    private val onMore: PendingIntent? = null,
) {
    /** Whether a tap at [x], [y] was on more of the app's text, which has been told of it */
    fun tapped(context: Context, x: Int, y: Int): Boolean {
        val app = onMore?.takeIf { more.any { it.contains(x, y) } } ?: return false
        return runCatching { app.send(context, 0, Intent().putExtra(LookUpTextActivity.EXTRA_X, x).putExtra(LookUpTextActivity.EXTRA_Y, y)) }.isSuccess
    }

    /** Asked on the main thread as a card is added, long after it was sent: hardly waited for */
    fun picture(): Bitmap? = picture?.let { runCatching { it.get(PICTURE_MS, TimeUnit.MILLISECONDS) }.getOrNull() }

    /** Waits for the app to have recorded the whole line, so not on the main thread */
    fun audio(): RecordedAudio? = audio?.let { runCatching { it.get(AUDIO_MS, TimeUnit.MILLISECONDS) }.getOrNull() }

    private companion object {
        const val PICTURE_MS = 700L
        const val AUDIO_MS = 25_000L
    }
}
