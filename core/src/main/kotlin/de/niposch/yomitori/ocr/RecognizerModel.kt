package de.niposch.yomitori.ocr

import de.niposch.yomitori.VerifiedDownload
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.language.Script
import java.io.File

/**
 * PaddleOCR's recognizer for a script ([Script.ocr]) that the one in the APK, for Japanese and
 * Chinese, doesn't read well: the PP-OCRv5 mobile models (Apache-2.0), downloaded from Hugging Face
 * at the [revision] given and checked against their SHA-256. All read what the APK's detector finds.
 */
class RecognizerModel private constructor(val name: String, private val revision: String, private val model: String, private val modelBytes: Long, private val list: String, private val listBytes: Long) {
    val bytes: Long get() = modelBytes + listBytes

    /** The model's file in [folder], with its revision, so that a newer one is downloaded anew */
    fun modelFile(folder: File) = File(folder, "$name-${revision.take(8)}.onnx")

    private fun listFile(folder: File) = File(folder, "$name-${revision.take(8)}.yml")

    fun isIn(folder: File): Boolean = modelFile(folder).isFile && listFile(folder).isFile

    fun characters(folder: File): String = characters(listFile(folder).readText())

    fun download(folder: File, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        val base = "https://huggingface.co/PaddlePaddle/${name}_PP-OCRv5_mobile_rec_onnx/resolve/$revision"
        if (!listFile(folder).isFile) VerifiedDownload.download("$base/inference.yml", listFile(folder), list) { _, _ -> }
        if (!modelFile(folder).isFile) VerifiedDownload.download("$base/inference.onnx", modelFile(folder), model, onProgress)
    }

    companion object {
        private val ALL = listOf(
            RecognizerModel("latin", "89d3a50e2c27e2e7cceeab0e944c25c807d5db4f", "7888113072263cb471b93f66dd5e2ad70548dc526fa1ace760d0d973dd121498", 8_042_023, "0bbe984570f597af3638e50bdf2e8276f3ab26a61966096538b3b0d1849f5c84", 6_817),
            RecognizerModel("eslav", "9a32171fc5718746875e1a261818884517975013", "b3018ef2b09a0250b6e0c8e871c927098363e5fd4df890cc68e8358eb0aaf1bd", 7_887_627, "025039bac23eb4a308efcefa4d58eab3af440767815c6ba6938468bf6353ee5a", 4_538),
            RecognizerModel("el", "8152b89d2ee0e1d4c92decab75fe75e5e3d836b6", "2acf17fcaea2bc81b878e311e6263b8885f48bb03796f75f9f30ed3242bbaa6d", 7_808_735, "17d85b2fe2d2f24cd4ab07bcbc33e0c126859b956ced36e281dc65e2d0c1f0bf", 3_317),
            RecognizerModel("korean", "5c6f574b8e2230adf4287b33e736d71b9fabd28e", "92f0b7785e64fc9090106a241cf4c1eb97472824558272751b88a2a4476d3a08", 13_418_787, "f757fa1c40e99edcf27e9cce879b93eb2a51fa46f5ef39095689b8c37dd75998", 96_039),
        ).associateBy { it.name }

        /** The one [language] is read with; null if that's the one in the APK */
        fun of(language: Language): RecognizerModel? = language.script.ocr?.let(ALL::get)

        /** The characters a model's inference.yml lists, in its order, as [PaddleOcr] takes them: one a line, all of them to be read */
        internal fun characters(yml: String): String = yml.lineSequence().dropWhile { it.trim() != "character_dict:" }.drop(1).takeWhile { it.startsWith("  - ") }
            .joinToString("\n") { line ->
                val value = line.removePrefix("  - ")
                "+" + if (value.length >= 2 && value.startsWith('\'') && value.endsWith('\'')) value.substring(1, value.length - 1).replace("''", "'") else value
            }

        /**
         * The characters of the APK's recognizer (ocr/characters.txt) for Chinese rather than Japanese:
         * those only Chinese has may be read too, and no kana.
         */
        fun chinese(characters: String): String = characters.split('\n').joinToString("\n") { line ->
            if (line.length < 2) line else (if (line.drop(1).any { it in 'ぁ'..'ヿ' && it != '・' }) "-" else "+") + line.drop(1)
        }
    }
}
