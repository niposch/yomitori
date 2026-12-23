package de.niposch.yomitori.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import de.niposch.yomitori.LookupActivity
import de.niposch.yomitori.R
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.translation.TargetLanguage
import de.niposch.yomitori.translation.TranslationSettings
import java.util.Locale

/**
 * The languages read with Yomitori: each has a settings profile of its own ([Profile.language]),
 * with its dictionaries, Anki deck and words, sound and translation. Which one is read is the
 * default profile's, unless the app on screen is in another's or says itself what it sends.
 */
object Languages {
    /** What the phone's owner probably speaks best: the first of the phone's languages that can be translated into, but [learned] */
    fun spoken(context: Context, learned: Language): String {
        val locales = context.resources.configuration.locales
        val codes = (0 until locales.size()).mapNotNull { Language.find(locales[it].language)?.code }
        return (codes + "en" + "de").first { code -> code != learned.code && TargetLanguage.ALL.any { it.code == code } }
    }

    /** The languages that have a profile, in the profiles' order */
    fun learned(context: Context): List<Language> = Profiles(context).list().map { Language.of(it.language) }.distinct()

    /** Reads [language] from now on: with the profile there is for it, or a new one. Returns the profile's id. */
    fun learn(context: Context, language: Language): Int {
        val profiles = Profiles(context)
        val id = profiles.forLanguage(language.code, null) ?: create(context, language)
        profiles.default = id
        profiles.edited = id
        return id
    }

    /** Makes the default profile, not used for anything yet, [language]'s: the first start's choice */
    fun startWith(context: Context, language: Language) {
        val profiles = Profiles(context)
        val id = profiles.default
        val before = profiles.get(id) ?: return
        if (before.language == language.code) return
        // One for it is there already: that one, rather than a second
        if (profiles.forLanguage(language.code, null) != null || DictionaryDb.get(context).dictionaries(id).any { it.enabled }) {
            learn(context, language)
            return
        }
        profiles.setLanguage(id, language.code)
        profiles.rename(id, if (language.isJapanese) Profiles.DEFAULT_NAME else language.name)
        TranslationSettings(context.preferences(TranslationSettings.PREFS, id)).target = spoken(context, language)
        DictionaryDb.get(context).useLanguage(id, language.code)
    }

    /** A profile for [language] with the look of the default one and the way to Anki, but its own dictionaries, deck, words and sound */
    private fun create(context: Context, language: Language): Int {
        val profiles = Profiles(context)
        val from = profiles.default
        // Its own language tells the first one apart now
        profiles.get(from)?.takeIf { it.name == Profiles.DEFAULT_NAME }?.let { profiles.rename(from, Language.of(it.language).name) }
        val id = profiles.add(language.name, language.code).id
        for (file in SettingsBackup.FILES) {
            val kept = KEPT[file]
            val values = context.profilePreferences(file, from).all.filterKeys { file in COPIED || kept != null && it in kept }
            context.profilePreferences(file, id).edit().clear().putAll(values).commit()
        }
        TranslationSettings(context.preferences(TranslationSettings.PREFS, id)).target =
            TranslationSettings(context.preferences(TranslationSettings.PREFS, from)).target.takeIf { it != language.code } ?: spoken(context, language)
        val dictionaries = DictionaryDb.get(context)
        dictionaries.copyProfile(from, id)
        dictionaries.useLanguage(id, language.code)
        return id
    }

    /** The settings files a new language's profile has a copy of, and what it has of the others: how things look, and how Anki is reached */
    private val COPIED = setOf(LookupActivity.PREFS, "share", TranslationSettings.PREFS)
    private val KEPT = mapOf(
        "dictionaries" to setOf("font_size", "custom_css", "long_lines", "all_details", "weekly_update_check"),
        "anki" to setOf("backend", "url", "key", "screenshot_format", "screenshot_quality"),
        "audio" to setOf("enabled", "volume", "auto_play", "fallback"),
    )

    /** Lets the user choose the language to read: those with a profile, then the others; [then] gets it, and whether it's new */
    fun choose(activity: Activity, then: (Language, new: Boolean) -> Unit) {
        val learned = learned(activity)
        val all = learned + (Language.ALL - learned.toSet())
        AlertDialog.Builder(activity)
            .setTitle(R.string.language_choose)
            .setSingleChoiceItems(all.map { label(it) }.toTypedArray(), all.indexOf(Language.of(Profiles(activity).let { it.language(it.default) }))) { dialog, which ->
                dialog.dismiss()
                then(all[which], all[which] !in learned)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** [language] in itself and in English: Deutsch · German */
    fun label(language: Language): String = english(language).let { if (it == language.name) it else "${language.name} · $it" }

    fun english(language: Language): String = Locale(language.code).getDisplayLanguage(Locale.ENGLISH)
}

/** The name of the language read now, in English as Yomitori's texts are */
fun languageName(): String = Languages.english(ActiveLanguage.current)

/** Runs [block] with the settings of [profile] in use, as a capture for an app in another profile than the one in front needs */
fun <T> withProfile(profile: Int, block: () -> T): T {
    val use = ActiveProfile.use(profile)
    try {
        return block()
    } finally {
        use.release()
    }
}
