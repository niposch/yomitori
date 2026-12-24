package de.niposch.yomitori.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import de.niposch.yomitori.LookupActivity
import de.niposch.yomitori.R
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.DictionarySettings
import de.niposch.yomitori.dictionary.StarterDictionaries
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
    /** What the phone's owner probably speaks best: the first of the phone's languages that can be a main one, but [learned]; else English */
    fun spoken(context: Context, learned: Language): String {
        val locales = context.resources.configuration.locales
        val codes = (0 until locales.size()).mapNotNull { TargetLanguage.find(locales[it].language)?.code }
        return (codes + "en" + "de").first { it != learned.code }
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
        // The main language stays as it was chosen, unless it's the one learned now
        TranslationSettings(context.preferences(TranslationSettings.PREFS, id)).let { if (!it.hasTarget || it.target == language.code) it.target = spoken(context, language) }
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

    /** A language read, with the profile it's read with, the language it's translated into, and whether it's explained in itself first ([own]) */
    class Reading(val language: Language, val profile: Int, val target: String, val own: Boolean)

    /** The languages that have a profile, in the profiles' order, each with the one text in it is looked up with */
    fun reading(context: Context): List<Reading> {
        val profiles = Profiles(context)
        return learned(context).map { language ->
            val id = profiles.forLanguage(language.code, null) ?: profiles.default
            Reading(language, id, TranslationSettings(context.preferences(TranslationSettings.PREFS, id)).target, DictionarySettings(context, id).ownDefinitions)
        }
    }

    /** Explains and translates the languages [read] in [main] from now on, but that language itself, which stays as it was */
    fun speak(context: Context, read: List<Reading>, main: String) {
        for (each in read) if (each.language.code != main) {
            TranslationSettings(context.preferences(TranslationSettings.PREFS, each.profile)).target = main
            StarterDictionaries.preferLanguage(DictionaryDb.get(context), each.language.code, main, each.own)
        }
    }

    /** Explains those languages that are [own] in themselves first from now on, and the others in the main language */
    fun explainInThemselves(context: Context, own: Set<Language>) {
        for (each in reading(context)) if (each.own != each.language in own) {
            DictionarySettings(context, each.profile).ownDefinitions = !each.own
            StarterDictionaries.preferLanguage(DictionaryDb.get(context), each.language.code, each.target, !each.own)
        }
    }

    /** For a Yomitori nothing was chosen in yet: the main language is the phone's */
    fun preselectSpoken(context: Context) {
        for (each in reading(context)) TranslationSettings(context.preferences(TranslationSettings.PREFS, each.profile)).let { if (!it.hasTarget) it.target = spoken(context, each.language) }
    }

    /** Reads just [languages] from now on, by default the one read before if it's among them, else the first */
    fun learnJust(context: Context, languages: List<Language>) {
        val profiles = Profiles(context)
        if (languages.none { it in learned(context) }) startWith(context, languages.first())
        val before = Language.of(profiles.language(profiles.default)).takeIf { it in languages } ?: languages.first()
        for (language in languages) if (language !in learned(context)) learn(context, language)
        learn(context, before)
        for (profile in profiles.list()) if (languages.none { it.code == profile.language }) Profiles.remove(context, profile.id)
    }

    /** Whether there are dictionaries for [language], and so something set up */
    private fun isSetUp(context: Context, language: Language): Boolean {
        val dictionaries = DictionaryDb.get(context)
        return Profiles(context).list().any { it.language == language.code && dictionaries.hasWords(profile = it.id) }
    }

    /**
     * Lets the user tick the languages they learn, those ticked before first; [then] gets those
     * that are new. Before one that's set up is given up, it says what goes with it. [fresh]:
     * nothing was chosen yet, so nothing is ticked, though Japanese is what a new Yomitori reads.
     */
    fun choose(activity: Activity, fresh: Boolean = false, then: (new: List<Language>) -> Unit) {
        val learned = learned(activity)
        val ticked = if (fresh) mutableListOf() else learned.toMutableList()
        val all = learned + (Language.ALL - learned.toSet())
        fun done() {
            val gone = learned.filter { it !in ticked && isSetUp(activity, it) }
            val change = {
                learnJust(activity, ticked)
                if (fresh) learn(activity, ticked.first())
                then(ticked - learned.toSet())
            }
            if (ticked == learned && !fresh) return
            if (gone.isEmpty()) return change()
            val names = gone.joinToString(", ", transform = ::english)
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.language_give_up, names))
                .setMessage(R.string.language_give_up_text)
                .setPositiveButton(R.string.language_give_up_yes) { _, _ -> change() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.language_choose)
            .setMultiChoiceItems(all.map(::label).toTypedArray(), BooleanArray(all.size) { all[it] in ticked }) { dialog, which, on ->
                if (on) ticked += all[which] else ticked -= all[which]
                (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = ticked.isNotEmpty()
            }
            .setPositiveButton(android.R.string.ok) { _, _ -> done() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = ticked.isNotEmpty()
        dialog.listView.isScrollbarFadingEnabled = false
    }

    /** [language] in itself and in English: Deutsch · German */
    fun label(language: Language): String = english(language).let { if (it == language.name) it else "${language.name} · $it" }

    fun english(language: Language): String = english(language.code)

    fun english(code: String): String = Locale(code).getDisplayLanguage(Locale.ENGLISH)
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
