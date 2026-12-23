package de.niposch.yomitori.language

import de.niposch.yomitori.japanese.LanguageTransformer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** The rules made from Yomitan's (scripts/update-yomitan-languages.mjs) must do what Yomitan's own do */
class YomitanLanguagesTest {
    private fun json(name: String) = JSONObject(Language::class.java.getResourceAsStream(name)!!.bufferedReader().use { it.readText() })

    @Test
    fun matchesYomitansOwnResults() {
        for (code in listOf("en", "es", "fr", "de", "uk", "ko")) {
            val transformer = LanguageTransformer(json("$code-transforms.json").toString())
            val samples = json("$code-samples.json")
            for (word in samples.keys()) {
                val expected = samples.getJSONArray(word).let { results ->
                    List(results.length()) { i -> results.getJSONArray(i).let { r -> r.getString(0) to r.getJSONArray(1).let { t -> List(t.length()) { t.getString(it) } } } }
                }
                val actual = transformer.transform(word).map { result -> result.text to result.trace.map { it.transform } }.distinct()
                assertEquals("$code $word", expected, actual)
            }
        }
    }
}
