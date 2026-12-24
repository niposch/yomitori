package de.niposch.yomitori.translation

import de.niposch.yomitori.language.ActiveLanguage
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import de.niposch.yomitori.BuildConfig
import de.niposch.yomitori.R
import de.niposch.yomitori.VerifiedDownload
import java.io.File

/**
 * Translation on the phone with LFM2 ([Lfm2Model]), run by llama.cpp ([Llm]): better than Firefox's
 * models with casual speech, slang and names, but a second or two a sentence, so for single
 * sentences only. The model is downloaded (Downloads); the APK has llama.cpp unless it's built
 * without it (-Pyomitori.lfm2=false). Everything here blocks; call it off the main thread.
 */
object Lfm2Translation {
    /** The model loaded, kept for the next sentence: loading it takes a moment. */
    private var loaded = 0L

    /**
     * Whether this phone's processor runs Yomitori's llama.cpp: on phones an ARMv8.2 one with dot
     * products and half floats (2018's Cortex-A55/A75 on), on the emulator one with AVX and F16C.
     */
    val supported: Boolean by lazy {
        val features = runCatching { File("/proc/cpuinfo").readLines() }.getOrDefault(emptyList())
            .filter { it.startsWith("Features") || it.startsWith("flags") }
            .flatMap { it.substringAfter(':').trim().split(' ') }
            .toSet()
        when (Build.SUPPORTED_ABIS.firstOrNull()) {
            "arm64-v8a" -> features.containsAll(listOf("asimddp", "fphp", "asimdhp"))
            "x86_64" -> features.containsAll(listOf("avx", "f16c"))
            else -> false
        }
    }

    /** Whether this APK has what runs LFM2 in it. */
    val inApk get() = BuildConfig.LFM2

    private fun file(context: Context) = File(context.applicationContext.noBackupFilesDir, Lfm2Model.FILE)

    /** Whether the model is on the phone. */
    fun isReady(context: Context) = file(context).isFile

    fun download(context: Context, onProgress: (Long, Long) -> Unit) = VerifiedDownload.download(Lfm2Model.URL, file(context), Lfm2Model.SHA256, onProgress)

    /** Takes the model off the phone; one loaded already goes on until Yomitori is closed. */
    fun delete(context: Context) {
        file(context).delete()
    }

    /** Why LFM2 can't translate here, to tell when it's asked for: not in this APK, the processor too old, or not downloaded; null if it can. */
    fun unavailable(context: Context): String? = when {
        !ActiveLanguage.current.isJapanese -> context.getString(R.string.translation_lfm2_japanese)
        !inApk -> context.getString(R.string.translation_lfm2_not_in_apk)
        !supported -> context.getString(R.string.translation_lfm2_unsupported)
        !isReady(context) -> context.getString(R.string.translation_lfm2_missing)
        else -> null
    }

    /**
     * [text] from [source] in [target]: by LFM2 between Japanese and English, and on with
     * Firefox's models into or from another language.
     */
    fun translate(context: Context, text: String, target: String, source: String = ActiveLanguage.current.code): String {
        unavailable(context)?.let { throw TranslationException(it) }
        val steps = Lfm2Model.steps(source, target) ?: throw TranslationException("LFM2 only translates from or into Japanese")
        var current = text
        for (step in steps) {
            current = if (step.lfm2) generate(context, current, step.to) else OnDeviceTranslation.translate(context, current, step.to, source = step.from)
        }
        return current
    }

    @Synchronized
    private fun generate(context: Context, text: String, target: String): String = try {
        if (loaded == 0L) {
            ParcelFileDescriptor.open(file(context), ParcelFileDescriptor.MODE_READ_ONLY).use { model ->
                loaded = Llm.load(model.fd, 0, Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            }
        }
        Lfm2Model.clean(String(Llm.generate(loaded, Lfm2Model.systemPrompt(target).toByteArray(), text.toByteArray(), Lfm2Model.MAX_TOKENS)))
    } catch (e: RuntimeException) {
        throw TranslationException(e.message ?: e.javaClass.simpleName, e)
    } catch (e: java.io.IOException) {
        throw TranslationException(e.message ?: e.javaClass.simpleName, e)
    }
}
