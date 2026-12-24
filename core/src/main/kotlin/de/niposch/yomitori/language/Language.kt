package de.niposch.yomitori.language

import de.niposch.yomitori.japanese.Deinflection
import de.niposch.yomitori.japanese.Deinflector
import de.niposch.yomitori.japanese.Japanese
import de.niposch.yomitori.japanese.LanguageTransformer
import de.niposch.yomitori.japanese.TextVariants
import de.niposch.yomitori.japanese.TextVariants.Variant
import java.text.Normalizer
import java.util.Locale

/**
 * What a language is written in, which says how OCR reads it: with the recognizer in the APK
 * (Japanese and Chinese), or with the one for the script, which is downloaded ([ocr]: its name).
 */
enum class Script(val ocr: String? = null) {
    JAPANESE, CHINESE, LATIN("latin"), CYRILLIC("eslav"), GREEK("el"), HANGUL("korean")
}

/**
 * A language someone reads with Yomitori, by its ISO 639-1 [code], and its [name] in itself: which
 * characters are its text, where its words are, how a word may be written otherwise ([variants])
 * and what it may be an inflection of ([deinflect]), as Yomitan's language descriptors have them
 * (ext/js/language). Each settings profile has one ([de.niposch.yomitori.settings.Profile.language]).
 */
abstract class Language(val code: String, val name: String, val script: Script) {
    /** Its ISO 639-3 code, as Tatoeba and Lingua Libre have it (Mandarin's for Chinese on Tatoeba, [tatoeba]) */
    val iso3: String get() = ISO3.getValue(code)
    val tatoeba: String get() = if (code == "zh") "cmn" else iso3

    /** Whether [c] is text in this language's script: what's on screen without any isn't read */
    abstract fun isText(c: Char): Boolean

    fun hasText(text: CharSequence): Boolean = text.any(::isText)

    /** Whether spaces are between its words, so a tap means the word between them ([Words]) */
    open val spaced: Boolean get() = true

    /** Whether it writes words together as one (Haustürschlüssel), which a dictionary has only the parts of */
    open val compounds: Boolean get() = false

    /** Whether verbs have prefixes that stand at the clause's end: ruft … an of anrufen */
    val separable: Boolean get() = code == "de" || code == "nl"

    val isJapanese: Boolean get() = code == "ja"

    /** Whether it has kanji (hanzi), which kanji dictionaries have entries for */
    val hasKanji: Boolean get() = script == Script.JAPANESE || script == Script.CHINESE

    /** Whether it can be written in columns, from top to bottom */
    val vertical: Boolean get() = hasKanji

    /** [text] as it may be written in a dictionary, itself first, each with how many changes made it so */
    abstract fun variants(text: String): List<Variant>

    /** [text] itself (first) and every form it could be an inflection of */
    abstract fun deinflect(text: String): List<Deinflection>

    /** Can a dictionary entry with the part-of-speech [rules] be the word [conditions] ([Deinflection.conditions]) describe? */
    abstract fun accepts(conditions: Int, rules: String, expression: String, reading: String, tags: String): Boolean

    /** What an inflection (by its name, as in [Deinflection.inflections]) is */
    abstract fun description(inflection: String): String?

    override fun toString() = code

    companion object {
        val JAPANESE: Language = object : Language("ja", "日本語", Script.JAPANESE) {
            override val spaced get() = false
            override fun isText(c: Char) = Japanese.isJapanese(c)
            override fun variants(text: String) = TextVariants.of(text)
            override fun deinflect(text: String) = Deinflector.deinflect(text)
            override fun accepts(conditions: Int, rules: String, expression: String, reading: String, tags: String) =
                Deinflector.accepts(conditions, rules, expression, reading, tags)
            override fun description(inflection: String) = Deinflector.description(inflection)
        }

        private val ISO3 = mapOf(
            "ja" to "jpn", "en" to "eng", "es" to "spa", "fr" to "fra", "de" to "deu", "it" to "ita", "ko" to "kor", "zh" to "zho", "pt" to "por", "ru" to "rus",
            "nl" to "nld", "sv" to "swe", "tr" to "tur", "pl" to "pol", "el" to "ell", "uk" to "ukr", "cs" to "ces", "id" to "ind",
        )

        /** Every language there is, the most learned first */
        val ALL: List<Language> = listOf(
            JAPANESE,
            Alphabetic("en", "English", Script.LATIN, transforms = true),
            Alphabetic("es", "Español", Script.LATIN, transforms = true),
            Alphabetic("fr", "Français", Script.LATIN, transforms = true),
            Alphabetic("de", "Deutsch", Script.LATIN, transforms = true, compounds = true),
            Alphabetic("it", "Italiano", Script.LATIN),
            Alphabetic("ko", "한국어", Script.HANGUL, transforms = true),
            Chinese,
            Alphabetic("pt", "Português", Script.LATIN),
            Alphabetic("ru", "Русский", Script.CYRILLIC),
            Alphabetic("nl", "Nederlands", Script.LATIN, compounds = true),
            Alphabetic("sv", "Svenska", Script.LATIN, compounds = true),
            Alphabetic("tr", "Türkçe", Script.LATIN),
            Alphabetic("pl", "Polski", Script.LATIN),
            Alphabetic("el", "Ελληνικά", Script.GREEK),
            Alphabetic("uk", "Українська", Script.CYRILLIC, transforms = true),
            Alphabetic("cs", "Čeština", Script.LATIN),
            Alphabetic("id", "Bahasa Indonesia", Script.LATIN),
        )

        private val byCode = ALL.associateBy { it.code }

        /** The language [code] says (a tag's too: de-AT, zh_Hant, Java's old "in"); null if Yomitori hasn't it */
        fun find(code: String?): Language? = code?.lowercase(Locale.ROOT)?.split('-', '_')?.first()?.let { byCode[if (it == "in") "id" else it] }

        fun of(code: String?): Language = find(code) ?: JAPANESE
    }
}

/**
 * The language of the settings profile in use, for what isn't told one: [provider] is the app's,
 * which reads the profile's; without one (core's tests) it's Japanese.
 */
object ActiveLanguage {
    @Volatile
    var provider: () -> Language = { Language.JAPANESE }

    val current: Language get() = provider()

    /** Every language there's a settings profile for: what's on the screen may be in any of them */
    @Volatile
    var learned: () -> List<Language> = { listOf(current) }

    /** The language the profile translates into, by its code: what example sentences come translated into */
    @Volatile
    var translation: () -> String = { "en" }
}

/** Chinese, simplified and traditional: words are found as Japanese ones are, by the longest a dictionary has, but none inflects */
private object Chinese : Language("zh", "中文", Script.CHINESE) {
    override val spaced get() = false

    override fun isText(c: Char) = Japanese.isKanji(c) || c == '〇' || c in '㄀'..'ㄯ' || c in '⺀'..'⿕'

    /** Radicals written as such (⼀) as the characters they are */
    override fun variants(text: String): List<Variant> {
        val normal = Normalizer.normalize(text, Normalizer.Form.NFKC)
        return if (normal == text) listOf(Variant(text, 0)) else listOf(Variant(text, 0), Variant(normal, 1))
    }

    override fun deinflect(text: String) = listOf(Deinflection(text, 0, emptyList()))

    override fun accepts(conditions: Int, rules: String, expression: String, reading: String, tags: String) = true

    override fun description(inflection: String): String? = null
}

/**
 * A language of words with spaces between them, in an alphabet (Hangul's too). With [transforms],
 * Yomitan has rules for its inflections (scripts/update-yomitan-languages.mjs); the others' are found
 * by the dictionaries, whose entries for Wiktionary's inflection tables say what they're a form of
 * ([de.niposch.yomitori.dictionary.Yomitan.FormOf]), as the rules' languages' are too.
 */
private class Alphabetic(code: String, name: String, script: Script, private val transforms: Boolean = false, override val compounds: Boolean = false) :
    Language(code, name, script) {

    private val locale = Locale(code)

    private val transformer: LanguageTransformer? by lazy {
        if (!transforms) null
        else LanguageTransformer(Language::class.java.getResourceAsStream("$code-transforms.json")!!.bufferedReader().use { it.readText() })
    }
    private val names by lazy { transformer?.transforms.orEmpty().associate { it.id to it.name } }
    private val descriptions by lazy { transformer?.transforms.orEmpty().associate { it.name to it.description } }

    override fun isText(c: Char): Boolean = c.isLetter() && when (script) {
        Script.HANGUL -> c in '가'..'힣' || c in 'ᄀ'..'ᇿ' || c in '㄰'..'㆏'
        Script.CYRILLIC -> c in 'Ѐ'..'ԯ'
        Script.GREEK -> c in 'Ͱ'..'Ͽ' || c in 'ἀ'..'῿'
        else -> c in 'a'..'z' || c in 'A'..'Z' || c > '\u007f' && Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN
    }

    override fun variants(text: String): List<Variant> {
        val out = LinkedHashMap<String, Int>()
        out[text] = 0
        fun step(change: (String) -> List<String>) {
            for ((s, steps) in out.entries.toList()) for (v in change(s)) if (v != s && (out[v] ?: Int.MAX_VALUE) > steps + 1) out[v] = steps + 1
        }
        // Dictionaries have letters with their accents as one character
        step { listOf(Normalizer.normalize(it, Normalizer.Form.NFC)) }
        if (script != Script.HANGUL) {
            // A sentence's first word, and a title in capitals: HAUS as haus, Haus
            step { listOf(it.lowercase(locale)) }
            step { s -> if (s.any { it.isUpperCase() }) emptyList() else listOf(s.replaceFirstChar { it.titlecase(locale) }) }
        }
        if (text.any { it in APOSTROPHES }) step { s -> listOf('\'', '’').map { a -> s.map { if (it in APOSTROPHES) a else it }.joinToString("") } }
        when (code) {
            "de" -> step { listOf(it.replace("ẞ", "SS").replace("ß", "ss"), it.replace("ss", "ß")) }
            // Stress marks, which dictionaries and schoolbooks write and nobody else does, and ё, which most write е
            "ru" -> {
                step { listOf(withoutStress(it)) }
                step { listOf(it.replace('ё', 'е').replace('Ё', 'Е')) }
                step { s -> if ('ё' in s) emptyList() else s.indices.filter { s[it] == 'е' }.map { s.replaceRange(it, it + 1, "ё") } }
            }
            "uk" -> step { listOf(withoutStress(it)) }
            // The second accent a word gets from the one after it: πρόσωπό μου
            "el" -> step { listOf(oneAccent(it)) }
            "it", "id" -> step { listOf(Normalizer.normalize(it, Normalizer.Form.NFD).replace(ACCENTS, "")) }
        }
        return out.map { (s, steps) -> Variant(s, steps) }
    }

    private fun withoutStress(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace("́", "").let { Normalizer.normalize(it, Normalizer.Form.NFC) }

    private fun oneAccent(s: String): String {
        val apart = Normalizer.normalize(s, Normalizer.Form.NFD)
        val first = apart.indexOf('́')
        if (first < 0) return s
        return Normalizer.normalize(apart.substring(0, first + 1) + apart.substring(first + 1).replace("́", ""), Normalizer.Form.NFC)
    }

    override fun deinflect(text: String): List<Deinflection> {
        val transformer = transformer ?: return listOfNotNull(
            Deinflection(text, 0, emptyList()),
            // Czech writes "not" on the verb, which Wiktionary's tables leave out: nemám
            Deinflection(text.drop(2), 0, listOf("negative")).takeIf { code == "cs" && text.startsWith("ne") && text.length > 3 },
        )
        // Korean's rules are for its letters one by one: 갔 is ㄱㅏㅆ
        val hangul = script == Script.HANGUL
        return transformer.transform(if (hangul) Hangul.apart(text) else text).map { result ->
            Deinflection(if (hangul) Hangul.together(result.text) else result.text, result.conditions, result.trace.map { names[it.transform] ?: it.transform })
        }.distinct().filter { !hangul || it.text == text || it.text.none { c -> c !in text && Hangul.endsInAddedS(c) } }
    }

    override fun accepts(conditions: Int, rules: String, expression: String, reading: String, tags: String): Boolean =
        conditions == 0 || LanguageTransformer.conditionsMatch(conditions, transformer?.conditionFlagsFromPartsOfSpeech(rules.split(' ')) ?: 0)

    override fun description(inflection: String): String? = descriptions[inflection]?.takeIf { it.isNotEmpty() }
        ?: (if (code == "ko") InflectionHints.of(this, listOf(inflection)).firstOrNull()?.short else null) ?: WordForms.description(code, inflection)

    private companion object {
        const val APOSTROPHES = "'’ʼ‘`´"
        val ACCENTS = Regex("[̀-ͯ]")
    }
}
