package de.niposch.yomitori

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.downloads.Downloads
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.settings.withProfile
import de.niposch.yomitori.translation.OnDeviceTranslation

/**
 * For an app that sends its text ([LookUpTextActivity]): whether a lookup would find anything, so it
 * can say in its own setup what's missing, its lines translated on the phone,
 * and what words and grammar are in them ([VideoWords]; docs/lookup-intent.md).
 */
class LookUpStatusProvider : ContentProvider() {
    /** Kikitori's own application knows nothing of Yomitori, so its part starts with this */
    override fun onCreate(): Boolean {
        if (Embedded.on) context?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.R }?.let(Embedded::start)
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        return when (method) {
            Protocol.Ask.STATUS -> Bundle().apply {
                val dictionaries = DictionaryDb.get(context)
                val ready = Profiles(context).list().filter { dictionaries.hasWords(profile = it.id) }.map { it.language }
                putStringArray(Protocol.Key.READY, ready.distinct().toTypedArray())
                putBoolean(Protocol.Key.COMING, Downloads.wordsComing)
            }
            Protocol.Ask.TRANSLATE -> translate(context, arg ?: return null, extras ?: return null)
            Protocol.Ask.WORDS -> if (!fromKikitori()) null else texts(extras)?.let { inLanguage(context, extras) { language -> VideoWords.words(context, language, it) } }
            Protocol.Ask.MEANINGS -> {
                val words = extras?.getStringArray(Protocol.Key.WORDS) ?: return null
                val readings = extras.getStringArray(Protocol.Key.READINGS) ?: return null
                inLanguage(context, extras) { VideoWords.meanings(context, it, words, readings) }
            }
            Protocol.Ask.GRAMMAR -> if (!fromKikitori()) null else texts(extras)?.let { inLanguage(context, extras) { language -> VideoWords.grammar(context, language, it) } }
            else -> null
        }
    }

    /** What someone knows is personal: only for Kikitori. Android vouches for the name being the caller's */
    private fun fromKikitori() = callingPackage in KIKITORI

    /**
     * [answer] by the dictionaries, settings and cards of the profile for the LANGUAGE of [extras], whichever is in
     * use; null if none is for it. Kikitoris that knew only Japanese don't always say it.
     */
    private fun inLanguage(context: Context, extras: Bundle?, answer: (Language) -> Bundle?): Bundle? {
        val language = Language.find(extras?.getString(Protocol.Key.LANGUAGE) ?: Language.JAPANESE.code) ?: return null
        return Profiles(context).forLanguage(language.code, callingPackage)?.let { withProfile(it) { answer(language) } }
    }

    /** The TEXTS of [extras], if they're in a language there is and not too many */
    private fun texts(extras: Bundle?): List<String>? {
        if (Language.find(extras?.getString(Protocol.Key.LANGUAGE)) == null) return null
        return extras?.getStringArray(Protocol.Key.TEXTS)?.takeIf { it.size <= Protocol.Ask.MOST_TEXTS }?.map { it.take(MOST_CHARACTERS) }
    }

    /** The TEXTS in [target], by the models that are on the phone already; null if they aren't */
    private fun translate(context: Context, target: String, extras: Bundle): Bundle? {
        val texts = extras.getStringArray(Protocol.Key.TEXTS)?.takeIf { it.size <= Protocol.Ask.MOST_TEXTS } ?: return null
        val source = Language.find(extras.getString(Protocol.Key.LANGUAGE)) ?: return null
        val into = Language.find(target)?.takeIf { it != source } ?: return null
        return runCatching { OnDeviceTranslation.translateAll(context, texts.map { it.take(MOST_CHARACTERS) }, into.code, allowDownload = false, source = source.code) }
            .onFailure { Log.i("YomitoriStatus", "Not translated: ${it.message}") }.getOrNull()
            ?.let { Bundle().apply { putStringArray(Protocol.Key.TEXTS, it.toTypedArray()) } }
    }

    override fun getType(uri: Uri) = null
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0

    private companion object {
        val KIKITORI = setOf(Protocol.KIKITORI, Protocol.KIKITORI + Protocol.DEBUG)
        const val MOST_CHARACTERS = 500
    }
}
