package de.niposch.yomitori.dictionary

import de.niposch.yomitori.Embedded
import de.niposch.yomitori.settings.Profiles
import android.content.Context
import android.util.Log
import android.graphics.BitmapFactory
import de.niposch.yomitori.settings.activeProfile
import java.io.File

@Volatile
private var instance: DictionaryDb? = null

/**
 * The phone's dictionaries: their files in Yomitori's files/dictionaries, their list in
 * files/dictionaries.json, in the order and with the switches of the profile in use.
 */
fun DictionaryDb.Companion.get(context: Context): DictionaryDb = instance ?: synchronized(DictionaryDb) {
    instance ?: run {
        val app = context.applicationContext
        DictionaryDb.unhurried = Embedded.on
        DictionaryDb(File(app.filesDir, "dictionaries"), File(app.filesDir, "dictionaries.json"), app::activeProfile, { Profiles(app).list().associate { it.id to it.language } }, ::rasterSize)
            .apply { onDamaged = { title, error -> Log.w("YomitoriDictionaries", "$title is damaged", error) } }
    }.also { instance = it }
}

/** A PNG's, JPEG's… width and height, from its header */
private fun rasterSize(bytes: ByteArray): Pair<Int, Int>? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    return if (options.outWidth > 0) options.outWidth to options.outHeight else null
}
