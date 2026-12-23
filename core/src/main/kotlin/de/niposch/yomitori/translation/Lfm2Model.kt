package de.niposch.yomitori.translation

/**
 * Liquid AI's LFM2-350M-ENJP-MT, a small language model made to translate between Japanese and
 * English, which Yomitori runs on the phone (Llm in the app) for single sentences: it translates
 * casual speech, slang and names better than Firefox's models, in a second or two. The app downloads
 * it from Liquid AI's page on Hugging Face when asked to: its licence (LFM Open License v1.0) isn't
 * an open source one, so it isn't in the APK.
 */
object Lfm2Model {
    const val URL = "https://huggingface.co/LiquidAI/LFM2-350M-ENJP-MT-GGUF/resolve/889c88c3d3681b4f342ae210a1d2a1369aba0e10/LFM2-350M-ENJP-MT-Q4_K_M.gguf"
    const val SHA256 = "574ef7980dd20d69b494bce82565db5f25124d404be02052bbca62277d33077b"
    const val BYTES = 229_000_000L

    /** Its file on the phone, with its revision, so that a newer one is downloaded anew */
    const val FILE = "lfm2/enjp-mt-889c88c3.gguf"

    /** At most this many tokens of translation: a long sentence's, with room to spare */
    const val MAX_TOKENS = 512

    /** A step of a translation: by LFM2 or by Firefox's models, [from] → [to] */
    data class Step(val lfm2: Boolean, val from: String, val to: String)

    /**
     * How [source] → [target] goes: LFM2 between Japanese and English, and Firefox's models
     * between English and another language (Japanese → English → German, German → English →
     * Japanese); none where neither side is Japanese.
     */
    fun steps(source: String, target: String): List<Step>? = when {
        source == target -> null
        source == JAPANESE && target == ENGLISH -> listOf(Step(true, JAPANESE, ENGLISH))
        source == ENGLISH && target == JAPANESE -> listOf(Step(true, ENGLISH, JAPANESE))
        source == JAPANESE -> listOf(Step(true, JAPANESE, ENGLISH), Step(false, ENGLISH, target))
        target == JAPANESE -> listOf(Step(false, source, ENGLISH), Step(true, ENGLISH, JAPANESE))
        else -> null
    }

    /** What LFM2 has to be told to translate into [target]; it translates nothing without it. */
    fun systemPrompt(target: String) = if (target == JAPANESE) "Translate to Japanese." else "Translate to English."

    /**
     * The model's answer as the translation: it sometimes starts a line with "- " as subtitles
     * do, which isn't in the text.
     */
    fun clean(answer: String): String = answer.trim().removePrefix("- ").trim()

    private const val JAPANESE = TargetLanguage.JAPANESE
    private const val ENGLISH = "en"
}
