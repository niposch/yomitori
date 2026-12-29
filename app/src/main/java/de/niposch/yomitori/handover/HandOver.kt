package de.niposch.yomitori.handover

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import de.niposch.yomitori.Embedded
import de.niposch.yomitori.GrammarData
import de.niposch.yomitori.anki.AnkiSettings
import de.niposch.yomitori.anki.OfflineExamples
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.downloads.DictionaryWorker
import de.niposch.yomitori.downloads.Downloads
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.settings.SettingsFile
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Callable

/**
 * Yomitori and Kikitori hand each other their dictionaries, settings, Anki setup and history, so that
 * nothing is downloaded or set up twice, whichever was there first (docs/embedding.md). The app
 * that wants them asks the other's [HandOverProvider], which answers only the other of the two,
 * known by its signature.
 */
object HandOver {
    /** Goes up when an older app couldn't make sense of it */
    const val PROTOCOL = 1

    const val ABOUT = "about"
    const val TAKEN = "taken"
    const val DICTIONARIES = "dictionaries"
    const val SETTINGS = "settings"

    const val TITLES = "TITLES"
    private const val VERSION = "VERSION"
    private const val BYTES = "BYTES"
    private const val WORDS = "WORDS"
    private const val ANKI = "ANKI"
    private const val OWN = "OWN"
    private const val EXTRAS = "EXTRAS"
    private const val STARTERS = "STARTERS"

    private const val TAG = "YomitoriHandOver"
    private const val YOMITORI = "de.niposch.yomitori"
    private const val KIKITORI = "de.niposch.kikitori"

    /** SHA-256 of the certificates the published apps are signed with (each one's release workflow has its own) */
    private val CERTIFICATES = mapOf(
        YOMITORI to "ab39d3444d2dd92293b59d648ca630a1791bf8e7ad3e7afc03b56b9e6060cb64",
        KIKITORI to "f6c41a825f8309b934265c5e59a6efd6aed7e29492047a4f4092ae8c02dfa8c9",
    )

    /** What the other app has: its dictionaries' [titles], [bytes] big, whether words can be looked up, its deck, and whether Kikitori manages its [own] */
    class Offer(
        val from: String, val titles: List<String>, val bytes: Long, val words: Boolean, val anki: String?, val own: Boolean,
        internal val starters: List<String>, internal val extras: Bundle?,
    )

    /** The other app's names, the build of this one's kind first */
    private fun others(context: Context): List<String> {
        val other = if (Embedded.on) YOMITORI else KIKITORI
        val both = listOf(other, "$other.debug")
        return if (context.packageName.endsWith(".debug")) both.reversed() else both
    }

    /** Whether [name] is the other app, and not one that only calls itself that */
    fun trusts(context: Context, name: String?): Boolean {
        if (name == null || name !in others(context)) return false
        val packages = context.packageManager
        if (packages.checkSignatures(context.packageName, name) == PackageManager.SIGNATURE_MATCH) return true
        val certificate = CERTIFICATES[name] ?: return false
        val bytes = certificate.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return packages.hasSigningCertificate(name, bytes, PackageManager.CERT_INPUT_SHA256)
    }

    /** The other app, if it's installed */
    fun other(context: Context): String? = others(context).firstOrNull { trusts(context, it) }

    /** What the other app has; null if it isn't there, or is too old to say. It may have to be started, so not on the main thread */
    fun offer(context: Context): Offer? = others(context).filter { trusts(context, it) }.firstNotNullOfOrNull { name ->
        call(context, name, ABOUT)?.takeIf { it.getInt(VERSION) == PROTOCOL }?.let { offer(name, it) }
    }

    /** What this app has. Not on the main thread */
    fun here(context: Context): Offer = offer(context.packageName, about(context))

    private fun offer(name: String, it: Bundle) = Offer(
        name, it.getStringArray(TITLES).orEmpty().toList(), it.getLong(BYTES), it.getBoolean(WORDS), it.getString(ANKI), it.getBoolean(OWN),
        it.getStringArray(STARTERS).orEmpty().toList(), it.getBundle(EXTRAS),
    )

    /** What this app has, for the other */
    fun about(context: Context): Bundle {
        val dictionaries = DictionaryDb.get(context)
        val there = dictionaries.intact()
        val extras = extras(context).filterValues { it.isFile }
        return Bundle().apply {
            putInt(VERSION, PROTOCOL)
            putStringArray(TITLES, there.map { it.title }.toTypedArray())
            putLong(BYTES, File(context.filesDir, "dictionaries").listFiles().orEmpty().sumOf { it.length() } + extras.values.sumOf { it.length() })
            putBoolean(WORDS, Profiles(context).list().any { dictionaries.hasWords(profile = it.id) })
            putString(ANKI, AnkiSettings(context).cardFormat.takeIf { it.complete }?.deck)
            putBoolean(OWN, Embedded.on && Sharing.chosen(context) == false)
            putStringArray(STARTERS, Downloads.installed(context).toTypedArray())
            putBundle(EXTRAS, Bundle().apply { for (name in extras.keys) putBundle(name, language(name)?.let { OfflineExamples.kept(context, it) } ?: Bundle()) })
        }
    }

    /** What's downloaded besides the dictionaries that both apps have a use for, by a name that changes with its format */
    internal fun extras(context: Context): Map<String, File> = buildMap {
        put(GrammarData.file(context).name, GrammarData.file(context))
        for (language in Language.ALL) put(EXAMPLES + language.code, OfflineExamples.file(context, language))
    }

    private const val EXAMPLES = "examples-"
    private fun language(extra: String) = if (extra.startsWith(EXAMPLES)) Language.find(extra.removePrefix(EXAMPLES)) else null

    /**
     * Takes over all that [offer] has. The settings here are replaced; dictionaries here stay beside
     * those taken. With [move], the other app deletes its dictionaries once all of them are here.
     * [progress] gets how far it is, from 0 to 1. Not on the main thread, and it takes a minute or two.
     * If it fails, the other app still has everything.
     */
    fun take(context: Context, offer: Offer, move: Boolean, progress: (Float) -> Unit) {
        val app = context.applicationContext
        DictionaryWorker.executor.submit(Callable {
            val dictionaries = DictionaryDb.get(app)
            val before = dictionaries.dictionaries().mapTo(HashSet()) { it.title }
            try {
                if (offer.titles.isNotEmpty()) read(app, offer.from, DICTIONARIES) { input ->
                    dictionaries.importCollection(input) { read -> if (offer.bytes > 0) progress((read.toFloat() / offer.bytes).coerceIn(0f, 0.95f)) }
                }
                // A stream that ends early can look like one that's complete
                val here = dictionaries.intact().mapTo(HashSet()) { it.title }
                val missing = offer.titles.filter { it !in here }
                if (missing.isNotEmpty()) throw IOException("Didn't arrive: ${missing.joinToString(", ")}")
                takeSettings(app, offer.from)
            } catch (e: Exception) {
                // All or nothing: with only the dictionaries it would look set up, and not be offered again
                for (dictionary in dictionaries.dictionaries()) if (dictionary.title in offer.titles && dictionary.title !in before) dictionaries.delete(dictionary.id)
                throw e
            }
            for ((name, file) in extras(app)) if (offer.extras?.containsKey(name) == true && !file.isFile) {
                // Without one of them it's downloaded again, when it's asked for
                runCatching { takeExtra(app, offer, name, file) }.onFailure { Log.w(TAG, "Couldn't take $name", it) }
            }
            if (move) call(app, offer.from, TAKEN, Bundle().apply { putStringArray(TITLES, offer.titles.toTypedArray()) })
                ?: throw IOException("Kikitori didn't answer")
            progress(1f)
        }).let { future ->
            try {
                future.get()
            } catch (e: java.util.concurrent.ExecutionException) {
                throw e.cause ?: e
            }
        }
        Log.i(TAG, "Took ${offer.titles.size} dictionaries from ${offer.from}")
    }

    private fun takeSettings(context: Context, from: String) = read(context, from, SETTINGS) { input ->
        val read = SettingsFile.read(input)
        SettingsFile.apply(context, read.backup, Profiles(context).default)
        SettingsFile.addWords(context, read)
    }

    private fun takeExtra(context: Context, offer: Offer, name: String, file: File) {
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        try {
            read(context, offer.from, name) { input -> part.outputStream().use { input.copyTo(it) } }
            if (!part.renameTo(file)) throw IOException("Couldn't move $name into place")
        } finally {
            part.delete()
        }
        language(name)?.let { OfflineExamples.keep(context, it, offer.extras?.getBundle(name) ?: return@let) }
    }

    /**
     * Copies the other app's settings, and remembers which dictionaries it has, while this one uses
     * those: if the other is uninstalled, the Anki setup is still here and the same dictionaries are
     * downloaded again with one tap ([Sharing.wanted]). Only where there are no dictionaries of its own.
     */
    fun mirror(context: Context) {
        if (DictionaryDb.get(context).dictionaries().isNotEmpty()) return
        val offer = offer(context)?.takeIf { it.words } ?: return
        takeSettings(context, offer.from)
        Sharing.mirrored(context, offer.starters)
        Log.i(TAG, "Copied the settings of ${offer.from}")
    }

    /** The other app has the dictionaries [titles] now: here they go */
    internal fun taken(context: Context, titles: Set<String>) {
        val starters = Downloads.installed(context)
        val dictionaries = DictionaryDb.get(context)
        for (dictionary in dictionaries.dictionaries()) if (dictionary.title in titles) dictionaries.delete(dictionary.id)
        for (language in Language.ALL) OfflineExamples.remove(context, language)
        GrammarData.file(context).delete()
        Sharing.mirrored(context, starters)
        Sharing.choose(context, own = false)
    }

    /** Deletes the dictionaries here, as the other app's are used from now on. Not on the main thread */
    fun deleteHere(context: Context) = DictionaryWorker.executor.submit(Callable { taken(context, DictionaryDb.get(context).dictionaries().mapTo(HashSet()) { it.title }) }).get()

    private fun uri(name: String, path: String = "") = Uri.parse("content://$name.handover/$path")

    private fun call(context: Context, name: String, what: String, extras: Bundle? = null): Bundle? =
        runCatching { context.contentResolver.call(uri(name), what, null, extras) }.onFailure { Log.i(TAG, "$name doesn't answer: $it") }.getOrNull()

    /** The other app's [what], read to its end by [with]; fails if the other app did in the middle of it */
    private fun read(context: Context, name: String, what: String, with: (InputStream) -> Unit) {
        val pipe = context.contentResolver.openFileDescriptor(uri(name, what), "r") ?: throw IOException("Nothing from $name")
        ParcelFileDescriptor.AutoCloseInputStream(pipe).use { input ->
            // Who reads a zip in it closes it
            with(object : FilterInputStream(input) { override fun close() = Unit })
            // A zip's end isn't the pipe's
            val rest = ByteArray(1 shl 16)
            while (input.read(rest) >= 0) Unit
            pipe.checkError()
        }
    }
}
