package de.niposch.yomitori.dictionary

import org.json.JSONArray
import de.niposch.yomitori.share.ZipStart
import org.json.JSONObject
import java.io.InputStream

/**
 * Yomitori's dictionary collection: a zip of the dictionaries' own files ([DictionaryFile], as
 * [DictionaryFile.writePortable] writes them), so importing one is copying them and making their
 * keys again, with nothing to parse. [MANIFEST] comes first and lists them
 * in their order with their switches; each file also says itself which dictionary it is.
 */
object YomitoriCollection {
    /** Hiroi's name for it, as is the manifest's "hiroiDictionaries", so collections go from one app to the other */
    const val MANIFEST = "hiroi-dictionaries.json"

    /**
     * Increases if the zip's layout changes (the files' own format is [DictionaryFile.FORMAT]).
     * 1 held SQLite files, which aren't read any more.
     */
    const val VERSION = 2

    /** What a dictionary's file in the zip ends with */
    const val EXTENSION = ".hd"

    /** A dictionary in the collection: its file in the zip, and whether it's turned on. */
    data class Item(val title: String, val path: String, val enabled: Boolean)

    fun manifest(items: List<Item>): String = JSONObject()
        .put("hiroiDictionaries", VERSION)
        .put("dictionaries", JSONArray().apply {
            for (item in items) put(JSONObject().put("title", item.title).put("path", item.path).put("enabled", item.enabled))
        })
        .toString(1)

    /** The items of manifest [json]; throws if it isn't one, or one of a newer Yomitori. */
    fun items(json: String): List<Item> {
        val manifest = JSONObject(json)
        val version = manifest.optInt("hiroiDictionaries", 0)
        require(version >= 1) { "Not a Yomitori dictionary collection" }
        require(version >= VERSION) { "This collection is from an older Yomitori, whose dictionary files this one doesn't read: import the dictionaries again" }
        require(version <= VERSION) { "This collection is from a newer Yomitori" }
        val list = manifest.optJSONArray("dictionaries") ?: JSONArray()
        return List(list.length()) { i ->
            val item = list.getJSONObject(i)
            Item(item.optString("title"), item.getString("path"), item.optBoolean("enabled", true))
        }
    }

    /** The path of the [n]th dictionary's file in the zip */
    fun path(n: Int) = "dictionaries/$n$EXTENSION"

    /**
     * Whether the zip [input] gives is a collection rather than a Yomitan dictionary: whether its
     * first entry is [MANIFEST], as collections have it. Only that entry's header is read, and
     * [input] is reset to where it was; it must support mark.
     */
    fun isCollection(input: InputStream): Boolean = ZipStart.firstEntry(input) == MANIFEST
}
