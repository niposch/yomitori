package de.niposch.yomitori

import android.app.Application
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.Languages
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.translation.TranslationSettings

/** The app, which tells core the language of the settings profile in use before anything reads text */
class YomitoriApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ActiveLanguage.provider = { Language.of(Profiles(this).language(activeProfile())) }
        ActiveLanguage.learned = { Languages.learned(this) }
        ActiveLanguage.translation = { TranslationSettings(this).target }
        GrammarUpdates.start(this)
    }
}
