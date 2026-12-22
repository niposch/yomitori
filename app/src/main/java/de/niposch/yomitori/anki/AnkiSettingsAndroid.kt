package de.niposch.yomitori.anki

import android.content.Context
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.settings.preferences

/** The Anki settings of [profile] on the phone, where Yomitori can also reach AnkiDroid directly */
fun AnkiSettings(context: Context, profile: Int = context.activeProfile()): AnkiSettings {
    val app = context.applicationContext
    return AnkiSettings(app.preferences("anki", profile)) { AnkiDroidApi(app) }
}
