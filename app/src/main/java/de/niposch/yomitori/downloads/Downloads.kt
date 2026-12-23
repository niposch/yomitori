package de.niposch.yomitori.downloads

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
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
    const val TRANSLATION = "translation"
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
            val status = OfflineExamples.status(app)
            if (!status.working) set(EXAMPLES, status.error?.let(State::Failed)) else tell()
        }.also(OfflineExamples::addListener)
    }

    /** Everything there is to download, by its id, the dictionaries first */
    fun items(context: Context): Map<String, Item> {
        val settings = TranslationSettings(context)
        val out = LinkedHashMap<String, Item>()
        for (starter in StarterDictionaries.ALL) {
            out[starter.name] = Item(starter.name, context.getString(about(starter)), starter.bytes, starter)
        }
        out[TRANSLATION] = Item(
            context.getString(R.string.download_translation), context.getString(R.string.download_translation_about),
            if (settings.target == "en") 70_000_000 else 110_000_000,
        )
        out[EXAMPLES] = Item(context.getString(R.string.download_examples), context.getString(R.string.download_examples_about), 14_000_000)
        out[GRAMMAR] = Item(context.getString(R.string.download_grammar), context.getString(R.string.download_grammar_about), SudachiWords.DICTIONARY_BYTES)
        if (LFM2_RUNS) out[LFM2] = Item(context.getString(R.string.download_lfm2), context.getString(R.string.download_lfm2_about), Lfm2Model.BYTES)
        return out
    }

    /** What the things to download are for, with those of a kind together ([ids]), of which one is enough */
    class Group(val title: Int, val about: Int, val ids: List<String>)

    private fun group(kind: Kind, title: Int, about: Int) = Group(title, about, StarterDictionaries.ALL.filter { it.kind == kind }.map { it.name })

    val DICTIONARIES = listOf(
        group(Kind.WORDS, R.string.group_words, R.string.group_words_about),
        group(Kind.NAMES, R.string.group_names, R.string.group_names_about),
        group(Kind.KANJI, R.string.group_kanji, R.string.group_kanji_about),
        group(Kind.FREQUENCY, R.string.group_frequency, R.string.group_frequency_about),
    )

    /** Whether LFM2 is any use here */
    private val LFM2_RUNS by lazy { Lfm2Translation.inApk && Lfm2Translation.supported }

    val OTHERS by lazy { listOfNotNull(
        Group(R.string.download_translation, R.string.download_translation_about, listOf(TRANSLATION)),
        Group(R.string.download_examples, R.string.download_examples_about, listOf(EXAMPLES)),
        Group(R.string.download_grammar, R.string.download_grammar_about, listOf(GRAMMAR)),
        Group(R.string.download_lfm2, R.string.download_lfm2_about, listOf(LFM2)).takeIf { LFM2_RUNS },
    ) }

    /** What tells the dictionaries of a kind apart, where there are several */
    private fun about(starter: Starter) = when (starter.name) {
        "JPDB" -> R.string.starter_frequency
        "BCCWJ" -> R.string.starter_frequency_books
        "Jiten" -> R.string.starter_frequency_media
        else -> DICTIONARIES.first { starter.name in it.ids }.about
    }

    fun state(context: Context, id: String): State {
        if (id == EXAMPLES) {
            // It says itself how far it is, and may be downloading by itself
            val status = OfflineExamples.status(context)
            if (status.working) return State.Working(Step.DOWNLOADING, status.progress, status.progress)
        }
        states[id]?.let { if (it is State.Working || !isInstalled(context, id)) return it }
        return if (isInstalled(context, id)) State.Installed else State.Missing
    }

    private fun isInstalled(context: Context, id: String): Boolean = when (id) {
        EXAMPLES -> OfflineExamples.enabled(context) && OfflineExamples.status(context).sentences > 0
        GRAMMAR -> GrammarData.isReady(context)
        LFM2 -> Lfm2Translation.isReady(context)
        TRANSLATION -> OnDeviceTranslation.isReady(context, TranslationSettings(context).target)
        else -> StarterDictionaries.ALL.first { it.name == id }.isIn(DictionaryDb.get(context).dictionaries())
    }

    /** What's ticked to begin with: all but the dictionaries that aren't recommended, or aren't needed with those there are */
    fun preselected(context: Context): Set<String> {
        val dictionaries = StarterDictionaries.preselected(DictionaryDb.get(context).dictionaries()).map { it.name }
        return (dictionaries + listOf(TRANSLATION, EXAMPLES)).filterTo(LinkedHashSet()) { state(context, it).let { s -> s == State.Missing || s is State.Failed } }
    }

    val working get() = states.values.any { it is State.Working }

    /** Whether a dictionary is on its way */
    val dictionariesWorking get() = StarterDictionaries.ALL.any { states[it.name] is State.Working }

    /** Whether dictionaries were among what was asked for last */
    val dictionariesAsked get() = StarterDictionaries.ALL.any { it.name in asked }

    /** Whether a dictionary asked for last failed */
    val dictionariesFailed get() = StarterDictionaries.ALL.any { states[it.name] is State.Failed }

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
        for (id in wanted) states[id] = State.Working(Step.WAITING, null, 0f)
        tell()
        DownloadService.start(app)
        for (id in wanted) {
            when (id) {
                EXAMPLES -> {
                    if (!OfflineExamples.enabled(app)) OfflineExamples.setEnabled(app, true)
                    OfflineExamples.download(app)
                    followExamples(app)
                }
                TRANSLATION -> work(app, id) {
                    main.post { set(id, State.Working(Step.DOWNLOADING, null, 0f)) }
                    OnDeviceTranslation.download(app, TranslationSettings(app).target)
                    main.post { set(id, null) }
                }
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
                else -> dictionary(app, StarterDictionaries.ALL.first { it.name == id })
            }
        }
    }

    private fun dictionary(app: Context, starter: Starter) = work(app, starter.name) {
        val id = starter.name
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
            DictionaryUpdates.download(starter.url, zip) { done, total ->
                step(Step.DOWNLOADING, done, if (total > 0) total else starter.bytes, 0f, DOWNLOAD_SHARE)
            }
        } catch (e: Exception) {
            zip.delete()
            throw e
        }
        main.post { set(id, State.Working(Step.ADDING, null, DOWNLOAD_SHARE)) }
        work(app, id, DictionaryWorker.executor) {
            try {
                StarterDictionaries.import(DictionaryDb.get(app), starter, zip) {
                    // Its last part, of no telling how long, counts as nearly done
                    step(Step.ADDING, it.done, it.total, DOWNLOAD_SHARE, 1 - DOWNLOAD_SHARE)
                }
            } finally {
                zip.delete()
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

    private fun tell() {
        wordsComing = StarterDictionaries.ALL.any { it.kind == Kind.WORDS && states[it.name] is State.Working }
        listeners.toList().forEach { it() }
    }

    /** What there is besides the dictionaries that's neither on the phone nor was ever offered ([offered]): new in an update, or left out in the setup */
    fun new(context: Context): List<String> {
        val seen = prefs(context).getStringSet(KEY_OFFERED, null).orEmpty()
        return OTHERS.flatMap { it.ids }.filter { it !in seen && state(context, it) == State.Missing }
    }

    /** All there is to download was on the screen: none of it is [new] any more */
    fun offered(context: Context) = prefs(context).edit().putStringSet(KEY_OFFERED, OTHERS.flatMapTo(HashSet()) { it.ids }).apply()

    private fun prefs(context: Context) = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private const val KEY_OFFERED = "offered"
}
