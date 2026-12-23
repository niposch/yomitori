package de.niposch.yomitori

import de.niposch.yomitori.dictionary.DictionaryUpdates
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * A release of Yomitori to update to, as its update.json says, which the release workflow
 * (.github/workflows/release.yml) puts beside the APK on GitHub.
 */
data class AppUpdate(val versionCode: Int, val versionName: String, val apk: String, val sha256: String, val size: Long) {
    fun json(): String = JSONObject()
        .put("versionCode", versionCode).put("versionName", versionName).put("apk", apk).put("sha256", sha256).put("size", size).toString()

    companion object {
        /** The newest release's update.json, [releases] being the address of the repository's releases, with a / at its end */
        fun index(releases: String) = releases + "latest/download/update.json"

        /** What [json] offers; an IOException if it isn't an update.json, or its APK isn't one of [releases] */
        fun parse(json: String, releases: String): AppUpdate {
            val update = try {
                JSONObject(json).run { AppUpdate(getInt("versionCode"), getString("versionName"), getString("apk"), getString("sha256").lowercase(), getLong("size")) }
            } catch (e: JSONException) {
                throw IOException("Not an update.json", e)
            }
            if (!update.apk.startsWith(releases + "download/") || ".." in update.apk) throw IOException("The update isn't from $releases")
            if (!Regex("[0-9a-f]{64}").matches(update.sha256)) throw IOException("The update has no SHA-256")
            if (Changelog.Version.parse(update.versionName)?.code != update.versionCode) throw IOException("The update's version doesn't fit its code")
            return update
        }

        fun latest(releases: String, fetch: (String) -> String = DictionaryUpdates::httpGet): AppUpdate = parse(fetch(index(releases)), releases)
    }
}

/** Downloads that have to be exactly the file expected */
object VerifiedDownload {
    /** [url] as [file], which is there only once it's whole and has [sha256]; [onProgress] with bytes done and all (-1 if unknown) */
    fun download(url: String, file: File, sha256: String, onProgress: (Long, Long) -> Unit) {
        file.parentFile!!.mkdirs()
        val part = File(file.path + ".part")
        try {
            DictionaryUpdates.download(url, part, onProgress)
            put(part, file, sha256)
        } finally {
            part.delete()
        }
    }

    internal fun put(part: File, file: File, sha256: String) {
        if (hash(part) != sha256) throw IOException("The download is damaged")
        if (!part.renameTo(file)) throw IOException("Can't rename $part")
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
