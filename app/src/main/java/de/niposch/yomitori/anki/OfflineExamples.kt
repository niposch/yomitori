package de.niposch.yomitori.anki

import android.content.Context
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * Tatoeba's sentences on the phone ([ExampleCorpus]), so that a result's examples and a card's
 * come without asking Tatoeba's website: for Japanese the Tanaka Corpus from the EDRDG, Tatoeba's
 * furigana and its list of recordings (about 14 MB), made into one file of about 28 MB in
 * Yomitori's files; for another language Tatoeba's lists of its sentences, of those in the
 * language they're translated into, and of which is whose translation ([bytes]).
 *
 * The Japanese ones are on unless turned off, downloaded when they're missing, and again when
 * they're older than [UPDATE_DAYS] days (the EDRDG updates them every week), by itself only without
 * mobile data; the first time with the setup's other downloads. The others are bigger, so they only come when asked for.
 * [download] does it now, on any network. [installed] fills [ExampleCorpus.all]. Without a language, it's the one in use.
 */
object OfflineExamples {
    private const val TAG = "YomitoriExamples"
    private const val PREFS = "offline_examples"
    private const val UPDATE_DAYS = 30L

    /** How long after a download failed one is tried again by itself */
    private const val RETRY_MS = 60 * 60 * 1000L

    /** Translations into fewer than this (the packed list's bytes) are too few to be worth it: English has some for every language */
    private const val FEW_LINKS = 60_000L

    /** What the page says: downloading (with how far, 0–1), or what the phone has, or why it failed */
    data class Status(val working: Boolean, val progress: Float, val sentences: Int, val updated: Long, val size: Long, val error: String?)

    private val listeners = CopyOnWriteArraySet<(Status) -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    /** One at a time: each needs a good part of the memory */
    private val worker = Executors.newSingleThreadExecutor()

    /** How far those are that are asked for, by their language's code; the errors of those that failed, and when */
    private val working = ConcurrentHashMap<String, Float>()
    private val errors = ConcurrentHashMap<String, String>()
    private val failedAt = ConcurrentHashMap<String, Long>()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The Japanese ones' names are from when there were no others */
    private fun of(language: Language, name: String) = if (language.isJapanese) name else "$name-${language.code}"

    internal fun file(context: Context, language: Language) = File(context.applicationContext.filesDir, "examples/${of(language, "tatoeba")}.bin")

    /** About how much is downloaded for [language]'s, in bytes: its sentences and the English ones, as packed as Tatoeba has them */
    fun bytes(language: Language): Long = if (language.isJapanese) 14_000_000 else when (language.code) {
        "en" -> 38_000_000
        "ru" -> 45_000_000
        "de" -> 41_000_000
        "fr", "it" -> 38_000_000
        "tr" -> 36_000_000
        "es", "pt" -> 34_000_000
        else -> 28_000_000
    }

    /** Whether the phone keeps the sentences: the Japanese ones by default */
    fun enabled(context: Context, language: Language = ActiveLanguage.current): Boolean = prefs(context).getBoolean(of(language, "enabled"), language.isJapanese)

    /** What's known of [language]'s file, for the app it's handed to ([HandOver]) */
    fun kept(context: Context, language: Language) = Bundle().apply {
        putInt("sentences", prefs(context).getInt(of(language, "sentences"), 0))
        putLong("updated", prefs(context).getLong(of(language, "updated"), 0))
    }

    /** [language]'s file was put in its place by another app, which said this of it ([kept]) */
    fun keep(context: Context, language: Language, said: Bundle) {
        prefs(context).edit().putBoolean(of(language, "enabled"), true)
            .putInt(of(language, "sentences"), said.getInt("sentences")).putLong(of(language, "updated"), said.getLong("updated")).apply()
        notifyListeners(context)
    }

    /** Deletes [language]'s file, but leaves the setting as it is */
    fun remove(context: Context, language: Language) = synchronized(this) {
        ExampleCorpus.all.remove(language.code)?.close()
        file(context, language).delete()
        prefs(context).edit().remove(of(language, "sentences")).remove(of(language, "updated")).apply()
    }

    /** Turns it on (and downloads, if it may now) or off (and deletes the file) */
    fun setEnabled(context: Context, on: Boolean, language: Language = ActiveLanguage.current) {
        prefs(context).edit().putBoolean(of(language, "enabled"), on).apply()
        if (on) {
            start(context, first = true, language)
        } else {
            synchronized(this) {
                ExampleCorpus.all.remove(language.code)?.close()
                file(context, language).delete()
                prefs(context).edit().remove(of(language, "sentences")).remove(of(language, "updated")).apply()
                errors.remove(language.code)
            }
        }
        notifyListeners(context)
    }

    /**
     * Opens the file the phone has, if it's on, and downloads it if it's old and the network is no
     * mobile data. One that was never there is the setup's or the downloads page's to get, where
     * it shows; here only if it's asked for ([first]).
     */
    fun start(context: Context, first: Boolean = false, language: Language = ActiveLanguage.current) {
        // Another language's may be next
        for (other in Language.ALL) if (other != language) installed(context, other)
        if (!enabled(context, language)) return
        val there = installed(context, language) != null
        val updated = prefs(context).getLong(of(language, "updated"), 0)
        if (updated == 0L && !first) return
        val stale = language.isJapanese && System.currentTimeMillis() - updated > UPDATE_DAYS * 24 * 60 * 60 * 1000
        val retry = System.currentTimeMillis() - (failedAt[language.code] ?: 0) > RETRY_MS
        if ((!there || stale) && !metered(context) && retry) download(context, language)
    }

    /** The sentences the phone has, opened; null if it has none or they're off */
    fun installed(context: Context, language: Language = ActiveLanguage.current): ExampleCorpus? = synchronized(this) {
        ExampleCorpus.all[language.code] ?: if (!enabled(context, language)) null else file(context, language).takeIf { it.exists() }?.let { f ->
            runCatching { open(context, f, language) }.onFailure { Log.w(TAG, "Couldn't open ${f.name}", it) }.getOrNull()
                ?.also { ExampleCorpus.all[language.code] = it }
        }
    }

    private fun open(context: Context, file: File, language: Language) = ExampleCorpus.open(file, language).also { corpus ->
        val dictionaries = DictionaryDb.get(context.applicationContext)
        if (!language.isJapanese) corpus.forms = { word -> dictionaries.wordForms(word).orEmpty().map { it.text } }
    }

    /** Downloads and makes the file now, on any network, unless it's under way */
    fun download(context: Context, language: Language = ActiveLanguage.current) {
        val app = context.applicationContext
        if (working.putIfAbsent(language.code, 0f) != null) return
        errors.remove(language.code)
        notifyListeners(app)
        worker.execute {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val dir = File(app.cacheDir, "examples").apply { mkdirs() }
            fun failed(why: String) {
                errors[language.code] = why
                failedAt[language.code] = System.currentTimeMillis()
            }
            try {
                val out = file(app, language).apply { parentFile?.mkdirs() }
                val built = File(out.path + ".new")
                val count = if (language.isJapanese) japanese(app, dir, built) else pairs(app, language, dir, built)
                synchronized(this) {
                    val old = ExampleCorpus.all.remove(language.code)
                    if (!built.renameTo(out)) throw IOException("Couldn't move ${out.name} into place")
                    if (enabled(app, language)) ExampleCorpus.all[language.code] = open(app, out, language) else out.delete()
                    old?.close()
                }
                prefs(app).edit().putInt(of(language, "sentences"), count).putLong(of(language, "updated"), System.currentTimeMillis()).apply()
                Log.i(TAG, "Made $count example sentences in ${language.code}, ${out.length()} bytes")
            } catch (e: Exception) {
                Log.w(TAG, "Downloading the example sentences failed", e)
                failed(e.message ?: e.javaClass.simpleName)
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "Making the example sentences ran out of memory", e)
                failed("out of memory")
            } finally {
                dir.deleteRecursively()
                working.remove(language.code)
                notifyListeners(app)
            }
        }
    }

    private fun japanese(app: Context, dir: File, built: File): Int {
        val step = { done: Float -> step(app, Language.JAPANESE, done) }
        val examples = File(dir, "examples.utf.gz")
        val furigana = File(dir, "jpn_transcriptions.tsv.bz2")
        val audio = File(dir, "jpn_sentences_with_audio.tsv.bz2")
        fetch(ExampleCorpus.EXAMPLES_URL, examples) { step(it * 0.45f) }
        fetch(ExampleCorpus.FURIGANA_URL, furigana) { step(0.45f + it * 0.2f) }
        fetch(ExampleCorpus.AUDIO_URL, audio) {}
        return ExampleCorpus.build(
            { GZIPInputStream(examples.inputStream().buffered(1 shl 16)) },
            Bzip2InputStream(furigana.inputStream()),
            Bzip2InputStream(audio.inputStream()),
            built,
        ) { step(0.65f + it * 0.35f) }
    }

    /** [language]'s from Tatoeba, translated as the profile translates, or into English where it has next to none of those */
    private fun pairs(app: Context, language: Language, dir: File, built: File): Int {
        val step = { done: Float -> step(app, language, done) }
        val from = language.tatoeba
        val links = File(dir, "links.tsv.bz2")
        var into = ExampleSentences.translationOf(language)
        fun linksTo(other: String) = fetch("$TATOEBA/$from/$from-${other}_links.tsv.bz2", links) {}
        val enough = into == "eng" || runCatching { linksTo(into) }.isSuccess && links.length() >= FEW_LINKS
        if (!enough && language.code != "en") into = "eng"
        if (into == "eng") linksTo(into)
        step(0.05f)
        val sentences = File(dir, "sentences.tsv.bz2")
        val translations = File(dir, "translations.tsv.bz2")
        val audio = File(dir, "audio.tsv.bz2")
        fetch("$TATOEBA/$from/${from}_sentences.tsv.bz2", sentences) { step(0.05f + it * 0.15f) }
        fetch("$TATOEBA/$into/${into}_sentences.tsv.bz2", translations) { step(0.2f + it * 0.3f) }
        // Not every language has recordings
        val recorded = runCatching { fetch("$TATOEBA/$from/${from}_sentences_with_audio.tsv.bz2", audio) {} }.isSuccess
        return ExampleCorpus.buildPairs(
            language, Bzip2InputStream(sentences.inputStream()), Bzip2InputStream(links.inputStream()), Bzip2InputStream(translations.inputStream()),
            if (recorded) Bzip2InputStream(audio.inputStream()) else null, built,
        ) { step(0.5f + it * 0.5f) }
    }

    private const val TATOEBA = "https://downloads.tatoeba.org/exports/per_language"

    fun status(context: Context, language: Language = ActiveLanguage.current): Status {
        val prefs = prefs(context)
        val done = working[language.code]
        return Status(done != null, done ?: 0f, prefs.getInt(of(language, "sentences"), 0), prefs.getLong(of(language, "updated"), 0), file(context, language).length(), errors[language.code])
    }

    /** Calls [listener] on the main thread whenever the status changes, until [removeListener] */
    fun addListener(listener: (Status) -> Unit) = listeners.add(listener)

    fun removeListener(listener: (Status) -> Unit) = listeners.remove(listener)

    private var lastStep = 0f

    private fun step(context: Context, language: Language, done: Float) {
        working[language.code] = done
        if (done - lastStep in 0f..0.02f && done < 1f) return
        lastStep = done
        notifyListeners(context)
    }

    private fun notifyListeners(context: Context) {
        val status = status(context)
        main.post { listeners.forEach { it(status) } }
    }

    private fun metered(context: Context) =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false

    /** Downloads [url] to [file], telling [progress] how far it is (0–1) if the size is known */
    private fun fetch(url: String, file: File, progress: (Float) -> Unit) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "Yomitori")
        try {
            if (connection.responseCode !in 200..299) throw IOException("${URL(url).host} answered ${connection.responseCode}")
            val length = connection.contentLengthLong
            connection.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        total += n
                        if (length > 0) progress(total.toFloat() / length)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
