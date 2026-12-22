package io.github.kvth.hiroi.japanese

import com.worksap.nlp.sudachi.Config
import com.worksap.nlp.sudachi.Dictionary
import com.worksap.nlp.sudachi.DictionaryFactory
import com.worksap.nlp.sudachi.Tokenizer
import io.github.kvth.hiroi.dictionary.DictionaryUpdates
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Splits sentences into words with Sudachi (https://github.com/WorksApplications/Sudachi,
 * Apache-2.0) and its dictionary [file] (SudachiDict), which is mapped, not read into memory.
 */
class SudachiWords(file: File) : (String) -> List<Morpheme> {
    private val dictionary: Dictionary =
        DictionaryFactory().create(Config.defaultConfig().systemDictionary(file.toPath()))
    private val tokenizer = dictionary.create()

    @Synchronized
    override fun invoke(text: String): List<Morpheme> = tokenizer.tokenize(Tokenizer.SplitMode.C, text).map {
        Morpheme(text.substring(it.begin(), it.end()), it.dictionaryForm(), it.normalizedForm(), it.partOfSpeech(), it.begin())
    }

    companion object {
        /** SudachiDict's small dictionary, from Works Applications (also in the root build.gradle.kts, for the tests) */
        const val DICTIONARY_URL = "https://d2ej7fkh96fzlu.cloudfront.net/sudachidict/sudachi-dictionary-20261015-small.zip"
        const val DICTIONARY_BYTES = 41_771_135L
        private const val DICTIONARY_SHA256 = "3206f779eb18f36907211dd106db931a91f23b65d73310360b5de5cbf051c3c5"

        /** Downloads the dictionary and unpacks it to [file], which is there only once it's whole; [onProgress] with bytes done and all */
        fun download(file: File, onProgress: (Long, Long) -> Unit) {
            file.parentFile!!.mkdirs()
            val zip = File(file.path + ".zip")
            val part = File(file.path + ".part")
            try {
                DictionaryUpdates.download(DICTIONARY_URL, zip, onProgress)
                unpack(zip, part, DICTIONARY_SHA256)
                if (!part.renameTo(file)) throw IOException("Can't rename $part")
            } finally {
                zip.delete()
                part.delete()
            }
        }

        internal fun unpack(zip: File, to: File, sha256: String) {
            val digest = MessageDigest.getInstance("SHA-256")
            zip.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) throw IOException("The grammar download is damaged")
            ZipFile(zip).use { file ->
                val entry = file.entries().asSequence().first { it.name.endsWith(".dic") }
                file.getInputStream(entry).use { input -> to.outputStream().use { input.copyTo(it) } }
            }
        }
    }
}
