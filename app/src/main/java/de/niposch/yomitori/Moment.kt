package de.niposch.yomitori

import android.graphics.Bitmap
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
) {
    /** Asked on the main thread as a card is added, long after it was sent: hardly waited for */
    fun picture(): Bitmap? = picture?.let { runCatching { it.get(PICTURE_MS, TimeUnit.MILLISECONDS) }.getOrNull() }

    /** Waits for the app to have recorded the whole line, so not on the main thread */
    fun audio(): RecordedAudio? = audio?.let { runCatching { it.get(AUDIO_MS, TimeUnit.MILLISECONDS) }.getOrNull() }

    private companion object {
        const val PICTURE_MS = 700L
        const val AUDIO_MS = 25_000L
    }
}
