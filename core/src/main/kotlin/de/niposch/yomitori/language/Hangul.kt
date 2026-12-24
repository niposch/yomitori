package de.niposch.yomitori.language

/** Korean syllables as the letters they're made of and back, as hangul-js has them, which Yomitan's rules are written for */
object Hangul {
    private const val LEADS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private const val TAILS = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

    /** Vowels and final consonants written as two: ㅘ is ㅗㅏ */
    private val PAIRS = mapOf(
        'ㅘ' to "ㅗㅏ", 'ㅙ' to "ㅗㅐ", 'ㅚ' to "ㅗㅣ", 'ㅝ' to "ㅜㅓ", 'ㅞ' to "ㅜㅔ", 'ㅟ' to "ㅜㅣ", 'ㅢ' to "ㅡㅣ",
        'ㄳ' to "ㄱㅅ", 'ㄵ' to "ㄴㅈ", 'ㄶ' to "ㄴㅎ", 'ㄺ' to "ㄹㄱ", 'ㄻ' to "ㄹㅁ", 'ㄼ' to "ㄹㅂ", 'ㄽ' to "ㄹㅅ", 'ㄾ' to "ㄹㅌ", 'ㄿ' to "ㄹㅍ", 'ㅀ' to "ㄹㅎ", 'ㅄ' to "ㅂㅅ",
    )
    private val JOINED = PAIRS.entries.associate { (one, two) -> two to one }

    /**
     * Whether [syllable] ends in ㄳ, ㄽ or ㅄ. The rules put back the ㅅ that some verbs lose before
     * a vowel (지을: 짓다), which only a stem without another final consonant can have lost: 밥을 is
     * 밥, rice, and not a form of 밦다.
     */
    fun endsInAddedS(syllable: Char): Boolean = syllable in '가'..'힣' && TAILS[(syllable - '가') % 28] in "ㄳㄽㅄ"

    fun apart(text: String): String = buildString {
        for (c in text) {
            if (c !in '가'..'힣') {
                append(PAIRS[c] ?: c)
                continue
            }
            val index = c - '가'
            append(LEADS[index / 588])
            VOWELS[index % 588 / 28].let { append(PAIRS[it] ?: it) }
            if (index % 28 > 0) TAILS[index % 28].let { append(PAIRS[it] ?: it) }
        }
    }

    /** [letters] as syllables: each as long as it can be, but for a consonant a vowel follows, which starts the next */
    fun together(letters: String): String = buildString {
        var i = 0
        fun vowelAt(at: Int) = letters.getOrNull(at)?.let { it in VOWELS } == true
        while (i < letters.length) {
            val lead = LEADS.indexOf(letters[i])
            if (lead < 0 || !vowelAt(i + 1)) {
                append(letters[i++])
                continue
            }
            i++
            var vowel = letters[i++]
            if (vowelAt(i)) JOINED["$vowel${letters[i]}"]?.let { vowel = it; i++ }
            var tail = 0
            if (i < letters.length && TAILS.indexOf(letters[i]) > 0 && !vowelAt(i + 1)) {
                tail = TAILS.indexOf(letters[i++])
                val both = letters.getOrNull(i)?.takeIf { !vowelAt(i + 1) }?.let { JOINED["${TAILS[tail]}$it"] }
                if (both != null && both in TAILS) {
                    tail = TAILS.indexOf(both)
                    i++
                }
            }
            append('가' + lead * 588 + VOWELS.indexOf(vowel) * 28 + tail)
        }
    }
}
