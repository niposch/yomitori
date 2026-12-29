package de.niposch.yomitori.downloads

import de.niposch.yomitori.translation.FirefoxModels
import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.ocr.RecognizerModel
import de.niposch.yomitori.ocr.PaddleScreenOcr
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.ActiveLanguage
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import de.niposch.yomitori.Embedded
import de.niposch.yomitori.GrammarData
import de.niposch.yomitori.R
import de.niposch.yomitori.anki.OfflineExamples
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.DictionaryUpdates
import de.niposch.yomitori.dictionary.StarterDictionaries
import de.niposch.yomitori.dictionary.StarterDictionaries.Kind
import de.niposch.yomitori.dictionary.StarterDictionaries.Starter
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.japanese.SudachiWords
import de.niposch.yomitori.translation.Lfm2Model
import de.niposch.yomitori.translation.Lfm2Translation
import de.niposch.yomitori.translation.OnDeviceTranslation
import de.niposch.yomitori.translation.TranslationSettings
import java.io.File
import java.net.UnknownHostException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Imports and deletes run one at a time, and outlive the screen that started them. */
object DictionaryWorker {
    val executor: ExecutorService = Executors.newSingleThreadExecutor()
}

/**
 * Everything Yomitori downloads to work without a connection, in one place: the recommended
 * dictionaries, the translation's models and Tatoeba's sentences. They
 * download side by side, and a dictionary is imported as soon as it's there, while the others
 * still download; the imports themselves go one after the other ([DictionaryWorker]), each using
 * several threads already. It goes on whichever screen shows, and with Yomitori in the background
 * ([DownloadService]). Its state is read and changed on the main thread only.
 */
object Downloads {
    /** Something to download, of about [bytes]; a dictionary if it has a [starter] */
    class Item(val name: String, val about: String, val bytes: Long, val starter: Starter? = null)

    sealed interface State {
        /** Not on the phone */
        data object Missing : State

        data object Installed : State

        /** Going: [step] says what it's doing; how far that is, and how far all of it is, from 0 to 1, if known */
        data class Working(val step: Step, val done: Float?, val overall: Float) : State

        data class Failed(val message: String) : State
    }

    enum class Step { WAITING, DOWNLOADING, ADDING }

    const val EXAMPLES = "examples"
    /** The translation from a language and the recognizer of a script, whose name follows */
    private const val TRANSLATION = "translation-"
    private const val OCR = "ocr-"
    const val GRAMMAR = "grammar"
    const val LFM2 = "lfm2"

    private const val TAG = "YomitoriDownloads"

    /** How much of a dictionary's work its download counts as; the rest is the import */
    private const val DOWNLOAD_SHARE = 0.6f

    /** A download tells how far it is this often at most, in ms */
    private const val TELL_MS = 200L

    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newCachedThreadPool()

    /** What's going, or failed; what isn't in it is on the phone or not */
    private val states = HashMap<String, State>()

    /** What was asked for since nothing was going last, for how far all of it is */
    private val asked = LinkedHashSet<String>()

    /** Told on the main thread each time a state changes */
    val listeners = LinkedHashSet<() -> Unit>()

    /** Set while Tatoeba's sentences were asked for here */
    private var examplesListener: ((OfflineExamples.Status) -> Unit)? = null

    private fun followExamples(app: Context) {
        examplesListener?.let(OfflineExamples::removeListener)
        examplesListener = { _: OfflineExamples.Status ->
            // As it is now: what's told may be from before the download began
            for (language in Language.ALL) if (states[examples(language)] is State.Working) {
                val status = OfflineExamples.status(app, language)
                if (!status.working) set(examples(language), status.error?.let(State::Failed))
            }
            tell()
        }.also(OfflineExamples::addListener)
    }

    /** Everything there is to download for the languages read, by its id, each language's dictionaries first */
    fun items(context: Context): Map<String, Item> {
        val out = LinkedHashMap<String, Item>()
        for (reading in Languages.reading(context)) {
            val language = reading.language
            for (starter in starters(reading)) {
                val name = starter.into?.let { context.getString(R.string.starter_into, starter.name, Languages.english(it)) } ?: starter.name
                out[starter.id] = Item(name, context.getString(about(reading, starter)), starter.bytes, starter)
            }
            if (!Embedded.on) RecognizerModel.of(language)?.let { out[OCR + it.name] = Item(context.getString(R.string.download_ocr), context.getString(R.string.download_ocr_about), it.bytes) }
            // One of Firefox's models, or two, through English
            val pairs = FirefoxModels.pairs(language.code, reading.target).size
            if (OnDeviceTranslation.inApk) out[translation(language)] = Item(
                context.getString(R.string.download_translation), context.getString(R.string.download_translation_about),
                if (language.isJapanese) 30_000_000L + 40_000_000L * pairs else 45_000_000L * pairs,
            )
            out[examples(language)] = Item(context.getString(R.string.download_examples), context.getString(R.string.download_examples_about), OfflineExamples.bytes(language))
            if (!language.isJapanese) continue
            out[GRAMMAR] = Item(context.getString(R.string.download_grammar), context.getString(R.string.download_grammar_about), SudachiWords.DICTIONARY_BYTES)
            if (LFM2_RUNS) out[LFM2] = Item(context.getString(R.string.download_lfm2), context.getString(R.string.download_lfm2_about), Lfm2Model.BYTES)
        }
        return out
    }

    /** What the things to download are for, with those of a kind together ([ids]), of which one is enough */
    class Group(val title: Int, val about: Int, val ids: List<String>, val language: Language)

    /** The dictionaries offered for a language, for who speaks the one it's translated into */
    private fun starters(reading: Languages.Reading): List<Starter> = StarterDictionaries.of(reading.language.code, reading.target, reading.own)

    /** The language read now */
    fun current(context: Context): List<Languages.Reading> = Languages.reading(context).filter { it.language == ActiveLanguage.current }

    /** The dictionaries offered for the language read now */
    fun starters(context: Context): List<Starter> = current(context).flatMap(::starters)

    private fun translation(language: Language) = TRANSLATION + language.code

    /** Tatoeba's sentences in [language] */
    private fun examples(language: Language) = if (language.isJapanese) EXAMPLES else "$EXAMPLES-${language.code}"

    /** The language of the sentences whose id is [id]; null if it's something else's */
    private fun ofExamples(id: String): Language? = if (id == EXAMPLES) Language.JAPANESE else if (id.startsWith("$EXAMPLES-")) Language.find(id.removePrefix("$EXAMPLES-")) else null

    /** What's needed to look words up in languages [of] those read: their dictionaries, and what reads their scripts in pictures */
    fun dictionaries(of: List<Languages.Reading>): List<Group> {
        val scripts = HashSet<String>()
        return of.flatMap { reading ->
            groups(starters(reading), reading.language) + listOfNotNull(
                // Spanish and German have the same
                RecognizerModel.of(reading.language)?.takeIf { !Embedded.on && scripts.add(it.name) }?.let { Group(R.string.download_ocr, R.string.download_ocr_about, listOf(OCR + it.name), reading.language) },
            )
        }
    }

    private fun groups(starters: List<Starter>, language: Language) = listOf(
        group(Kind.WORDS, R.string.group_words, R.string.group_words_about),
        group(Kind.NAMES, R.string.group_names, R.string.group_names_about),
        group(Kind.KANJI, R.string.group_kanji, R.string.group_kanji_about),
        group(Kind.FREQUENCY, R.string.group_frequency, R.string.group_frequency_about),
    ).map { (kind, title, about) -> Group(title, about, starters.filter { it.kind == kind }.map { it.id }, language) }.filter { it.ids.isNotEmpty() }

    private fun group(kind: Kind, title: Int, about: Int) = Triple(kind, title, about)

    /** Whether LFM2 is any use here */
    private val LFM2_RUNS by lazy { Lfm2Translation.inApk && Lfm2Translation.supported }

    /** What there is besides the dictionaries for languages [of] those read */
    fun others(of: List<Languages.Reading>): List<Group> = of.map { it.language }.flatMap { language ->
        listOfNotNull(Group(R.string.download_translation, R.string.download_translation_about, listOf(translation(language)), language).takeIf { OnDeviceTranslation.inApk }) +
            Group(R.string.download_examples, R.string.download_examples_about, listOf(examples(language)), language) + if (language.isJapanese) japanese else emptyList()
    }

    private val japanese by lazy { listOfNotNull(
        Group(R.string.download_grammar, R.string.download_grammar_about, listOf(GRAMMAR), Language.JAPANESE),
        Group(R.string.download_lfm2, R.string.download_lfm2_about, listOf(LFM2), Language.JAPANESE).takeIf { LFM2_RUNS },
    ) }

    /** What tells the dictionaries of a kind apart, where there are several */
    private fun about(reading: Languages.Reading, starter: Starter) = when (starter.id) {
        "JPDB" -> R.string.starter_frequency
        "BCCWJ" -> R.string.starter_frequency_books
        "Jiten" -> R.string.starter_frequency_media
        "KANJIDIC" -> R.string.group_kanji_about
        else -> if (starter.into == starter.language && starter.into != "en") R.string.starter_own
        else if (starter.native && starter.into != starter.language && starter.kind == Kind.WORDS) R.string.starter_native else groups(starters(reading), reading.language).first { starter.id in it.ids }.about
    }

    fun state(context: Context, id: String): State {
        ofExamples(id)?.let { language ->
            // It says itself how far it is, and may be downloading by itself
            val status = OfflineExamples.status(context, language)
            if (status.working) return State.Working(Step.DOWNLOADING, status.progress, status.progress)
        }
        states[id]?.let { if (it is State.Working || !isInstalled(context, id)) return it }
        return if (isInstalled(context, id)) State.Installed else State.Missing
    }

    private fun isInstalled(context: Context, id: String): Boolean = when (id) {
        GRAMMAR -> GrammarData.isReady(context)
        LFM2 -> Lfm2Translation.isReady(context)
        else -> when {
            id.startsWith(TRANSLATION) -> id.removePrefix(TRANSLATION).let { code -> OnDeviceTranslation.isReady(context, target(context, code), code) }
            id.startsWith(OCR) -> model(id)?.isIn(PaddleScreenOcr.folder(context)) ?: true
            ofExamples(id) != null -> ofExamples(id)!!.let { OfflineExamples.enabled(context, it) && OfflineExamples.status(context, it).sentences > 0 }
            else -> Languages.reading(context).flatMap(::starters).firstOrNull { it.id == id }?.isIn(DictionaryDb.get(context).intact()) ?: false
        }
    }

    /** The language that [code]'s is translated into */
    private fun target(context: Context, code: String) =
        Languages.reading(context).firstOrNull { it.language.code == code }?.target ?: TranslationSettings(context).target

    /** The recognizer whose id is [id] */
    private fun model(id: String): RecognizerModel? = Language.ALL.firstNotNullOfOrNull { language -> RecognizerModel.of(language)?.takeIf { OCR + it.name == id } }

    /** Whether [id] is a dictionary, or what reads a script: what looking words up needs */
    private fun isDictionary(id: String) = !id.startsWith(TRANSLATION) && ofExamples(id) == null && id !in listOf(GRAMMAR, LFM2)

    /** What's ticked to begin with for languages [of] those read: all but the dictionaries that aren't recommended, or aren't needed with those there are */
    fun preselected(context: Context, of: List<Languages.Reading>): Set<String> = of.flatMapTo(LinkedHashSet()) { reading ->
        val language = reading.language
        // Those for another language are no reason not to need one's own
        val there = DictionaryDb.get(context).intact().filter { it.language == language.code }
        val dictionaries = StarterDictionaries.preselected(there, starters(reading)).map { it.id }
        dictionaries + (if (Embedded.on) emptyList() else listOfNotNull(RecognizerModel.of(language)?.let { OCR + it.name }, translation(language))) + listOfNotNull(EXAMPLES.takeIf { language.isJapanese }, GRAMMAR.takeIf { Embedded.on && language.isJapanese })
    }.filterTo(LinkedHashSet()) { state(context, it).let { s -> s == State.Missing || s is State.Failed } }

    /** What's on the phone of all there is to download, but for what only this app has a use for */
    fun installed(context: Context): List<String> = items(context).keys.filter { !it.startsWith(OCR) && !it.startsWith(TRANSLATION) && it != LFM2 && state(context, it) == State.Installed }

    /** The dictionaries from here whose files are damaged: neither installed nor missing by choice, so they're offered again */
    fun damaged(context: Context): List<String> {
        val damaged = DictionaryDb.get(context).damaged().ifEmpty { return emptyList() }
        return Languages.reading(context).flatMap(::starters).filter { it.isIn(damaged) }.map { it.id }.distinct()
    }

    val working get() = states.values.any { it is State.Working }

    /** Whether a dictionary is on its way */
    val dictionariesWorking get() = states.any { isDictionary(it.key) && it.value is State.Working }

    /** Whether dictionaries were among what was asked for last */
    val dictionariesAsked get() = asked.any(::isDictionary)

    /** Whether a dictionary asked for last failed */
    val dictionariesFailed get() = states.any { isDictionary(it.key) && it.value is State.Failed }

    /** The names of what failed, among what was asked for last */
    val failed get() = states.filter { it.value is State.Failed }.keys.toList()

    /** How far all that was asked for is, from 0 to 1, a big file counting for more */
    fun overall(context: Context): Float {
        val items = items(context).filterKeys { it in asked }
        val total = items.values.sumOf { it.bytes }.takeIf { it > 0 } ?: return 0f
        return items.entries.sumOf { (id, item) ->
            item.bytes * when (val state = state(context, id)) {
                is State.Working -> state.overall.toDouble()
                State.Installed -> 1.0
                else -> 0.0
            }
        }.toFloat() / total
    }

    /** Downloads what reads the language's script in pictures ([RecognizerModel]) */
    fun startReading(context: Context) = start(context, listOfNotNull(RecognizerModel.of(ActiveLanguage.current)?.let { OCR + it.name }))

    /** Downloads those of [ids] that aren't on the phone or on their way */
    fun start(context: Context, ids: Collection<String>) {
        val app = context.applicationContext
        val wanted = ids.filter { id -> state(app, id).let { it == State.Missing || it is State.Failed } }
        if (wanted.isEmpty()) return
        if (!working) {
            asked.clear()
            states.clear()
        }
        asked += wanted
        val starters = Languages.reading(app).flatMap(::starters)
        starters.filter { it.kind == Kind.WORDS && it.id in wanted }.mapTo(words) { it.id }
        for (id in wanted) states[id] = State.Working(Step.WAITING, null, 0f)
        tell()
        DownloadService.start(app)
        for (id in wanted) {
            when (id) {
                GRAMMAR -> work(app, id) {
                    GrammarData.download(app) { done, total ->
                        val part = (done.toFloat() / (if (total > 0) total else SudachiWords.DICTIONARY_BYTES)).coerceIn(0f, 1f)
                        main.post { set(id, State.Working(if (part < 1f) Step.DOWNLOADING else Step.ADDING, part.takeIf { it < 1f }, part)) }
                    }
                    main.post { set(id, null) }
                }
                LFM2 -> work(app, id) {
                    var told = 0L
                    Lfm2Translation.download(app) { done, total ->
                        val now = System.currentTimeMillis()
                        if (now - told >= TELL_MS) {
                            told = now
                            val part = (done.toFloat() / (if (total > 0) total else Lfm2Model.BYTES)).coerceIn(0f, 1f)
                            main.post { set(id, State.Working(Step.DOWNLOADING, part, part)) }
                        }
                    }
                    main.post { set(id, null) }
                }
                else -> when {
                    ofExamples(id) != null -> ofExamples(id)!!.let { language ->
                        if (!OfflineExamples.enabled(app, language)) OfflineExamples.setEnabled(app, true, language)
                        OfflineExamples.download(app, language)
                        followExamples(app)
                    }
                    id.startsWith(TRANSLATION) -> work(app, id) {
                        main.post { set(id, State.Working(Step.DOWNLOADING, null, 0f)) }
                        val language = id.removePrefix(TRANSLATION)
                        OnDeviceTranslation.download(app, target(app, language), language)
                        main.post { set(id, null) }
                    }
                    id.startsWith(OCR) -> model(id)?.let { model ->
                        work(app, id) {
                            model.download(PaddleScreenOcr.folder(app)) { done, _ ->
                                val part = (done.toFloat() / model.bytes).coerceIn(0f, 1f)
                                main.post { set(id, State.Working(Step.DOWNLOADING, part, part)) }
                            }
                            main.post { set(id, null) }
                        }
                    }
                    else -> dictionary(app, starters.first { it.id == id })
                }
            }
        }
    }

    private fun dictionary(app: Context, starter: Starter) = work(app, starter.id) {
        val id = starter.id
        val zip = File(app.cacheDir, "starter-$id.zip")
        var told = 0L
        fun step(step: Step, done: Long, total: Long, from: Float, share: Float) {
            val now = System.currentTimeMillis()
            if (now - told < TELL_MS && done < total) return
            told = now
            val part = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
            main.post { set(id, State.Working(step, part, from + share * (part ?: 0f))) }
        }
        try {
            starter.asset?.let { asset -> app.assets.open(asset).use { from -> zip.outputStream().use(from::copyTo) } }
                ?: DictionaryUpdates.download(starter.url, zip) { done, total -> step(Step.DOWNLOADING, done, if (total > 0) total else starter.unpacked, 0f, DOWNLOAD_SHARE) }
        } catch (e: Exception) {
            zip.delete()
            throw e
        }
        main.post { set(id, State.Working(Step.ADDING, null, DOWNLOAD_SHARE)) }
        val made = WordListFiles.dictionary(starter, zip)
        work(app, id, DictionaryWorker.executor) {
            try {
                StarterDictionaries.import(DictionaryDb.get(app), starter, made, target(app, starter.language), Languages.reading(app).any { it.language.code == starter.language && it.own }) {
                    // Its last part, of no telling how long, counts as nearly done
                    step(Step.ADDING, it.done, it.total, DOWNLOAD_SHARE, 1 - DOWNLOAD_SHARE)
                }
            } finally {
                made.delete()
            }
            main.post { set(id, null) }
        }
    }

    /** Runs [task] for [id] on [executor]; if it fails, the others go on */
    private fun work(app: Context, id: String, executor: ExecutorService = network, task: () -> Unit) = executor.execute {
        try {
            task()
        } catch (e: Exception) {
            Log.w(TAG, "Downloading $id failed", e)
            val offline = generateSequence<Throwable>(e) { it.cause }.any { it is UnknownHostException }
            main.post { set(id, State.Failed(if (offline) app.getString(R.string.download_offline) else e.message ?: e.javaClass.simpleName)) }
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Out of memory adding $id", e)
            main.post { set(id, State.Failed("out of memory")) }
        }
    }

    /** [id]'s state; null once it's on the phone */
    private fun set(id: String, state: State?) {
        if (state == null) states.remove(id) else states[id] = state
        if (id == EXAMPLES && state !is State.Working) {
            examplesListener?.let(OfflineExamples::removeListener)
            examplesListener = null
        }
        tell()
    }

    /** Whether a dictionary of words is on its way; for any thread */
    @Volatile
    var wordsComing = false
        private set

    /** The dictionaries of words asked for, by id: another language's may be on their way */
    private val words = HashSet<String>()

    private fun tell() {
        wordsComing = words.any { states[it] is State.Working }
        listeners.toList().forEach { it() }
    }

    /** What there is besides the dictionaries that's neither on the phone nor was ever offered ([offered]): new in an update, or left out in the setup */
    fun new(context: Context): List<String> {
        val seen = prefs(context).getStringSet(KEY_OFFERED, null).orEmpty()
        return others(Languages.reading(context)).flatMap { it.ids }.filter { it !in seen && state(context, it) == State.Missing }
    }

    /** All there is to download was on the screen: none of it is [new] any more */
    fun offered(context: Context) = prefs(context).edit().putStringSet(KEY_OFFERED, others(Languages.reading(context)).flatMapTo(prefs(context).getStringSet(KEY_OFFERED, null).orEmpty().toHashSet()) { it.ids }).apply()

    private fun prefs(context: Context) = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private const val KEY_OFFERED = "offered"
}
