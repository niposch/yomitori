package de.niposch.yomitori

import de.niposch.yomitori.language.Language
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ManifestLanguagesTest {
    /** Other apps are told exactly the languages there are (docs/lookup-intent.md), each with a sentence to try */
    @Test
    fun saysWhichLanguagesThereAre() {
        val said = File("src/main/AndroidManifest.xml").readText().substringAfter("lookup.LANGUAGES").substringAfter("value=").drop(1).substringBefore('"')
        assertEquals(Language.ALL.map { it.code }, said.split(','))
        assertEquals(Language.ALL.size, Language.ALL.map(TrySentences::of).distinct().size)
    }
}
