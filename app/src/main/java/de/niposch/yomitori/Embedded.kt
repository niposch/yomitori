package de.niposch.yomitori

import android.content.Context
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.translation.TranslationSettings

/**
 * Yomitori is built twice: as the app, and as a part of Kikitori, which looks words up without the
 * app that way. The part has the lookup, the dictionaries, their settings and Anki, but nothing that
 * reads the screen or pictures, no translation on the phone and no updates of its own, so that it
 * stays small (docs/embedding.md).
 */
object Embedded {
    /** Whether this is the part in Kikitori */
    val on get() = BuildConfig.EMBEDDED

    /** Tells core the language of the settings profile in use, before anything reads text */
    fun start(context: Context) {
        val app = context.applicationContext ?: context
        ActiveLanguage.provider = { Language.of(Profiles(app).language(app.activeProfile())) }
        ActiveLanguage.learned = { Languages.learned(app) }
        ActiveLanguage.translation = { TranslationSettings(app).target }
        GrammarUpdates.start(app)
    }
}
