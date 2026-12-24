package de.niposch.yomitori.language

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageGuessTest {
    private fun guess(text: String, learned: String, screen: Boolean = false): String =
        learned.split(' ').map { Language.of(it) }.let { LanguageGuess.of(text, it, it.first(), screen).code }

    @Test
    fun theScriptTellsThemApart() {
        assertEquals("ja", guess("今日は早く起きました。", "es ja"))
        assertEquals("es", guess("Hoy me levanté temprano.", "ja es"))
        assertEquals("ko", guess("어제 친구를 만났어요", "ja ko es"))
        assertEquals("ja", guess("Netflixで映画を見る", "es ja"))
        assertEquals("zh", guess("我们今天去北京看朋友", "ja zh"))
        assertEquals("ja", guess("友達と北京に行く", "zh ja"))
        // Some kanji alone may be either
        assertEquals("ja", guess("12 — 3", "ja es"))
    }

    @Test
    fun smallWordsTellThoseOfAScriptApart() {
        assertEquals("de", guess("Der Zug fährt um acht Uhr von dem Bahnhof ab und ist nicht voll.", "es de"))
        assertEquals("es", guess("El tren sale a las ocho de la estación y no hay nadie.", "de es"))
        assertEquals("uk", guess("Він не знав, що це було для неї", "ru uk"))
        // Too little to say: the one read now
        assertEquals("es", guess("Haustür", "es de"))
        assertEquals("ja", guess("今日", "ja zh"))
    }

    @Test
    fun aBoxInAnotherLanguageIsSaidToBeOnlyIfItsClear() {
        val learned = listOf(Language.of("ja"), Language.of("es"))
        fun elsewhere(text: String, current: Int) = LanguageGuess.elsewhere(text, learned, learned[current])?.code
        assertEquals("es", elsewhere("Cuando era niño, mi abuela me contaba historias de su pueblo.", 0))
        assertEquals(null, elsewhere("Settings", 0))
        assertEquals(null, elsewhere("Share this video", 0))
        assertEquals("ja", elsewhere("昨日は映画を見ました。", 1))
        assertEquals(null, elsewhere("昨日は映画を見ました。", 0))
    }

    @Test
    fun aScreensButtonsAreNoText() {
        assertEquals("ja", guess("Home Search Library Settings the best of the week", "ja en", screen = true))
        assertEquals("ja", guess("Home Search Library 今日の天気は晴れです。明日は雨が降るでしょう。", "es ja", screen = true))
        val article = "The cat sat on the mat and it was not happy with what they had said to him when he was there."
        assertEquals("en", guess(article, "ja en", screen = true))
        assertEquals("es", guess("Me gusta", "es"))
    }

    @Test
    fun aPictureWithLittleTextSaysItsLanguage() {
        fun picture(text: String, learned: String, usual: String) = learned.split(' ').map { Language.of(it) }.let { LanguageGuess.inPicture(text, it, Language.of(usual)).code }
        for (usual in listOf("ko", "fr", "ja")) {
            assertEquals("fr", picture("Où est la sortie ?", "ko fr ja", usual))
            assertEquals("ko", picture("출구가 어디예요?", "ko fr ja", usual))
            assertEquals("ja", picture("出口はどこですか", "ko fr ja", usual))
        }
        assertEquals("es", picture("Salida mañana", "fr es", "fr"))
        assertEquals("uk", picture("Вхід", "ru uk", "ru"))
        // Nothing to tell by: the usual one
        assertEquals("ko", picture("12:30", "ko fr ja", "ko"))
        assertEquals("fr", picture("Restaurant", "es fr", "fr"))
    }
}
