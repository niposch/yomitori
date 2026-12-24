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
    fun closeLanguagesAreToldApart() {
        val texts = mapOf(
            "uk" to "Київ — столиця та найбільше місто України. Місто розташоване на півночі країни, на берегах Дніпра. У місті багато музеїв і театрів.",
            "ru" to "Москва — столица России, город на реке Москве. В городе много музеев и театров, а также самое старое метро страны.",
            "es" to "Lisboa es la capital de Portugal. La ciudad está en la orilla del río y tiene muchos museos y teatros.",
            "pt" to "Lisboa é a capital de Portugal. A cidade fica na margem do rio e tem muitos museus e teatros.",
            "it" to "Roma è la capitale d'Italia. La città si trova sulle rive del fiume e ha molti musei e teatri.",
            "cs" to "Praha je hlavní město České republiky. Leží na řece Vltavě a má mnoho muzeí a divadel.",
            "pl" to "Warszawa jest stolicą Polski. Leży nad rzeką Wisłą i ma wiele muzeów i teatrów.",
            "nl" to "Amsterdam is de hoofdstad van Nederland. De stad ligt aan het water en heeft veel musea en theaters.",
            "de" to "Berlin ist die Hauptstadt von Deutschland. Die Stadt liegt an der Spree und hat viele Museen und Theater.",
            "sv" to "Stockholm är Sveriges huvudstad. Staden ligger vid vattnet och har många museer och teatrar.",
        )
        for ((language, text) in texts) for (other in texts.keys) for (screen in listOf(true, false)) {
            if (Language.of(other).script != Language.of(language).script) continue
            assertEquals("$language, not $other", language, guess(text, "$other $language", screen))
            assertEquals("$language beside $other", language, guess(text, "$language $other", screen))
        }
        // The page around it in English
        val buttons = "Home Search Library Settings Share Save Follow Sign in More Help "
        assertEquals("es", guess(buttons + texts["es"], "es en", screen = true))
        assertEquals("uk", guess(buttons + texts["uk"], "ru uk en", screen = true))
        assertEquals("ru", guess("Настройки", "ru uk", screen = true))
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
