package de.niposch.yomitori

import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.translation.TargetLanguage
import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.language.Language
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import de.niposch.yomitori.anki.RecordedAudio
import java.io.InputStream
import java.nio.ByteBuffer
import de.niposch.yomitori.update.UpdateActivity
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/**
 * Another app's text with a character tapped in it, looked up in the overlay over that app
 * (docs/lookup-intent.md has the extras). Any app may send it, so nothing it says is trusted:
 * missing or senseless extras are left out, files are read only through the sender's own provider
 * and only so much of them.
 */
class LookUpTextActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.take(MAX_TEXT)
        if (intent.action != ACTION) return finish()
        val fit = LookUpVersion(BuildConfig.LOOKUP_MIN_VERSION, BuildConfig.LOOKUP_VERSION).fit(intent.getIntExtra(EXTRA_VERSION, 1))
        if (fit != LookUpVersion.Fit.UNDERSTOOD) return askToUpdate(fit)
        if (text.isNullOrBlank()) return setUp()
        // The text's language says whose settings to use; without it, or in Japanese before there were others, the app's
        val sender = referrer?.takeIf { it.scheme == "android-app" }?.host
        val said = intent.getStringExtra(EXTRA_LANGUAGE)?.take(MAX_TIME)
        val profile = if (said == null) null else {
            val language = Language.find(said) ?: return tellUnknown(said)
            Profiles(this).forLanguage(language.code, sender) ?: return offerLanguages(listOf(language))
        }
        val offset = intent.getIntExtra(EXTRA_OFFSET, 0).coerceIn(text.indices)
        val block = TextBlock(text, bounds(), characters(text.length), selection = offset..offset)
        val picture = uri(EXTRA_PICTURE)
        val audio = uri(EXTRA_AUDIO)
        val frame = CompletableFuture<Bitmap?>()
        val sound = CompletableFuture<RecordedAudio?>()
        CaptureStore.showMoment(
            block, sender,
            ScreenSource(
                title = intent.getStringExtra(EXTRA_TITLE)?.take(MAX_LINE)?.ifBlank { null },
                url = intent.getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.take(MAX_LINE),
                playbackTime = intent.getStringExtra(EXTRA_PLAYBACK_TIME)?.take(MAX_TIME),
            ),
            Moment(frame.takeIf { picture != null }, sound.takeIf { audio != null }, intent.getBooleanExtra(EXTRA_HIDE_STATUS_BAR, false), more(), onMore()),
            profile,
        )
        startActivity(LookupActivity.intent(this))
        // This activity's right to read the files ends with it: they're opened first, and read after
        val worker = Executors.newFixedThreadPool(2)
        val opened = listOf(CompletableFuture<Unit>(), CompletableFuture<Unit>())
        fun <T> read(uri: Uri?, open: CompletableFuture<Unit>, into: CompletableFuture<T?>, max: Int, make: (ByteArray, String?) -> T?) = worker.execute {
            val made = runCatching {
                val type = uri?.let(contentResolver::getType)
                val stream = uri?.let(contentResolver::openInputStream)
                open.complete(Unit)
                stream?.use { it.atMost(max) }?.takeIf { it.isNotEmpty() }?.let { make(it, type) }
            }.onFailure { Log.w(TAG, "Couldn't read what came with the text", it) }.getOrNull()
            open.complete(Unit)
            into.complete(made)
        }
        read(picture, opened[0], frame, MAX_PICTURE) { bytes, _ -> decode(bytes) }
        read(audio, opened[1], sound, MAX_AUDIO) { bytes, type -> extension(type)?.let { RecordedAudio(bytes, it) } }
        worker.shutdown()
        CompletableFuture.allOf(*opened.toTypedArray()).thenRun { runOnUiThread { finish() } }
    }

    /** No text, but a language, or several with commas between them: whether Yomitori can look up their words, and else what it takes for that */
    private fun setUp() {
        val languages = intent.getStringExtra(EXTRA_LANGUAGE).orEmpty().take(MAX_LINE).split(',').mapNotNull { Language.find(it.trim()) }.distinct().ifEmpty { return finish() }
        val missing = languages.filter { language ->
            val profile = Profiles(this).forLanguage(language.code, null)
            profile == null || !DictionaryDb.get(this).hasWords(profile = profile)
        }
        if (missing.isNotEmpty()) return offerLanguages(missing)
        if (!Embedded.on) packageManager.getLaunchIntentForPackage(packageName)?.let(::startActivity)
        finish()
    }

    /** Languages there's no profile or dictionary for yet: they're made and set up, if they're wanted */
    private fun offerLanguages(languages: List<Language>) {
        // Kikitori has asked already
        if (Embedded.on) return setUp(languages).also { finish() }
        val name = languages.joinToString(", ", transform = Languages::english)
        AlertDialog.Builder(this, R.style.Yomitori_Dialog)
            .setTitle(getString(R.string.lookup_language_title, name))
            .setMessage(getString(R.string.lookup_language_text, name))
            .setPositiveButton(R.string.lookup_language_set_up) { _, _ -> setUp(languages) }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }

    /** Makes [languages] ones that are learned, and opens the setup with their dictionaries */
    private fun setUp(languages: List<Language>) {
        // Over Kikitori, which goes on when it's closed; over another app, in a task of Yomitori's own
        val setup = FirstRunActivity.intent(this, FirstRunActivity.STEP_DICTIONARIES, languages).apply { if (!Embedded.on) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        val dictionaries = DictionaryDb.get(this)
        if (Profiles(this).list().none { dictionaries.hasWords(profile = it.id) }) {
            // Nothing is set up yet: they're the languages Yomitori is for
            Languages.learnJust(this, languages)
        } else {
            // Beside the one read elsewhere, which stays the default
            setup.putExtra(FirstRunActivity.EXTRA_BACK_TO, Profiles(this).default)
            for (language in languages) Languages.learn(this, language)
        }
        // Said by the app that asks, or else the phone's
        TargetLanguage.find(intent.getStringExtra(EXTRA_SPEAKS)?.take(MAX_TIME))?.let { main ->
            Languages.speak(this, Languages.reading(this).filter { it.language in languages }, main.code)
        }
        startActivity(setup)
    }

    private fun tellUnknown(code: String) {
        AlertDialog.Builder(this, R.style.Yomitori_Dialog)
            .setMessage(getString(R.string.lookup_language_unknown, java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.ENGLISH)))
            .setPositiveButton(android.R.string.ok, null)
            .setOnDismissListener { finish() }
            .show()
    }

    /** The other app's version of the intent isn't one Yomitori understands: says which of the two is too old, and opens its updates */
    private fun askToUpdate(fit: LookUpVersion.Fit) {
        val sender = referrer?.takeIf { it.scheme == "android-app" }?.host
        val name = sender?.let { runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString() }.getOrNull() }
            ?: getString(R.string.lookup_other_app)
        val own = fit == LookUpVersion.Fit.YOMITORI_TOO_OLD
        val update = if (own) Intent(this, UpdateActivity::class.java)
        else Intent(ACTION_CHECK_UPDATE).setPackage(sender).takeIf { sender != null && it.resolveActivity(packageManager) != null }
        AlertDialog.Builder(this, R.style.Yomitori_Dialog)
            .setTitle(getString(R.string.lookup_update_title, if (own) getString(R.string.app_name) else name))
            .setMessage(getString(if (own) R.string.lookup_update_own else R.string.lookup_update_other, name))
            .apply { if (update != null) setPositiveButton(R.string.lookup_update_open) { _, _ -> startActivity(update) } }
            .setNegativeButton(if (update == null) android.R.string.ok else android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }

    private fun bounds(): Rect {
        val at = intent.getIntArrayExtra(EXTRA_TEXT_BOUNDS)?.takeIf { it.size == 4 } ?: return Rect()
        return Rect(at[0], at[1], at[2], at[3])
    }

    private fun more(): List<Rect> = intent.getIntArrayExtra(EXTRA_MORE_BOUNDS)?.takeIf { it.size % 4 == 0 && it.size <= 4 * MAX_MORE }
        ?.toList()?.chunked(4) { Rect(it[0], it[1], it[2], it[3]) }.orEmpty()

    private fun onMore(): PendingIntent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(EXTRA_ON_MORE, PendingIntent::class.java)
    else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_ON_MORE)

    /** Where each character is, four numbers each; null for those with no room, and all if there aren't as many as characters */
    private fun characters(count: Int): List<RectF?>? {
        val at = intent.getIntArrayExtra(EXTRA_CHARACTER_BOUNDS)?.takeIf { it.size == count * 4 } ?: return null
        return List(count) { i ->
            RectF(at[i * 4].toFloat(), at[i * 4 + 1].toFloat(), at[i * 4 + 2].toFloat(), at[i * 4 + 3].toFloat()).takeUnless { it.isEmpty }
        }
    }

    /** A file of the sender's: not one of Yomitori's own, which it could otherwise have put on a card */
    private fun uri(extra: String): Uri? {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(extra, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(extra)
        // In Kikitori the sender is the same app, and no other can send anything
        return uri?.takeIf { it.scheme == "content" && (Embedded.on || it.authority?.substringAfterLast('@')?.startsWith(packageName) == false) }
    }

    private fun decode(bytes: ByteArray): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = MAX_SIDE.toFloat() / maxOf(info.size.width, info.size.height)
        if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
    }

    private fun InputStream.atMost(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) return out.toByteArray()
            out.write(buffer, 0, count)
            require(out.size() <= max) { "more than $max bytes" }
        }
    }

    private fun extension(type: String?) = when (type) {
        "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
        "audio/mpeg" -> "mp3"
        "audio/ogg", "audio/opus" -> "ogg"
        "audio/wav", "audio/x-wav" -> "wav"
        else -> null
    }

    companion object {
        private const val TAG = "YomitoriLookUpText"
        const val ACTION = "de.niposch.yomitori.action.LOOK_UP"
        private const val EXTRA = "de.niposch.yomitori.extra."
        private const val ACTION_CHECK_UPDATE = "de.niposch.action.CHECK_UPDATE"
        const val EXTRA_VERSION = EXTRA + "VERSION"
        const val EXTRA_LANGUAGE = EXTRA + "LANGUAGE"
        const val EXTRA_SPEAKS = EXTRA + "SPEAKS"
        const val EXTRA_OFFSET = EXTRA + "OFFSET"
        const val EXTRA_TITLE = EXTRA + "TITLE"
        const val EXTRA_URL = EXTRA + "URL"
        const val EXTRA_PLAYBACK_TIME = EXTRA + "PLAYBACK_TIME"
        const val EXTRA_TEXT_BOUNDS = EXTRA + "TEXT_BOUNDS"
        const val EXTRA_CHARACTER_BOUNDS = EXTRA + "CHARACTER_BOUNDS"
        const val EXTRA_HIDE_STATUS_BAR = EXTRA + "HIDE_STATUS_BAR"
        const val EXTRA_MORE_BOUNDS = EXTRA + "MORE_BOUNDS"
        const val EXTRA_ON_MORE = EXTRA + "ON_MORE"
        const val EXTRA_X = EXTRA + "X"
        const val EXTRA_Y = EXTRA + "Y"
        const val EXTRA_PICTURE = EXTRA + "PICTURE"
        const val EXTRA_AUDIO = EXTRA + "AUDIO"
        private const val MAX_TEXT = 2_000
        private const val MAX_LINE = 1_000
        private const val MAX_TIME = 20
        private const val MAX_MORE = 100
        private const val MAX_PICTURE = 10 shl 20
        private const val MAX_AUDIO = 10 shl 20
        private const val MAX_SIDE = 1920
    }
}
