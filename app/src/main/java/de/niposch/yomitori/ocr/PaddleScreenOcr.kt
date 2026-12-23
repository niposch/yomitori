package de.niposch.yomitori.ocr

import java.io.File
import de.niposch.yomitori.language.Language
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

    /** Blocks until it's read, so call it off the main thread. */
    /** [onFound]: where the lines are on the screen, as soon as they're found, before they're read */
    fun recognize(context: Context, screenshot: Bitmap, onFound: (List<Rect>) -> Unit = {}): List<TextBlock> {
        val ocr = load(context, ActiveLanguage.current)
        val started = SystemClock.elapsedRealtime()
        val picture = picture(screenshot)
        val copied = SystemClock.elapsedRealtime()
        val lines = ocr.read(picture) { found -> onFound(found.map { Rect(it.left, it.top, it.right, it.bottom) }) }
        Log.d(TAG, "Pixels in ${copied - started} ms, read in ${SystemClock.elapsedRealtime() - copied} ms")
        return lines.map(::textBlock)
    }

    /** What the one character in [picture] may be, the likeliest first ([PaddleOcr.character]). Blocks. */
    fun character(context: Context, picture: Picture): List<PaddleOcr.Guess> = load(context, Language.JAPANESE).character(picture)

    /** Loads the models for Japanese, which read handwriting, if they aren't yet. Blocks. */
    fun prepare(context: Context) {
        load(context, Language.JAPANESE)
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

    /** The finder of lines, which all languages share, and the APK's recognizer */
    private var detector: OcrModel? = null
    private var recognizer: OcrModel? = null

    /**
     * What reads [language]. Without its script's model on the phone, the APK's reads what it can of
     * it: Latin letters, but without their accents.
     */
    @Synchronized
    private fun load(context: Context, language: Language): PaddleOcr {
        val own = RecognizerModel.of(language)?.takeIf { it.isIn(folder(context)) }
        val key = own?.name ?: language.script.name
        loaded[key]?.let { return it }
        val started = SystemClock.elapsedRealtime()
        // Microsoft's builds send usage events and a device ID to Microsoft unless this is set before
        // the library is loaded (its docs/Privacy.md); setTelemetry alone comes too late for all of it
        Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)
        val env = OrtEnvironment.getEnvironment()
        env.setTelemetry(false)
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            // Not its warnings about the models' unused values
            setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR)
        }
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
        val finder = detector ?: model(env.createSession(asset("det.onnx"), options)).also { detector = it }
        val reader = if (own != null) model(env.createSession(own.modelFile(folder(context)).path, options))
        else recognizer ?: model(env.createSession(asset("rec.onnx"), options)).also { recognizer = it }
        val characters = when {
            own != null -> own.characters(folder(context))
            language.isJapanese -> asset("characters.txt").decodeToString()
            else -> RecognizerModel.chinese(asset("characters.txt").decodeToString())
        }
        return PaddleOcr(finder, reader, characters, columns = language.vertical).also {
            loaded[key] = it
            Log.d(TAG, "Models loaded in ${SystemClock.elapsedRealtime() - started} ms")
        }
    }
}
