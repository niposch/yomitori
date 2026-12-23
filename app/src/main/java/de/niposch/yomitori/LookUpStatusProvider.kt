package de.niposch.yomitori

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get

/**
 * Tells an app that sends its text ([LookUpTextActivity]) whether a lookup would find anything, so it
 * can say in its own setup what's missing (docs/lookup-intent.md). Any app may ask; it learns nothing else.
 */
class LookUpStatusProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "status") return null
        val ready = DictionaryDb.get(context!!).enabledDictionaries().any { it.terms > 0 }
        return Bundle().apply { putStringArray("READY", if (ready) arrayOf("ja") else emptyArray()) }
    }

    override fun getType(uri: Uri) = null
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
}
