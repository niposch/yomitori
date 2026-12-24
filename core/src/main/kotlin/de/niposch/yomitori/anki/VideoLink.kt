package de.niposch.yomitori.anki

/** A card's link to the video its line is from ([AnkiSettings.videoTime]) */
object VideoLink {
    private val YOUTUBE = Regex("^https?://((www|m)\\.)?(youtube\\.com/watch\\?|youtu\\.be/)", RegexOption.IGNORE_CASE)
    private val AT = Regex("([?&])(t|start)=[^&#]*(&|(?=#)|$)")

    /**
     * [url] opening the video at [time] ("12:34"), where the line is, or [atLine] off, from its start.
     * Only YouTube's links are known to say where; others, and those without a [time], stay as they are.
     */
    fun of(url: String, time: String, atLine: Boolean): String {
        if (time.isEmpty() || YOUTUBE.find(url) == null) return url
        if (atLine && AT.containsMatchIn(url)) return url
        val plain = AT.replace(url) { if (it.groupValues[3] == "&") it.groupValues[1] else "" }
        if (!atLine) return plain
        val seconds = time.split(':').fold(0) { sum, part -> sum * 60 + (part.toIntOrNull() ?: return url) }
        return plain.substringBefore('#') + (if ('?' in plain) "&" else "?") + "t=${seconds}s"
    }
}
