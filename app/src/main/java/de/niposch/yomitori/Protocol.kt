package de.niposch.yomitori

/**
 * What Yomitori and Kikitori call things when they talk to each other. It's written down here alone: Yomitori answers
 * with these names, and Kikitori, which is built from this file too (docs/embedding.md), asks with them.
 *
 * Two installed apps can still be of different ages. So a name here isn't changed or given another meaning, but a new
 * one added; where that won't do, the version goes up (docs/lookup-intent.md, `lookUpVersion` in app/build.gradle.kts,
 * and [de.niposch.yomitori.handover.HandOver.PROTOCOL] for the hand-over), and the older app asks for its update.
 */
object Protocol {
    const val YOMITORI = "de.niposch.yomitori"
    const val KIKITORI = "de.niposch.kikitori"

    /** What a build beside the release adds to its name */
    const val DEBUG = ".debug"

    const val LOOK_UP = "de.niposch.yomitori.action.LOOK_UP"
    const val TAKE_OVER = "de.niposch.yomitori.action.TAKE_OVER"
    const val KIKITORI_DICTIONARIES = "de.niposch.kikitori.action.DICTIONARIES"
    const val CHECK_UPDATE = "de.niposch.action.CHECK_UPDATE"

    /** The versions this source was written for, which the manifest says too */
    const val NEWEST = BuildConfig.LOOKUP_VERSION
    const val OLDEST = BuildConfig.LOOKUP_MIN_VERSION

    /** The lookup's meta-data in the manifest */
    object Meta {
        private const val META = "de.niposch.yomitori.lookup."
        const val VERSION = META + "VERSION"
        const val MIN_VERSION = META + "MIN_VERSION"
        const val LANGUAGES = META + "LANGUAGES"
    }

    /** The lookup's extras */
    object Extra {
        private const val EXTRA = "de.niposch.yomitori.extra."
        const val VERSION = EXTRA + "VERSION"
        const val LANGUAGE = EXTRA + "LANGUAGE"
        const val SPEAKS = EXTRA + "SPEAKS"
        const val OFFSET = EXTRA + "OFFSET"
        const val TITLE = EXTRA + "TITLE"
        const val URL = EXTRA + "URL"
        const val PLAYBACK_TIME = EXTRA + "PLAYBACK_TIME"
        const val TEXT_BOUNDS = EXTRA + "TEXT_BOUNDS"
        const val CHARACTER_BOUNDS = EXTRA + "CHARACTER_BOUNDS"
        const val HIDE_STATUS_BAR = EXTRA + "HIDE_STATUS_BAR"
        const val MORE_BOUNDS = EXTRA + "MORE_BOUNDS"
        const val ON_MORE = EXTRA + "ON_MORE"
        const val X = EXTRA + "X"
        const val Y = EXTRA + "Y"
        const val PICTURE = EXTRA + "PICTURE"
        const val AUDIO = EXTRA + "AUDIO"
    }

    /** What the status provider is asked */
    object Ask {
        const val STATUS = "status"
        const val TRANSLATE = "translate"
        const val WORDS = "words"
        const val MEANINGS = "meanings"
        const val GRAMMAR = "grammar"

        /** As many texts are taken at a time */
        const val MOST_TEXTS = 100
    }

    /** What's in the questions and answers */
    object Key {
        const val READY = "READY"
        const val COMING = "COMING"
        const val LANGUAGE = "LANGUAGE"
        const val TEXTS = "TEXTS"
        const val LINES = "LINES"
        const val STARTS = "STARTS"
        const val ENDS = "ENDS"
        const val WORDS = "WORDS"
        const val READINGS = "READINGS"
        const val RANKS = "RANKS"
        const val STATES = "STATES"
        const val ANKI = "ANKI"
        const val IDS = "IDS"
        const val NAMES = "NAMES"
        const val MEANINGS = "MEANINGS"
        const val LEVELS = "LEVELS"
    }
}
