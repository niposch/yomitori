package de.niposch.yomitori.handover

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import de.niposch.yomitori.Embedded
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.settings.SettingsFile
import java.io.FileNotFoundException
import java.io.OutputStream
import kotlin.concurrent.thread

/** What [HandOver] reads in the other app: only Kikitori gets an answer in Yomitori, and only Yomitori in Kikitori */
class HandOverProvider : ContentProvider() {
    override fun onCreate() = true

    /** Android vouches for the name being the caller's, and its signature for the name */
    private fun checkCaller() {
        val context = context!!
        if (!HandOver.trusts(context, callingPackage)) throw SecurityException("Not for $callingPackage")
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        checkCaller()
        val context = context ?: return null
        return when (method) {
            HandOver.ABOUT -> HandOver.about(context)
            HandOver.TAKEN -> {
                // Yomitori keeps its own, whatever Kikitori copied
                if (Embedded.on) HandOver.taken(context, extras?.getStringArray(HandOver.TITLES).orEmpty().toSet())
                Bundle.EMPTY
            }
            else -> null
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        checkCaller()
        if (mode != "r") throw SecurityException("read only")
        val context = context!!
        val what = uri.lastPathSegment.orEmpty()
        HandOver.extras(context)[what]?.takeIf { it.isFile }?.let { return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        val write: (OutputStream) -> Unit = when (what) {
            HandOver.DICTIONARIES -> { out -> DictionaryDb.get(context).exportCollection(out) { _, _ -> } }
            // With the keys of translation services: it's the same person's
            HandOver.SETTINGS -> { out -> SettingsFile.export(context, out, includeKeys = true) }
            else -> throw FileNotFoundException(uri.toString())
        }
        val (from, to) = ParcelFileDescriptor.createReliablePipe()
        thread(name = "hand over $what") {
            try {
                // Not closed by the zip in it, which would say that all went well
                val out = object : OutputStream() {
                    private val file = java.io.FileOutputStream(to.fileDescriptor)
                    override fun write(b: Int) = file.write(b)
                    override fun write(b: ByteArray, off: Int, len: Int) = file.write(b, off, len)
                }
                write(out)
                to.close()
            } catch (e: Throwable) {
                Log.w("YomitoriHandOver", "Couldn't hand over $what", e)
                runCatching { to.closeWithError(e.message ?: e.javaClass.simpleName) }
            }
        }
        return from
    }

    override fun getType(uri: Uri) = "application/zip"
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
}
