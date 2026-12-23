package de.niposch.yomitori

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.settings.Profiles

/**
 * Tells an app that sends its text ([LookUpTextActivity]) whether a lookup would find anything, so it
 * can say in its own setup what's missing (docs/lookup-intent.md). Any app may ask; it learns nothing else.
 */
class LookUpStatusProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "status") return null
        val dictionaries = DictionaryDb.get(context!!)
        val ready = Profiles(context!!).list().filter { profile -> dictionaries.dictionaries(profile.id).any { it.enabled && it.terms > 0 } }.map { it.language }
        return Bundle().apply { putStringArray("READY", ready.distinct().toTypedArray()) }
    }

    override fun getType(uri: Uri) = null
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
}
