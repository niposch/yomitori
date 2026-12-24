package de.niposch.yomitori.translation

import de.niposch.yomitori.language.Words
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.KeyValueStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Translate page translates between the language read and one other, either way: which way
 * comes from the text typed, as DeepL's app tells the language as you type.
 */
object TranslateDirection {
    /**
     * The language [text] is in, [own] (the one read) or [other]. For Japanese: with kana in it, or
     * kanji without kana unless [other] is Chinese. For others: by the script, and where both have
     * the same one, by the short words only one of them has ([COMMON]) and its letters. Text that
     * says nothing (none yet) counts as [own].
     */
    fun sourceOf(text: String, other: String, own: String = TargetLanguage.JAPANESE): String {
        if (own == TargetLanguage.JAPANESE) return when {
            text.any(::isKana) -> own
            text.any(::isHan) -> if (other == "zh") other else own
            text.any(Char::isLetter) -> other
            else -> own
        }
        val mine = Language.of(own)
        val theirs = Language.find(other) ?: return own
        if (mine.script != theirs.script) return if (mine.hasText(text) || !text.any(Char::isLetter)) own else other
        val words = Words.of(text).map { text.substring(it).lowercase() }
        fun said(language: Language, against: Language): Int {
            val common = COMMON[language.code].orEmpty() - COMMON[against.code].orEmpty()
            return words.count { it in common } * 2 + text.count { it.lowercaseChar() in LETTERS[language.code].orEmpty() && it.lowercaseChar() !in LETTERS[against.code].orEmpty() }
        }
        return if (said(theirs, mine) > said(mine, theirs)) other else own
    }

    /** The commonest short words of the languages in one script, which nearly every sentence has some of */
    internal val COMMON = mapOf(
        "en" to "the of and to in is you that it he was for on are with his they i be this have from or had by not what we can my do your she there",
        "es" to "de la que el en y a los se del las un por con no una su para es al lo como más pero sus le ya este sí porque está yo hay muy me qué",
        "fr" to "de la le et les des en un du une que est pour qui dans a par plus pas au sur ne se ce il sont avec je vous nous tu c'est elle mais mon",
        "de" to "der die und in den von zu das mit sich des auf für ist im dem nicht ein eine als auch es an werden aus er hat dass sie ich wir du aber",
        "it" to "di e il la che in a per un è del non le si una i con da al come più ma ha gli sono io lo mi della ti questo cosa anche ho",
        "pt" to "de a o que e do da em um para é com não uma os no se na por mais as dos como mas foi ao ele das tem eu você isso está muito",
        "nl" to "de van het een en in is dat op te zijn met voor niet die er aan om ook als dan maar bij ik je hij ze wij heeft was naar nog",
        "sv" to "och i att det som en på är av för med den till inte om ett men jag har de vi du han hon var så kan från nu mycket",
        "pl" to "w i na z się nie do to że jest o a jak za co tak po ale od czy był ja ty on dla przez już tylko mi mam są",
        "tr" to "bir ve bu da de için ile çok ne var ben sen daha gibi ama mi değil o kadar en her şey olarak sonra yok ki bana biz",
        "cs" to "a se v na je že to s z do i o k ve pro za by ale si po jako jsem ne co tak jsou byl má už ten jen",
        "id" to "yang dan di ini itu dengan untuk tidak dari dalam akan pada saya juga ke ada bisa kami kita dia anda karena sudah atau apa",
        "ru" to "и в не на я что он с как это а то все она так но они мы вы было бы ты из у за",
        "uk" to "і в не на я що він з як це а то все вона так але вони ми ви було б ти із у за та є до",
    ).mapValues { it.value.split(' ').toSet() }

    /** Letters that tell a language from others in its script */
    private val LETTERS = mapOf(
        "es" to "ñ¿¡", "fr" to "çœèêëùûâîô", "de" to "ßäöü", "it" to "òìù", "pt" to "ãõç", "sv" to "åäö", "pl" to "ąćęłńśźż", "tr" to "ğışçöü",
        "cs" to "ěšřžůčťďň", "ru" to "ыэъё", "uk" to "іїєґ",
    )

    private fun isKana(c: Char) = c in 'ぁ'..'ヿ' && c != '・' || c in 'ㇰ'..'ㇿ' || c in 'ｦ'..'ﾝ'

    private fun isHan(c: Char) = c in '一'..'鿿' || c in '㐀'..'䶿' || c in '豈'..'﫿' || c == '々'
}

/**
 * What was translated on the Translate page, newest first, to go back to: kept on the phone
 * only, at most [MAX] of them, each text once.
 */
class TranslationHistory(private val prefs: KeyValueStore) {
    data class Entry(val text: String, val translation: String, val source: String, val target: String) {
        fun toJson(): JSONObject = JSONObject().put("text", text).put("translation", translation).put("source", source).put("target", target)

        companion object {
            fun fromJson(o: JSONObject) = Entry(o.getString("text"), o.getString("translation"), o.getString("source"), o.getString("target"))
        }
    }

    fun entries(): List<Entry> = prefs.getString(KEY, null)
        ?.let { runCatching { JSONArray(it).let { a -> List(a.length()) { i -> Entry.fromJson(a.getJSONObject(i)) } } }.getOrNull() }
        .orEmpty()

    /** [entry] first; it takes the place of the same text's and of [replacing]'s (the text it was typed on from) */
    fun add(entry: Entry, replacing: String? = null) =
        save(listOf(entry) + entries().filter { it.text != entry.text && it.text != replacing })

    fun remove(text: String) = save(entries().filter { it.text != text })

    fun clear() = save(emptyList())

    private fun save(entries: List<Entry>) = prefs.edit().putString(KEY, JSONArray(entries.take(MAX).map { it.toJson() }).toString()).apply()

    companion object {
        const val PREFS = "translate_history"
        const val MAX = 100
        private const val KEY = "entries"
    }
}
