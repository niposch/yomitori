package de.niposch.yomitori

import de.niposch.yomitori.language.Language

/** A sentence to try Yomitori on in each language, with something inflected in it: "I study … every day." */
object TrySentences {
    private val SENTENCES = mapOf(
        "ja" to "毎日、日本語を勉強しています。",
        "en" to "I've been learning English for two years.",
        "es" to "Todos los días estudio español con mis amigos.",
        "fr" to "J'apprends le français depuis deux ans.",
        "de" to "Ich fange jeden Morgen mit neuen Wörtern an.",
        "it" to "Ogni giorno studiamo l'italiano insieme.",
        "ko" to "저는 매일 한국어를 공부하고 있어요.",
        "zh" to "我每天都在学习中文。",
        "pt" to "Todos os dias aprendemos palavras novas.",
        "ru" to "Я каждый день учу новые слова.",
        "nl" to "Ik leer elke dag nieuwe woorden.",
        "sv" to "Jag lär mig nya ord varje dag.",
        "tr" to "Her gün yeni kelimeler öğreniyorum.",
        "pl" to "Codziennie uczę się nowych słów.",
        "el" to "Κάθε μέρα μαθαίνω καινούριες λέξεις.",
        "uk" to "Я щодня вивчаю нові слова.",
        "cs" to "Každý den se učím nová slova.",
        "id" to "Saya belajar kata-kata baru setiap hari.",
    )

    fun of(language: Language): String = SENTENCES[language.code] ?: SENTENCES.getValue("ja")
}
