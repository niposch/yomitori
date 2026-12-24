package de.niposch.yomitori.share

import de.niposch.yomitori.language.Language
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTargetTest {
    @Test
    fun linksHaveTheTextEncoded() {
        val deepl = ShareTarget.PRESETS.first { it.name == "DeepL" }
        assertEquals("https://www.deepl.com/translator#ja/de/%E7%8C%AB%E3%81%A8%2F%20%E7%8A%AC", deepl.link("猫と/ 犬", "de", "Deutsch"))
        val google = ShareTarget.PRESETS.first { it.name == "Google Translate" }
        assertEquals("https://translate.google.com/?sl=ja&tl=en&text=%E7%8C%AB&op=translate", google.link("猫", "en", "English"))
    }

    @Test
    fun promptsGoAroundTheText() {
        val chatGpt = ShareTarget.PRESETS.first { it.name == "ChatGPT" }
        val message = chatGpt.message("猫が好き", "English")
        assertEquals("Explain this Japanese text in English: its meaning, vocabulary and grammar.\n\n猫が好き", message)
        assertEquals("https://chatgpt.com/?q=" + ShareTarget.encode(message), chatGpt.link("猫が好き", "en", "English"))
        // An empty template sends the text as it is
        assertEquals("猫", ShareTarget("app", "Notes", "a/b", "").message("猫", "English"))
    }

    @Test
    fun keptAsJson() {
        val target = ShareTarget("app", "Notes", "com.example/.Share", "Q: {text}", "android.intent.action.SEND")
        assertEquals(target, ShareTarget.fromJson(JSONObject(target.toJson().toString())))
        // Older or hand-made entries without a template send the text
        assertEquals("{text}", ShareTarget.fromJson(JSONObject("""{"type":"url","name":"X","url":"https://x/{text}"}""")).template)
    }

    @Test
    fun theTextsLanguageIsSaid() {
        val french = Language.of("fr")
        val deepl = ShareTarget.PRESETS.first { it.name == "DeepL" }
        assertEquals("https://www.deepl.com/translator#fr/de/alarme", deepl.link("alarme", "de", "Deutsch", french))
        val chatGpt = ShareTarget.PRESETS.first { it.name == "ChatGPT" }
        assertEquals("Explain this French text in Deutsch: its meaning, vocabulary and grammar.\n\nalarme", chatGpt.message("alarme", "Deutsch", french))
        // What's in the text itself isn't filled in
        assertEquals("a {language} b", ShareTarget("app", "Notes", "a/b").message("a {language} b", "English"))
    }

    @Test
    fun presetsFromWhenThereWasOnlyJapaneseGoOnAsTodays() {
        val old = JSONObject().put("type", "url").put("name", "ChatGPT").put("url", "https://chatgpt.com/?q={text}")
            .put("template", "Explain this Japanese text in {language}: its meaning, vocabulary and grammar.\n\n{text}")
        assertEquals(ShareTarget.PRESETS.first { it.name == "ChatGPT" }, ShareTarget.fromJson(old))
        val deepl = JSONObject().put("type", "url").put("name", "DeepL").put("url", "https://www.deepl.com/translator#ja/{target}/{text}")
        assertEquals(ShareTarget.PRESETS.first { it.name == "DeepL" }, ShareTarget.fromJson(deepl))
        // One changed by hand stays
        assertEquals("Mine: {text}", ShareTarget.fromJson(old.put("template", "Mine: {text}")).template)
    }

    @Test
    fun aChangedPresetKnowsWhatItWas() {
        val chatGpt = ShareTarget.PRESETS.first { it.name == "ChatGPT" }
        assertNull(chatGpt.original)
        assertEquals(chatGpt, chatGpt.copy(template = "Mine: {text}").original)
        assertNull(ShareTarget("url", "Mine", "https://x/{text}").original)
    }

    @Test
    fun anAisAppGetsAPromptToo() {
        val gemini = "com.google.android.apps.bard/.Share"
        assertEquals("Gemini", ShareTarget.aiService("Gemini", gemini))
        assertEquals("Claude", ShareTarget.aiService("Ask", "com.anthropic.claude/.Share"))
        assertNull(ShareTarget.aiService("Keep notes", "com.google.android.keep/.Share"))
        assertEquals(ShareTarget.TEXT, ShareTarget.promptFor("Keep notes", "com.google.android.keep/.Share"))
        val target = ShareTarget("app", "Gemini", gemini, ShareTarget.promptFor("Gemini", gemini))
        assertNull(target.original)
        assertTrue(target.asks)
        // A prompt of one's own is still a question, and goes back to the one it came with
        val mine = target.copy(template = "What's this? {text}")
        assertTrue(mine.asks)
        assertEquals(target, mine.original)
        assertFalse(ShareTarget("app", "Keep notes", "com.google.android.keep/.Share", "Read: {text}").asks)
        assertNull(ShareTarget("app", "Keep notes", "com.google.android.keep/.Share", "Read: {text}").original)
    }

    @Test
    fun theMenusOwnAreAlwaysInIt() {
        val (deepl, chatGpt) = ShareTarget.DEFAULTS
        assertEquals(listOf(ShareTarget.COPY, ShareTarget.SHEET, deepl, chatGpt), ShareTarget.menu(ShareTarget.DEFAULTS))
        val moved = listOf(chatGpt, ShareTarget.SHEET, deepl, ShareTarget.COPY)
        assertEquals(moved, ShareTarget.menu(moved.map { ShareTarget.fromJson(JSONObject(it.toJson().toString())) }))
    }
}
