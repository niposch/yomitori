package de.niposch.yomitori.language

import de.niposch.yomitori.japanese.Grammar
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * What's said of each language's grammar, and what finds it in a sentence: the Markdown files of
 * the repository's grammar folder, one a language (its README.md says how they're written). The
 * app has a copy of them, and takes newer ones from GitHub ([update]), so that a correction needs
 * no new version of the app. A file that needs one says so with its format ([FORMAT]).
 */
object GrammarFiles {
    /** The files' format this version reads: a file with a higher one waits for a newer app */
    const val FORMAT = 1

    /** The file with what the tables of a word's forms say where a language's own file has nothing of it */
    const val FORMS = "forms"

    /** An entry of a file: under the heading [tab], with its [text] and the fields after it */
    class Entry(val tab: String, val name: String, val text: String, private val fields: List<Pair<String, String>>) {
        val id = all("Id").single().trim('`')
        val form = all("Form").joinToString("; ")

        /** Sentences for people to read */
        val examples: List<Example> = all("Example").map { example ->
            val written = example.replace(LINK, "")
            Example(written.substringBefore(" = ").trim(), written.substringAfter(" = ", "").trim())
        }

        /** Sentences it must be found in, besides [examples] */
        val checks = all("Check")

        /** What finds it, one of them being enough: Japanese ones in JplensSequence's language, Chinese ones as regular expressions */
        val find = all("Find").map { it.trim('`') }

        /** The names of its fields */
        val names get() = fields.map { it.first }.toSet()

        private fun all(field: String) = fields.filter { it.first == field }.map { it.second }
    }

    /** A sentence with its [translation] (empty if it has none, as English ones); the entry's form in it, if that's in bold (**…**), is at [marked] */
    class Example(written: String, val translation: String) {
        val sentence = written.replace("**", "")
        val marked: List<IntRange> = written.split("**").let { parts ->
            var at = 0
            parts.mapIndexedNotNull { i, part -> (at until at + part.length).also { at += part.length }.takeIf { i % 2 == 1 && part.isNotEmpty() } }
        }
    }

    /** A file needs a newer version of the app */
    class TooNew : IOException("Its format is newer than $FORMAT")

    /** Where the newer files are kept; null: only the app's own are used */
    @Volatile
    var folder: File? = null
        private set

    private val read = HashMap<String, List<Entry>>()

    /** Keeps the newer files in [folder] from now on, and uses those there */
    fun useFolder(folder: File?) = synchronized(read) {
        this.folder = folder
        read.clear()
    }

    /** The entries of the file for [code], in its order: the same list until there's a newer file; empty if there's no such file */
    fun entries(code: String): List<Entry> = synchronized(read) {
        read.getOrPut(code) { newer(code) ?: own(code) }
    }

    private fun own(code: String): List<Entry> =
        GrammarFiles::class.java.getResourceAsStream("/de/niposch/yomitori/grammar/$code.md")?.use { parse(it.reader().readText()) }.orEmpty()

    private fun newer(code: String): List<Entry>? = folder?.let { File(it, "$code.md") }?.takeIf { it.isFile }?.let { file ->
        runCatching { checked(code, file.readText()) }.getOrNull()
    }

    /** What's made of the entries for [code], made again only when there are newer ones */
    class Made<T>(private val code: String, private val make: (List<Entry>) -> T) {
        @Volatile
        private var made: Pair<List<Entry>, T>? = null

        fun get(): T {
            val entries = entries(code)
            made?.let { if (it.first === entries) return it.second }
            return make(entries).also { made = entries to it }
        }
    }

    // ---- Reading -------------------------------------------------------------------------------

    /**
     * The entries of a file's [text]. Fields it doesn't know are kept but not used, so that new
     * ones don't need a new format unless an entry is wrong without them. Throws [TooNew], or
     * [IOException] if it isn't such a file.
     */
    fun parse(text: String): List<Entry> {
        val lines = COMMENT.replace(text.removePrefix("\uFEFF"), "").lines().map { it.trim() }
        val format = lines.takeWhile { !it.startsWith("# ") }.firstNotNullOfOrNull { FORMAT_LINE.matchEntire(it) } ?: throw IOException("It has no format")
        if (format.groupValues[1].toInt() > FORMAT) throw TooNew()
        val entries = ArrayList<Entry>()
        var tab = ""
        var name: String? = null
        val words = ArrayList<String>()
        val fields = ArrayList<Pair<String, String>>()
        fun finish() {
            val named = name ?: return
            entries += try {
                Entry(tab, named, words.joinToString(" "), fields.toList()).also { if (it.id.isEmpty() || it.text.isEmpty()) throw IOException("No id or text") }
            } catch (e: Exception) {
                throw IOException("$named can't be read", e)
            }
            name = null
            words.clear()
            fields.clear()
        }
        for (line in lines) {
            val field = FIELD.matchEntire(line)
            when {
                line.startsWith("# ") -> {
                    finish()
                    tab = line.drop(2).trim()
                }
                line.startsWith("## ") -> {
                    finish()
                    name = line.drop(3).trim()
                }
                name == null || line.isEmpty() -> {}
                field != null -> fields += field.groupValues[1] to field.groupValues[2]
                else -> words += line
            }
        }
        finish()
        if (entries.isEmpty()) throw IOException("It has no entries")
        entries.groupBy { it.id }.values.firstOrNull { it.size > 1 }?.let { throw IOException("Two entries are ${it[0].id}") }
        return entries
    }

    /** The entries of a newer file for [code], which must be whole and usable: what's wrong here would be missing in the app */
    internal fun checked(code: String, text: String): List<Entry> {
        val entries = parse(text)
        if (entries.size < own(code).size / 2) throw IOException("It lacks most entries")
        try {
            for (entry in entries) for (find in entry.find) if (code == "zh") Regex(find) else if (code == "ja") Grammar.check(find)
        } catch (e: RuntimeException) {
            throw IOException("It has a rule that can't be read", e)
        }
        return entries
    }

    /** Throws if the expressions of [entries] take long to search a text, as a careless one can: every lookup would wait for it */
    internal fun tryOut(entries: List<Entry>, most: Long = 5000) {
        val text = entries.joinToString("") { e -> e.examples.joinToString("") { it.sentence } }.take(3000) + "的".repeat(300) + "一不".repeat(150)
        val trying = thread(isDaemon = true) { for (entry in entries) for (find in entry.find) Regex(find).findAll(text).count() }
        trying.join(most)
        if (trying.isAlive) throw IOException("Finding its entries takes too long")
    }

    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val FORMAT_LINE = Regex("Format: (\\d{1,6})")
    private val FIELD = Regex("- ([A-Z][a-z]+): (.+)")

    /** Where an example is from, after it */
    private val LINK = Regex(" \\[[^\\]]*\\]\\(\\S+\\)$")

    // ---- Newer files ---------------------------------------------------------------------------

    /** Whether the last look for [code] found a file that only a newer version of the app reads */
    fun needsNewerApp(code: String): Boolean = folder?.let { File(it, "$code.newer").isFile } == true

    /**
     * Takes a newer file for [code] from [from], if there's one and a day has passed since the
     * last look (an hour, if that failed). One that's broken, or for a newer app, changes nothing. Slow
     * (it asks the network), except when it isn't time. Returns whether there's a newer file now.
     */
    fun update(code: String, from: String = SOURCE, now: Long = System.currentTimeMillis()): Boolean {
        val folder = folder ?: return false
        val state = File(folder, "$code.state")
        synchronized(this) {
            // The time to look again, and what the file taken is called by the server
            val (due, tag) = state.takeIf { it.isFile }?.readText()?.split('\n').orEmpty().let { (it.getOrNull(0)?.toLongOrNull() ?: 0L) to it.getOrNull(1).orEmpty() }
            // The clock may have been set back
            if (now < due && due - now <= DAY) return false
            folder.mkdirs()
            state.writeText("${now + HOUR}\n$tag")
            val connection = URL("$from/$code.md").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.setRequestProperty("User-Agent", "Yomitori")
                if (tag.isNotEmpty()) connection.setRequestProperty("If-None-Match", tag)
                val status = connection.responseCode
                if (status != 200) {
                    // Not changed, or not there (yet); others may pass
                    if (status == 304 || status == 404) state.writeText("${now + DAY}\n$tag")
                    return false
                }
                val bytes = connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val part = ByteArray(16384)
                    while (out.size() <= MOST) out.write(part, 0, input.read(part).takeIf { it > 0 } ?: break)
                    out.toByteArray()
                }
                val text = bytes.toString(Charsets.UTF_8)
                val newer = File(folder, "$code.newer")
                val entries = try {
                    if (bytes.size > MOST) throw IOException("It's too long")
                    checked(code, text).also { if (code == "zh") tryOut(it) }
                } catch (e: IOException) {
                    state.writeText("${now + DAY}\n$tag")
                    if (e !is TooNew) throw e
                    newer.writeText("")
                    return false
                }
                val file = File(folder, "$code.md")
                val whole = File(folder, "$code.part")
                whole.writeText(text)
                if (!whole.renameTo(file)) throw IOException("$file can't be written")
                newer.delete()
                state.writeText("${now + DAY}\n${connection.getHeaderField("ETag").orEmpty()}")
                synchronized(read) { read[code] = entries }
                return true
            } finally {
                connection.disconnect()
            }
        }
    }

    private const val SOURCE = "https://raw.githubusercontent.com/niposch/yomitori/master/grammar"
    /** Bytes: far more than any of the files has */
    private const val MOST = 2_000_000
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
}
