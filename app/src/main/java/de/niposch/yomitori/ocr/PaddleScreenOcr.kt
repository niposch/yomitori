package de.niposch.yomitori.ocr

import java.io.File
import java.lang.ref.SoftReference
import java.lang.ref.WeakReference
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.Script
import de.niposch.yomitori.language.ActiveLanguage
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.system.Os
import android.util.Log
import de.niposch.yomitori.TextBlock
import java.nio.FloatBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * PaddleOCR's models ([PaddleOcr]) run with ONNX Runtime from the APK's assets (ocr/, which the
 * build downloads: the root build.gradle.kts), so reading needs no network. Loaded the first time
 * a screen is read, which takes a moment, and kept after.
 */
object PaddleScreenOcr {
    /** What reads each script, loaded once and kept */
    private val loaded = HashMap<String, PaddleOcr>()

    /** Where the recognizers for other scripts are kept ([RecognizerModel]) */
    fun folder(context: Context) = File(context.applicationContext.noBackupFilesDir, "ocr")

    /** What was found and read on a screenshot, for when it's read again in another language */
    private class Screen(val of: WeakReference<Bitmap>, val picture: Picture, val lines: PaddleOcr.Lines) {
        /** What each recognizer read, by its name in [loaded] */
        val read = HashMap<String, List<TextBlock>>()
    }

    private var last = SoftReference<Screen>(null)

    /**
     * Reads [screenshot] in the language read now. Blocks until it's read, so call it off the main
     * thread. [onFound]: where the lines are on the screen, as soon as they're found, before they're read.
     */
    fun recognize(context: Context, screenshot: Bitmap, onFound: (List<Rect>) -> Unit = {}): List<TextBlock> {
        val language = ActiveLanguage.current
        val ocr = load(context, language)
        val name = name(context, language)
        val started = SystemClock.elapsedRealtime()
        val screen = screen(screenshot, ocr)
        val found = SystemClock.elapsedRealtime()
        synchronized(screen) { screen.read[name] }?.let { return it }
        onFound(rects(screen.lines))
        return ocr.read(screen.picture, screen.lines).map(::textBlock).also { lines ->
            synchronized(screen) { screen.read[name] = lines }
            Log.d(TAG, "Found ${screen.lines.boxes.size} lines in ${found - started} ms, read in ${SystemClock.elapsedRealtime() - found} ms ($name)")
        }
    }

    /**
     * Which of [learned] the text in [screenshot] is in ([AnyScript]); [usual] if it doesn't say.
     * What it read for that is kept, so [recognize] in that language has it at once. Blocks.
     */
    fun language(context: Context, screenshot: Bitmap, learned: List<Language>, usual: Language, onFound: (List<Rect>) -> Unit = {}): Language {
        // Without its script's recognizer on the phone a language can't be told from others, but the APK's reads Latin letters
        val readers = learned.filter { !isMissing(context, it) || it == usual || it.script == Script.LATIN }.associateWith { load(context, it) }
        val started = SystemClock.elapsedRealtime()
        val screen = screen(screenshot, readers.values.firstOrNull() ?: return usual)
        val found = SystemClock.elapsedRealtime()
        onFound(rects(screen.lines))
        val result = AnyScript(readers, workers).read(screen.picture, screen.lines, usual)
        synchronized(screen) { screen.read[name(context, result.read)] = result.lines.map(::textBlock) }
        Log.d(TAG, "Found ${screen.lines.boxes.size} lines in ${found - started} ms, in ${result.language}, read in ${SystemClock.elapsedRealtime() - found} ms (${name(context, result.read)})")
        return result.language
    }

    private fun rects(lines: PaddleOcr.Lines) = lines.boxes.map { Rect(it.left, it.top, it.right, it.bottom) }

    /** [screenshot]'s lines, found by [ocr], or before */
    private fun screen(screenshot: Bitmap, ocr: PaddleOcr): Screen {
        synchronized(this) { last.get() }?.takeIf { it.of.get() === screenshot }?.let { return it }
        val picture = picture(screenshot)
        return Screen(WeakReference(screenshot), picture, ocr.find(picture)).also { synchronized(this) { last = SoftReference(it) } }
    }

    /** What the one character in [picture] may be, the likeliest first ([PaddleOcr.character]). Blocks. */
    fun character(context: Context, picture: Picture): List<PaddleOcr.Guess> = load(context, written).character(picture)

    /** Whose characters are written by hand: Chinese ones, else Japanese ones */
    private val written get() = ActiveLanguage.current.takeIf { it.hasKanji } ?: Language.JAPANESE

    /** Loads the models that read handwriting, if they aren't yet. Blocks. */
    fun prepare(context: Context) {
        load(context, written)
    }

    /** [bitmap]'s pixels; a screenshot from Android is a hardware bitmap, whose pixels can't be read */
    private fun picture(bitmap: Bitmap): Picture {
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        val pixels = IntArray(readable.width * readable.height)
        readable.getPixels(pixels, 0, readable.width, 0, 0, readable.width, readable.height)
        return Picture(readable.width, readable.height, pixels)
    }

    private fun textBlock(line: OcrLine) = TextBlock(
        line.text,
        Rect(line.bounds.left, line.bounds.top, line.bounds.right, line.bounds.bottom),
        line.characters.map { it?.let { box -> RectF(box.left, box.top, box.right, box.bottom) } },
        ocr = true,
        look = line.look,
    )

    private const val TAG = "YomitoriOcr"

    /** Whether reading [language] in pictures needs a model that isn't on the phone */
    fun isMissing(context: Context, language: Language): Boolean = RecognizerModel.of(language)?.isIn(folder(context)) == false

    /**
     * What several lines are read on at once: three of four cores (6 at most, which read fastest of
     * what was tried on a phone with 8), leaving some to the overlay. They end when there's nothing to read for a while.
     */
    private val workers: ExecutorService = (Runtime.getRuntime().availableProcessors() * 3 / 4).coerceIn(1, 6).let { count ->
        ThreadPoolExecutor(count, count, 10, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    }

    /** The finder of lines, which all languages share, and the APK's recognizer */
    private var detector: OcrModel? = null
    private var recognizer: OcrModel? = null

    private fun own(context: Context, language: Language) = RecognizerModel.of(language)?.takeIf { it.isIn(folder(context)) }

    /** What [language]'s reader is called in [loaded] */
    private fun name(context: Context, language: Language) = own(context, language)?.name ?: language.script.name

    /**
     * What reads [language]. Without its script's model on the phone, the APK's reads what it can of
     * it: Latin letters, but without their accents.
     */
    @Synchronized
    private fun load(context: Context, language: Language): PaddleOcr {
        val own = own(context, language)
        val key = name(context, language)
        loaded[key]?.let { return it }
        val started = SystemClock.elapsedRealtime()
        // Microsoft's builds send usage events and a device ID to Microsoft unless this is set before
        // the library is loaded (its docs/Privacy.md); setTelemetry alone comes too late for all of it
        Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)
        val env = OrtEnvironment.getEnvironment()
        env.setTelemetry(false)
        fun options(threads: Int) = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            // Not its warnings about the models' unused values
            setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR)
        }
        // The screen is one picture, looked at by several threads; its lines are read side by side ([workers]), each by one
        val finding = options(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        val reading = options(1)
        fun model(session: OrtSession): OcrModel {
            val input = session.inputNames.first()
            return OcrModel { values, shape ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape).use { tensor ->
                    session.run(mapOf(input to tensor)).use { result ->
                        val out = result[0] as OnnxTensor
                        // A copy already (the recognizer's is megabytes a line): its array, not another copy
                        val buffer = out.floatBuffer
                        val values = if (buffer.hasArray() && buffer.arrayOffset() == 0 && buffer.array().size == buffer.remaining()) buffer.array()
                        else FloatArray(buffer.remaining()).also { buffer.get(it) }
                        Tensor(values, out.info.shape)
                    }
                }
            }
        }
        fun asset(name: String) = context.assets.open("ocr/$name").use { it.readBytes() }
        val finder = detector ?: model(env.createSession(asset("det.onnx"), finding)).also { detector = it }
        val reader = if (own != null) model(env.createSession(own.modelFile(folder(context)).path, reading))
        else recognizer ?: model(env.createSession(asset("rec.onnx"), reading)).also { recognizer = it }
        val characters = when {
            own != null -> own.characters(folder(context))
            language.isJapanese -> asset("characters.txt").decodeToString()
            else -> RecognizerModel.chinese(asset("characters.txt").decodeToString())
        }
        return PaddleOcr(finder, reader, characters, columns = language.vertical, workers = workers).also {
            loaded[key] = it
            Log.d(TAG, "Models loaded in ${SystemClock.elapsedRealtime() - started} ms")
        }
    }
}
