package de.niposch.yomitori.share

import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * Somewhere to send text from the panel: [type] "url" opens [url] with the text in it (in the
 * browser, or the app that handles those links: DeepL's, ChatGPT's, …), "app" sends it to one
 * app (its activity in [url], taking [action]: Android's share or "process text"). [template]
 * is what's sent, e.g. a prompt around the text. The Share menu's own two, [COPY] and [SHEET],
 * are in its list as well, for their place in it.
 */
data class ShareTarget(
    val type: String,
    val name: String,
    val url: String = "",
    val template: String = TEXT,
    val action: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("type", type).put("name", name).put("url", url).put("template", template).put("action", action)

    /** One of the Share menu's own, which can be moved but not changed or removed */
    val own: Boolean get() = type == COPY.type || type == SHEET.type

    /** What's sent: [template] with {text}, {source} (its language's name) and {language} (the translation language's) filled in. */
    fun message(text: String, language: String, source: Language = ActiveLanguage.current): String =
        fill(template.ifBlank { TEXT }, mapOf("text" to text, "source" to englishName(source), "language" to language))

    /** The URL to open: {text} is the [message], {source} and {target} the codes of its language and the translation's; all URL-encoded. */
    fun link(text: String, targetCode: String, language: String, source: Language = ActiveLanguage.current): String =
        fill(url.trim(), mapOf("text" to message(text, language, source), "source" to source.code, "target" to targetCode).mapValues { encode(it.value) })

    /** The preset it was made from, as it was, if it has been changed since; for an AI's app, with the prompt it came with */
    val original: ShareTarget? get() {
        val preset = if (type == "app") copy(template = promptFor(name, url)) else PRESETS.firstOrNull { it.name == name && it.type == type }
        return preset?.takeIf { it != this && (type == "url" || it.template != TEXT) }
    }

    /** Whether it's asked something about the text (ChatGPT, Claude), rather than only sent it */
    val asks: Boolean get() = "grammar" in template || template.trim() != TEXT && aiService(name, url) != null

    companion object {
        const val TEXT = "{text}"

        fun fromJson(o: JSONObject) = ShareTarget(
            o.getString("type"), o.optString("name"),
            o.optString("url").let { OLD_URLS[it] ?: it },
            o.optString("template", TEXT).ifEmpty { TEXT }.let { if (it == OLD_EXPLAIN) EXPLAIN else it },
            o.optString("action"),
        )

        /** The Share menu for the saved [list]: with its own two, at the top if the list is from before they were in it */
        fun menu(list: List<ShareTarget>): List<ShareTarget> = listOf(COPY, SHEET).filter { own -> list.none { it.type == own.type } } + list

        /** [text] with each {name} in [values] filled in, once: one that comes in with a value stays as it is */
        private fun fill(text: String, values: Map<String, String>): String =
            Regex("\\{(\\w+)\\}").replace(text) { values[it.groupValues[1]] ?: it.value }

        private fun englishName(language: Language): String = Locale.forLanguageTag(language.code).getDisplayLanguage(Locale.ENGLISH)

        /** Percent-encoding for any part of a URL (also the fragment DeepL reads): spaces as %20, / as %2F. */
        fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        private const val EXPLAIN = "Explain this {source} text in {language}: its meaning, vocabulary and grammar.\n\n{text}"

        /** The presets as they were when Yomitori read only Japanese: saved ones left as they were go on as today's */
        private const val OLD_EXPLAIN = "Explain this Japanese text in {language}: its meaning, vocabulary and grammar.\n\n{text}"
        private val OLD_URLS = mapOf(
            "https://www.deepl.com/translator#ja/{target}/{text}" to "https://www.deepl.com/translator#{source}/{target}/{text}",
            "https://translate.google.com/?sl=ja&tl={target}&text={text}&op=translate" to "https://translate.google.com/?sl={source}&tl={target}&text={text}&op=translate",
        )

        /** The Share menu's own: the clipboard, and Android's share sheet */
        val COPY = ShareTarget("copy", "")
        val SHEET = ShareTarget("share", "")

        /** AI services as they're called in the names of their apps, packages and links, by what to call them */
        private val AI_SERVICES = linkedMapOf(
            "chatgpt" to "ChatGPT", "openai" to "ChatGPT", "claude" to "Claude", "anthropic" to "Claude", "gemini" to "Gemini", "apps.bard" to "Gemini",
            "perplexity" to "Perplexity", "copilot" to "Copilot", "grok" to "Grok", "deepseek" to "DeepSeek", "mistral" to "Mistral", "qwen" to "Qwen", "kimi" to "Kimi",
        )

        /** The AI service an app or link is, by its [name], else its [address] (a package or URL); null if it's none known */
        fun aiService(name: String, address: String): String? = listOf(name, address).firstNotNullOfOrNull { said ->
            AI_SERVICES.entries.firstOrNull { it.key in said.lowercase(Locale.ROOT) }?.value
        }

        /** What an app is sent at first: an AI is asked to explain the text, any other gets only the text */
        fun promptFor(name: String, address: String): String = if (aiService(name, address) != null) EXPLAIN else TEXT

        /** Ready-made targets to add (the user can change any of them). */
        val PRESETS = listOf(
            ShareTarget("url", "DeepL", "https://www.deepl.com/translator#{source}/{target}/{text}"),
            ShareTarget("url", "Google Translate", "https://translate.google.com/?sl={source}&tl={target}&text={text}&op=translate"),
            ShareTarget("url", "ChatGPT", "https://chatgpt.com/?q={text}", EXPLAIN),
            ShareTarget("url", "Claude", "https://claude.ai/new?q={text}", EXPLAIN),
            ShareTarget("url", "Perplexity", "https://www.perplexity.ai/search?q={text}", EXPLAIN),
            ShareTarget("url", "Jisho", "https://jisho.org/search/{text}"),
            ShareTarget("url", "Google", "https://www.google.com/search?q={text}"),
        )

        /** What the list starts with */
        val DEFAULTS = listOf(PRESETS[0], PRESETS[2])
    }
}
