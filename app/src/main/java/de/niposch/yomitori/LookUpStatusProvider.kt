package de.niposch.yomitori

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.downloads.Downloads
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.translation.OnDeviceTranslation

/**
 * For an app that sends its text ([LookUpTextActivity]): whether a lookup would find anything, so it
 * can say in its own setup what's missing, and its lines translated on the phone (docs/lookup-intent.md).
 * Any app may ask; it learns nothing else.
 */
class LookUpStatusProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        return when (method) {
            "status" -> Bundle().apply {
                val dictionaries = DictionaryDb.get(context)
                val ready = Profiles(context).list().filter { dictionaries.hasWords(profile = it.id) }.map { it.language }
                putStringArray("READY", ready.distinct().toTypedArray())
                putBoolean("COMING", Downloads.wordsComing)
            }
            "translate" -> translate(context, arg ?: return null, extras ?: return null)
            else -> null
        }
    }

    /** The TEXTS in [target], by the models that are on the phone already; null if they aren't */
    private fun translate(context: Context, target: String, extras: Bundle): Bundle? {
        val texts = extras.getStringArray("TEXTS")?.takeIf { it.size <= MOST_TEXTS } ?: return null
        val source = Language.find(extras.getString("LANGUAGE")) ?: return null
        val into = Language.find(target)?.takeIf { it != source } ?: return null
        return runCatching { OnDeviceTranslation.translateAll(context, texts.map { it.take(MOST_CHARACTERS) }, into.code, allowDownload = false, source = source.code) }
            .onFailure { Log.i("YomitoriStatus", "Not translated: ${it.message}") }.getOrNull()
            ?.let { Bundle().apply { putStringArray("TEXTS", it.toTypedArray()) } }
    }

    override fun getType(uri: Uri) = null
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0

    private companion object {
        const val MOST_TEXTS = 100
        const val MOST_CHARACTERS = 500
    }
}
